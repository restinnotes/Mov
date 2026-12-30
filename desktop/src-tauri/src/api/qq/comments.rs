use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

use serde_json::json;

use crate::api::comments::{
    map_qq_send_error, parse_qq_h5_hot_comments_page, parse_qq_new_comments_page,
    SourceCommentItem, SourceCommentPage,
};
use crate::api::qq::client::{QqMusicClient, USER_AGENT};
use crate::api::qq::protocol::field;
use crate::error::{AppError, AppResult};

fn song_id_cache() -> &'static Mutex<HashMap<String, u64>> {
    static CACHE: OnceLock<Mutex<HashMap<String, u64>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

impl QqMusicClient {
    pub async fn resolve_song_id(&self, song_mid: &str) -> AppResult<u64> {
        let mid = song_mid.trim();
        if mid.is_empty() {
            return Err(AppError::Api(
                crate::i18n::msg("无效的 QQ 音乐歌曲 MID", "Invalid QQ Music track MID.").into(),
            ));
        }
        if let Ok(cache) = song_id_cache().lock() {
            if let Some(id) = cache.get(mid).copied() {
                return Ok(id);
            }
        }
        let info = self
            .rpc(
                "music.pf_song_detail_svr",
                "get_song_detail_yqq",
                json!({ "song_mid": mid }),
                &json!(null),
            )
            .await?;
        let id = info["track_info"]["id"]
            .as_u64()
            .filter(|v| *v > 0)
            .ok_or_else(|| {
                AppError::Api(
                    crate::i18n::msg(
                        "未获取到 QQ 音乐歌曲数字 ID",
                        "Unable to resolve numeric QQ Music track ID.",
                    )
                    .into(),
                )
            })?;
        if let Ok(mut cache) = song_id_cache().lock() {
            if cache.len() >= 64 {
                cache.clear();
            }
            cache.insert(mid.to_string(), id);
        }
        Ok(id)
    }

    pub async fn get_song_comments(
        &self,
        song_mid: &str,
        featured: bool,
        page_num: u64,
        page_size: u64,
        cursor: &str,
    ) -> AppResult<SourceCommentPage> {
        let song_id = self.resolve_song_id(song_mid).await?;
        let ps = page_size.clamp(1, 30);
        if featured {
            let url = format!(
                "https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg?biztype=1&topid={song_id}&cmd=8&pagenum=0&pagesize=25&domain=qq.com&ct=24&cv=10101010"
            );
            let resp = self
                .http
                .send(|client| {
                    client
                        .get(&url)
                        .header("Referer", "https://y.qq.com/")
                        .header("User-Agent", USER_AGENT)
                })
                .await?
                .error_for_status()?;
            let root: serde_json::Value = resp.json().await?;
            parse_qq_h5_hot_comments_page(&root, ps)
        } else {
            let last_seq = if page_num > 1 { cursor } else { "" };
            let data = self
                .rpc(
                    "music.globalComment.CommentReadServer",
                    "GetNewCommentList",
                    json!({
                        "BizType": 1,
                        "BizId": song_id.to_string(),
                        "LastCommentSeqNo": last_seq,
                        "PageSize": ps,
                        "PageNum": page_num.saturating_sub(1),
                        "WithHot": 0
                    }),
                    &json!(null),
                )
                .await?;
            Ok(parse_qq_new_comments_page(&data, page_num.max(1), ps))
        }
    }

    pub async fn send_song_comment(
        &self,
        song_mid: &str,
        content: &str,
        root_comment_id: Option<&str>,
        parent_comment_id: Option<&str>,
    ) -> AppResult<SourceCommentItem> {
        let trimmed = content.trim();
        if trimmed.is_empty() {
            return Err(AppError::Api(
                crate::i18n::msg("评论内容不能为空", "Comment cannot be empty.").into(),
            ));
        }
        let auth = self.checked_session().await?;
        if auth.is_null() || auth["expired"] == true || field(&auth, "musickey").is_empty() {
            return Err(AppError::Api(map_qq_send_error(1000, "")));
        }
        let song_id = self.resolve_song_id(song_mid).await?;
        let mut param = json!({
            "BizType": 1,
            "BizId": song_id.to_string(),
            "Content": trimmed
        });
        if let Some(root) = root_comment_id.map(str::trim).filter(|s| !s.is_empty()) {
            param["RootCommentId"] = json!(root);
        }
        if let Some(parent) = parent_comment_id.map(str::trim).filter(|s| !s.is_empty()) {
            param["ParentCommentId"] = json!(parent);
        }
        let data = match self
            .rpc("music.globalComment.CommentWriteServer", "AddComment", param, &auth)
            .await
        {
            Ok(v) => v,
            Err(AppError::Api(msg)) if msg == "qq_expired" => {
                return Err(AppError::Api(map_qq_send_error(1000, "")));
            }
            Err(AppError::Api(msg)) => {
                let code = msg
                    .rfind('(')
                    .and_then(|i| msg[i + 1..].trim_end_matches(')').parse::<i64>().ok())
                    .unwrap_or(-1);
                return Err(AppError::Api(map_qq_send_error(code, &msg)));
            }
            Err(e) => return Err(e),
        };
        let now_sec = chrono::Utc::now().timestamp();
        let rpid = field(&data, "CmId");
        let rpid = if rpid.is_empty() {
            field(&data, "CommentId")
        } else {
            rpid
        };
        let rpid = if rpid.is_empty() {
            format!("local-{}", chrono::Utc::now().timestamp_millis())
        } else {
            rpid
        };
        Ok(SourceCommentItem {
            rpid: rpid.clone(),
            mid: 0,
            uname: crate::i18n::msg("我", "Me").into(),
            avatar: String::new(),
            ctime: now_sec,
            message: trimmed.to_string(),
            like: 0,
            rcount: 0,
            root: root_comment_id.map(str::to_string).or(Some(rpid)),
            parent: parent_comment_id.map(str::to_string),
            replies_preview: Vec::new(),
        })
    }
}
