package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.screen.isNeteaseArtistNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.isNeteaseAlbumNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.neteaseAlbumDisplayName
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateProviderState
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateSearchState
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreSearchResult
import moe.ouom.neriplayer.ui.viewmodel.tab.RankedAggregateItem
import moe.ouom.neriplayer.ui.viewmodel.tab.UnifiedAggregateResults
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator
import moe.ouom.neriplayer.util.platform.YouTubeExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference

/**
 * Aggregate search results: unified cross-platform ranked list by default,
 * with a toggle to restore per-platform grouping, collapsible restricted items,
 * quiet network-cooldown retry banner, and "查看分 P".
 */
@Composable
internal fun ClassicalAggregateSearchResults(
    aggregate: AggregateSearchState,
    unified: UnifiedAggregateResults,
    state: LazyListState,
    onRequestPage: (ClassicalAggregateSource) -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onPlaySong: (SongItem) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onViewNeteaseAlbum: ((SongItem) -> Unit)? = null,
    onViewNeteaseArtist: ((SongItem) -> Unit)? = null,
    onViewQqArtist: ((SongItem) -> Unit)? = null,
    onToggleUnifiedMode: ((Boolean) -> Unit)? = null,
    onRetryCooldownSource: ((ClassicalAggregateSource) -> Unit)? = null,
    onNext: (SongItem) -> Unit,
    onQueueEnd: (SongItem) -> Unit,
    onOpenBiliParts: ((SongItem, String) -> Unit)? = null,
    onCollectToPlaylist: ((SongItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onToggleSelect: (SongItem) -> Unit = {},
    onLongPressSong: (SongItem) -> Unit = {},
) {
    val bottom = exploreSearchResultsBottomPadding(LocalMiniPlayerHeight.current)
    var showRestricted by remember(aggregate.keyword) { mutableStateOf(false) }
    val anyLoading = aggregate.providers.values.any { it.loading }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(bottom = bottom)
    ) {
        if (onToggleUnifiedMode != null) {
            item(key = "aggregate:layout-toggle") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = aggregate.unifiedMode,
                        onClick = { onToggleUnifiedMode(true) },
                        label = { Text(stringResource(R.string.mov_search_sort_unified)) },
                        shape = MovShapes.Pill,
                    )
                    FilterChip(
                        selected = !aggregate.unifiedMode,
                        onClick = { onToggleUnifiedMode(false) },
                        label = { Text(stringResource(R.string.mov_search_sort_grouped)) },
                        shape = MovShapes.Pill,
                    )
                }
            }
        }
        if (aggregate.cooldownSources.isNotEmpty()) {
            item(key = "aggregate:cooldown") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (src in aggregate.cooldownSources) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.mov_search_source_unavailable, classicalAggregateSourceLabel(src)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (onRetryCooldownSource != null) {
                                HapticTextButton(onClick = { onRetryCooldownSource(src) }) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (aggregate.unifiedMode) {
            val songs = unified.items.mapNotNull { (it.result as? ExploreSearchResult.Song)?.song }
            val songIndices = songs.mapIndexed { idx, s -> s.stableKey() to idx }.toMap()
            itemsIndexed(
                items = unified.items,
                key = { _, entry -> "u:${entry.result.stableKey}" },
            ) { index, entry ->
                rankedAggregateRow(
                    entry = entry,
                    songs = songs,
                    songIndex = (entry.result as? ExploreSearchResult.Song)?.song?.let { songIndices[it.stableKey()] } ?: index,
                    query = aggregate.keyword,
                    onSongTap = onSongTap,
                    onPlaySong = onPlaySong,
                    onYouTubeCreatorClick = onYouTubeCreatorClick,
                    onViewNeteaseAlbum = onViewNeteaseAlbum,
                    onViewNeteaseArtist = onViewNeteaseArtist,
                    onViewQqArtist = onViewQqArtist,
                    onNext = onNext,
                    onQueueEnd = onQueueEnd,
                    onOpenBiliParts = onOpenBiliParts,
                    onCollectToPlaylist = onCollectToPlaylist,
                    selectionMode = selectionMode,
                    selectedKeys = selectedKeys,
                    onToggleSelect = onToggleSelect,
                    onLongPressSong = onLongPressSong,
                )
            }
            if (unified.restricted.isNotEmpty()) {
                item(key = "aggregate:restricted-toggle") {
                    Surface(
                        onClick = { showRestricted = !showRestricted },
                        shape = MovShapes.Row,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.mov_search_restricted_more, unified.restricted.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = if (showRestricted) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (showRestricted) {
                    val resSongs = unified.restricted.mapNotNull { (it.result as? ExploreSearchResult.Song)?.song }
                    val resIndices = resSongs.mapIndexed { idx, s -> s.stableKey() to idx }.toMap()
                    itemsIndexed(
                        items = unified.restricted,
                        key = { _, entry -> "r:${entry.result.stableKey}" },
                    ) { index, entry ->
                        rankedAggregateRow(
                            entry = entry,
                            songs = resSongs,
                            songIndex = (entry.result as? ExploreSearchResult.Song)?.song?.let { resIndices[it.stableKey()] } ?: index,
                            query = aggregate.keyword,
                            onSongTap = onSongTap,
                            onPlaySong = onPlaySong,
                            onYouTubeCreatorClick = onYouTubeCreatorClick,
                            onViewNeteaseAlbum = onViewNeteaseAlbum,
                            onViewNeteaseArtist = onViewNeteaseArtist,
                            onViewQqArtist = onViewQqArtist,
                            onNext = onNext,
                            onQueueEnd = onQueueEnd,
                            onOpenBiliParts = onOpenBiliParts,
                            onCollectToPlaylist = onCollectToPlaylist,
                            selectionMode = selectionMode,
                            selectedKeys = selectedKeys,
                            onToggleSelect = onToggleSelect,
                            onLongPressSong = onLongPressSong,
                        )
                    }
                }
            }
            if (anyLoading) {
                item(key = "aggregate:loading") {
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    }
                }
            } else if (unified.items.isEmpty() && unified.restricted.isEmpty()) {
                item(key = "aggregate:empty") {
                    Text(
                        text = stringResource(R.string.search_no_result),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        } else {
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
                    entitlements = aggregate.entitlements,
                    query = aggregate.keyword,
                    onRequestPage = { onRequestPage(source) },
                    onSongTap = onSongTap,
                    onYouTubeCreatorClick = onYouTubeCreatorClick,
                    onViewNeteaseAlbum = onViewNeteaseAlbum,
                    onViewNeteaseArtist = onViewNeteaseArtist,
                    onViewQqArtist = onViewQqArtist,
                    onNext = onNext,
                    onQueueEnd = onQueueEnd,
                    onOpenBiliParts = onOpenBiliParts,
                    onCollectToPlaylist = onCollectToPlaylist,
                    selectionMode = selectionMode,
                    selectedKeys = selectedKeys,
                    onToggleSelect = onToggleSelect,
                    onLongPressSong = onLongPressSong,
                )
            }
        }
    }
}

@Composable
private fun rankedAggregateRow(
    entry: RankedAggregateItem,
    songs: List<SongItem>,
    songIndex: Int,
    query: String,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onPlaySong: (SongItem) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onViewNeteaseAlbum: ((SongItem) -> Unit)?,
    onViewNeteaseArtist: ((SongItem) -> Unit)?,
    onViewQqArtist: ((SongItem) -> Unit)?,
    onNext: (SongItem) -> Unit,
    onQueueEnd: (SongItem) -> Unit,
    onOpenBiliParts: ((SongItem, String) -> Unit)?,
    onCollectToPlaylist: ((SongItem) -> Unit)?,
    selectionMode: Boolean,
    selectedKeys: Set<String>,
    onToggleSelect: (SongItem) -> Unit,
    onLongPressSong: (SongItem) -> Unit,
) {
    when (val item = entry.result) {
        is ExploreSearchResult.Song -> {
            val song = item.song
            val songKey = song.stableKey()
            val canAlbum = onViewNeteaseAlbum != null && isNeteaseAlbumNavigationSource(song)
            val canArtist = onViewNeteaseArtist != null && isNeteaseArtistNavigationSource(song)
            val canQqArtist = onViewQqArtist != null && song.channelId == "qq" && !song.audioId.isNullOrBlank()
            val biliTarget = remember(song) { BiliExternalTarget.fromSong(song) }
            val youtubeTarget = remember(song) { YouTubeExternalTarget.fromSong(song) }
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
                    if (!selectionMode) {
                        aggregateRowMenu(
                            song = song,
                            query = query,
                            canAlbum = canAlbum,
                            canArtist = canArtist,
                            canQqArtist = canQqArtist,
                            biliTarget = biliTarget,
                            youtubeTarget = youtubeTarget,
                            onViewNeteaseAlbum = onViewNeteaseAlbum,
                            onViewNeteaseArtist = onViewNeteaseArtist,
                            onViewQqArtist = onViewQqArtist,
                            onNext = onNext,
                            onQueueEnd = onQueueEnd,
                            onOpenBiliParts = onOpenBiliParts,
                            onCollectToPlaylist = onCollectToPlaylist,
                        )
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

@Composable
private fun aggregateRowMenu(
    song: SongItem,
    query: String,
    canAlbum: Boolean,
    canArtist: Boolean,
    canQqArtist: Boolean,
    biliTarget: BiliExternalTarget?,
    youtubeTarget: YouTubeExternalTarget?,
    onViewNeteaseAlbum: ((SongItem) -> Unit)?,
    onViewNeteaseArtist: ((SongItem) -> Unit)?,
    onViewQqArtist: ((SongItem) -> Unit)?,
    onNext: (SongItem) -> Unit,
    onQueueEnd: (SongItem) -> Unit,
    onOpenBiliParts: ((SongItem, String) -> Unit)?,
    onCollectToPlaylist: ((SongItem) -> Unit)?,
) {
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
            DropdownMenuItem(
                text = { Text(stringResource(R.string.local_playlist_play_next)) },
                onClick = { showMenu = false; onNext(song) }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.search_result_add_to_current_queue)) },
                onClick = { showMenu = false; onQueueEnd(song) }
            )
            if (onCollectToPlaylist != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.classical_collect_to)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null) },
                    onClick = {
                        context.performHapticFeedback()
                        showMenu = false
                        onCollectToPlaylist(song)
                    }
                )
            }
            if (biliTarget != null && onOpenBiliParts != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.mov_search_view_parts)) },
                    leadingIcon = { Icon(Icons.Outlined.ListAlt, null) },
                    onClick = {
                        context.performHapticFeedback()
                        showMenu = false
                        onOpenBiliParts(song, query)
                    }
                )
            }
            if (canAlbum && onViewNeteaseAlbum != null) {
                val albumName = neteaseAlbumDisplayName(song)
                DropdownMenuItem(
                    text = {
                        Text(
                            if (albumName.isNotBlank()) stringResource(R.string.music_view_album, albumName)
                            else stringResource(R.string.music_view_album_generic)
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.LibraryMusic, null) },
                    onClick = {
                        context.performHapticFeedback()
                        showMenu = false
                        onViewNeteaseAlbum(song)
                    }
                )
            }
            if (canArtist && onViewNeteaseArtist != null) {
                val artistName = song.displayArtist().trim()
                DropdownMenuItem(
                    text = {
                        Text(
                            if (artistName.isNotBlank()) stringResource(R.string.music_view_artist, artistName)
                            else stringResource(R.string.music_view_artist_generic)
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Person, null) },
                    onClick = {
                        context.performHapticFeedback()
                        showMenu = false
                        onViewNeteaseArtist(song)
                    }
                )
            }
            if (canQqArtist && onViewQqArtist != null) {
                val artistName = song.displayArtist().trim()
                DropdownMenuItem(
                    text = {
                        Text(
                            if (artistName.isNotBlank()) "${stringResource(R.string.qq_view_artist)} · $artistName"
                            else stringResource(R.string.qq_view_artist)
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Person, null) },
                    onClick = {
                        context.performHapticFeedback()
                        showMenu = false
                        onViewQqArtist(song)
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
                        BiliExternalNavigator.open(context = context, target = biliTarget, preference = biliExternalApp)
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
                        YouTubeExternalNavigator.open(context = context, target = youtubeTarget)
                    }
                )
            }
        }
    }
}

