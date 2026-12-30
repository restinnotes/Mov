package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.ui.theme.MovShapes

private val HistoryTopic.category: Int get() = when (dimension) {
    ListeningDimension.COMPOSER -> R.string.classical_stat_composer
    ListeningDimension.PERFORMER -> R.string.classical_stat_performer
    ListeningDimension.WORK -> R.string.classical_stat_work
    ListeningDimension.RECORDING -> error("Recordings are not discovery topics")
}

private val batchFilterDimensions = listOf(
    null,
    ListeningDimension.COMPOSER,
    ListeningDimension.PERFORMER,
    ListeningDimension.WORK,
)

private fun isAlreadySaved(topic: HistoryTopic, existingNames: Set<String>): Boolean {
    if (existingNames.isEmpty()) return false
    return historyPlaylistNames(topic.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
        .any { it.lowercase(Locale.ROOT) in existingNames }
}

/** Pre-generated smart playlists on the Explore landing tab. */
@Composable
internal fun ExploreDiscoveryContent(
    topics: List<HistoryTopic>?,
    offline: Boolean,
    songs: Map<String, SongItem>,
    existingPlaylistNames: Set<String>,
    contentPadding: PaddingValues,
    browse: suspend (HistoryTopic) -> HistoryBrowseResults,
    save: suspend (List<HistorySaveRequest<SongItem>>) -> HistorySaveResult,
    unsave: (suspend (HistoryTopic) -> String?)? = null,
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenTopic: ((HistoryTopic) -> Unit)? = null,
    onMessage: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val composeResources = LocalResources.current
    var browseKey by rememberSaveable { mutableStateOf<String?>(null) }
    var filterDim by rememberSaveable { mutableStateOf<ListeningDimension?>(null) }
    var savingKeys by remember { mutableStateOf(emptySet<String>()) }
    var savedKeys by remember { mutableStateOf(emptySet<String>()) }
    var skippedKeys by remember { mutableStateOf(emptySet<String>()) }
    var failedKeys by remember { mutableStateOf(emptySet<String>()) }
    var pendingRemoveTopic by remember { mutableStateOf<HistoryTopic?>(null) }

    fun removeSingle(t: HistoryTopic) {
        val remover = unsave ?: return
        if (t.key in savingKeys) return
        savingKeys = savingKeys + t.key
        scope.launch {
            try {
                val removedName = try {
                    remover(t)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (removedName != null) {
                    savedKeys = savedKeys - t.key
                    skippedKeys = skippedKeys - t.key
                    failedKeys = failedKeys - t.key
                    onMessage(composeResources.getString(R.string.smart_pl_removed_toast, removedName))
                } else {
                    onMessage(composeResources.getString(R.string.smart_pl_remove_failed_toast))
                }
            } finally {
                savingKeys = savingKeys - t.key
            }
        }
    }

    val visiblePlaylists = remember(topics, filterDim) {
        val list = topics.orEmpty()
        if (filterDim == null) list else list.filter { it.dimension == filterDim }
    }
    fun saveSingle(t: HistoryTopic) {
        if (t.key in savingKeys) return
        savingKeys = savingKeys + t.key
        failedKeys = failedKeys - t.key
        scope.launch {
            try {
                val tracks = t.sourceKeys.mapNotNull(songs::get)
                val r = try {
                    save(listOf(HistorySaveRequest(t.key, t.playlistTitle(), tracks)))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    HistorySaveResult(emptyMap(), emptySet(), setOf(t.key))
                }
                if (t.key in r.saved) {
                    savedKeys = savedKeys + t.key
                    val savedName = r.saved[t.key] ?: t.playlistTitle()
                    onMessage(
                        composeResources.getString(
                            R.string.smart_pl_saved_toast,
                            savedName,
                            r.savedTrackCounts[t.key] ?: tracks.size,
                        )
                    )
                } else if (t.key in r.skipped) {
                    skippedKeys = skippedKeys + t.key
                    onMessage(
                        composeResources.getString(
                            R.string.smart_pl_already_in_library_toast,
                            t.playlistTitle(),
                        )
                    )
                } else if (t.key in r.failed) {
                    failedKeys = failedKeys + t.key
                    onMessage(composeResources.getString(R.string.smart_pl_save_failed_toast))
                }
            } finally {
                savingKeys = savingKeys - t.key
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("explore-classical-discovery"),
        contentPadding = contentPadding,
    ) {
        item(key = "explore-smart-pl-header") {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.smart_pl_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (topics != null) {
                    Text(
                        topics.size.toString(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(Modifier.weight(1f))
                moe.ouom.neriplayer.ui.component.classical.ListeningReviewButton()
            }
            if (!topics.isNullOrEmpty()) {
                moe.ouom.neriplayer.ui.component.classical.MovCoachHintBanner(
                    hintKey = "smart_review_v1",
                    text = stringResource(R.string.mov_history_ai_review_hint)
                )
                Row(
                    Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    batchFilterDimensions.forEach { dim ->
                        val labelId = when (dim) {
                            null -> R.string.history_pl_filter_all
                            ListeningDimension.COMPOSER -> R.string.classical_stat_composer
                            ListeningDimension.PERFORMER -> R.string.classical_stat_performer
                            ListeningDimension.WORK -> R.string.classical_stat_work
                            ListeningDimension.RECORDING -> R.string.classical_stat_recording
                        }
                        val chosen = filterDim == dim
                        val colors = MaterialTheme.colorScheme
                        Box(
                            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .selectable(chosen, role = Role.Tab, onClick = { filterDim = dim })
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(labelId),
                                color = if (chosen) colors.primary else colors.onSurfaceVariant,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                            if (chosen) {
                                Spacer(
                                    Modifier.align(Alignment.BottomCenter).size(22.dp, 2.dp)
                                        .background(colors.primary),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (topics == null) {
            item(key = "explore-smart-pl-loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
        } else if (topics.isEmpty()) {
            item(key = "explore-smart-pl-empty") {
                Text(
                    stringResource(R.string.history_pl_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        } else {
            itemsIndexed(visiblePlaylists, key = { _, t -> "smartpl:${t.key}" }) { _, t ->
                val alreadySaved = t.key in savedKeys || isAlreadySaved(t, existingPlaylistNames)
                val skipped = t.key in skippedKeys
                val failed = t.key in failedKeys
                val busy = t.key in savingKeys
                val cover = remember(t.sourceKeys, songs) {
                    t.sourceKeys.firstNotNullOfOrNull { key ->
                        songs[key]?.let { song ->
                            sequenceOf(song.customCoverUrl, song.coverUrl, song.originalCoverUrl)
                                .firstOrNull { !it.isNullOrBlank() }
                        }
                    }
                }
                val state = stringResource(when {
                    skipped -> R.string.history_pl_skipped
                    alreadySaved -> R.string.history_pl_saved
                    failed -> R.string.smart_pl_retry
                    else -> R.string.history_pl_save_one
                })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clickable {
                            if (onOpenTopic == null) browseKey = t.key else onOpenTopic(t)
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SmartPlaylistEntityCover(t, Modifier.size(40.dp), imageUrl = cover)
                        val playsText = t.plays.takeIf { it > 0L }?.let {
                            stringResource(R.string.classical_stat_plays, it)
                        }
                        MovRecordingContent(
                            title = t.name,
                            subtitle = listOfNotNull(
                                stringResource(t.category),
                                t.composerName?.takeIf {
                                    t.dimension == ListeningDimension.WORK && it.isNotBlank()
                                },
                                playsText,
                                stringResource(R.string.collection_track_count_format, t.sourceKeys.size),
                            ).joinToString(" · "),
                            titleLines = 2,
                        )
                    }
                    IconButton(
                        enabled = !busy,
                        onClick = {
                            if (alreadySaved || skipped) {
                                if (unsave != null) {
                                    pendingRemoveTopic = t
                                } else {
                                    onMessage(
                                        composeResources.getString(
                                            R.string.smart_pl_already_in_library_toast,
                                            t.playlistTitle(),
                                        )
                                    )
                                }
                            } else {
                                saveSingle(t)
                            }
                        },
                        modifier = Modifier.size(48.dp).testTag("explore-pl-save:${t.key}"),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                when {
                                    failed -> Icons.Outlined.Refresh
                                    skipped || alreadySaved -> Icons.Filled.Bookmark
                                    else -> Icons.Outlined.Bookmark
                                },
                                contentDescription = state,
                                tint = when {
                                    skipped -> MaterialTheme.colorScheme.onSurfaceVariant
                                    alreadySaved -> MaterialTheme.colorScheme.primary
                                    failed -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingRemoveTopic?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRemoveTopic = null },
            title = { Text(stringResource(R.string.smart_pl_remove_title)) },
            text = { Text(stringResource(R.string.smart_pl_remove_message, target.playlistTitle())) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveTopic = null
                        removeSingle(target)
                    },
                ) { Text(stringResource(R.string.smart_pl_remove_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveTopic = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (browseKey != null) {
        val selected = topics?.firstOrNull { it.key == browseKey }
        if (selected != null) key(selected.key, offline) {
            HistoryBrowseDialog(
                topic = selected,
                songs = songs,
                offline = offline,
                alreadySaved = selected.key in savedKeys || isAlreadySaved(selected, existingPlaylistNames),
                browse = browse,
                onSaveOne = {
                    val res = save(listOf(
                        HistorySaveRequest(selected.key, selected.playlistTitle(), selected.sourceKeys.mapNotNull(songs::get))
                    ))
                    if (selected.key in res.saved) savedKeys = savedKeys + selected.key
                    if (selected.key in res.skipped) skippedKeys = skippedKeys + selected.key
                    res
                },
                onSongClick = onSongClick,
                onSearchQuery = onSearchQuery,
                onDismiss = { browseKey = null },
            )
        } else if (topics != null) LaunchedEffect(browseKey) { browseKey = null }
    }
}

@Composable
internal fun HistoryToolsContent(
    topics: List<HistoryTopic>?, discover: Boolean, offline: Boolean, songs: Map<String, SongItem>,
    browse: suspend (HistoryTopic) -> HistoryBrowseResults,
    save: suspend (List<HistorySaveRequest<SongItem>>) -> HistorySaveResult,
    unsave: (suspend (HistoryTopic) -> String?)? = null,
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)? = null,
) {
    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    var browseKey by rememberSaveable { mutableStateOf<String?>(null) }
    val baseColor = MaterialTheme.colorScheme.secondaryContainer
    AdvancedGlassSurface(
        role = AdvancedGlassRole.SemanticCard,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = RoundedCornerShape(16.dp),
        fallbackColor = baseColor.copy(alpha = 0.25f),
        tintColor = baseColor,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (discover) R.string.mov_recommendation_title else R.string.smart_pl_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FilledTonalButton(
                    onClick = { showPlaylists = true },
                    modifier = Modifier.testTag("history-playlists-open"),
                    enabled = !topics.isNullOrEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.PlaylistAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (discover) R.string.smart_pl_title else R.string.history_pl_open))
                }
            }
            if (topics == null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (topics.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.history_pl_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (discover) {
                Spacer(Modifier.height(4.dp))
                val tags = remember(topics) { historyDiscoveryTags(topics, perDimension = 8).groupBy { it.dimension } }
                tags.values.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(row.first().category),
                            modifier = Modifier.width(48.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            row.forEach { tag ->
                                SuggestionChip(
                                    onClick = { browseKey = tag.key },
                                    modifier = Modifier.testTag("discover:${tag.key}"),
                                    shape = MovShapes.Pill,
                                    label = {
                                        Text(
                                            tag.displayLabel(),
                                            Modifier.widthIn(max = 220.dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (showPlaylists) HistoryBatchDialog(topics, onSave = { picked ->
        save(picked.map { t -> HistorySaveRequest(t.key, t.playlistTitle(), t.sourceKeys.mapNotNull(songs::get)) })
    }, onDismiss = { showPlaylists = false })
    if (discover && browseKey != null) {
        val selected = topics?.firstOrNull { it.key == browseKey }
        if (selected != null) key(selected.key, offline) {
            HistoryBrowseDialog(
                topic = selected,
                songs = songs,
                offline = offline,
                alreadySaved = false,
                browse = browse,
                onSaveOne = {
                    save(listOf(HistorySaveRequest(selected.key, selected.playlistTitle(), selected.sourceKeys.mapNotNull(songs::get))))
                },
                onSongClick = onSongClick,
                onSearchQuery = onSearchQuery,
                onDismiss = { browseKey = null },
            )
        } else if (topics != null) LaunchedEffect(browseKey) { browseKey = null }
    }
}

@Composable
private fun HistoryBrowseDialog(
    topic: HistoryTopic, songs: Map<String, SongItem>, offline: Boolean,
    alreadySaved: Boolean,
    browse: suspend (HistoryTopic) -> HistoryBrowseResults,
    onSaveOne: suspend () -> HistorySaveResult,
    onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var extra by remember { mutableStateOf<HistoryBrowseResults?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveStatus by remember(alreadySaved) { mutableStateOf(if (alreadySaved) "saved" else null) }
    val latestBrowse by rememberUpdatedState(browse)
    LaunchedEffect(topic.key, topic.allHeardKeys, retry) {
        extra = null; failed = false
        try { extra = latestBrowse(topic) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val heard = topic.sourceKeys.mapNotNull { key -> songs[key]?.let { key to it } }
    val playableHeard = heard.mapNotNull { (k, s) -> if (offline) extra?.localHeard?.get(k) else s }
    fun title(s: SongItem) = s.customName?.takeIf { it.isNotBlank() } ?: s.name
    fun subtitle(s: SongItem) = s.customArtist?.takeIf { it.isNotBlank() }
        ?: s.artist.takeIf { it.isNotBlank() && it != title(s) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(topic.displayLabel(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(
                        R.string.history_pl_facts,
                        stringResource(topic.category),
                        topic.sourceKeys.size,
                        statsListenDuration(topic.milliseconds),
                        topic.plays,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (playableHeard.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { onDismiss(); onSongClick(playableHeard, 0) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("browse-play-all"),
                        ) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.history_discovery_play_all))
                        }
                    }
                    val savedDone = saveStatus == "saved" || saveStatus == "skipped"
                    FilledTonalButton(
                        onClick = {
                            if (saving || savedDone) return@FilledTonalButton
                            saving = true
                            scope.launch {
                                try {
                                    val r = try { onSaveOne() }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { HistorySaveResult(emptyMap(), emptySet(), setOf(topic.key)) }
                                    saveStatus = when {
                                        topic.key in r.saved -> "saved"
                                        topic.key in r.skipped -> "skipped"
                                        else -> "failed"
                                    }
                                } finally { saving = false }
                            }
                        },
                        enabled = !saving && !savedDone && heard.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("browse-save-playlist"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(
                                when (saveStatus) {
                                    "saved" -> R.string.history_pl_saved
                                    "skipped" -> R.string.history_pl_skipped
                                    "failed" -> R.string.smart_pl_retry
                                    else -> R.string.history_discovery_save_playlist
                                }
                            )
                        )
                    }
                    if (onSearchQuery != null) {
                        OutlinedButton(
                            onClick = { onDismiss(); onSearchQuery(topic.searchQuery()) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("browse-search-explore"),
                        ) {
                            Icon(Icons.Outlined.Search, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.history_discovery_search))
                        }
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    item {
                        Text(
                            stringResource(R.string.history_discovery_heard_count, heard.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    itemsIndexed(heard, key = { _, it -> "heard:" + it.first }) { idx, (key, s) ->
                        val playable = if (offline) extra?.localHeard?.get(key) else s
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .alpha(if (playable != null) 1f else 0.45f)
                                .clickable(enabled = playable != null) {
                                    playable?.let { onDismiss(); onSongClick(listOf(it), 0) }
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                title(s),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            subtitle(s)?.let { sub ->
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (idx < heard.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                    item {
                        Text(
                            extra?.let { stringResource(R.string.history_discovery_library_count, it.other.size) }
                                ?: stringResource(R.string.history_discovery_library),
                            Modifier.padding(top = 14.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (failed) item {
                        Text(stringResource(R.string.smart_pl_load_error), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.smart_pl_retry)) }
                    } else if (extra == null) item {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    } else if (extra!!.other.isEmpty()) item {
                        Text(
                            stringResource(R.string.history_discovery_no_more),
                            Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else itemsIndexed(extra?.other.orEmpty(), key = { _, it -> "library:" + it.stableKey() }) { idx, s ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onDismiss(); onSongClick(listOf(s), 0) }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                title(s),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            subtitle(s)?.let { sub ->
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (idx < extra!!.other.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) }
        },
    )
}

@Composable
private fun HistoryBatchDialog(
    topics: List<HistoryTopic>?, onSave: suspend (List<HistoryTopic>) -> HistorySaveResult, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Bulk selection is ephemeral: large libraries must not fill Android’s saved-state Bundle.
    var filterDim by remember { mutableStateOf<ListeningDimension?>(null) }
    var selectedSet by remember { mutableStateOf(emptySet<String>()) }
    var finishedSet by remember { mutableStateOf(emptySet<String>()) }
    var savedNames by remember { mutableStateOf(emptyMap<String, String>()) }
    var result by remember { mutableStateOf<HistorySaveResult?>(null) }
    var writing by remember { mutableStateOf(false) }
    val visibleTopics = remember(topics, filterDim) {
        val list = topics.orEmpty()
        if (filterDim == null) list else list.filter { it.dimension == filterDim }
    }
    val visiblePool = remember(visibleTopics, finishedSet) { visibleTopics.filterNot { it.key in finishedSet } }
    val allPool = remember(topics, finishedSet) { topics.orEmpty().filterNot { it.key in finishedSet } }
    val picked = remember(allPool, selectedSet) { allPool.filter { it.key in selectedSet } }
    val allVisibleSelected = visiblePool.isNotEmpty() && visiblePool.all { it.key in selectedSet }
    fun commit(items: List<HistoryTopic>) {
        if (writing || items.isEmpty()) return
        writing = true
        scope.launch {
            try {
                val reply = try { onSave(items) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { HistorySaveResult(emptyMap(), emptySet(), items.map { it.key }.toSet()) }
                result = reply
                val done = reply.saved.keys + reply.skipped
                finishedSet = finishedSet + done
                savedNames = savedNames + reply.saved
                selectedSet = selectedSet - done
            } finally { writing = false }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!writing) onDismiss() },
        title = {
            Column {
                Text(stringResource(R.string.smart_pl_title))
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.history_pl_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    batchFilterDimensions.forEach { dim ->
                        val labelId = when (dim) {
                            null -> R.string.history_pl_filter_all
                            ListeningDimension.COMPOSER -> R.string.classical_stat_composer
                            ListeningDimension.PERFORMER -> R.string.classical_stat_performer
                            ListeningDimension.WORK -> R.string.classical_stat_work
                            ListeningDimension.RECORDING -> R.string.classical_stat_recording
                        }
                        FilterChip(
                            selected = filterDim == dim,
                            onClick = { filterDim = dim },
                            label = { Text(stringResource(labelId)) },
                            shape = MovShapes.Pill,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            val keys = visiblePool.mapTo(hashSetOf()) { it.key }
                            selectedSet = if (allVisibleSelected) selectedSet - keys else selectedSet + keys
                        },
                        enabled = !writing && visiblePool.isNotEmpty(),
                        modifier = Modifier.testTag("history-pl-select-all"),
                    ) {
                        Text(stringResource(if (allVisibleSelected) R.string.history_pl_select_none else R.string.history_pl_select_all))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${visibleTopics.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (topics == null || writing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (topics?.isEmpty() == true) Text(stringResource(R.string.history_pl_empty))
                result?.let { r ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    ) {
                        Text(
                            stringResource(R.string.history_pl_result, r.saved.size, r.skipped.size, r.failed.size),
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp).testTag("history-pl-result"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag("history-pl-candidates")) {
                    itemsIndexed(visibleTopics, key = { _, it -> it.key }) { idx, t ->
                        val enabled = !writing && t.key !in finishedSet
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .toggleable(
                                        value = t.key in selectedSet,
                                        enabled = enabled,
                                        role = Role.Checkbox,
                                        onValueChange = { on ->
                                            selectedSet = if (on) selectedSet + t.key else selectedSet - t.key
                                        },
                                    )
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(t.key in selectedSet, onCheckedChange = null, enabled = enabled)
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text(
                                        savedNames[t.key] ?: t.displayLabel(),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        stringResource(
                                            R.string.history_pl_facts,
                                            stringResource(t.category),
                                            t.sourceKeys.size,
                                            statsListenDuration(t.milliseconds),
                                            t.plays,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TextButton(
                                enabled = enabled,
                                onClick = { commit(listOf(t)) },
                                modifier = Modifier.testTag("history-pl-save:${t.key}"),
                            ) {
                                Text(
                                    stringResource(
                                        when {
                                            t.key in savedNames -> R.string.history_pl_saved
                                            t.key in finishedSet -> R.string.history_pl_skipped
                                            t.key in result?.failed.orEmpty() -> R.string.smart_pl_retry
                                            else -> R.string.history_pl_save_one
                                        }
                                    )
                                )
                            }
                        }
                        if (idx < visibleTopics.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.isNotEmpty() && !writing,
                onClick = { commit(picked) },
                modifier = Modifier.testTag("history-pl-save-selection"),
            ) {
                Text(stringResource(R.string.history_pl_save, picked.size))
            }
        },
        dismissButton = {
            TextButton(enabled = !writing, onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}
