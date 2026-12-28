package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTimestampLinkStyleTest {
    @Test
    fun lighterBlueIsChosenForDarkSurfacesAndDarkerBlueForLightSurfaces() {
        val pale = sourceTimestampLinkStyle(Color(0xFF121212)).color
        val deep = sourceTimestampLinkStyle(Color.White).color
        assertTrue(pale.luminance() > deep.luminance())

        for (background in listOf(Color.White, Color(0xFFF0EEF4), Color(0xFF121212), Color(0xFF24232A))) {
            val style = sourceTimestampLinkStyle(background)
            assertTrue(style.color.blue > style.color.green && style.color.blue > style.color.red)
            val foreground = style.color.luminance()
            val surface = background.luminance()
            val ratio = (maxOf(foreground, surface) + 0.05f) / (minOf(foreground, surface) + 0.05f)
            assertTrue("Text contrast was $ratio on $background", ratio >= 4.5f)
            assertEquals(TextDecoration.Underline, style.textDecoration)
            assertEquals(FontWeight.SemiBold, style.fontWeight)
        }
    }
}
