package moe.ouom.neriplayer.ui.screen.playlist

import moe.ouom.neriplayer.core.player.PlayerManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.ui.screen.titleWithWorkNumber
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
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.classical.rememberClassicalDisplay
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.feedback.NeriSnackbarHost
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.util.format.formatDuration
import java.util.Locale

private enum class SaveState { READY, SAVING, SAVED, SKIPPED, FAILED }

private data class SmartSubmissionParts(
    val pages: Map<Pair<String, Long>, Int> = emptyMap(),
    val sizes: Map<String, Int> = emptyMap(),
    val uploaders: Map<String, String> = emptyMap(),
)

private fun SmartPlaylistTrackEntry?.smartDisplaySubmission(): String? = this?.let { entry ->
    entry.song.biliBvidOrNull()?.let { "bilibili:$it" } ?: entry.submissionId
}

/** A work name can title a whole submission only when it applies to every part. */
internal fun smartComposerHeaderEntries(entries: List<SmartPlaylistTrackEntry>): List<SmartPlaylistTrackEntry> {
    val headers = entries.toMutableList()
    var start = 0
    while (start < entries.size) {
        val first = entries[start]
        val submission = first.smartDisplaySubmission()
        var end = start + 1
        var mixedWorks = false
        while (submission != null && end < entries.size && entries[end].smartDisplaySubmission() == submission) {
            if (entries[end].groupLabel != first.groupLabel) mixedWorks = true
            end++
        }
        if (mixedWorks) {
            for (index in start until end) headers[index] = entries[index].copy(groupLabel = null)
        }
        start = end
    }
    return headers
}

