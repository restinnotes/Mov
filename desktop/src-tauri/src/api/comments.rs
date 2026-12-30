use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::error::{AppError, AppResult};
use crate::i18n;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SourceCommentItem {
    pub rpid: String,
    pub mid: u64,
    pub uname: String,
    pub avatar: String,
    pub ctime: i64,
    pub message: String,
    pub like: u64,
    pub rcount: u64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub root: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub parent: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub replies_preview: Vec<SourceCommentItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourceCommentPage {
    pub comments: Vec<SourceCommentItem>,
    pub page_num: u64,
    pub page_size: u64,
    pub total: u64,
    pub has_more: bool,
    pub next_cursor: u64,
    #[serde(default)]
    pub cursor: String,
}

fn clean_https_avatar(raw: &str) -> String {
    let trimmed = raw.trim();
    if let Some(rest) = trimmed.strip_prefix("http://") {
        format!("https://{rest}")
    } else {
        trimmed.to_string()
    }
}

pub fn map_netease_send_error(code: i64, msg: &str) -> String {
    match code {
        301 | 302 => i18n::msg(
            "账号未登录，请在设置中登录网易云音乐账号",
            "Not signed in. Please sign in to your NetEase Cloud Music account in Settings.",
        )
        .into(),
        250 => i18n::msg(
            "当前操作受限或发言过于频繁，请稍后再试",
            "Action restricted or posting too frequently. Please try again later.",
        )
        .into(),
        405 => i18n::msg(
            "发言过于频繁，请稍后再试",
            "Posting too frequently. Please try again later.",
        )
        .into(),
        400 | -462 => i18n::msg(
            "触发安全验证或风控，请前往网易云客户端完成操作",
            "Security verification triggered. Please complete verification in the NetEase Cloud Music app.",
        )
        .into(),
        _ => {
            if msg.trim().is_empty() {
                if i18n::is_zh() {
                    format!("评论发送失败 (code={code})")
                } else {
                    format!("Failed to post comment (code={code})")
                }
            } else {
                msg.trim().to_string()
            }
        }
    }
}

pub fn map_qq_send_error(code: i64, msg: &str) -> String {
    match code {
        1000 | 104400 | 104401 => i18n::msg(
            "账号未登录或已过期，请在设置中登录 QQ 音乐账号",
            "Not signed in or session expired. Please sign in to your QQ Music account in Settings.",
        )
        .into(),
        10000 => i18n::msg(
            "QQ 音乐评论请求被拒绝（参数或风控限制）",
            "QQ Music comment request was rejected (invalid parameters or rate limit).",
        )
        .into(),
        _ => {
            if msg.trim().is_empty() {
                if i18n::is_zh() {
                    format!("QQ 音乐评论发送失败 (code={code})")
                } else {
                    format!("Failed to post QQ Music comment (code={code})")
                }
            } else {
                msg.trim().to_string()
            }
        }
    }
}

pub fn parse_netease_comment_item(
    v: &Value,
    root_override: Option<&str>,
) -> Option<SourceCommentItem> {
    let rpid = v["commentId"]
        .as_u64()
        .filter(|id| *id > 0)
        .map(|id| id.to_string())
        .or_else(|| {
            v["commentId"]
                .as_str()
                .map(str::trim)
                .filter(|s| !s.is_empty() && *s != "0")
                .map(str::to_string)
        })?;
    let user = &v["user"];
    let mid = user["userId"].as_u64().unwrap_or(0);
    let uname = user["nickname"].as_str().unwrap_or("").trim().to_string();
    let avatar = clean_https_avatar(user["avatarUrl"].as_str().unwrap_or(""));
    let time_raw = v["time"].as_i64().unwrap_or(0);
    let ctime = if time_raw > 1_000_000_000_000 {
        time_raw / 1000
    } else {
        time_raw
    };
    let message = v["content"].as_str().unwrap_or("").trim().to_string();
    let like = v["likedCount"].as_u64().unwrap_or(0);
    let rcount = v["showFloorComment"]["replyCount"]
        .as_u64()
        .or_else(|| v["replyCount"].as_u64())
        .unwrap_or(0);
    let parent_id = v["parentCommentId"]
        .as_u64()
        .filter(|id| *id > 0)
        .map(|id| id.to_string());
    let root = root_override
        .map(str::to_string)
        .or_else(|| parent_id.clone())
        .or_else(|| Some(rpid.clone()));

    let replies_preview = if root_override.is_none() {
        v["beReplied"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .take(3)
                    .enumerate()
                    .filter_map(|(idx, r)| {
                        let text = r["content"].as_str().unwrap_or("").trim().to_string();
                        if text.is_empty() {
                            return None;
                        }
                        let ru = &r["user"];
                        let rid = r["beRepliedCommentId"]
                            .as_u64()
                            .filter(|id| *id > 0)
                            .map(|id| id.to_string())
                            .unwrap_or_else(|| format!("{rpid}_r{idx}"));
                        Some(SourceCommentItem {
                            rpid: rid,
                            mid: ru["userId"].as_u64().unwrap_or(0),
                            uname: ru["nickname"].as_str().unwrap_or("").trim().to_string(),
                            avatar: clean_https_avatar(ru["avatarUrl"].as_str().unwrap_or("")),
                            ctime,
                            message: text,
                            like: 0,
                            rcount: 0,
                            root: root.clone(),
                            parent: Some(rpid.clone()),
                            replies_preview: Vec::new(),
                        })
                    })
                    .collect()
            })
            .unwrap_or_default()
    } else {
        Vec::new()
    };

    Some(SourceCommentItem {
        rpid,
        mid,
        uname,
        avatar,
        ctime,
        message,
        like,
        rcount,
        root,
        parent: parent_id,
        replies_preview,
    })
}

