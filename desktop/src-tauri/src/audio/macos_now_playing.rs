//! Native objects stay on AppKit's main thread. Only the Rust action sender is
//! captured by MediaPlayer's remote-command blocks, which can run elsewhere.
use super::MediaAction;
use block2::RcBlock;
use objc2::{rc::Retained, runtime::AnyObject, AnyThread, MainThreadMarker};
use objc2_app_kit::NSImage;
use objc2_foundation::{NSData, NSMutableDictionary, NSNumber, NSString};
use objc2_media_player::*;
use std::{ptr::NonNull, sync::mpsc};

pub(super) struct NowPlaying {
    center: Retained<MPNowPlayingInfoCenter>,
    info: Retained<NSMutableDictionary<NSString, AnyObject>>,
    targets: Vec<(Retained<MPRemoteCommand>, Retained<AnyObject>)>,
    _main_thread: MainThreadMarker,
}

impl NowPlaying {
    pub(super) fn new(main: MainThreadMarker, tx: mpsc::Sender<MediaAction>) -> Self {
        // SAFETY: documented MediaPlayer commands available on supported macOS.
        let mut result = unsafe {
            Self {
                center: MPNowPlayingInfoCenter::defaultCenter(),
                info: NSMutableDictionary::new(),
                targets: Vec::new(),
                _main_thread: main,
            }
        };
        unsafe {
            let commands = MPRemoteCommandCenter::sharedCommandCenter();
            for (command, action) in [
                (commands.playCommand(), Some(MediaAction::Play)),
                (commands.pauseCommand(), Some(MediaAction::Pause)),
                (commands.togglePlayPauseCommand(), Some(MediaAction::Toggle)),
                (commands.nextTrackCommand(), Some(MediaAction::Next)),
                (commands.previousTrackCommand(), Some(MediaAction::Previous)),
                (commands.changePlaybackPositionCommand().into_super(), None),
            ] {
                let tx = tx.clone();
                let block = RcBlock::new(move |event: NonNull<MPRemoteCommandEvent>| {
                    // The event is borrowed for this callback only. Use Apple's
                    // public, typed positionTime rather than a private ivar.
                    let action = action.clone().or_else(|| {
                        let event = event
                            .as_ref()
                            .downcast_ref::<MPChangePlaybackPositionCommandEvent>()?;
                        let seconds = event.positionTime();
                        (seconds.is_finite() && seconds >= 0.0)
                            .then(|| MediaAction::SeekTo((seconds * 1000.0).round() as u64))
                    });
                    if action.is_some_and(|a| tx.send(a).is_ok()) {
                        MPRemoteCommandHandlerStatus::Success
                    } else {
                        MPRemoteCommandHandlerStatus::CommandFailed
                    }
                });
                let token = command.addTargetWithHandler(&block);
                command.setEnabled(true);
                result.targets.push((command, token));
            }
        }
        result
    }

    pub(super) fn metadata(&mut self, title: &str, artist: &str, album: &str, duration_ms: u64) {
        self.info = NSMutableDictionary::new();
        // SAFETY: documented NSString property keys with their expected value types.
        unsafe {
            for (key, value) in [
                (MPMediaItemPropertyTitle, title),
                (MPMediaItemPropertyArtist, artist),
                (MPMediaItemPropertyAlbumTitle, album),
            ] {
                self.info.insert(key, &NSString::from_str(value));
            }
            if duration_ms > 0 {
                self.info.insert(
                    MPMediaItemPropertyPlaybackDuration,
                    &NSNumber::new_f64(duration_ms as f64 / 1000.0),
                );
            }
            self.center.setNowPlayingInfo(Some(&self.info));
        }
    }

    pub(super) fn playback(&mut self, playing: bool, position_ms: u64, speed: f32) {
        use MPNowPlayingPlaybackState as State;
        if self.info.is_empty() {
            return; // never publish a phantom item on an empty/stopped queue
        }
        unsafe {
            self.info.insert(
                MPNowPlayingInfoPropertyElapsedPlaybackTime,
                &NSNumber::new_f64(position_ms as f64 / 1000.0),
            );
            self.info.insert(
                MPNowPlayingInfoPropertyPlaybackRate,
                &NSNumber::new_f64(if playing { f64::from(speed) } else { 0.0 }),
            );
            self.center.setNowPlayingInfo(Some(&self.info));
            self.center.setPlaybackState(if playing {
                State::Playing
            } else {
                State::Paused
            });
        }
    }

    pub(super) fn artwork(&mut self, png: &[u8]) {
        if self.info.is_empty() {
            return;
        }
        let Some(image) = NSImage::initWithData(NSImage::alloc(), &NSData::with_bytes(png)) else {
            return;
        };
        let size = image.size();
        if !(size.width > 0.0 && size.height > 0.0) {
            return;
        }
        // The copied block owns the immutable image for its full lifetime; it
        // only returns that object, never doing IO or mutating it in a callback.
        let provider = RcBlock::new(move |_| NonNull::from(&*image));
        unsafe {
            let art = MPMediaItemArtwork::initWithBoundsSize_requestHandler(
                MPMediaItemArtwork::alloc(),
                size,
                &provider,
            );
            self.info.insert(MPMediaItemPropertyArtwork, &art);
            self.center.setNowPlayingInfo(Some(&self.info));
        }
    }

    pub(super) fn stop(&mut self) {
        self.info = NSMutableDictionary::new();
        unsafe {
            self.center
                .setPlaybackState(MPNowPlayingPlaybackState::Stopped);
            self.center.setNowPlayingInfo(None);
        }
    }
}

impl Drop for NowPlaying {
    fn drop(&mut self) {
        self.stop();
        for (command, token) in self.targets.drain(..) {
            // Remove exactly our registration, not other handlers on this command.
            unsafe { command.removeTarget(Some(&token)) };
        }
    }
}
