//! The default CoreAudio unit can stop delivering render callbacks across a
//! route change or sleep/wake without an error callback. A starving decoder
//! still receives render callbacks (it renders silence), and is not this case.
use std::time::{Duration, Instant};

const NO_RENDER_GRACE: Duration = Duration::from_secs(8);

#[derive(Default)]
pub(super) struct RenderWatch {
    sample: Option<(u64, u64, Instant)>, // playback generation, callback count, since
    attempted: bool,
}

impl RenderWatch {
    pub(super) fn stalled(&mut self, generation: u64, count: u64, now: Instant) -> bool {
        if let Some((prev_gen, prev_count, since)) = self.sample {
            if prev_gen == generation && prev_count == count {
                return !self.attempted && now.duration_since(since) >= NO_RENDER_GRACE;
            }
            // Rebuilding resets the count. Do not retry until the new stream
            // actually renders, or the user starts another track.
            if prev_gen != generation || count > prev_count {
                self.attempted = false;
            }
        }
        self.sample = Some((generation, count, now));
        false
    }

    pub(super) fn mark_attempted(&mut self) {
        self.attempted = true;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ignores_progress_then_repairs_silence_once() {
        let t = Instant::now();
        let mut watch = RenderWatch::default();
        assert!(!watch.stalled(1, 20, t));
        assert!(!watch.stalled(1, 40, t + NO_RENDER_GRACE));
        assert!(!watch.stalled(1, 40, t + NO_RENDER_GRACE + Duration::from_secs(1)));
        assert!(watch.stalled(1, 40, t + 2 * NO_RENDER_GRACE));
        watch.mark_attempted();
        assert!(!watch.stalled(1, 0, t + 3 * NO_RENDER_GRACE));
        assert!(!watch.stalled(1, 0, t + 4 * NO_RENDER_GRACE));
        assert!(!watch.stalled(1, 4, t + 5 * NO_RENDER_GRACE));
        assert!(watch.stalled(1, 4, t + 6 * NO_RENDER_GRACE));
    }

    #[test]
    fn pause_reset_and_new_track_have_their_own_grace() {
        let t = Instant::now();
        let mut watch = RenderWatch::default();
        assert!(!watch.stalled(1, 12, t));
        assert!(watch.stalled(1, 12, t + NO_RENDER_GRACE));
        watch.mark_attempted();
        assert!(!watch.stalled(2, 0, t + 3 * NO_RENDER_GRACE));
        assert!(watch.stalled(2, 0, t + 4 * NO_RENDER_GRACE));
        watch = Default::default(); // no active/playing session
        assert!(!watch.stalled(2, 0, t + 20 * NO_RENDER_GRACE));
    }
}
