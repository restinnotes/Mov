// 网易云音乐 API 客户端
use reqwest::{cookie::Jar, Client};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::sync::Arc;

use crate::error::{AppError, AppResult};
use super::crypto;
use crate::api::transport::{parse_json_response, FallbackHttp};

const BASE_URL: &str = "https://music.163.com";
const INTERFACE_URL: &str = "https://interface.music.163.com";
/// 大陆住宅 IP（对齐 Android NeteaseRealIpResolver，避免海外出口搜索/接口触发风控或返回空）
const DEFAULT_REAL_IP: &str = "116.25.146.177";

const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// 移植自 Android NeteaseAbroadCipher.kt：海外出口搜索返回 `{"abroad":true,"result":"<hex>"}` 时解出明文 JSON
const ABROAD_SEARCH_KEY: &[u8] = b"fuck~#$%^&*(458";
const ABROAD_INVERSE_SBOX: [u8; 256] = [
    0x52, 0x09, 0x6a, 0xd5, 0x30, 0x36, 0xa5, 0x38, 0xbf, 0x40, 0xa3, 0x9e, 0x81, 0xf3, 0xd7, 0xfb,
    0x7c, 0xe3, 0x39, 0x82, 0x9b, 0x2f, 0xff, 0x87, 0x34, 0x8e, 0x43, 0x44, 0xc4, 0xde, 0xe9, 0xcb,
    0x54, 0x7b, 0x94, 0x32, 0xa6, 0xc2, 0x23, 0x3d, 0xee, 0x4c, 0x95, 0x0b, 0x42, 0xfa, 0xc3, 0x4e,
    0x08, 0x2e, 0xa1, 0x66, 0x28, 0xd9, 0x24, 0xb2, 0x76, 0x5b, 0xa2, 0x49, 0x6d, 0x8b, 0xd1, 0x25,
    0x72, 0xf8, 0xf6, 0x64, 0x86, 0x68, 0x98, 0x16, 0xd4, 0xa4, 0x5c, 0xcc, 0x5d, 0x65, 0xb6, 0x92,
    0x6c, 0x70, 0x48, 0x50, 0xfd, 0xed, 0xb9, 0xda, 0x5e, 0x15, 0x46, 0x57, 0xa7, 0x8d, 0x9d, 0x84,
    0x90, 0xd8, 0xab, 0x00, 0x8c, 0xbc, 0xd3, 0x0a, 0xf7, 0xe4, 0x58, 0x05, 0xb8, 0xb3, 0x45, 0x06,
    0xd0, 0x2c, 0x1e, 0x8f, 0xca, 0x3f, 0x0f, 0x02, 0xc1, 0xaf, 0xbd, 0x03, 0x01, 0x13, 0x8a, 0x6b,
    0x3a, 0x91, 0x11, 0x41, 0x4f, 0x67, 0xdc, 0xea, 0x97, 0xf2, 0xcf, 0xce, 0xf0, 0xb4, 0xe6, 0x73,
    0x96, 0xac, 0x74, 0x22, 0xe7, 0xad, 0x35, 0x85, 0xe2, 0xf9, 0x37, 0xe8, 0x1c, 0x75, 0xdf, 0x6e,
    0x47, 0xf1, 0x1a, 0x71, 0x1d, 0x29, 0xc5, 0x89, 0x6f, 0xb7, 0x62, 0x0e, 0xaa, 0x18, 0xbe, 0x1b,
    0xfc, 0x56, 0x3e, 0x4b, 0xc6, 0xd2, 0x79, 0x20, 0x9a, 0xdb, 0xc0, 0xfe, 0x78, 0xcd, 0x5a, 0xf4,
    0x1f, 0xdd, 0xa8, 0x33, 0x88, 0x07, 0xc7, 0x31, 0xb1, 0x12, 0x10, 0x59, 0x27, 0x80, 0xec, 0x5f,
    0x60, 0x51, 0x7f, 0xa9, 0x19, 0xb5, 0x4a, 0x0d, 0x2d, 0xe5, 0x7a, 0x9f, 0x93, 0xc9, 0x9c, 0xef,
    0xa0, 0xe0, 0x3b, 0x4d, 0xae, 0x2a, 0xf5, 0xb0, 0xc8, 0xeb, 0xbb, 0x3c, 0x83, 0x53, 0x99, 0x61,
    0x17, 0x2b, 0x04, 0x7e, 0xba, 0x77, 0xd6, 0x26, 0xe1, 0x69, 0x14, 0x63, 0x55, 0x21, 0x0c, 0x7d,
];

