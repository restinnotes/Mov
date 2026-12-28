package moe.ouom.neriplayer.core.player.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovEqualizerPresetsTest {
    private val centers = defaultPlaybackEqualizerBands().map { it.centerFreqHz }

    private fun levels(id: String, custom: List<Int> = emptyList()) =
        resolvePlaybackEqualizerBandLevelsMb(id, custom, centers, DEFAULT_EQUALIZER_BAND_LEVEL_RANGE_MB)

    @Test
    fun movShowsOnlyBypassAndTwoGentleCutOnlyCurves() {
        assertEquals(listOf("flat", "soft_treble", "less_bass"), movEqualizerPresetIds)
        assertEquals(listOf(0, 0, 0, -150, -300), levels(PlaybackEqualizerPresetId.SOFT_TREBLE))
        assertEquals(listOf(-300, -150, 0, 0, 0), levels(PlaybackEqualizerPresetId.LESS_BASS))
    }

    @Test
    fun persistedOldCurveIdsAndCustomBandsStillResolveWithTheSameLevels() {
        assertEquals(listOf(400, 200, -100, 300, 500), levels(PlaybackEqualizerPresetId.CLASSICAL))
        assertEquals(listOf(100, 0, -200, -500, -800), levels(PlaybackEqualizerPresetId.TREBLE_REDUCER))
        assertEquals(listOf(-700, -500, -200, 0, 100), levels(PlaybackEqualizerPresetId.BASS_REDUCER))
        val custom = listOf(-50, 100, 0, 120, 80)
        val saved = encodePlaybackEqualizerBandLevels(custom)
        assertEquals(custom, levels(PlaybackEqualizerPresetId.CUSTOM, decodePlaybackEqualizerBandLevels(saved)))
    }

    @Test
    fun originalIsBypassAndDoesNotPretendAnActiveOldPresetIsOriginal() {
        val old = PlaybackSoundState(equalizerEnabled = true, presetId = PlaybackEqualizerPresetId.CLASSICAL)
        assertFalse(old.isMovEqualizerPresetSelected(PlaybackEqualizerPresetId.FLAT))
        assertTrue(old.copy(equalizerEnabled = false).isMovEqualizerPresetSelected(PlaybackEqualizerPresetId.FLAT))
        val softer = old.copy(presetId = PlaybackEqualizerPresetId.SOFT_TREBLE)
        assertTrue(softer.isMovEqualizerPresetSelected(PlaybackEqualizerPresetId.SOFT_TREBLE))
        assertFalse(softer.copy(equalizerEnabled = false).isMovEqualizerPresetSelected(PlaybackEqualizerPresetId.SOFT_TREBLE))
    }

    @Test
    fun newInstallsStillStartWithUnchangedSpeedPitchAndEqualizerOff() {
        val default = PlaybackSoundConfig()
        assertFalse(default.equalizerEnabled)
        assertEquals(1f, default.speed)
        assertEquals(1f, default.pitch)
    }
}
