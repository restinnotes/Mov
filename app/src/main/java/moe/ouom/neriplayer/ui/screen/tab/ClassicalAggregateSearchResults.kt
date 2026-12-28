package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.isNeteaseArtistNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.isNeteaseAlbumNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.neteaseAlbumDisplayName
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateProviderState
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateSearchState
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreSearchResult
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator
import moe.ouom.neriplayer.util.platform.YouTubeExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference

/** Provider sections stay independent: no cross-platform ranking or recording identification. */
@Composable
internal fun ClassicalAggregateSearchResults(
    aggregate: AggregateSearchState,
    state: LazyListState,
    onRequestPage: (ClassicalAggregateSource) -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onPlaySong: (SongItem) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onViewNeteaseAlbum: ((SongItem) -> Unit)? = null,
    onViewNeteaseArtist: ((SongItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onToggleSelect: (SongItem) -> Unit = {},
    onLongPressSong: (SongItem) -> Unit = {},
) {
    val bottom = exploreSearchResultsBottomPadding(LocalMiniPlayerHeight.current)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(bottom = bottom)
    ) {
        for (source in ClassicalAggregateSource.entries) {
            val provider = aggregate.providers[source] ?: continue
            item(key = "aggregate-header:${source.name}") {
                Text(
                    text = classicalAggregateSourceLabel(source),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
                        .semantics { heading() }
                )
            }
            aggregateProviderRows(
                key = source.name,
                state = provider,
                onRequestPage = { onRequestPage(source) },
                onSongTap = onSongTap,
                onYouTubeCreatorClick = onYouTubeCreatorClick,
                onViewNeteaseAlbum = onViewNeteaseAlbum,
                onViewNeteaseArtist = onViewNeteaseArtist,
                selectionMode = selectionMode,
                selectedKeys = selectedKeys,
                onToggleSelect = onToggleSelect,
                onLongPressSong = onLongPressSong,
            )
        }
    }
}

private fun LazyListScope.aggregateProviderRows(
    key: String,
    state: AggregateProviderState,
    onRequestPage: () -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onViewNeteaseAlbum: ((SongItem) -> Unit)?,
    onViewNeteaseArtist: ((SongItem) -> Unit)?,
    selectionMode: Boolean,
    selectedKeys: Set<String>,
    onToggleSelect: (SongItem) -> Unit,
    onLongPressSong: (SongItem) -> Unit,
) {
    val songs = state.items.mapNotNull { (it as? ExploreSearchResult.Song)?.song }
    val songIndices = songs.mapIndexed { index, song -> song.stableKey() to index }.toMap()
    itemsIndexed(
        items = state.items,
        key = { _, item -> "$key:${item.stableKey}" }
    ) { index, item ->
        when (item) {
            is ExploreSearchResult.Song -> {
                val song = item.song
                val songIndex = songIndices[song.stableKey()] ?: index
                val songKey = song.stableKey()
                val canAlbum = onViewNeteaseAlbum != null && isNeteaseAlbumNavigationSource(song)
                val canArtist = onViewNeteaseArtist != null && isNeteaseArtistNavigationSource(song)
                val biliTarget = remember(song) { BiliExternalTarget.fromSong(song) }
                val youtubeTarget = remember(song) { YouTubeExternalTarget.fromSong(song) }
                val hasRowActions = canAlbum || canArtist || biliTarget != null || youtubeTarget != null
                ClassicalSearchSongRow(
                    song = song,
                    offlineMode = false,
                    selectionMode = selectionMode,
                    selected = selectionMode && songKey in selectedKeys,
                    onClick = {
                        if (selectionMode) onToggleSelect(song)
                        else onSongTap(song, songs, songIndex)
                    },
                    onLongClick = { onLongPressSong(song) },
                    trailingContent = {
                        if (!selectionMode && hasRowActions) {
                            val context = LocalContext.current
                            var showMenu by remember { mutableStateOf(false) }
                            Box {
                                HapticIconButton(onClick = { showMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = stringResource(R.string.cd_more_actions),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false }
                                ) {
                                    if (canAlbum) {
                                        val albumName = neteaseAlbumDisplayName(song)
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (albumName.isNotBlank()) {
                                                        stringResource(R.string.music_view_album, albumName)
                                                    } else {
                                                        stringResource(R.string.music_view_album_generic)
                                                    }
                                                )
                                            },
                                            leadingIcon = { Icon(Icons.Outlined.LibraryMusic, null) },
                                            onClick = {
                                                context.performHapticFeedback()
                                                showMenu = false
                                                onViewNeteaseAlbum.invoke(song)
                                            }
                                        )
                                    }
                                    if (canArtist) {
                                        val artistName = song.displayArtist().trim()
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (artistName.isNotBlank()) {
                                                        stringResource(R.string.music_view_artist, artistName)
                                                    } else {
                                                        stringResource(R.string.music_view_artist_generic)
                                                    }
                                                )
                                            },
                                            leadingIcon = { Icon(Icons.Outlined.Person, null) },
                                            onClick = {
                                                context.performHapticFeedback()
                                                showMenu = false
                                                onViewNeteaseArtist.invoke(song)
                                            }
                                        )
                                    }
                                    if (biliTarget != null) {
                                        val biliExternalApp = rememberBiliExternalAppPreference()
                                        DropdownMenuItem(
                                            text = { Text(biliOpenActionLabel(biliExternalApp)) },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                            onClick = {
                                                context.performHapticFeedback()
                                                showMenu = false
                                                BiliExternalNavigator.open(
                                                    context = context,
                                                    target = biliTarget,
                                                    preference = biliExternalApp
                                                )
                                            }
                                        )
                                    }
                                    if (youtubeTarget != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.youtube_open_in_youtube)) },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                            onClick = {
                                                context.performHapticFeedback()
                                                showMenu = false
                                                YouTubeExternalNavigator.open(
                                                    context = context,
                                                    target = youtubeTarget
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
            is ExploreSearchResult.YouTubeCreator -> {
                YouTubeCreatorSearchRow(item.creator, offlineMode = false) { onYouTubeCreatorClick(item.creator) }
            }
            else -> Unit
        }
    }
    when {
        state.loading -> item(key = "$key:loading") {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            }
        }
        state.error != null -> item(key = "$key:error") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(text = state.error, color = MaterialTheme.colorScheme.error)
                HapticTextButton(onClick = onRequestPage) { Text(stringResource(R.string.action_retry)) }
            }
        }
        state.hasMore -> item(key = "$key:more") {
            HapticTextButton(onClick = onRequestPage, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.explore_classical_load_more))
            }
        }
        state.items.isEmpty() -> item(key = "$key:empty") {
            Text(
                text = stringResource(R.string.search_no_result),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
