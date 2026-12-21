package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.ui.component.classical.MovCoverSourceBadge
import moe.ouom.neriplayer.ui.component.classical.rememberClassicalDisplay
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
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
    val display = rememberClassicalDisplay(song)
    val title = song.customName?.takeIf { it.isNotBlank() }?.let(::classicalSearchDisplayText)
        ?: display.listTitle.ifBlank { classicalSearchDisplayText(song.displayName()) }
    val source = song.movRecordingSource()
    val subtitle = classicalSearchSongSubtitle(song, title, display, source)
    val rowActionLabel = stringResource(
        if (isClassicalBiliSearchResult(song)) R.string.mov_explore_open_parts_or_play
        else R.string.explore_classical_play_result
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = rowActionLabel) {
                    context.performHapticFeedback()
                    onClick()
                }
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .testTag("mov-artwork")
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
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
                } else {
                    Icon(
                        Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).testTag("search-song-fallback")
                    )
                }
                MovCoverSourceBadge(source, Modifier.align(Alignment.BottomEnd))
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SearchResultTitle(text = title)
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (song.durationMs > 0L) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatDuration(song.durationMs),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        trailingContent()
    }
}

/** The independent right-side touch target is always direct playback, never the parts picker. */
@Composable
internal fun ClassicalSearchPlayButton(onClick: () -> Unit) {
    HapticIconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Box(
            modifier = Modifier.size(38.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.search_result_play_keep_queue),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun classicalSearchSongSubtitle(
    song: SongItem,
    title: String,
    display: ClassicalDisplayFields,
    source: MovRecordingSource,
): String {
    val context = LocalContext.current
    val credit = remember(song) { classicalRecordingCredit(song) }
    val performer = song.customArtist?.trim()?.takeIf { it.isNotBlank() }
        ?: display.performer ?: credit.performer
    val provider = when (source) {
        MovRecordingSource.BILIBILI -> stringResource(R.string.mov_bili)
        MovRecordingSource.NETEASE -> stringResource(R.string.platform_netease_short)
        MovRecordingSource.YOUTUBE -> stringResource(R.string.explore_tab_youtube)
        else -> null
    }
    val channel = credit.platform?.let { stringResource(R.string.explore_classical_platform_credit, it) }
    val rawAlbum = if (isClassicalBiliSearchResult(song)) song.biliVideoTitleOrNull() else song.displayAlbum(context)
    return classicalSearchSubtitleLine(
        title = title,
        rawTitle = display.rawTitle,
        metadata = display.copy(performer = performer).secondaryLine(uploader = credit.uploader),
        album = rawAlbum?.takeUnless { it.trim().equals(performer, ignoreCase = true) },
        provider = provider,
        channel = channel,
    )
}

/** The normalizer may lift credits out of the raw title. Check both titles before showing the album. */
internal fun classicalSearchSubtitleLine(
    title: String,
    rawTitle: String,
    metadata: String,
    album: String?,
    provider: String?,
    channel: String? = null,
): String {
    val distinctAlbum = album?.let(::classicalSearchDisplayText)?.takeIf {
        it.isNotBlank() && !isRedundantSubtitle(title, it) && !isRedundantSubtitle(rawTitle, it)
    }
    return (metadata.split(" · ") + listOfNotNull(provider, channel, distinctAlbum))
        .filter { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
        .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        .joinToString(" · ")
}
