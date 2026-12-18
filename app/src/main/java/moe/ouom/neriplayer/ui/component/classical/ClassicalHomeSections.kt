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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.util.rememberPlaylistDisplayCoverUrl
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun ClassicalRecentShelf(
    recordings: List<ClassicalRecentPlayback>,
    offlineMode: Boolean,
    onPlay: (SongItem) -> Unit
) {
    val resumeLabel = stringResource(R.string.mov_play_last_recording)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = ((maxWidth - 32.dp) / 3).coerceIn(72.dp, 144.dp)
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recordings.take(12), key = { it.key }) { recording ->
                ClassicalShelfCard(
                    title = recording.title,
                    subtitle = recording.lastPartTitle,
                    coverUrl = rememberSongDisplayCoverUrl(recording.song),
                    offlineMode = offlineMode,
                    modifier = Modifier.width(cardWidth).testTag("recent-play:${recording.key}"),
                    source = recording.source,
                    clickLabel = resumeLabel,
                    onClick = { onPlay(recording.song) }
                )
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
                playlist = true,
                onClick = { onOpen(playlist.id) }
            )
        }
    }
}

@Composable
private fun ClassicalShelfCard(
    title: String,
    subtitle: String?,
    coverUrl: String?,
    offlineMode: Boolean,
    modifier: Modifier = Modifier.width(111.dp),
    source: MovRecordingSource? = null,
    clickLabel: String? = null,
    playlist: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playlist) Icons.AutoMirrored.Outlined.PlaylistPlay else Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = fastScrollableImageRequest(context, coverUrl, sizePx = 384, offlineMode = offlineMode),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (source != null) MovSourceMark(source)
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}
