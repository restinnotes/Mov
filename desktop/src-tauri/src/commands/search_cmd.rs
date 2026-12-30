use crate::api::netease::client::NeteaseArtistRef;
use crate::api::qq::client::QqSingerRef;
use crate::error::{AppError, AppResult};
use crate::state::AppState;
use chrono::{DateTime, Datelike, Utc};
use serde::Serialize;
use serde_json::Value;
use tauri::State;

#[derive(Debug, Serialize)]
pub struct SearchResult {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub album_id: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub artists_meta: Option<Vec<NeteaseArtistRef>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub qq_singers: Option<Vec<QqSingerRef>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub fee: Option<i64>,
    pub duration_ms: u64,
    pub source: String,
    pub cover_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub play_count: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub synced_lyrics: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub plain_lyrics: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub translated_lyrics: Option<String>,
}

#[tauri::command]
pub async fn search(
    query: String,
    platform: String,
    include_lyrics: Option<bool>,
    state: State<'_, AppState>,
) -> AppResult<Vec<SearchResult>> {
    let include_lyrics = include_lyrics.unwrap_or(false);
    match platform.as_str() {
        "netease" => search_netease(&query, &state).await,
        "qq" => search_qq(&query, &state, include_lyrics).await,
        "bilibili" => search_bilibili(&query, &state).await,
        "youtube" => search_youtube(&query, &state).await,
        "lrclib" => search_lrclib(&query, &state).await,
        // 全平台搜索
        _ => {
            let mut all = Vec::new();
            // 依次搜索，某个平台失败不影响其他
            if let Ok(mut r) = search_netease(&query, &state).await {
                all.append(&mut r);
            }
            if let Ok(mut r) = search_qq(&query, &state, include_lyrics).await {
                all.append(&mut r);
            }
            if let Ok(mut r) = search_bilibili(&query, &state).await {
                all.append(&mut r);
            }
            Ok(all)
        }
    }
}

async fn search_netease(query: &str, state: &State<'_, AppState>) -> AppResult<Vec<SearchResult>> {
    let client = state.netease();
    let results = client.search(query, 30, 0).await?;

    Ok(results
        .into_iter()
        .map(|r| SearchResult {
            id: format!("netease:{}", r.id),
            title: r.name,
            artist: r.artists.join(" / "),
            album: r.album,
            album_id: r.album_id,
            artists_meta: (!r.artist_refs.is_empty()).then_some(r.artist_refs),
            qq_singers: None,
            fee: r.fee,
            duration_ms: r.duration_ms,
            source: "netease".into(),
            cover_url: r.cover_url,
            play_count: None,
            synced_lyrics: None,
            plain_lyrics: None,
            translated_lyrics: None,
        })
        .collect())
}

#[derive(Debug, Serialize)]
struct NeteaseAlbumResult {
    id: u64,
    name: String,
    artist: String,
    cover_url: Option<String>,
    track_count: u64,
    year: Option<i32>,
}

#[derive(Debug, Serialize)]
pub struct NeteaseAlbumPage {
    items: Vec<NeteaseAlbumResult>,
    next_offset: Option<u32>,
}

const ALBUM_PAGE_SIZE: u32 = 30;

#[tauri::command]
pub async fn search_netease_albums(
    query: String,
    offset: u32,
    state: State<'_, AppState>,
) -> AppResult<NeteaseAlbumPage> {
    let body = state
        .netease()
        .search_albums(&query, ALBUM_PAGE_SIZE, offset)
        .await?;
    parse_album_page(&body["result"], offset)
}

fn parse_album_page(result: &Value, offset: u32) -> AppResult<NeteaseAlbumPage> {
    let total = result["albumCount"].as_u64();
    let rows = match result["albums"].as_array() {
        Some(rows) => rows.as_slice(),
        None if total == Some(0) && result["albums"].is_null() => &[],
        None => return Err(AppError::Api("Missing NetEase album results".into())),
    };
    let items: Vec<_> = rows.iter().filter_map(parse_album).collect();
    if !rows.is_empty() && items.is_empty() {
        return Err(AppError::Api("Invalid NetEase album results".into()));
    }
    let next_offset = offset.checked_add(rows.len() as u32).filter(|&next| {
        next > offset
            && total.map_or(rows.len() >= ALBUM_PAGE_SIZE as usize, |n| {
                u64::from(next) < n
            })
    });
    Ok(NeteaseAlbumPage { items, next_offset })
}

