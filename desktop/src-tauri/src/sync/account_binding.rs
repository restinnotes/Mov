use base64::{engine::general_purpose::STANDARD, Engine};
use parking_lot::Mutex;
use ring::agreement::EphemeralPrivateKey;
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::{BTreeMap, HashMap};
use std::sync::OnceLock;
use std::time::Duration;
use tauri::{AppHandle, State};
use tauri_plugin_store::StoreExt;

use crate::api::qq::protocol as qq_protocol;
use crate::auth;
use crate::auth::state::{BiliAuth, CookieEntry, NeteaseAuth, YouTubeAuth};
use crate::error::{AppError, AppResult};
use crate::security;
use crate::state::AppState;
use crate::sync::models::WebDavSyncConfig;
use crate::sync::mov::{self, PendingEcdhKey, Vault};

const SYNC_STORE: &str = "sync-config.json";
const WEBDAV_CONFIG_KEY: &str = "webdavSync";
const ACCOUNT_BINDING_KEY: &str = "movAccountBinding";
const CREDENTIAL_PURPOSE: &str = "credentials";
const MOV_CLOUD_USER_AGENT: &str = "Mov-Sync/1.0 (Desktop)";
const SOURCE_DEVICE: &str = "Mov. Desktop";
const PROVIDERS: [&str; 4] = ["bilibili", "netease", "qq", "youtube"];

static PENDING_APPROVAL_KEY: OnceLock<Mutex<Option<EphemeralPrivateKey>>> = OnceLock::new();

fn pending_approval_key() -> &'static Mutex<Option<EphemeralPrivateKey>> {
    PENDING_APPROVAL_KEY.get_or_init(|| Mutex::new(None))
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProviderToggles {
    #[serde(default = "default_true")]
    pub bilibili: bool,
    #[serde(default = "default_true")]
    pub netease: bool,
    #[serde(default = "default_true")]
    pub qq: bool,
    #[serde(default)]
    pub youtube: bool,
}

impl Default for ProviderToggles {
    fn default() -> Self {
        Self {
            bilibili: true,
            netease: true,
            qq: true,
            youtube: false,
        }
    }
}

impl ProviderToggles {
    fn is_enabled(&self, provider: &str) -> bool {
        match provider {
            "bilibili" => self.bilibili,
            "netease" => self.netease,
            "qq" => self.qq,
            "youtube" => self.youtube,
            _ => false,
        }
    }

