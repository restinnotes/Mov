package moe.ouom.neriplayer.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingVisualPreferencesTest {
    @Test
    fun defaultsToSolidAccentWhenUnsetAndLegacyCoverBlurOff() {
        val resolved = NowPlayingBackgroundMode.fromStorage(
            raw = null,
            legacyCoverBlurEnabled = false
        )
        assertEquals(NowPlayingBackgroundMode.SOLID_ACCENT, resolved)
        assertFalse(resolved.isHyper)
        assertFalse(resolved.isCoverBlur)
        assertEquals(0L, resolved.targetFrameIntervalNs)
    }

    @Test
    fun migratesLegacyCoverBlurWhenStorageMissing() {
        val resolved = NowPlayingBackgroundMode.fromStorage(
            raw = null,
            legacyCoverBlurEnabled = true
        )
        assertEquals(NowPlayingBackgroundMode.COVER_BLUR, resolved)
        assertTrue(resolved.isCoverBlur)
        assertFalse(resolved.isHyper)
    }

    @Test
    fun explicitStorageOverridesLegacyCoverBlurFlag() {
        val balanced = NowPlayingBackgroundMode.fromStorage(
            raw = "hyper_balanced",
            legacyCoverBlurEnabled = true
        )
        val full = NowPlayingBackgroundMode.fromStorage(
            raw = "HYPER_FULL",
            legacyCoverBlurEnabled = false
        )
        assertEquals(NowPlayingBackgroundMode.HYPER_BALANCED, balanced)
        assertTrue(balanced.isHyper)
        assertEquals(NowPlayingBackgroundMode.HYPER_FULL, full)
        assertTrue(full.isHyper)
        assertTrue(balanced.targetFrameIntervalNs > full.targetFrameIntervalNs)
    }
}
