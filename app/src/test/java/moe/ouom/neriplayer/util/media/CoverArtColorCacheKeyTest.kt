package moe.ouom.neriplayer.util.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class CoverArtColorCacheKeyTest {
    private fun chromaOf(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (max(r, max(g, b)) - min(r, min(g, b))) / 255f
    }

    private fun hueOf(argb: Int): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        if (d <= 1e-5f) return 0f
        val raw = when (mx) {
            r -> ((g - b) / d + if (g < b) 6f else 0f) * 60f
            g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        return ((raw % 360f) + 360f) % 360f
    }

    @Test
    fun `netease cover variants share a cache key`() {
        assertEquals(
            normalizeCoverArtColorCacheKey(
                "http://p1.music.126.net/cover.jpg?param=140y140"
            ),
            normalizeCoverArtColorCacheKey(
                "https://p2.music.126.net/cover.jpg?param=500y500"
            )
        )
    }

    @Test
    fun `non netease image query remains part of the cache key`() {
        assertEquals(
            "https://example.com/cover.jpg?token=one",
            normalizeCoverArtColorCacheKey("https://example.com/cover.jpg?token=one")
        )
    }

    @Test
    fun `pure monochrome cover never turns magenta or pink`() {
        val sample = extractCoverArtColorFromSwatches(
            listOf(
                CoverColorSwatch(0xFF1C1C1C.toInt(), 3000),
                CoverColorSwatch(0xFF555555.toInt(), 4200),
                CoverColorSwatch(0xFFB4B4B4.toInt(), 1800)
            )
        )
        assertTrue(sample.isMonochrome)
        assertTrue(sample.hyperPalette.isMonochrome)
        assertEquals(0f, sample.hyperPalette.saturateOffset, 0.0001f)
        assertTrue(isAchromaticSeedHex(sample.seedHex))
        for (i in 0..4) {
            assertTrue(
                "Role $i should remain low-chroma neutral gray, got chroma=${chromaOf(sample.hyperPalette.colorAt(i))}",
                chromaOf(sample.hyperPalette.colorAt(i)) < 0.06f
            )
        }
    }

    @Test
    fun `bach blue portrait with thin red border picks blue instead of red`() {
        val sample = extractCoverArtColorFromSwatches(
            listOf(
                // Large photographic blue portrait split across multiple shades
                CoverColorSwatch(0xFF0E3C7D.toInt(), 1400),
                CoverColorSwatch(0xFF1A58A8.toInt(), 1600),
                CoverColorSwatch(0xFF3474C4.toInt(), 1100),
                CoverColorSwatch(0xFF6B9DD6.toInt(), 700),
                // Cream typography panel
                CoverColorSwatch(0xFFEBE4C4.toInt(), 2600),
                // Thin 3.8% flat red side border
                CoverColorSwatch(0xFFE9110C.toInt(), 340)
            )
        )
        assertFalse(sample.isMonochrome)
        val seedHue = hueOf(sample.baseColorArgb)
        assertTrue("Expected blue seed hue (190..250), got $seedHue", seedHue in 190f..250f)
        val accentHue = hueOf(sample.hyperPalette.color1Argb)
        assertTrue("Expected blue primary hyper glow (190..250), got $accentHue", accentHue in 190f..250f)

        // 浅色流光基底应保持高亮度纸感，绝不压黑
        val lightBase = sample.hyperPaletteFor(isDark = false).color3Argb
        val lightBaseLuma = (
            ((lightBase shr 16) and 0xFF) * 0.299f +
                ((lightBase shr 8) and 0xFF) * 0.587f +
                (lightBase and 0xFF) * 0.114f
            ) / 255f
        assertTrue("Expected bright light-mode base (>0.85), got $lightBaseLuma", lightBaseLuma > 0.85f)
    }
}