fn parse_album(row: &Value) -> Option<NeteaseAlbumResult> {
    let id = row["id"].as_u64().filter(|&id| id > 0)?;
    let name = row["name"].as_str()?.trim();
    if name.is_empty() {
        return None;
    }
    let mut artists = Vec::new();
    for artist in row["artists"].as_array().into_iter().flatten() {
        if let Some(name) = artist["name"].as_str().map(str::trim) {
            if !name.is_empty() && !artists.contains(&name) {
                artists.push(name);
            }
        }
    }
    let artist = if artists.is_empty() {
        row["artist"]["name"]
            .as_str()
            .unwrap_or_default()
            .trim()
            .to_owned()
    } else {
        artists.join(" / ")
    };
    // 网易云发行日期按北京时间取年，避免元旦发行的专辑落到上一年。
    let year = row["publishTime"]
        .as_i64()
        .filter(|&ms| ms != 0)
        .and_then(|ms| ms.checked_add(8 * 3_600_000))
        .and_then(DateTime::<Utc>::from_timestamp_millis)
        .map(|date| date.year());
    Some(NeteaseAlbumResult {
        id,
        name: name.to_owned(),
        artist,
        cover_url: row["picUrl"]
            .as_str()
            .filter(|s| !s.is_empty())
            .map(|s| s.replacen("http://", "https://", 1)),
        track_count: row["size"]
            .as_u64()
            .or_else(|| row["trackCount"].as_u64())
            .unwrap_or(0),
        year,
    })
}

#[derive(Debug, Serialize)]
struct NeteaseArtistResult {
    id: u64,
    name: String,
    alias: String,
    cover_url: Option<String>,
    album_size: u64,
    music_size: u64,
}

#[derive(Debug, Serialize)]
pub struct NeteaseArtistPage {
    items: Vec<NeteaseArtistResult>,
    next_offset: Option<u32>,
}

#[tauri::command]
pub async fn search_netease_artists(
    query: String,
    offset: u32,
    state: State<'_, AppState>,
) -> AppResult<NeteaseArtistPage> {
    let body = state
        .netease()
        .search_artists(&query, ALBUM_PAGE_SIZE, offset)
        .await?;
    let result = &body["result"];
    let total = result["artistCount"].as_u64();
    let rows = match result["artists"].as_array() {
        Some(rows) => rows.as_slice(),
        None if total == Some(0) && result["artists"].is_null() => &[],
        None => return Err(AppError::Api("Missing NetEase artist results".into())),
    };
    let items: Vec<_> = rows
        .iter()
        .filter_map(|row| {
            let id = row["id"].as_u64().filter(|&id| id > 0)?;
            let name = row["name"].as_str()?.trim();
            if name.is_empty() {
                return None;
            }
            let alias = row["alias"]
                .as_array()
                .map(|arr| {
                    arr.iter()
                        .filter_map(Value::as_str)
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .collect::<Vec<_>>()
                        .join(" / ")
                })
                .unwrap_or_default();
            let cover_url = row["img1v1Url"]
                .as_str()
                .or_else(|| row["picUrl"].as_str())
                .filter(|s| !s.is_empty())
                .map(|s| s.replacen("http://", "https://", 1));
            Some(NeteaseArtistResult {
                id,
                name: name.to_owned(),
                alias,
                cover_url,
                album_size: row["albumSize"].as_u64().unwrap_or(0),
                music_size: row["musicSize"].as_u64().unwrap_or(0),
            })
        })
        .collect();
    let next_offset = offset.checked_add(rows.len() as u32).filter(|&next| {
        next > offset
            && total.map_or(rows.len() >= ALBUM_PAGE_SIZE as usize, |n| {
                u64::from(next) < n
            })
    });
    Ok(NeteaseArtistPage { items, next_offset })
}

