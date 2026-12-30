use base64::{engine::general_purpose::STANDARD, Engine};
use reqwest::Client;
use serde::{Deserialize, Serialize};

use crate::api::transport::FallbackHttp;
use crate::error::{AppError, AppResult};

pub(super) const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36";

pub struct QqMusicClient {
    pub(super) http: FallbackHttp,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QqSongUrl {
    pub url: Option<String>,
    pub bitrate: u64,
    pub format: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QqSingerRef {
    pub mid: String,
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QqSearchResult {
    pub fee: i64,
    pub song_mid: String,
    pub song_name: String,
    pub artists: Vec<String>,
    pub singers: Vec<QqSingerRef>,
    pub album_name: String,
    pub album_mid: Option<String>,
    pub singer_mid: Option<String>,
    pub duration_ms: u64,
}

#[derive(Debug, Deserialize)]
struct QqLyricResponse {
    lyric: Option<String>,
    trans: Option<String>,
}

impl QqMusicClient {
    pub fn with_transport(http: FallbackHttp) -> Self {
        Self { http }
    }

    pub fn new(http: &Client) -> Self {
        Self::with_transport(FallbackHttp::new(http, "qq"))
    }

    pub async fn get_lyrics(&self, song_mid: &str) -> AppResult<(Option<String>, Option<String>)> {
        let response_text = self
            .http
            .send(|client| {
                client
                    .get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg")
                    .query(&[
                        ("songmid", song_mid),
                        ("format", "json"),
                        ("inCharset", "utf8"),
                        ("outCharset", "utf-8"),
                        ("nobase64", "1"),
                        ("g_tk", "5381"),
                    ])
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://y.qq.com")
            })
            .await?
            .text()
            .await?;
        let response: QqLyricResponse = serde_json::from_str(&unwrap_jsonp(&response_text)?)?;

        Ok((
            decode_qq_lyric_payload(response.lyric),
            strip_untranslated_placeholder_lines(decode_qq_lyric_payload(response.trans)),
        ))
    }
}

fn unwrap_jsonp(raw: &str) -> AppResult<String> {
    let trimmed = raw.trim();
    if trimmed.starts_with('{') {
        return Ok(trimmed.to_string());
    }

    let start = trimmed
        .find('{')
        .ok_or_else(|| AppError::Api("QQ search response missing JSON body".into()))?;
    let end = trimmed
        .rfind('}')
        .ok_or_else(|| AppError::Api("QQ search response missing JSON end".into()))?;
    if end <= start {
        return Err(AppError::Api("QQ search JSONP format invalid".into()));
    }

    Ok(trimmed[start..=end].to_string())
}

fn decode_qq_lyric_payload(input: Option<String>) -> Option<String> {
    let raw = input?.trim().to_string();
    if raw.is_empty() {
        return None;
    }

    let unescaped = html_unescape(&raw);
    if let Some(decoded) = decode_base64_lrc(&unescaped) {
        return Some(html_unescape(&decoded));
    }
    Some(unescaped)
}

// QQ 用只含 // 的一行表示这句未翻译，原样保留会在歌词视图里显示成整排斜杠
// 去掉时间标签后内容恰为 // 的行整行丢弃，其余翻译行仍各自对准原句
fn strip_untranslated_placeholder_lines(input: Option<String>) -> Option<String> {
    let source = input?;
    let filtered = source
        .lines()
        .filter(|line| {
            let content = match line.rfind(']') {
                Some(idx) => &line[idx + 1..],
                None => line,
            };
            content.trim() != "//"
        })
        .collect::<Vec<_>>()
        .join("\n");
    if filtered.trim().is_empty() {
        None
    } else {
        Some(filtered)
    }
}

fn decode_base64_lrc(value: &str) -> Option<String> {
    if !value.len().is_multiple_of(4) {
        return None;
    }
    if !value.chars().all(|c| {
        c.is_ascii_alphanumeric() || c == '+' || c == '/' || c == '=' || c == '\r' || c == '\n'
    }) {
        return None;
    }

    let decoded = STANDARD.decode(value.as_bytes()).ok()?;
    let as_text = String::from_utf8(decoded).ok()?;
    if as_text.contains('[') || as_text.contains('\n') || as_text.contains('\r') {
        return Some(as_text);
    }
    None
}

fn html_unescape(value: &str) -> String {
    value
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
}

pub(super) fn qq_filename_candidates(song_mid: &str, quality: &str) -> Vec<(String, u64, String)> {
    let ordered = match quality {
        "lossless" | "flac" => vec![
            ("F000", "flac", 0),
            ("M800", "mp3", 320_000),
            ("M500", "mp3", 128_000),
            ("C400", "m4a", 96_000),
        ],
        "high" | "exhigh" | "320k" => vec![
            ("M800", "mp3", 320_000),
            ("M500", "mp3", 128_000),
            ("C400", "m4a", 96_000),
        ],
        _ => vec![("M500", "mp3", 128_000), ("C400", "m4a", 96_000)],
    };

    ordered
        .into_iter()
        .map(|(prefix, ext, bitrate)| {
            (
                format!("{}{}.{}", prefix, song_mid, ext),
                bitrate,
                ext.to_string(),
            )
        })
        .collect()
}
