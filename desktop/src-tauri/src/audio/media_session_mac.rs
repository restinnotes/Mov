//! A Tauri setup hook owns one macOS media session. The playback ticker sends
//! owned updates to the existing main run loop; it never owns an AppKit object.
use super::{normalize_cover_uri, MediaAction};
use crate::{commands::image_cmd, state::AppState};
use base64::{engine::general_purpose::STANDARD, Engine};
use objc2::MainThreadMarker;
use std::{
    cell::RefCell,
    io::Cursor,
    sync::{
        atomic::{AtomicU64, Ordering},
        mpsc, Arc,
    },
};
use tauri::{AppHandle, Manager};
use tokio::io::AsyncReadExt;

#[path = "macos_now_playing.rs"]
mod native;
use native::NowPlaying;

thread_local! { static PLAYER: RefCell<Option<NowPlaying>> = const { RefCell::new(None) }; }
const MAX_COVER_BYTES: usize = 8 << 20;

pub struct MediaSessionController {
    app: AppHandle,
    revision: Arc<AtomicU64>,
    cover: parking_lot::Mutex<Option<tauri::async_runtime::JoinHandle<()>>>,
}

impl MediaSessionController {
    pub fn new(app: AppHandle, tx: mpsc::Sender<MediaAction>) -> Option<Self> {
        let main = MainThreadMarker::new()?;
        PLAYER.with_borrow_mut(|player| {
            if player.is_some() {
                return None;
            }
            *player = Some(NowPlaying::new(main, tx));
            Some(Self {
                app,
                revision: Arc::default(),
                cover: Default::default(),
            })
        })
    }

    fn enqueue(&self, update: impl FnOnce(&mut NowPlaying) + Send + 'static) {
        let _ = self.app.run_on_main_thread(move || {
            PLAYER.with_borrow_mut(|player| {
                if let Some(player) = player {
                    update(player);
                }
            });
        });
    }

    fn cancel_artwork(&self) -> u64 {
        let revision = self.revision.fetch_add(1, Ordering::AcqRel).wrapping_add(1);
        if let Some(task) = self.cover.lock().take() {
            task.abort();
        }
        revision
    }

    pub fn update_metadata(
        &self,
        title: &str,
        artist: &str,
        album: &str,
        cover_url: Option<&str>,
        duration_ms: u64,
    ) {
        let revision = self.cancel_artwork();
        let (title, artist, album) = (title.to_owned(), artist.to_owned(), album.to_owned());
        self.enqueue(move |p| p.metadata(&title, &artist, &album, duration_ms));

        let Some(uri) = cover_url.and_then(|raw| normalize_cover_uri(raw.to_owned())) else {
            return;
        };
        let (app, latest) = (self.app.clone(), self.revision.clone());
        *self.cover.lock() = Some(tauri::async_runtime::spawn(async move {
            let Some(bytes) = cover_bytes(&app, &uri).await else {
                return;
            };
            let Ok(Some(png)) = tokio::task::spawn_blocking(move || thumbnail(bytes)).await else {
                return;
            };
            let _ = app.run_on_main_thread(move || {
                if latest.load(Ordering::Acquire) == revision {
                    PLAYER.with_borrow_mut(|p| {
                        if let Some(p) = p {
                            p.artwork(&png);
                        }
                    });
                }
            });
        }));
    }

    pub fn update_playback(&self, playing: bool, position_ms: u64, speed: f32) {
        self.enqueue(move |p| p.playback(playing, position_ms, speed));
    }

    pub fn stop(&self) {
        self.cancel_artwork();
        self.enqueue(|p| p.stop());
    }
}

impl Drop for MediaSessionController {
    fn drop(&mut self) {
        self.cancel_artwork();
        let _ = self
            .app
            .run_on_main_thread(|| PLAYER.with_borrow_mut(|p| drop(p.take())));
    }
}

async fn cover_bytes(app: &AppHandle, uri: &str) -> Option<Vec<u8>> {
    let url = url::Url::parse(uri).ok()?;
    let data_url = match url.scheme() {
        "http" | "https" => {
            // Use the existing validated provider/cache path (proxy, redirects,
            // cookies and image formats). Do not give AppKit arbitrary network URLs.
            image_cmd::fetch_bilibili_cover(uri.into(), None, app.clone(), app.state::<AppState>())
                .await
                .ok()?
        }
        "file" => {
            let path = url.to_file_path().ok()?;
            if !app.asset_protocol_scope().is_allowed(&path) {
                return None;
            }
            let stat = tokio::fs::metadata(&path).await.ok()?;
            if !stat.is_file() || stat.len() > MAX_COVER_BYTES as u64 {
                return None;
            }
            let mut data = Vec::new();
            let file = tokio::fs::File::open(path).await.ok()?;
            file.take(MAX_COVER_BYTES as u64 + 1)
                .read_to_end(&mut data)
                .await
                .ok()?;
            return (data.len() <= MAX_COVER_BYTES).then_some(data);
        }
        "data" => uri.to_owned(),
        _ => return None,
    };
    let (header, payload) = data_url.split_once(',')?;
    if !header.starts_with("data:image/")
        || !header.ends_with(";base64")
        || payload.len() > MAX_COVER_BYTES.div_ceil(3) * 4
    {
        return None;
    }
    STANDARD
        .decode(payload)
        .ok()
        .filter(|bytes| bytes.len() <= MAX_COVER_BYTES)
}

// No URL fetches, disk IO or full-size source decoding on AppKit's main queue.
fn thumbnail(bytes: Vec<u8>) -> Option<Vec<u8>> {
    let mut reader = image::ImageReader::new(Cursor::new(bytes))
        .with_guessed_format()
        .ok()?;
    let mut limits = image::Limits::default();
    limits.max_image_width = Some(8192);
    limits.max_image_height = Some(8192);
    limits.max_alloc = Some(64 << 20);
    reader.limits(limits);
    let image = reader.decode().ok()?.thumbnail(512, 512);
    let mut png = Cursor::new(Vec::new());
    image.write_to(&mut png, image::ImageFormat::Png).ok()?;
    Some(png.into_inner())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn invalid_art_does_not_produce_an_image() {
        assert!(thumbnail(b"not an image".to_vec()).is_none());
    }

    #[test]
    fn art_is_resized_off_thread_before_appkit_receives_it() {
        let original = image::DynamicImage::new_rgb8(1024, 256);
        let mut bytes = Cursor::new(Vec::new());
        original
            .write_to(&mut bytes, image::ImageFormat::Png)
            .unwrap();
        let small = thumbnail(bytes.into_inner()).unwrap();
        let decoded = image::load_from_memory_with_format(&small, image::ImageFormat::Png).unwrap();
        assert_eq!((decoded.width(), decoded.height()), (512, 128));
    }
}