private class SmartPlaylistSnapshot(
    val topic: HistoryTopic? = null,
    val heard: List<SmartPlaylistTrackEntry> = emptyList(),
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
    val composeResources = LocalResources.current
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val snackbarHostState = remember { SnackbarHostState() }
    val stats by AppContainer.playbackStatsRepo.statsFlow.collectAsStateWithLifecycle()
    val dailyStats by AppContainer.playbackStatsRepo.dailyStatsFlow.collectAsStateWithLifecycle()
    val repo = remember(app) { LocalPlaylistRepository.getInstance(app) }
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val initialized by repo.initializationReadyFlow.collectAsStateWithLifecycle()
    var retry by remember(topicKey) { mutableIntStateOf(0) }
    // Playback updates stats. Hold the opening snapshot to keep the queue order stable.
    // Retry and offline changes deliberately read a fresh snapshot.
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val demoBundle = remember(app) {
        if (MovDemoStub.enabled) MovDemoStub.statsBundle(app) else null
    }
    val loadInputs = remember(topicKey, offlineMode, retry, evidenceGen, stats.isEmpty(), dailyStats.isEmpty(), demoBundle) {
        if (demoBundle != null) demoBundle.tracks to demoBundle.daily else stats to dailyStats
    }
    val resolver = remember { LocalListeningEvidence() }
    val detail by produceState(SmartPlaylistSnapshot(), topicKey, offlineMode, loadInputs, retry) {
        value = SmartPlaylistSnapshot()
        try {
            val (inputStats, inputDaily) = loadInputs
            val evidence = demoBundle?.evidence ?: resolver.resolve(app, listeningSources(inputStats, inputDaily))
            val (topic, tracks) = withContext(Dispatchers.Default) {
                val measured = playbackStatsPanel(
                    inputStats, inputDaily, PlaybackStatsPeriod.ALL, System.currentTimeMillis()
                ).tracks
                val selected = historyTopics(measured.map { it.listeningMeasure() }, evidence, byCount = true)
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
            val expandedOnline = if (offlineMode) emptyList() else {
                expandSmartPlaylistTracks(app, topic, tracks, evidence, offline = false)
            }
            val onlineSaving = expandedOnline.map { it.song }
            value = SmartPlaylistSnapshot(topic, heard = expandedOnline, savingTracks = onlineSaving)
            try {
                val browse = browseHistoryLibrary(app, offlineMode, topic)
                val heardEntries = if (offlineMode) {
                    val localPairs = tracks.mapNotNull { (k, _) -> browse.localHeard[k]?.let { k to it } }
                    expandSmartPlaylistTracks(app, topic, localPairs, evidence, offline = true)
                } else {
                    expandedOnline
                }
                val heardKeys = heardEntries.mapTo(hashSetOf()) { it.song.stableKey() }
                value = SmartPlaylistSnapshot(
                    topic = topic,
                    heard = heardEntries,
                    other = browse.other.filter { it.stableKey() !in heardKeys }.distinctBy { it.stableKey() },
                    savingTracks = heardEntries.map { it.song },
                    loading = false,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                value = SmartPlaylistSnapshot(topic, heard = expandedOnline, savingTracks = onlineSaving, loading = false, failed = true)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            value = SmartPlaylistSnapshot(loading = false, failed = true)
        }
    }
    val topic = detail.topic
    val title = topic?.displayLabel()?.takeIf { it.isNotBlank() } ?: stringResource(R.string.smart_pl_title)
    val listState = rememberLazyListState()
    val showCompactTitle by remember(listState, topic != null) {
        derivedStateOf { topic == null || listState.firstVisibleItemIndex > 0 }
    }
    val heardSongs = remember(detail) { detail.heard.map { it.song } }
    val queue = remember(detail) { heardSongs + detail.other }
    // Resolve real P numbers once per submission from the existing on-device cache.
    // CID and P are separate identifiers; an absent cache entry stays unnumbered.
    val submissionParts by produceState(SmartSubmissionParts(), app, queue) {
        val groupIds = queue.mapNotNull { song ->
            song.biliBvidOrNull()?.takeIf { song.biliCidOrNull() != null }
        }.distinct()
        val parts = mutableMapOf<Pair<String, Long>, Int>()
        val sizes = mutableMapOf<String, Int>()
        val uploaders = mutableMapOf<String, String>()
        for (bvid in groupIds) {
            val cached = ClassicalCatalog.readCachedBiliSubmission(app, "bilibili:$bvid") ?: continue
            val pages = cached.pages
            if (pages.isNotEmpty()) sizes[bvid] = pages.size
            cached.uploader.trim().takeIf { it.isNotBlank() }?.let { uploaders[bvid] = it }
            if (pages.size > 1) pages.forEach { page ->
                if (page.page > 0 && page.cid > 0) parts[bvid to page.cid] = page.page
            }
        }
        value = SmartSubmissionParts(parts, sizes, uploaders)
    }
    val trackDisplays = remember(queue, submissionParts) {
        queue.map { song ->
            val rawTitle = smartPlaylistTrackTitle(song.displayName(), song.biliVideoTitleOrNull(), song.customName)
            val display = smartTrackDisplay(rawTitle)
            val bvid = song.biliBvidOrNull()
            val cid = song.biliCidOrNull()
            val part = if (bvid != null && cid != null) submissionParts.pages[bvid to cid] else null
            display.copy(explicitPart = part ?: display.explicitPart)
        }
    }
    val versionRows = remember(queue, trackDisplays, detail.heard, topic) {
        smartVersionRows(queue.mapIndexed { index, song ->
            // Manual titles and generic parent-title fallbacks are not evidence for comparison.
            val displayName = song.displayName()
            if (!song.customName.isNullOrBlank() ||
                displayName != smartPlaylistTrackTitle(displayName, song.biliVideoTitleOrNull(), null)
            ) {
                null
            } else {
                val entry = detail.heard.getOrNull(index)
                val topicScope = topic?.takeIf {
                    it.dimension == ListeningDimension.COMPOSER || it.dimension == ListeningDimension.WORK
                }?.key
                SmartVersionCandidate(
                    display = trackDisplays[index],
                    submission = song.biliBvidOrNull() ?: entry?.submissionId,
                    workScope = entry?.groupLabel?.let { "group:$it" } ?: topicScope,
                    section = if (entry != null) 0 else 1,
                )
            }
        })
    }
    // Keep the original work labels for version comparisons above.
    val headerEntries = remember(detail.heard, topic?.dimension) {
        if (topic?.dimension == ListeningDimension.COMPOSER) smartComposerHeaderEntries(detail.heard)
        else detail.heard
    }
    val hasNamedGroup = remember(headerEntries) { headerEntries.any { !it.groupLabel.isNullOrBlank() } }
    var saveState by remember(topicKey) { mutableStateOf(SaveState.READY) }
    var showRemoveDialog by remember(topicKey) { mutableStateOf(false) }
    var removing by remember(topicKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val savedPlaylist = topic?.let {
        val names = historyPlaylistNames(it.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
            .mapTo(hashSetOf()) { name -> name.trim().lowercase(Locale.ROOT) }
        playlists.firstOrNull { playlist -> playlist.name.trim().lowercase(Locale.ROOT) in names }
    }
    val alreadySaved = savedPlaylist != null
    val metadataLanguage by AppContainer.settingsRepo.classicalMetadataLanguageFlow
        .collectAsStateWithLifecycle(initialValue = ClassicalMetadataLanguage.ENGLISH)
    LaunchedEffect(app, topic?.key, savedPlaylist?.id, detail.savingTracks, detail.loading) {
        val currentTopic = topic ?: return@LaunchedEffect
        if (!alreadySaved || detail.loading || detail.savingTracks.isEmpty()) return@LaunchedEffect
        try {
            syncSavedSmartPlaylist(app, currentTopic, detail.savingTracks)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Keep screen responsive if background playlist sync fails.
        }
    }
    val displayedSaveState = when {
        saveState == SaveState.SAVING -> SaveState.SAVING
        alreadySaved -> SaveState.SAVED
        else -> saveState
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("smart-playlist-detail"),
        containerColor = Color.Transparent,
        snackbarHost = {
            NeriSnackbarHost(
                hostState = snackbarHostState,
                bottomPadding = miniPlayerHeight
            )
        },
        topBar = {
            TopAppBar(
                title = {
                    if (showCompactTitle) {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                },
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
            state = listState,
            modifier = Modifier.fillMaxSize().padding(inset),
            contentPadding = PaddingValues(bottom = 16.dp + miniPlayerHeight),
        ) {
            if (topic != null) item("header") {
                val category = when (topic.dimension) {
                    ListeningDimension.COMPOSER -> R.string.classical_stat_composer
                    ListeningDimension.PERFORMER -> R.string.classical_stat_performer
                    ListeningDimension.WORK -> R.string.classical_stat_work
                    ListeningDimension.RECORDING -> R.string.smart_pl_title
                }
                val totalDuration = remember(queue) { queue.sumOf { it.durationMs.coerceAtLeast(0L) } }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.smart_detail_facts,
                            stringResource(category), queue.size,
                            if (totalDuration > 0) formatDuration(totalDuration) else "—"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = queue.isNotEmpty(),
                            onClick = { if (queue.isNotEmpty()) onSongClick(queue, 0) },
                            modifier = Modifier.testTag("smart-detail-play-all"),
                        ) { Text(stringResource(R.string.history_discovery_play_all)) }
                        OutlinedButton(
                            enabled = initialized && detail.savingTracks.isNotEmpty() && !removing &&
                                displayedSaveState != SaveState.SAVING,
                            modifier = Modifier.testTag("smart-detail-save"),
                            onClick = {
                                if (displayedSaveState == SaveState.SAVED) {
                                    showRemoveDialog = true
                                } else {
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
                                            val savedName = result.saved[topic.key] ?: topic.playlistTitle()
                                            val message = when (saveState) {
                                                SaveState.SAVED -> composeResources.getString(
                                                    R.string.smart_pl_saved_toast,
                                                    savedName,
                                                    detail.savingTracks.size,
                                                )
                                                SaveState.SKIPPED -> composeResources.getString(
                                                    R.string.smart_pl_already_in_library_toast,
                                                    savedName,
                                                )
                                                else -> composeResources.getString(R.string.smart_pl_save_failed_toast)
                                            }
                                            snackbarHostState.showNeriSnackbar(message)
                                        } catch (cancel: CancellationException) {
                                            saveState = SaveState.READY
                                            throw cancel
                                        } catch (_: Exception) {
                                            saveState = SaveState.FAILED
                                            snackbarHostState.showNeriSnackbar(
                                                composeResources.getString(R.string.smart_pl_save_failed_toast)
                                            )
                                        }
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
                val entry = headerEntries.getOrNull(index)
                val previous = headerEntries.getOrNull(index - 1)
                val next = headerEntries.getOrNull(index + 1)
                val submission = entry.smartDisplaySubmission()
                val repeatSubmission = entry != null && smartSameSubmissionGroup(
                    entry.groupLabel, submission, previous?.groupLabel, previous.smartDisplaySubmission(),
                )
                val startsSubmission = entry != null && !repeatSubmission && smartSameSubmissionGroup(
                    entry.groupLabel, submission, next?.groupLabel, next.smartDisplaySubmission(),
                )
                val startsGroup = entry != null && hasNamedGroup &&
                    !entry.groupLabel.isNullOrBlank() &&
                    (index == 0 || entry.groupLabel != previous?.groupLabel)
                val trackDisplay = trackDisplays[index]
                val versionRow = versionRows[index]
                val rawDisplay = rememberClassicalDisplay(song)
                val display = remember(rawDisplay, metadataLanguage) {
                    ClassicalDisplayNormalizer.localized(rawDisplay, metadataLanguage)
                }
                val rowWorkTitle = display.titleWithWorkNumber(includeComposer = false)
                val displayTitle = smartDetailDisplayTitle(
                    song.customName?.takeIf { it.isNotBlank() } ?: rowWorkTitle,
                    display.rawTitle,
                    trackDisplay.title,
                )
                val omitComposerInRow = topic?.dimension == ListeningDimension.COMPOSER ||
                    topic?.dimension == ListeningDimension.WORK ||
                    startsSubmission || startsGroup || !entry?.groupLabel.isNullOrBlank()
                // Level 1: Section divider (Performer page -> Composer; Composer page -> Work; Work page -> none)
                if (startsGroup) {
                    Text(
                        text = entry?.groupLabel.orEmpty(),
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 17.sp,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // Level 2: Multi-P submission card (always titled by the actual submission / album, never a redundant composer)
                if (startsSubmission) {
                    val parent = song.biliVideoTitleOrNull()?.takeIf { it.isNotBlank() }
                    val bvid = song.biliBvidOrNull()
                    val uploader = bvid?.let { submissionParts.uploaders[it] } ?:
                        if (submission != null && song.biliCidOrNull() == null) {
                            classicalRecordingCredit(song).uploader
                        } else {
                            classicalRecordingCredit(song).uploader
                        }
                    var matchedCount = 1
                    while (index + matchedCount < headerEntries.size && smartSameSubmissionGroup(
                            entry?.groupLabel,
                            submission,
                            headerEntries[index + matchedCount].groupLabel,
                            headerEntries[index + matchedCount].smartDisplaySubmission(),
                        )
                    ) {
                        matchedCount++
                    }
                    val headerText = parent
                        ?: uploader?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.smart_pl_other_group)
                    val partsLabel = pluralStringResource(R.plurals.classical_queue_part_count, matchedCount, matchedCount)
                    val subtitle = listOfNotNull(uploader, partsLabel)
                        .filterNot { it.isBlank() || it.equals(headerText, ignoreCase = true) }
                        .distinct().joinToString(" · ")
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MovShapes.Card,
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SmartPlaylistDetailArtwork(song, offlineMode)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = headerText,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 20.sp,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { heading() },
                                )
                                if (subtitle.isNotEmpty()) Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (versionRow == SmartVersionRow.FIRST) {
                    Text(
                        text = displayTitle,
                        modifier = Modifier.fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                SmartPlaylistDetailTrackRow(
                    trackDisplay = trackDisplay,
                    display = display,
                    displayTitle = displayTitle,
                    omitComposer = omitComposerInRow,
                    submissionHeaderShown = startsSubmission,
                    versionRow = versionRow,
                    partCatalogue = entry?.partCatalogue,
                    repeatSubmission = repeatSubmission,
                    song = song,
                    offlineMode = offlineMode,
                    playlistLabel = title,
                    playlistName = topic?.name,
                    onClick = { PlayerManager.playListRow(queue, index, onSongClick) },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(
                        start = if (startsSubmission || repeatSubmission || versionRow != SmartVersionRow.NORMAL) 16.dp else 66.dp,
                        end = 16.dp,
                    ),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
        }
    }
    if (showRemoveDialog) {
        AlertDialog(
            onDismissRequest = { if (!removing) showRemoveDialog = false },
            title = { Text(stringResource(R.string.smart_pl_remove_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.smart_pl_remove_message,
                        savedPlaylist?.name ?: title,
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !removing && savedPlaylist != null,
                    onClick = {
                        val target = savedPlaylist
                        if (target != null) {
                            removing = true
                            scope.launch {
                                val deleted = try {
                                    repo.deletePlaylistsWithResult(listOf(target.id)).isNotEmpty()
                                } catch (cancel: CancellationException) {
                                    removing = false
                                    showRemoveDialog = false
                                    throw cancel
                                } catch (_: Exception) {
                                    false
                                }
                                removing = false
                                showRemoveDialog = false
                                if (deleted) {
                                    saveState = SaveState.READY
                                    snackbarHostState.showNeriSnackbar(
                                        composeResources.getString(R.string.smart_pl_removed_toast, target.name)
                                    )
                                } else {
                                    snackbarHostState.showNeriSnackbar(
                                        composeResources.getString(R.string.smart_pl_remove_failed_toast)
                                    )
                                }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.smart_pl_remove_confirm)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !removing,
                    onClick = { showRemoveDialog = false },
                ) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