private fun LazyListScope.aggregateProviderRows(
    key: String,
    state: AggregateProviderState,
    entitlements: moe.ouom.neriplayer.ui.viewmodel.tab.SearchEntitlements,
    query: String,
    onRequestPage: () -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onViewNeteaseAlbum: ((SongItem) -> Unit)?,
    onViewNeteaseArtist: ((SongItem) -> Unit)?,
    onViewQqArtist: ((SongItem) -> Unit)?,
    onNext: (SongItem) -> Unit,
    onQueueEnd: (SongItem) -> Unit,
    onOpenBiliParts: ((SongItem, String) -> Unit)?,
    onCollectToPlaylist: ((SongItem) -> Unit)?,
    selectionMode: Boolean,
    selectedKeys: Set<String>,
    onToggleSelect: (SongItem) -> Unit,
    onLongPressSong: (SongItem) -> Unit,
) {
    val orderedItems = moe.ouom.neriplayer.ui.viewmodel.tab.sortExploreResultsByPlayability(state.items, entitlements)
    val songs = orderedItems.mapNotNull { (it as? ExploreSearchResult.Song)?.song }
    val songIndices = songs.mapIndexed { index, song -> song.stableKey() to index }.toMap()
    itemsIndexed(
        items = orderedItems,
        key = { _, item -> "$key:${item.stableKey}" }
    ) { index, item ->
        when (item) {
            is ExploreSearchResult.Song -> {
                val song = item.song
                val songIndex = songIndices[song.stableKey()] ?: index
                val songKey = song.stableKey()
                val canAlbum = onViewNeteaseAlbum != null && isNeteaseAlbumNavigationSource(song)
                val canArtist = onViewNeteaseArtist != null && isNeteaseArtistNavigationSource(song)
                val canQqArtist = onViewQqArtist != null && song.channelId == "qq" && !song.audioId.isNullOrBlank()
                val biliTarget = remember(song) { BiliExternalTarget.fromSong(song) }
                val youtubeTarget = remember(song) { YouTubeExternalTarget.fromSong(song) }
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
                        if (!selectionMode) {
                            aggregateRowMenu(
                                song = song,
                                query = query,
                                canAlbum = canAlbum,
                                canArtist = canArtist,
                                canQqArtist = canQqArtist,
                                biliTarget = biliTarget,
                                youtubeTarget = youtubeTarget,
                                onViewNeteaseAlbum = onViewNeteaseAlbum,
                                onViewNeteaseArtist = onViewNeteaseArtist,
                                onViewQqArtist = onViewQqArtist,
                                onNext = onNext,
                                onQueueEnd = onQueueEnd,
                                onOpenBiliParts = onOpenBiliParts,
                                onCollectToPlaylist = onCollectToPlaylist,
                            )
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
