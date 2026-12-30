use super::client::QqMusicClient;
use crate::error::{AppError, AppResult};
use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use tokio::sync::Mutex;

const MASK: [u8; 20] = [
    89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179,
];
static SESSION: Mutex<()> = Mutex::const_new(());

fn sign(body: &str) -> String {
    let digest = Sha1::digest(body.as_bytes());
    let hex = format!("{digest:x}");
    let part = |indices: &[usize]| {
        indices
            .iter()
            .map(|&i| hex.as_bytes()[i] as char)
            .collect::<String>()
    };
    let bytes: Vec<_> = digest.iter().zip(MASK).map(|(a, b)| a ^ b).collect();
    let middle: String = STANDARD
        .encode(bytes)
        .chars()
        .filter(char::is_ascii_alphanumeric)
        .collect();
    format!(
        "zzc{}{}{}",
        part(&[23, 14, 6, 36, 16, 7, 19]),
        middle,
        part(&[16, 1, 32, 12, 19, 27, 8, 5])
    )
    .to_ascii_lowercase()
}

pub fn field(v: &Value, k: &str) -> String {
    match &v[k] {
        Value::Number(n) => n.to_string(),
        Value::String(s) => s.trim().to_owned(),
        _ => String::new(),
    }
}
fn first(v: &Value, keys: &[&str]) -> String {
    keys.iter()
        .map(|k| field(v, k))
        .find(|s| !s.is_empty())
        .unwrap_or_default()
}
fn now() -> i64 {
    chrono::Utc::now().timestamp()
}

fn parse(raw: &str) -> AppResult<Value> {
    let v: Value = if raw.trim_start().starts_with('{') {
        serde_json::from_str(raw).map_err(|_| AppError::Api("QQ credential JSON".into()))?
    } else {
        raw.split(';')
            .filter_map(|s| s.trim().split_once('='))
            .map(|(k, v)| (k.to_string(), json!(v)))
            .collect()
    };
    let id = first(&v, &["musicid", "str_musicid", "wxuin", "uin"]);
    let id = id.trim_start_matches('o').trim_start_matches('0');
    let key = first(&v, &["musickey", "qqmusic_key", "qm_keyst", "wxkey"]);
    if id.parse::<u64>().unwrap_or_default() == 0
        || key.is_empty()
        || !key.bytes().all(|b| b.is_ascii_graphic() && b != b';')
    {
        return Err(AppError::Api("QQ credential".into()));
    }
    let mut auth = json!({"musicid":id.parse::<u64>().unwrap(),"str_musicid":id,"musickey":key,
        "login_type":first(&v,&["login_type","tmeLoginType","loginType"]).parse::<u8>().unwrap_or(if key.starts_with("W_X") {1} else {2}),
        "saved":now()});
    let euin = first(&v, &["encryptUin", "encrypt_uin", "euin"]);
    if !euin.is_empty() {
        auth["encryptUin"] = json!(euin);
    }
    if let Ok(timestamp) = first(&v, &["expired_at", "expired_in"]).parse::<i64>() {
        auth["expired_in"] = json!(timestamp);
    }
    for k in [
        "openid",
        "refresh_token",
        "refresh_key",
        "unionid",
        "access_token",
    ] {
        if !field(&v, k).is_empty() {
            auth[k] = v[k].clone()
        }
    }
    Ok(auth)
}
fn storage_error(_: keyring::Error) -> AppError {
    AppError::Other("QQ secure storage unavailable".into())
}
fn entry() -> AppResult<keyring::Entry> {
    keyring::Entry::new("Mov.QQMusic.v1", "session").map_err(storage_error)
}
fn read() -> AppResult<Value> {
    match entry()?.get_password() {
        Ok(s) => Ok(serde_json::from_str(&s)?),
        Err(keyring::Error::NoEntry) => Ok(Value::Null),
        Err(e) => Err(storage_error(e)),
    }
}
fn save(v: &Value) -> AppResult<()> {
    entry()?.set_password(&v.to_string()).map_err(storage_error)
}
pub async fn import(client: &QqMusicClient, raw: &str) -> AppResult<String> {
    let v = parse(raw)?;
    let _guard = SESSION.lock().await;
    client.verify(&v).await?;
    save(&v)?;
    Ok(field(&v, "str_musicid"))
}
pub fn export_raw() -> AppResult<Option<Value>> {
    let v = read()?;
    if v.is_null() || v["expired"] == true {
        return Ok(None);
    }
    let id = first(&v, &["str_musicid", "musicid"]);
    let key = field(&v, "musickey");
    if id.is_empty() || key.is_empty() {
        return Ok(None);
    }
    Ok(Some(v))
}
pub async fn import_raw(client: &QqMusicClient, raw: &Value) -> AppResult<String> {
    let v = parse(&raw.to_string())?;
    let _guard = SESSION.lock().await;
    match client.verify(&v).await {
        Ok(()) => {}
        Err(AppError::Api(msg)) if msg == "qq_expired" => {
            return Err(AppError::Api(
                crate::i18n::msg(
                    "QQ 音乐云端凭据已过期，请重新登录",
                    "QQ Music cloud credentials have expired. Please sign in again.",
                )
                .into(),
            ));
        }
        Err(err) => {
            log::warn!(target: "qq", "QQ 凭据在线校验失败，先保留已解析的云端凭据: {err}");
        }
    }
    save(&v)?;
    Ok(field(&v, "str_musicid"))
}
pub async fn logout() -> AppResult<()> {
    let _guard = SESSION.lock().await;
    match entry()?.delete_credential() {
        Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
        Err(e) => Err(storage_error(e)),
    }
}
fn refresh_params(v: &Value) -> Value {
    let mut p = v.clone();
    let omit = if v["login_type"] == 1 {
        &["musicid", "access_token", "expired_in"][..]
    } else {
        &["str_musicid", "unionid"][..]
    };
    for k in ["saved", "login_type", "expired", "encryptUin"]
        .into_iter()
        .chain(omit.iter().copied())
    {
        p.as_object_mut().unwrap().remove(k);
    }
    p["loginMode"] = json!(2);
    p
}

