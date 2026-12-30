package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowMetadata
import moe.ouom.neriplayer.ui.util.rememberPlaylistDisplayCoverUrl
import moe.ouom.neriplayer.ui.theme.MovShapes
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
    maxItems: Int = 4,
    onPlay: (SongItem) -> Unit
) {
    val resumeLabel = stringResource(R.string.mov_play_last_recording)
    val metadataLanguage by AppContainer.settingsRepo.classicalMetadataLanguageFlow
        .collectAsStateWithLifecycle(initialValue = ClassicalMetadataLanguage.ENGLISH)
    Column(Modifier.fillMaxWidth()) {
        recordings.take(maxItems).forEach { recording ->
            val rowText = rememberRecentRecordingRowText(recording, metadataLanguage)
            val colors = MaterialTheme.colorScheme
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MovShapes.Row)
                    .clickable(onClickLabel = resumeLabel, role = Role.Button) { onPlay(recording.song) }
                    .padding(8.dp)
                    .testTag("recent-play:${recording.key}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MovRecordingLeadingColumn(
                    cover = rememberSongDisplayCoverUrl(recording.song),
                    offlineMode = offlineMode,
                    durationMs = recording.song.durationMs,
                )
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
                        source = recording.source,
                    )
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
            .clip(MovShapes.CardArtwork)
            .clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MovShapes.CardArtwork)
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
