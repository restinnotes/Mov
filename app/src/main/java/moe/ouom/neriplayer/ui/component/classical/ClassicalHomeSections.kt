package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.util.rememberPlaylistDisplayCoverUrl
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl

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
                Column(
                    Modifier.width(cardWidth).clip(RoundedCornerShape(8.dp))
                        .testTag("recent-play:${recording.key}")
                        .clickable(onClickLabel = resumeLabel, role = Role.Button) { onPlay(recording.song) },
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MovSquareCover(rememberSongDisplayCoverUrl(recording.song), offlineMode,
                        Modifier.fillMaxWidth().aspectRatio(1f))
                    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        MovSourceMark(recording.source)
                        MovItemTitle(recording.title, maxLines = 2, modifier = Modifier.weight(1f))
                    }
                    recording.lastPartTitle?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(playlists.take(12), key = { it.id }) { playlist ->
            val name = remember(playlist.id, playlist.name, context) {
                SystemLocalPlaylists.resolve(playlist.id, playlist.name, context)?.currentName ?: playlist.name
            }
            Column(Modifier.width(111.dp).clip(RoundedCornerShape(8.dp))
                .clickable { onOpen(playlist.id) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MovSquareCover(rememberPlaylistDisplayCoverUrl(playlist), offlineMode,
                    Modifier.fillMaxWidth().aspectRatio(1f))
                MovItemTitle(name, maxLines = 2)
                Text(pluralStringResource(R.plurals.home_song_count_format, playlist.songs.size, playlist.songs.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1)
            }
        }
    }
}
