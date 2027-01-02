// YouTube Music InnerTube API 客户端
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use parking_lot::Mutex;

use crate::error::{AppError, AppResult};
use crate::api::transport::FallbackHttp;

pub use super::account::YouTubeAccountProfile;

const INNERTUBE_URL: &str = "https://music.youtube.com/youtubei/v1";
const YOUTUBE_WEB_ORIGIN: &str = "https://www.youtube.com";
const YOUTUBE_WEB_CLIENT_NAME: &str = "WEB";
const YOUTUBE_WEB_CLIENT_NAME_NUM: &str = "1";
const YOUTUBE_WEB_CLIENT_VERSION: &str = "2.20250101.00.00";
const YOUTUBE_WEB_SEARCH_VIDEO_PARAMS: &str = "EgIQAQ%3D%3D";
pub(super) const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36";

// 默认 API key（可能随时变化，需要从页面 bootstrap 获取）
const DEFAULT_API_KEY: &str = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30";
const DEFAULT_CLIENT_VERSION: &str = "1.20250415.01.00";

pub struct YouTubeClient {
    http: FallbackHttp,
    api_key: Mutex<String>,
    client_version: Mutex<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct YtSearchResult {
    pub video_id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub thumbnail_url: Option<String>,
    #[serde(default)]
    pub play_count: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct YtAudioStream {
    pub url: String,
    pub bitrate: u64,
    pub mime_type: String,
    pub content_length: u64,
    #[serde(default)]
    pub is_drc: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub loudness_db: Option<f64>,
}

impl YouTubeClient {
    pub fn new(http: &Client) -> Self {
        Self::with_transport(FallbackHttp::new(http, "youtube"))
    }

    pub fn with_transport(http: FallbackHttp) -> Self {
        Self {
            http,
            api_key: Mutex::new(DEFAULT_API_KEY.to_string()),
            client_version: Mutex::new(DEFAULT_CLIENT_VERSION.to_string()),
        }
    }

    /// 底层传输通道，供本模块内的自由函数复用同一套代理兜底
    pub fn transport(&self) -> &FallbackHttp {
        &self.http
    }

    /// 构建 InnerTube context
    fn build_context(&self) -> Value {
        let version = self.client_version.lock().clone();
        let (hl, gl) = super::innertube_locale();
        json!({
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": version,
                "hl": hl,
                "gl": gl,
                "platform": "DESKTOP",
                "userAgent": USER_AGENT,
                "utcOffsetMinutes": 480
            },
            "user": { "lockedSafetyMode": false }
        })
    }

    /// InnerTube POST 请求
    async fn innertube_post(&self, endpoint: &str, body: &Value) -> AppResult<Value> {
        let api_key = self.api_key.lock().clone();
        let url = format!("{}/{}?prettyPrint=false&key={}", INNERTUBE_URL, endpoint, api_key);

        let resp = self
            .http
            .send(|client| {
                client
                    .post(&url)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .header("X-YouTube-Client-Name", "67")
                    .json(body)
            })
            .await?;

        crate::api::transport::parse_json_response(resp, &format!("youtube {endpoint}")).await
    }

    /// 搜索 YouTube Music 歌曲
    pub async fn search(&self, query: &str) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "query": query,
            "params": "EgWKAQIIAWoMEA4QChADEAQQCRAF"  // 搜索歌曲过滤器
        });

        self.innertube_post("search", &body).await
    }

    /// 全站 YouTube Web InnerTube POST（对齐手机端 YouTubeMusicClient.postWebSearch）
    async fn web_innertube_search(&self, query: Option<&str>, continuation: Option<&str>) -> AppResult<Value> {
        let (hl, gl) = super::innertube_locale();
        let mut body = json!({
            "context": {
                "client": {
                    "clientName": YOUTUBE_WEB_CLIENT_NAME,
                    "clientVersion": YOUTUBE_WEB_CLIENT_VERSION,
                    "hl": hl,
                    "gl": gl,
                    "utcOffsetMinutes": 480,
                    "userAgent": USER_AGENT,
                    "platform": "DESKTOP"
                },
                "user": { "lockedSafetyMode": false }
            }
        });
        if let Some(token) = continuation.filter(|t| !t.trim().is_empty()) {
            body["continuation"] = Value::String(token.trim().to_string());
        } else if let Some(q) = query {
            body["query"] = Value::String(q.to_string());
            body["params"] = Value::String(YOUTUBE_WEB_SEARCH_VIDEO_PARAMS.to_string());
        }

        let url = format!("{}/youtubei/v1/search?prettyPrint=false", YOUTUBE_WEB_ORIGIN);
        let resp = self
            .http
            .send(|client| {
                client
                    .post(&url)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .header("Origin", YOUTUBE_WEB_ORIGIN)
                    .header("Referer", format!("{}/", YOUTUBE_WEB_ORIGIN))
                    .header("X-YouTube-Client-Name", YOUTUBE_WEB_CLIENT_NAME_NUM)
                    .header("X-YouTube-Client-Version", YOUTUBE_WEB_CLIENT_VERSION)
                    .json(&body)
            })
            .await?;

        crate::api::transport::parse_json_response(resp, "youtube web search").await
    }

    /// 搜索全站 YouTube 视频（对齐手机端 YouTubeMusicClient.searchWebVideos）
    pub async fn search_web_videos(&self, query: &str, limit: usize) -> AppResult<Vec<YtSearchResult>> {
        let trimmed = query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let target = limit.max(1);
        let mut items = Vec::new();
        let mut seen = std::collections::HashSet::new();
        let mut continuation: Option<String> = None;

        for page in 0..2 {
            if items.len() >= target {
                break;
            }
            let root = match self.web_innertube_search(
                if continuation.is_none() { Some(trimmed) } else { None },
                continuation.as_deref(),
            ).await {
                Ok(v) => v,
                Err(err) if page == 0 => return Err(err),
                Err(_) => break,
            };
            for item in parse_web_search_results(&root, target - items.len()) {
                if seen.insert(item.video_id.clone()) {
                    items.push(item);
                }
            }
            // 首屏已召回足够视频时不再强制串行拉第 2 页 continuation（search_all 还会合并 music 结果）
            if page == 0 && items.len() >= 12 {
                break;
            }
            continuation = extract_web_search_continuation(&root);
            if continuation.is_none() {
                break;
            }
        }
        Ok(items)
    }

    /// 解析 YouTube Music 歌曲搜索结果
    pub async fn search_music_songs(&self, query: &str, limit: usize) -> AppResult<Vec<YtSearchResult>> {
        let trimmed = query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let resp = self.search(trimmed).await?;
        Ok(parse_music_search_results(&resp, limit.max(1)))
    }

    /// 合并 YouTube 全站视频 + YouTube Music 歌曲搜索（对齐手机端 YouTubeMusicClient.searchAll）
    pub async fn search_all(&self, query: &str, limit: usize) -> AppResult<Vec<YtSearchResult>> {
        let trimmed = query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let target = limit.max(1);
        let (web_res, music_res) = tokio::join!(
            self.search_web_videos(trimmed, target),
            self.search_music_songs(trimmed, target),
        );
        match (music_res, web_res) {
            (Ok(music), Ok(web)) => Ok(merge_youtube_search_results(music, web, target)),
            (Ok(music), Err(_)) => Ok(music.into_iter().take(target).collect()),
            (Err(_), Ok(web)) => Ok(web.into_iter().take(target).collect()),
            (Err(_), Err(web_err)) => Err(web_err),
        }
    }

    /// 获取音频流 (兼容入口: 委托 playback; 无 auth 时仅 guest 路径)
    /// 正式播放请走 commands 注入 YouTubeAuth, 以便 Premium 生效
    pub async fn get_streams(&self, video_id: &str) -> AppResult<Vec<YtAudioStream>> {
        let _ = self;
        super::playback::resolve_audio_streams(video_id, None).await
    }

    /// 获取歌词（通过 next endpoint）
    pub async fn get_lyrics(&self, video_id: &str) -> AppResult<Option<String>> {
        let body = json!({
            "context": self.build_context(),
            "videoId": video_id,
            "isAudioOnly": true
        });

        let resp = self.innertube_post("next", &body).await?;

        // 歌词在 tabs 中
        let tabs = resp["contents"]["singleColumnMusicWatchNextResultsRenderer"]
            ["tabbedRenderer"]["watchNextTabbedResultsRenderer"]["tabs"]
            .as_array();

        if let Some(tabs) = tabs {
            for tab in tabs {
                let endpoint = &tab["tabRenderer"]["endpoint"];
                if let Some(browse_id) = endpoint["browseEndpoint"]["browseId"].as_str() {
                    if browse_id.starts_with("MPLYt_") {
                        // 获取歌词内容
                        let lyrics_body = json!({
                            "context": self.build_context(),
                            "browseId": browse_id
                        });
                        let lyrics_resp = self.innertube_post("browse", &lyrics_body).await?;
                        let text = lyrics_resp["contents"]["sectionListRenderer"]["contents"]
                            [0]["musicDescriptionShelfRenderer"]["description"]["runs"]
                            [0]["text"].as_str();
                        return Ok(text.map(String::from));
                    }
                }
            }
        }

        Ok(None)
    }

    // 需要登录的 API
    /// 认证版 InnerTube POST: 使用完整 SAPISID*HASH (对齐 Android buildYouTubeInnertubeRequestHeaders)
    async fn innertube_post_auth(
        &self,
        endpoint: &str,
        body: &Value,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<Value> {
        let (data, _) = self.innertube_post_auth_with_session(endpoint, body, auth).await?;
        Ok(data)
    }

    /// 构建 Cookie 头字符串
    /// 只取 music.youtube.com 能用的那一份 Cookie
    ///
    /// 不做域过滤会把 google.com / accounts.google.com 的同名 cookie 一起塞进来，
    /// 而 HSID / SSID 这些在两个域下的值并不相同。Cookie 头里出现重名时服务端
    /// 只认一个，取到 google 那份就等于会话无效 —— 表现是 InnerTube 返回一张
    /// 「请登录」提示页（messageRenderer），而不是报错，于是界面只剩空列表。
    fn music_cookies(
        auth: &crate::auth::state::YouTubeAuth,
    ) -> std::collections::BTreeMap<String, String> {
        super::account::select_cookie_values(&auth.cookies, super::account::MUSIC_HOST)
    }

    fn authorization_header(
        auth: &crate::auth::state::YouTubeAuth,
        user_session_id: &str,
    ) -> AppResult<String> {
        // 与 Cookie 头同源：跨域混用会让签名和实际发送的会话对不上
        let cookies = Self::music_cookies(auth);
        crate::auth::youtube_hash::build_youtube_authorization(
            cookies.get("SAPISID").map(String::as_str),
            cookies.get("__Secure-1PAPISID").map(String::as_str),
            cookies.get("__Secure-3PAPISID").map(String::as_str),
            cookies.get("APISID").map(String::as_str),
            "https://music.youtube.com",
            user_session_id,
        )
        .ok_or_else(|| AppError::Api("No SAPISID for YouTube auth".into()))
    }

    /// 获取当前 YouTube Music 账号资料
    pub async fn get_account_profile(
        &self,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<YouTubeAccountProfile> {
        super::account::get_account_profile(&self.http, auth).await
    }

    /// YouTube Music 首页信息流（需登录）
    pub async fn get_home_feed(
        &self,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "browseId": "FEmusic_home"
        });
        self.innertube_post_auth("browse", &body, auth).await
    }

    /// YouTube Music 用户音乐库歌单（需登录）
    pub async fn get_library_playlists(
        &self,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "browseId": "FEmusic_liked_playlists"
        });
        let data = self.innertube_post_auth("browse", &body, auth).await?;
        // 诊断用：区分「请求没发出」「返回了但目录为空」「返回有内容但前端解析不出」
        log::info!(
            target: "youtube",
            "library playlists response: shelves={}, has_contents={}, node_types=[{}]",
            count_browse_items(&data),
            data.get("contents").is_some(),
            summarize_node_types(&data),
        );
        // 返回的是提示页而不是歌单时，把 YouTube 的原话打出来
        // （「请登录」「暂无内容」是完全不同的问题，不该都表现成空列表）
        if let Some(message) = extract_message_renderer_text(&data) {
            log::warn!(target: "youtube", "library returned a message page: {}", message);
        }
        Ok(data)
    }

    /// YouTube Music 歌单详情（需登录）
    pub async fn get_playlist_detail(
        &self,
        browse_id: &str,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "browseId": browse_id
        });
        self.innertube_post_auth("browse", &body, auth).await
    }

    /// 认证版 InnerTube POST, 并回收 Set-Cookie 用于会话保鲜
    /// 采用轻量 InnerTube + Cookie 方案, 不模拟完整浏览器环境, 避免与移动端会话互相挤掉登录
    async fn innertube_post_auth_with_session(
        &self,
        endpoint: &str,
        body: &Value,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<(Value, Option<crate::auth::state::YouTubeAuth>)> {
        if !auth.has_login() {
            return Err(AppError::Api("YouTube not logged in".into()));
        }
        let cookie_values = Self::music_cookies(auth);
        let cookie_header = super::account::build_cookie_header(&cookie_values);

        // 必须用 bootstrap 而不是硬编码常量：InnerTube 对过期的 clientVersion
        // 往往返回 HTTP 200 + 空目录而不是报错，表现就是「登录了但没有云端歌单」。
        // 同时它提供 visitorData / sessionIndex / userSessionId，Android 也是这么做的。
        let bootstrap = super::account::cached_bootstrap(&self.http, auth).await?;
        let url = format!(
            "{}/{}?prettyPrint=false&key={}",
            INNERTUBE_URL, endpoint, bootstrap.api_key
        );
        let auth_header = Self::authorization_header(auth, &bootstrap.user_session_id)?;

        // 用 bootstrap 的 context 覆盖调用方拼的那份
        let mut body = body.clone();
        body["context"] = bootstrap.context();
        let body = &body;

        let resp = self
            .http
            .send(|client| {
                client
                    .post(&url)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://music.youtube.com")
                    .header("X-Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .header("X-YouTube-Client-Name", "67")
                    .header("X-YouTube-Client-Version", &bootstrap.client_version)
                    .header("X-Goog-Visitor-Id", &bootstrap.visitor_data)
                    .header("Authorization", &auth_header)
                    .header("X-Goog-AuthUser", &bootstrap.session_index)
                    .header("Cookie", &cookie_header)
                    .json(body)
            })
            .await?;

        let set_cookie: Vec<String> = resp
            .headers()
            .get_all(reqwest::header::SET_COOKIE)
            .iter()
            .filter_map(|value| value.to_str().ok().map(str::to_string))
            .collect();

        // 必须先看状态码：401/403 的错误体同样是 JSON，直接 json() 解析会得到
        // 一个"合法但没有内容"的响应，前端只会渲染成空列表，整条链路不报错
        let status = resp.status();
        let body = resp.text().await?;
        if !status.is_success() {
            super::account::invalidate_bootstrap_cache();
            let detail = innertube_error_detail(&body);
            log::warn!(
                target: "youtube",
                "innertube {} failed: HTTP {} {}",
                endpoint,
                status,
                detail,
            );
            return Err(AppError::Api(format!(
                "YouTube request failed: HTTP {status}{}",
                if detail.is_empty() { String::new() } else { format!(" - {detail}") }
            )));
        }
        let data: Value = serde_json::from_str(&body).map_err(|error| {
            AppError::Api(format!("YouTube response is not valid JSON: {error}"))
        })?;
        if let Some(reason) = innertube_rejection_reason(&data) {
            // 被拒往往意味着 bootstrap 过期，丢掉缓存让下次重新抓
            super::account::invalidate_bootstrap_cache();
            log::warn!(target: "youtube", "innertube {} rejected: {}", endpoint, reason);
            return Err(AppError::Api(format!("YouTube request rejected: {reason}")));
        }

        // 若响应携带新的身份 cookie, 合并回会话(保留旧身份, 避免被短暂响应冲掉)
        let updated = if set_cookie.is_empty() {
            None
        } else {
            let observed = super::session::parse_set_cookie_headers(&set_cookie);
            if observed.is_empty() {
                None
            } else {
                let merged = super::session::merge_youtube_auth_cookies(auth, &observed);
                if super::session::youtube_auth_changed(auth, &merged) {
                    Some(merged)
                } else {
                    None
                }
            }
        };

        Ok((data, updated))
    }

    /// 公开歌单详情(无需登录，匿名 InnerTube browse)
    pub async fn get_playlist_detail_public(&self, browse_id: &str) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "browseId": browse_id
        });
        self.innertube_post("browse", &body).await
    }

    /// 公开歌单分页 continuation(无需登录，匿名 InnerTube browse)
    pub async fn continue_playlist_public(&self, continuation: &str) -> AppResult<Value> {
        let body = json!({
            "context": self.build_context(),
            "continuation": continuation
        });
        self.innertube_post("browse", &body).await
    }

    /// 歌单详情(携带会话刷新)
    pub async fn get_playlist_detail_with_session(
        &self,
        browse_id: &str,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<(Value, Option<crate::auth::state::YouTubeAuth>)> {
        let body = json!({
            "context": self.build_context(),
            "browseId": browse_id
        });
        self.innertube_post_auth_with_session("browse", &body, auth).await
    }

    /// 歌单分页 continuation(携带会话刷新)
    pub async fn continue_playlist_with_session(
        &self,
        continuation: &str,
        auth: &crate::auth::state::YouTubeAuth,
    ) -> AppResult<(Value, Option<crate::auth::state::YouTubeAuth>)> {
        let body = json!({
            "context": self.build_context(),
            "continuation": continuation
        });
        self.innertube_post_auth_with_session("browse", &body, auth).await
    }
}