pub fn parse_netease_comments_page(
    root: &Value,
    page_num: u64,
    page_size: u64,
) -> AppResult<SourceCommentPage> {
    let code = root["code"].as_i64().unwrap_or(-1);
    if code != 200 {
        let msg = root["message"]
            .as_str()
            .or_else(|| root["msg"].as_str())
            .unwrap_or("");
        return Err(AppError::Api(if msg.trim().is_empty() {
            if i18n::is_zh() {
                format!("网易云评论加载失败 (code={code})")
            } else {
                format!("Failed to load NetEase comments (code={code})")
            }
        } else {
            msg.trim().to_string()
        }));
    }
    let data = &root["data"];
    let comments: Vec<SourceCommentItem> = data["comments"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|item| parse_netease_comment_item(item, None))
                .collect()
        })
        .unwrap_or_default();
    let total = data["totalCount"].as_u64().unwrap_or(0);
    let cursor = data["cursor"]
        .as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty() && *s != "null")
        .map(str::to_string)
        .or_else(|| data["cursor"].as_i64().map(|n| n.to_string()))
        .unwrap_or_default();
    let has_more = data["hasMore"].as_bool().unwrap_or(false) && !comments.is_empty();
    Ok(SourceCommentPage {
        comments,
        page_num,
        page_size,
        total,
        has_more,
        next_cursor: 0,
        cursor,
    })
}

pub fn parse_netease_floor_replies_page(
    root: &Value,
    root_comment_id: &str,
    page_size: u64,
) -> AppResult<SourceCommentPage> {
    let code = root["code"].as_i64().unwrap_or(-1);
    if code != 200 {
        let msg = root["message"]
            .as_str()
            .or_else(|| root["msg"].as_str())
            .unwrap_or("");
        return Err(AppError::Api(if msg.trim().is_empty() {
            if i18n::is_zh() {
                format!("网易云回复加载失败 (code={code})")
            } else {
                format!("Failed to load NetEase replies (code={code})")
            }
        } else {
            msg.trim().to_string()
        }));
    }
    let data = &root["data"];
    let comments: Vec<SourceCommentItem> = data["comments"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|item| parse_netease_comment_item(item, Some(root_comment_id)))
                .collect()
        })
        .unwrap_or_default();
    let total = data["totalCount"].as_u64().unwrap_or(0);
    let next_time = data["time"].as_i64().filter(|t| *t > 0).map(|t| t.to_string()).unwrap_or_default();
    let has_more = data["hasMore"].as_bool().unwrap_or(false) && !next_time.is_empty();
    Ok(SourceCommentPage {
        comments,
        page_num: 1,
        page_size,
        total,
        has_more,
        next_cursor: 0,
        cursor: next_time,
    })
}