    fn set_enabled(&mut self, provider: &str, enabled: bool) -> AppResult<()> {
        match provider {
            "bilibili" => self.bilibili = enabled,
            "netease" => self.netease = enabled,
            "qq" => self.qq = enabled,
            "youtube" => self.youtube = enabled,
            _ => {
                return Err(AppError::Api(if crate::i18n::is_zh() {
                    format!("不支持的平台: {provider}")
                } else {
                    format!("Unsupported platform: {provider}")
                }))
            }
        }
        Ok(())
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct LocalBindingPrefs {
    #[serde(default)]
    sync_enabled: bool,
    #[serde(default)]
    auto_sync_opted_out: bool,
    #[serde(default)]
    providers: ProviderToggles,
}

fn validate_provider(provider: &str) -> AppResult<&'static str> {
    match provider {
        "bilibili" => Ok("bilibili"),
        "netease" => Ok("netease"),
        "qq" => Ok("qq"),
        "youtube" => Ok("youtube"),
        _ => Err(AppError::Api(if crate::i18n::is_zh() {
            format!("不支持的平台: {provider}")
        } else {
            format!("Unsupported platform: {provider}")
        })),
    }
}

fn validate_session_id(session_id: &str) -> AppResult<&str> {
    let trimmed = session_id.trim();
    if trimmed.len() < 8
        || trimmed.len() > 80
        || !trimmed
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
    {
        return Err(AppError::Api(
            crate::i18n::msg("设备编号无效", "Invalid device session ID.").into(),
        ));
    }
    Ok(trimmed)
}

fn read_mov_cloud_auth(app: &AppHandle) -> AppResult<(String, String)> {
    let config: WebDavSyncConfig = app
        .store(SYNC_STORE)
        .ok()
        .and_then(|s| s.get(WEBDAV_CONFIG_KEY))
        .and_then(|v| serde_json::from_value(v.clone()).ok())
        .unwrap_or_default();
    if !mov::official(&config.server_url) {
        return Err(AppError::Other(
            crate::i18n::msg(
                "请先登录 Mov. 云同步账号",
                "Please sign in to your Mov. Cloud Sync account first.",
            )
            .into(),
        ));
    }
    let account = config.username.trim().to_ascii_lowercase();
    let token = security::get_secret(security::WEBDAV_PASSWORD_KEY)
        .unwrap_or(config.password)
        .trim()
        .to_string();
    if account.is_empty() || token.is_empty() {
        return Err(AppError::Other(
            crate::i18n::msg(
                "请先登录 Mov. 云同步账号",
                "Please sign in to your Mov. Cloud Sync account first.",
            )
            .into(),
        ));
    }
    Ok((account, token))
}

fn load_local_prefs(app: &AppHandle, account: &str) -> LocalBindingPrefs {
    let lower = account.trim().to_ascii_lowercase();
    app.store(SYNC_STORE)
        .ok()
        .and_then(|s| s.get(ACCOUNT_BINDING_KEY))
        .and_then(|v| v.get(&lower).cloned())
        .and_then(|v| serde_json::from_value(v).ok())
        .unwrap_or_default()
}

fn save_local_prefs(app: &AppHandle, account: &str, prefs: &LocalBindingPrefs) -> AppResult<()> {
    let lower = account.trim().to_ascii_lowercase();
    let store = app
        .store(SYNC_STORE)
        .map_err(|e| AppError::Other(e.to_string()))?;
    let mut map = store
        .get(ACCOUNT_BINDING_KEY)
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default();
    map.insert(lower, serde_json::to_value(prefs)?);
    store.set(ACCOUNT_BINDING_KEY, Value::Object(map));
    store.save().map_err(|e| AppError::Other(e.to_string()))
}

fn clear_local_prefs(app: &AppHandle, account: &str) -> AppResult<()> {
    let lower = account.trim().to_ascii_lowercase();
    let store = app
        .store(SYNC_STORE)
        .map_err(|e| AppError::Other(e.to_string()))?;
    if let Some(mut map) = store
        .get(ACCOUNT_BINDING_KEY)
        .and_then(|v| v.as_object().cloned())
    {
        map.remove(&lower);
        store.set(ACCOUNT_BINDING_KEY, Value::Object(map));
        store.save().map_err(|e| AppError::Other(e.to_string()))?;
    }
    Ok(())
}

async fn mov_json_request(
    http: &reqwest::Client,
    token: &str,
    method: reqwest::Method,
    path: &str,
    body: Option<Value>,
) -> AppResult<Value> {
    let url = format!("{}{}", mov::ORIGIN, path);
    let resp = mov::send_with_fallback(&url, |target| {
        let mut req = http
            .request(method.clone(), target)
            .timeout(Duration::from_secs(12))
            .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
            .bearer_auth(token);
        if let Some(ref json_body) = body {
            req = req.json(json_body);
        }
        req
    })
    .await?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    let parsed: Value = serde_json::from_str(&text).unwrap_or_else(|_| json!({}));
    if !status.is_success() {
        let msg = parsed["error"]
            .as_str()
            .filter(|s| !s.trim().is_empty())
            .map(String::from)
            .unwrap_or_else(|| {
                if crate::i18n::is_zh() {
                    format!("请求失败 (HTTP {})", status.as_u16())
                } else {
                    format!("Request failed (HTTP {})", status.as_u16())
                }
            });
        return Err(AppError::Api(msg));
    }
    Ok(parsed)
}

fn now_ms() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

fn cookies_to_map(entries: &[CookieEntry]) -> Map<String, Value> {
    let mut ordered = BTreeMap::<String, String>::new();
    for c in entries {
        if !c.name.is_empty() && !c.value.is_empty() {
            ordered.insert(c.name.clone(), c.value.clone());
        }
    }
    let mut out = Map::new();
    for (k, v) in ordered {
        out.insert(k, Value::String(v));
    }
    out
}

fn export_local_credential(state: &AppState, provider: &str) -> Option<Value> {
    let now = now_ms();
    match provider {
        "bilibili" => {
            let bili = state.auth.lock().bilibili.clone()?;
            let cookies = cookies_to_map(&bili.cookies);
            let sessdata = cookies.get("SESSDATA").and_then(Value::as_str).unwrap_or("");
            if sessdata.is_empty() {
                return None;
            }
            let account_label = cookies
                .get("DedeUserID")
                .and_then(Value::as_str)
                .map(String::from)
                .or_else(|| bili.mid.map(|m| m.to_string()))
                .unwrap_or_default();
            Some(json!({
                "v": 1,
                "provider": "bilibili",
                "updatedAt": now,
                "savedAt": now,
                "sourceDevice": SOURCE_DEVICE,
                "accountLabel": account_label,
                "payload": {
                    "cookies": Value::Object(cookies),
                    "savedAt": now
                }
            }))
        }
        "netease" => {
            let netease = state.auth.lock().netease.clone()?;
            let cookies = cookies_to_map(&netease.cookies);
            let music_u = cookies.get("MUSIC_U").and_then(Value::as_str).unwrap_or("");
            if music_u.is_empty() {
                return None;
            }
            let account_label = netease
                .nickname
                .filter(|s| !s.trim().is_empty())
                .unwrap_or_else(|| crate::i18n::msg("网易云账号", "NetEase Account").into());
            Some(json!({
                "v": 1,
                "provider": "netease",
                "updatedAt": now,
                "savedAt": now,
                "sourceDevice": SOURCE_DEVICE,
                "accountLabel": account_label,
                "payload": {
                    "cookies": Value::Object(cookies),
                    "savedAt": now
                }
            }))
        }
        "qq" => {
            let raw_obj = qq_protocol::export_raw().ok().flatten()?;
            let uin = {
                let s = qq_protocol::field(&raw_obj, "str_musicid");
                if !s.is_empty() {
                    s
                } else {
                    qq_protocol::field(&raw_obj, "musicid")
                }
            };
            if uin.is_empty() || qq_protocol::field(&raw_obj, "musickey").is_empty() {
                return None;
            }
            let saved_at = raw_obj["saved"].as_i64().unwrap_or(now);
            Some(json!({
                "v": 1,
                "provider": "qq",
                "updatedAt": now,
                "savedAt": saved_at,
                "sourceDevice": SOURCE_DEVICE,
                "accountLabel": uin,
                "payload": {
                    "raw": raw_obj
                }
            }))
        }
        "youtube" => {
            let yt = state.auth.lock().youtube.clone()?;
            let cookies = cookies_to_map(&yt.cookies);
            let has_login = cookies
                .get("SAPISID")
                .and_then(Value::as_str)
                .is_some_and(|s| !s.is_empty())
                || cookies
                    .get("__Secure-3PAPISID")
                    .and_then(Value::as_str)
                    .is_some_and(|s| !s.is_empty());
            if !has_login {
                return None;
            }
            let cookie_header = cookies
                .iter()
                .filter_map(|(k, v)| v.as_str().map(|s| format!("{k}={s}")))
                .collect::<Vec<_>>()
                .join("; ");
            Some(json!({
                "v": 1,
                "provider": "youtube",
                "updatedAt": now,
                "savedAt": now,
                "sourceDevice": SOURCE_DEVICE,
                "accountLabel": "YouTube Music",
                "payload": {
                    "cookieHeader": cookie_header,
                    "cookies": Value::Object(cookies),
                    "authorization": "",
                    "xGoogAuthUser": "",
                    "origin": "https://music.youtube.com",
                    "userAgent": "",
                    "savedAt": now
                }
            }))
        }
        _ => None,
    }
}

fn extract_cookies_object(payload: &Value) -> BTreeMap<String, String> {
    let mut map = BTreeMap::new();
    if let Some(obj) = payload.get("cookies").and_then(Value::as_object) {
        for (k, v) in obj {
            let name = k.trim();
            let val = match v {
                Value::String(s) => s.trim().to_string(),
                Value::Number(n) => n.to_string(),
                _ => String::new(),
            };
            if !name.is_empty() && !val.is_empty() {
                map.insert(name.to_string(), val);
            }
        }
    }
    map
}

fn parse_cookie_header_map(header: &str) -> BTreeMap<String, String> {
    let mut map = BTreeMap::new();
    for segment in header.split([';', '\r', '\n']) {
        let segment = segment.trim();
        if let Some((k, v)) = segment.split_once('=') {
            let k = k.trim();
            let v = v.trim();
            if !k.is_empty() && !v.is_empty() {
                map.insert(k.to_string(), v.to_string());
            }
        }
    }
    map
}

async fn import_local_credential(
    app: &AppHandle,
    state: &AppState,
    provider: &str,
    envelope: &Value,
) -> AppResult<bool> {
    let Some(payload) = envelope.get("payload").filter(|v| v.is_object()) else {
        return Ok(false);
    };
    match provider {
        "bilibili" => {
            let cookies_map = extract_cookies_object(payload);
            if cookies_map.get("SESSDATA").is_none_or(String::is_empty) {
                return Ok(false);
            }
            let mid = cookies_map
                .get("DedeUserID")
                .and_then(|s| s.parse::<u64>().ok());
            let entries: Vec<CookieEntry> = cookies_map
                .into_iter()
                .map(|(name, value)| CookieEntry {
                    name,
                    value,
                    domain: ".bilibili.com".into(),
                })
                .collect();
            auth::cookies::inject_cookies(&state.cookie_jar, &entries);
            let snapshot = {
                let mut guard = state.auth.lock();
                guard.bilibili = Some(BiliAuth {
                    cookies: entries,
                    mid,
                    nickname: None,
                    avatar_url: None,
                });
                guard.clone()
            };
            auth::cookies::save_auth(app, &snapshot);
            Ok(true)
        }
        "netease" => {
            let cookies_map = extract_cookies_object(payload);
            if cookies_map.get("MUSIC_U").is_none_or(String::is_empty) {
                return Ok(false);
            }
            let entries: Vec<CookieEntry> = cookies_map
                .into_iter()
                .map(|(name, value)| CookieEntry {
                    name,
                    value,
                    domain: ".music.163.com".into(),
                })
                .collect();
            auth::cookies::inject_cookies(&state.cookie_jar, &entries);
            let snapshot = {
                let mut guard = state.auth.lock();
                guard.netease = Some(NeteaseAuth {
                    cookies: entries,
                    user_id: None,
                    nickname: None,
                    avatar_url: None,
                });
                guard.clone()
            };
            auth::cookies::save_auth(app, &snapshot);
            Ok(true)
        }
        "qq" => {
            let Some(raw) = payload.get("raw").filter(|v| v.is_object()) else {
                return Ok(false);
            };
            let id = qq_protocol::import_raw(&state.qq(), raw).await?;
            Ok(!id.is_empty())
        }
        "youtube" => {
            let mut cookies_map = extract_cookies_object(payload);
            if cookies_map.is_empty() {
                if let Some(header) = payload.get("cookieHeader").and_then(Value::as_str) {
                    cookies_map = parse_cookie_header_map(header);
                }
            }
            let has_login = cookies_map.get("SAPISID").is_some_and(|v| !v.is_empty())
                || cookies_map
                    .get("__Secure-3PAPISID")
                    .is_some_and(|v| !v.is_empty());
            if !has_login {
                return Ok(false);
            }
            let mut entries: Vec<CookieEntry> = Vec::with_capacity(cookies_map.len() + 7);
            for (name, value) in &cookies_map {
                entries.push(CookieEntry {
                    name: name.clone(),
                    value: value.clone(),
                    domain: ".youtube.com".into(),
                });
                if matches!(
                    name.as_str(),
                    "SID" | "HSID" | "SSID" | "APISID" | "SAPISID" | "LSID" | "SIDCC"
                ) {
                    entries.push(CookieEntry {
                        name: name.clone(),
                        value: value.clone(),
                        domain: ".google.com".into(),
                    });
                }
            }
            auth::cookies::inject_cookies(&state.cookie_jar, &entries);
            let snapshot = {
                let mut guard = state.auth.lock();
                guard.youtube = Some(YouTubeAuth {
                    cookies: entries,
                    nickname: None,
                    avatar_url: None,
                });
                guard.clone()
            };
            auth::cookies::save_auth(app, &snapshot);
            Ok(true)
        }
        _ => Ok(false),
    }
}

fn local_logged_in_map(state: &AppState) -> Value {
    let (bili, netease, yt) = {
        let guard = state.auth.lock();
        (
            guard.bilibili.as_ref().is_some_and(BiliAuth::has_login),
            guard.netease.as_ref().is_some_and(NeteaseAuth::has_login),
            guard.youtube.as_ref().is_some_and(YouTubeAuth::has_login),
        )
    };
    let qq = qq_protocol::export_raw().ok().flatten().is_some();
    json!({
        "bilibili": bili,
        "netease": netease,
        "qq": qq,
        "youtube": yt
    })
}

fn resolve_cred_vault(account: &str, cloud_key_id: Option<&str>) -> AppResult<Option<Vault>> {
    let main_vault = Vault::load(account)?;
    let legacy_vault = Vault::load_cred(account)?;
    match cloud_key_id {
        Some(cloud) => {
            if let Some(mv) = main_vault {
                if mv.fingerprint() == cloud {
                    return Ok(Some(mv));
                }
            }
            if let Some(lv) = legacy_vault {
                if lv.fingerprint() == cloud {
                    return Ok(Some(lv));
                }
            }
            Ok(None)
        }
        None => Ok(main_vault.or(legacy_vault)),
    }
}

#[tauri::command]
pub async fn mov_cred_status(app: AppHandle, state: State<'_, AppState>) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    let (mut cred_res, mut dev_res) = tokio::try_join!(
        mov_json_request(&http, &token, reqwest::Method::GET, "/v1/credentials", None),
        mov_json_request(&http, &token, reqwest::Method::GET, "/v1/devices", None),
    )?;