/// 从 InnerTube 错误体里提取可读原因，截断避免把整页 HTML 灌进日志
fn innertube_error_detail(body: &str) -> String {
    const MAX: usize = 200;
    let parsed: Option<Value> = serde_json::from_str(body).ok();
    let message = parsed
        .as_ref()
        .and_then(|value| {
            value
                .pointer("/error/message")
                .or_else(|| value.pointer("/error/status"))
                .and_then(Value::as_str)
        })
        .map(str::to_string)
        .unwrap_or_else(|| body.split_whitespace().collect::<Vec<_>>().join(" "));
    if message.chars().count() <= MAX {
        return message;
    }
    message.chars().take(MAX).collect::<String>() + "…"
}

/// 状态码 200 但内容被拒（登录失效、地区不可用等）时的原因
///
/// InnerTube 这类拒绝同样返回 200，不识别就会静默变成空列表。
fn innertube_rejection_reason(data: &Value) -> Option<String> {
    if let Some(message) = data
        .pointer("/error/message")
        .and_then(Value::as_str)
        .filter(|message| !message.is_empty())
    {
        return Some(message.to_string());
    }
    let status = data
        .pointer("/responseContext/mainAppWebResponseContext/loggedOut")
        .and_then(Value::as_bool);
    if status == Some(true) {
        return Some("YouTube session is signed out".into());
    }
    None
}

