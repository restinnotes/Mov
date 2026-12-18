package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.component.classical.MovItemTitle
import moe.ouom.neriplayer.ui.component.classical.MovSquareCover
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration

@Composable
internal fun ClassicalSearchSongRow(
    song: SongItem,
    offlineMode: Boolean,
    onClick: () -> Unit,
    trailingContent: @Composable () -> Unit
) {
    ClassicalSearchResultRow(
        title = song.displayName(),
        subtitle = classicalSearchSongSubtitle(song),
        cover = rememberSongDisplayCoverUrl(song),
        source = song.movRecordingSource(),
        offlineMode = offlineMode,
        clickLabel = stringResource(R.string.explore_classical_play_result),
        onClick = onClick,
        trailingContent = trailingContent
    )
}

@Composable
internal fun ClassicalSearchCollectionRow(
    title: String,
    subtitle: String,
    cover: String?,
    source: MovRecordingSource,
    offlineMode: Boolean,
    external: Boolean = false,
    onClick: () -> Unit
) {
    ClassicalSearchResultRow(
        title = title, subtitle = subtitle, cover = cover, source = source, offlineMode = offlineMode,
        clickLabel = if (external) stringResource(R.string.explore_episode_open_netease) else null,
        onClick = onClick
    ) {
        // The whole row opens the item. This small signpost is not a second hit target.
        Icon(
            if (external) Icons.AutoMirrored.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ClassicalSearchResultRow(
    title: String,
    subtitle: String,
    cover: String?,
    source: MovRecordingSource,
    offlineMode: Boolean,
    clickLabel: String?,
    onClick: () -> Unit,
    trailingContent: @Composable () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp)
            .clickable(onClickLabel = clickLabel, role = Role.Button) {
                context.performHapticFeedback()
                onClick()
            }
            .padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MovSquareCover(cover, offlineMode, Modifier.size(52.dp), sizePx = 136)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MovItemTitle(title, maxLines = 3)
            if (subtitle.isNotEmpty() || source != MovRecordingSource.UNKNOWN) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    MovSourceMark(source)
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Box(Modifier.widthIn(min = 48.dp), contentAlignment = Alignment.Center) { trailingContent() }
    }
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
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