    let mut prefs = load_local_prefs(&app, &account);
    let main_vault = Vault::load(&account)?;
    let cloud_key_id = cred_res["keyId"]
        .as_str()
        .filter(|s| !s.is_empty())
        .map(String::from);

    // Auto-unlock this device using the single master E2EE recovery code whenever it matches the cloud vault.
    let mut current_trusted = cred_res["currentDeviceTrusted"].as_bool().unwrap_or(false);
    if let (Some(ref mv), Some(ref cloud)) = (&main_vault, &cloud_key_id) {
        if mv.fingerprint() == *cloud && !current_trusted {
            if mov_json_request(
                &http,
                &token,
                reqwest::Method::POST,
                "/v1/credentials/unlock",
                Some(json!({
                    "keyId": mv.fingerprint(),
                    "requireDeviceApproval": false,
                })),
            )
            .await
            .is_ok()
            {
                current_trusted = true;
                if !prefs.sync_enabled {
                    prefs.sync_enabled = true;
                    let _ = save_local_prefs(&app, &account, &prefs);
                }
                if let Ok((c2, d2)) = tokio::try_join!(
                    mov_json_request(&http, &token, reqwest::Method::GET, "/v1/credentials", None),
                    mov_json_request(&http, &token, reqwest::Method::GET, "/v1/devices", None),
                ) {
                    cred_res = c2;
                    dev_res = d2;
                    current_trusted = cred_res["currentDeviceTrusted"].as_bool().unwrap_or(true);
                }
            }
        }
    }