/// 粗略统计 browse 响应里的条目数，仅用于诊断
fn count_browse_items(data: &Value) -> usize {
    fn walk(value: &Value, count: &mut usize) {
        match value {
            Value::Object(map) => {
                if map.contains_key("musicTwoRowItemRenderer")
                    || map.contains_key("musicResponsiveListItemRenderer")
                {
                    *count += 1;
                }
                for nested in map.values() {
                    walk(nested, count);
                }
            }
            Value::Array(items) => {
                for nested in items {
                    walk(nested, count);
                }
            }
            _ => {}
        }
    }
    let mut count = 0;
    walk(data, &mut count);
    count
}

/// 列出响应里出现的渲染器 / ViewModel 类型及数量
///
/// YouTube 会不打招呼地改渲染结构（例如从 *Renderer 迁到 *ViewModel），
/// 解析器认不出新类型时表现就是"请求成功但列表为空"。
/// 把真实类型名打出来，下次结构再变可以一眼定位，不用靠猜。
fn summarize_node_types(data: &Value) -> String {
    use std::collections::BTreeMap;

    fn walk(value: &Value, counts: &mut BTreeMap<String, usize>) {
        match value {
            Value::Object(map) => {
                for (key, nested) in map {
                    if key.ends_with("Renderer") || key.ends_with("ViewModel") {
                        *counts.entry(key.clone()).or_default() += 1;
                    }
                    walk(nested, counts);
                }
            }
            Value::Array(items) => items.iter().for_each(|nested| walk(nested, counts)),
            _ => {}
        }
    }

    let mut counts = BTreeMap::new();
    walk(data, &mut counts);
    let mut ordered: Vec<_> = counts.into_iter().collect();
    ordered.sort_by(|left, right| right.1.cmp(&left.1).then_with(|| left.0.cmp(&right.0)));
    ordered
        .into_iter()
        .take(12)
        .map(|(name, count)| format!("{name}={count}"))
        .collect::<Vec<_>>()
        .join(", ")
}


