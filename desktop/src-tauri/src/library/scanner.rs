// 本地音乐文件扫描
use crate::error::AppResult;
use crate::state::TrackInfo;
use crate::state::TrackSource;
use regex::Regex;
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use walkdir::WalkDir;

const AUDIO_EXTENSIONS: &[&str] = &[
    "mp3", "flac", "ogg", "wav", "m4a", "aac", "opus", "wma", "webm", "eac3",
];
// Conservative desktop file associations: the app both reads tags and decodes these formats.
// Keep this list in sync with tauri.macos.conf.json and tauri.linux.conf.json fileAssociations.
#[cfg(any(target_os = "macos", target_os = "linux", test))]
pub const OPEN_AUDIO_EXTENSIONS: &[&str] = &["mp3", "flac", "wav", "ogg", "m4a"];

// 含 gif：下载封面 sidecar 可能按 content-type 落成 .gif（ext_from_image_content_type），
// 否则重扫时封面索引不认 gif 导致封面丢失（SC-10）
const IMAGE_EXTENSIONS: &[&str] = &["jpg", "jpeg", "png", "webp", "gif"];
const COVER_NAMES: &[&str] = &["cover", "folder", "front", "albumart", "album"];
// 大小写无关匹配的封面子目录名
const COVER_DIR_NAMES: &[&str] = &["covers", "cover", "artwork", "scans"];
const MAX_SCAN_DEPTH: usize = 32;
const MAX_SCAN_ENTRIES: usize = 100_000;
const MAX_SCAN_TRACKS: usize = 20_000;

fn cover_name_priority(name: &str) -> usize {
    COVER_NAMES
        .iter()
        .position(|candidate| *candidate == name)
        .unwrap_or(COVER_NAMES.len())
}

fn cover_dir_priority(name: &str) -> usize {
    COVER_DIR_NAMES
        .iter()
        .position(|candidate| *candidate == name)
        .unwrap_or(COVER_DIR_NAMES.len())
}

#[derive(Debug, Clone, Default)]
struct ParsedFileNameMetadata {
    title: Option<String>,
    artist: Option<String>,
    album: Option<String>,
    source: Option<String>,
}

/// 扫描结果：成功曲目 + 解析失败的文件（供前端展示失败计数，SC-9）
#[derive(Debug, serde::Serialize)]
pub struct ScanResult {
    pub tracks: Vec<TrackInfo>,
    pub skipped: Vec<ScanSkipped>,
}

#[derive(Debug, serde::Serialize)]
pub struct ScanSkipped {
    pub path: String,
    pub reason: String,
}