fn decrypt_abroad_search_result(cipher_hex: &str) -> Option<Value> {
    let cipher = hex::decode(cipher_hex.trim()).ok()?;
    if cipher.is_empty() || cipher.len() % 64 != 0 || cipher.len() < 4 {
        return None;
    }
    let mut expanded = [0u8; 64];
    for i in 0..64 {
        expanded[i] = ABROAD_SEARCH_KEY[i % ABROAD_SEARCH_KEY.len()];
    }
    let mut plain = vec![0u8; cipher.len()];
    let mut chain = expanded;
    for chunk_start in (0..cipher.len()).step_by(64) {
        let block = &cipher[chunk_start..chunk_start + 64];
        for i in 0..64 {
            let sub = ABROAD_INVERSE_SBOX[ABROAD_INVERSE_SBOX[block[i] as usize] as usize];
            let unchained = (sub ^ chain[i]).wrapping_sub(chain[i]);
            plain[chunk_start + i] = unchained ^ expanded[i];
        }
        chain.copy_from_slice(block);
    }
    let len_bytes: [u8; 4] = plain[plain.len() - 4..].try_into().ok()?;
    let declared_len = u32::from_be_bytes(len_bytes) as usize;
    if declared_len > plain.len() - 4 {
        return None;
    }
    let text = std::str::from_utf8(&plain[..declared_len]).ok()?;
    serde_json::from_str(text).ok()
}

fn decode_abroad_if_needed(mut body: Value) -> Value {
    if body["abroad"].as_bool() == Some(true) {
        if let Some(hex_str) = body["result"].as_str() {
            if let Some(decoded) = decrypt_abroad_search_result(hex_str) {
                body["result"] = decoded;
            }
        }
    }
    body
}