async fn search_qq(
    query: &str,
    state: &State<'_, AppState>,
    include_lyrics: bool,
) -> AppResult<Vec<SearchResult>> {
    let client = state.qq();
    let mut songs = client.search(query, 1, 20).await?;
    if include_lyrics { songs.truncate(12); }

    let mut results = Vec::with_capacity(songs.len());
    for song in songs {
        // 无专辑 mid 的自发行歌曲用歌手头像兜底，避免结果行完全无封面
        let cover_url = song
            .album_mid
            .as_deref()
            .filter(|mid| !mid.is_empty())
            .map(|mid| {
                format!(
                    "https://y.qq.com/music/photo_new/T002R800x800M000{}.jpg",
                    mid
                )
            })
            .or_else(|| {
                song.singer_mid.as_deref().map(|mid| {
                    format!(
                        "https://y.qq.com/music/photo_new/T001R500x500M000{}.jpg",
                        mid
                    )
                })
            });

        // QQ 歌词接口较慢：探索/首页搜索默认不预取，仅播放页补全按需开启
        let (synced_lyrics, translated_lyrics) = if include_lyrics {
            client
                .get_lyrics(&song.song_mid)
                .await
                .unwrap_or((None, None))
        } else {
            (None, None)
        };

        results.push(SearchResult {
            id: format!("qq:{}", song.song_mid),
            title: song.song_name,
            artist: song.artists.join(" / "),
            album: song.album_name,
            album_id: None,
            artists_meta: None,
            qq_singers: (!song.singers.is_empty()).then_some(song.singers),
            fee: Some(song.fee),
            duration_ms: song.duration_ms,
            source: "qq".into(),
            cover_url,
            play_count: None,
            synced_lyrics,
            plain_lyrics: None,
            translated_lyrics,
        });
    }

    Ok(results)
}

async fn search_bilibili(query: &str, state: &State<'_, AppState>) -> AppResult<Vec<SearchResult>> {
    let resp = state.bilibili().search(query, 1).await?;
    Ok(parse_bilibili_page(&resp["data"], 1).items)
}

#[derive(Debug, Serialize)]
pub struct BilibiliSearchPage {
    items: Vec<SearchResult>,
    next_page: Option<u64>,
}

#[tauri::command]
pub async fn search_bilibili_page(
    query: String,
    page: u64,
    state: State<'_, AppState>,
) -> AppResult<BilibiliSearchPage> {
    let page = page.max(1);
    let resp = state.bilibili().search(&query, page).await?;
    Ok(parse_bilibili_page(&resp["data"], page))
}