    let resolved_vault = resolve_cred_vault(&account, cloud_key_id.as_deref())?;
    let local_key_matches_cloud = match (&cloud_key_id, &resolved_vault) {
        (None, _) => true,
        (Some(_), Some(_)) => true,
        (Some(_), None) => false,
    };
    let legacy_key_mismatch =
        cloud_key_id.is_some() && !local_key_matches_cloud && main_vault.is_some();

    // Strip raw sealed ciphertext from status metadata returned to frontend JS
    let providers: Vec<Value> = cred_res["providers"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .map(|item| {
                    json!({
                        "provider": item["provider"],
                        "revision": item["revision"],
                        "etag": item["etag"],
                        "updatedAt": item["updatedAt"],
                        "updatedBy": item["updatedBy"],
                        "hasSealed": item.get("sealed").and_then(Value::as_str).is_some_and(|s| !s.is_empty()),
                    })
                })
                .collect()
        })
        .unwrap_or_default();

    Ok(json!({
        "account": account,
        "keyId": cred_res["keyId"],
        "requireDeviceApproval": cred_res["requireDeviceApproval"].as_bool().unwrap_or(false),
        "currentDeviceTrusted": current_trusted,
        "canReadSecrets": cred_res["canReadSecrets"].as_bool().unwrap_or(false),
        "deviceCount": cred_res["deviceCount"].as_u64().unwrap_or(0),
        "trustedDeviceCount": cred_res["trustedDeviceCount"].as_u64().unwrap_or(0),
        "providers": providers,
        "currentSessionId": dev_res["currentSessionId"],
        "devices": dev_res["devices"],
        "hasLocalRecoveryCode": resolved_vault.is_some(),
        "hasMasterRecoveryCode": main_vault.is_some(),
        "legacyKeyMismatch": legacy_key_mismatch,
        "localKeyMatchesCloud": local_key_matches_cloud,
        "syncEnabled": prefs.sync_enabled,
        "autoSyncOptedOut": prefs.auto_sync_opted_out,
        "providerToggles": prefs.providers,
        "localLoggedIn": local_logged_in_map(&state),
    }))
}

