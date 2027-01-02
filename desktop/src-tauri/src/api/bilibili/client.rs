// B站 API 客户端
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::BTreeMap;
use std::sync::{Arc, OnceLock};
use std::time::{Duration, Instant};
use reqwest::cookie::CookieStore;
use tokio::sync::Mutex as TokioMutex;

use crate::error::{AppError, AppResult};
use crate::api::transport::{parse_json_response, FallbackHttp};
use super::{locale, wbi};

mod radar;
mod uploader;
pub use uploader::{BiliUploaderProfile, BiliUploaderVideoPage};

const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
const MIXIN_KEY_TTL: Duration = Duration::from_secs(10 * 60);

type MixinKeyCache = TokioMutex<Option<(String, Instant)>>;
type BuvidCache = TokioMutex<Option<(String, Instant)>>;

fn mixin_key_cache() -> &'static MixinKeyCache {
    static CACHE: OnceLock<MixinKeyCache> = OnceLock::new();
    CACHE.get_or_init(|| TokioMutex::new(None))
}

fn buvid_cache() -> &'static BuvidCache {
    static CACHE: OnceLock<BuvidCache> = OnceLock::new();
    CACHE.get_or_init(|| TokioMutex::new(None))
}

pub struct BiliClient {
    http: FallbackHttp,
    cookie_jar: Option<Arc<reqwest::cookie::Jar>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BiliAudioStream {
    pub url: String,
    pub bandwidth: u64,
    pub codecs: String,
    pub quality_id: u32,
}

/// B 站 `voice_balance=1` 返回的响度元数据（部分投稿存在）
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliLoudnessInfo {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub measured_i: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub measured_lra: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub measured_tp: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub target_tp: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub normal_target_i: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub high_dynamic_target_i: Option<f64>,
}

fn parse_optional_f64(value: Option<&Value>) -> Option<f64> {
    let val = value?;
    val.as_f64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse::<f64>().ok()))
        .filter(|v| v.is_finite())
}

fn is_bili_placeholder_value(v: f64) -> bool {
    !v.is_finite() || (v - 0.001).abs() < 1e-6
}