fn parse_bilibili_page(data: &serde_json::Value, page: u64) -> BilibiliSearchPage {
    let rows = data["result"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default();
    let items: Vec<_> = rows
        .iter()
        .filter_map(|item| {
            let bvid = item["bvid"].as_str()?;
            // 清理 HTML 高亮标签；优先采用 B 站原生译文标题
            let raw_title = item["title"].as_str().unwrap_or("");
            let translated_title = item["translated_title"].as_str();
            let (chosen_title, _) =
                crate::api::bilibili::locale::prefer_translated(translated_title, raw_title);
            let title = chosen_title
                .replace("<em class=\"keyword\">", "")
                .replace("</em>", "");
            let author = item["author"].as_str().unwrap_or("").to_string();
            let duration: u64 = {
                // B站搜索结果返回 "mm:ss" 或 "hh:mm:ss" 或纯秒数字符串
                let d = item["duration"].as_str().unwrap_or("").trim();
                let parts: Vec<&str> = d.split(':').collect();
                if parts.len() == 2 {
                    let m: u64 = parts[0].parse().unwrap_or(0);
                    let s: u64 = parts[1].parse().unwrap_or(0);
                    (m * 60 + s) * 1000
                } else if parts.len() == 3 {
                    let h: u64 = parts[0].parse().unwrap_or(0);
                    let m: u64 = parts[1].parse().unwrap_or(0);
                    let s: u64 = parts[2].parse().unwrap_or(0);
                    (h * 3600 + m * 60 + s) * 1000
                } else if let Ok(sec) = d.parse::<u64>() {
                    sec * 1000
                } else {
                    item["duration"].as_u64().unwrap_or(0) * 1000
                }
            };
            let cover = item["pic"].as_str().map(|s| {
                if s.starts_with("//") {
                    format!("https:{}", s)
                } else {
                    s.to_string()
                }
            });
            let play_count = item["play"].as_u64().or_else(|| {
                item["play"].as_str().and_then(|s| s.parse::<u64>().ok())
            });

            Some(SearchResult {
                id: format!("bilibili:{}", bvid),
                title,
                artist: author,
                album: String::new(),
                album_id: None,
                artists_meta: None,
                qq_singers: None,
                fee: None,
                duration_ms: duration,
                source: "bilibili".into(),
                cover_url: cover,
                play_count,
                synced_lyrics: None,
                plain_lyrics: None,
                translated_lyrics: None,
            })
        })
        .collect();

    let page_size = data["pagesize"]
        .as_u64()
        .filter(|&size| size > 0)
        .unwrap_or(20);
    let has_more = match (data["numPages"].as_u64(), data["numResults"].as_u64()) {
        (Some(pages), _) => page < pages,
        (_, Some(total)) => page < total.div_ceil(page_size),
        _ => rows.len() as u64 >= page_size,
    };
    let received_page = data["page"].as_u64().unwrap_or(page);
    let next_page = if has_more && !items.is_empty() && received_page == page {
        page.checked_add(1)
    } else {
        None
    };
    BilibiliSearchPage { items, next_page }
}

async fn search_youtube(query: &str, state: &State<'_, AppState>) -> AppResult<Vec<SearchResult>> {
    let client = state.youtube();
    let items = client.search_all(query, 30).await?;

    Ok(items
        .into_iter()
        .map(|item| SearchResult {
            id: format!("youtube:{}", item.video_id),
            title: item.title,
            artist: item.artist,
            album: item.album,
            album_id: None,
            artists_meta: None,
            qq_singers: None,
            fee: None,
            duration_ms: item.duration_ms,
            source: "youtube".into(),
            cover_url: item.thumbnail_url.map(|u| upgrade_youtube_thumbnail_url(&u)),
            play_count: item.play_count,
            synced_lyrics: None,
            plain_lyrics: None,
            translated_lyrics: None,
        })
        .collect())
}

async fn search_lrclib(query: &str, state: &State<'_, AppState>) -> AppResult<Vec<SearchResult>> {
    let client = state.lrclib();
    let results = client.search(query).await?;

    Ok(results
        .into_iter()
        .map(|r| SearchResult {
            id: format!("lrclib:{}", r.id),
            title: r.track_name,
            artist: r.artist_name,
            album: String::new(),
            album_id: None,
            artists_meta: None,
            qq_singers: None,
            fee: None,
            duration_ms: (r.duration * 1000.0) as u64,
            source: "lrclib".into(),
            cover_url: None,
            play_count: None,
            synced_lyrics: r.synced_lyrics,
            plain_lyrics: r.plain_lyrics,
            translated_lyrics: None,
        })
        .collect())
}

/// 将 YouTube Music 缩略图 URL 升级为高清尺寸（对齐 Android upgradeYouTubeThumbnailUrl）
fn upgrade_youtube_thumbnail_url(url: &str) -> String {
    let trimmed = url.trim();
    if trimmed.is_empty() {
        return trimmed.to_string();
    }

    // =w60-h60-l90-rj / =w226-h226 等尺寸参数
    static SIZE_PARAM: std::sync::OnceLock<regex::Regex> = std::sync::OnceLock::new();
    let size_param = SIZE_PARAM.get_or_init(|| {
        regex::Regex::new(r"=w\d+(-h\d+)?(-[a-zA-Z0-9-]+)*$").expect("youtube size param regex")
    });
    if size_param.is_match(trimmed) {
        return size_param.replace(trimmed, "=w1200-h1200").into_owned();
    }

    // =s88 / =s120 等头像尺寸参数（仅 Google 图片域名）
    if is_google_image_host(trimmed) {
        static S_PARAM: std::sync::OnceLock<regex::Regex> = std::sync::OnceLock::new();
        let s_param = S_PARAM.get_or_init(|| {
            regex::Regex::new(r"=s\d+(-[a-zA-Z0-9-]+)*$").expect("youtube s-param regex")
        });
        if s_param.is_match(trimmed) {
            return s_param.replace(trimmed, "=w1200-h1200").into_owned();
        }
        if !trimmed.contains('=') {
            return format!("{trimmed}=w1200-h1200");
        }
    }

    trimmed.to_string()
}

fn is_google_image_host(url: &str) -> bool {
    let host = url::Url::parse(url)
        .ok()
        .and_then(|u| u.host_str().map(|h| h.to_ascii_lowercase()));
    match host.as_deref() {
        Some(h) => {
            h == "lh3.googleusercontent.com"
                || h.ends_with(".googleusercontent.com")
                || h == "yt3.ggpht.com"
                || h.ends_with(".ggpht.com")
        }
        None => {
            url.contains("lh3.googleusercontent.com")
                || url.contains("googleusercontent.com")
                || url.contains("yt3.ggpht.com")
                || url.contains("ggpht.com")
        }
    }
}

#[cfg(test)]
mod album_search_tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn metadata_and_paging_use_raw_row_count() {
        let page = parse_album_page(&json!({
            "albumCount": 34,
            "albums": [
                {"id": 0}, {"id": 7, "name": "Symphonies", "size": 12, "picUrl": "http://cover",
                 "artists": [{"name":"A"}, {"name":"B"}, {"name":"A"}], "publishTime": 1609430400000_i64},
                {"id": 8, "name": "Symphonies", "artist": {"name":"C"}}
            ]
        }), 30).unwrap();
        assert_eq!(page.next_offset, Some(33));
        assert_eq!(page.items.len(), 2);
        assert_eq!(page.items[0].artist, "A / B");
        assert_eq!(page.items[0].track_count, 12);
        assert_eq!(page.items[0].cover_url.as_deref(), Some("https://cover"));
        assert_eq!(page.items[0].year, Some(2021));
        assert_eq!(page.items[1].artist, "C");
        assert_eq!(page.items[1].year, None);
    }

    #[test]
    fn missing_results_are_distinct_from_empty_pages() {
        assert!(parse_album_page(&json!({"songs":[]}), 0).is_err());
        assert!(parse_album_page(&json!({"albums":[{"id":0}]}), 0).is_err());
        let page = parse_album_page(&json!({"albumCount":0}), 0).unwrap();
        assert!(page.items.is_empty());
        assert_eq!(page.next_offset, None);
    }
}