/// 抽取 messageRenderer / messageSubtextRenderer 里的可读文案
fn extract_message_renderer_text(data: &Value) -> Option<String> {
    fn collect_text(node: &Value, out: &mut Vec<String>) {
        match node {
            Value::Object(map) => {
                if let Some(Value::String(text)) = map.get("simpleText") {
                    if !text.trim().is_empty() {
                        out.push(text.trim().to_string());
                    }
                }
                if let Some(Value::Array(runs)) = map.get("runs") {
                    let joined: String = runs
                        .iter()
                        .filter_map(|run| run.get("text").and_then(Value::as_str))
                        .collect();
                    if !joined.trim().is_empty() {
                        out.push(joined.trim().to_string());
                    }
                }
                for nested in map.values() {
                    collect_text(nested, out);
                }
            }
            Value::Array(items) => items.iter().for_each(|nested| collect_text(nested, out)),
            _ => {}
        }
    }

    fn find_message(node: &Value, out: &mut Vec<String>) {
        match node {
            Value::Object(map) => {
                for (key, nested) in map {
                    if key == "messageRenderer" || key == "messageSubtextRenderer" {
                        collect_text(nested, out);
                    }
                    find_message(nested, out);
                }
            }
            Value::Array(items) => items.iter().for_each(|nested| find_message(nested, out)),
            _ => {}
        }
    }

    let mut parts = Vec::new();
    find_message(data, &mut parts);
    parts.dedup();
    if parts.is_empty() {
        None
    } else {
        Some(parts.join(" / "))
    }
}

