package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.playlists.HistoryTopic
import moe.ouom.neriplayer.ui.theme.MovShapes

/** Deterministic fallback uses no image fetch. Only supplied existing artwork is loaded. */
@Composable
internal fun SmartPlaylistEntityCover(
    topic: HistoryTopic,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
) {
    val palette = MaterialTheme.colorScheme
    val (paper, ink) = when (topic.dimension) {
        ListeningDimension.COMPOSER -> palette.primaryContainer to palette.onPrimaryContainer
        ListeningDimension.PERFORMER -> palette.secondaryContainer to palette.onSecondaryContainer
        else -> palette.tertiaryContainer to palette.onTertiaryContainer
    }
    val motif = (topic.key.hashCode() ushr 1) % 5
    Box(modifier.clip(MovShapes.RowArtwork)) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(paper)
            val unit = size.minDimension
            for (line in 1..5) {
                val y = size.height * (0.16f + 0.09f * line)
                drawLine(
                    ink.copy(alpha = 0.3f),
                    Offset(size.width * 0.12f, y),
                    Offset(size.width * 0.88f, y),
                    strokeWidth = unit * 0.012f,
                )
            }
            val pos = Offset(size.width * (0.32f + 0.07f * motif), size.height * 0.49f)
            when (topic.dimension) {
                ListeningDimension.COMPOSER -> drawCircle(
                    ink, unit * 0.21f, pos, style = Stroke(unit * 0.035f),
                )
                ListeningDimension.PERFORMER -> repeat(3) { i ->
                    val x = pos.x + unit * (i - 1) * 0.12f
                    drawLine(ink, Offset(x, unit * 0.29f), Offset(x, unit * 0.69f), unit * 0.029f)
                }
                else -> drawRect(
                    ink, pos - Offset(unit * 0.15f, unit * 0.15f), Size(unit * 0.3f, unit * 0.3f),
                    style = Stroke(unit * 0.03f),
                )
            }
        }
        imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
