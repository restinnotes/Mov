use crate::error::{AppError, AppResult};
use crate::api::bilibili::client::BiliViewPoint;
use crate::markers::{parse_timestamp_markers, MarkerSource, ParsedTimestampMarker, PlaybackMarker};
use crate::state::AppState;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::OnceLock;
use parking_lot::Mutex;
use tauri::{AppHandle, Manager, State};

const STORE_FILE: &str = "playback-markers.json";
const MAX_MARKER_POSITION_MS: i64 = 24 * 60 * 60 * 1000;

#[derive(Debug, Default, Deserialize, Serialize)]
struct MarkerFile {
    markers: Vec<PlaybackMarker>,
    tombstones: Vec<String>,
}

fn io_lock() -> &'static Mutex<()> {
    static LOCK: OnceLock<Mutex<()>> = OnceLock::new();
    LOCK.get_or_init(|| Mutex::new(()))
}

fn store_path(app: &AppHandle) -> AppResult<PathBuf> {
    Ok(app.path().app_data_dir().map_err(|error| AppError::Other(error.to_string()))?.join(STORE_FILE))
}

fn load_store(app: &AppHandle) -> AppResult<MarkerFile> {
    let path = store_path(app)?;
    let content = match std::fs::read_to_string(&path) {
        Ok(content) => content,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(MarkerFile::default()),
        Err(error) => return Err(AppError::Other(format!("read playback markers failed: {error}"))),
    };
    match serde_json::from_str(&content) {
        Ok(store) => Ok(store),
        Err(error) => {
            let quarantined = crate::fsutil::quarantine_corrupt_file(&path);
            log::error!(target: "marker-io", "playback-markers.json 解析失败, 现场已隔离到 {:?}: {}", quarantined, error);
            Err(AppError::Other(format!("playback markers store is corrupt (original preserved as {:?}): {error}", quarantined)))
        }
    }
}

fn save_store(app: &AppHandle, store: &MarkerFile) -> AppResult<()> {
    crate::fsutil::atomic_write(store_path(app)?, serde_json::to_string_pretty(store)?)?;
    Ok(())
}

fn marker_identity(marker: &PlaybackMarker) -> String {
    let source_ref = if marker.source == MarkerSource::BilibiliViewPoint { "" } else { marker.source_ref.as_deref().unwrap_or_default().trim() };
    format!("{}|{:?}|{}|{}", marker.track_key, marker.source, source_ref, marker.position_ms)
}

fn is_tombstoned(tombstones: &[String], marker: &PlaybackMarker) -> bool {
    tombstones.iter().any(|id| id == &marker.id)
}

fn deduplicate_markers(markers: Vec<PlaybackMarker>) -> Vec<PlaybackMarker> {
    let mut by_identity = HashMap::<String, PlaybackMarker>::new();
    for marker in markers {
        let identity = marker_identity(&marker);
        if by_identity.get(&identity).map(|existing| marker.updated_at >= existing.updated_at).unwrap_or(true) {
            by_identity.insert(identity, marker);
        }
    }
    let mut markers = by_identity.into_values().collect::<Vec<_>>();
    markers.sort_by_key(|marker| (marker.position_ms, marker.id.clone()));
    markers
}
fn valid(marker: &PlaybackMarker, duration_ms: i64) -> bool {
    !marker.id.trim().is_empty() && !marker.track_key.trim().is_empty() && marker.position_ms >= 0 && marker.position_ms <= MAX_MARKER_POSITION_MS && (duration_ms <= 0 || marker.position_ms < duration_ms)
}

#[tauri::command]
pub fn get_playback_markers(app: AppHandle, track_key: String, duration_ms: i64) -> AppResult<Vec<PlaybackMarker>> {
    let _guard = io_lock().lock();
    let store = load_store(&app)?;
    let tombstones = store.tombstones;
    Ok(deduplicate_markers(store.markers.into_iter().filter(|marker| marker.track_key == track_key && !is_tombstoned(&tombstones, marker) && valid(marker, duration_ms)).collect()))
}

#[tauri::command]
pub fn add_playback_marker(app: AppHandle, marker: PlaybackMarker, duration_ms: i64) -> AppResult<bool> {
    if !valid(&marker, duration_ms) || marker.source != MarkerSource::User { return Ok(false); }
    let _guard = io_lock().lock();
    let mut store = load_store(&app)?;
    if store.tombstones.iter().any(|id| id == &marker.id) || store.markers.iter().any(|item| item.id == marker.id || marker_identity(item) == marker_identity(&marker)) { return Ok(false); }
    store.markers.push(marker); store.markers = deduplicate_markers(store.markers); save_store(&app, &store)?; Ok(true)
}