#[tauri::command]
pub async fn mov_cred_unlock(
    app: AppHandle,
    state: State<'_, AppState>,
    recovery_code: String,
    require_device_approval: Option<bool>,
) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let trimmed = recovery_code.trim();
    let (vault, is_custom) = if trimmed.is_empty() {
        let mv = Vault::load(&account)?.ok_or_else(|| {
            AppError::Crypto(
                crate::i18n::msg(
                    "请先开启「端到端加密」并保存总恢复码，再开启平台登录态同步",
                    "Please enable End-to-End Encryption and save your master recovery code before enabling platform credential sync.",
                )
                .into(),
            )
        })?;
        (mv, false)
    } else {
        (Vault::parse(&account, trimmed)?, true)
    };
    let key_id = vault.fingerprint();
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::POST,
        "/v1/credentials/unlock",
        Some(json!({
            "keyId": key_id,
            "requireDeviceApproval": require_device_approval.unwrap_or(false),
        })),
    )
    .await?;
    if is_custom {
        vault.save_cred()?;
    }
    let mut prefs = load_local_prefs(&app, &account);
    prefs.sync_enabled = true;
    prefs.auto_sync_opted_out = false;
    save_local_prefs(&app, &account, &prefs)?;
    *pending_approval_key().lock() = None;
    Ok(json!({
        "ok": true,
        "keyId": key_id,
    }))
}