fn parse_bili_loudness(resp: &Value) -> Option<BiliLoudnessInfo> {
    let vol = resp
        .pointer("/data/volume")
        .or_else(|| resp.pointer("/data/dash/volume"))
        .or_else(|| resp.pointer("/data/volume_info"))
        .or_else(|| resp.pointer("/data/dash/volume_info"))?;
    let info = BiliLoudnessInfo {
        measured_i: parse_optional_f64(vol.get("measured_i"))
            .filter(|&v| !is_bili_placeholder_value(v) && v < 0.0),
        measured_lra: parse_optional_f64(vol.get("measured_lra"))
            .filter(|&v| !is_bili_placeholder_value(v) && v >= 0.0),
        measured_tp: parse_optional_f64(vol.get("measured_tp"))
            .filter(|&v| !is_bili_placeholder_value(v)),
        target_tp: parse_optional_f64(vol.get("target_tp")),
        normal_target_i: parse_optional_f64(vol.get("normal_target_i")),
        high_dynamic_target_i: parse_optional_f64(vol.get("high_dynamic_target_i")),
    };
    if info.measured_i.is_some() || info.measured_tp.is_some() || info.measured_lra.is_some() {
        Some(info)
    } else {
        None
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BiliVideoInfo {
    pub bvid: String,
    pub avid: u64,
    pub title: String,
    pub owner: String,
    pub cover: String,
    pub cid: u64,
    pub duration: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BiliViewPoint {
    pub content: String,
    pub from_sec: u64,
    pub to_sec: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliChapterItem {
    pub label: String,
    pub start_seconds: u64,
    pub end_seconds: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliVideoPageItem {
    pub page: u64,
    pub cid: u64,
    pub part: String,
    pub duration: u64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub original_part: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BiliComment {
    pub rpid: String,
    pub message: String,
}

/// Source Inspector 用：视频来源简介（标题/UP/发布时间/简介/统计）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliSourceInfo {
    pub bvid: String,
    pub avid: u64,
    pub title: String,
    pub owner: String,
    pub owner_mid: u64,
    pub pubdate: i64,
    pub desc: String,
    pub cover: String,
    pub cid: u64,
    pub duration: u64,
    pub tname: String,
    pub stat_view: u64,
    pub stat_danmaku: u64,
    pub stat_reply: u64,
    pub stat_favorite: u64,
    pub stat_coin: u64,
    pub stat_share: u64,
    pub stat_like: u64,
    #[serde(default)]
    pub is_translated: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub original_title: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub pages: Vec<BiliVideoPageItem>,
}

/// Source Inspector 用：单条评论（主楼附带接口自带的前排回复预览，完整楼中楼按需分页）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliCommentItem {
    pub rpid: String,
    pub mid: u64,
    pub uname: String,
    pub avatar: String,
    pub ctime: i64,
    pub message: String,
    pub like: u64,
    pub rcount: u64,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub replies_preview: Vec<BiliCommentItem>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub original_message: Option<String>,
}

/// Source Inspector 用：评论分页结果。调用方不得用 items.isEmpty 推断状态。
/// 主评论楼使用 cursor 翻页（`nextCursor == 0` 表示到末尾）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliCommentPage {
    pub comments: Vec<BiliCommentItem>,
    pub page_num: u64,
    pub page_size: u64,
    pub total: u64,
    pub has_more: bool,
    pub next_cursor: u64,
}

fn parse_comment_item(item: &Value) -> Option<BiliCommentItem> {
    parse_comment_item_with_depth(item, 0)
}

fn parse_comment_item_with_depth(item: &Value, depth: u8) -> Option<BiliCommentItem> {
    let rpid = item
        .get("rpid_str")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty() && *s != "0")
        .map(str::to_string)
        .or_else(|| {
            item.get("rpid")
                .and_then(|v| v.as_u64())
                .filter(|id| *id > 0)
                .map(|id| id.to_string())
        })
        .or_else(|| {
            item.get("rpid")
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty() && *s != "0")
                .map(str::to_string)
        })
        .unwrap_or_default();
    let raw_message = item
        .get("content")
        .and_then(|c| c.get("message"))
        .and_then(|m| m.as_str())
        .unwrap_or("");
    let translated_message = item
        .get("translated_content")
        .and_then(|c| c.get("message"))
        .and_then(|m| m.as_str());
    let (message, original_message) = locale::prefer_translated(translated_message, raw_message);
    if rpid.is_empty() || message.is_empty() {
        return None;
    }
    let raw_avatar = item
        .get("member")
        .and_then(|m| m.get("avatar").or_else(|| m.get("face")))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim();
    let avatar = if let Some(rest) = raw_avatar.strip_prefix("http://") {
        format!("https://{rest}")
    } else {
        raw_avatar.to_string()
    };
    let replies_preview = if depth == 0 {
        item.get("replies")
            .and_then(|v| v.as_array())
            .map(|arr| {
                arr.iter()
                    .take(3)
                    .filter_map(|child| parse_comment_item_with_depth(child, depth + 1))
                    .collect()
            })
            .unwrap_or_default()
    } else {
        Vec::new()
    };
    Some(BiliCommentItem {
        rpid,
        mid: item.get("mid").and_then(|v| v.as_u64()).unwrap_or(0),
        uname: item
            .get("member")
            .and_then(|m| m.get("uname"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string(),
        avatar,
        ctime: item.get("ctime").and_then(|v| v.as_i64()).unwrap_or(0),
        message,
        like: item.get("like").and_then(|v| v.as_u64()).unwrap_or(0),
        rcount: item.get("rcount").and_then(|v| v.as_u64()).unwrap_or(0),
        replies_preview,
        original_message,
    })
}

fn parse_comment_page(resp: &Value, page_num: u64, page_size: u64) -> BiliCommentPage {
    // 楼中楼（x/v2/reply/reply）：pn 分页，total 取 page.count。
    let data = &resp["data"];
    let comments: Vec<BiliCommentItem> = data
        .get("replies")
        .and_then(|v| v.as_array())
        .map(|items| items.iter().filter_map(parse_comment_item).collect())
        .unwrap_or_default();
    let total = data
        .get("page")
        .and_then(|p| p.get("count"))
        .and_then(|v| v.as_u64())
        .unwrap_or(0);
    let has_more = if total > 0 {
        page_num.saturating_mul(page_size) < total
    } else {
        // total 缺失时按“本页是否填满”判断，避免永久 loading
        (comments.len() as u64) >= page_size && page_size > 0
    };
    BiliCommentPage {
        comments,
        page_num,
        page_size,
        total,
        has_more,
        next_cursor: 0,
    }
}

fn map_bili_send_error(code: i64, msg: &str) -> String {
    match code {
        -101 | 1020 => crate::i18n::msg(
            "账号未登录，请在设置中登录 Bilibili 账号",
            "Not signed in. Please sign in to your Bilibili account in Settings.",
        )
        .into(),
        -111 => crate::i18n::msg(
            "登录校验失败 (csrf)，请在设置中重新登录 Bilibili 账号",
            "Login verification failed (csrf). Please sign in to your Bilibili account again in Settings.",
        )
        .into(),
        12002 => crate::i18n::msg(
            "评论区已关闭或无法评论",
            "Comments are disabled or unavailable for this video.",
        )
        .into(),
        12015 => crate::i18n::msg(
            "发言过于频繁，请稍后再试",
            "Posting too frequently. Please try again later.",
        )
        .into(),
        12025 => crate::i18n::msg(
            "评论字数超出限制",
            "Comment exceeds the maximum length.",
        )
        .into(),
        _ => {
            let trimmed = msg.trim();
            if trimmed.is_empty() {
                if crate::i18n::is_zh() {
                    format!("评论发送失败 (code={code})")
                } else {
                    format!("Failed to post comment (code={code})")
                }
            } else {
                trimmed.to_string()
            }
        }
    }
}

fn parse_send_comment_response(resp: &Value, fallback_message: &str) -> BiliCommentItem {
    let data = &resp["data"];
    if let Some(reply) = data.get("reply") {
        if let Some(item) = parse_comment_item(reply) {
            return item;
        }
    }
    let rpid = data
        .get("rpid_str")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| {
            data.get("rpid")
                .and_then(|v| v.as_u64())
                .filter(|id| *id > 0)
                .map(|id| id.to_string())
        })
        .unwrap_or_else(|| format!("local-{}", chrono::Utc::now().timestamp_millis()));
    BiliCommentItem {
        rpid,
        mid: 0,
        uname: crate::i18n::msg("我", "Me").into(),
        avatar: String::new(),
        ctime: chrono::Utc::now().timestamp(),
        message: fallback_message.to_string(),
        like: 0,
        rcount: 0,
        replies_preview: Vec::new(),
        original_message: None,
    }
}

fn parse_main_comment_page(resp: &Value, page_num: u64, page_size: u64) -> BiliCommentPage {
    // 主评论楼（x/v2/reply/main）：cursor 翻页。旧 x/v2/reply 的热度排序只有
    // 第一页有数据，翻页必须走 main 接口，否则滚动 5 页必定提前 END。
    let data = &resp["data"];
    let comments: Vec<BiliCommentItem> = data
        .get("replies")
        .and_then(|v| v.as_array())
        .map(|items| items.iter().filter_map(parse_comment_item).collect())
        .unwrap_or_default();
    let cursor = &data["cursor"];
    let total = cursor.get("all_count").and_then(|v| v.as_u64()).unwrap_or(0);
    let is_end = cursor.get("is_end").and_then(|v| v.as_bool()).unwrap_or(true);
    let next = cursor.get("next").and_then(|v| v.as_u64()).unwrap_or(0);
    let has_more = !is_end && !comments.is_empty();
    BiliCommentPage {
        comments,
        page_num,
        page_size,
        total,
        has_more,
        next_cursor: if has_more { next } else { 0 },
    }
}

impl BiliClient {
    pub fn new(http: &Client) -> Self {
        Self::with_transport(FallbackHttp::new(http, "bilibili"))
    }

    pub fn with_transport(http: FallbackHttp) -> Self {
        Self {
            http,
            cookie_jar: None,
        }
    }

    pub fn with_cookie_jar(mut self, cookie_jar: Arc<reqwest::cookie::Jar>) -> Self {
        self.cookie_jar = Some(cookie_jar);
        self
    }

    /// 获取或刷新 mixin_key
    async fn ensure_mixin_key(&self) -> AppResult<String> {
        // BiliClient 按命令临时构造，缓存必须放在客户端之外；用异步锁
        // 合并并发冷启动，避免收藏夹分页同时触发多次 nav（AP-02）
        let mut cache = mixin_key_cache().lock().await;
        if let Some((key, expires_at)) = cache.as_ref() {
            if *expires_at > Instant::now() {
                return Ok(key.clone());
            }
        }

        let guest_buvid = self.ensure_guest_buvid().await;
        let resp: Value = self
            .http
            .send(|client| {
                let req = client
                    .get("https://api.bilibili.com/x/web-interface/nav")
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.bilibili.com");
                if let Some(ref cookie) = guest_buvid {
                    req.header("Cookie", cookie)
                } else {
                    req
                }
            })
            .await
            .map(|resp| parse_json_response::<Value>(resp, "bilibili nav"))?
            .await?;

        let img_url = resp["data"]["wbi_img"]["img_url"].as_str()
            .ok_or_else(|| AppError::Api("No wbi img_url".into()))?;
        let sub_url = resp["data"]["wbi_img"]["sub_url"].as_str()
            .ok_or_else(|| AppError::Api("No wbi sub_url".into()))?;

        // 提取文件名（去掉路径和扩展名）
        let img_key = img_url.rsplit('/').next().unwrap_or("")
            .split('.').next().unwrap_or("");
        let sub_key = sub_url.rsplit('/').next().unwrap_or("")
            .split('.').next().unwrap_or("");

        let key = wbi::get_mixin_key(img_key, sub_key);
        *cache = Some((key.clone(), Instant::now() + MIXIN_KEY_TTL));
        Ok(key)
    }

    /// 自动拉取并缓存 B 站 buvid3/buvid4，防止 playurl / view / search / rcmd 返回 HTTP 412。
    /// 若挂载了共享 cookie_jar：仅在缺少 buvid3 时注入 jar（不覆盖已有 SESSDATA），绝不手动设置 Cookie 头。
    async fn ensure_guest_buvid(&self) -> Option<String> {
        if let Some(ref jar) = self.cookie_jar {
            if Self::jar_has_buvid3(jar) {
                return None;
            }
        }
        let mut cache = buvid_cache().lock().await;
        if let Some((cookie, expires_at)) = cache.as_ref() {
            if *expires_at > Instant::now() {
                if let Some(ref jar) = self.cookie_jar {
                    Self::inject_guest_buvid_into_jar(jar, cookie);
                    return None;
                }
                return Some(cookie.clone());
            }
        }
        let resp = self
            .http
            .send(|client| {
                client
                    .get("https://api.bilibili.com/x/frontend/finger/spi")
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.bilibili.com/")
            })
            .await
            .ok()?;
        let body: Value = parse_json_response(resp, "bilibili spi").await.ok()?;
        let b3 = body["data"]["b_3"].as_str().filter(|s| !s.is_empty())?;
        let b4 = body["data"]["b_4"].as_str().unwrap_or("");
        let cookie = if b4.is_empty() {
            format!("buvid3={b3}")
        } else {
            format!("buvid3={b3}; buvid4={b4}")
        };
        *cache = Some((cookie.clone(), Instant::now() + Duration::from_secs(6 * 3600)));
        if let Some(ref jar) = self.cookie_jar {
            Self::inject_guest_buvid_into_jar(jar, &cookie);
            return None;
        }
        Some(cookie)
    }

    fn jar_has_buvid3(jar: &reqwest::cookie::Jar) -> bool {
        let Ok(url) = "https://api.bilibili.com/".parse::<reqwest::Url>() else {
            return false;
        };
        jar.cookies(&url)
            .and_then(|header| header.to_str().ok().map(str::to_owned))
            .is_some_and(|text| {
                text.split(';').any(|p| {
                    p.trim()
                        .strip_prefix("buvid3=")
                        .is_some_and(|v| !v.is_empty())
                })
            })
    }

    fn inject_guest_buvid_into_jar(jar: &reqwest::cookie::Jar, cookie: &str) {
        let Ok(url) = "https://www.bilibili.com/".parse::<reqwest::Url>() else {
            return;
        };
        for pair in cookie.split(';') {
            let trimmed = pair.trim();
            if !trimmed.is_empty() {
                jar.add_cookie_str(&format!("{trimmed}; Domain=.bilibili.com; Path=/"), &url);
            }
        }
    }

    /// 带 Wbi 签名的 GET 请求（遇瞬时 403/412/网络抖动自动退避重试，最多 3 次）
    async fn wbi_get(&self, url: &str, params: BTreeMap<String, String>) -> AppResult<Value> {
        self.wbi_get_with_locale(url, params, false).await
    }

    async fn wbi_get_with_locale(
        &self,
        url: &str,
        mut params: BTreeMap<String, String>,
        apply_locale: bool,
    ) -> AppResult<Value> {
        let target_lang = if apply_locale {
            locale::apply_locale_param(&mut params)
        } else {
            None
        };
        let referer = locale::localize_referer("https://www.bilibili.com/", target_lang);
        let mut last_err = None;
        for attempt in 0..3 {
            if attempt > 0 {
                let backoff_ms = if attempt == 1 { 350 } else { 850 };
                tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
            }
            let mixin_key = match self.ensure_mixin_key().await {
                Ok(key) => key,
                Err(err) if attempt < 2 => {
                    *mixin_key_cache().lock().await = None;
                    last_err = Some(err);
                    continue;
                }
                Err(err) => return Err(err),
            };
            let guest_buvid = self.ensure_guest_buvid().await;
            let mut signed = params.clone();
            wbi::sign_params(&mut signed, &mixin_key);

            let query: String = signed.iter()
                .map(|(k, v)| format!("{}={}", urlencoding::encode(k), urlencoding::encode(v)))
                .collect::<Vec<_>>()
                .join("&");

            let full_url = format!("{}?{}", url, query);
            let resp = match self
                .http
                .send(|client| {
                    let req = client
                        .get(&full_url)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", &referer)
                        .header("Origin", "https://www.bilibili.com");
                    if let Some(ref cookie) = guest_buvid {
                        req.header("Cookie", cookie)
                    } else {
                        req
                    }
                })
                .await
            {
                Ok(resp) => resp,
                Err(err) if attempt < 2 => {
                    last_err = Some(AppError::Network(err));
                    continue;
                }
                Err(err) => return Err(AppError::Network(err)),
            };
            let status = resp.status().as_u16();
            if matches!(status, 403 | 412 | 429) && attempt < 2 {
                // 失效一次 mixin_key 缓存并退避重试
                *mixin_key_cache().lock().await = None;
                last_err = Some(AppError::Api(format!("bilibili wbi: HTTP {status}")));
                continue;
            }
            let body: Value = match parse_json_response(resp, "bilibili wbi").await {
                Ok(body) => body,
                Err(err) if attempt < 2 => {
                    *mixin_key_cache().lock().await = None;
                    last_err = Some(err);
                    continue;
                }
                Err(err) => return Err(err),
            };
            let code = body["code"].as_i64();
            if matches!(code, Some(-403) | Some(-412) | Some(-352)) && attempt < 2 {
                *mixin_key_cache().lock().await = None;
                last_err = Some(AppError::Api(format!("Bili API error: {}", body["message"])));
                continue;
            }
            if code != Some(0) {
                let code_num = code.unwrap_or(-1);
                return Err(AppError::Api(format!(
                    "Bili API error ({code_num}): {}",
                    body["message"]
                )));
            }
            return Ok(body);
        }
        Err(last_err.unwrap_or_else(|| AppError::Api("Bili WBI request failed".into())))
    }

    /// 普通 GET 请求（收藏夹类接口对齐 Android BiliClient，不走冗余 WBI，减少风控 403/412）
    async fn plain_get(&self, url: &str, params: &BTreeMap<String, String>, referer: &str) -> AppResult<Value> {
        self.plain_get_with_origin(url, params, referer, "https://space.bilibili.com").await
    }

    async fn plain_get_localized(&self, url: &str, mut params: BTreeMap<String, String>, referer: &str) -> AppResult<Value> {
        let target_lang = locale::apply_locale_param(&mut params);
        let eff_referer = locale::localize_referer(referer, target_lang);
        self.plain_get_with_origin(url, &params, &eff_referer, "https://space.bilibili.com").await
    }

    async fn plain_get_with_origin_localized(
        &self,
        url: &str,
        mut params: BTreeMap<String, String>,
        referer: &str,
        origin: &str,
    ) -> AppResult<Value> {
        let target_lang = locale::apply_locale_param(&mut params);
        let eff_referer = locale::localize_referer(referer, target_lang);
        self.plain_get_with_origin(url, &params, &eff_referer, origin).await
    }

    /// 可指定 Origin 的普通 GET 请求（供无需 WBI 签名的接口如 archive/related 使用）
    async fn plain_get_with_origin(
        &self,
        url: &str,
        params: &BTreeMap<String, String>,
        referer: &str,
        origin: &str,
    ) -> AppResult<Value> {
        let mut last_err = None;
        for attempt in 0..2 {
            if attempt > 0 {
                tokio::time::sleep(Duration::from_millis(400)).await;
            }
            let resp = self
                .http
                .send(|client| {
                    client
                        .get(url)
                        .query(params)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", referer)
                        .header("Origin", origin)
                })
                .await?;
            let status = resp.status().as_u16();
            if matches!(status, 403 | 412 | 429) && attempt == 0 {
                last_err = Some(AppError::Api(format!("bilibili api: HTTP {status}")));
                continue;
            }
            let body: Value = parse_json_response(resp, "bilibili api").await?;
            let code = body["code"].as_i64();
            if matches!(code, Some(-403) | Some(-412) | Some(-352)) && attempt == 0 {
                last_err = Some(AppError::Api(format!(
                    "Bili API error ({}): {}",
                    code.unwrap_or(-1),
                    body["message"]
                )));
                continue;
            }
            if code != Some(0) {
                return Err(AppError::Api(format!(
                    "Bili API error ({}): {}",
                    code.unwrap_or(-1),
                    body["message"]
                )));
            }
            return Ok(body);
        }
        Err(last_err.unwrap_or_else(|| AppError::Api("Bili request failed".into())))
    }

    /// 获取视频信息
    pub async fn get_video_info(&self, bvid: &str) -> AppResult<BiliVideoInfo> {
        let mut params = BTreeMap::new();
        params.insert("bvid".into(), bvid.into());

        let resp = self
            .wbi_get_with_locale("https://api.bilibili.com/x/web-interface/wbi/view", params, true)
            .await?;
        let data = &resp["data"];
        let (title, _) = locale::prefer_translated(
            data["translated_title"].as_str(),
            data["title"].as_str().unwrap_or(""),
        );

        Ok(BiliVideoInfo {
            bvid: bvid.to_string(),
            avid: data["aid"].as_u64().unwrap_or(0),
            title,
            owner: data["owner"]["name"].as_str().unwrap_or("").to_string(),
            cover: data["pic"].as_str().unwrap_or("").to_string(),
            cid: data["cid"].as_u64().unwrap_or(0),
            duration: data["duration"].as_u64().unwrap_or(0),
        })
    }

    /// 获取音频流 URL（DASH 模式）
    pub async fn get_audio_url(&self, bvid: &str, cid: u64) -> AppResult<Vec<BiliAudioStream>> {
        let (streams, _) = self.get_audio_url_with_loudness(bvid, cid).await?;
        Ok(streams)
    }

    /// 获取音频流 URL 及 B 站返回的响度元数据（`voice_balance=1`）
    pub async fn get_audio_url_with_loudness(
        &self,
        bvid: &str,
        cid: u64,
    ) -> AppResult<(Vec<BiliAudioStream>, Option<BiliLoudnessInfo>)> {
        let mut params = BTreeMap::new();
        params.insert("bvid".into(), bvid.into());
        params.insert("cid".into(), cid.to_string());
        params.insert("fnval".into(), "272".into()); // DASH + Dolby
        params.insert("fnver".into(), "0".into());
        params.insert("fourk".into(), "0".into());
        params.insert("otype".into(), "json".into());
        params.insert("platform".into(), "pc".into());
        params.insert("voice_balance".into(), "1".into());

        let resp = self.wbi_get("https://api.bilibili.com/x/player/wbi/playurl", params).await?;
        let loudness = parse_bili_loudness(&resp);
        let dash = &resp["data"]["dash"];

        let mut streams = Vec::new();

        let push_stream = |out: &mut Vec<BiliAudioStream>,
                           obj: &serde_json::Map<String, Value>,
                           codecs: String,
                           quality_id: u32| {
            let bandwidth = obj.get("bandwidth").and_then(|v| v.as_u64()).unwrap_or(0);
            if let Some(url) = obj
                .get("baseUrl")
                .or_else(|| obj.get("base_url"))
                .and_then(|v| v.as_str())
                .filter(|s| !s.is_empty())
            {
                out.push(BiliAudioStream {
                    url: url.to_string(),
                    bandwidth,
                    codecs: codecs.clone(),
                    quality_id,
                });
            }
            if let Some(backups) = obj
                .get("backupUrl")
                .or_else(|| obj.get("backup_url"))
                .and_then(|v| v.as_array())
            {
                for backup in backups.iter().filter_map(|v| v.as_str()) {
                    if !backup.is_empty() && !out.iter().any(|s| s.url == backup) {
                        out.push(BiliAudioStream {
                            url: backup.to_string(),
                            bandwidth,
                            codecs: codecs.clone(),
                            quality_id,
                        });
                    }
                }
            }
        };

        // 普通音频流（保留 backupUrl 作为 CDN 回退候选）
        if let Some(audios) = dash["audio"].as_array() {
            for a in audios {
                if let Some(obj) = a.as_object() {
                    let codecs = obj
                        .get("codecs")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    let quality_id = obj.get("id").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                    push_stream(&mut streams, obj, codecs, quality_id);
                }
            }
        }

        // FLAC 无损
        if let Some(flac) = dash["flac"]["audio"].as_object() {
            push_stream(&mut streams, flac, "flac".to_string(), 30251);
        }

        // Dolby
        if let Some(dolby_audios) = dash["dolby"]["audio"].as_array() {
            for a in dolby_audios {
                if let Some(obj) = a.as_object() {
                    push_stream(&mut streams, obj, "ec-3".to_string(), 30250);
                }
            }
        }

        // 按码率降序
        streams.sort_by_key(|stream| std::cmp::Reverse(stream.bandwidth));
        Ok((streams, loudness))
    }

    pub async fn get_view_points(&self, bvid: &str, cid: u64) -> AppResult<Vec<BiliViewPoint>> {
        let mut params: BTreeMap<String, String> = BTreeMap::new();
        params.insert("bvid".into(), bvid.into());
        params.insert("cid".into(), cid.to_string());
        let resp = self.wbi_get("https://api.bilibili.com/x/player/wbi/v2", params).await?;
        Ok(resp["data"]["view_points"]
            .as_array()
            .map(|items| items.iter().filter_map(|item| {
                Some(BiliViewPoint {
                    content: item["content"].as_str()?.trim().to_string(),
                    from_sec: item["from"].as_u64()?,
                    to_sec: item["to"].as_u64(),
                })
            }).collect())
            .unwrap_or_default())
    }

    /// 获取 B 站分 P 结构化章节（与 Android BiliPartChapters 对齐：仅取 type == 2 章节，按起始秒去重升序）
    pub async fn get_part_chapters(
        &self,
        bvid: Option<&str>,
        avid: Option<u64>,
        cid: u64,
    ) -> AppResult<Vec<BiliChapterItem>> {
        if cid == 0 {
            return Ok(Vec::new());
        }
        let mut params: BTreeMap<String, String> = BTreeMap::new();
        if let Some(bv) = bvid.map(str::trim).filter(|v| !v.is_empty()) {
            params.insert("bvid".into(), bv.to_string());
        } else if let Some(aid) = avid.filter(|v| *v > 0) {
            params.insert("aid".into(), aid.to_string());
        } else {
            return Ok(Vec::new());
        }
        params.insert("cid".into(), cid.to_string());

        // 优先走非 WBI 的 /x/player/v2（与 Android 一致，更快且免一次 WBI 握手）；失败再回退 WBI 版
        let plain_resp = self
            .http
            .send(|client| {
                client
                    .get("https://api.bilibili.com/x/player/v2")
                    .query(&params)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.bilibili.com")
            })
            .await;

        let resp: Value = match plain_resp {
            Ok(response) => match parse_json_response::<Value>(response, "bilibili player/v2").await {
                Ok(v) if v["code"].as_i64() == Some(0) => v,
                _ => self.wbi_get("https://api.bilibili.com/x/player/wbi/v2", params).await?,
            },
            Err(_) => self.wbi_get("https://api.bilibili.com/x/player/wbi/v2", params).await?,
        };

        if resp["code"].as_i64() != Some(0) {
            return Err(AppError::Api(format!("Bili player/v2 error: {}", resp["message"])));
        }

        let data = &resp["data"];
        if let Some(returned_cid) = data["cid"].as_u64().filter(|v| *v > 0) {
            if returned_cid != cid {
                return Ok(Vec::new());
            }
        }

        let mut seen = std::collections::HashSet::new();
        let mut chapters: Vec<BiliChapterItem> = data["view_points"]
            .as_array()
            .map(|items| {
                items
                    .iter()
                    .filter_map(|item| {
                        // 仅保留结构化章节 (type == 2)，过滤高能进度条/看点等杂项
                        if item["type"].as_i64() != Some(2) {
                            return None;
                        }
                        let label = item["content"].as_str()?.trim().to_string();
                        if label.is_empty() {
                            return None;
                        }
                        let start_seconds = item["from"].as_u64()?;
                        if !seen.insert(start_seconds) {
                            return None;
                        }
                        let end_seconds = item["to"].as_u64().filter(|to| *to > start_seconds);
                        Some(BiliChapterItem {
                            label,
                            start_seconds,
                            end_seconds,
                        })
                    })
                    .collect()
            })
            .unwrap_or_default();

        chapters.sort_by_key(|c| c.start_seconds);
        Ok(chapters)
    }

    pub async fn get_hot_comments(&self, avid: u64) -> AppResult<Vec<BiliComment>> {
        let mut params: BTreeMap<String, String> = BTreeMap::new();
        params.insert("type".into(), "1".into());
        params.insert("oid".into(), avid.to_string());
        params.insert("sort".into(), "2".into());
        params.insert("pn".into(), "1".into());
        params.insert("ps".into(), "20".into());
        let target_lang = locale::apply_locale_param(&mut params);
        let referer = locale::localize_referer("https://www.bilibili.com", target_lang);
        let resp: Value = self.http.send(|client| {
            client.get("https://api.bilibili.com/x/v2/reply")
                .query(&params)
                .header("User-Agent", USER_AGENT)
                .header("Referer", &referer)
        }).await.map(|response| parse_json_response::<Value>(response, "bilibili comments"))?.await?;
        if resp["code"].as_i64() != Some(0) {
            return Err(AppError::Api(format!("Bili API error: {}", resp["message"])));
        }
        Ok(resp["data"]["replies"].as_array().map(|items| items.iter().filter_map(|item| {
            let rpid = item["rpid"].to_string().trim_matches('"').trim().to_string();
            let raw_msg = item["content"]["message"].as_str()?;
            let trans_msg = item["translated_content"]["message"].as_str();
            let (message, _) = locale::prefer_translated(trans_msg, raw_msg);
            (!rpid.is_empty() && !message.is_empty()).then_some(BiliComment { rpid, message })
        }).collect()).unwrap_or_default())
    }

    /// 搜索视频
    pub async fn search(&self, keyword: &str, page: u64) -> AppResult<Value> {
        let mut params = BTreeMap::new();
        params.insert("search_type".into(), "video".into());
        params.insert("keyword".into(), keyword.into());
        params.insert("page".into(), page.to_string());

        self.wbi_get_with_locale(
            "https://api.bilibili.com/x/web-interface/wbi/search/type",
            params,
            true,
        )
        .await
    }

    // 需要登录的 API
    /// 获取登录用户信息（也用于 Wbi key 刷新）
    pub async fn get_user_info(&self) -> AppResult<Value> {
        let resp = self
            .http
            .send(|client| {
                client
                    .get("https://api.bilibili.com/x/web-interface/nav")
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.bilibili.com")
            })
            .await?;
        parse_json_response(resp, "bilibili nav").await
    }

    /// 获取用户创建的收藏夹列表（对齐 Android，普通 GET 避免冗余 WBI 风控）
    pub async fn get_user_favorites(&self, mid: u64) -> AppResult<Value> {
        let mut params = BTreeMap::new();
        params.insert("up_mid".into(), mid.to_string());
        params.insert("pn".into(), "1".into());
        params.insert("ps".into(), "50".into());
        let referer = format!("https://space.bilibili.com/{mid}/favlist");
        self.plain_get_localized("https://api.bilibili.com/x/v3/fav/folder/created/list", params, &referer).await
    }

    /// 获取收藏夹内容（对齐 Android，普通 GET + order=mtime + 403/412 退避重试）
    pub async fn get_favorite_items(&self, media_id: u64, page: u32) -> AppResult<Value> {
        let mut params = BTreeMap::new();
        params.insert("media_id".into(), media_id.to_string());
        params.insert("pn".into(), page.to_string());
        params.insert("ps".into(), "20".into());
        params.insert("order".into(), "mtime".into());
        params.insert("type".into(), "0".into());
        params.insert("platform".into(), "web".into());
        self.plain_get_localized(
            "https://api.bilibili.com/x/v3/fav/resource/list",
            params,
            "https://space.bilibili.com/",
        ).await
    }

    /// 验证登录会话是否有效
    pub async fn validate_session(&self) -> AppResult<bool> {
        let resp = self.get_user_info().await?;
        // code == 0 且 isLogin == true 表示会话有效
        let is_login = resp["data"]["isLogin"].as_bool().unwrap_or(false);
        Ok(is_login)
    }

    /// 获取单个收藏夹信息
    pub async fn get_fav_folder_info(&self, media_id: u64) -> AppResult<Value> {
        let mut params = BTreeMap::new();
        params.insert("media_id".into(), media_id.to_string());
        self.plain_get_localized(
            "https://api.bilibili.com/x/v3/fav/folder/info",
            params,
            "https://space.bilibili.com/",
        ).await
    }

    /// Source Inspector 用：按 bvid 或 avid 获取完整来源简介（含描述与统计）。
    pub async fn get_source_info(
        &self,
        bvid: Option<&str>,
        avid: Option<u64>,
        bypass_translation: bool,
    ) -> AppResult<BiliSourceInfo> {
        let mut params = BTreeMap::new();
        if let Some(bvid) = bvid.map(str::trim).filter(|v| !v.is_empty()) {
            params.insert("bvid".into(), bvid.to_string());
        } else if let Some(avid) = avid.filter(|v| *v > 0) {
            params.insert("aid".into(), avid.to_string());
        } else {
            return Err(AppError::Api("Missing bvid/avid for source info".into()));
        }

        let resp = match self
            .wbi_get_with_locale(
                "https://api.bilibili.com/x/web-interface/wbi/view",
                params.clone(),
                !bypass_translation,
            )
            .await
        {
            Ok(resp) => resp,
            Err(_) => {
                // WBI 接口遇风控或临时失败时，回退到无需签名的公开 view 接口避免简介加载失败
                self.plain_get(
                    "https://api.bilibili.com/x/web-interface/view",
                    &params,
                    "https://www.bilibili.com/",
                )
                .await?
            }
        };
        let data = &resp["data"];
        let stat = &data["stat"];
        let translated_title = data["translated_title"].as_str();
        let (title, original_title) = locale::prefer_translated(
            translated_title,
            data["title"].as_str().unwrap_or(""),
        );
        let pages = parse_video_pages_value(&resp);
        let is_translated = !bypass_translation
            && (data["translate_status"].as_str() == Some("translated")
                || translated_title.is_some_and(|t| !t.trim().is_empty()));
        Ok(BiliSourceInfo {
            bvid: data["bvid"].as_str().unwrap_or("").to_string(),
            avid: data["aid"].as_u64().unwrap_or(0),
            title,
            owner: data["owner"]["name"].as_str().unwrap_or("").to_string(),
            owner_mid: data["owner"]["mid"].as_u64().unwrap_or(0),
            pubdate: data["pubdate"].as_i64().unwrap_or(0),
            desc: data["desc"].as_str().unwrap_or("").to_string(),
            cover: data["pic"].as_str().unwrap_or("").to_string(),
            cid: data["cid"].as_u64().unwrap_or(0),
            duration: data["duration"].as_u64().unwrap_or(0),
            tname: data["tname"].as_str().unwrap_or("").to_string(),
            stat_view: stat["view"].as_u64().unwrap_or(0),
            stat_danmaku: stat["danmaku"].as_u64().unwrap_or(0),
            stat_reply: stat["reply"].as_u64().unwrap_or(0),
            stat_favorite: stat["favorite"].as_u64().unwrap_or(0),
            stat_coin: stat["coin"].as_u64().unwrap_or(0),
            stat_share: stat["share"].as_u64().unwrap_or(0),
            stat_like: stat["like"].as_u64().unwrap_or(0),
            is_translated,
            original_title,
            pages,
        })
    }

    /// Source Inspector 用：主评论楼 cursor 分页（x/v2/reply/main）。
    /// mode 透传：2 按时间，3 按热度（默认 3，首屏即热评）。
    /// `cursor == 0` 取第一页；后续页传上页返回的 `next_cursor`。
    pub async fn get_comments(
        &self,
        oid: u64,
        cursor: u64,
        ps: u64,
        mode: u8,
    ) -> AppResult<BiliCommentPage> {
        if oid == 0 {
            return Err(AppError::Api("Missing oid for comments".into()));
        }
        let page_size = ps.clamp(1, 20);
        let mode = match mode {
            2 | 3 => mode,
            _ => 3,
        };
        let mut params: BTreeMap<String, String> = BTreeMap::new();
        params.insert("oid".into(), oid.to_string());
        params.insert("type".into(), "1".into());
        params.insert("mode".into(), mode.to_string());
        params.insert("ps".into(), page_size.to_string());
        params.insert("pn".into(), "1".into());
        if cursor > 0 {
            params.insert("next".into(), cursor.to_string());
        }
        let target_lang = locale::apply_locale_param(&mut params);
        let referer = locale::localize_referer("https://www.bilibili.com", target_lang);
        let resp: Value = self.http.send(|client| {
            client.get("https://api.bilibili.com/x/v2/reply/main")
                .query(&params)
                .header("User-Agent", USER_AGENT)
                .header("Referer", &referer)
        }).await.map(|response| parse_json_response::<Value>(response, "bilibili comments"))?.await?;
        if resp["code"].as_i64() != Some(0) {
            return Err(AppError::Api(format!("Bili API error: {}", resp["message"])));
        }
        // page_num 由调用方按顺序计数；此处先占位，命令层不做合并所以用 1。
        Ok(parse_main_comment_page(&resp, 1, page_size))
    }

    /// Source Inspector 用：楼中楼按需分页。每个 root 独立调用，禁止全局 replyGeneration。
    pub async fn get_comment_replies(
        &self,
        oid: u64,
        root: u64,
        pn: u64,
        ps: u64,
    ) -> AppResult<BiliCommentPage> {
        if oid == 0 || root == 0 {
            return Err(AppError::Api("Missing oid/root for comment replies".into()));
        }
        let page_num = pn.max(1);
        let page_size = ps.clamp(1, 20);
        let mut params: BTreeMap<String, String> = BTreeMap::new();
        params.insert("type".into(), "1".into());
        params.insert("oid".into(), oid.to_string());
        params.insert("root".into(), root.to_string());
        params.insert("pn".into(), page_num.to_string());
        params.insert("ps".into(), page_size.to_string());
        let target_lang = locale::apply_locale_param(&mut params);
        let referer = locale::localize_referer("https://www.bilibili.com", target_lang);
        let resp: Value = self.http.send(|client| {
            client.get("https://api.bilibili.com/x/v2/reply/reply")
                .query(&params)
                .header("User-Agent", USER_AGENT)
                .header("Referer", &referer)
        }).await.map(|response| parse_json_response::<Value>(response, "bilibili comment replies"))?.await?;
        if resp["code"].as_i64() != Some(0) {
            return Err(AppError::Api(format!("Bili API error: {}", resp["message"])));
        }
        Ok(parse_comment_page(&resp, page_num, page_size))
    }

    /// Source Inspector 用：发送视频评论或回复（x/v2/reply/add，需要 SESSDATA + bili_jct）。
    pub async fn send_comment(
        &self,
        oid: u64,
        message: &str,
        root_rpid: Option<&str>,
        parent_rpid: Option<&str>,
    ) -> AppResult<BiliCommentItem> {
        if oid == 0 {
            return Err(AppError::Api(
                crate::i18n::msg(
                    "未获取到视频信息，暂无法评论",
                    "Video info unavailable; cannot post a comment right now.",
                )
                .into(),
            ));
        }
        let trimmed = message.trim();
        if trimmed.is_empty() {
            return Err(AppError::Api(
                crate::i18n::msg("评论内容不能为空", "Comment cannot be empty.").into(),
            ));
        }
        let csrf = self
            .cookie_jar
            .as_ref()
            .map(crate::auth::cookies::read_bili_csrf)
            .unwrap_or_default();
        if csrf.is_empty() {
            return Err(AppError::Api(
                crate::i18n::msg(
                    "账号未登录或缺少 bili_jct，请在设置中重新登录 Bilibili 账号",
                    "Not signed in or missing bili_jct. Please sign in to your Bilibili account again in Settings.",
                )
                .into(),
            ));
        }
        let _ = self.ensure_guest_buvid().await;

        let mut form: Vec<(&str, String)> = vec![
            ("type", "1".into()),
            ("oid", oid.to_string()),
            ("message", trimmed.to_string()),
            ("plat", "1".into()),
            ("csrf", csrf),
        ];
        if let Some(root) = root_rpid.map(str::trim).filter(|s| !s.is_empty()) {
            form.push(("root", root.to_string()));
        }
        if let Some(parent) = parent_rpid.map(str::trim).filter(|s| !s.is_empty()) {
            form.push(("parent", parent.to_string()));
        }

        let resp: Value = self
            .http
            .send(|client| {
                client
                    .post("https://api.bilibili.com/x/v2/reply/add")
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.bilibili.com/")
                    .header("Origin", "https://www.bilibili.com")
                    .form(&form)
            })
            .await
            .map(|response| parse_json_response::<Value>(response, "bilibili send comment"))?
            .await?;

        let code = resp["code"].as_i64().unwrap_or(-1);
        if code != 0 {
            let msg = resp["message"]
                .as_str()
                .or_else(|| resp["msg"].as_str())
                .unwrap_or("");
            return Err(AppError::Api(map_bili_send_error(code, msg)));
        }

        Ok(parse_send_comment_response(&resp, trimmed))
    }

    /// 按 avid 获取视频信息
    pub async fn get_video_info_by_avid(&self, avid: u64) -> AppResult<BiliVideoInfo> {
        let mut params = BTreeMap::new();
        params.insert("aid".into(), avid.to_string());

        let resp = self
            .wbi_get_with_locale("https://api.bilibili.com/x/web-interface/wbi/view", params, true)
            .await?;
        let data = &resp["data"];
        let (title, _) = locale::prefer_translated(
            data["translated_title"].as_str(),
            data["title"].as_str().unwrap_or(""),
        );

        Ok(BiliVideoInfo {
            bvid: data["bvid"].as_str().unwrap_or("").to_string(),
            avid: data["aid"].as_u64().unwrap_or(avid),
            title,
            owner: data["owner"]["name"].as_str().unwrap_or("").to_string(),
            cover: data["pic"].as_str().unwrap_or("").to_string(),
            cid: data["cid"].as_u64().unwrap_or(0),
            duration: data["duration"].as_u64().unwrap_or(0),
        })
    }

    /// 获取视频分 P 列表
    pub async fn get_video_pages(&self, bvid: &str) -> AppResult<Value> {
        let mut params = BTreeMap::new();
        params.insert("bvid".into(), bvid.into());
        self.wbi_get("https://api.bilibili.com/x/player/wbi/pagelist", params).await
    }

    /// 获取解析后的分 P 列表（供前端整视频自动入队与分P展示）
    ///
    /// The view endpoint includes pages and works without a login. Avoid waiting
    /// through pagelist retries on sessions where it returns an HTML response.
    pub async fn get_parsed_video_pages(&self, bvid: &str) -> AppResult<Vec<BiliVideoPageItem>> {
        let mut params = BTreeMap::new();
        params.insert("bvid".into(), bvid.into());
        let view = self.wbi_get_with_locale(
            "https://api.bilibili.com/x/web-interface/wbi/view",
            params,
            true,
        );
        if let Ok(Ok(resp)) = tokio::time::timeout(Duration::from_secs(4), view).await {
            let pages = parse_video_pages_value(&resp);
            if !pages.is_empty() {
                return Ok(pages);
            }
        }
        let resp = self.get_video_pages(bvid).await?;
        if resp["code"].as_i64() != Some(0) {
            return Err(AppError::Api(format!("Bili API error: {}", resp["message"])));
        }
        Ok(parse_video_pages_value(&resp))
    }

    /// 按 Android 旧式分 P 编号查找对应 cid（走与分P列表相同的回退链路）
    pub async fn get_video_page_cid(&self, bvid: &str, page: u64) -> AppResult<Option<u64>> {
        let pages = self.get_parsed_video_pages(bvid).await?;
        Ok(pages
            .iter()
            .find(|item| item.page == page)
            .map(|item| item.cid))
    }

    /// 拉取已关注 UP 主发在 B 站音乐区的视频更新（对齐 Android BiliClient.kt + MusicUpdatesViewModel.kt）
    pub async fn get_music_updates(&self, initial_offset: Option<&str>, target_count: usize) -> AppResult<BiliMusicUpdatesPage> {
        let mut offset = initial_offset.unwrap_or("").trim().to_string();
        let mut has_more = true;
        let mut accepted: Vec<BiliMusicUpdateItem> = Vec::new();
        let mut seen = std::collections::HashSet::new();
        let mut total_candidates: usize = 0;
        let mut total_partition_failures: usize = 0;
        let max_pages = if offset.is_empty() { 6 } else { 3 };

        for _ in 0..max_pages {
            if !has_more || accepted.len() >= target_count {
                break;
            }
            let mut params: BTreeMap<String, String> = BTreeMap::new();
            params.insert("timezone_offset".into(), "-480".into());
            params.insert("type".into(), "video".into());
            params.insert(
                "features".into(),
                "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote,decorationCard,forwardListHidden,ugcDelete".into(),
            );
            if !offset.is_empty() {
                params.insert("offset".into(), offset.clone());
            }
            locale::apply_locale_param(&mut params);

            let resp = self
                .http
                .send(|client| {
                    client
                        .get("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all")
                        .query(&params)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", "https://t.bilibili.com/")
                        .header("Origin", "https://t.bilibili.com")
                })
                .await?;
            let body: Value = parse_json_response(resp, "bilibili dynamic feed").await?;
            let code = body["code"].as_i64().unwrap_or(-1);
            if code == -101 {
                return Err(AppError::Other("BILI_LOGIN_REQUIRED".into()));
            }
            if code != 0 {
                return Err(AppError::Api(format!("Bili dynamic feed error: {}", body["message"])));
            }
            let data = &body["data"];
            offset = data["offset"].as_str().unwrap_or("").trim().to_string();
            has_more = data["has_more"].as_bool().unwrap_or(false) && !offset.is_empty();

            let mut candidates: Vec<BiliMusicUpdateItem> = Vec::new();
            if let Some(items) = data["items"].as_array() {
                for item in items {
                    if !item["visible"].as_bool().unwrap_or(true) {
                        continue;
                    }
                    let modules = &item["modules"];
                    let author = &modules["module_author"];
                    let archive = &modules["module_dynamic"]["major"]["archive"];
                    let bvid = archive["bvid"].as_str().unwrap_or("").trim();
                    if bvid.is_empty() || !seen.insert(bvid.to_string()) {
                        continue;
                    }
                    let aid = archive["aid"]
                        .as_str()
                        .and_then(|s| s.parse::<u64>().ok())
                        .or_else(|| archive["aid"].as_u64())
                        .unwrap_or(0);
                    let cover_raw = archive["cover"].as_str().unwrap_or("");
                    let cover = if cover_raw.starts_with("//") {
                        format!("https:{cover_raw}")
                    } else {
                        cover_raw.replace("http://", "https://")
                    };
                    let avatar_raw = author["face"].as_str().unwrap_or("");
                    let author_avatar = if avatar_raw.starts_with("//") {
                        format!("https:{avatar_raw}")
                    } else {
                        avatar_raw.replace("http://", "https://")
                    };
                    let (title, original_title) = locale::prefer_translated(
                        archive["translated_title"].as_str(),
                        archive["title"].as_str().unwrap_or(""),
                    );
                    candidates.push(BiliMusicUpdateItem {
                        bvid: bvid.to_string(),
                        aid,
                        title,
                        author: author["name"].as_str().unwrap_or("").trim().to_string(),
                        author_mid: author["mid"].as_u64().unwrap_or(0),
                        author_avatar,
                        cover,
                        duration_ms: parse_duration_text_ms(archive["duration_text"].as_str().unwrap_or("")),
                        pubdate: author["pub_ts"].as_i64().unwrap_or(0),
                        partition_name: String::new(),
                        original_title,
                    });
                }
            }

            total_candidates += candidates.len();

            // 分批 4 并发检查分区（并走内存分区缓存），对齐 Android PARTITION_CONCURRENCY = 4
            // 处理完当前页全部候选后再判断是否达到 target_count，避免 offset 已翻页却丢弃页尾视频
            for chunk in candidates.chunks(4) {
                let mut futs = Vec::with_capacity(chunk.len());
                for cand in chunk {
                    let bvid = cand.bvid.clone();
                    let cached = music_partition_cache()
                        .lock()
                        .ok()
                        .and_then(|m| m.get(&bvid).cloned());
                    futs.push(async move {
                        if let Some(hit) = cached {
                            return Some(hit);
                        }
                        let mut p = BTreeMap::new();
                        p.insert("bvid".into(), bvid.clone());
                        let view = self.plain_get("https://api.bilibili.com/x/web-interface/view", &p, "https://www.bilibili.com/").await.ok()?;
                        let d = &view["data"];
                        let tid = d["tid"].as_i64().unwrap_or(0);
                        let tname = d["tname"].as_str().unwrap_or("").trim().to_string();
                        let tid_v2 = d["tid_v2"].as_i64().unwrap_or(0);
                        let tname_v2 = d["tname_v2"].as_str().unwrap_or("").trim().to_string();
                        let pubdate = d["pubdate"].as_i64().unwrap_or(0);
                        let is_music = is_bili_music_partition(tid, &tname, tid_v2, &tname_v2);
                        let display = if !tname.is_empty() { tname } else { tname_v2 };
                        let entry = (is_music, display, pubdate);
                        if let Ok(mut map) = music_partition_cache().lock() {
                            if map.len() > 600 {
                                map.clear();
                            }
                            map.insert(bvid, entry.clone());
                        }
                        Some(entry)
                    });
                }
                let results = futures_util::future::join_all(futs).await;
                for (cand, res) in chunk.iter().zip(results) {
                    match res {
                        Some((is_music, part_name, pubdate)) => {
                            if is_music {
                                let mut item = cand.clone();
                                item.partition_name = part_name;
                                if item.pubdate <= 0 && pubdate > 0 {
                                    item.pubdate = pubdate;
                                }
                                accepted.push(item);
                            }
                        }
                        None => {
                            total_partition_failures += 1;
                        }
                    }
                }
            }
        }

        if total_candidates > 0 && accepted.is_empty() && total_partition_failures >= total_candidates {
            return Err(AppError::Api(
                crate::i18n::msg(
                    "无法校验视频分区，请稍后重试",
                    "Unable to verify video partition. Please try again later.",
                )
                .into(),
            ));
        }

        accepted.sort_by_key(|item| std::cmp::Reverse(item.pubdate));
        Ok(BiliMusicUpdatesPage {
            items: accepted,
            offset,
            has_more,
        })
    }
}

/// 首页「新更新」：关注的 UP 主发布在 B 站音乐区的投稿（对齐 Android MusicUpdatesViewModel）
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliMusicUpdateItem {
    pub bvid: String,
    pub aid: u64,
    pub title: String,
    pub author: String,
    pub author_mid: u64,
    pub author_avatar: String,
    pub cover: String,
    pub duration_ms: u64,
    pub pubdate: i64,
    pub partition_name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub original_title: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BiliMusicUpdatesPage {
    pub items: Vec<BiliMusicUpdateItem>,
    pub offset: String,
    pub has_more: bool,
}

fn is_bili_music_partition(tid: i64, tname: &str, tid_v2: i64, tname_v2: &str) -> bool {
    const MUSIC_TIDS: &[i64] = &[3, 28, 29, 30, 31, 59, 130, 193, 194, 243, 244, 265, 266, 267];
    const MUSIC_TID_V2S: &[i64] = &[1003, 2016, 2017, 2018, 2019, 2020, 2021, 2022, 2023, 2024, 2025, 2026, 2027];
    const MUSIC_TNAMES: &[&str] = &[
        "音乐", "原创音乐", "音乐现场", "VOCALOID·UTAU", "VOCALOID", "翻唱", "演奏",
        "音乐综合", "MV", "电音", "乐评盘点", "音乐教学", "AI音乐", "音乐粉丝饭拍", "乐迷饭拍",
    ];
    if MUSIC_TIDS.contains(&tid) || MUSIC_TID_V2S.contains(&tid_v2) {
        return true;
    }
    let clean = tname.trim();
    let clean2 = tname_v2.trim();
    (!clean.is_empty() && MUSIC_TNAMES.contains(&clean))
        || (!clean2.is_empty() && MUSIC_TNAMES.contains(&clean2))
}

fn parse_duration_text_ms(text: &str) -> u64 {
    let parts: Vec<&str> = text.trim().split(':').collect();
    match parts.len() {
        2 => {
            let m = parts[0].parse::<u64>().unwrap_or(0);
            let s = parts[1].parse::<u64>().unwrap_or(0);
            (m * 60 + s) * 1000
        }
        3 => {
            let h = parts[0].parse::<u64>().unwrap_or(0);
            let m = parts[1].parse::<u64>().unwrap_or(0);
            let s = parts[2].parse::<u64>().unwrap_or(0);
            (h * 3600 + m * 60 + s) * 1000
        }
        _ => text.trim().parse::<u64>().unwrap_or(0) * 1000,
    }
}

type PartitionCache = std::sync::Mutex<std::collections::HashMap<String, (bool, String, i64)>>;

fn music_partition_cache() -> &'static PartitionCache {
    static CACHE: OnceLock<PartitionCache> = OnceLock::new();
    CACHE.get_or_init(|| std::sync::Mutex::new(std::collections::HashMap::new()))
}

/// 解析分 P 列表，兼容两种返回形状：
/// - `x/player/wbi/pagelist`：`data: [...]`
/// - `x/web-interface/wbi/view`：`data: { pages: [...] }`
fn parse_video_pages_value(response: &Value) -> Vec<BiliVideoPageItem> {
    let arr = if response["data"].is_array() {
        response["data"].as_array()
    } else {
        response["data"]["pages"].as_array()
    };
    arr.map(|items| {
        items
            .iter()
            .filter_map(|item| {
                let cid = item["cid"].as_u64()?;
                let (part, original_part) = locale::prefer_translated(
                    item["translated_part"].as_str(),
                    item["part"].as_str().unwrap_or(""),
                );
                Some(BiliVideoPageItem {
                    page: item["page"].as_u64().unwrap_or(1),
                    cid,
                    part,
                    duration: item["duration"].as_u64().unwrap_or(0),
                    original_part,
                })
            })
            .collect()
    })
    .unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::{parse_comment_item, parse_comment_page, parse_main_comment_page, parse_video_pages_value};
    use serde_json::json;

    #[test]
    fn parses_pagelist_array_shape() {
        let response = json!({
            "data": [
                { "page": 1, "cid": 101, "part": "P1", "duration": 207 },
                { "page": 7, "cid": 707, "part": "P7", "duration": 300 }
            ]
        });

        let pages = parse_video_pages_value(&response);
        assert_eq!(pages.len(), 2);
        assert_eq!(pages[1].cid, 707);
        assert_eq!(pages[1].duration, 300);
    }

    #[test]
    fn parses_view_pages_object_shape() {
        let response = json!({
            "code": 0,
            "data": {
                "bvid": "BV1Xf4y1W7ax",
                "pages": [
                    { "page": 1, "cid": 324035137, "part": "01 Beethoven", "duration": 207 },
                    { "page": 2, "cid": 324035199, "part": "02 Beethoven", "duration": 371 }
                ]
            }
        });

        let pages = parse_video_pages_value(&response);
        assert_eq!(pages.len(), 2);
        assert_eq!(pages[0].cid, 324035137);
        assert_eq!(pages[0].part, "01 Beethoven");
        assert_eq!(pages[1].duration, 371);
    }

    #[test]
    fn parses_comment_item_with_stable_rpid_key() {
        let item = json!({
            "rpid": 123456,
            "mid": 789,
            "ctime": 1700000000,
            "like": 42,
            "rcount": 3,
            "member": { "uname": "up", "avatar": "https://example.com/a.jpg" },
            "content": { "message": "01:23 intro" }
        });
        let parsed = parse_comment_item(&item).expect("comment item");
        assert_eq!(parsed.rpid, "123456");
        assert_eq!(parsed.uname, "up");
        assert_eq!(parsed.message, "01:23 intro");
        assert_eq!(parsed.like, 42);
        assert_eq!(parsed.rcount, 3);
        assert_eq!(parsed.original_message, None);
    }

    #[test]
    fn parses_translated_comment_and_page_while_preserving_original() {
        let item = json!({
            "rpid": 654321,
            "member": { "uname": "listener", "avatar": "" },
            "content": { "message": "第一乐章太棒了" },
            "translated_content": { "message": "The first movement is wonderful" }
        });
        let parsed = parse_comment_item(&item).expect("translated comment");
        assert_eq!(parsed.message, "The first movement is wonderful");
        assert_eq!(parsed.original_message.as_deref(), Some("第一乐章太棒了"));

        let view = json!({
            "data": {
                "pages": [{
                    "page": 1,
                    "cid": 1001,
                    "part": "夜曲-李云迪",
                    "translated_part": "Nocturne-Yundi Li",
                    "duration": 200
                }]
            }
        });
        let pages = parse_video_pages_value(&view);
        assert_eq!(pages[0].part, "Nocturne-Yundi Li");
        assert_eq!(pages[0].original_part.as_deref(), Some("夜曲-李云迪"));
    }

    #[test]
    fn drops_empty_comment_messages() {
        let item = json!({
            "rpid": 1,
            "member": { "uname": "x", "avatar": "" },
            "content": { "message": "   " }
        });
        assert!(parse_comment_item(&item).is_none());
    }

    #[test]
    fn comment_page_has_more_uses_total_first() {
        let resp = json!({
            "code": 0,
            "data": {
                "page": { "num": 1, "size": 20, "count": 45 },
                "replies": [
                    { "rpid": 1, "content": { "message": "a" } },
                    { "rpid": 2, "content": { "message": "b" } }
                ]
            }
        });
        let page = parse_comment_page(&resp, 1, 20);
        assert_eq!(page.total, 45);
        assert!(page.has_more);
        assert_eq!(page.comments.len(), 2);

        let last = json!({
            "code": 0,
            "data": {
                "page": { "num": 3, "size": 20, "count": 45 },
                "replies": [{ "rpid": 3, "content": { "message": "c" } }]
            }
        });
        assert!(!parse_comment_page(&last, 3, 20).has_more);
    }

    #[test]
    fn comment_page_without_total_falls_back_to_full_page() {
        let full = json!({
            "code": 0,
            "data": { "replies": [{ "rpid": 1, "content": { "message": "a" } }] }
        });
        assert!(parse_comment_page(&full, 1, 1).has_more);
        assert!(!parse_comment_page(&full, 2, 20).has_more);
    }

    #[test]
    fn main_comment_page_uses_cursor_not_total() {
        let resp = json!({
            "code": 0,
            "data": {
                "cursor": { "all_count": 6197, "next": 5531, "prev": 0, "is_begin": true, "is_end": false, "mode": 3 },
                "replies": [
                    { "rpid": 11, "content": { "message": "a" } },
                    { "rpid": 12, "content": { "message": "b" } }
                ]
            }
        });
        let page = parse_main_comment_page(&resp, 1, 20);
        assert_eq!(page.total, 6197);
        assert!(page.has_more);
        assert_eq!(page.next_cursor, 5531);
        assert_eq!(page.comments.len(), 2);

        let last = json!({
            "code": 0,
            "data": {
                "cursor": { "all_count": 6197, "next": 0, "prev": 1, "is_begin": false, "is_end": true, "mode": 3 },
                "replies": [{ "rpid": 13, "content": { "message": "c" } }]
            }
        });
        let tail = parse_main_comment_page(&last, 5, 20);
        assert!(!tail.has_more);
        assert_eq!(tail.next_cursor, 0);
    }

    #[test]
    fn main_comment_page_empty_never_reports_more() {
        // 空页即使 is_end 缺失也不得返回 has_more，避免永久 loading
        let resp = json!({ "code": 0, "data": { "replies": [] } });
        assert!(!parse_main_comment_page(&resp, 2, 20).has_more);
    }

    #[test]
    fn guest_buvid_injects_when_only_sessdata_is_present_and_preserves_login() {
        use reqwest::cookie::CookieStore;
        use std::sync::Arc;

        let jar = Arc::new(reqwest::cookie::Jar::default());
        let bili_url = "https://www.bilibili.com/".parse::<reqwest::Url>().unwrap();
        let api_url = "https://api.bilibili.com/".parse::<reqwest::Url>().unwrap();
        jar.add_cookie_str("SESSDATA=secret_session; Domain=.bilibili.com; Path=/", &bili_url);

        assert!(!super::BiliClient::jar_has_buvid3(&jar));
        super::BiliClient::inject_guest_buvid_into_jar(&jar, "buvid3=test_b3; buvid4=test_b4");
        assert!(super::BiliClient::jar_has_buvid3(&jar));

        let header = jar.cookies(&api_url).unwrap();
        let text = header.to_str().unwrap();
        assert!(text.contains("SESSDATA=secret_session"));
        assert!(text.contains("buvid3=test_b3"));
        assert!(text.contains("buvid4=test_b4"));
    }

    #[test]
    fn maps_bili_send_comment_errors() {
        crate::i18n::with_locale_for_test("zh-CN", || {
            assert!(super::map_bili_send_error(-101, "").contains("未登录"));
            assert!(super::map_bili_send_error(-111, "").contains("csrf"));
            assert!(super::map_bili_send_error(12002, "").contains("关闭"));
            assert!(super::map_bili_send_error(12015, "").contains("频繁"));
            assert_eq!(super::map_bili_send_error(99999, "custom error"), "custom error");
            assert_eq!(super::map_bili_send_error(99999, "  "), "评论发送失败 (code=99999)");
        });
        crate::i18n::with_locale_for_test("en", || {
            assert!(super::map_bili_send_error(-101, "").contains("Not signed in"));
            assert!(super::map_bili_send_error(-111, "").contains("csrf"));
            assert!(super::map_bili_send_error(12002, "").contains("disabled"));
            assert!(super::map_bili_send_error(12015, "").contains("too frequently"));
            assert_eq!(super::map_bili_send_error(99999, "custom error"), "custom error");
            assert_eq!(super::map_bili_send_error(99999, "  "), "Failed to post comment (code=99999)");
        });
    }

    #[test]
    fn parses_send_comment_response_with_and_without_reply_object() {
        let full = json!({
            "code": 0,
            "data": {
                "rpid": 987654321,
                "reply": {
                    "rpid": 987654321,
                    "mid": 42,
                    "ctime": 1700000100,
                    "like": 0,
                    "rcount": 0,
                    "member": { "uname": "Alice", "avatar": "https://example.com/a.jpg" },
                    "content": { "message": "好听" }
                }
            }
        });
        let item = super::parse_send_comment_response(&full, "fallback");
        assert_eq!(item.rpid, "987654321");
        assert_eq!(item.uname, "Alice");
        assert_eq!(item.message, "好听");

        let minimal = json!({
            "code": 0,
            "data": {
                "rpid_str": "1234567890123456789"
            }
        });
        let fallback_item = crate::i18n::with_locale_for_test("zh-CN", || {
            super::parse_send_comment_response(&minimal, "测试评论")
        });
        assert_eq!(fallback_item.rpid, "1234567890123456789");
        assert_eq!(fallback_item.uname, "我");
        assert_eq!(fallback_item.message, "测试评论");

        let fallback_en = crate::i18n::with_locale_for_test("en", || {
            super::parse_send_comment_response(&minimal, "test comment")
        });
        assert_eq!(fallback_en.uname, "Me");
    }
}
