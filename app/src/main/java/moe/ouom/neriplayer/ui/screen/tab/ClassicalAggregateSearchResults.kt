package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateProviderState
import moe.ouom.neriplayer.ui.viewmodel.tab.AggregateSearchState
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreSearchResult

/** Provider sections stay independent: no cross-platform ranking or recording identification. */
@Composable
internal fun ClassicalAggregateSearchResults(
    aggregate: AggregateSearchState,
    state: LazyListState,
    onRequestPage: (ClassicalAggregateSource) -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onPlaySong: (SongItem) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    modifier: Modifier = Modifier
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
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 5.dp)
                        .semantics { heading() }
                )
            }
            aggregateProviderRows(
                key = source.name,
                state = provider,
                onRequestPage = { onRequestPage(source) },
                onSongTap = onSongTap,
                onPlaySong = onPlaySong,
                onYouTubeCreatorClick = onYouTubeCreatorClick
            )
        }
    }
}

private fun LazyListScope.aggregateProviderRows(
    key: String,
    state: AggregateProviderState,
    onRequestPage: () -> Unit,
    onSongTap: (SongItem, List<SongItem>, Int) -> Unit,
    onPlaySong: (SongItem) -> Unit,
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit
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
                ClassicalSearchSongRow(
                    song = song,
                    offlineMode = false,
                    onClick = { onSongTap(song, songs, songIndex) }
                ) {
                    HapticIconButton(onClick = { onPlaySong(song) }) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.search_result_play_keep_queue)
                        )
                    }
                }
            }
            is ExploreSearchResult.YouTubeCreator -> {
                ListItem(
                    headlineContent = { SearchResultTitle(text = item.creator.title) },
                    supportingContent = {
                        Text(item.creator.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    modifier = Modifier.clickable { onYouTubeCreatorClick(item.creator) }
                )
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
