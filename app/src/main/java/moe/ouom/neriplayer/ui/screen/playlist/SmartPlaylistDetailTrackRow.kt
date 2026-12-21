package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.component.classical.MovCoverSourceBadge
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SmartPlaylistDetailTrackRow(
    song: SongItem,
    trackDisplay: SmartTrackDisplay,
    display: ClassicalDisplayFields,
    displayTitle: String,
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
    val grouped = versionRow != SmartVersionRow.NORMAL
    val compact = grouped || repeatSubmission || submissionHeaderShown
    val title = if (partCatalogue != null && song.customName.isNullOrBlank() &&
        !displayTitle.contains(partCatalogue, ignoreCase = true) && display.catalogue == null
    ) "$partCatalogue · $displayTitle" else displayTitle
    val date = trackDisplay.recordingDate ?: display.recordingDate
    val part = trackDisplay.explicitPart?.let { "P$it" }
    val originalTitle = song.originalName ?: song.name
    val showOriginalLabel = stringResource(R.string.mov_smart_playlist_original_title)
    var showOriginal by remember(song) { mutableStateOf(false) }
    val credit = remember(song) { classicalRecordingCredit(song) }
    val platform = credit.platform?.let { stringResource(R.string.explore_classical_platform_credit, it) }
    val album = when {
        repeatSubmission || submissionHeaderShown -> null
        biliParent != null -> biliParent
        song.channelId.equals("bilibili", ignoreCase = true) -> null
        else -> song.displayAlbum(context)
    }
    val secondary = display.copy(
        performer = song.customArtist?.trim()?.takeIf { it.isNotBlank() } ?: display.performer ?: credit.performer,
        recordingDate = null,
    ).secondaryLine(uploader = if (compact) null else credit.uploader, includeCatalogue = true)
    val creditLine = if (grouped) {
        smartVersionDetail(date, display.note, title.takeIf { part == null }.orEmpty())
    } else {
        val fields = secondary.split(" · ")
        smartPlaylistDetailRowMetadata(
            title = title,
            credits = listOf(date, part.takeUnless { compact }) + fields + platform,
            parent = album,
            playlistTitles = listOf(playlistLabel, playlistName),
        ).joinToString(" · ")
    }
    val duration = remember(song.durationMs) {
        song.durationMs.takeIf { it > 0 }?.let { formatDuration(it) }
    }
    val dateStyle = MaterialTheme.typography.bodySmall.copy(
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
    val durationColumnWidth = with(LocalDensity.current) { 64.sp.toDp() }
    val playLabel = stringResource(R.string.explore_classical_play_result)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClickLabel = playLabel,
                onLongClickLabel = showOriginalLabel,
                onLongClick = {
                    context.performHapticFeedback()
                    showOriginal = true
                },
                onClick = {
                    context.performHapticFeedback()
                    onClick()
                },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = if (compact) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (compact) {
            Box(Modifier.width(with(LocalDensity.current) { 40.sp.toDp() })) {
                if (part != null) Text(
                    text = part,
                    style = dateStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            SmartPlaylistDetailArtwork(song, offlineMode)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (!grouped) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                    fontWeight = FontWeight.Medium,
                    softWrap = true,
                )
            }
            if (creditLine.isNotEmpty()) {
                Text(
                    text = creditLine,
                    style = if (grouped) MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                        else dateStyle,
                    color = if (grouped) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.width(durationColumnWidth), contentAlignment = Alignment.CenterEnd) {
            if (duration != null) {
                Text(
                    text = duration,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.End,
                    style = dateStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
    if (showOriginal) {
        AlertDialog(
            onDismissRequest = { showOriginal = false },
            title = { Text(showOriginalLabel) },
            text = { Text(originalTitle) },
            confirmButton = {
                TextButton(onClick = { showOriginal = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
internal fun SmartPlaylistDetailArtwork(song: SongItem, offlineMode: Boolean) {
    val context = LocalContext.current
    val cover = rememberSongDisplayCoverUrl(song)
    Box(
        modifier = Modifier
            .size(40.dp)
            .testTag("mov-artwork")
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (cover.isNullOrBlank()) {
            Icon(
                Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).testTag("search-song-fallback"),
            )
        } else {
            val request = remember(context, cover, offlineMode) {
                fastScrollableImageRequest(context, cover, 128, offlineMode = offlineMode)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        MovCoverSourceBadge(song.movRecordingSource(), Modifier.align(Alignment.BottomEnd))
    }
}
