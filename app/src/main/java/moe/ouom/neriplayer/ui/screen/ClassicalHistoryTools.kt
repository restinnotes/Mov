package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.listeningMeasure
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.core.classical.listening.withListeningOrigin
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.component.classical.rememberRecommendationSwitch

@Composable
internal fun ClassicalExploreDiscoveryPanel(
    offline: Boolean,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenTopic: ((HistoryTopic) -> Unit)? = null,
    onMessage: (String) -> Unit = {},
) {
    if (!ClassicalCatalog.enabled) return
    val app = LocalContext.current.applicationContext
    val stats by AppContainer.playbackStatsRepo.statsFlow.collectAsStateWithLifecycle()
    val dailyStats by AppContainer.playbackStatsRepo.dailyStatsFlow.collectAsStateWithLifecycle()
    val playlists by remember(app) {
        LocalPlaylistRepository.getInstance(app).playlists
    }.collectAsStateWithLifecycle()
    val existingNames = remember(playlists) {
        playlists.mapTo(hashSetOf()) { it.name.trim().lowercase(Locale.ROOT) }
    }
    val allTracks = remember(stats, dailyStats) {
        playbackStatsPanel(stats, dailyStats, PlaybackStatsPeriod.ALL, System.currentTimeMillis()).tracks
    }
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val resolver = remember { LocalListeningEvidence() }
    val sources = remember(stats, dailyStats) { listeningSources(stats, dailyStats) }
    val evidence by key(app, sources, evidenceGen) {
        produceState<Map<String, RecordingRecognition>?>(null) {
            value = resolver.resolve(app, sources)
        }
    }
    val sourceIds = remember(allTracks) { allTracks.mapTo(hashSetOf()) { it.identityKey } }
    val topics by key(sourceIds, evidence) {
        produceState<List<HistoryTopic>?>(null, allTracks) {
            val ev = evidence ?: return@produceState
            value = withContext(Dispatchers.Default) {
                historyTopics(allTracks.map { it.listeningMeasure() }, ev, byCount = true)
            }
        }
    }
    val songs = remember(allTracks) {
        allTracks.associate { s ->
            s.identityKey to s.toPlaybackStatsSongItem().withListeningOrigin(s.identityKey)
        }
    }
    LaunchedEffect(app, topics, songs, evidence, existingNames, offline) {
        val currentTopics = topics ?: return@LaunchedEffect
        val currentEvidence = evidence ?: return@LaunchedEffect
        if (existingNames.isEmpty()) return@LaunchedEffect
        try {
            syncAllSavedSmartPlaylists(app, currentTopics, songs, currentEvidence, offline)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Auto-sync is best-effort; never interrupt explore browsing.
        }
    }
    ExploreDiscoveryContent(
        topics = topics,
        offline = offline,
        songs = songs,
        existingPlaylistNames = existingNames,
        contentPadding = contentPadding,
        browse = { topic -> browseHistoryLibrary(app, offline, topic) },
        save = { reqs ->
            val ev = evidence.orEmpty()
            val topicByKey = topics.orEmpty().associateBy { it.key }
            val expandedReqs = reqs.map { req ->
                val topic = topicByKey[req.key]
                if (topic != null) {
                    val pairs = topic.sourceKeys.mapNotNull { k -> songs[k]?.let { k to it } }
                    val expanded = expandSmartPlaylistTracks(app, topic, pairs, ev, offline)
                        .map { it.song }
                        .ifEmpty { req.tracks }
                    req.copy(tracks = expanded)
                } else {
                    req
                }
            }
            saveHistoryPlaylists(app, expandedReqs)
        },
        unsave = { topic -> removeSavedSmartPlaylist(app, topic) },
        onSongClick = onSongClick,
        onSearchQuery = onSearchQuery,
        modifier = modifier,
        onOpenTopic = onOpenTopic,
        onMessage = onMessage,
    )
}

@Composable
internal fun ClassicalHistoryTools(
    tracks: List<TrackStat>, evidence: Map<String, RecordingRecognition>, loading: Boolean,
    byCount: Boolean, offline: Boolean, onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext
    val sourceIds = remember(tracks) { tracks.mapTo(hashSetOf()) { it.identityKey } }
    val topics by key(sourceIds, evidence, loading) {
        produceState<List<HistoryTopic>?>(null, tracks, byCount) {
            if (!loading) value = withContext(Dispatchers.Default) {
                historyTopics(tracks.map { it.listeningMeasure() }, evidence, byCount)
            }
        }
    }
    val songs = remember(tracks) { tracks.associate { s ->
        s.identityKey to s.toPlaybackStatsSongItem().withListeningOrigin(s.identityKey)
    } }
    HistoryToolsContent(topics, rememberRecommendationSwitch().enabled, offline, songs,
        browse = { topic -> browseHistoryLibrary(app, offline, topic) },
        save = { req -> saveHistoryPlaylists(app, req) },
        onSongClick = onSongClick,
        onSearchQuery = onSearchQuery)
}