pub struct NeteaseClient {
    http: FallbackHttp,
    /// 无共享 Jar 时的 csrf_token 回退值，歌词管理器等独立调用仍可使用
    csrf: String,
    /// AppState 的共享 Cookie Jar，首页预热后必须从这里重新读取 __csrf
    cookie_jar: Option<Arc<Jar>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NeteaseArtistRef {
    pub id: u64,
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NeteaseSearchResult {
    pub id: u64,
    pub name: String,
    pub artists: Vec<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub artist_refs: Vec<NeteaseArtistRef>,
    pub album: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub album_id: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fee: Option<i64>,
    pub duration_ms: u64,
    pub cover_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NeteaseSongUrl {
    pub url: Option<String>,
    pub br: u64,
    pub size: u64,
    pub r#type: String,
    pub is_preview: bool,
    pub unavailable_reason: Option<NeteasePlaybackUnavailableReason>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum NeteasePlaybackUnavailableReason {
    RequiresLogin,
    NoPermission,
    NoPlayUrl,
    Unknown,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NeteaseLyrics {
    pub lrc: Option<String>,
    pub tlyric: Option<String>,
    pub yrc: Option<String>,
    pub ytlrc: Option<String>,
    pub romalrc: Option<String>,
}

impl NeteaseClient {
    pub fn with_transport(http: crate::api::transport::FallbackHttp) -> Self {
        Self {
            http,
            csrf: String::new(),
            cookie_jar: None,
        }
    }

    pub fn new(http: &Client) -> Self {
        Self::with_transport(FallbackHttp::new(http, "netease"))
    }

    pub fn with_fallback(http: &Client, fallback: &Client) -> Self {
        Self::with_transport(FallbackHttp::with_fallback(http, fallback, "netease"))
    }

    /// 注入 WEAPI 使用的 csrf_token(取自 __csrf Cookie), 对齐 Android 行为
    pub fn with_csrf(mut self, csrf: String) -> Self {
        self.csrf = csrf;
        self
    }

    pub fn with_cookie_jar(mut self, cookie_jar: Arc<Jar>) -> Self {
        self.cookie_jar = Some(cookie_jar);
        self
    }

    fn csrf_token(&self) -> String {
        match self.cookie_jar.as_ref() {
            Some(cookie_jar) => crate::auth::cookies::read_netease_csrf(cookie_jar),
            None => self.csrf.clone(),
        }
    }

    async fn send_with_fallback(
        &self,
        build: impl Fn(&Client) -> reqwest::RequestBuilder,
    ) -> AppResult<reqwest::Response> {
        Ok(self.http.send(build).await?)
    }

    /// 非幂等写请求专用：只在连接失败时兜底，避免超时重发造成重复提交
    async fn send_once_with_fallback(
        &self,
        build: impl Fn(&Client) -> reqwest::RequestBuilder,
    ) -> AppResult<reqwest::Response> {
        Ok(self.http.send_once(build).await?)
    }

    /// 访问一次站点首页，通常会下发 __csrf 等 Cookie，用于取流 code==301 后预热重试
    /// 对齐 Android NeteaseClient.ensureWeapiSession
    pub async fn ensure_weapi_session(&self) {
        let _ = self
            .send_with_fallback(|client| {
                client
                    .get(BASE_URL)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
            })
            .await;
    }

    /// WEAPI POST 请求（幂等读接口）
    async fn weapi_post(&self, url: &str, params: &Value) -> AppResult<Value> {
        self.weapi_request(url, params, true).await
    }

    /// WEAPI POST 写接口（非幂等）：只在连接失败时兜底，避免超时重发造成重复提交
    async fn weapi_post_write(&self, url: &str, params: &Value) -> AppResult<Value> {
        self.weapi_request(url, params, false).await
    }

    /// WEAPI POST 公共实现；`idempotent` 决定传输层是否允许超时重试
    async fn weapi_request(&self, url: &str, params: &Value, idempotent: bool) -> AppResult<Value> {
        let json_str = serde_json::to_string(params)?;
        let (encrypted_params, enc_sec_key) = crypto::weapi_encrypt(&json_str);
        let csrf = self.csrf_token();

        let build = |client: &Client| {
            client
                .post(url)
                .query(&[("csrf_token", csrf.as_str())])
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://music.163.com")
                .header("X-Real-IP", DEFAULT_REAL_IP)
                .header("X-Forwarded-For", DEFAULT_REAL_IP)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .form(&[("params", &encrypted_params), ("encSecKey", &enc_sec_key)])
        };

        let resp = if idempotent {
            self.send_with_fallback(build).await?
        } else {
            self.send_once_with_fallback(build).await?
        };

        parse_json_response(resp, "netease weapi").await
    }

    /// EAPI POST 请求（对齐 Android PC/EAPI 链路）
    async fn eapi_post(&self, api_path: &str, params: &Value) -> AppResult<Value> {
        let eapi_path = api_path.replace("/api/", "/eapi/");
        let url = format!("{INTERFACE_URL}{eapi_path}");
        let json_str = serde_json::to_string(params)?;
        let encrypted = crypto::eapi_encrypt(api_path, &json_str);
        let resp = self
            .send_with_fallback(|client| {
                client
                    .post(&url)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .form(&[("params", encrypted.as_str())])
            })
            .await?;
        let status = resp.status();
        let bytes = resp.bytes().await?;
        if !status.is_success() {
            return Err(AppError::Api(format!("netease eapi: HTTP {status}")));
        }
        if let Ok(text) = std::str::from_utf8(&bytes) {
            if text.trim_start().starts_with('{') {
                return serde_json::from_str(text)
                    .map_err(|e| AppError::Api(format!("netease eapi json: {e}")));
            }
        }
        let decrypted = crypto::eapi_decrypt(&bytes)
            .ok_or_else(|| AppError::Api("netease eapi decrypt failed".into()))?;
        serde_json::from_str(&decrypted)
            .map_err(|e| AppError::Api(format!("netease eapi decrypted json: {e}")))
    }

    async fn cloud_search(&self, keyword: &str, kind: &str, limit: u32, offset: u32) -> AppResult<Value> {
        let params = json!({
            "s": keyword,
            "type": kind,
            "limit": limit.to_string(),
            "offset": offset.to_string(),
            "total": "true",
            "csrf_token": ""
        });

        let weapi_body = self
            .weapi_post(&format!("{}/weapi/cloudsearch/get/web", BASE_URL), &params)
            .await
            .map(decode_abroad_if_needed);

        let body = match weapi_body {
            Ok(ref v) if v["code"].as_i64() == Some(200) && v["result"].is_object() => v.clone(),
            _ => {
                // 网页搜索需要登录/风控时，回退到 PC 搜索端点（与 Android searchSongs 对齐）
                let pc_resp = self
                    .send_with_fallback(|client| {
                        client
                            .post(format!("{}/api/cloudsearch/pc", BASE_URL))
                            .header("User-Agent", USER_AGENT)
                            .header("Referer", "https://music.163.com")
                            .header("X-Real-IP", DEFAULT_REAL_IP)
                            .header("X-Forwarded-For", DEFAULT_REAL_IP)
                            .form(&[
                                ("s", keyword),
                                ("type", kind),
                                ("limit", &limit.to_string()),
                                ("offset", &offset.to_string()),
                                ("total", "true"),
                            ])
                    })
                    .await?;
                let parsed: Value = parse_json_response(pc_resp, "netease pc search").await?;
                decode_abroad_if_needed(parsed)
            }
        };

        let code = body["code"].as_i64().unwrap_or(0);
        if code != 200 {
            let msg = body["message"].as_str().or(body["msg"].as_str()).unwrap_or("search failed");
            return Err(AppError::Api(format!("NetEase search error ({code}): {msg}")));
        }

        Ok(body)
    }

    pub async fn search_albums(&self, keyword: &str, limit: u32, offset: u32) -> AppResult<Value> {
        self.cloud_search(keyword, "10", limit, offset).await
    }

    pub async fn search_artists(&self, keyword: &str, limit: u32, offset: u32) -> AppResult<Value> {
        self.cloud_search(keyword, "100", limit, offset).await
    }

    pub async fn search(&self, keyword: &str, limit: u32, offset: u32) -> AppResult<Vec<NeteaseSearchResult>> {
        let body = self.cloud_search(keyword, "1", limit, offset).await?;
        let Some(songs) = body["result"]["songs"].as_array() else {
            return Ok(Vec::new());
        };

        let mut privilege_fees = std::collections::HashMap::<u64, i64>::new();
        for priv_list in [
            body["result"]["privileges"].as_array(),
            body["privileges"].as_array(),
        ]
        .into_iter()
        .flatten()
        {
            for item in priv_list {
                if let (Some(id), Some(fee)) = (item["id"].as_u64(), item["fee"].as_i64()) {
                    privilege_fees.insert(id, fee);
                }
            }
        }

        let results = songs.iter().filter_map(|s| {
            let song_id = s["id"].as_u64()?;
            let raw_artists = s["ar"].as_array().or_else(|| s["artists"].as_array())?;
            let artists: Vec<String> = raw_artists
                .iter()
                .filter_map(|a| a["name"].as_str().map(String::from))
                .collect();
            let artist_refs: Vec<NeteaseArtistRef> = raw_artists
                .iter()
                .filter_map(|a| {
                    let id = a["id"].as_u64().filter(|&v| v > 0)?;
                    let name = a["name"].as_str()?.trim();
                    if name.is_empty() {
                        return None;
                    }
                    Some(NeteaseArtistRef {
                        id,
                        name: name.to_string(),
                    })
                })
                .collect();
            let album_id = s["al"]["id"]
                .as_u64()
                .or_else(|| s["album"]["id"].as_u64())
                .filter(|&v| v > 0);
            let fee_candidates = [
                s["fee"].as_i64(),
                s["privilege"]["fee"].as_i64(),
                privilege_fees.get(&song_id).copied(),
            ];
            let fee = fee_candidates
                .into_iter()
                .flatten()
                .find(|&v| v == 1 || v == 4)
                .or_else(|| fee_candidates.into_iter().flatten().next());
            Some(NeteaseSearchResult {
                id: song_id,
                name: s["name"].as_str()?.to_string(),
                artists,
                artist_refs,
                album: s["al"]["name"].as_str()
                    .or_else(|| s["album"]["name"].as_str())
                    .unwrap_or("")
                    .to_string(),
                album_id,
                fee,
                duration_ms: s["dt"].as_u64()
                    .or_else(|| s["duration"].as_u64())
                    .unwrap_or(0),
                cover_url: s["al"]["picUrl"].as_str()
                    .or_else(|| s["album"]["picUrl"].as_str())
                    .map(|u| u.replace("http://", "https://")),
            })
        }).collect();

        Ok(results)
    }

    /// 获取歌曲播放 URL（优先 WEAPI，失败或 301/无流时回退 EAPI，对齐 Android）
    pub async fn get_song_url(&self, song_id: u64, quality: &str) -> AppResult<NeteaseSongUrl> {
        let level = match quality {
            "standard" => "standard",
            "high" | "higher" => "higher",
            "exhigh" => "exhigh",
            "lossless" => "lossless",
            "hires" => "hires",
            "jyeffect" => "jyeffect",
            "sky" => "sky",
            "jymaster" => "jymaster",
            _ => "exhigh",
        };

        let params = json!({
            "ids": format!("[{}]", song_id),
            "level": level,
            "encodeType": "flac",
            "csrf_token": ""
        });

        log::debug!(target: "netease", "get_song_url: id={}, level={}", song_id, level);

        let mut body = self.weapi_post(
            &format!("{}/weapi/song/enhance/player/url/v1", BASE_URL),
            &params,
        ).await?;

        log::debug!(target: "netease", "song url response code: {:?}", body["code"]);

        // code==301 多见于登录态 __csrf 会话失效；预热首页后重试一次，对齐 Android getSongDownloadUrl
        if body["code"].as_i64() == Some(301) {
            log::debug!(target: "netease", "song url code 301, warming session then retrying once");
            self.ensure_weapi_session().await;
            body = self
                .weapi_post(
                    &format!("{}/weapi/song/enhance/player/url/v1", BASE_URL),
                    &params,
                )
                .await?;
            log::debug!(target: "netease", "song url retry response code: {:?}", body["code"]);
        }

        let result = parse_song_url_response(&body);
        if result.url.is_none() {
            if let Ok(eapi_body) = self
                .eapi_post("/api/song/enhance/player/url/v1", &params)
                .await
            {
                let eapi_result = parse_song_url_response(&eapi_body);
                if eapi_result.url.is_some() {
                    return Ok(eapi_result);
                }
            }
        }
        log::debug!(target: "netease", "song url result: url={}, br={}",
            result.url.as_deref().unwrap_or("null"), result.br);
        Ok(result)
    }

    /// 获取歌词（plain API，无需加密，最可靠）
    pub async fn get_lyrics(&self, song_id: u64) -> AppResult<NeteaseLyrics> {
        // 使用 v1 端点获取逐字歌词支持
        // tv/yv/ytv 显式请求翻译、逐字与翻译逐字字段；网易云在省略或传 0
        // 时可能省略 romalrc/ytlrc，导致音译链路只能偶发命中
        let url = format!("{}/api/song/lyric/v1?id={}&cp=false&lv=0&tv=1&rv=0&kv=0&yv=1&ytv=1&yrv=0",
            BASE_URL, song_id);

        log::debug!(target: "netease", "get_lyrics: id={}", song_id);

        let resp = self
            .send_with_fallback(|client| {
                client
                    .get(&url)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
            })
            .await?;

        let mut body: Value = parse_json_response(resp, "netease lyrics")
            .await
            .inspect_err(|error| {
                log::error!(target: "netease", "lyrics response invalid: {}", error);
            })?;

        // 登录态失效时接口会返回 301；预热首页让 __csrf/会话恢复后只重试一次，
        // 避免把临时鉴权过期误报成无歌词
        if body["code"].as_i64() == Some(301) {
            self.ensure_weapi_session().await;
            let retry_resp = self
                .send_with_fallback(|client| {
                    client
                        .get(&url)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", "https://music.163.com")
                })
                .await?;
            body = parse_json_response(retry_resp, "netease lyrics retry").await?;
        }

        let code = body["code"].as_i64().unwrap_or(-1);
        log::debug!(target: "netease", "lyrics response code={}, has_lrc={}, has_tlyric={}, has_yrc={}, has_romalrc={}",
            code,
            body["lrc"]["lyric"].is_string(),
            body["tlyric"]["lyric"].is_string(),
            body["yrc"]["lyric"].is_string(),
            body["romalrc"]["lyric"].is_string(),
        );

        if code != 200 {
            return Err(AppError::Api(format!("Lyrics API code: {}", code)));
        }

        Ok(NeteaseLyrics {
            lrc: body["lrc"]["lyric"].as_str().map(String::from),
            tlyric: body["tlyric"]["lyric"].as_str().map(String::from),
            yrc: body["yrc"]["lyric"].as_str().map(String::from),
            ytlrc: body["ytlrc"]["lyric"].as_str().map(String::from),
            romalrc: body["romalrc"]["lyric"].as_str().map(String::from),
        })
    }

    /// 获取歌曲详情
    pub async fn get_song_detail(&self, song_ids: &[u64]) -> AppResult<Value> {
        let c: Vec<Value> = song_ids.iter()
            .map(|id| json!({"id": id}))
            .collect();
        let params = json!({
            "c": serde_json::to_string(&c).unwrap_or_default(),
            "ids": serde_json::to_string(&song_ids).unwrap_or_default()
        });

        self.weapi_post(&format!("{}/weapi/v3/song/detail", BASE_URL), &params).await
    }

    /// 获取歌单详情
    pub async fn get_playlist(&self, playlist_id: u64) -> AppResult<Value> {
        let params = json!({
            "id": playlist_id.to_string(),
            "n": 100000,
            "s": 8
        });

        self.weapi_post(
            &format!("{}/weapi/v3/playlist/detail", BASE_URL),
            &params,
        ).await
    }

    // 需要登录的 API
    /// 获取当前登录用户信息
    pub async fn get_user_account(&self) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/w/nuser/account/get", BASE_URL),
            &json!({}),
        ).await
    }

    /// 获取用户歌单列表
    pub async fn get_user_playlists(&self, uid: u64, limit: u32, offset: u32) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/user/playlist", BASE_URL),
            &json!({
                "uid": uid.to_string(),
                "offset": offset.to_string(),
                "limit": limit.to_string(),
                "includeVideo": "true"
            }),
        ).await
    }

    /// 个性化推荐歌单（需登录）
    pub async fn get_recommended_playlists(&self, limit: u32) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/personalized/playlist", BASE_URL),
            &json!({ "limit": limit.to_string() }),
        ).await
    }

    /// 每日推荐歌曲（需登录）
    pub async fn get_recommended_songs(&self) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/v3/discovery/recommend/songs", BASE_URL),
            &json!({}),
        ).await
    }

    /// 精品歌单（按分类）
    pub async fn get_high_quality_playlists(&self, cat: &str, limit: u32) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/playlist/highquality/list", BASE_URL),
            &json!({
                "cat": cat,
                "limit": limit,
                "lasttime": 0,
                "total": true
            }),
        ).await
    }

    /// 用户喜欢的歌曲 ID 列表
    pub async fn get_liked_song_ids(&self, uid: u64) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/song/like/get", BASE_URL),
            &json!({ "uid": uid.to_string() }),
        ).await
    }

    /// 喜欢/取消喜欢歌曲
    pub async fn like_song(&self, song_id: u64, like: bool) -> AppResult<Value> {
        self.weapi_post_write(
            &format!("{}/weapi/song/like", BASE_URL),
            &json!({
                "trackId": song_id.to_string(),
                "like": like.to_string(),
                "alg": "itembased",
                "time": "3"
            }),
        ).await
    }

    /// 获取歌曲下载 URL（WEAPI）
    pub async fn get_song_download_url(&self, song_id: u64, quality: &str) -> AppResult<NeteaseSongUrl> {
        let br = match quality {
            "standard" => 128000,
            "high" | "higher" => 192000,
            "exhigh" => 320000,
            "lossless" => 999000,
            "hires" => 1999000,
            _ => 320000,
        };

        let params = json!({
            "id": song_id.to_string(),
            "br": br.to_string(),
            "csrf_token": ""
        });

        let body = self.weapi_post(
            &format!("{}/weapi/song/enhance/download/url", BASE_URL),
            &params,
        ).await?;
        let data = &body["data"];

        Ok(NeteaseSongUrl {
            url: clean_json_string(&data["url"]),
            br: json_u64(&data["br"]),
            size: json_u64(&data["size"]),
            r#type: clean_json_string(&data["type"]).unwrap_or_else(|| "mp3".into()),
            is_preview: data
                .get("freeTrialInfo")
                .is_some_and(|value| !value.is_null()),
            unavailable_reason: None,
        })
    }

    /// 歌手头部信息 (对齐 Android getArtistDetail: /api/artist/head/info/get)
    pub async fn get_artist_detail(&self, artist_id: u64) -> AppResult<Value> {
        let resp = self
            .send_with_fallback(|client| {
                client
                    .post(format!("{}/api/artist/head/info/get", BASE_URL))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
                    .form(&[("id", artist_id.to_string())])
            })
            .await?;
        parse_json_response(resp, "netease artist detail").await
    }

    /// 歌手专辑列表 (对齐 Android getArtistAlbums: /api/artist/albums/{id})
    pub async fn get_artist_albums(&self, artist_id: u64, offset: u32, limit: u32) -> AppResult<Value> {
        let resp = self
            .send_with_fallback(|client| {
                client
                    .post(format!("{}/api/artist/albums/{}", BASE_URL, artist_id))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
                    .form(&[
                        ("limit", limit.to_string()),
                        ("offset", offset.to_string()),
                        ("total", "true".into()),
                    ])
            })
            .await?;
        parse_json_response(resp, "netease artist albums").await
    }

    /// 歌手全部歌曲 (对齐 Android getArtistSongs: /api/v1/artist/songs)
    pub async fn get_artist_songs(
        &self,
        artist_id: u64,
        order: &str,
        offset: u32,
        limit: u32,
    ) -> AppResult<Value> {
        let resp = self
            .send_with_fallback(|client| {
                client
                    .post(format!("{}/api/v1/artist/songs", BASE_URL))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
                    .form(&[
                        ("id", artist_id.to_string()),
                        ("private_cloud", "true".into()),
                        ("work_type", "1".into()),
                        ("order", order.to_string()),
                        ("offset", offset.to_string()),
                        ("limit", limit.to_string()),
                    ])
            })
            .await?;
        parse_json_response(resp, "netease artist songs").await
    }

    /// 获取专辑详情（优先 WEAPI 对齐 Android，失败时回退 plain API）
    pub async fn get_album_detail(&self, album_id: u64) -> AppResult<Value> {
        let weapi_params = json!({
            "n": "100000",
            "s": "8",
            "csrf_token": ""
        });
        if let Ok(body) = self
            .weapi_post(
                &format!("{}/weapi/v1/album/{}", INTERFACE_URL, album_id),
                &weapi_params,
            )
            .await
        {
            if body["code"].as_i64() == Some(200)
                && (body["album"].is_object() || body["songs"].is_array())
            {
                return Ok(body);
            }
        }
        let resp = self
            .send_with_fallback(|client| {
                client
                    .get(format!("{}/api/v1/album/{}", BASE_URL, album_id))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
            })
            .await?;
        parse_json_response(resp, "netease album detail").await
    }

    /// 获取精品歌单分类标签
    pub async fn get_high_quality_tags(&self) -> AppResult<Value> {
        self.weapi_post(
            &format!("{}/weapi/playlist/highquality/tags", BASE_URL),
            &json!({}),
        ).await
    }

    /// 获取用户收藏的专辑列表
    pub async fn get_user_stared_albums(&self, offset: u32, limit: u32) -> AppResult<Value> {
        let params = json!({
            "offset": offset.to_string(),
            "limit": limit.to_string(),
            "total": "true",
            "csrf_token": ""
        });
        self.weapi_post(
            &format!("{}/weapi/album/sublist", BASE_URL),
            &params,
        ).await
    }

    /// 拉取网易云歌曲评论（v2 接口）：featured=true 精选/最热(sortType=2)，false 最新(sortType=3)。
    pub async fn get_song_comments(
        &self,
        song_id: u64,
        featured: bool,
        page_num: u64,
        page_size: u64,
        cursor: &str,
    ) -> AppResult<crate::api::comments::SourceCommentPage> {
        let sort_type = if featured { "2" } else { "3" };
        let pn = page_num.max(1).to_string();
        let ps = page_size.clamp(1, 50).to_string();
        let cur = if page_num > 1 && !cursor.trim().is_empty() {
            cursor.trim().to_string()
        } else {
            "0".to_string()
        };
        let thread_id = format!("R_SO_4_{song_id}");
        let resp = self
            .http
            .send(|client| {
                client
                    .get(format!("{BASE_URL}/api/v2/resource/comments"))
                    .query(&[
                        ("threadId", thread_id.as_str()),
                        ("pageNo", pn.as_str()),
                        ("pageSize", ps.as_str()),
                        ("sortType", sort_type),
                        ("cursor", cur.as_str()),
                    ])
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com/")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
            })
            .await?;
        let root = parse_json_response(resp, "netease comments").await?;
        crate::api::comments::parse_netease_comments_page(&root, page_num.max(1), page_size.clamp(1, 50))
    }

    /// 拉取网易云歌曲评论楼中楼回复（cursor 为空或 "-1" 表示第一页）。
    pub async fn get_song_comment_replies(
        &self,
        song_id: u64,
        parent_comment_id: &str,
        page_size: u64,
        cursor: &str,
    ) -> AppResult<crate::api::comments::SourceCommentPage> {
        let ps = page_size.clamp(1, 50).to_string();
        let time = if cursor.trim().is_empty() {
            "-1"
        } else {
            cursor.trim()
        };
        let thread_id = format!("R_SO_4_{song_id}");
        let resp = self
            .http
            .send(|client| {
                client
                    .get(format!("{BASE_URL}/api/resource/comment/floor/get"))
                    .query(&[
                        ("parentCommentId", parent_comment_id),
                        ("threadId", thread_id.as_str()),
                        ("limit", ps.as_str()),
                        ("time", time),
                    ])
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://music.163.com/")
                    .header("X-Real-IP", DEFAULT_REAL_IP)
                    .header("X-Forwarded-For", DEFAULT_REAL_IP)
            })
            .await?;
        let root = parse_json_response(resp, "netease floor replies").await?;
        crate::api::comments::parse_netease_floor_replies_page(
            &root,
            parent_comment_id,
            page_size.clamp(1, 50),
        )
    }

    /// 发送网易云歌曲评论或回复（WEAPI，依赖登录态 MUSIC_U / __csrf）。
    pub async fn send_song_comment(
        &self,
        song_id: u64,
        content: &str,
        parent_comment_id: Option<&str>,
    ) -> AppResult<crate::api::comments::SourceCommentItem> {
        let trimmed = content.trim();
        if trimmed.is_empty() {
            return Err(AppError::Api(
                crate::i18n::msg("评论内容不能为空", "Comment cannot be empty.").into(),
            ));
        }
        let parent = parent_comment_id.map(str::trim).filter(|s| !s.is_empty());
        let (path, params) = if let Some(pid) = parent {
            (
                format!("{BASE_URL}/weapi/resource/comments/reply"),
                json!({
                    "threadId": format!("R_SO_4_{song_id}"),
                    "commentId": pid,
                    "content": trimmed
                }),
            )
        } else {
            (
                format!("{BASE_URL}/weapi/resource/comments/add"),
                json!({
                    "threadId": format!("R_SO_4_{song_id}"),
                    "content": trimmed
                }),
            )
        };
        let mut root = self.weapi_post_write(&path, &params).await?;
        if matches!(root["code"].as_i64(), Some(301 | 302)) {
            self.ensure_weapi_session().await;
            root = self.weapi_post_write(&path, &params).await?;
        }
        let code = root["code"].as_i64().unwrap_or(-1);
        if code != 200 {
            let msg = root["message"]
                .as_str()
                .or_else(|| root["msg"].as_str())
                .unwrap_or("");
            return Err(AppError::Api(crate::api::comments::map_netease_send_error(code, msg)));
        }
        if let Some(item) = crate::api::comments::parse_netease_comment_item(&root["comment"], parent) {
            return Ok(item);
        }
        Ok(crate::api::comments::SourceCommentItem {
            rpid: format!("local-{}", chrono::Utc::now().timestamp_millis()),
            mid: 0,
            uname: crate::i18n::msg("我", "Me").into(),
            avatar: String::new(),
            ctime: chrono::Utc::now().timestamp(),
            message: trimmed.to_string(),
            like: 0,
            rcount: 0,
            root: parent.map(str::to_string),
            parent: parent.map(str::to_string),
            replies_preview: Vec::new(),
        })
    }
}

