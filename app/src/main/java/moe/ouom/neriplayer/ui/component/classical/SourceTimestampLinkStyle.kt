package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

private val blueOnLight = Color(0xFF1565C0)
private val blueOnDark = Color(0xFF90CAF9)

/** A timestamp is a link, independent of the app's accent color. */
internal fun sourceTimestampLinkStyle(background: Color): SpanStyle {
    val backgroundLuminance = background.luminance()
    fun contrast(color: Color): Float {
        val link = color.luminance()
        return (maxOf(link, backgroundLuminance) + 0.05f) / (minOf(link, backgroundLuminance) + 0.05f)
    }
    return SpanStyle(
        color = if (contrast(blueOnLight) >= contrast(blueOnDark)) blueOnLight else blueOnDark,
        fontWeight = FontWeight.SemiBold,
        textDecoration = TextDecoration.Underline
    )
}