fn extract_yt_text(node: &Value) -> String {
    if let Some(simple) = node["simpleText"].as_str() {
        return simple.trim().to_string();
    }
    if let Some(runs) = node["runs"].as_array() {
        let joined: String = runs
            .iter()
            .filter_map(|r| r["text"].as_str())
            .collect();
        return joined.trim().to_string();
    }
    String::new()
}

fn is_live_or_upcoming_web_video(renderer: &Value) -> bool {
    if let Some(badges) = renderer["badges"].as_array() {
        for badge in badges {
            let style = badge["metadataBadgeRenderer"]["style"]
                .as_str()
                .unwrap_or("")
                .to_ascii_uppercase();
            if style.contains("LIVE") || style.contains("UPCOMING") {
                return true;
            }
        }
    }
    if let Some(overlays) = renderer["thumbnailOverlays"].as_array() {
        for overlay in overlays {
            let style = overlay["thumbnailOverlayTimeStatusRenderer"]["style"]
                .as_str()
                .unwrap_or("")
                .to_ascii_uppercase();
            if style == "LIVE" || style == "UPCOMING" {
                return true;
            }
        }
    }
    false
}

fn parse_view_count_text(text: &str) -> Option<u64> {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return None;
    }
    let digits: String = trimmed.chars().filter(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() {
        return None;
    }
    // 带中文“万/亿”或英文 K/M/B 缩写时不强拼纯数字，避免误导
    let lower = trimmed.to_ascii_lowercase();
    if lower.contains('万') || lower.contains('亿') || lower.contains('k') || lower.contains('m') || lower.contains('b') {
        return None;
    }
    digits.parse::<u64>().ok()
}

