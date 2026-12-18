package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun ClassicalSearchSongRow(
    song: SongItem,
    offlineMode: Boolean,
    onClick: () -> Unit,
    trailingContent: @Composable () -> Unit
) {
    val context = LocalContext.current
    val cover = rememberSongDisplayCoverUrl(song)
    val subtitle = classicalSearchSongSubtitle(song)
    val source = song.movRecordingSource()
    val playLabel = stringResource(R.string.explore_classical_play_result)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)
            .clickable(onClickLabel = playLabel) {
                context.performHapticFeedback()
                onClick()
            }
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(52.dp).testTag("mov-artwork")
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(23.dp).testTag("search-song-fallback")
            )
            if (!cover.isNullOrBlank()) {
                val request = remember(cover, context, offlineMode) {
                    fastScrollableImageRequest(context, cover, 128, offlineMode = offlineMode)
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            }
            Box(
                modifier = Modifier.align(Alignment.BottomEnd).size(20.dp)
                    .background(MaterialTheme.colorScheme.inverseSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(14.dp).testTag("search-song-play-badge")
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = song.displayName(),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (source != MovRecordingSource.UNKNOWN || subtitle.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    MovSourceMark(source)
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        trailingContent()
    }
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

@Composable
private fun classicalSearchSongSubtitle(song: SongItem): String {
    val context = LocalContext.current
    val credit = classicalRecordingCredit(song)
    val uploader = credit.uploader?.let { stringResource(R.string.explore_classical_uploader, it) }
    val platformCredit = credit.platform?.let { stringResource(R.string.explore_classical_platform_credit, it) }
    val album = if (!song.channelId.equals("bilibili", ignoreCase = true)) {
        song.displayAlbum(context).takeIf { it.isNotBlank() && it != credit.performer }
    } else {
        null
    }
    return listOfNotNull(
        credit.performer, uploader, platformCredit, album,
        song.durationMs.takeIf { it > 0L }?.let { formatDuration(it) }
    ).joinToString(" · ")
}