pub fn parse_qq_h5_hot_comments_page(root: &Value, page_size: u64) -> AppResult<SourceCommentPage> {
    let code = root["code"].as_i64().unwrap_or(-1);
    if code != 0 {
        return Err(AppError::Api(if i18n::is_zh() {
            format!("QQ 音乐热评加载失败 (code={code})")
        } else {
            format!("Failed to load QQ Music featured comments (code={code})")
        }));
    }
    let hot = &root["hot_comment"];
    let total = hot["commenttotal"]
        .as_u64()
        .filter(|v| *v > 0)
        .or_else(|| root["comment"]["commenttotal"].as_u64())
        .unwrap_or(0);
    let comments: Vec<SourceCommentItem> = hot["commentlist"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|item| {
                    let rpid = item["commentid"].as_str().unwrap_or("").trim().to_string();
                    if rpid.is_empty() {
                        return None;
                    }
                    let root_id = item["rootcommentid"]
                        .as_str()
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .unwrap_or(&rpid)
                        .to_string();
                    let ctime = item["time"].as_i64().unwrap_or(0);
                    let middle = item["middlecommentcontent"].as_array();
                    let previews: Vec<SourceCommentItem> = middle
                        .map(|marr| {
                            marr.iter()
                                .take(3)
                                .enumerate()
                                .filter_map(|(idx, m)| {
                                    let text = m["subcommentcontent"].as_str().unwrap_or("").trim().to_string();
                                    if text.is_empty() {
                                        return None;
                                    }
                                    let sid = m["subcommentid"]
                                        .as_str()
                                        .map(str::trim)
                                        .filter(|s| !s.is_empty())
                                        .map(str::to_string)
                                        .unwrap_or_else(|| format!("{rpid}_sub{idx}"));
                                    Some(SourceCommentItem {
                                        rpid: sid,
                                        mid: 0,
                                        uname: m["replynick"].as_str().unwrap_or("").trim().to_string(),
                                        avatar: String::new(),
                                        ctime,
                                        message: text,
                                        like: 0,
                                        rcount: 0,
                                        root: Some(root_id.clone()),
                                        parent: Some(rpid.clone()),
                                        replies_preview: Vec::new(),
                                    })
                                })
                                .collect()
                        })
                        .unwrap_or_default();
                    let rcount = middle.map(|m| m.len() as u64).unwrap_or(0);
                    Some(SourceCommentItem {
                        rpid,
                        mid: 0,
                        uname: item["nick"].as_str().unwrap_or("").trim().to_string(),
                        avatar: clean_https_avatar(item["avatarurl"].as_str().unwrap_or("")),
                        ctime,
                        message: item["rootcommentcontent"].as_str().unwrap_or("").trim().to_string(),
                        like: item["praisenum"].as_u64().unwrap_or(0),
                        rcount,
                        root: Some(root_id),
                        parent: None,
                        replies_preview: previews,
                    })
                })
                .collect()
        })
        .unwrap_or_default();
    Ok(SourceCommentPage {
        comments,
        page_num: 1,
        page_size,
        total,
        has_more: false,
        next_cursor: 0,
        cursor: String::new(),
    })
}