fn find_web_search_sections(root: &Value) -> Vec<&Value> {
    let mut sections = Vec::new();
    if let Some(arr) = root["contents"]["twoColumnSearchResultsRenderer"]["primaryContents"]
        ["sectionListRenderer"]["contents"]
        .as_array()
    {
        sections.extend(arr.iter());
    }
    if let Some(cmds) = root["onResponseReceivedCommands"].as_array() {
        for cmd in cmds {
            if let Some(arr) = cmd["appendContinuationItemsAction"]["continuationItems"].as_array() {
                sections.extend(arr.iter());
            }
        }
    }
    sections
}

pub(crate) fn parse_web_search_results(root: &Value, limit: usize) -> Vec<YtSearchResult> {
    let mut results = Vec::new();
    let mut seen = std::collections::HashSet::new();

    for section in find_web_search_sections(root) {
        let Some(contents) = section["itemSectionRenderer"]["contents"].as_array() else {
            continue;
        };
        for item in contents {
            let renderer = if item["videoRenderer"].is_object() {
                &item["videoRenderer"]
            } else if item["richItemRenderer"]["content"]["videoRenderer"].is_object() {
                &item["richItemRenderer"]["content"]["videoRenderer"]
            } else {
                continue;
            };

            if is_live_or_upcoming_web_video(renderer) {
                continue;
            }

            let video_id = renderer["videoId"].as_str().unwrap_or("").trim();
            let title = extract_yt_text(&renderer["title"]);
            if video_id.is_empty() || title.is_empty() || !seen.insert(video_id.to_string()) {
                continue;
            }

            let artist = [
                extract_yt_text(&renderer["ownerText"]),
                extract_yt_text(&renderer["longBylineText"]),
                extract_yt_text(&renderer["shortBylineText"]),
            ]
            .into_iter()
            .find(|s| !s.is_empty())
            .unwrap_or_default();

            let duration_ms = super::duration::extract_track_duration_ms(renderer);
            let thumbnail_url = renderer["thumbnail"]["thumbnails"]
                .as_array()
                .and_then(|arr| arr.last())
                .and_then(|t| t["url"].as_str())
                .map(|u| {
                    if u.starts_with("//") {
                        format!("https:{u}")
                    } else {
                        u.to_string()
                    }
                });
            let play_count = parse_view_count_text(&extract_yt_text(&renderer["viewCountText"]));

            results.push(YtSearchResult {
                video_id: video_id.to_string(),
                title,
                artist,
                album: String::new(),
                duration_ms,
                thumbnail_url,
                play_count,
            });
            if results.len() >= limit {
                return results;
            }
        }
    }

    results
}

fn extract_web_search_continuation(root: &Value) -> Option<String> {
    for section in find_web_search_sections(root) {
        if let Some(token) = section["continuationItemRenderer"]["continuationEndpoint"]
            ["continuationCommand"]["token"]
            .as_str()
            .map(str::trim)
            .filter(|t| !t.is_empty())
        {
            return Some(token.to_string());
        }
    }
    None
}

