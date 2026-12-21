package moe.ouom.neriplayer.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import moe.ouom.neriplayer.data.settings.ThemeDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalRecordThemeTest {
    @Test fun defaultSeedUsesRecordThemeOnlyInClassical() {
        assertTrue(shouldUseClassicalRecordTheme(true, ThemeDefaults.DEFAULT_SEED_COLOR_HEX))
        assertTrue(shouldUseClassicalRecordTheme(true, " #0061a4 "))
        assertTrue(shouldUseClassicalRecordTheme(true, "bad value"))
        assertFalse(shouldUseClassicalRecordTheme(false, ThemeDefaults.DEFAULT_SEED_COLOR_HEX))
    }

    @Test fun customSeedOptsOutOfTheDefaultRecordTheme() {
        assertFalse(shouldUseClassicalRecordTheme(true, "#6750a4"))
        assertFalse(shouldUseClassicalRecordTheme(true, "000000"))
        assertFalse(shouldUseClassicalRecordTheme(false, "6750A4"))
    }

    @Test fun primaryAndBackgroundAreExactAndHaveReadableContrast() {
        val dark = ClassicalRecordDarkColorScheme
        val light = ClassicalRecordLightColorScheme
        assertEquals(Color(0xFFDFBD81), dark.primary)
        assertEquals(Color(0xFF0E0D0C), dark.background)
        assertEquals(Color(0xFF8A6526), light.primary)
        assertEquals(Color(0xFFF8F5EE), light.background)
        assertEquals(Color(0xFFEFECE3), light.surfaceContainerHigh)
        for (scheme in listOf(dark, light)) {
            assertTrue(contrast(scheme.primary, scheme.background) >= 4.5f)
            assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5f)
            assertTrue(contrast(scheme.onSurface, scheme.surfaceContainerHigh) >= 4.5f)
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceContainerHigh) >= 4.5f)
            // The mini player's play/pause uses primary as an icon, not body text.
            assertTrue(contrast(scheme.primary, scheme.surfaceContainerHigh) >= 3f)
        }
    }

    @Test fun onlyDisplayAndHeadlineRolesSwitchToSerif() {
        val typography = ClassicalRecordTypography
        listOf(
            typography.displayLarge, typography.displayMedium, typography.displaySmall,
            typography.headlineLarge, typography.headlineMedium, typography.headlineSmall,
        ).forEach { assertEquals(FontFamily.Serif, it.fontFamily) }
        val default = Typography()
        assertEquals(default.titleMedium, typography.titleMedium)
        assertEquals(default.bodyLarge, typography.bodyLarge)
        assertEquals(default.bodyMedium, typography.bodyMedium)
        assertEquals(default.bodySmall, typography.bodySmall)
        assertEquals(default.labelMedium, typography.labelMedium)
    }

    private fun contrast(first: Color, second: Color): Float {
        val left = first.luminance()
        val right = second.luminance()
        return (maxOf(left, right) + .05f) / (minOf(left, right) + .05f)
    }
}
