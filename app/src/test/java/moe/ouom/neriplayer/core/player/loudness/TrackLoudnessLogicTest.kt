package moe.ouom.neriplayer.core.player.loudness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrackLoudnessLogicTest {

    @Test
    fun `static normalization respects -1 dBTP peak ceiling for dynamic classical tracks`() {
        val dynamic = TrackLoudnessInfo(
            integratedLufs = -24.0,
            truePeakDb = -2.0,
            lraLu = 18.0,
            source = "bilibili"
        )
        // Raw boost would be +6.0 dB (-18 - (-24)), but peak ceiling -1.0 - (-2.0) caps it at +1.0 dB
        assertEquals(1.0, computeStaticNormalizationGainDb(dynamic), 1e-6)
        // Remaining lossless headroom to -0.5 dBTP is +0.5 dB -> ~105%
        val maxBoost = computeMaxLosslessBoostPct(dynamic, appliedNormDb = 1.0)
        assertNotNull(maxBoost)
        assertEquals(105, maxBoost)
    }

    @Test
    fun `loud recording is attenuated smoothly to -18 LUFS`() {
        val loud = TrackLoudnessInfo(
            integratedLufs = -10.0,
            truePeakDb = -0.2,
            lraLu = 6.0,
            source = "bilibili"
        )
        assertEquals(-8.0, computeStaticNormalizationGainDb(loud), 1e-6)
    }

    @Test
    fun `unknown true peak only attenuates and never boosts to avoid clipping`() {
        val quietYt = TrackLoudnessInfo(
            integratedLufs = youtubeLoudnessDbToIntegratedLufs(-8.0), // -22 LUFS
            truePeakDb = null,
            source = "youtube"
        )
        assertEquals(0.0, computeStaticNormalizationGainDb(quietYt), 1e-6)
        assertNull(computeMaxLosslessBoostPct(quietYt, 0.0))

        val loudYt = TrackLoudnessInfo(
            integratedLufs = youtubeLoudnessDbToIntegratedLufs(2.0), // -12 LUFS
            truePeakDb = null,
            source = "youtube"
        )
        assertEquals(-6.0, computeStaticNormalizationGainDb(loudYt), 1e-6)
    }

    @Test
    fun `static normalization clamps extreme values to +-12 dB`() {
        val superQuiet = TrackLoudnessInfo(
            integratedLufs = -40.0,
            truePeakDb = -20.0,
            source = "scan"
        )
        assertEquals(12.0, computeStaticNormalizationGainDb(superQuiet), 1e-6)

        val superLoud = TrackLoudnessInfo(
            integratedLufs = -2.0,
            truePeakDb = 0.0,
            source = "scan"
        )
        assertEquals(-12.0, computeStaticNormalizationGainDb(superLoud), 1e-6)
    }

    @Test
    fun `formatSignedDb formats zero positive and negative cleanly`() {
        assertEquals("0.0 dB", formatSignedDb(0.02))
        assertEquals("+3.6 dB", formatSignedDb(3.6))
        assertEquals("-4.2 dB", formatSignedDb(-4.2))
    }

    @Test
    fun `bilibili 0_001 placeholder values are stripped`() {
        val allPlaceholder = TrackLoudnessInfo(
            integratedLufs = 0.001,
            truePeakDb = 0.001,
            lraLu = 0.001,
            source = "bilibili"
        )
        assertNull(sanitizeTrackLoudnessInfo(allPlaceholder))

        val peakPlaceholderOnly = TrackLoudnessInfo(
            integratedLufs = -17.8,
            truePeakDb = 0.001,
            lraLu = 8.1,
            source = "bilibili"
        )
        val cleaned = sanitizeTrackLoudnessInfo(peakPlaceholderOnly)
        assertNotNull(cleaned)
        assertEquals(-17.8, cleaned!!.integratedLufs!!, 1e-6)
        assertNull(cleaned.truePeakDb)
    }

    @Test
    fun `appVolumePctToLinearGain follows quadratic perceptual curve`() {
        assertEquals(0f, appVolumePctToLinearGain(0), 1e-6f)
        assertEquals(0.25f, appVolumePctToLinearGain(50), 1e-6f)
        assertEquals(1f, appVolumePctToLinearGain(100), 1e-6f)
    }
}
