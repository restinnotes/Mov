package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.ui.component.classical.MovCoverSourceBadge
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun SmartPlaylistDetailTrackRow(
    song: SongItem,
    offlineMode: Boolean,
    playlistLabel: String,
    playlistName: String?,
    partCatalogue: String?,
    repeatSubmission: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    // Same cache-backed cover path as before. No per-row provider metadata or recognition calls.
    val cover = rememberSongDisplayCoverUrl(song)
    val biliParent = remember(song) { song.biliVideoTitleOrNull() }
    val displayTitle = smartPlaylistTrackTitle(song.displayName(), biliParent, song.customName)
    val title = if (partCatalogue != null && song.customName.isNullOrBlank()) {
        "$partCatalogue · $displayTitle"
    } else displayTitle
    val credit = remember(song) { classicalRecordingCredit(song) }
    val platform = credit.platform?.let { stringResource(R.string.explore_classical_platform_credit, it) }
    val album = when {
        repeatSubmission -> null
        biliParent != null -> biliParent
        song.channelId.equals("bilibili", ignoreCase = true) -> null
        else -> song.displayAlbum(context)
    }
    val metadata = remember(title, credit, platform, album, playlistLabel, playlistName) {
        smartPlaylistDetailRowMetadata(
            title = title,
            credits = listOf(credit.performer, credit.uploader, platform),
            parent = album,
            playlistTitles = listOf(playlistLabel, playlistName),
        )
    }
    val duration = remember(song.durationMs) {
        song.durationMs.takeIf { it > 0 }?.let { formatDuration(it) }
    }
    val subline = remember(metadata, duration) { (metadata + listOfNotNull(duration)).joinToString(" · ") }
    val playLabel = stringResource(R.string.explore_classical_play_result)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = playLabel) {
                context.performHapticFeedback()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                fontWeight = FontWeight.Medium,
                softWrap = true,
            )
            if (subline.isNotEmpty()) {
                Text(
                    text = subline,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
