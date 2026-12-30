//! Source Inspector 后端命令（简介 / 评论）。
//!
//! 设计约束：
//! - 只做在线透传 + 轻量解析，不落盘、不进同步（评论/简介属于 Bilibili 数据，每端重新获取）。
//! - 与播放引擎无共享状态，评论请求失败只影响评论区，永远不阻塞播放/暂停/切歌/seek。

use crate::api::bilibili::client::{
    BiliChapterItem, BiliCommentPage, BiliSourceInfo, BiliUploaderProfile,
    BiliUploaderVideoPage, BiliVideoPageItem,
};
use crate::error::AppResult;
use crate::state::AppState;
use tauri::State;

#[tauri::command]
pub async fn get_bili_video_pages(
    bvid: String,
    state: State<'_, AppState>,
) -> AppResult<Vec<BiliVideoPageItem>> {
    tokio::time::timeout(
        std::time::Duration::from_secs(9),
        state.bilibili().get_parsed_video_pages(bvid.trim()),
    )
    .await
    .map_err(|_| crate::error::AppError::Api("分 P 请求超时".into()))?
}

#[tauri::command]
pub async fn get_bili_uploader_profile(
    mid: u64,
    state: State<'_, AppState>,
) -> AppResult<BiliUploaderProfile> {
    state.bilibili().get_uploader_profile(mid).await
}

#[tauri::command]
pub async fn get_bili_uploader_videos(
    mid: u64,
    page: Option<u32>,
    page_size: Option<u32>,
    order: Option<String>,
    keyword: Option<String>,
    state: State<'_, AppState>,
) -> AppResult<BiliUploaderVideoPage> {
    state
        .bilibili()
        .get_uploader_videos(
            mid,
            page.unwrap_or(1),
            page_size.unwrap_or(24),
            order.as_deref().unwrap_or("pubdate"),
            keyword.as_deref().unwrap_or(""),
        )
        .await
}

#[tauri::command]
pub async fn get_bili_source_info(
    bvid: Option<String>,
    avid: Option<u64>,
    state: State<'_, AppState>,
) -> AppResult<BiliSourceInfo> {
    let bvid = bvid.map(|v| v.trim().to_string()).filter(|v| !v.is_empty());
    let avid = avid.filter(|v| *v > 0);
    state
        .bilibili()
        .get_source_info(bvid.as_deref(), avid)
        .await
}

#[tauri::command]
pub async fn get_bili_chapters(
    bvid: Option<String>,
    avid: Option<u64>,
    cid: u64,
    state: State<'_, AppState>,
) -> AppResult<Vec<BiliChapterItem>> {
    let bvid = bvid.map(|v| v.trim().to_string()).filter(|v| !v.is_empty());
    let avid = avid.filter(|v| *v > 0);
    state
        .bilibili()
        .get_part_chapters(bvid.as_deref(), avid, cid)
        .await
}

#[tauri::command]
pub async fn get_bili_comments(
    oid: u64,
    cursor: u64,
    ps: u64,
    mode: u8,
    state: State<'_, AppState>,
) -> AppResult<BiliCommentPage> {
    state.bilibili().get_comments(oid, cursor, ps, mode).await
}

#[tauri::command]
pub async fn get_bili_comment_replies(
    oid: u64,
    root: u64,
    pn: u64,
    ps: u64,
    state: State<'_, AppState>,
) -> AppResult<BiliCommentPage> {
    state
        .bilibili()
        .get_comment_replies(oid, root, pn, ps)
        .await
}