/// 扫描目录下的所有音频文件，读取元数据（按目录/碟号/曲号/文件名稳定排序）
pub fn scan_directory(dir: &str, name_template: Option<&str>) -> AppResult<ScanResult> {
    let mut scanned: Vec<ScannedTrack> = Vec::new();
    let mut skipped: Vec<ScanSkipped> = Vec::new();
    // 扫描会话级封面索引缓存：同目录的封面查找只列举一次目录
    let mut cover_cache = CoverLookupCache::default();

    // 根目录不可读时必须返回 Err，而不是静默返回空列表（SC-1）：
    // macOS TCC 拒绝、网络卷断开、EPERM 等会让 WalkDir 首个 entry 为 Err 被吞掉，
    // 上层据此把"本地音乐"歌单全量清空并落盘，用户无从区分"目录空"与"读取失败"
    let root = std::fs::canonicalize(Path::new(dir)).map_err(|e| {
        crate::error::AppError::Other(if crate::i18n::is_zh() {
            format!("扫描目录不可访问: {dir}: {e}")
        } else {
            format!("Scan directory is not accessible: {dir}: {e}")
        })
    })?;
    if !root.is_dir() {
        return Err(crate::error::AppError::Other(if crate::i18n::is_zh() {
            format!("扫描目录不可访问: {dir}")
        } else {
            format!("Scan directory is not accessible: {dir}")
        }));
    }
    std::fs::read_dir(&root).map_err(|e| {
        crate::error::AppError::Other(if crate::i18n::is_zh() {
            format!("扫描目录读取失败: {dir}: {e}")
        } else {
            format!("Failed to read scan directory: {dir}: {e}")
        })
    })?;

    // 默认不跟随符号链接，避免扫描逃逸到根目录或网络挂载点。
    // 规范化路径同时用于去重，防止别名路径重复导入同一个文件（SC-2/SC-13）
    let mut seen_files = HashSet::new();
    let mut visited_entries = 0usize;
    for entry_result in WalkDir::new(&root)
        .follow_links(false)
        .max_depth(MAX_SCAN_DEPTH)
        .into_iter()
    {
        visited_entries = visited_entries.saturating_add(1);
        if visited_entries > MAX_SCAN_ENTRIES {
            skipped.push(ScanSkipped {
                path: root.display().to_string(),
                reason: if crate::i18n::is_zh() {
                    format!("扫描条目超过上限 {}", MAX_SCAN_ENTRIES)
                } else {
                    format!("Scanned entries exceeded limit ({})", MAX_SCAN_ENTRIES)
                },
            });
            break;
        }
        let entry = match entry_result {
            Ok(entry) => entry,
            Err(error) => {
                skipped.push(ScanSkipped {
                    path: error
                        .path()
                        .map(|path| path.display().to_string())
                        .unwrap_or_else(|| dir.to_string()),
                    reason: error.to_string(),
                });
                continue;
            }
        };
        if !entry.file_type().is_file() {
            continue;
        }
        let path = match std::fs::canonicalize(entry.path()) {
            Ok(path) if path.starts_with(&root) => path,
            Ok(path) => {
                skipped.push(ScanSkipped {
                    path: entry.path().display().to_string(),
                    reason: if crate::i18n::is_zh() {
                        format!("跳过扫描根目录外的链接目标: {}", path.display())
                    } else {
                        format!("Skipped symlink outside scan root: {}", path.display())
                    },
                });
                continue;
            }
            Err(error) => {
                skipped.push(ScanSkipped {
                    path: entry.path().display().to_string(),
                    reason: if crate::i18n::is_zh() {
                        format!("无法规范化文件路径: {error}")
                    } else {
                        format!("Unable to canonicalize file path: {error}")
                    },
                });
                continue;
            }
        };
        if !seen_files.insert(path.clone()) {
            continue;
        }

        let ext = path.extension()
            .and_then(|e| e.to_str())
            .map(|e| e.to_lowercase())
            .unwrap_or_default();

        if !AUDIO_EXTENSIONS.contains(&ext.as_str()) { continue; }

        if scanned.len() >= MAX_SCAN_TRACKS {
            skipped.push(ScanSkipped {
                path: path.display().to_string(),
                reason: if crate::i18n::is_zh() {
                    format!("扫描曲目超过上限 {}", MAX_SCAN_TRACKS)
                } else {
                    format!("Scanned tracks exceeded limit ({})", MAX_SCAN_TRACKS)
                },
            });
            break;
        }

        match read_track_info(&path, name_template, Some(&mut cover_cache)) {
            Ok(item) => scanned.push(item),
            Err(e) => {
                // 解析失败不再仅后端 warn 静默丢弃, 回传给前端展示失败计数（SC-9）
                log::warn!(target: "scanner", "Skip {}: {}", path.display(), e);
                skipped.push(ScanSkipped {
                    path: path.display().to_string(),
                    reason: e.to_string(),
                });
            }
        }
    }

    // 按所在目录 -> 专辑名 -> 碟号 -> 曲号 -> 文件名稳定排序，避免多碟古典套装乱序
    scanned.sort_by(|a, b| a.sort_key.cmp(&b.sort_key));
    let tracks = scanned.into_iter().map(|item| item.track).collect();

    Ok(ScanResult { tracks, skipped })
}

struct ScannedTrack {
    track: TrackInfo,
    sort_key: (String, String, u32, u32, String),
}

fn fnv1a_64(bytes: &[u8]) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