impl QqMusicClient {
    async fn verify(&self, auth: &Value) -> AppResult<()> {
        let profile = self
            .rpc("music.UserInfo.userInfoServer", "GetLoginUserInfo", json!({}), auth)
            .await?;
        if profile["code"].as_i64().unwrap_or_default() != 0 {
            return Err(AppError::Api("qq_expired".into()));
        }
        Ok(())
    }

    pub async fn checked_session(&self) -> AppResult<Value> {
        let auth = self.session(None).await?;
        if auth.is_null() || auth["expired"] == true {
            return Ok(auth);
        }
        match self.verify(&auth).await {
            Err(AppError::Api(msg)) if msg == "qq_expired" => self.session(Some(&auth)).await,
            Ok(_) => Ok(auth),
            Err(e) => Err(e),
        }
    }

    pub async fn session(&self, rejected: Option<&Value>) -> AppResult<Value> {
        let _guard = SESSION.lock().await;
        let mut v = read()?;
        if v.is_null() || v["expired"] == true {
            return Ok(v);
        }
        if let Some(old) = rejected {
            if old["musickey"] != v["musickey"] {
                return Ok(v);
            }
        } else if now() - v["saved"].as_i64().unwrap_or_default() < 60 * 3600 {
            return Ok(v);
        }
        if !field(&v, "refresh_key").is_empty() {
            let res = self
                .rpc("music.login.LoginServer", "Login", refresh_params(&v), &v)
                .await;
            if let Ok(data) = res {
                if !field(&data, "musickey").is_empty() {
                    let mut merged = v.clone();
                    for (k, x) in data.as_object().unwrap() {
                        if !field(&data, k).is_empty() {
                            merged[k] = x.clone()
                        }
                    }
                    let new = parse(&merged.to_string())?;
                    if new["str_musicid"] == v["str_musicid"] {
                        save(&new)?;
                        return Ok(new);
                    }
                }
            }
        }
        if rejected.is_some() || now() - v["saved"].as_i64().unwrap_or_default() >= 72 * 3600 {
            v["expired"] = json!(true);
            save(&v)?;
        }
        Ok(v)
    }

    pub async fn rpc(
        &self,
        module: &str,
        method: &str,
        param: Value,
        auth: &Value,
    ) -> AppResult<Value> {
        let mut comm = json!({"ct":19,"cv":2201,"format":"json","uin":"0"});
        let id = field(auth, "str_musicid");
        let key = field(auth, "musickey");
        let logged = !key.is_empty() && auth["expired"] != true;
        if logged {
            comm["uin"] = json!(id);
            comm["authst"] = json!(key);
            comm["tmeLoginType"] = auth["login_type"].clone();
        }
        let body = json!({"comm":comm,"req_0":{"module":module,"method":method,"param":param}})
            .to_string();
        let sig = sign(&body);
        let response = self
            .http
            .send(|client| {
                let mut req = client
                    .post("https://u.y.qq.com/cgi-bin/musics.fcg")
                    .query(&[
                        ("sign", &sig),
                        ("_", &chrono::Utc::now().timestamp_millis().to_string()),
                    ])
                    .header("Referer", "https://y.qq.com/")
                    .header("User-Agent", super::client::USER_AGENT)
                    .header("Content-Type", "application/json")
                    .body(body.clone());
                if logged {
                    req = req.header(
                        "Cookie",
                        format!("uin={id}; qqmusic_key={key}; qm_keyst={key}"),
                    );
                }
                req
            })
            .await?
            .error_for_status()?;
        let root: Value = response.json().await?;
        let req = &root["req_0"];
        if (logged || method == "GetLoginUserInfo")
            && matches!(req["code"].as_i64(), Some(1000 | 104400 | 104401))
        {
            return Err(AppError::Api("qq_expired".into()));
        }
        if root["code"] != 0 || req["code"] != 0 || !req["data"].is_object() {
            return Err(AppError::Api(format!(
                "QQ {} ({}/{})",
                method, root["code"], req["code"]
            )));
        }
        Ok(req["data"].clone())
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[tokio::test]
    #[ignore = "Requires the QQ Music account endpoint"]
    async fn anonymous_account_is_not_signed_in() {
        let client = QqMusicClient::new(&reqwest::Client::new());
        let result = client.verify(&Value::Null).await;
        assert!(matches!(result, Err(AppError::Api(msg)) if msg == "qq_expired"));
    }
    #[test]
    fn signed_payload() {
        assert_eq!(sign("{}"), "zzcf8e26805gyafigxmxjehoe02mvsjjgtwzw6f1a05f9");
    }
    #[test]
    fn import_and_renew() {
        let v = parse("uin=o000123; qm_keyst=x=y; refresh_key=keep; unrelated=secret").unwrap();
        assert_eq!(v["str_musicid"], "123");
        assert_eq!(v["musickey"], "x=y");
        assert_eq!(refresh_params(&v)["refresh_key"], "keep");
        assert!(v["unrelated"].is_null());
        assert!(parse("uin=123").is_err());
    }
}