pub(crate) fn parse_music_search_results(resp: &Value, limit: usize) -> Vec<YtSearchResult> {
    let mut results = Vec::new();
    let mut seen = std::collections::HashSet::new();

    let Some(contents) = resp["contents"]["tabbedSearchResultsRenderer"]["tabs"]
        .get(0)
        .and_then(|t| t["tabRenderer"]["content"]["sectionListRenderer"]["contents"].as_array())
    else {
        return results;
    };

    for section in contents {
        let Some(items) = section["musicShelfRenderer"]["contents"].as_array() else {
            continue;
        };
        for item in items {
            let renderer = &item["musicResponsiveListItemRenderer"];
            let video_id = renderer["overlay"]["musicItemThumbnailOverlayRenderer"]
                ["content"]["musicPlayButtonRenderer"]["playNavigationEndpoint"]
                ["watchEndpoint"]["videoId"]
                .as_str()
                .or_else(|| {
                    renderer["flexColumns"].get(0).and_then(|c| {
                        c["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"]
                            .get(0)
                            .and_then(|r| {
                                r["navigationEndpoint"]["watchEndpoint"]["videoId"].as_str()
                            })
                    })
                });

            let Some(vid) = video_id.map(str::trim).filter(|s| !s.is_empty()) else {
                continue;
            };
            if !seen.insert(vid.to_string()) {
                continue;
            }

            let title = renderer["flexColumns"]
                .get(0)
                .and_then(|c| {
                    c["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"]
                        .get(0)
                        .and_then(|r| r["text"].as_str())
                })
                .unwrap_or("")
                .trim()
                .to_string();
            if title.is_empty() {
                continue;
            }

            let artist = renderer["flexColumns"]
                .get(1)
                .and_then(|c| {
                    c["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"]
                        .get(0)
                        .and_then(|r| r["text"].as_str())
                })
                .unwrap_or("")
                .trim()
                .to_string();

            let thumbnail_url = renderer["thumbnail"]["musicThumbnailRenderer"]
                ["thumbnail"]["thumbnails"]
                .as_array()
                .and_then(|arr| arr.last())
                .and_then(|t| t["url"].as_str())
                .map(String::from);

            let duration_ms = super::duration::extract_track_duration_ms(renderer);

            results.push(YtSearchResult {
                video_id: vid.to_string(),
                title,
                artist,
                album: String::new(),
                duration_ms,
                thumbnail_url,
                play_count: None,
            });
            if results.len() >= limit {
                return results;
            }
        }
    }

    results
}