#[tauri::command]
pub async fn mov_cred_set_sync_enabled(app: AppHandle, enabled: bool) -> AppResult<Value> {
    let (account, _) = read_mov_cloud_auth(&app)?;
    let mut prefs = load_local_prefs(&app, &account);
    prefs.sync_enabled = enabled;
    prefs.auto_sync_opted_out = !enabled;
    save_local_prefs(&app, &account, &prefs)?;
    Ok(json!({
        "ok": true,
        "syncEnabled": enabled,
    }))
}

#[tauri::command]
pub async fn mov_cred_set_provider_enabled(
    app: AppHandle,
    provider: String,
    enabled: bool,
) -> AppResult<Value> {
    let provider = validate_provider(&provider)?;
    let (account, _) = read_mov_cloud_auth(&app)?;
    let mut prefs = load_local_prefs(&app, &account);
    prefs.providers.set_enabled(provider, enabled)?;
    save_local_prefs(&app, &account, &prefs)?;
    Ok(json!({
        "ok": true,
        "provider": provider,
        "enabled": enabled,
    }))
}

#[tauri::command]
pub async fn mov_cred_set_require_approval(
    app: AppHandle,
    state: State<'_, AppState>,
    require_device_approval: bool,
) -> AppResult<Value> {
    let (_, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::PATCH,
        "/v1/credentials/settings",
        Some(json!({
            "requireDeviceApproval": require_device_approval,
        })),
    )
    .await?;
    Ok(json!({
        "ok": true,
        "requireDeviceApproval": require_device_approval,
    }))
}

#[tauri::command]
pub async fn mov_cred_sync_now(app: AppHandle, state: State<'_, AppState>) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    let cred_res = mov_json_request(&http, &token, reqwest::Method::GET, "/v1/credentials", None).await?;
    let cloud_key_id = cred_res["keyId"].as_str().filter(|s| !s.is_empty());
    let vault = resolve_cred_vault(&account, cloud_key_id)?.ok_or_else(|| {
        AppError::Crypto(
            crate::i18n::msg(
                "请先开启「端到端加密」并保存总恢复码",
                "Please enable End-to-End Encryption and save your master recovery code first.",
            )
            .into(),
        )
    })?;
    if cloud_key_id.is_none() || !cred_res["currentDeviceTrusted"].as_bool().unwrap_or(false) {
        mov_json_request(
            &http,
            &token,
            reqwest::Method::POST,
            "/v1/credentials/unlock",
            Some(json!({
                "keyId": vault.fingerprint(),
                "requireDeviceApproval": false,
            })),
        )
        .await?;
    }
    let prefs = load_local_prefs(&app, &account);
    let mut uploaded: Vec<String> = Vec::new();

    for provider in PROVIDERS {
        if !prefs.providers.is_enabled(provider) {
            continue;
        }
        let Some(envelope) = export_local_credential(&state, provider) else {
            continue;
        };
        let sealed_bytes = vault.seal(CREDENTIAL_PURPOSE, &serde_json::to_vec(&envelope)?)?;
        let sealed_b64 = STANDARD.encode(&sealed_bytes);
        mov_json_request(
            &http,
            &token,
            reqwest::Method::PUT,
            &format!("/v1/credentials/{provider}"),
            Some(json!({ "sealed": sealed_b64 })),
        )
        .await?;
        uploaded.push(provider.to_string());
    }

    Ok(json!({ "uploaded": uploaded }))
}

