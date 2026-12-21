package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark

/** Recording dates and edition notes belong to the left text column, not the duration cell. */
@Composable
internal fun ClassicalRecordingRowMetadata(
    line: ClassicalRecordingRowText,
    color: Color,
    endContent: (@Composable () -> Unit)? = null,
) {
    val style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
    val creditLine = listOfNotNull(line.composer, line.performer)
        .filter(String::isNotBlank)
        .distinctBy { it.lowercase() }
        .joinToString(" · ")
        .takeIf(String::isNotEmpty)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        creditLine?.let {
            Text(
                text = it,
                color = color,
                style = style,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        line.recordingInfo?.let {
            Text(it, color = color, style = style.copy(fontFeatureSettings = "tnum"))
        }
        if (line.uploader != null || endContent != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                line.uploader?.let {
                    MovSourceMark(MovRecordingSource.BILIBILI, size = 14.dp, tint = Color.Unspecified)
                    Text(it, color = color, style = style, modifier = Modifier.weight(1f, fill = false))
                }
                endContent?.invoke()
            }
        }
    }
}

@Composable
internal fun ClassicalRecordingRowDuration(duration: String?, color: Color) {
    val durationWidth = with(LocalDensity.current) { 64.sp.toDp() }
    Box(Modifier.width(durationWidth), contentAlignment = Alignment.CenterEnd) {
        if (duration != null) Text(
            text = duration,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = color,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
    }
}