fn persist_embedded_cover(picture: &lofty::picture::Picture) -> Option<String> {
    let data = picture.data();
    if data.is_empty() || data.len() > 20 * 1024 * 1024 {
        return None;
    }
    let ext = match picture.mime_type() {
        Some(lofty::picture::MimeType::Png) => "png",
        Some(lofty::picture::MimeType::Gif) => "gif",
        Some(lofty::picture::MimeType::Bmp) => "bmp",
        Some(lofty::picture::MimeType::Tiff) => "tiff",
        _ => "jpg",
    };
    let dir = crate::fsutil::user_data_dir().join("cache").join("local-covers");
    let hash = fnv1a_64(data);
    let dest = dir.join(format!("{hash:016x}_{}.{ext}", data.len()));
    if !dest.is_file() {
        if let Err(err) = crate::fsutil::atomic_write(&dest, data) {
            log::warn!(target: "scanner", "Failed to cache embedded cover {:?}: {}", dest, err);
            return None;
        }
    }
    Some(dest.to_string_lossy().to_string())
}

// File managers, desktop entries and drop events supply individual files, never a request
// to replace the local library. Don't traverse siblings or look for sidecar covers in this path.
#[cfg(any(target_os = "macos", target_os = "linux", test))]
pub fn read_opened_audio_files(paths: Vec<PathBuf>) -> ScanResult {
    let mut result = ScanResult { tracks: Vec::new(), skipped: Vec::new() };
    let mut seen = HashSet::new();
    let supported = |path: &Path| {
        path.extension().and_then(|ext| ext.to_str())
            .is_some_and(|ext| OPEN_AUDIO_EXTENSIONS.iter().any(|allowed| ext.eq_ignore_ascii_case(allowed)))
    };
    for input in paths {
        let mut read = || -> AppResult<Option<TrackInfo>> {
            if !input.is_absolute() || !supported(&input) {
                return Err(crate::error::AppError::Other("请选择受支持的本地音频文件".into()));
            }
            let path = std::fs::canonicalize(&input)?;
            if !std::fs::metadata(&path)?.is_file() || path.to_str().is_none() || !supported(&path) {
                return Err(crate::error::AppError::Other("不是受支持的本地音频文件".into()));
            }
            if !seen.insert(path.clone()) {
                return Ok(None);
            }
            read_track_info(&path, None, None).map(|item| Some(item.track))
        };
        match read() {
            Ok(Some(track)) => result.tracks.push(track),
            Ok(None) => {}
            Err(e) => result.skipped.push(ScanSkipped {
                path: input.to_string_lossy().into_owned(),
                reason: e.to_string(),
            }),
        }
    }
    result
}