#[tauri::command]
pub async fn mov_cred_restore(
    app: AppHandle,
    state: State<'_, AppState>,
    overwrite_existing: Option<bool>,
) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let prefs = load_local_prefs(&app, &account);
    let overwrite = overwrite_existing.unwrap_or(false);
    let http = state.http();

    let mut cred_res = mov_json_request(&http, &token, reqwest::Method::GET, "/v1/credentials", None).await?;
    let cloud_key_id = cred_res["keyId"].as_str().filter(|s| !s.is_empty());
    let vault = resolve_cred_vault(&account, cloud_key_id)?.ok_or_else(|| {
        AppError::Crypto(
            crate::i18n::msg(
                "请先在「端到端加密」中输入总恢复码",
                "Please enter your master recovery code under End-to-End Encryption first.",
            )
            .into(),
        )
    })?;
    if !cred_res["canReadSecrets"].as_bool().unwrap_or(false) {
        mov_json_request(
            &http,
            &token,
            reqwest::Method::POST,
            "/v1/credentials/unlock",
            Some(json!({
                "keyId": vault.fingerprint(),
                "requireDeviceApproval": false,
            })),
        )
        .await?;
        cred_res = mov_json_request(&http, &token, reqwest::Method::GET, "/v1/credentials", None).await?;
    }
    if !cred_res["canReadSecrets"].as_bool().unwrap_or(false) {
        return Err(AppError::Api(
            crate::i18n::msg(
                "当前设备尚未解锁凭据库，请检查总恢复码是否匹配",
                "This device has not unlocked the credential vault. Please check that your master recovery code matches.",
            )
            .into(),
        ));
    }

    let mut restored: Vec<String> = Vec::new();
    let mut skipped: Vec<String> = Vec::new();
    let mut failed: HashMap<String, String> = HashMap::new();

    if let Some(arr) = cred_res["providers"].as_array() {
        for item in arr {
            let Some(provider_str) = item["provider"].as_str() else {
                continue;
            };
            let Ok(provider) = validate_provider(provider_str) else {
                continue;
            };
            if !prefs.providers.is_enabled(provider) {
                skipped.push(provider.to_string());
                continue;
            }
            if !overwrite && export_local_credential(&state, provider).is_some() {
                skipped.push(provider.to_string());
                continue;
            }
            let Some(sealed_b64) = item.get("sealed").and_then(Value::as_str).filter(|s| !s.is_empty()) else {
                continue;
            };
            let decoded = match STANDARD.decode(sealed_b64.trim()) {
                Ok(b) => b,
                Err(_) => {
                    failed.insert(
                        provider.to_string(),
                        crate::i18n::msg("云端凭据编码无效", "Invalid cloud credential encoding.")
                            .into(),
                    );
                    continue;
                }
            };
            let plain = match vault.open(CREDENTIAL_PURPOSE, decoded) {
                Ok(p) => p,
                Err(e) => {
                    failed.insert(provider.to_string(), e.to_string());
                    continue;
                }
            };
            let envelope: Value = match serde_json::from_slice(&plain) {
                Ok(v) => v,
                Err(_) => {
                    failed.insert(
                        provider.to_string(),
                        crate::i18n::msg(
                            "云端凭据 JSON 格式无效",
                            "Invalid cloud credential JSON format.",
                        )
                        .into(),
                    );
                    continue;
                }
            };
            match import_local_credential(&app, &state, provider, &envelope).await {
                Ok(true) => restored.push(provider.to_string()),
                Ok(false) => {
                    failed.insert(
                        provider.to_string(),
                        crate::i18n::msg(
                            "凭据已失效或格式不支持",
                            "Credential is expired or unsupported.",
                        )
                        .into(),
                    );
                }
                Err(e) => {
                    failed.insert(provider.to_string(), e.to_string());
                }
            }
        }
    }

    Ok(json!({
        "restored": restored,
        "skipped": skipped,
        "failed": failed,
    }))
}

#[tauri::command]
pub async fn mov_cred_delete_provider(
    app: AppHandle,
    state: State<'_, AppState>,
    provider: String,
) -> AppResult<Value> {
    let provider = validate_provider(&provider)?;
    let (_, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::DELETE,
        &format!("/v1/credentials/{provider}"),
        None,
    )
    .await
}

#[tauri::command]
pub async fn mov_cred_delete_all(app: AppHandle, state: State<'_, AppState>) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::DELETE,
        "/v1/credentials",
        None,
    )
    .await?;
    Vault::forget_cred(&account)?;
    let _ = clear_local_prefs(&app, &account);
    *pending_approval_key().lock() = None;
    Ok(json!({
        "ok": true,
        "cleared": true,
    }))
}

#[tauri::command]
pub async fn mov_cred_request_approval(
    app: AppHandle,
    state: State<'_, AppState>,
) -> AppResult<Value> {
    let (_, token) = read_mov_cloud_auth(&app)?;
    let pending = PendingEcdhKey::generate()?;
    let pub_b64 = pending.export_public_key_b64()?;
    *pending_approval_key().lock() = Some(pending.into_inner());

    let http = state.http();
    let res = mov_json_request(
        &http,
        &token,
        reqwest::Method::POST,
        "/v1/devices/approval-request",
        Some(json!({ "publicKey": pub_b64 })),
    )
    .await?;

    Ok(json!({
        "sessionId": res["sessionId"],
        "verifyCode": res["verifyCode"],
        "expiresAt": res["expiresAt"],
        "keyId": res["keyId"],
    }))
}

