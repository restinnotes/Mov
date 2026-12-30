// YouTube Music 歌单 browse / continuation
use serde_json::{json, Value};
use std::collections::HashSet;

use crate::error::{AppError, AppResult};

use super::client::YouTubeClient;
use crate::auth::state::YouTubeAuth;

/// 提取 continuation token（多种布局）
pub fn extract_continuation_token(root: &Value) -> Option<String> {
    // 直接 continuationContents
    if let Some(token) = root
        .pointer("/continuationContents/musicPlaylistShelfContinuation/continuations/0/nextContinuationData/continuation")
        .and_then(|v| v.as_str())
    {
        return Some(token.to_string());
    }
    if let Some(token) = root
        .pointer("/continuationContents/musicShelfContinuation/continuations/0/nextContinuationData/continuation")
        .and_then(|v| v.as_str())
    {
        return Some(token.to_string());
    }

    // Newer playlists put the cursor in the last row. Ignore unrelated
    // "more" buttons outside a playlist shelf (e.g. recommendations).
    let item_token = |items: &Value| {
        items.as_array()?.iter().rev().find_map(|item| {
            item.pointer("/continuationItemRenderer/continuationEndpoint/continuationCommand/token")
                .and_then(Value::as_str)
                .filter(|t| !t.trim().is_empty())
                .map(str::to_owned)
        })
    };
    if let Some(token) = continuation_items(root).and_then(item_token) {
        return Some(token);
    }
    for path in SECTION_PATHS {
        if let Some(sections) = root.pointer(path).and_then(Value::as_array) {
            for section in sections {
                if let Some(token) = section
                    .pointer("/musicPlaylistShelfRenderer/contents")
                    .or_else(|| section.pointer("/musicShelfRenderer/contents"))
                    .and_then(item_token)
                {
                    return Some(token);
                }
            }
        }
    }

    // section 内 shelf continuations
    let mut stack = vec![root];
    let mut visited = 0usize;
    while let Some(node) = stack.pop() {
        visited += 1;
        if visited > 8000 {
            break;
        }
        if let Some(obj) = node.as_object() {
            if let Some(token) = obj
                .get("nextContinuationData")
                .and_then(|v| v.get("continuation"))
                .and_then(|v| v.as_str())
            {
                if !token.is_empty() {
                    return Some(token.to_string());
                }
            }
            for value in obj.values() {
                stack.push(value);
            }
        } else if let Some(arr) = node.as_array() {
            for value in arr {
                stack.push(value);
            }
        }
    }
    None
}

/// 拉取公开歌单详情（匿名，无需登录），并尽量展开 continuation 分页
pub async fn fetch_playlist_detail_pages_public(
    client: &YouTubeClient,
    browse_id: &str,
    max_pages: usize,
) -> AppResult<Value> {
    let mut root = client.get_playlist_detail_public(browse_id).await?;
    let mut cursor = extract_continuation_token(&root);
    let mut seen = HashSet::new();
    for _ in 1..max_pages {
        let Some(token) = cursor.filter(|t| !t.trim().is_empty() && seen.insert(t.clone())) else {
            break;
        };
        let next = client.continue_playlist_public(&token).await?;
        cursor = extract_continuation_token(&next);
        merge_continuation_items(&mut root, &next);
    }
    Ok(root)
}

/// 拉取歌单详情，并尽量展开 continuation 分页
pub async fn fetch_playlist_detail_pages(
    client: &YouTubeClient,
    browse_id: &str,
    auth: &YouTubeAuth,
    max_pages: usize,
) -> AppResult<(Value, Option<YouTubeAuth>)> {
    let (mut root, mut auth_opt) = client
        .get_playlist_detail_with_session(browse_id, auth)
        .await?;

    let mut cursor = extract_continuation_token(&root);
    let mut seen = HashSet::new();
    for _ in 1..max_pages {
        let Some(token) = cursor.filter(|t| !t.trim().is_empty() && seen.insert(t.clone())) else {
            break;
        };
        let (next, next_auth) = client
            .continue_playlist_with_session(&token, auth_opt.as_ref().unwrap_or(auth))
            .await?;
        if let Some(updated) = next_auth {
            auth_opt = Some(updated);
        }
        cursor = extract_continuation_token(&next);
        merge_continuation_items(&mut root, &next);
    }

    Ok((root, auth_opt))
}

const SECTION_PATHS: [&str; 3] = [
    "/contents/twoColumnBrowseResultsRenderer/secondaryContents/sectionListRenderer/contents",
    "/contents/singleColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents",
    "/contents/twoColumnBrowseResultsRenderer/tabs/0/tabRenderer/content/sectionListRenderer/contents",
];

fn continuation_items(next: &Value) -> Option<&Value> {
    next.pointer("/continuationContents/musicPlaylistShelfContinuation/contents")
        .or_else(|| next.pointer("/continuationContents/musicShelfContinuation/contents"))
        .or_else(|| {
            next.get("onResponseReceivedActions")?
                .as_array()?
                .iter()
                .find_map(|action| {
                    action.pointer("/appendContinuationItemsAction/continuationItems")
                })
        })
}