fn read_track_info(
    path: &Path,
    name_template: Option<&str>,
    cover_cache: Option<&mut CoverLookupCache>,
) -> AppResult<ScannedTrack> {
    use lofty::prelude::*;
    use lofty::probe::Probe;
    use lofty::tag::ItemKey;

    let tagged = Probe::open(path)
        .map_err(|e| crate::error::AppError::Metadata(e.to_string()))?
        .read()
        .map_err(|e| crate::error::AppError::Metadata(e.to_string()))?;
    let properties = tagged.properties();
    let duration_ms = properties.duration().as_millis() as u64;

    // 尝试读取标签
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag());
    let file_stem = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("Unknown")
        .to_string();
    let parsed = parse_file_name_metadata(path, name_template);

    let raw_title = tag.and_then(|t| t.title().map(|s| s.to_string()))
        .unwrap_or_else(|| {
            file_stem.clone()
        });
    let raw_artist = tag.and_then(|t| t.artist().map(|s| s.to_string()))
        .or_else(|| {
            tag.and_then(|t| t.get_string(&ItemKey::Composer))
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
        })
        .unwrap_or_else(|| "Unknown Artist".to_string());
    let raw_album = tag.and_then(|t| t.album().map(|s| s.to_string()))
        .unwrap_or_else(|| "Unknown Album".to_string());

    let disc_number = tag.and_then(|t| t.disk()).unwrap_or(u32::MAX);
    let track_number = tag.and_then(|t| t.track()).unwrap_or(u32::MAX);

    let title = if should_use_parsed_title(&raw_title, &file_stem) {
        parsed
            .as_ref()
            .and_then(|p| p.title.clone())
            .unwrap_or(raw_title)
    } else {
        raw_title
    };
    let artist = if is_unknown_artist(&raw_artist) || parsed_source_matches_artist(&raw_artist, parsed.as_ref()) {
        parsed
            .as_ref()
            .and_then(|p| p.artist.clone())
            .unwrap_or(raw_artist)
    } else {
        raw_artist
    };
    let album = if is_unknown_album(&raw_album) {
        parsed
            .as_ref()
            .and_then(|p| p.album.clone())
            .unwrap_or(raw_album)
    } else {
        raw_album
    };
    let cover_url = cover_cache
        .and_then(|cache| find_nearby_cover(path, cache))
        .map(|p| p.to_string_lossy().to_string())
        .or_else(|| {
            tag.and_then(|t| t.pictures().first())
                .and_then(persist_embedded_cover)
        });

    let parent_dir = path
        .parent()
        .map(|p| p.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    let file_name_lower = path
        .file_name()
        .map(|s| s.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    let sort_key = (
        parent_dir,
        album.to_lowercase(),
        disc_number,
        track_number,
        file_name_lower,
    );

    Ok(ScannedTrack {
        track: TrackInfo {
            id: format!("local:{}", path.display()),
            title,
            artist,
            album,
            duration_ms,
            source: TrackSource::Local,
            url: path.to_string_lossy().to_string(),
            cover_url,
            added_at: 0,
            sync_payload: None,
            playlist_key: None,
        },
        sort_key,
    })
}

/// 单次扫描会话内按目录缓存的封面索引。
///
/// 旧实现每个音频文件最多做 3 轮 `read_dir` 全扫，平铺大目录下整体
/// 近似 O(N²)；缓存后每个目录只列举一次，整体 O(N)
#[derive(Default)]
struct CoverLookupCache {
    dirs: HashMap<PathBuf, DirCoverIndex>,
}

struct DirCoverIndex {
    /// (小写去扩展名文件名, 完整路径)，按候选名优先级和路径稳定排序
    images: Vec<(String, PathBuf)>,
    /// 首个大小写无关命中的封面子目录（Covers/cover/artwork/scans）
    cover_subdir: Option<PathBuf>,
}

impl CoverLookupCache {
    fn index_of(&mut self, dir: &Path) -> &DirCoverIndex {
        self.dirs
            .entry(dir.to_path_buf())
            .or_insert_with(|| build_dir_cover_index(dir))
    }

    /// 在目录中查找文件名（小写、去扩展名）满足断言且扩展名为图片的文件
    fn find_image<F>(&mut self, dir: &Path, matcher: F) -> Option<PathBuf>
    where
        F: Fn(&str) -> bool,
    {
        self.index_of(dir)
            .images
            .iter()
            .find(|(stem, _)| matcher(stem))
            .map(|(_, path)| path.clone())
    }

    /// 大小写无关查找封面子目录（Covers/cover/artwork...）
    fn cover_subdir(&mut self, dir: &Path) -> Option<PathBuf> {
        self.index_of(dir).cover_subdir.clone()
    }
}

fn build_dir_cover_index(dir: &Path) -> DirCoverIndex {
    let mut images = Vec::new();
    let mut cover_subdir = None;
    let Ok(entries) = std::fs::read_dir(dir) else {
        return DirCoverIndex {
            images,
            cover_subdir,
        };
    };
    for entry in entries.filter_map(|e| e.ok()) {
        let path = entry.path();
        if path.is_dir() {
            if cover_subdir.is_none() {
                let name = path
                    .file_name()
                    .and_then(|s| s.to_str())
                    .map(|s| s.to_lowercase())
                    .unwrap_or_default();
                if COVER_DIR_NAMES.contains(&name.as_str()) {
                    let replace = cover_subdir.as_ref().is_none_or(|current| {
                        let current_name = current
                            .file_name()
                            .and_then(|value| value.to_str())
                            .map(|value| value.to_lowercase())
                            .unwrap_or_default();
                        (cover_dir_priority(&name), path.clone())
                            < (cover_dir_priority(&current_name), current.clone())
                    });
                    if replace {
                        cover_subdir = Some(path);
                    }
                }
            }
            continue;
        }
        if !path.is_file() {
            continue;
        }
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.to_lowercase())
            .unwrap_or_default();
        if !IMAGE_EXTENSIONS.contains(&ext.as_str()) {
            continue;
        }
        let stem = path
            .file_stem()
            .and_then(|s| s.to_str())
            .map(|s| s.to_lowercase())
            .unwrap_or_default();
        images.push((stem, path));
    }
    // 常见封面名按 cover/folder/front 等既定优先级选择，再以路径打破同名平局；
    // 不依赖文件系统 read_dir 顺序，保证跨平台扫描结果一致（SC-11）
    images.sort_by(|a, b| {
        cover_name_priority(&a.0)
            .cmp(&cover_name_priority(&b.0))
            .then_with(|| a.0.cmp(&b.0))
            .then_with(|| a.1.cmp(&b.1))
    });
    DirCoverIndex {
        images,
        cover_subdir,
    }
}

