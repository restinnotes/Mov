// 同步相关命令
use serde::{Deserialize, Serialize};
use serde_json::Value;
use tauri::{AppHandle, Emitter, Manager, State};
use crate::error::{AppError, AppResult};
use crate::settings::store::{self, AppSettings};
use crate::state::AppState;
use crate::sync::models::*;
use crate::sync::manager;
use crate::library::playlist;
use crate::security;
use tauri_plugin_store::StoreExt;

// 同步配置存储键
const GITHUB_CONFIG_KEY: &str = "githubSync";
const WEBDAV_CONFIG_KEY: &str = "webdavSync";
const SYNC_PREFERENCES_KEY: &str = "syncPreferences";
const SYNC_STORE: &str = "sync-config.json";
use crate::sync::mov::{self, Vault, ORIGIN as MOV_CLOUD_SYNC_URL};
const MOV_CLOUD_USER_AGENT: &str = "Mov-Sync/1.0 (Desktop)";
const CONFIG_FILE_KIND: &str = "mov.desktop.config";
const LEGACY_CONFIG_FILE_KIND: &str = "moe.ouom.neriplayer.config";
const CONFIG_FILE_VERSION: u32 = 1;

fn config_default_true() -> bool { true }
fn config_default_history_mode() -> String { "immediate".into() }

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct ConfigListenTogether {
    #[serde(default)]
    user_uuid: String,
    #[serde(default)]
    server_url: String,
    #[serde(default)]
    nickname: String,
    #[serde(default = "config_default_true")]
    allow_member_control: bool,
    #[serde(default = "config_default_true")]
    auto_pause_on_member_change: bool,
    #[serde(default = "config_default_true")]
    share_audio_links: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct ConfigLanguage {
    #[serde(default)]
    code: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct ConfigGitHubSync {
    #[serde(default)]
    token: String,
    #[serde(default)]
    owner: String,
    #[serde(default)]
    repo: String,
    #[serde(default)]
    last_remote_sha: String,
    #[serde(default)]
    last_sync_time: i64,
    #[serde(default)]
    auto_sync: bool,
    #[serde(default = "config_default_true")]
    data_saver: bool,
    #[serde(default)]
    silent_failures: bool,
    #[serde(default = "config_default_history_mode")]
    history_update_mode: String,
}

impl From<&GitHubSyncConfig> for ConfigGitHubSync {
    fn from(config: &GitHubSyncConfig) -> Self {
        Self {
            token: config.token.clone(),
            owner: config.owner.clone(),
            repo: config.repo.clone(),
            last_remote_sha: config.last_remote_sha.clone(),
            last_sync_time: config.last_sync_time,
            auto_sync: config.auto_sync,
            data_saver: config.data_saver,
            silent_failures: config.silent_failures,
            history_update_mode: config.history_update_mode.clone(),
        }
    }
}

impl ConfigGitHubSync {
    fn into_config(self) -> GitHubSyncConfig {
        GitHubSyncConfig {
            token: self.token,
            owner: self.owner,
            repo: self.repo,
            last_remote_sha: self.last_remote_sha,
            last_sync_time: self.last_sync_time,
            auto_sync: self.auto_sync,
            data_saver: self.data_saver,
            silent_failures: self.silent_failures,
            history_update_mode: self.history_update_mode,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct ConfigWebDavSync {
    #[serde(default)]
    server_url: String,
    #[serde(default)]
    username: String,
    #[serde(default)]
    password: String,
    #[serde(default)]
    base_path: String,
    #[serde(default)]
    last_remote_fingerprint: String,
    #[serde(default)]
    last_sync_time: i64,
    #[serde(default)]
    auto_sync: bool,
    #[serde(default = "config_default_data_saver")]
    data_saver: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct ConfigSyncPreferences {
    #[serde(default = "config_default_history_mode")]
    history_update_mode: String,
}

impl From<&SyncPreferencesConfig> for ConfigSyncPreferences {
    fn from(config: &SyncPreferencesConfig) -> Self {
        Self {
            history_update_mode: normalize_history_update_mode(&config.history_update_mode),
        }
    }
}

impl ConfigSyncPreferences {
    fn into_config(self) -> SyncPreferencesConfig {
        SyncPreferencesConfig {
            history_update_mode: normalize_history_update_mode(&self.history_update_mode),
        }
    }
}

impl From<&WebDavSyncConfig> for ConfigWebDavSync {
    fn from(config: &WebDavSyncConfig) -> Self {
        Self {
            server_url: config.server_url.clone(),
            username: config.username.clone(),
            password: config.password.clone(),
            base_path: config.base_path.clone(),
            last_remote_fingerprint: config.last_remote_fingerprint.clone(),
            last_sync_time: config.last_sync_time,
            auto_sync: config.auto_sync,
            data_saver: config.data_saver,
        }
    }
}

/// 配置文件缺 dataSaver 时按开启处理，与 Android 默认一致
fn config_default_data_saver() -> bool {
    true
}

impl ConfigWebDavSync {
    fn into_config(self) -> WebDavSyncConfig {
        WebDavSyncConfig {
            server_url: self.server_url,
            username: self.username,
            password: self.password,
            base_path: self.base_path,
            last_remote_fingerprint: self.last_remote_fingerprint,
            last_sync_time: self.last_sync_time,
            auto_sync: self.auto_sync,
            data_saver: self.data_saver,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct DesktopConfigFile {
    #[serde(default)]
    kind: String,
    #[serde(default)]
    format_version: u32,
    #[serde(default)]
    platform: String,
    #[serde(default)]
    platform_name: String,
    #[serde(default)]
    exported_at: i64,
    #[serde(default)]
    settings: AppSettings,
    #[serde(default)]
    listen_together: Option<ConfigListenTogether>,
    #[serde(default)]
    language: Option<ConfigLanguage>,
    #[serde(default)]
    auth: Option<crate::auth::state::AuthState>,
    #[serde(default)]
    github_sync: Option<ConfigGitHubSync>,
    #[serde(default)]
    webdav_sync: Option<ConfigWebDavSync>,
    #[serde(default)]
    sync_preferences: Option<ConfigSyncPreferences>,
}

/// 启动时迁移旧版同步凭据，避免只有打开设置页后才清理明文
pub fn initialize_secure_storage(app: &AppHandle) {
    let _ = load_github_config(app);
    let _ = load_webdav_config(app);
}

fn load_github_config(app: &AppHandle) -> GitHubSyncConfig {
    let mut config: GitHubSyncConfig = app.store(SYNC_STORE).ok()
        .and_then(|s| s.get(GITHUB_CONFIG_KEY))
        .and_then(|v| serde_json::from_value(v.clone()).ok())
        .unwrap_or_default();
    config.history_update_mode = normalize_history_update_mode(&config.history_update_mode);
    let legacy_token = std::mem::take(&mut config.token);

    if let Some(token) = security::get_secret(security::GITHUB_TOKEN_KEY) {
        config.token = token;
        if !legacy_token.is_empty() {
            save_github_config(app, &config);
        }
        return config;
    }

    if legacy_token.is_empty() {
        return config;
    }

    if security::set_secret(security::GITHUB_TOKEN_KEY, &legacy_token) {
        config.token = legacy_token;
        save_github_config(app, &config);
    } else {
        // 安全存储不可用时清除旧明文，不让凭据继续留在配置文件
        log::error!(target: "sync", "旧版 GitHub Token 迁移到凭据存储失败，已清除明文凭据");
        config.token.clear();
        save_github_config(app, &config);
    }
    config
}

fn save_github_config(app: &AppHandle, config: &GitHubSyncConfig) {
    if config.token.is_empty() {
        let _ = security::delete_secret(security::GITHUB_TOKEN_KEY);
    } else if !security::set_secret(security::GITHUB_TOKEN_KEY, &config.token) {
        log::error!(target: "sync", "凭据存储不可用，GitHub Token 未持久化");
    }

    if let Ok(s) = app.store(SYNC_STORE) {
        s.set(GITHUB_CONFIG_KEY, github_config_store_value(config));
        let _ = s.save();
    }
}

fn load_webdav_config(app: &AppHandle) -> WebDavSyncConfig {
    let mut config: WebDavSyncConfig = app.store(SYNC_STORE).ok()
        .and_then(|s| s.get(WEBDAV_CONFIG_KEY))
        .and_then(|v| serde_json::from_value(v.clone()).ok())
        .unwrap_or_default();
    let migrated = mov::canonical(&config.server_url) != config.server_url;
    if migrated { config.server_url = MOV_CLOUD_SYNC_URL.into(); }
    let legacy_password = std::mem::take(&mut config.password);

    if let Some(password) = security::get_secret(security::WEBDAV_PASSWORD_KEY) {
        config.password = password;
        if migrated || !legacy_password.is_empty() {
            save_webdav_config(app, &config);
        }
        return config;
    }

    if legacy_password.is_empty() {
        return config;
    }

    if security::set_secret(security::WEBDAV_PASSWORD_KEY, &legacy_password) {
        config.password = legacy_password;
        save_webdav_config(app, &config);
    } else {
        // 安全存储不可用时清除旧明文，不让凭据继续留在配置文件
        log::error!(target: "sync", "旧版 WebDAV 密码迁移到凭据存储失败，已清除明文凭据");
        config.password.clear();
        save_webdav_config(app, &config);
    }
    config
}

fn save_webdav_config(app: &AppHandle, config: &WebDavSyncConfig) {
    if config.password.is_empty() {
        let _ = security::delete_secret(security::WEBDAV_PASSWORD_KEY);
    } else if !security::set_secret(security::WEBDAV_PASSWORD_KEY, &config.password) {
        log::error!(target: "sync", "凭据存储不可用，WebDAV 密码未持久化");
    }

    if let Ok(s) = app.store(SYNC_STORE) {
        s.set(WEBDAV_CONFIG_KEY, webdav_config_store_value(config));
        let _ = s.save();
    }
}

fn load_sync_preferences(app: &AppHandle) -> SyncPreferencesConfig {
    let stored = app.store(SYNC_STORE).ok()
        .and_then(|s| s.get(SYNC_PREFERENCES_KEY))
        .and_then(|v| serde_json::from_value::<SyncPreferencesConfig>(v.clone()).ok());
    let has_stored = stored.is_some();

    let mut config = stored.unwrap_or_else(|| {
        // 旧版本把频率放在 GitHub 配置中，首次读取时迁移到全局偏好
        let github = load_github_config(app);
        SyncPreferencesConfig {
            history_update_mode: github.history_update_mode,
        }
    });
    config.history_update_mode = normalize_history_update_mode(&config.history_update_mode);
    if !has_stored {
        save_sync_preferences(app, &config);
    }
    config
}

fn save_sync_preferences(app: &AppHandle, config: &SyncPreferencesConfig) {
    if let Ok(store) = app.store(SYNC_STORE) {
        store.set(SYNC_PREFERENCES_KEY, sync_preferences_store_value(config));
        let _ = store.save();
    }
}

fn github_config_store_value(config: &GitHubSyncConfig) -> Value {
    serde_json::json!({
        "owner": config.owner,
        "repo": config.repo,
        "lastRemoteSha": config.last_remote_sha,
        "lastSyncTime": config.last_sync_time,
        "autoSync": config.auto_sync,
        "dataSaver": config.data_saver,
        "silentFailures": config.silent_failures,
        "historyUpdateMode": normalize_history_update_mode(&config.history_update_mode),
    })
}

fn sync_preferences_store_value(config: &SyncPreferencesConfig) -> Value {
    serde_json::json!({
        "historyUpdateMode": normalize_history_update_mode(&config.history_update_mode),
    })
}

fn webdav_config_store_value(config: &WebDavSyncConfig) -> Value {
    serde_json::json!({
        "serverUrl": config.server_url,
        "username": config.username,
        "basePath": config.base_path,
        "lastRemoteFingerprint": config.last_remote_fingerprint,
        "lastSyncTime": config.last_sync_time,
        "autoSync": config.auto_sync,
    })
}

/// 获取 GitHub 同步配置（不含 token 明文）
#[tauri::command]
pub async fn get_github_sync_config(app: AppHandle) -> AppResult<Value> {
    let config = load_github_config(&app);
    let preferences = load_sync_preferences(&app);
    Ok(serde_json::json!({
        "configured": !config.token.is_empty(),
        "owner": config.owner,
        "repo": config.repo,
        "autoSync": config.auto_sync,
        "lastSyncTime": config.last_sync_time,
        "dataSaver": config.data_saver,
        "silentFailures": config.silent_failures,
        "historyUpdateMode": preferences.history_update_mode,
    }))
}

/// 获取全局同步偏好
#[tauri::command]
pub async fn get_sync_preferences(app: AppHandle) -> AppResult<Value> {
    let preferences = load_sync_preferences(&app);
    Ok(serde_json::json!({
        "historyUpdateMode": preferences.history_update_mode,
    }))
}

/// 更新全局同步偏好，兼容 Android 的频率枚举和旧版 batched 值
#[tauri::command]
pub async fn update_sync_preferences(
    app: AppHandle,
    history_update_mode: Option<String>,
) -> AppResult<()> {
    let mut preferences = load_sync_preferences(&app);
    if let Some(mode) = history_update_mode {
        preferences.history_update_mode = normalize_history_update_mode(&mode);
    }
    save_sync_preferences(&app, &preferences);
    Ok(())
}

/// 验证 GitHub token，返回用户名
#[tauri::command]
pub async fn validate_github_token(
    app: AppHandle,
    state: State<'_, AppState>,
    token: String,
) -> AppResult<Value> {
    let api = crate::sync::github_api::GitHubApiClient::new(&state.http(), &token);
    let username = api.validate_token().await?;

    // 暂存 token（还没配置完，只保存 token 和 owner）
    let mut config = load_github_config(&app);
    config.token = token;
    config.owner = username.clone();
    save_github_config(&app, &config);

    Ok(serde_json::json!({
        "success": true,
        "username": username,
    }))
}

/// 创建新仓库
#[tauri::command]
pub async fn create_github_repo(
    app: AppHandle,
    state: State<'_, AppState>,
    repo_name: String,
) -> AppResult<Value> {
    let config = load_github_config(&app);
    if config.token.is_empty() {
        return Err(AppError::Api("Token not validated yet".into()));
    }

    let api = crate::sync::github_api::GitHubApiClient::new(&state.http(), &config.token);
    api.create_repository(&repo_name).await?;

    let updated = GitHubSyncConfig {
        token: config.token,
        owner: config.owner.clone(),
        repo: repo_name.clone(),
        auto_sync: true,
        data_saver: true,  // 默认开启省流
        ..Default::default()
    };
    save_github_config(&app, &updated);

    Ok(serde_json::json!({
        "success": true,
        "owner": config.owner,
        "repo": repo_name,
    }))
}

/// 使用已有仓库
#[tauri::command]
pub async fn use_existing_github_repo(
    app: AppHandle,
    state: State<'_, AppState>,
    owner: String,
    repo: String,
) -> AppResult<Value> {
    let config = load_github_config(&app);
    if config.token.is_empty() {
        return Err(AppError::Api("Token not validated yet".into()));
    }

    let api = crate::sync::github_api::GitHubApiClient::new(&state.http(), &config.token);
    let _branch = api.check_repository(&owner, &repo).await?;

    let updated = GitHubSyncConfig {
        token: config.token,
        owner: owner.clone(),
        repo: repo.clone(),
        auto_sync: true,
        data_saver: true,  // 默认开启省流
        ..Default::default()
    };
    save_github_config(&app, &updated);

    Ok(serde_json::json!({
        "success": true,
        "owner": owner,
        "repo": repo,
    }))
}

/// 配置 GitHub 同步（保留兼容，内部调用两阶段）
#[tauri::command]
pub async fn configure_github_sync(
    app: AppHandle,
    state: State<'_, AppState>,
    token: String,
    repo: String,
) -> AppResult<Value> {
    let api = crate::sync::github_api::GitHubApiClient::new(&state.http(), &token);
    let owner = api.validate_token().await?;

    match api.check_repository(&owner, &repo).await {
        Ok(_) => {}
        Err(error) if error.is_not_found() => api.create_repository(&repo).await?,
        Err(error) => return Err(error.into()),
    }

    let config = GitHubSyncConfig {
        token,
        owner: owner.clone(),
        repo: repo.clone(),
        auto_sync: true,
        data_saver: true,  // 默认开启省流
        ..Default::default()
    };
    save_github_config(&app, &config);

    Ok(serde_json::json!({
        "success": true,
        "owner": owner,
        "repo": repo,
    }))
}

/// 读取本地播放统计快照注入同步信封
fn local_stats_payload(state: &State<'_, AppState>) -> manager::SyncStatsPayload {
    let store = state.stats.lock();
    let (stats, buckets, cleared_at) = store.sync_snapshot();
    manager::SyncStatsPayload { stats, buckets, cleared_at }
}

fn build_local_sync_snapshot(
    app: &AppHandle,
    history_entries: Option<&[manager::SyncHistoryEntry]>,
    history_deletions: Option<&[manager::SyncHistoryDeletion]>,
    stats: manager::SyncStatsPayload,
) -> AppResult<(SyncData, u64)> {
    // 快照与 epoch 必须在同一把歌单锁内取得。否则等待全局同步锁期间的
    // 本地编辑会让旧快照搭配新 epoch，随后通过检查并覆盖刚保存的歌单
    let _playlist_guard = playlist::lock_io();
    let local_data = manager::build_local_sync_data(
        app,
        history_entries,
        history_deletions,
        Some(stats),
    )?;
    Ok((local_data, playlist::io_epoch()))
}

/// 把合并后的统计写回本地，并只保留本机分片，避免下轮上传重复累加他机增量
fn apply_merged_stats(app: &AppHandle, state: &State<'_, AppState>, merged: &SyncData) {
    let device_id = manager::get_or_create_device_id_pub(app);
    let mut store = state.stats.lock();
    store.apply_merged(
        &merged.playback_stats,
        &merged.playback_stat_buckets,
        merged.playback_stats_cleared_at,
        &device_id,
    );
    crate::stats::save(&store);
}

/// 执行 GitHub 同步
#[tauri::command]
pub async fn sync_github(
    app: AppHandle,
    state: State<'_, AppState>,
    history_entries: Option<Vec<manager::SyncHistoryEntry>>,
    history_deletions: Option<Vec<manager::SyncHistoryDeletion>>,
) -> AppResult<SyncResult> {
    let mut config = load_github_config(&app);
    if config.token.is_empty() {
        return Err(AppError::Api("GitHub sync not configured".into()));
    }

    let (local_data, playlist_epoch) = build_local_sync_snapshot(
        &app,
        history_entries.as_deref(),
        history_deletions.as_deref(),
        local_stats_payload(&state),
    )?;
    let outcome = manager::sync_github(
        &state.http(),
        &mut config,
        &local_data,
        playlist_epoch,
    )
    .await?;
    apply_merged_stats(&app, &state, &outcome.merged);
    save_github_config(&app, &config);
    // 仅本地数据确有变化时通知前端：App.vue 监听该事件后会防抖触发自动同步，
    // "Already up to date" 也无条件 emit 会形成 5s 自激同步环；
    // 有变化时事件照发，手动同步后的 UI 刷新能力不受影响
    if outcome.local_changed {
        let _ = app.emit("playlists-changed", ());
    }
    let _ = app.emit("playback-stats-changed", ());
    Ok(outcome.result)
}

/// 断开 GitHub 同步
#[tauri::command]
pub async fn disconnect_github_sync(app: AppHandle) -> AppResult<()> {
    save_github_config(&app, &GitHubSyncConfig::default());
    Ok(())
}


fn cloud_pref(account: &str, field: &str) -> String {
    format!("mov.{field}.{}", account.to_ascii_lowercase())
}
fn cloud_value(app: &AppHandle, account: &str, field: &str) -> Value {
    app.store(SYNC_STORE).ok().and_then(|s| s.get(cloud_pref(account, field))).unwrap_or_default()
}
fn set_cloud_value(app: &AppHandle, account: &str, field: &str, value: Value) -> AppResult<()> {
    let store = app.store(SYNC_STORE).map_err(|e| AppError::Other(e.to_string()))?;
    store.set(cloud_pref(account, field), value);
    store.save().map_err(|e| AppError::Other(e.to_string()))
}

async fn cloud_key_id(
    app: &AppHandle, client: &reqwest::Client, config: &WebDavSyncConfig,
) -> AppResult<Option<String>> {
    let url = format!("{MOV_CLOUD_SYNC_URL}/v1/auth/me");
    let body: Value = mov::send_with_fallback(&url, |target| {
        client
            .get(target)
            .basic_auth(&config.username, Some(&config.password))
            .timeout(std::time::Duration::from_secs(8))
    })
    .await?
    .error_for_status()?
    .json()
    .await?;
    let id = match body.get("keyId") {
        Some(Value::Null) => None,
        Some(Value::String(id)) if id.len() == 64 => Some(id.clone()),
        _ => {
            return Err(AppError::Api(
                crate::i18n::msg("请检查 Mov. 服务版本", "Please check the Mov. service version.")
                    .into(),
            ))
        }
    };
    let known = cloud_value(app, &config.username, "keyId");
    if !known.is_null() && known.as_str() != id.as_deref() {
        return Err(AppError::Crypto(
            crate::i18n::msg(
                "云端密钥状态异常，已暂停同步",
                "Unexpected cloud key state. Sync has been paused.",
            )
            .into(),
        ));
    }
    if id.is_some() && known.is_null() {
        set_cloud_value(app, &config.username, "keyId", serde_json::json!(id))?;
    }
    Ok(id)
}

fn require_cloud(config: &WebDavSyncConfig, account: &str) -> AppResult<()> {
    if !mov::official(&config.server_url) || config.username != account || config.password.is_empty() {
        return Err(AppError::Other(
            crate::i18n::msg("请先登录 Mov. 账号", "Please sign in to your Mov. account first.")
                .into(),
        ));
    }
    Ok(())
}

#[tauri::command]
pub async fn mov_cloud_key(
    app: AppHandle, state: State<'_, AppState>, account: String, code: String, create: bool,
) -> AppResult<()> {
    let config = load_webdav_config(&app);
    require_cloud(&config, &account)?;
    let vault = Vault::parse(&account, &code)?;
    let remote = cloud_key_id(&app, &state.http(), &config).await?;
    if let Some(id) = remote {
        if create || id != vault.fingerprint() { return Err(mov::locked_error()); }
    } else if !create {
        return Err(AppError::Crypto(
            crate::i18n::msg(
                "该账号尚未开启端到端加密",
                "End-to-end encryption is not enabled for this account.",
            )
            .into(),
        ));
    }
    require_cloud(&load_webdav_config(&app), &account)?;
    vault.save()
}

#[tauri::command]
pub async fn mov_handoff_choice(app: AppHandle, account: String, enabled: bool) -> AppResult<()> {
    require_cloud(&load_webdav_config(&app), &account)?;
    set_cloud_value(&app, &account, "handoff", enabled.into())
}

fn vault_status(app: &AppHandle, config: &WebDavSyncConfig) -> &'static str {
    if !mov::official(&config.server_url) { return "off" }
    let known = cloud_value(app, &config.username, "keyId");
    match Vault::load(&config.username) {
        Ok(Some(vault)) if known == vault.fingerprint() => "on",
        Ok(Some(_)) if known.is_null() => "pending",
        Ok(None) if known.is_null() => "off",
        _ => "locked"
    }
}

/// 获取 WebDAV 同步配置
#[tauri::command]
pub async fn get_webdav_sync_config(app: AppHandle) -> AppResult<Value> {
    let config = load_webdav_config(&app);
    let preferences = load_sync_preferences(&app);
    let auth_mode = if mov::official(&config.server_url) {
        cloud_value(&app, &config.username, "authMode")
            .as_str()
            .unwrap_or("legacy")
            .to_string()
    } else {
        "legacy".to_string()
    };
    Ok(serde_json::json!({
        "configured": !config.server_url.is_empty(),
        "authMode": auth_mode,
        "vault": vault_status(&app, &config),
        "handoff": mov::official(&config.server_url) && cloud_value(&app, &config.username, "handoff") == true,
        "serverUrl": config.server_url,
        "username": config.username,
        "basePath": config.base_path,
        "autoSync": config.auto_sync,
        "lastSyncTime": config.last_sync_time,
        "historyUpdateMode": preferences.history_update_mode,
    }))
}

/// 导出本机当前 Mov. 账号的 64 位备用恢复码（仅在用户主动查看时调用）
#[tauri::command]
pub async fn mov_cloud_export_recovery_code(app: AppHandle) -> AppResult<Option<String>> {
    let config = load_webdav_config(&app);
    if !mov::official(&config.server_url) || config.username.is_empty() || config.password.is_empty() {
        return Ok(None);
    }
    Ok(Vault::load(&config.username)?.map(|v| v.formatted_recovery_code()))
}

/// 将旧版 legacy 账号原地升级为密码派生端到端加密（e2ee-v2）
#[tauri::command]
pub async fn mov_cloud_upgrade_e2ee(
    app: AppHandle,
    state: State<'_, AppState>,
    current_password: String,
) -> AppResult<Value> {
    use crate::sync::argon2id;
    let config = load_webdav_config(&app);
    if !mov::official(&config.server_url) || config.username.is_empty() || config.password.is_empty() {
        return Err(AppError::Other(
            crate::i18n::msg("请先登录 Mov. 账号", "Please sign in to your Mov. account first.")
                .into(),
        ));
    }
    argon2id::validate_password_for_e2ee(&config.username, &current_password)?;
    let http = state.http();
    let remote_key_id = cloud_key_id(&app, &http, &config).await?;
    let remote_cred_key_id: Option<String> = {
        let me_url = format!("{MOV_CLOUD_SYNC_URL}/v1/auth/me");
        match mov::send_with_fallback(&me_url, |target| {
            http.get(target)
                .basic_auth(&config.username, Some(&config.password))
                .timeout(std::time::Duration::from_secs(8))
        })
        .await
        {
            Ok(resp) if resp.status().is_success() => resp
                .json::<Value>()
                .await
                .ok()
                .and_then(|v| v.get("credKeyId").and_then(|x| x.as_str()).map(String::from))
                .filter(|s| s.len() == 64),
            _ => None,
        }
    };
    let existing_vault = Vault::load(&config.username)?;
    let legacy_cred_vault = Vault::load_cred(&config.username)?;
    let mut needs_stale_cred_reset = false;
    let dek: [u8; 32] = if let Some(ref remote_id) = remote_key_id {
        let v = existing_vault.ok_or_else(|| {
            AppError::Crypto(
                crate::i18n::msg(
                    "请先输入原有 64 位恢复码解锁后再绑定到账号密码",
                    "Please unlock with your existing 64-character recovery code before binding it to your account password.",
                )
                .into(),
            )
        })?;
        if v.fingerprint() != *remote_id {
            return Err(mov::locked_error());
        }
        let mut raw = [0u8; 32];
        hex::decode_to_slice(v.recovery_code_hex(), &mut raw)
            .map_err(|_| mov::locked_error())?;
        raw
    } else if let Some(v) = existing_vault {
        if let Some(ref cred_id) = remote_cred_key_id {
            if v.fingerprint() != *cred_id {
                needs_stale_cred_reset = true;
            }
        }
        let mut raw = [0u8; 32];
        hex::decode_to_slice(v.recovery_code_hex(), &mut raw)
            .map_err(|_| mov::locked_error())?;
        raw
    } else if let Some(cv) = legacy_cred_vault.filter(|cv| {
        remote_cred_key_id.is_none() || remote_cred_key_id.as_deref() == Some(cv.fingerprint().as_str())
    }) {
        // 老版本未开启歌单加密但曾开启平台登录态同步：直接复用本机已有旧凭据密钥，无感统一为单 DEK
        let mut raw = [0u8; 32];
        hex::decode_to_slice(cv.recovery_code_hex(), &mut raw)
            .map_err(|_| mov::locked_error())?;
        raw
    } else {
        if remote_cred_key_id.is_some() {
            // 云端残留旧版凭据库且本机不持有旧密钥、歌单尚未加密：允许重置旧凭据库以完成升级
            needs_stale_cred_reset = true;
        }
        use rand::{rngs::OsRng, RngCore};
        let mut raw = [0u8; 32];
        OsRng.fill_bytes(&mut raw);
        raw
    };

    let account = config.username.trim().to_ascii_lowercase();
    let pw = current_password.clone();
    let kdf_params = argon2id::KdfParams::default();
    let kdf_salt = argon2id::random_kdf_salt_hex();
    let kdf_salt_for_task = kdf_salt.clone();
    let (auth_key_hex, wrapped_dek, dek_key_id) = tokio::task::spawn_blocking(move || -> AppResult<(String, String, String)> {
        let mut keys = argon2id::derive_e2ee_keys(&account, &pw, &kdf_salt_for_task, kdf_params)?;
        let wrapped = argon2id::wrap_dek_with_enc_key(&account, &keys.enc_key, &dek)?;
        keys.enc_key.fill(0);
        use sha2::{Digest, Sha256};
        let key_id = hex::encode(Sha256::digest(dek));
        Ok((keys.auth_key_hex, wrapped, key_id))
    })
    .await
    .map_err(|e| {
        AppError::Other(if crate::i18n::is_zh() {
            format!("密钥派生任务失败: {e}")
        } else {
            format!("Key derivation task failed: {e}")
        })
    })??;

    let payload = serde_json::json!({
        "currentPassword": current_password,
        "authKey": auth_key_hex,
        "kdfAlg": argon2id::E2EE_KDF_ALG,
        "kdfParams": kdf_params,
        "kdfSalt": kdf_salt,
        "dekKeyId": dek_key_id,
        "wrappedDek": wrapped_dek,
        "resetStaleCredentialVault": needs_stale_cred_reset,
    });
    let url = format!("{MOV_CLOUD_SYNC_URL}/v1/auth/upgrade-e2ee");
    let mut resp = mov::send_with_fallback(&url, |target| {
        http.post(target)
            .timeout(std::time::Duration::from_secs(15))
            .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
            .basic_auth(&config.username, Some(&config.password))
            .json(&payload)
    })
    .await?;
    let mut status = resp.status();
    let mut body: Value = resp.json().await.unwrap_or_else(|_| serde_json::json!({}));
    // 兼容尚未重新部署 resetStaleCredentialVault 的旧服务端：
    // 走到 409 说明密码已通过服务端校验且歌单未加密，仅被残留旧凭据库阻拦，此时清理旧凭据库后重试一次。
    if status == reqwest::StatusCode::CONFLICT
        && needs_stale_cred_reset
        && remote_key_id.is_none()
        && body["error"]
            .as_str()
            .map(|s| s.contains("凭据库"))
            .unwrap_or(false)
    {
        let clear_url = format!("{MOV_CLOUD_SYNC_URL}/v1/credentials");
        let cleared = mov::send_with_fallback(&clear_url, |target| {
            http.delete(target)
                .timeout(std::time::Duration::from_secs(10))
                .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
                .bearer_auth(&config.password)
        })
        .await;
        if matches!(cleared, Ok(r) if r.status().is_success()) {
            resp = mov::send_with_fallback(&url, |target| {
                http.post(target)
                    .timeout(std::time::Duration::from_secs(15))
                    .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
                    .basic_auth(&config.username, Some(&config.password))
                    .json(&payload)
            })
            .await?;
            status = resp.status();
            body = resp.json().await.unwrap_or_else(|_| serde_json::json!({}));
        }
    }
    if !status.is_success() {
        if status == reqwest::StatusCode::NOT_FOUND {
            return Err(AppError::Api(
                crate::i18n::msg(
                    "云同步服务端暂未支持在线开启加密，请等待服务端更新后再试",
                    "Cloud sync server does not support online encryption upgrade yet. Please try again after server update.",
                )
                .into(),
            ));
        }
        let msg = body["error"]
            .as_str()
            .filter(|s| !s.trim().is_empty())
            .map(String::from)
            .unwrap_or_else(|| {
                if crate::i18n::is_zh() {
                    format!("升级失败 (HTTP {})", status.as_u16())
                } else {
                    format!("Upgrade failed (HTTP {})", status.as_u16())
                }
            });
        return Err(AppError::Api(msg));
    }

    Vault::from_dek(&config.username, &dek).save()?;
    if needs_stale_cred_reset {
        let _ = Vault::forget_cred(&config.username);
    }
    set_cloud_value(&app, &config.username, "authMode", serde_json::json!(argon2id::E2EE_AUTH_MODE))?;
    Ok(serde_json::json!({
        "ok": true,
        "authMode": argon2id::E2EE_AUTH_MODE,
        "dekKeyId": dek_key_id,
    }))
}

/// Mov. 官方云同步账号注册/登录（无需手动配置 WebDAV）
/// 新注册账号默认使用密码派生端到端加密（Argon2id + HKDF + 随机 32 字节 DEK），原始密码永不上传。
#[tauri::command]
pub async fn mov_cloud_auth(
    app: AppHandle,
    state: State<'_, AppState>,
    mode: String,
    username: String,
    password: String,
    handoff: Option<bool>,
    recovery_code: Option<String>,
    auto_sync: Option<bool>,
    encrypt: Option<bool>,
) -> AppResult<Value> {
    use crate::sync::argon2id;
    let is_register = mode.eq_ignore_ascii_case("register");
    let trimmed_user = username.trim().to_string();
    let normalized_user = trimmed_user.to_ascii_lowercase();
    let http = state.http();

    let (payload, endpoint, local_dek_to_save, used_auth_mode, login_enc_key): (
        Value,
        &'static str,
        Option<[u8; 32]>,
        String,
        Option<[u8; 32]>,
    ) = if is_register {
        if encrypt == Some(false) {
            (
                serde_json::json!({
                    "username": trimmed_user,
                    "password": password,
                    "deviceName": "Mov. Desktop",
                    "platform": "desktop",
                }),
                "/v1/auth/register",
                None,
                "legacy".to_string(),
                None,
            )
        } else {
            argon2id::validate_password_for_e2ee(&trimmed_user, &password)?;
            let custom_dek = if let Some(ref code) = recovery_code {
                let v = Vault::parse(&normalized_user, code)?;
                let mut raw = [0u8; 32];
                hex::decode_to_slice(v.recovery_code_hex(), &mut raw).map_err(|_| {
                    AppError::Crypto(
                        crate::i18n::msg("恢复码格式无效", "Invalid recovery code format.").into(),
                    )
                })?;
                Some(raw)
            } else {
                None
            };
            let kdf_params = argon2id::KdfParams::default();
            let kdf_salt = argon2id::random_kdf_salt_hex();
            let acct = normalized_user.clone();
            let pw = password.clone();
            let salt_clone = kdf_salt.clone();
            let (auth_key_hex, wrapped_dek, dek, dek_key_id) = tokio::task::spawn_blocking(move || -> AppResult<(String, String, [u8; 32], String)> {
                let mut keys = argon2id::derive_e2ee_keys(&acct, &pw, &salt_clone, kdf_params)?;
                let dek = custom_dek.unwrap_or_else(|| {
                    use rand::{rngs::OsRng, RngCore};
                    let mut raw = [0u8; 32];
                    OsRng.fill_bytes(&mut raw);
                    raw
                });
                let wrapped = argon2id::wrap_dek_with_enc_key(&acct, &keys.enc_key, &dek)?;
                keys.enc_key.fill(0);
                use sha2::{Digest, Sha256};
                let key_id = hex::encode(Sha256::digest(dek));
                Ok((keys.auth_key_hex, wrapped, dek, key_id))
            })
            .await
            .map_err(|e| {
                AppError::Other(if crate::i18n::is_zh() {
                    format!("密钥派生任务失败: {e}")
                } else {
                    format!("Key derivation task failed: {e}")
                })
            })??;

            (
                serde_json::json!({
                    "username": trimmed_user,
                    "authMode": argon2id::E2EE_AUTH_MODE,
                    "authKey": auth_key_hex,
                    "kdfAlg": argon2id::E2EE_KDF_ALG,
                    "kdfParams": kdf_params,
                    "kdfSalt": kdf_salt,
                    "dekKeyId": dek_key_id,
                    "wrappedDek": wrapped_dek,
                    "deviceName": "Mov. Desktop",
                    "platform": "desktop",
                }),
                "/v1/auth/register",
                Some(dek),
                argon2id::E2EE_AUTH_MODE.to_string(),
                None,
            )
        }
    } else {
        // Login: query prelogin first to check whether account uses e2ee-v2 or legacy auth.
        let prelogin_url = format!("{MOV_CLOUD_SYNC_URL}/v1/auth/prelogin");
        let prelogin_body = serde_json::json!({ "username": trimmed_user });
        let pre_resp = mov::send_with_fallback(&prelogin_url, |target| {
            http.post(target)
                .timeout(std::time::Duration::from_secs(12))
                .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
                .json(&prelogin_body)
        })
        .await?;
        let pre_status = pre_resp.status();
        let pre_body: Value = pre_resp.json().await.unwrap_or_else(|_| serde_json::json!({}));
        if !pre_status.is_success() {
            let msg = pre_body["error"]
                .as_str()
                .filter(|s| !s.trim().is_empty())
                .map(String::from)
                .unwrap_or_else(|| {
                    if crate::i18n::is_zh() {
                        format!("登录失败 (HTTP {})", pre_status.as_u16())
                    } else {
                        format!("Sign-in failed (HTTP {})", pre_status.as_u16())
                    }
                });
            return Err(AppError::Api(msg));
        }

        let pre_mode = pre_body["authMode"].as_str().unwrap_or("legacy");
        if pre_mode == argon2id::E2EE_AUTH_MODE {
            let kdf_alg = pre_body["kdfAlg"].as_str().unwrap_or("");
            if kdf_alg != argon2id::E2EE_KDF_ALG {
                return Err(AppError::Crypto(
                    crate::i18n::msg(
                        "不支持的密钥派生算法，请升级 Mov.",
                        "Unsupported key derivation algorithm. Please update Mov.",
                    )
                    .into(),
                ));
            }
            let kdf_params: argon2id::KdfParams =
                serde_json::from_value(pre_body["kdfParams"].clone()).map_err(|_| {
                    AppError::Crypto(
                        crate::i18n::msg(
                            "服务器返回的密钥派生参数无效",
                            "Invalid key derivation parameters returned by server.",
                        )
                        .into(),
                    )
                })?;
            let kdf_salt = pre_body["kdfSalt"]
                .as_str()
                .filter(|s| s.len() == 32)
                .ok_or_else(|| {
                    AppError::Crypto(
                        crate::i18n::msg(
                            "服务器返回的密钥盐值无效",
                            "Invalid key salt returned by server.",
                        )
                        .into(),
                    )
                })?
                .to_string();
            let acct = normalized_user.clone();
            let pw = password.clone();
            let derived = tokio::task::spawn_blocking(move || {
                argon2id::derive_e2ee_keys(&acct, &pw, &kdf_salt, kdf_params)
            })
            .await
            .map_err(|e| {
                AppError::Other(if crate::i18n::is_zh() {
                    format!("密钥派生任务失败: {e}")
                } else {
                    format!("Key derivation task failed: {e}")
                })
            })??;
            (
                serde_json::json!({
                    "username": trimmed_user,
                    "authKey": derived.auth_key_hex,
                    "deviceName": "Mov. Desktop",
                    "platform": "desktop",
                }),
                "/v1/auth/login",
                None,
                argon2id::E2EE_AUTH_MODE.to_string(),
                Some(derived.enc_key),
            )
        } else {
            (
                serde_json::json!({
                    "username": trimmed_user,
                    "password": password,
                    "deviceName": "Mov. Desktop",
                    "platform": "desktop",
                }),
                "/v1/auth/login",
                None,
                "legacy".to_string(),
                None,
            )
        }
    };

    let auth_url = format!("{MOV_CLOUD_SYNC_URL}{endpoint}");
    let resp = mov::send_with_fallback(&auth_url, |target| {
        http.post(target)
            .timeout(std::time::Duration::from_secs(12))
            .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
            .json(&payload)
    })
    .await?;

    let status = resp.status();
    let body: Value = resp
        .json()
        .await
        .unwrap_or_else(|_| serde_json::json!({}));

    if !status.is_success() {
        let msg = body["error"]
            .as_str()
            .filter(|s| !s.trim().is_empty())
            .map(String::from)
            .unwrap_or_else(|| {
                if crate::i18n::is_zh() {
                    format!("登录失败 (HTTP {})", status.as_u16())
                } else {
                    format!("Sign-in failed (HTTP {})", status.as_u16())
                }
            });
        return Err(AppError::Api(msg));
    }

    let account = body["account"]
        .as_str()
        .or_else(|| body["username"].as_str())
        .unwrap_or(&normalized_user)
        .to_string();
    let display_name = body["username"].as_str().unwrap_or(&account).to_string();
    let token = body["token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| {
            AppError::Api(
                crate::i18n::msg("服务器未返回同步令牌", "Server did not return a sync token.")
                    .into(),
            )
        })?
        .to_string();
    let server_url = MOV_CLOUD_SYNC_URL.to_owned();
    let base_path = "dav".to_owned();
    if !body.get("keyId").is_some_and(|v| v.is_null() || v.is_string()) {
        return Err(AppError::Api(
            crate::i18n::msg("请检查 Mov. 服务版本", "Please check the Mov. service version.")
                .into(),
        ));
    }

    let resolved_auth_mode = body["authMode"].as_str().unwrap_or(&used_auth_mode).to_string();
    let mut final_dek_to_save = local_dek_to_save;
    if !is_register && resolved_auth_mode == argon2id::E2EE_AUTH_MODE {
        let enc_key = login_enc_key.ok_or_else(|| {
            AppError::Crypto(
                crate::i18n::msg(
                    "登录加密状态异常，请重试",
                    "Unexpected login encryption state. Please try again.",
                )
                .into(),
            )
        })?;
        let dek_key_id = body["dekKeyId"]
            .as_str()
            .filter(|s| s.len() == 64)
            .ok_or_else(|| {
                AppError::Crypto(
                    crate::i18n::msg(
                        "服务器未返回数据密钥指纹",
                        "Server did not return a data key fingerprint.",
                    )
                    .into(),
                )
            })?;
        let wrapped_dek = body["wrappedDek"]
            .as_str()
            .filter(|s| !s.is_empty())
            .ok_or_else(|| {
                AppError::Crypto(
                    crate::i18n::msg("服务器未返回数据密钥", "Server did not return a data key.")
                        .into(),
                )
            })?;
        if let Some(snapshot_key_id) = body["keyId"].as_str() {
            if !snapshot_key_id.eq_ignore_ascii_case(dek_key_id) {
                return Err(AppError::Crypto(
                    crate::i18n::msg(
                        "云端数据密钥与加密快照指纹不一致，已停止登录",
                        "Cloud data key does not match the encrypted snapshot fingerprint. Sign-in aborted.",
                    )
                    .into(),
                ));
            }
        }
        let dek = argon2id::unwrap_dek_with_enc_key(&account, &enc_key, wrapped_dek, dek_key_id)?;
        final_dek_to_save = Some(dek);
    }

    if let Some(mut dek) = final_dek_to_save {
        let save_res = Vault::from_dek(&account, &dek).save();
        dek.fill(0);
        save_res?;
    }

    set_cloud_value(&app, &account, "authMode", serde_json::json!(resolved_auth_mode))?;
    set_cloud_value(&app, &account, "keyId", body["keyId"].clone())?;
    set_cloud_value(&app, &account, "handoff", handoff.unwrap_or(false).into())?;

    let config = WebDavSyncConfig {
        server_url: server_url.clone(),
        username: account.clone(),
        password: token,
        base_path: base_path.clone(),
        auto_sync: auto_sync.unwrap_or(true),
        data_saver: true,
        ..Default::default()
    };
    save_webdav_config(&app, &config);

    Ok(serde_json::json!({
        "success": true,
        "authMode": resolved_auth_mode,
        "username": display_name,
        "account": account,
        "serverUrl": server_url,
        "basePath": base_path,
    }))
}

const HANDOFF_COVER_URL_MAX_LEN: usize = 1024;

fn sanitize_handoff_cover_url(url: Option<&str>) -> Option<String> {
    let trimmed = url?.trim();
    if trimmed.is_empty() || trimmed.len() > HANDOFF_COVER_URL_MAX_LEN {
        return None;
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("https://") || lower.starts_with("http://") {
        Some(trimmed.to_string())
    } else {
        None
    }
}

fn find_local_playlist_cover_fallback(song: &SyncSong) -> Option<String> {
    use crate::library::playlist::PlaylistStore;
    let playlists_path = crate::fsutil::user_data_dir().join("playlists.json");
    let store = PlaylistStore::load_strict(&playlists_path).ok()?;
    let target_key = song.identity().stable_key();
    let target_channel = song.channel_id.as_deref().map(str::to_ascii_lowercase);
    let target_audio = song.audio_id.as_deref().filter(|s| !s.trim().is_empty());

    for playlist in &store.playlists {
        for track in &playlist.tracks {
            let candidate_cover = sanitize_handoff_cover_url(track.cover_url.as_deref());
            let Some(cover) = candidate_cover else {
                continue;
            };
            if track.playlist_key.as_deref() == Some(target_key.as_str()) {
                return Some(cover);
            }
            if let Some(payload) = track.sync_payload.as_ref() {
                if payload.identity().stable_key() == target_key {
                    return Some(cover);
                }
                if let (Some(ch), Some(aid)) = (target_channel.as_deref(), target_audio) {
                    let p_ch = payload.channel_id.as_deref().map(str::to_ascii_lowercase);
                    if p_ch.as_deref() == Some(ch) && payload.audio_id.as_deref() == Some(aid) {
                        return Some(cover);
                    }
                }
            }
            if let (Some(ch), Some(aid)) = (target_channel.as_deref(), target_audio) {
                let expected_id = format!("{ch}:{aid}");
                if track.id.eq_ignore_ascii_case(&expected_id) {
                    return Some(cover);
                }
            }
        }
    }
    None
}

/// 退出 Mov. 官方云同步账号（吊销远端会话令牌并清除本地同步配置）
/// Keep the account token and 64-bit Android song IDs out of JavaScript.
#[tauri::command]
pub async fn mov_playback(
    app: AppHandle,
    state: State<'_, AppState>,
    account: String,
    update: Option<Value>,
    track: Option<crate::state::TrackInfo>,
) -> AppResult<Value> {
    let config = load_webdav_config(&app);
    if cloud_value(&app, &account, "handoff") != true || !config.auto_sync || !mov::official(&config.server_url)
        || config.username != account || config.password.is_empty()
    {
        return Err(AppError::Other("Mov playback disabled".into()));
    }
    let url = format!("{MOV_CLOUD_SYNC_URL}/v1/playback");
    let client = state.http();
    let vault = Vault::load(&account)?;
    let remote = cloud_key_id(&app, &client, &config).await?;
    if vault.as_ref().map(Vault::fingerprint) != remote {
        return Err(mov::locked_error());
    }
    if cloud_value(&app, &account, "handoff") != true {
        return Err(AppError::Other("Mov playback disabled".into()));
    }
    let put_payload = if let Some(mut payload) = update {
        let track = track.ok_or_else(|| AppError::Other("Missing track".into()))?;
        if track.source == crate::state::TrackSource::Local {
            return Err(AppError::Other("Local track".into()));
        }
        let fallback_track_cover = track.cover_url.clone();
        let song = manager::tracks_to_sync_songs_pub(&[track]).pop()
            .ok_or_else(|| AppError::Other("Unsupported track".into()))?;
        let cover_url = sanitize_handoff_cover_url(song.custom_cover_url.as_deref())
            .or_else(|| sanitize_handoff_cover_url(Some(song.cover_url.as_str())))
            .or_else(|| sanitize_handoff_cover_url(fallback_track_cover.as_deref()));
        let mut song_json = serde_json::json!({
            "id": song.id, "albumId": song.album_id, "name": song.name,
            "artist": song.artist, "album": song.album, "durationMs": song.duration_ms,
            "channelId": song.channel_id, "audioId": song.audio_id, "subAudioId": song.sub_audio_id,
            "mediaUri": song.media_uri.split('?').next().filter(|s| s.starts_with("ytmusic://video/")),
        });
        if let Some(cover) = cover_url {
            song_json["coverUrl"] = Value::String(cover);
        }
        payload["song"] = song_json;
        if let Some(key) = &vault { payload = key.seal_playback(&payload)?; }
        Some(payload)
    } else {
        None
    };
    let response = mov::send_with_fallback(&url, |target| {
        let request = if let Some(ref payload) = put_payload {
            client.put(target).json(payload)
        } else {
            client.get(target)
        };
        request
            .timeout(std::time::Duration::from_secs(8))
            .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
            .basic_auth(&config.username, Some(&config.password))
    })
    .await?;
    if response.status() != reqwest::StatusCode::CONFLICT {
        response.error_for_status_ref()?;
    }
    let mut body: Value = response.json().await?;
    if let Some(playback) = body.get_mut("playback").filter(|p| p.is_object()) {
        if let Some(key) = &vault { *playback = key.open_playback(playback)?; }
        let mut song: SyncSong = serde_json::from_value(playback["song"].take())?;
        song.cover_url = sanitize_handoff_cover_url(Some(song.cover_url.as_str())).unwrap_or_default();
        song.custom_cover_url = sanitize_handoff_cover_url(song.custom_cover_url.as_deref());
        if song.cover_url.is_empty() && song.custom_cover_url.is_none() {
            if let Some(fallback_cover) = find_local_playlist_cover_fallback(&song) {
                song.cover_url = fallback_cover;
            }
        }
        let mut track = serde_json::to_value(manager::sync_song_to_track_pub(&song))?;
        // SyncSong normally emits JSON numbers, which lose precision in the webview.
        track["sync_payload"]["id"] = Value::String(song.id);
        track["sync_payload"]["albumId"] = Value::String(song.album_id);
        playback["track"] = track;
    }
    Ok(body)
}

#[tauri::command]
pub async fn mov_cloud_logout(app: AppHandle, state: State<'_, AppState>) -> AppResult<()> {
    let config = load_webdav_config(&app);
    if mov::official(&config.server_url) && !config.password.is_empty() {
        set_cloud_value(&app, &config.username, "handoff", false.into())?;
        mov::forget(&config.username)?;
        let _ = Vault::forget_cred(&config.username);
        let http = state.http();
        let logout_url = format!("{MOV_CLOUD_SYNC_URL}/v1/auth/logout");
        let _ = mov::send_with_fallback(&logout_url, |target| {
            http.post(target)
                .timeout(std::time::Duration::from_secs(6))
                .header(reqwest::header::USER_AGENT, MOV_CLOUD_USER_AGENT)
                .basic_auth(&config.username, Some(&config.password))
        })
        .await;
    }
    save_webdav_config(&app, &WebDavSyncConfig::default());
    Ok(())
}

/// 配置 WebDAV 同步
#[tauri::command]
pub async fn configure_webdav_sync(
    app: AppHandle,
    state: State<'_, AppState>,
    server_url: String,
    username: String,
    password: String,
    base_path: Option<String>,
) -> AppResult<Value> {
    let server_url = mov::canonical(&server_url).to_string();
    let bp = base_path.unwrap_or_default();
    let api = crate::sync::webdav_api::WebDavApiClient::new(
        &state.http(), &server_url, &username, &password, &bp,
    );
    api.validate_connection().await?;

    let config = WebDavSyncConfig {
        server_url: server_url.clone(),
        username,
        password,
        base_path: bp,
        auto_sync: true,
        ..Default::default()
    };
    save_webdav_config(&app, &config);

    Ok(serde_json::json!({
        "success": true,
        "serverUrl": server_url,
    }))
}

/// 执行 WebDAV 同步
#[tauri::command]
pub async fn sync_webdav(
    app: AppHandle,
    state: State<'_, AppState>,
    history_entries: Option<Vec<manager::SyncHistoryEntry>>,
    history_deletions: Option<Vec<manager::SyncHistoryDeletion>>,
) -> AppResult<SyncResult> {
    let mut config = load_webdav_config(&app);
    if config.server_url.is_empty() {
        return Err(AppError::Api("WebDAV sync not configured".into()));
    }

    let (local_data, playlist_epoch) = build_local_sync_snapshot(
        &app,
        history_entries.as_deref(),
        history_deletions.as_deref(),
        local_stats_payload(&state),
    )?;
    let (vault, remote) = if mov::official(&config.server_url) {
        let remote = cloud_key_id(&app, &state.http(), &config).await?;
        let key = Vault::load(&config.username)?;
        if remote.is_some() && key.as_ref().map(Vault::fingerprint) != remote {
            return Err(mov::locked_error());
        }
        (key, remote)
    } else { (None, None) };
    let key_id = vault.as_ref().map(Vault::fingerprint);
    let outcome = manager::sync_webdav(
        &state.http(),
        &mut config, vault, remote.is_some(),
        &local_data,
        playlist_epoch,
    )
    .await?;
    let latest = load_webdav_config(&app);
    if latest.server_url != config.server_url || latest.username != config.username || latest.password != config.password {
        return Err(AppError::Other(
            crate::i18n::msg("同步账号已切换", "Sync account has changed.").into(),
        ));
    }
    if let Some(id) = key_id {
        set_cloud_value(&app, &config.username, "keyId", id.into())?;
    }
    config.auto_sync = latest.auto_sync;
    apply_merged_stats(&app, &state, &outcome.merged);
    save_webdav_config(&app, &config);
    // 与 sync_github 同理：无本地变化不 emit，消除自激同步环
    if outcome.local_changed {
        let _ = app.emit("playlists-changed", ());
    }
    let _ = app.emit("playback-stats-changed", ());
    Ok(outcome.result)
}

/// 更新 GitHub 同步子设置（不影响 token/owner/repo）
#[tauri::command]
pub async fn update_github_sync_settings(
    app: AppHandle,
    auto_sync: Option<bool>,
    data_saver: Option<bool>,
    silent_failures: Option<bool>,
    history_update_mode: Option<String>,
) -> AppResult<()> {
    let mut config = load_github_config(&app);
    if config.token.is_empty() {
        return Err(AppError::Api("GitHub sync not configured".into()));
    }
    if let Some(v) = auto_sync { config.auto_sync = v; }
    if let Some(v) = data_saver { config.data_saver = v; }
    if let Some(v) = silent_failures { config.silent_failures = v; }
    if let Some(v) = history_update_mode {
        let normalized = normalize_history_update_mode(&v);
        config.history_update_mode = normalized.clone();
        save_sync_preferences(&app, &SyncPreferencesConfig {
            history_update_mode: normalized,
        });
    }
    save_github_config(&app, &config);
    Ok(())
}

/// 更新 WebDAV 同步子设置
#[tauri::command]
pub async fn update_webdav_sync_settings(
    app: AppHandle,
    auto_sync: Option<bool>,
) -> AppResult<()> {
    let mut config = load_webdav_config(&app);
    if config.server_url.is_empty() {
        return Err(AppError::Api("WebDAV sync not configured".into()));
    }
    if let Some(v) = auto_sync { config.auto_sync = v; }
    save_webdav_config(&app, &config);
    Ok(())
}

/// 清除应用缓存（音频/图片缓存目录 + app_data_dir 下的临时缓存子目录）
#[tauri::command]
pub async fn clear_app_cache(app: AppHandle) -> AppResult<Value> {
    let mut cleared: u64 = 0;
    let mut failed: u64 = 0;

    // 清理 app_cache_dir
    if let Ok(cache_dir) = app.path().app_cache_dir() {
        let (c, f) = clear_directory_contents(&cache_dir);
        cleared += c;
        failed += f;
    }

    // 清理 app_data_dir 下的缓存子目录（covers, temp 等）
    if let Ok(data_dir) = app.path().app_data_dir() {
        for sub in &["covers", "temp", "cache", "thumbnails"] {
            let sub_dir = data_dir.join(sub);
            if sub_dir.exists() && sub_dir.is_dir() {
                let (c, f) = clear_directory_contents(&sub_dir);
                cleared += c;
                failed += f;
            }
        }
    }

    log::info!(target: "sync", "clear_app_cache: cleared {} bytes, {} failures", cleared, failed);
    Ok(serde_json::json!({ "clearedBytes": cleared, "failedCount": failed }))
}

/// 清除目录下所有内容，返回 (cleared_bytes, failed_count)
fn clear_directory_contents(dir: &std::path::Path) -> (u64, u64) {
    let mut cleared: u64 = 0;
    let mut failed: u64 = 0;
    if let Ok(entries) = std::fs::read_dir(dir) {
        for entry in entries.flatten() {
            let path = entry.path();
            if path.is_file() {
                let size = entry.metadata().map(|m| m.len()).unwrap_or(0);
                if std::fs::remove_file(&path).is_ok() {
                    cleared += size;
                } else {
                    failed += 1;
                }
            } else if path.is_dir() {
                if let Ok(size) = dir_size(&path) { cleared += size; }
                if std::fs::remove_dir_all(&path).is_err() {
                    failed += 1;
                }
            }
        }
    }
    (cleared, failed)
}

fn dir_size(path: &std::path::Path) -> std::io::Result<u64> {
    let mut total = 0;
    for entry in std::fs::read_dir(path)? {
        let entry = entry?;
        let meta = entry.metadata()?;
        if meta.is_file() {
            total += meta.len();
        } else if meta.is_dir() {
            total += dir_size(&entry.path())?;
        }
    }
    Ok(total)
}

/// 导出播放列表为 JSON（Android BackupData 兼容格式）
#[tauri::command]
pub async fn export_playlists(app: AppHandle) -> AppResult<Value> {
    use crate::library::playlist::PlaylistStore;
    let playlists_path = crate::fsutil::user_data_dir().join("playlists.json");
    let store = PlaylistStore::load_strict(&playlists_path)?;

    // 转换为 SyncPlaylist 格式（Android 兼容）
    let sync_playlists: Vec<crate::sync::models::SyncPlaylist> = store.playlists.iter().map(|pl| {
        crate::sync::models::SyncPlaylist {
            id: pl.id.to_string(),
            name: pl.name.clone(),
            songs: crate::sync::manager::tracks_to_sync_songs_pub(&pl.tracks),
            created_at: pl.modified_at as i64,
            modified_at: pl.modified_at as i64,
            is_deleted: false,
            song_order_version: 1,
            custom_cover_url: crate::sync::models::normalize_sync_playlist_cover_url(pl.custom_cover_url.as_deref()),
            custom_cover_updated_at: pl.custom_cover_updated_at as i64,
        }
    }).collect();

    let backup_data = serde_json::json!({
        "version": "2.0",
        "timestamp": chrono::Utc::now().timestamp_millis(),
        "exportDate": chrono::Utc::now().format("%Y-%m-%d_%H-%M-%S").to_string(),
        "playlists": sync_playlists,
    });

    let json_data = serde_json::to_string_pretty(&backup_data)
        .map_err(|e| AppError::Other(format!("Serialize failed: {}", e)))?;

    let Some(path) = pick_file_path(&app, Some("mov-playlists.json".into())).await? else {
        return Ok(dialog_cancelled());
    };
    std::fs::write(&path, &json_data)
        .map_err(|e| AppError::Other(format!("Write failed: {}", e)))?;
    Ok(serde_json::json!({ "success": true, "count": store.playlists.len() }))
}

/// 弹出文件对话框，且不占住 async 运行时
///
/// `blocking_save_file` / `blocking_pick_file` 会一直阻塞到用户选完，
/// 可能是几分钟。直接在 `#[tauri::command] async fn` 里调用等于霸占一个
/// tokio worker，插件文档也明确警告这么用会死锁。挪到阻塞线程池里执行。
///
/// 返回的 `FilePath` 可能是 `Url`（`file://`、Android `content://`），
/// `as_path()` 对它返回 `None`——之前那里直接 unwrap，用户从虚拟位置选文件
/// 就会 panic。`into_path()` 能把 `file://` 正确还原成路径。
async fn pick_file_path(
    app: &AppHandle,
    save_as: Option<String>,
) -> AppResult<Option<std::path::PathBuf>> {
    use tauri_plugin_dialog::DialogExt;

    let dialog = app.dialog().clone();
    let picked = tauri::async_runtime::spawn_blocking(move || {
        let builder = dialog.file().add_filter("JSON", &["json"]);
        match save_as {
            Some(name) => builder.set_file_name(name).blocking_save_file(),
            None => builder.blocking_pick_file(),
        }
    })
    .await
    .map_err(|error| AppError::Other(format!("File dialog failed: {error}")))?;

    let Some(picked) = picked else {
        return Ok(None);
    };
    picked
        .into_path()
        .map(Some)
        .map_err(|error| AppError::Other(format!("Unsupported file location: {error}")))
}

/// 取消选择时统一的返回体，避免各处自己拼 JSON 拼歪
fn dialog_cancelled() -> Value {
    serde_json::json!({ "success": false, "reason": "cancelled" })
}

/// 合并导入歌单到本地快照（修复 SY-1）
///
/// 旧实现把导入的歌单当作全量集合直接喂给 save_synced_playlists，而后者会以
/// merged.playlists 全量替换 store.playlists、以 merged.favorite_playlists 覆盖
/// favorites 文件、以 merged.playlist_song_deletions 覆盖删除墓碑——传入的
/// SyncData 除 playlists 外全为空，于是本地独有歌单 / 收藏 / 删除墓碑被一并清空。
///
/// 正确语义：以本地完整快照为基底，导入项按身份（sync id / 名称）覆盖匹配项，
/// 本地独有歌单必须保留；导入不传播删除墓碑，避免误删本地歌单。
fn build_import_merged_playlists(
    app: &AppHandle,
    imported: Vec<crate::sync::models::SyncPlaylist>,
) -> AppResult<crate::sync::models::SyncData> {
    let mut merged = crate::sync::manager::build_local_sync_data(app, None, None, None)?;
    for imp in imported {
        if imp.is_deleted {
            continue;
        }
        let pos = merged
            .playlists
            .iter()
            .position(|p| !p.is_deleted && (p.id == imp.id || p.name == imp.name));
        match pos {
            Some(i) => merged.playlists[i] = imp,
            None => merged.playlists.push(imp),
        }
    }
    Ok(merged)
}

/// 导入播放列表 JSON（兼容 Android BackupData 和 Desktop 两种格式）
#[tauri::command]
pub async fn import_playlists(app: AppHandle) -> AppResult<Value> {
    use crate::library::playlist::{PlaylistStore, Playlist};
    use crate::sync::models::SyncPlaylist;
    use crate::sync::manager::save_synced_playlists;
    let Some(path) = pick_file_path(&app, None).await? else {
        return Ok(dialog_cancelled());
    };
    {
            let data = std::fs::read_to_string(&path)
                .map_err(|e| AppError::Other(format!("Read failed: {}", e)))?;

            let parsed: serde_json::Value = serde_json::from_str(&data)
                .map_err(|e| AppError::Other(format!("Parse failed: {}", e)))?;

            // 检测格式：Android BackupData 有 "playlists" 顶层数组（每项有 "songs"）
            //           Desktop 格式是直接的 Playlist 数组（每项有 "tracks"）
            let count;

            if parsed.is_object() && parsed.get("playlists").is_some() {
                // Android BackupData 格式：{ version, playlists: [SyncPlaylist] }
                let sync_playlists: Vec<SyncPlaylist> = serde_json::from_value(
                    parsed["playlists"].clone()
                ).map_err(|e| AppError::Other(format!("Parse sync playlists: {}", e)))?;
                count = sync_playlists.len();

                // 并入本地快照后回写：保留本地独有歌单 / 收藏 / 删除墓碑（修复 SY-1）
                let sync_data = build_import_merged_playlists(&app, sync_playlists)?;
                save_synced_playlists(&sync_data)?;
            } else if parsed.is_array() {
                // 尝试 Desktop 格式
                if let Ok(imported) = serde_json::from_value::<Vec<Playlist>>(parsed.clone()) {
                    count = imported.len();
                    let playlists_path = crate::fsutil::user_data_dir().join("playlists.json");
                    let mut store = PlaylistStore::load_strict(&playlists_path)?;
                    for pl in imported {
                        if !store.playlists.iter().any(|p| p.name == pl.name) {
                            store.playlists.push(pl);
                        }
                    }
                    store.save(&playlists_path)?;
                } else {
                    // 可能是 SyncPlaylist 数组（无外层包装）
                    let sync_playlists: Vec<SyncPlaylist> = serde_json::from_value(parsed)
                        .map_err(|e| AppError::Other(format!("Parse playlists array: {}", e)))?;
                    count = sync_playlists.len();
                    // 并入本地快照后回写（修复 SY-1）
                    let sync_data = build_import_merged_playlists(&app, sync_playlists)?;
                    save_synced_playlists(&sync_data)?;
                }
            } else {
                return Err(AppError::Other("Unrecognized playlist format".into()));
            }

            let _ = app.emit("playlists-changed", ());
            Ok(serde_json::json!({ "success": true, "imported": count }))
    }
}

/// 导出 PC 配置文件，配置中包含登录凭据和同步密钥
#[tauri::command]
pub async fn export_config(
    app: AppHandle,
    state: State<'_, AppState>,
    settings: AppSettings,
    listen_together_user_uuid: String,
) -> AppResult<Value> {
    let auth = state.auth.lock().clone();
    let preferences = load_sync_preferences(&app);
    let mut github = load_github_config(&app);
    github.history_update_mode = preferences.history_update_mode.clone();
    let webdav = load_webdav_config(&app);
    let config = DesktopConfigFile {
        kind: CONFIG_FILE_KIND.into(),
        format_version: CONFIG_FILE_VERSION,
        platform: "pc".into(),
        platform_name: "Mov. Desktop".into(),
        exported_at: chrono::Utc::now().timestamp_millis(),
        listen_together: Some(ConfigListenTogether {
            user_uuid: listen_together_user_uuid,
            server_url: settings.lt_server_url.clone(),
            nickname: settings.lt_nickname.clone(),
            allow_member_control: settings.lt_allow_member_control,
            auto_pause_on_member_change: settings.lt_auto_pause_on_member_change,
            share_audio_links: settings.lt_share_audio_links,
        }),
        language: Some(ConfigLanguage { code: settings.locale.clone() }),
        settings,
        auth: Some(auth),
        github_sync: Some(ConfigGitHubSync::from(&github)),
        webdav_sync: Some(ConfigWebDavSync::from(&webdav)),
        sync_preferences: Some(ConfigSyncPreferences::from(&preferences)),
    };
    let content = serde_json::to_string_pretty(&config)
        .map_err(|e| AppError::Other(format!("Serialize config failed: {}", e)))?;
    let file_name = format!(
        "mov-desktop-config-{}.json",
        chrono::Utc::now().format("%Y%m%d-%H%M%S")
    );
    let path = pick_file_path(&app, Some(file_name)).await?;

    match path {
        Some(path) => {
            std::fs::write(&path, content)
                .map_err(|e| AppError::Other(format!("Write config failed: {}", e)))?;
            Ok(serde_json::json!({
                "success": true,
                "platform": "pc",
                "platformName": "Mov. Desktop",
            }))
        }
        None => Ok(serde_json::json!({ "success": false, "reason": "cancelled" })),
    }
}

/// 导入 PC 配置文件并恢复设置、登录状态和同步配置
#[tauri::command]
pub async fn import_config(app: AppHandle, state: State<'_, AppState>) -> AppResult<Value> {
    let Some(file_path) = pick_file_path(&app, None).await? else {
        return Ok(dialog_cancelled());
    };
    let file_path = file_path.as_path();
    let metadata = std::fs::metadata(file_path)
        .map_err(|e| AppError::Other(format!("Read config metadata failed: {}", e)))?;
    if metadata.len() > 2 * 1024 * 1024 {
        return Err(AppError::Other("Config file is too large".into()));
    }
    let content = std::fs::read_to_string(file_path)
        .map_err(|e| AppError::Other(format!("Read config failed: {}", e)))?;
    let payload: DesktopConfigFile = serde_json::from_str(&content)
        .map_err(|e| AppError::Other(format!("Parse config failed: {}", e)))?;
    if !matches!(payload.kind.as_str(), CONFIG_FILE_KIND | LEGACY_CONFIG_FILE_KIND)
        || (payload.format_version != 0 && payload.format_version > CONFIG_FILE_VERSION)
        || payload.platform != "pc"
    {
        return Err(AppError::Other("Unsupported config file".into()));
    }

    let imported_listen_together = payload.listen_together;
    let imported_language = payload.language;
    let mut settings = payload.settings;
    if let Some(language) = imported_language.as_ref().filter(|language| !language.code.is_empty()) {
        settings.locale = language.code.clone();
    }
    if let Some(listen_together) = imported_listen_together.as_ref() {
        if !listen_together.server_url.is_empty() {
            settings.lt_server_url = listen_together.server_url.clone();
        }
        settings.lt_nickname = listen_together.nickname.clone();
        settings.lt_allow_member_control = listen_together.allow_member_control;
        settings.lt_auto_pause_on_member_change = listen_together.auto_pause_on_member_change;
        settings.lt_share_audio_links = listen_together.share_audio_links;
    }
    let settings = store::save_settings(&app, settings)?;
    state.rebuild_http(settings.bypass_proxy);

    if let Some(imported_auth) = payload.auth {
        let mut auth = state.auth.lock();
        let previous_auth = auth.clone();
        for platform in ["netease", "bilibili", "youtube"] {
            crate::auth::cookies::expire_platform_cookies(
                &state.cookie_jar,
                &previous_auth,
                platform,
            );
        }
        *auth = imported_auth;
        crate::auth::cookies::inject_all(&state.cookie_jar, &auth);
        crate::auth::cookies::save_auth(&app, &auth);
    }
    let legacy_history_mode = payload
        .github_sync
        .as_ref()
        .map(|github| github.history_update_mode.clone());
    if let Some(preferences) = payload.sync_preferences {
        save_sync_preferences(&app, &preferences.into_config());
    } else if let Some(mode) = legacy_history_mode {
        save_sync_preferences(&app, &SyncPreferencesConfig {
            history_update_mode: normalize_history_update_mode(&mode),
        });
    }
    if let Some(github) = payload.github_sync {
        save_github_config(&app, &github.into_config());
    }
    if let Some(webdav) = payload.webdav_sync {
        save_webdav_config(&app, &webdav.into_config());
    }

    Ok(serde_json::json!({
        "success": true,
        "settings": settings,
        "listenTogetherUserUuid": imported_listen_together
            .map(|listen_together| listen_together.user_uuid)
            .unwrap_or_default(),
        "platform": "pc",
    }))
}

/// 断开 WebDAV 同步
#[tauri::command]
pub async fn disconnect_webdav_sync(app: AppHandle) -> AppResult<()> {
    save_webdav_config(&app, &WebDavSyncConfig::default());
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::{
        github_config_store_value, webdav_config_store_value, ConfigGitHubSync,
        ConfigSyncPreferences, ConfigWebDavSync, DesktopConfigFile, CONFIG_FILE_KIND,
        CONFIG_FILE_VERSION,
    };
    use crate::auth::state::AuthState;
    use crate::settings::store::AppSettings;
    use crate::sync::models::{GitHubSyncConfig, SyncPreferencesConfig, WebDavSyncConfig};

    #[test]
    fn github_store_value_excludes_token() {
        let config = GitHubSyncConfig {
            token: "secret-token".into(),
            owner: "owner".into(),
            repo: "repo".into(),
            ..Default::default()
        };
        let value = github_config_store_value(&config);

        assert!(value.get("token").is_none());
        assert!(serde_json::to_value(&config).unwrap().get("token").is_none());
        assert_eq!(value["owner"], "owner");
    }

    #[test]
    fn webdav_store_value_excludes_password() {
        let config = WebDavSyncConfig {
            server_url: "https://dav.example.test".into(),
            username: "user".into(),
            password: "secret-password".into(),
            ..Default::default()
        };
        let value = webdav_config_store_value(&config);

        assert!(value.get("password").is_none());
        assert!(serde_json::to_value(&config).unwrap().get("password").is_none());
        assert_eq!(value["serverUrl"], "https://dav.example.test");
    }

    #[test]
    fn desktop_config_marks_pc_and_contains_sensitive_sections() {
        let value = serde_json::to_value(DesktopConfigFile {
            kind: CONFIG_FILE_KIND.into(),
            format_version: CONFIG_FILE_VERSION,
            platform: "pc".into(),
            platform_name: "Mov. Desktop".into(),
            exported_at: 1,
            settings: AppSettings::default(),
            listen_together: Some(Default::default()),
            language: Some(Default::default()),
            auth: Some(AuthState::default()),
            github_sync: Some(ConfigGitHubSync { token: "token".into(), ..Default::default() }),
            webdav_sync: Some(ConfigWebDavSync { password: "password".into(), ..Default::default() }),
            sync_preferences: Some(ConfigSyncPreferences::default()),
        })
        .unwrap();

        assert_eq!(value["platform"], "pc");
        assert_eq!(value["platformName"], "Mov. Desktop");
        assert_eq!(value["githubSync"]["token"], "token");
        assert_eq!(value["webdavSync"]["password"], "password");
    }

    #[test]
    fn sync_preferences_store_value_uses_canonical_mode() {
        let value = super::sync_preferences_store_value(&SyncPreferencesConfig {
            history_update_mode: "EVERY_15_MINUTES".into(),
        });

        assert_eq!(value["historyUpdateMode"], "every_15_minutes");
    }

    #[test]
    fn sanitize_handoff_cover_url_filters_non_http_and_oversized_values() {
        assert_eq!(
            super::sanitize_handoff_cover_url(Some("  https://i0.hdslb.com/bfs/archive/demo.jpg ")).as_deref(),
            Some("https://i0.hdslb.com/bfs/archive/demo.jpg"),
        );
        assert_eq!(
            super::sanitize_handoff_cover_url(Some("http://p1.music.126.net/cover.jpg")).as_deref(),
            Some("http://p1.music.126.net/cover.jpg"),
        );
        assert!(super::sanitize_handoff_cover_url(Some("")).is_none());
        assert!(super::sanitize_handoff_cover_url(Some("file:///C:/cover.jpg")).is_none());
        assert!(super::sanitize_handoff_cover_url(Some("data:image/png;base64,AAAA")).is_none());
        let oversized = format!("https://example.com/{}", "a".repeat(super::HANDOFF_COVER_URL_MAX_LEN));
        assert!(super::sanitize_handoff_cover_url(Some(&oversized)).is_none());
    }
}