#[tauri::command]
pub fn update_playback_marker(app: AppHandle, marker: PlaybackMarker, duration_ms: i64) -> AppResult<bool> {
    if !valid(&marker, duration_ms) { return Ok(false); }
    let _guard = io_lock().lock();
    let mut store = load_store(&app)?;
    if store.tombstones.iter().any(|id| id == &marker.id) { return Ok(false); }
    let Some(existing) = store.markers.iter_mut().find(|item| item.id == marker.id && item.track_key == marker.track_key) else { return Ok(false); };
    let mut next = marker;
    next.updated_at = next.updated_at.max(existing.updated_at);
    *existing = next;
    store.markers = deduplicate_markers(store.markers);
    save_store(&app, &store)?; Ok(true)
}

#[tauri::command]
pub fn delete_playback_marker(app: AppHandle, track_key: String, marker_id: String) -> AppResult<bool> {
    let _guard = io_lock().lock();
    let mut store = load_store(&app)?; let old = store.markers.len(); store.markers.retain(|marker| !(marker.track_key == track_key && marker.id == marker_id)); if old == store.markers.len() { return Ok(false); }
    if !store.tombstones.iter().any(|id| id == &marker_id) { store.tombstones.push(marker_id); }
    save_store(&app, &store)?;
    Ok(true)
}

#[tauri::command]
pub fn replace_view_point_markers(app: AppHandle, track_key: String, markers: Vec<PlaybackMarker>, duration_ms: i64) -> AppResult<()> {
    let _guard = io_lock().lock();
    let mut store = load_store(&app)?;
    store.markers.retain(|marker| !(marker.track_key == track_key && marker.source == MarkerSource::BilibiliViewPoint));
    let tombstones = store.tombstones.clone();
    store.markers.extend(markers.into_iter().filter(|marker| marker.track_key == track_key && marker.source == MarkerSource::BilibiliViewPoint && !is_tombstoned(&tombstones, marker) && valid(marker, duration_ms)));
    store.markers = deduplicate_markers(store.markers); save_store(&app, &store)
}

#[tauri::command]
pub async fn get_bilibili_view_point_markers(
    bvid: String,
    cid: u64,
    track_key: String,
    duration_ms: i64,
    state: State<'_, AppState>,
) -> AppResult<Vec<PlaybackMarker>> {
    let points: Vec<BiliViewPoint> = state.bilibili().get_view_points(&bvid, cid).await?;
    Ok(deduplicate_markers(points.into_iter().filter_map(|point| {
        let position_ms = point.from_sec.checked_mul(1000).and_then(|value| i64::try_from(value).ok())?;
        (position_ms >= 0 && (duration_ms <= 0 || position_ms < duration_ms)).then_some(PlaybackMarker {
            id: format!("bili-view-point:{track_key}:{position_ms}"),
            track_key: track_key.clone(),
            position_ms,
            label: Some(point.content.trim().to_string()).filter(|label| !label.is_empty()),
            source: MarkerSource::BilibiliViewPoint,
            source_ref: point.to_sec.map(|to| format!("{}s-{}s", point.from_sec, to)),
            created_at: 0,
            updated_at: 0,
        })
    }).collect()))
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CommentMarkerCandidate { pub rpid: String, pub message: String, pub markers: Vec<ParsedTimestampMarker> }

#[tauri::command]
pub async fn get_bilibili_marker_comment_candidates(avid: u64, duration_ms: i64, state: State<'_, AppState>) -> AppResult<Vec<CommentMarkerCandidate>> {
    let comments = state.bilibili().get_hot_comments(avid).await?;
    Ok(comments.into_iter().filter_map(|comment| { let markers = parse_timestamp_markers(&comment.message, Some(duration_ms)); (!markers.is_empty()).then_some(CommentMarkerCandidate { rpid: comment.rpid, message: comment.message, markers }) }).collect())
}

#[tauri::command]
pub fn add_imported_markers(app: AppHandle, track_key: String, markers: Vec<PlaybackMarker>, duration_ms: i64) -> AppResult<()> {
    let _guard = io_lock().lock();
    let mut store = load_store(&app)?;
    let mut existing = store.markers.iter().map(marker_identity).collect::<HashSet<_>>();
    let tombstones = store.tombstones.clone();
    store.markers.extend(markers.into_iter().filter(|marker| marker.track_key == track_key && marker.source != MarkerSource::User && !is_tombstoned(&tombstones, marker) && valid(marker, duration_ms) && existing.insert(marker_identity(marker))));
    store.markers = deduplicate_markers(store.markers); save_store(&app, &store)
}
