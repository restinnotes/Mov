package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.screen.tab.isRedundantSubtitle
import moe.ouom.neriplayer.ui.util.rememberPlaylistDisplayCoverUrl
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

private fun resolveClassicalShelfCardWidth(maxWidth: Dp): Dp {
    // Match a regular phone's browse page: 8dp horizontal padding + two 12dp gaps.
    return ((maxWidth - 40.dp) / 3).coerceIn(96.dp, 144.dp)
}

@Composable
internal fun ClassicalRecentShelf(
    recordings: List<ClassicalRecentPlayback>,
    offlineMode: Boolean,
    onPlay: (SongItem) -> Unit
) {
    val context = LocalContext.current
    val resumeLabel = stringResource(R.string.mov_play_last_recording)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        recordings.take(4).forEach { recording ->
            val coverUrl = rememberSongDisplayCoverUrl(recording.song)
            val display = rememberClassicalDisplay(recording.song)
            val title = recording.song.customName?.takeIf { it.isNotBlank() }
                ?: display.listTitle.takeIf {
                    it.isNotBlank() && it.lowercase(java.util.Locale.ROOT) !in setOf("视频", "視頻", "video")
                }
                ?: rememberClassicalTitleDisplay(recording.title).listTitle.ifBlank { recording.title }
            val lastPart = recording.lastPartTitle?.let { rememberClassicalTitleDisplay(it).listTitle }
                ?.takeIf { it.isNotBlank() && !isRedundantSubtitle(title, it) }
            val recordingCredit = remember(recording.song) { classicalRecordingCredit(recording.song) }
            val secondary = display.copy(
                performer = recording.song.customArtist?.takeIf { it.isNotBlank() }
                    ?: display.performer ?: recordingCredit.performer,
            ).secondaryLine(includeCatalogue = true)
            val subtitle = (secondary.split(" · ") + listOfNotNull(lastPart))
                .filter { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
                .distinctBy { it.lowercase(java.util.Locale.ROOT) }
                .joinToString(" · ")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = resumeLabel, role = Role.Button) { onPlay(recording.song) }
                    .padding(horizontal = 2.dp, vertical = 7.dp)
                    .testTag("recent-play:${recording.key}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = fastScrollableImageRequest(context, coverUrl, sizePx = 192, offlineMode = offlineMode),
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    MovCoverSourceBadge(recording.source, Modifier.align(Alignment.BottomEnd))
                }
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ClassicalPlaylistShelf(
    playlists: List<LocalPlaylist>,
    offlineMode: Boolean,
    onOpen: (Long) -> Unit
) {
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = resolveClassicalShelfCardWidth(maxWidth)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(playlists.take(12), key = { it.id }) { playlist ->
                val name = remember(playlist.id, playlist.name, context) {
                    SystemLocalPlaylists.resolve(playlist.id, playlist.name, context)?.currentName ?: playlist.name
                }
                ClassicalShelfCard(
                    title = name,
                    subtitle = pluralStringResource(R.plurals.home_song_count_format, playlist.songs.size, playlist.songs.size),
                    coverUrl = rememberPlaylistDisplayCoverUrl(playlist),
                    offlineMode = offlineMode,
                    modifier = Modifier.width(cardWidth),
                    playlist = true,
                    onClick = { onOpen(playlist.id) }
                )
            }
        }
    }
}

@Composable
private fun ClassicalShelfCard(
    title: String,
    subtitle: String?,
    coverUrl: String?,
    offlineMode: Boolean,
    modifier: Modifier = Modifier,
    clickLabel: String? = null,
    playlist: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = fastScrollableImageRequest(context, coverUrl, sizePx = 384, offlineMode = offlineMode),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = if (playlist) Icons.AutoMirrored.Outlined.PlaylistPlay else Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