fn parse_song_url_response(body: &Value) -> NeteaseSongUrl {
    let root_code = body["code"].as_i64().unwrap_or(-1);
    if root_code == 301 {
        return unavailable_song_url(NeteasePlaybackUnavailableReason::RequiresLogin);
    }
    if root_code != 200 {
        return unavailable_song_url(NeteasePlaybackUnavailableReason::Unknown);
    }

    let data = match &body["data"] {
        Value::Array(values) => values.first(),
        Value::Object(_) => Some(&body["data"]),
        _ => None,
    };
    let Some(data) = data else {
        return unavailable_song_url(NeteasePlaybackUnavailableReason::NoPlayUrl);
    };

    let url = clean_json_string(&data["url"]);
    let unavailable_reason = if url.is_none() {
        let data_code = data["code"].as_i64().unwrap_or(-1);
        let cannot_listen_reason = data["freeTrialPrivilege"]["cannotListenReason"]
            .as_i64()
            .or_else(|| {
                data["freeTrialPrivilege"]["cannotListenReason"]
                    .as_str()
                    .and_then(|value| value.parse::<i64>().ok())
            });
        let fee = data["fee"].as_i64().unwrap_or(0);
        Some(
            if data_code == 404 || cannot_listen_reason == Some(1) || fee > 0 {
                NeteasePlaybackUnavailableReason::NoPermission
            } else {
                NeteasePlaybackUnavailableReason::NoPlayUrl
            },
        )
    } else {
        None
    };

    NeteaseSongUrl {
        url,
        br: json_u64(&data["br"]),
        size: json_u64(&data["size"]),
        r#type: clean_json_string(&data["type"]).unwrap_or_else(|| "mp3".into()),
        is_preview: data
            .get("freeTrialInfo")
            .is_some_and(|value| !value.is_null()),
        unavailable_reason,
    }
}