#[tauri::command]
pub async fn mov_cred_poll_approval(
    app: AppHandle,
    state: State<'_, AppState>,
) -> AppResult<Value> {
    let (account, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    let res = mov_json_request(
        &http,
        &token,
        reqwest::Method::GET,
        "/v1/devices/approval-status",
        None,
    )
    .await?;

    let status = res["status"].as_str().unwrap_or("none");
    if status == "approved" {
        let approver_pub = res["approverPublicKey"]
            .as_str()
            .filter(|s| !s.trim().is_empty());
        let wrapped_key = res["wrappedKey"]
            .as_str()
            .filter(|s| !s.trim().is_empty());
        if let (Some(approver_pub), Some(wrapped_key)) = (approver_pub, wrapped_key) {
            let private_key = pending_approval_key()
                .lock()
                .take()
                .ok_or_else(|| {
                    AppError::Crypto(
                        crate::i18n::msg(
                            "本机临时密钥已重置，请重新发起设备确认",
                            "Local ephemeral key was reset. Please initiate device approval again.",
                        )
                        .into(),
                    )
                })?;
            let recovered = mov::unwrap_key_from_approver(
                &account,
                private_key,
                approver_pub,
                wrapped_key,
            )?;
            let vault = Vault::parse(&account, &recovered)?;
            if let Some(expected_key_id) = res["keyId"].as_str().filter(|s| !s.is_empty()) {
                if vault.fingerprint() != expected_key_id {
                    return Err(AppError::Crypto(
                        crate::i18n::msg("恢复码校验失败", "Recovery code verification failed.")
                            .into(),
                    ));
                }
            }
            vault.save_cred()?;
            let mut prefs = load_local_prefs(&app, &account);
            prefs.sync_enabled = true;
            save_local_prefs(&app, &account, &prefs)?;
            let _ = mov_json_request(
                &http,
                &token,
                reqwest::Method::POST,
                "/v1/devices/approval-ack",
                Some(json!({})),
            )
            .await;
        }
    }

    Ok(json!({
        "status": status,
        "verifyCode": res["verifyCode"],
        "expiresAt": res["expiresAt"],
        "currentDeviceTrusted": res["currentDeviceTrusted"].as_bool().unwrap_or(false),
        "keyId": res["keyId"],
    }))
}

#[tauri::command]
pub async fn mov_cred_approve_device(
    app: AppHandle,
    state: State<'_, AppState>,
    session_id: String,
    target_public_key: String,
) -> AppResult<Value> {
    let session_id = validate_session_id(&session_id)?;
    let (account, token) = read_mov_cloud_auth(&app)?;
    let vault = Vault::load_cred(&account)?.ok_or_else(|| {
        AppError::Crypto(
            crate::i18n::msg(
                "当前设备未持有凭据恢复码，无法确认新设备",
                "This device does not hold the credential recovery code and cannot approve a new device.",
            )
            .into(),
        )
    })?;
    let (approver_pub, wrapped_key) =
        mov::wrap_key_for_device(&account, &vault.recovery_code_hex(), &target_public_key)?;
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::POST,
        &format!("/v1/devices/{session_id}/approve"),
        Some(json!({
            "approverPublicKey": approver_pub,
            "wrappedKey": wrapped_key,
        })),
    )
    .await?;
    Ok(json!({
        "ok": true,
        "status": "approved",
    }))
}

#[tauri::command]
pub async fn mov_cred_reject_device(
    app: AppHandle,
    state: State<'_, AppState>,
    session_id: String,
) -> AppResult<Value> {
    let session_id = validate_session_id(&session_id)?;
    let (_, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    mov_json_request(
        &http,
        &token,
        reqwest::Method::POST,
        &format!("/v1/devices/{session_id}/approve"),
        Some(json!({ "reject": true })),
    )
    .await?;
    Ok(json!({
        "ok": true,
        "status": "rejected",
    }))
}

#[tauri::command]
pub async fn mov_cred_revoke_device(
    app: AppHandle,
    state: State<'_, AppState>,
    session_id: String,
) -> AppResult<Value> {
    let session_id = validate_session_id(&session_id)?;
    let (_, token) = read_mov_cloud_auth(&app)?;
    let http = state.http();
    let res = mov_json_request(
        &http,
        &token,
        reqwest::Method::DELETE,
        &format!("/v1/devices/{session_id}"),
        None,
    )
    .await?;
    Ok(json!({
        "ok": true,
        "revoked": res["revoked"].as_bool().unwrap_or(false),
    }))
}