fn find_nearby_cover(audio_path: &Path, cache: &mut CoverLookupCache) -> Option<PathBuf> {
    let dir = audio_path.parent()?;
    let audio_name = audio_path.file_name()?.to_str()?.to_lowercase();
    let stem = audio_path.file_stem()?.to_str()?.to_lowercase();

    // 下载器新写入的 sidecar 使用完整音频名，例如 Song.m4a.jpg
    if let Some(cover) = cache.find_image(dir, |name| name == audio_name) {
        return Some(cover);
    }

    // 同目录下与音频同名的图片（大小写无关）
    if let Some(cover) = cache.find_image(dir, |name| name == stem) {
        return Some(cover);
    }

    // 大小写无关的封面子目录下与音频同名的图片
    if let Some(sub) = cache.cover_subdir(dir) {
        if let Some(cover) = cache.find_image(&sub, |name| name == audio_name) {
            return Some(cover);
        }
        if let Some(cover) = cache.find_image(&sub, |name| name == stem) {
            return Some(cover);
        }
        // 子目录内任意常见封面名
        if let Some(cover) = cache.find_image(&sub, |name| COVER_NAMES.contains(&name)) {
            return Some(cover);
        }
    }

    // 同目录下常见封面文件名（cover/folder/front/albumart...，大小写无关）
    if let Some(cover) = cache.find_image(dir, |name| COVER_NAMES.contains(&name)) {
        return Some(cover);
    }

    None
}

fn parse_file_name_metadata(
    path: &Path,
    active_template: Option<&str>,
) -> Option<ParsedFileNameMetadata> {
    let base_name = path.file_stem()?.to_str()?.trim();
    if base_name.is_empty() {
        return None;
    }

    candidate_templates(active_template)
        .into_iter()
        .filter_map(|template| parse_base_name_with_template(base_name, &template))
        .find(|parsed| {
            parsed.title.as_deref().is_some_and(|s| !s.is_empty())
                || parsed.artist.as_deref().is_some_and(|s| !s.is_empty())
                || parsed.album.as_deref().is_some_and(|s| !s.is_empty())
        })
}

fn candidate_templates(active_template: Option<&str>) -> Vec<String> {
    let mut templates = Vec::new();
    if let Some(tpl) = active_template.map(str::trim).filter(|s| !s.is_empty()) {
        templates.push(tpl.to_string());
    }
    // 三段式（DEFAULT）必须排在两段式（LEGACY）之前，对齐 Android candidateManagedDownloadFileNameTemplates
    // 的 active → DEFAULT → LEGACY 顺序：否则 "netease - Halsey - Without Me" 会先被
    // "{artist} - {title}" 的非贪婪正则命中，误解析成 artist=netease（SC-6）
    for tpl in [
        "{source} - {artist} - {title}",
        "%source% - %artist% - %title%",
        "{artist} - {title}",
        "%artist% - %title%",
    ] {
        if !templates.iter().any(|existing| existing == tpl) {
            templates.push(tpl.to_string());
        }
    }
    templates
}

