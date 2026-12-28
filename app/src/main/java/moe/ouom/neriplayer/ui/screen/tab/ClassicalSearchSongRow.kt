package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.component.classical.unescapeRecordingText
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowMetadata
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClassicalSearchSongRow(
    song: SongItem,
    offlineMode: Boolean,
    onClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    trailingContent: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val cover = rememberSongDisplayCoverUrl(song)
    val source = remember(song) { song.movRecordingSource() }
    val rowText = remember(song, context) {
        val rawTitle = song.displayName().unescapeRecordingText()
        val credit = classicalRecordingCredit(song)
        val uploader = credit.uploader ?: credit.platform
        val artist = if (uploader != null) {
            song.customArtist?.trim()?.takeIf { it.isNotEmpty() && !it.equals(uploader, ignoreCase = true) }
        } else {
            song.displayArtist().trim().takeIf { it.isNotEmpty() }
        }
        val album = if (isClassicalBiliSearchResult(song)) {
            null
        } else {
            song.displayAlbum(context).trim().takeIf {
                it.isNotEmpty() && !it.equals(rawTitle, ignoreCase = true) && !it.equals(artist, ignoreCase = true)
            }
        }
        ClassicalRecordingRowText(
            title = rawTitle,
            composer = null,
            performer = if (uploader != null) artist else null,
            recordingInfo = if (uploader != null) album else listOfNotNull(artist, album).joinToString(" · ").takeIf(String::isNotEmpty),
            uploader = uploader,
        )
    }
    val rowActionLabel = stringResource(
        if (isClassicalBiliSearchResult(song)) R.string.mov_explore_open_parts_or_play
        else R.string.explore_classical_play_result
    )
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.secondaryContainer.copy(alpha = 0.64f) else Color.Transparent)
            .heightIn(min = 56.dp)
            .combinedClickable(
                onClickLabel = rowActionLabel,
                onClick = {
                    context.performHapticFeedback()
                    onClick()
                },
                onLongClick = onLongClick?.let { longPress ->
                    {
                        context.performHapticFeedback()
                        longPress()
                    }
                },
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
        } else {
            MovRecordingLeadingColumn(
                cover = cover,
                offlineMode = offlineMode,
                durationMs = song.durationMs,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = rowText.title,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp),
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ClassicalRecordingRowMetadata(
                line = rowText,
                color = colors.onSurfaceVariant,
                source = source,
                endContent = if (song.qqAccess != null) ({ QqBadge(song) }) else song.neteaseAccessTag()?.let { tag ->
                    { NeteaseVipBadge(tag = tag) }
                },
            )
        }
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
