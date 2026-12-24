/// Classical Low Power fork central gate (Rust backend).
///
/// Ensures zero-overhead playback for classical music listening:
/// - Gates out audio-level PCM analysis (RMS, fast/slow EMA, beat decay) in decode worker
/// - Gates out background ticker `player:audio-level` IPC emissions
/// - Gates out lyrics network queries (LRCLIB, QQ Music, NetEase) in LyricsManager
/// - Gates out periodic YouTube prewarm and session rotation in main
pub struct ClassicalLowPower;

impl ClassicalLowPower {
    #[inline]
    pub fn is_enabled() -> bool {
        cfg!(feature = "classical-low-power")
    }

    #[inline]
    pub fn is_audio_level_disabled() -> bool {
        Self::is_enabled()
    }

    #[inline]
    pub fn is_lyrics_disabled() -> bool {
        Self::is_enabled()
    }

    #[inline]
    pub fn is_youtube_prewarm_disabled() -> bool {
        Self::is_enabled()
    }

    #[inline]
    pub fn is_dynamic_background_disabled() -> bool {
        Self::is_enabled()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_classical_gates_active() {
        assert!(ClassicalLowPower::is_enabled());
        assert!(ClassicalLowPower::is_audio_level_disabled());
        assert!(ClassicalLowPower::is_lyrics_disabled());
        assert!(ClassicalLowPower::is_youtube_prewarm_disabled());
        assert!(ClassicalLowPower::is_dynamic_background_disabled());
    }
}