fn parse_base_name_with_template(
    base_name: &str,
    template: &str,
) -> Option<ParsedFileNameMetadata> {
    #[derive(Debug, Clone, Copy, PartialEq, Eq)]
    enum Field {
        Title,
        Artist,
        Album,
        Source,
        Id,
        AudioId,
        SubAudioId,
    }

    let placeholders = [
        ("{title}", Field::Title),
        ("{artist}", Field::Artist),
        ("{album}", Field::Album),
        ("{source}", Field::Source),
        ("%title%", Field::Title),
        ("%artist%", Field::Artist),
        ("%album%", Field::Album),
        ("%source%", Field::Source),
        ("%id%", Field::Id),
        ("%audioId%", Field::AudioId),
        ("%subAudioId%", Field::SubAudioId),
    ];

    let mut fields = Vec::new();
    let mut pattern = String::from("^");
    let mut cursor = 0;
    let mut matched_any = false;

    while cursor < template.len() {
        let next = placeholders
            .iter()
            .filter_map(|(token, field)| {
                template[cursor..]
                    .find(token)
                    .map(|idx| (cursor + idx, *token, *field))
            })
            .min_by_key(|(idx, _, _)| *idx);

        let Some((idx, token, field)) = next else {
            pattern.push_str(&regex::escape(&template[cursor..]));
            break;
        };

        pattern.push_str(&regex::escape(&template[cursor..idx]));
        if fields.contains(&field) {
            return None;
        }
        fields.push(field);
        pattern.push_str("(.*?)");
        cursor = idx + token.len();
        matched_any = true;
    }

    if !matched_any {
        return None;
    }

    pattern.push('$');
    let regex = Regex::new(&pattern).ok()?;
    let captures = regex.captures(base_name)?;

    let mut parsed = ParsedFileNameMetadata::default();
    for (index, field) in fields.iter().enumerate() {
        let value = captures
            .get(index + 1)
            .map(|m| m.as_str().trim().to_string())
            .filter(|s| !s.is_empty());
        match field {
            Field::Title => parsed.title = value,
            Field::Artist => parsed.artist = value,
            Field::Album => parsed.album = value,
            Field::Source => parsed.source = value,
            Field::Id | Field::AudioId | Field::SubAudioId => {}
        }
    }
    Some(parsed)
}

fn should_use_parsed_title(current_title: &str, file_stem: &str) -> bool {
    let normalized = normalize_metadata_value(current_title);
    normalized.is_empty()
        || normalized == "unknown"
        || normalized == normalize_metadata_value(file_stem)
}

fn is_unknown_artist(value: &str) -> bool {
    matches!(
        normalize_metadata_value(value).as_str(),
        "" | "unknown" | "unknown artist" | "<unknown>"
    )
}

fn is_unknown_album(value: &str) -> bool {
    matches!(
        normalize_metadata_value(value).as_str(),
        "" | "unknown" | "unknown album" | "<unknown>"
    )
}

fn parsed_source_matches_artist(
    artist: &str,
    parsed: Option<&ParsedFileNameMetadata>,
) -> bool {
    parsed
        .and_then(|p| p.source.as_deref())
        .map(|source| normalize_metadata_value(source) == normalize_metadata_value(artist))
        .unwrap_or(false)
}