#[cfg(test)]
mod bilibili_search_tests {
    use super::parse_bilibili_page;
    use serde_json::json;

    #[test]
    fn follows_reported_pages_and_stops_at_the_end() {
        let mut data = json!({"page": 1, "numPages": 2, "result": [{"bvid": "BV1"}]});
        let first = parse_bilibili_page(&data, 1);
        assert_eq!(first.items[0].id, "bilibili:BV1");
        assert_eq!(first.next_page, Some(2));
        assert_eq!(parse_bilibili_page(&data, 2).next_page, None);
        data["page"] = json!(2);
        assert_eq!(parse_bilibili_page(&data, 2).next_page, None);
        data["result"] = json!([]);
        data["numPages"] = json!(3);
        assert_eq!(parse_bilibili_page(&data, 2).next_page, None);
    }

    #[test]
    fn uses_total_or_raw_page_size_when_page_count_is_missing() {
        let mut data = json!({"pagesize": 2, "result": [{"bvid": "BV1"}, {}]});
        assert_eq!(parse_bilibili_page(&data, 1).next_page, Some(2));
        data["numResults"] = json!(4);
        assert_eq!(parse_bilibili_page(&data, 2).next_page, None);
    }

    #[test]
    fn prefers_translated_title_and_strips_highlight_tags() {
        let data = json!({
            "page": 1,
            "numPages": 1,
            "result": [{
                "bvid": "BV1abc",
                "title": "<em class=\"keyword\">肖邦</em>夜曲全集",
                "translated_title": "Complete Chopin Nocturnes"
            }, {
                "bvid": "BV2def",
                "title": "<em class=\"keyword\">贝多芬</em>第五交响曲"
            }]
        });
        let page = parse_bilibili_page(&data, 1);
        assert_eq!(page.items[0].title, "Complete Chopin Nocturnes");
        assert_eq!(page.items[1].title, "贝多芬第五交响曲");
    }
}

#[cfg(test)]
mod youtube_cover_tests {
    use super::upgrade_youtube_thumbnail_url;

    #[test]
    fn upgrades_w_h_size_params() {
        assert_eq!(
            upgrade_youtube_thumbnail_url(
                "https://lh3.googleusercontent.com/abc123=w226-h226-l90-rj"
            ),
            "https://lh3.googleusercontent.com/abc123=w1200-h1200"
        );
        assert_eq!(
            upgrade_youtube_thumbnail_url(
                "https://lh3.googleusercontent.com/abc123=w60-h60-l90-rj"
            ),
            "https://lh3.googleusercontent.com/abc123=w1200-h1200"
        );
    }

    #[test]
    fn appends_size_when_missing() {
        assert_eq!(
            upgrade_youtube_thumbnail_url("https://lh3.googleusercontent.com/abc123"),
            "https://lh3.googleusercontent.com/abc123=w1200-h1200"
        );
    }

    #[test]
    fn upgrades_ggpht_hosts() {
        assert_eq!(
            upgrade_youtube_thumbnail_url("https://yt3.ggpht.com/abc123=w120-h120"),
            "https://yt3.ggpht.com/abc123=w1200-h1200"
        );
    }

    #[test]
    fn preserves_non_google_urls() {
        let url = "https://i.ytimg.com/vi/abc123/maxresdefault.jpg";
        assert_eq!(upgrade_youtube_thumbnail_url(url), url);
    }

    #[test]
    fn handles_blank() {
        assert_eq!(upgrade_youtube_thumbnail_url(""), "");
        assert_eq!(upgrade_youtube_thumbnail_url("  "), "");
    }
}