pub fn parse_qq_new_comments_page(
    data: &Value,
    page_num: u64,
    page_size: u64,
) -> SourceCommentPage {
    let cl = &data["CommentList"];
    let total = cl["Total"].as_u64().unwrap_or(0);
    let comments: Vec<SourceCommentItem> = cl["Comments"]
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|item| {
                    let rpid = item["CmId"].as_str().unwrap_or("").trim().to_string();
                    if rpid.is_empty() {
                        return None;
                    }
                    let sub_arr = item["SubComments"].as_array();
                    let previews: Vec<SourceCommentItem> = sub_arr
                        .map(|sarr| {
                            sarr.iter()
                                .take(3)
                                .enumerate()
                                .filter_map(|(idx, s)| {
                                    let text = s["Content"].as_str().unwrap_or("").trim().to_string();
                                    if text.is_empty() {
                                        return None;
                                    }
                                    let sid = s["CmId"]
                                        .as_str()
                                        .map(str::trim)
                                        .filter(|x| !x.is_empty())
                                        .map(str::to_string)
                                        .unwrap_or_else(|| format!("{rpid}_sub{idx}"));
                                    Some(SourceCommentItem {
                                        rpid: sid,
                                        mid: 0,
                                        uname: s["Nick"].as_str().unwrap_or("").trim().to_string(),
                                        avatar: clean_https_avatar(s["Avatar"].as_str().unwrap_or("")),
                                        ctime: s["PubTime"].as_i64().unwrap_or(0),
                                        message: text,
                                        like: s["PraiseNum"].as_u64().unwrap_or(0),
                                        rcount: 0,
                                        root: Some(rpid.clone()),
                                        parent: Some(rpid.clone()),
                                        replies_preview: Vec::new(),
                                    })
                                })
                                .collect()
                        })
                        .unwrap_or_default();
                    let rcount = item["ReplyCnt"]
                        .as_u64()
                        .unwrap_or(0)
                        .max(sub_arr.map(|a| a.len() as u64).unwrap_or(0));
                    Some(SourceCommentItem {
                        rpid: rpid.clone(),
                        mid: 0,
                        uname: item["Nick"].as_str().unwrap_or("").trim().to_string(),
                        avatar: clean_https_avatar(item["Avatar"].as_str().unwrap_or("")),
                        ctime: item["PubTime"].as_i64().unwrap_or(0),
                        message: item["Content"].as_str().unwrap_or("").trim().to_string(),
                        like: item["PraiseNum"].as_u64().unwrap_or(0),
                        rcount,
                        root: Some(rpid),
                        parent: None,
                        replies_preview: previews,
                    })
                })
                .collect()
        })
        .unwrap_or_default();
    let has_more = cl["HasMore"].as_i64().unwrap_or(0) == 1 && !comments.is_empty();
    let cursor = comments.last().map(|c| c.rpid.clone()).unwrap_or_default();
    SourceCommentPage {
        comments,
        page_num,
        page_size,
        total,
        has_more,
        next_cursor: 0,
        cursor,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn parses_netease_comments_and_floor_replies() {
        let payload = json!({
            "code": 200,
            "data": {
                "totalCount": 120,
                "hasMore": true,
                "cursor": "normalHot#2",
                "comments": [{
                    "commentId": 4956438,
                    "content": "01:23 好听",
                    "time": 1700000000123_i64,
                    "likedCount": 88,
                    "showFloorComment": { "replyCount": 14 },
                    "user": { "userId": 548, "nickname": "听众A", "avatarUrl": "http://p1.music.126.net/a.jpg" },
                    "beReplied": [{ "beRepliedCommentId": 99, "content": "同感", "user": { "userId": 12, "nickname": "听众B" } }]
                }]
            }
        });
        let page = parse_netease_comments_page(&payload, 1, 20).unwrap();
        assert_eq!(page.total, 120);
        assert!(page.has_more);
        assert_eq!(page.cursor, "normalHot#2");
        assert_eq!(page.comments.len(), 1);
        assert_eq!(page.comments[0].rpid, "4956438");
        assert_eq!(page.comments[0].ctime, 1700000000);
        assert_eq!(page.comments[0].rcount, 14);
        assert_eq!(page.comments[0].avatar, "https://p1.music.126.net/a.jpg");
        assert_eq!(page.comments[0].replies_preview.len(), 1);

        let floor = json!({
            "code": 200,
            "data": {
                "totalCount": 1,
                "hasMore": false,
                "time": 1700000005000_i64,
                "comments": [{
                    "commentId": 99,
                    "parentCommentId": 4956438,
                    "content": "赞同",
                    "time": 1700000005000_i64,
                    "likedCount": 3,
                    "user": { "userId": 12, "nickname": "听众B" }
                }]
            }
        });
        let reply_page = parse_netease_floor_replies_page(&floor, "4956438", 10).unwrap();
        assert_eq!(reply_page.comments[0].root.as_deref(), Some("4956438"));
        assert!(!reply_page.has_more);
    }

    #[test]
    fn parses_qq_hot_and_new_comments() {
        let hot = json!({
            "code": 0,
            "hot_comment": {
                "commenttotal": 4000,
                "commentlist": [{
                    "commentid": "1!abc",
                    "rootcommentid": "1!abc",
                    "nick": "Cheer",
                    "avatarurl": "http://wx.qlogo.cn/head.jpg",
                    "rootcommentcontent": "虽然叫晴天",
                    "time": 1475808377,
                    "praisenum": 270331,
                    "middlecommentcontent": [{
                        "subcommentid": "1!sub",
                        "replynick": "Bob",
                        "subcommentcontent": "确实"
                    }]
                }]
            }
        });
        let hp = parse_qq_h5_hot_comments_page(&hot, 25).unwrap();
        assert_eq!(hp.total, 4000);
        assert_eq!(hp.comments[0].rpid, "1!abc");
        assert_eq!(hp.comments[0].avatar, "https://wx.qlogo.cn/head.jpg");
        assert_eq!(hp.comments[0].replies_preview.len(), 1);
        assert!(!hp.has_more);

        let new_data = json!({
            "CommentList": {
                "Total": 500,
                "HasMore": 1,
                "Comments": [{
                    "CmId": "1!new1",
                    "Nick": "Alice",
                    "Avatar": "http://thirdqq.qlogo.cn/g",
                    "Content": "新评论 02:10",
                    "PubTime": 1798614568,
                    "PraiseNum": 5,
                    "ReplyCnt": 2,
                    "SubComments": []
                }]
            }
        });
        let np = parse_qq_new_comments_page(&new_data, 1, 20);
        assert!(np.has_more);
        assert_eq!(np.cursor, "1!new1");
        assert_eq!(np.comments[0].rcount, 2);
    }

    #[test]
    fn maps_send_errors_cleanly() {
        crate::i18n::with_locale_for_test("zh-CN", || {
            assert!(map_netease_send_error(301, "").contains("未登录"));
            assert!(map_netease_send_error(-462, "").contains("验证"));
            assert!(map_qq_send_error(1000, "").contains("未登录"));
        });
        crate::i18n::with_locale_for_test("en", || {
            assert!(map_netease_send_error(301, "").contains("Not signed in"));
            assert!(map_netease_send_error(-462, "").contains("Security verification"));
            assert!(map_qq_send_error(1000, "").contains("Not signed in"));
            assert_eq!(map_netease_send_error(999, ""), "Failed to post comment (code=999)");
            assert_eq!(map_qq_send_error(999, ""), "Failed to post QQ Music comment (code=999)");
        });
    }
}