fn normalize_metadata_value(value: &str) -> String {
    value.split_whitespace().collect::<Vec<_>>().join(" ").to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::{find_nearby_cover, read_opened_audio_files, scan_directory, CoverLookupCache, TrackSource};
    use std::path::PathBuf;

    fn temp_scan_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mov-scanner-{}-{}",
            tag,
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("create temp dir");
        dir
    }

    #[test]
    fn cover_lookup_prefers_same_stem_then_common_names() {
        let dir = temp_scan_dir("flat");
        std::fs::write(dir.join("song.jpg"), b"img").expect("write image");
        std::fs::write(dir.join("cover.png"), b"img").expect("write image");
        let audio = dir.join("song.mp3");
        std::fs::write(&audio, b"audio").expect("write audio");
        let other = dir.join("other.flac");
        std::fs::write(&other, b"audio").expect("write audio");

        let mut cache = CoverLookupCache::default();
        assert_eq!(
            find_nearby_cover(&audio, &mut cache),
            Some(dir.join("song.jpg"))
        );
        // 同名不命中时回退到常见封面名
        assert_eq!(
            find_nearby_cover(&other, &mut cache),
            Some(dir.join("cover.png"))
        );
        // 目录只被列举并缓存一次
        assert_eq!(cache.dirs.len(), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn cover_lookup_finds_image_in_cover_subdir() {
        let dir = temp_scan_dir("subdir");
        let sub = dir.join("Covers");
        std::fs::create_dir_all(&sub).expect("create cover subdir");
        std::fs::write(sub.join("track.webp"), b"img").expect("write image");
        let audio = dir.join("track.mp3");
        std::fs::write(&audio, b"audio").expect("write audio");

        let mut cache = CoverLookupCache::default();
        assert_eq!(
            find_nearby_cover(&audio, &mut cache),
            Some(sub.join("track.webp"))
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn cover_lookup_prefers_audio_scoped_download_sidecar() {
        let dir = temp_scan_dir("scoped-sidecar");
        let audio = dir.join("Song.m4a");
        let scoped = dir.join("Song.m4a.jpg");
        let legacy = dir.join("Song.jpg");
        std::fs::write(&audio, b"audio").expect("write audio");
        std::fs::write(&scoped, b"scoped").expect("write image");
        std::fs::write(&legacy, b"legacy").expect("write image");

        let mut cache = CoverLookupCache::default();
        assert_eq!(find_nearby_cover(&audio, &mut cache), Some(scoped));

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn cover_lookup_uses_declared_common_name_priority() {
        let dir = temp_scan_dir("cover-priority");
        let audio = dir.join("track.mp3");
        std::fs::write(&audio, b"audio").expect("write audio");
        std::fs::write(dir.join("folder.jpg"), b"folder").expect("write folder cover");
        std::fs::write(dir.join("cover.png"), b"cover").expect("write cover");

        let mut cache = CoverLookupCache::default();
        assert_eq!(find_nearby_cover(&audio, &mut cache), Some(dir.join("cover.png")));

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn opened_audio_is_ordered_deduped_and_never_scans_the_parent_or_replaces_a_library() {
        let dir = tempfile::tempdir().unwrap();
        // Tiny silent 8 kHz 16-bit PCM WAV, no external media fixture.
        let wav = b"RIFF\x28\x00\x00\x00WAVEfmt \x10\x00\x00\x00\x01\x00\x01\x00\x40\x1f\x00\x00\x80\x3e\x00\x00\x02\x00\x10\x00data\x04\x00\x00\x00\x00\x00\x00\x00";
        let first = dir.path().join("二.WAV");
        let second = dir.path().join("one.wav");
        std::fs::write(&first, wav).unwrap();
        std::fs::write(&second, wav).unwrap();
        std::fs::write(dir.path().join("unselected.wav"), wav).unwrap();
        std::fs::write(dir.path().join("cover.jpg"), b"unselected").unwrap();
        std::fs::write(dir.path().join("broken.mp3"), b"not a track").unwrap();
        let missing = dir.path().join("missing.wav");
        let result = read_opened_audio_files(vec![
            first.clone(), missing.clone(), first.clone(), second.clone(),
            dir.path().to_owned(), dir.path().join("broken.mp3"),
        ]);
        let urls = result.tracks.iter().map(|t| t.url.as_str()).collect::<Vec<_>>();
        assert_eq!(urls, [
            first.canonicalize().unwrap().to_str().unwrap(),
            second.canonicalize().unwrap().to_str().unwrap(),
        ]);
        assert!(result.tracks.iter().all(|t| t.source == TrackSource::Local && t.cover_url.is_none()));
        assert_eq!(result.skipped.len(), 3);
        assert_eq!(result.skipped[0].path, missing.to_str().unwrap());
    }

    #[test]
    fn scan_directory_rejects_missing_root_instead_of_returning_empty_success() {
        let path = std::env::temp_dir().join(format!(
            "mov-scanner-missing-{}-{}",
            std::process::id(),
            uuid::Uuid::new_v4()
        ));

        assert!(scan_directory(path.to_str().unwrap(), None).is_err());
    }

    #[cfg(unix)]
    #[test]
    fn scan_directory_does_not_follow_audio_symlinks_outside_root() {
        use std::os::unix::fs::symlink;

        let root = temp_scan_dir("symlink-root");
        let outside = temp_scan_dir("symlink-outside");
        let target = outside.join("outside.wav");
        std::fs::write(&target, b"not an audio file").expect("write target");
        symlink(&target, root.join("linked.wav")).expect("create symlink");

        let result = scan_directory(root.to_str().unwrap(), None).expect("scan root");
        assert!(result.tracks.is_empty());
        assert!(result.skipped.is_empty());

        let _ = std::fs::remove_dir_all(&root);
        let _ = std::fs::remove_dir_all(&outside);
    }
}