fn merge_continuation_items(root: &mut Value, next: &Value) {
    let Some(next_items) = continuation_items(next).and_then(Value::as_array) else {
        return;
    };

    for path in SECTION_PATHS {
        if let Some(contents) = root.pointer_mut(path).and_then(|v| v.as_array_mut()) {
            for section in contents.iter_mut() {
                for shelf_key in ["musicPlaylistShelfRenderer", "musicShelfRenderer"] {
                    if let Some(items) = section
                        .pointer_mut(&format!("/{shelf_key}/contents"))
                        .and_then(|v| v.as_array_mut())
                    {
                        items.retain(|item| item.get("continuationItemRenderer").is_none());
                        items.extend(next_items.iter().cloned());
                        // 更新 continuation token
                        if let Some(conts) = next
                            .pointer("/continuationContents/musicPlaylistShelfContinuation/continuations")
                            .or_else(|| {
                                next.pointer(
                                    "/continuationContents/musicShelfContinuation/continuations",
                                )
                            })
                        {
                            if let Some(slot) =
                                section.pointer_mut(&format!("/{shelf_key}/continuations"))
                            {
                                *slot = conts.clone();
                            }
                        } else if let Some(shelf) = section
                            .as_object_mut()
                            .and_then(|obj| obj.get_mut(shelf_key))
                            .and_then(|v| v.as_object_mut())
                        {
                            shelf.remove("continuations");
                        }
                        return;
                    }
                }
            }
        }
    }

    // 兜底: 把 continuation 结果挂到根上, 供前端深搜
    if let Some(obj) = root.as_object_mut() {
        match obj.get_mut("_movMergedContinuationItems") {
            Some(Value::Array(existing)) => {
                existing.extend(next_items.iter().cloned());
            }
            _ => {
                obj.insert("_movMergedContinuationItems".into(), json!(next_items));
            }
        }
    }
}

pub fn ensure_browse_id(browse_id: &str) -> AppResult<String> {
    let id = browse_id.trim();
    if id.is_empty() {
        return Err(AppError::Api("empty youtube playlist id".into()));
    }
    Ok(normalize_playlist_browse_id(id))
}

/// 歌单 browseId 规范化: 裸 playlistId 需加 VL 前缀才能 browse 到歌单内容
/// 已是完整 browseId 的 VL/MP/FE 前缀保持不变(对齐 Android normalizePlaylistBrowseId)
pub fn normalize_playlist_browse_id(browse_id: &str) -> String {
    let trimmed = browse_id.trim();
    if trimmed.is_empty()
        || trimmed.starts_with("VL")
        || trimmed.starts_with("MP")
        || trimmed.starts_with("FE")
    {
        return trimmed.to_string();
    }
    format!("VL{trimmed}")
}

#[cfg(test)]
mod tests {
    use super::{extract_continuation_token, normalize_playlist_browse_id};
    use serde_json::json;

    #[test]
    fn extract_token_from_playlist_shelf() {
        let root = json!({
            "continuationContents": {
                "musicPlaylistShelfContinuation": {
                    "continuations": [{
                        "nextContinuationData": { "continuation": "TOKEN123" }
                    }]
                }
            }
        });
        assert_eq!(
            extract_continuation_token(&root).as_deref(),
            Some("TOKEN123")
        );
    }

    #[test]
    fn advances_inline_cursor_and_ignores_unrelated_actions() {
        let cursor = |token: &str| {
            json!({"continuationItemRenderer":{
                "continuationEndpoint":{"continuationCommand":{"token":token}}
            }})
        };
        let mut root = json!({"contents":{"twoColumnBrowseResultsRenderer":{
            "secondaryContents":{"sectionListRenderer":{"contents":[
                {"musicPlaylistShelfRenderer":{"contents":[{"id":1},cursor("a")]}}
            ]}}
        }}});
        assert_eq!(extract_continuation_token(&root).as_deref(), Some("a"));
        let page = |items| {
            json!({"onResponseReceivedActions":[{}, {
                "appendContinuationItemsAction":{"continuationItems":items}
            }]})
        };
        let second = page(json!([{"id":2},cursor("b")]));
        assert_eq!(extract_continuation_token(&second).as_deref(), Some("b"));
        super::merge_continuation_items(&mut root, &second);
        assert_eq!(extract_continuation_token(&root).as_deref(), Some("b"));
        super::merge_continuation_items(&mut root, &page(json!([{"id":3}])));
        assert_eq!(extract_continuation_token(&root), None);
        let shelf =
            &root.pointer(super::SECTION_PATHS[0]).unwrap()[0]["musicPlaylistShelfRenderer"];
        assert_eq!(shelf["contents"], json!([{"id":1},{"id":2},{"id":3}]));
    }

    #[tokio::test]
    #[ignore = "Requires a public YouTube Music playlist ID and network access"]
    async fn anonymous_playlist_metadata() {
        let id = std::env::var("MOV_TEST_PUBLIC_YT_PLAYLIST").expect("public playlist ID");
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(15))
            .build()
            .unwrap();
        let client = super::YouTubeClient::new(&http);
        let result = super::fetch_playlist_detail_pages_public(
            &client,
            &super::ensure_browse_id(&id).unwrap(),
            2,
        )
        .await
        .unwrap();
        let count = super::SECTION_PATHS
            .iter()
            .filter_map(|path| result.pointer(path)?.as_array())
            .flatten()
            .filter_map(|section| {
                section
                    .pointer("/musicPlaylistShelfRenderer/contents")?
                    .as_array()
            })
            .flatten()
            .filter(|item| item.get("musicResponsiveListItemRenderer").is_some())
            .count();
        assert!(count > 0, "expected public track metadata");
        println!("Retrieved {count} public track entries without login");
    }

    #[test]
    fn normalize_prefixes_bare_playlist_id() {
        assert_eq!(normalize_playlist_browse_id("PLabc"), "VLPLabc");
        assert_eq!(normalize_playlist_browse_id("OLAK5uy_x"), "VLOLAK5uy_x");
        assert_eq!(normalize_playlist_browse_id("LM"), "VLLM");
        assert_eq!(normalize_playlist_browse_id("VLPLabc"), "VLPLabc");
        assert_eq!(normalize_playlist_browse_id("MPREb_x"), "MPREb_x");
        assert_eq!(normalize_playlist_browse_id("FEmusic_home"), "FEmusic_home");
    }
}
