package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.listeningMeasure
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.core.classical.listening.withListeningOrigin
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import moe.ouom.neriplayer.ui.component.classical.rememberRecommendationSwitch

internal data class ClassicalSmartPlaylistsData(
    val topics: List<HistoryTopic>?,
    val songs: Map<String, SongItem>,
    val evidence: Map<String, RecordingRecognition>?,
    val existingNames: Set<String>,
)

@Composable
internal fun rememberClassicalSmartPlaylistsData(offline: Boolean): ClassicalSmartPlaylistsData {
    val app = LocalContext.current.applicationContext
    val stats by AppContainer.playbackStatsRepo.statsFlow.collectAsStateWithLifecycle()
    val dailyStats by AppContainer.playbackStatsRepo.dailyStatsFlow.collectAsStateWithLifecycle()
    val playlists by remember(app) {
        LocalPlaylistRepository.getInstance(app).playlists
    }.collectAsStateWithLifecycle()
    val existingNames = remember(playlists) {
        playlists.mapTo(hashSetOf()) { it.name.trim().lowercase(Locale.ROOT) }
    }
    val demoBundle = remember(app) {
        if (MovDemoStub.enabled) MovDemoStub.statsBundle(app) else null
    }
    val effectiveStats = demoBundle?.tracks ?: stats
    val effectiveDailyStats = demoBundle?.daily ?: dailyStats
    val allTracks = remember(effectiveStats, effectiveDailyStats) {
        playbackStatsPanel(effectiveStats, effectiveDailyStats, PlaybackStatsPeriod.ALL, System.currentTimeMillis()).tracks
    }
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val resolver = remember { LocalListeningEvidence() }
    val sources = remember(effectiveStats, effectiveDailyStats) { listeningSources(effectiveStats, effectiveDailyStats) }
    val evidence by key(app, sources, evidenceGen, demoBundle) {
        produceState<Map<String, RecordingRecognition>?>(demoBundle?.evidence) {
            if (demoBundle?.evidence != null) {
                value = demoBundle.evidence
            } else {
                value = resolver.resolve(app, sources)
            }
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
            // Auto-sync is best-effort; never interrupt browsing.
        }
    }
    return ClassicalSmartPlaylistsData(
        topics = topics,
        songs = songs,
        evidence = evidence,
        existingNames = existingNames,
    )
}

@Composable
internal fun ClassicalExploreDiscoveryPanelContent(
    data: ClassicalSmartPlaylistsData,
    offline: Boolean,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenTopic: ((HistoryTopic) -> Unit)? = null,
    onMessage: (String) -> Unit = {},
) {
    val app = LocalContext.current.applicationContext
    ExploreDiscoveryContent(
        topics = data.topics,
        offline = offline,
        songs = data.songs,
        existingPlaylistNames = data.existingNames,
        contentPadding = contentPadding,
        browse = { topic -> browseHistoryLibrary(app, offline, topic) },
        save = { reqs ->
            val ev = data.evidence.orEmpty()
            val topicByKey = data.topics.orEmpty().associateBy { it.key }
            val expandedReqs = reqs.map { req ->
                val topic = topicByKey[req.key]
                if (topic != null) {
                    val pairs = topic.sourceKeys.mapNotNull { k -> data.songs[k]?.let { k to it } }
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
internal fun ClassicalHomeSmartPlaylistsPreview(
    data: ClassicalSmartPlaylistsData,
    maxItems: Int = 4,
    onOpenTopic: (HistoryTopic) -> Unit,
) {
    val topics = data.topics
    when {
        topics == null -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(R.string.smart_pl_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        topics.isEmpty() -> {
            Text(
                stringResource(R.string.history_pl_empty),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth()) {
                topics.take(maxItems).forEach { topic ->
                    val cover = remember(topic.sourceKeys, data.songs) {
                        topic.sourceKeys.firstNotNullOfOrNull { key ->
                            data.songs[key]?.let { song ->
                                sequenceOf(song.customCoverUrl, song.coverUrl, song.originalCoverUrl)
                                    .firstOrNull { !it.isNullOrBlank() }
                            }
                        }
                    }
                    val saved = remember(topic.key, data.existingNames) {
                        data.existingNames.isNotEmpty() && historyPlaylistNames(
                            topic.playlistTitle(),
                            LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH,
                        ).any { it.lowercase(Locale.ROOT) in data.existingNames }
                    }
                    val categoryLabel = stringResource(
                        when (topic.dimension) {
                            ListeningDimension.COMPOSER -> R.string.classical_stat_composer
                            ListeningDimension.PERFORMER -> R.string.classical_stat_performer
                            ListeningDimension.WORK -> R.string.classical_stat_work
                            ListeningDimension.RECORDING -> R.string.classical_stat_recording
                        }
                    )
                    val playsText = topic.plays.takeIf { it > 0L }?.let {
                        stringResource(R.string.classical_stat_plays, it)
                    }
                    val subtitle = listOfNotNull(
                        categoryLabel,
                        topic.composerName?.takeIf {
                            topic.dimension == ListeningDimension.WORK && it.isNotBlank()
                        },
                        playsText,
                        stringResource(R.string.collection_track_count_format, topic.sourceKeys.size),
                    ).joinToString(" · ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenTopic(topic) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SmartPlaylistEntityCover(
                            topic = topic,
                            modifier = Modifier.size(44.dp),
                            imageUrl = cover,
                        )
                        MovRecordingContent(
                            title = topic.name,
                            subtitle = subtitle,
                            titleLines = 2,
                        )
                        if (saved) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Filled.Bookmark,
                                contentDescription = stringResource(R.string.history_pl_saved),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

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
    val data = rememberClassicalSmartPlaylistsData(offline)
    ClassicalExploreDiscoveryPanelContent(
        data = data,
        offline = offline,
        contentPadding = contentPadding,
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