fn unavailable_song_url(reason: NeteasePlaybackUnavailableReason) -> NeteaseSongUrl {
    NeteaseSongUrl {
        url: None,
        br: 0,
        size: 0,
        r#type: "mp3".into(),
        is_preview: false,
        unavailable_reason: Some(reason),
    }
}

fn clean_json_string(value: &Value) -> Option<String> {
    let value = value.as_str()?.trim();
    (!value.is_empty() && !value.eq_ignore_ascii_case("null")).then(|| value.to_string())
}

fn json_u64(value: &Value) -> u64 {
    value
        .as_u64()
        .or_else(|| value.as_str().and_then(|value| value.parse::<u64>().ok()))
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::{
        parse_song_url_response, NeteaseClient, NeteasePlaybackUnavailableReason,
    };
    use crate::api::transport::FallbackHttp;
    use reqwest::cookie::Jar;
    use serde_json::json;
    use std::sync::Arc;

    #[test]
    fn weapi_csrf_uses_latest_value_from_shared_cookie_jar() {
        let jar = Arc::new(Jar::default());
        let http = reqwest::Client::builder()
            .cookie_provider(jar.clone())
            .build()
            .unwrap();
        let url = "https://music.163.com/".parse().unwrap();
        jar.add_cookie_str("__csrf=before; Domain=music.163.com; Path=/", &url);
        let client = NeteaseClient::with_transport(FallbackHttp::new(&http, "test"))
            .with_csrf("fallback".into())
            .with_cookie_jar(jar.clone());

        assert_eq!(client.csrf_token(), "before");
        jar.add_cookie_str("__csrf=after; Domain=music.163.com; Path=/", &url);
        assert_eq!(client.csrf_token(), "after");
    }

    #[test]
    fn playback_response_marks_explicit_free_trial_as_preview() {
        let result = parse_song_url_response(&json!({
            "code": 200,
            "data": [{
                "url": "https://m801.music.126.net/demo.mp3",
                "br": 320000,
                "size": "1234567",
                "type": "mp3",
                "freeTrialInfo": { "fragmentType": 6 }
            }]
        }));

        assert!(result.is_preview);
        assert_eq!(result.size, 1_234_567);
        assert_eq!(result.unavailable_reason, None);
    }

    #[test]
    fn playback_response_does_not_infer_preview_without_free_trial_info() {
        let result = parse_song_url_response(&json!({
            "code": 200,
            "data": [{
                "url": "https://m801.music.126.net/full.flac",
                "freeTrialInfo": null
            }]
        }));

        assert!(!result.is_preview);
    }

    #[test]
    fn playback_response_classifies_null_url_permission_failure() {
        let result = parse_song_url_response(&json!({
            "code": 200,
            "data": [{
                "url": null,
                "code": 404,
                "fee": 0,
                "freeTrialPrivilege": { "cannotListenReason": 1 }
            }]
        }));

        assert_eq!(result.url, None);
        assert_eq!(
            result.unavailable_reason,
            Some(NeteasePlaybackUnavailableReason::NoPermission)
        );
    }

    #[test]
    fn playback_response_classifies_login_requirement() {
        let result = parse_song_url_response(&json!({ "code": 301 }));

        assert_eq!(
            result.unavailable_reason,
            Some(NeteasePlaybackUnavailableReason::RequiresLogin)
        );
    }

    #[test]
    fn playback_response_rejects_literal_null_url() {
        let result = parse_song_url_response(&json!({
            "code": 200,
            "data": [{ "url": "null" }]
        }));

        assert_eq!(result.url, None);
        assert_eq!(
            result.unavailable_reason,
            Some(NeteasePlaybackUnavailableReason::NoPlayUrl)
        );
    }
}