/// 合并全站视频与 YouTube Music 歌曲结果：按 video_id 去重，并优先保留完整古典/音乐会全站视频与 YTM 音轨
pub(crate) fn merge_youtube_search_results(
    music_results: Vec<YtSearchResult>,
    web_results: Vec<YtSearchResult>,
    limit: usize,
) -> Vec<YtSearchResult> {
    let mut merged: Vec<YtSearchResult> = Vec::new();
    let mut index_by_id: std::collections::HashMap<String, usize> = std::collections::HashMap::new();

    // 交错放入全站视频与 YTM 歌曲，既能立刻搜到全站音乐会/完整录音，又保留 YTM 高清音轨
    let mut web_iter = web_results.into_iter();
    let mut music_iter = music_results.into_iter();
    let push_item = |merged: &mut Vec<YtSearchResult>,
                     index_by_id: &mut std::collections::HashMap<String, usize>,
                     item: YtSearchResult| {
        if let Some(&idx) = index_by_id.get(&item.video_id) {
            let existing = &mut merged[idx];
            if existing.duration_ms == 0 && item.duration_ms > 0 {
                existing.duration_ms = item.duration_ms;
            }
            if existing.artist.is_empty() && !item.artist.is_empty() {
                existing.artist = item.artist;
            }
            if existing.thumbnail_url.is_none() && item.thumbnail_url.is_some() {
                existing.thumbnail_url = item.thumbnail_url;
            }
            if existing.play_count.is_none() && item.play_count.is_some() {
                existing.play_count = item.play_count;
            }
        } else {
            index_by_id.insert(item.video_id.clone(), merged.len());
            merged.push(item);
        }
    };

    loop {
        let w = web_iter.next();
        let m = music_iter.next();
        if w.is_none() && m.is_none() {
            break;
        }
        if let Some(item) = w {
            push_item(&mut merged, &mut index_by_id, item);
        }
        if let Some(item) = m {
            push_item(&mut merged, &mut index_by_id, item);
        }
        if merged.len() >= limit {
            break;
        }
    }

    merged.truncate(limit);
    merged
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::auth::state::{CookieEntry, YouTubeAuth};

    fn cookie(name: &str, value: &str, domain: &str) -> CookieEntry {
        CookieEntry {
            name: name.into(),
            value: value.into(),
            domain: domain.into(),
        }
    }

    /// 回归：同名 cookie 在 google.com 与 youtube.com 下的值并不相同
    ///
    /// 不做域过滤时 Cookie 头会出现重名，服务端只认一个，取到 google 那份
    /// 就等于会话无效；InnerTube 不会报错，而是回一张「请登录」提示页
    /// （messageRenderer），界面于是只剩空列表。
    #[test]
    fn music_cookies_never_mix_in_other_domains() {
        let auth = YouTubeAuth {
            cookies: vec![
                cookie("HSID", "google-value", "google.com"),
                cookie("HSID", "youtube-value", ".youtube.com"),
                cookie("SSID", "google-ssid", "google.com"),
                cookie("SSID", "youtube-ssid", ".youtube.com"),
                cookie("SAPISID", "shared", ".youtube.com"),
                cookie("__Host-GAPS", "accounts-only", "accounts.google.com"),
            ],
            nickname: None,
            avatar_url: None,
        };

        let selected = YouTubeClient::music_cookies(&auth);

        assert_eq!(selected.get("HSID").map(String::as_str), Some("youtube-value"));
        assert_eq!(selected.get("SSID").map(String::as_str), Some("youtube-ssid"));
        assert_eq!(selected.get("SAPISID").map(String::as_str), Some("shared"));
        // 其它域的 cookie 不得混入
        assert!(!selected.contains_key("__Host-GAPS"));

        // 渲染出的 Cookie 头里不能出现重名
        let header = super::super::account::build_cookie_header(&selected);
        let names: Vec<&str> = header
            .split("; ")
            .filter_map(|pair| pair.split('=').next())
            .collect();
        let mut unique = names.clone();
        unique.sort_unstable();
        unique.dedup();
        assert_eq!(names.len(), unique.len(), "duplicate cookie names: {header}");
    }

    #[test]
    fn parses_youtube_web_search_videos_and_skips_live() {
        let payload = json!({
            "contents": {
                "twoColumnSearchResultsRenderer": {
                    "primaryContents": {
                        "sectionListRenderer": {
                            "contents": [{
                                "itemSectionRenderer": {
                                    "contents": [
                                        {
                                            "videoRenderer": {
                                                "videoId": "abc123XYZ",
                                                "title": { "runs": [{ "text": "Bach: Goldberg Variations BWV 988 - Glenn Gould" }] },
                                                "ownerText": { "runs": [{ "text": "Classical Vault" }] },
                                                "lengthText": { "simpleText": "51:12" },
                                                "viewCountText": { "simpleText": "1,234,567 views" },
                                                "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg" }] }
                                            }
                                        },
                                        {
                                            "videoRenderer": {
                                                "videoId": "live999",
                                                "title": { "runs": [{ "text": "24/7 Classical Radio LIVE" }] },
                                                "badges": [{ "metadataBadgeRenderer": { "style": "BADGE_STYLE_TYPE_LIVE_NOW" } }]
                                            }
                                        }
                                    ]
                                }
                            }]
                        }
                    }
                }
            }
        });

        let parsed = parse_web_search_results(&payload, 10);
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].video_id, "abc123XYZ");
        assert_eq!(parsed[0].artist, "Classical Vault");
        assert_eq!(parsed[0].duration_ms, (51 * 60 + 12) * 1000);
        assert_eq!(parsed[0].play_count, Some(1_234_567));
    }

    #[test]
    fn merges_web_and_music_results_deduplicating_by_video_id() {
        let web = vec![
            YtSearchResult {
                video_id: "v1".into(),
                title: "Full Concert".into(),
                artist: "Philharmonic".into(),
                album: String::new(),
                duration_ms: 3600_000,
                thumbnail_url: Some("https://i.ytimg.com/vi/v1/hq.jpg".into()),
                play_count: Some(50000),
            },
            YtSearchResult {
                video_id: "v2".into(),
                title: "Web Recording".into(),
                artist: "Pianist".into(),
                album: String::new(),
                duration_ms: 0,
                thumbnail_url: None,
                play_count: None,
            },
        ];
        let music = vec![
            YtSearchResult {
                video_id: "v2".into(),
                title: "YTM Track".into(),
                artist: "Pianist".into(),
                album: String::new(),
                duration_ms: 240_000,
                thumbnail_url: Some("https://lh3.googleusercontent.com/v2".into()),
                play_count: None,
            },
            YtSearchResult {
                video_id: "v3".into(),
                title: "YTM Exclusive".into(),
                artist: "Orchestra".into(),
                album: String::new(),
                duration_ms: 300_000,
                thumbnail_url: None,
                play_count: None,
            },
        ];

        let merged = merge_youtube_search_results(music, web, 10);
        let ids: Vec<&str> = merged.iter().map(|r| r.video_id.as_str()).collect();
        assert_eq!(ids, vec!["v1", "v2", "v3"]);
        assert_eq!(merged[1].duration_ms, 240_000);
        assert!(merged[1].thumbnail_url.is_some());
    }
}
