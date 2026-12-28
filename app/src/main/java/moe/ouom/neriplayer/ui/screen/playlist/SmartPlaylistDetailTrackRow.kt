package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowMetadata
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SmartPlaylistDetailTrackRow(
    song: SongItem,
    trackDisplay: SmartTrackDisplay,
    display: ClassicalDisplayFields,
    displayTitle: String,
    omitComposer: Boolean = false,
    submissionHeaderShown: Boolean,
    versionRow: SmartVersionRow,
    offlineMode: Boolean,
    playlistLabel: String,
    playlistName: String?,
    partCatalogue: String?,
    repeatSubmission: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val biliParent = remember(song) { song.biliVideoTitleOrNull() }
    val compact = repeatSubmission || submissionHeaderShown
    val rawTitle = (song.customName?.takeIf { it.isNotBlank() } ?: song.originalName?.takeIf { it.isNotBlank() } ?: song.name).trim()
    val part = trackDisplay.explicitPart?.let { "P$it" }
    val credit = remember(song) { classicalRecordingCredit(song) }
    val uploader = if (compact) null else (credit.uploader ?: credit.platform)
    val artist = if (uploader != null) {
        song.customArtist?.trim()?.takeIf { it.isNotEmpty() && !it.equals(uploader, ignoreCase = true) }
    } else {
        credit.performer?.trim()?.takeIf(String::isNotEmpty)
    }
    val album = when {
        repeatSubmission || submissionHeaderShown -> null
        biliParent != null && !biliParent.equals(rawTitle, ignoreCase = true) -> biliParent
        song.channelId.equals("bilibili", ignoreCase = true) -> null
        else -> song.displayAlbum(context).trim().takeIf {
            it.isNotEmpty() && !it.equals(rawTitle, ignoreCase = true) && !it.equals(artist, ignoreCase = true)
        }
    }
    val remaining = listOfNotNull(
        if (uploader == null) artist else null,
        part.takeUnless { compact },
        album,
    ).filter { it.isNotBlank() && !it.equals(uploader, ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .joinToString(" · ")
        .takeIf(String::isNotBlank)
    val rowText = ClassicalRecordingRowText(
        title = rawTitle,
        composer = null,
        performer = if (uploader != null) artist else null,
        recordingInfo = remaining,
        uploader = uploader,
    )
    val source = remember(song) { song.movRecordingSource() }
    val playLabel = stringResource(R.string.explore_classical_play_result)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClickLabel = playLabel,
                onClick = {
                    context.performHapticFeedback()
                    onClick()
                },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (compact) {
            MovRecordingLeadingColumn(
                cover = null,
                offlineMode = offlineMode,
                durationMs = song.durationMs,
                indexText = part,
                showCover = false,
            )
        } else {
            MovRecordingLeadingColumn(
                cover = rememberSongDisplayCoverUrl(song),
                offlineMode = offlineMode,
                durationMs = song.durationMs,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = rowText.title,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp),
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ClassicalRecordingRowMetadata(
                line = rowText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                source = if (compact) MovRecordingSource.UNKNOWN else source,
                endContent = song.neteaseAccessTag()?.let { tag ->
                    { NeteaseVipBadge(tag = tag) }
                },
            )
        }
    }
}

@Composable
internal fun SmartPlaylistDetailArtwork(song: SongItem, offlineMode: Boolean) {
    MovRecordingArtwork(rememberSongDisplayCoverUrl(song), offlineMode)
}
