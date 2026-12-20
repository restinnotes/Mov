package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.listeningMeasure
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.core.classical.listening.withListeningOrigin
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.screen.SmartPlaylistEntityCover
import moe.ouom.neriplayer.ui.screen.tab.ClassicalSearchSongRow
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration

private enum class SaveState { READY, SAVING, SAVED, SKIPPED, FAILED }

private class SmartPlaylistSnapshot(
    val topic: HistoryTopic? = null,
    val heard: List<SongItem> = emptyList(),
    val other: List<SongItem> = emptyList(),
    val savingTracks: List<SongItem> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SmartPlaylistDetailScreen(
    topicKey: String,
    offlineMode: Boolean,
    onBack: () -> Unit,
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchMore: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val stats by AppContainer.playbackStatsRepo.statsFlow.collectAsStateWithLifecycle()
    val dailyStats by AppContainer.playbackStatsRepo.dailyStatsFlow.collectAsStateWithLifecycle()
    val repo = remember(app) { LocalPlaylistRepository.getInstance(app) }
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val initialized by repo.initializationReadyFlow.collectAsStateWithLifecycle()
    var retry by remember(topicKey) { mutableIntStateOf(0) }
    // Playback updates stats. Hold the opening snapshot to keep the queue order stable.
    // Retry and offline changes deliberately read a fresh snapshot.
    val evidenceGen by moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val loadInputs = remember(topicKey, offlineMode, retry, evidenceGen, stats.isEmpty(), dailyStats.isEmpty()) {
        stats to dailyStats
    }
    val resolver = remember { LocalListeningEvidence() }
    val detail by produceState(SmartPlaylistSnapshot(), topicKey, offlineMode, loadInputs, retry) {
        value = SmartPlaylistSnapshot()
        try {
            val (inputStats, inputDaily) = loadInputs
            val evidence = resolver.resolve(app, listeningSources(inputStats, inputDaily))
            val (topic, tracks) = withContext(Dispatchers.Default) {
                val measured = playbackStatsPanel(
                    inputStats, inputDaily, PlaybackStatsPeriod.ALL, System.currentTimeMillis()
                ).tracks
                val selected = historyTopics(measured.map { it.listeningMeasure() }, evidence, byCount = false)
                    .firstOrNull { it.key == topicKey }
                val sources = measured.associate {
                    it.identityKey to it.toPlaybackStatsSongItem().withListeningOrigin(it.identityKey)
                }
                selected to selected?.sourceKeys.orEmpty().mapNotNull { k -> sources[k]?.let { k to it } }
            }
            if (topic == null) {
                value = SmartPlaylistSnapshot(loading = false)
                return@produceState
            }
            val onlineHeard = if (offlineMode) emptyList() else tracks.map { it.second }
            value = SmartPlaylistSnapshot(topic, heard = onlineHeard, savingTracks = onlineHeard)
            try {
                val browse = browseHistoryLibrary(app, offlineMode, topic)
                val heard = if (offlineMode) tracks.mapNotNull { (k, _) -> browse.localHeard[k] } else onlineHeard
                val heardKeys = heard.mapTo(hashSetOf()) { it.stableKey() }
                value = SmartPlaylistSnapshot(
                    topic = topic,
                    heard = heard,
                    other = browse.other.filter { it.stableKey() !in heardKeys }.distinctBy { it.stableKey() },
                    savingTracks = heard,
                    loading = false,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                value = SmartPlaylistSnapshot(topic, heard = onlineHeard, savingTracks = onlineHeard, loading = false, failed = true)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            value = SmartPlaylistSnapshot(loading = false, failed = true)
        }
    }
    val topic = detail.topic
    val queue = remember(detail) { detail.heard + detail.other }
    var saveState by remember(topicKey) { mutableStateOf(SaveState.READY) }
    val scope = rememberCoroutineScope()
    val alreadySaved = topic?.let {
        val persisted = historyPlaylistName(it.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
        playlists.any { playlist -> playlist.name.trim().equals(persisted, ignoreCase = true) }
    } == true
    val displayedSaveState = if (alreadySaved && saveState == SaveState.READY) SaveState.SAVED else saveState

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("smart-playlist-detail"),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(topic?.name ?: stringResource(R.string.smart_pl_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { inset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inset),
            contentPadding = PaddingValues(bottom = 16.dp + miniPlayerHeight),
        ) {
            if (topic != null) item("header") {
                val coverSong = detail.heard.firstOrNull() ?: detail.other.firstOrNull()
                val cover = if (coverSong == null || offlineMode) null else rememberSongDisplayCoverUrl(coverSong)
                val category = when (topic.dimension) {
                    ListeningDimension.COMPOSER -> R.string.classical_stat_composer
                    ListeningDimension.PERFORMER -> R.string.classical_stat_performer
                    ListeningDimension.WORK -> R.string.classical_stat_work
                    ListeningDimension.RECORDING -> R.string.smart_pl_title
                }
                val totalDuration = remember(queue) { queue.sumOf { it.durationMs.coerceAtLeast(0L) } }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        SmartPlaylistEntityCover(topic, Modifier.size(96.dp), imageUrl = cover)
                        Column(Modifier.weight(1f)) {
                            Text(topic.displayLabel(), style = MaterialTheme.typography.headlineSmall)
                            Text(
                                stringResource(
                                    R.string.smart_detail_facts,
                                    stringResource(category), queue.size,
                                    if (totalDuration > 0) formatDuration(totalDuration) else "—"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = queue.isNotEmpty(),
                            onClick = { if (queue.isNotEmpty()) onSongClick(queue, 0) },
                            modifier = Modifier.testTag("smart-detail-play-all"),
                        ) { Text(stringResource(R.string.history_discovery_play_all)) }
                        OutlinedButton(
                            enabled = initialized && detail.savingTracks.isNotEmpty() &&
                                displayedSaveState in setOf(SaveState.READY, SaveState.FAILED),
                            modifier = Modifier.testTag("smart-detail-save"),
                            onClick = {
                                saveState = SaveState.SAVING
                                val request = HistorySaveRequest(topic.key, topic.playlistTitle(), detail.savingTracks)
                                scope.launch {
                                    try {
                                        val result = saveHistoryPlaylists(app, listOf(request))
                                        saveState = when (topic.key) {
                                            in result.saved -> SaveState.SAVED
                                            in result.skipped -> SaveState.SKIPPED
                                            else -> SaveState.FAILED
                                        }
                                    } catch (cancel: CancellationException) {
                                        saveState = SaveState.READY
                                        throw cancel
                                    } catch (_: Exception) {
                                        saveState = SaveState.FAILED
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(when (displayedSaveState) {
                                SaveState.READY -> R.string.history_discovery_save_playlist
                                SaveState.SAVING -> R.string.smart_detail_saving
                                SaveState.SAVED -> R.string.history_pl_saved
                                SaveState.SKIPPED -> R.string.history_pl_skipped
                                SaveState.FAILED -> R.string.smart_pl_retry
                            }))
                        }
                        TextButton(
                            enabled = !offlineMode,
                            onClick = { onSearchMore(topic.searchQuery()) },
                            modifier = Modifier.testTag("smart-detail-search"),
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.smart_detail_search))
                        }
                    }
                }
            }
            if (offlineMode) item("offline") {
                Text(stringResource(R.string.smart_detail_offline), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            if (detail.loading) item("loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            if (detail.failed || (!detail.loading && queue.isEmpty())) item("problem") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(stringResource(if (detail.failed) R.string.smart_pl_load_error else R.string.smart_detail_empty))
                    if (detail.failed) TextButton(onClick = { retry++ }) { Text(stringResource(R.string.smart_pl_retry)) }
                }
            }
            itemsIndexed(queue) { index, song ->
                if (index == 0 || (index == detail.heard.size && detail.heard.isNotEmpty())) {
                    Text(
                        stringResource(if (index < detail.heard.size) R.string.history_discovery_heard else R.string.history_discovery_library),
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ClassicalSearchSongRow(song, offlineMode, onClick = { onSongClick(queue, index) }, trailingContent = {})
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
        }
    }
}
