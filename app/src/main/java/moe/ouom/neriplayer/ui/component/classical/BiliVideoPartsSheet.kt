package moe.ouom.neriplayer.ui.component.classical

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.core.classical.queue.buildBiliVideoPartSongs
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.runLocalPlaylistMutationSafely
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference

internal fun recordBiliVideoBrowse(parent: BiliClient.VideoBasicInfo, cover: String?) {
    AppContainer.playlistUsageRepo.recordOpen(
        id = parent.aid, name = parent.title, picUrl = cover ?: parent.coverUrl,
        trackCount = parent.pages.size,
        source = moe.ouom.neriplayer.data.playlist.usage.PlaylistUsageRepository.SOURCE_BILI_VIDEO,
        browseId = parent.bvid
    )
}

/** Loads the complete page list independently of which parts happen to be queued. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliVideoPartsSheet(
    song: SongItem,
    onDismiss: () -> Unit,
    onPlay: (SongItem) -> Unit,
    snackbarHostState: SnackbarHostState? = null,
    feedbackScope: CoroutineScope? = null,
    initialQuery: String = "",
    onPlaySelection: ((List<SongItem>) -> Unit)? = null,
    initialSelectionMode: Boolean = false,
    onSelectionConfirmed: ((List<SongItem>) -> Unit)? = null,
) {
    val bvid = song.biliBvidOrNull() ?: return
    BiliVideoPartsSheet(
        bvid = bvid,
        fallbackTitle = song.biliVideoTitleOrNull() ?: song.displayName(),
        cover = song.coverUrl,
        preferredCid = song.biliCidOrNull(),
        onDismiss = onDismiss,
        onPlay = onPlay,
        snackbarHostState = snackbarHostState,
        feedbackScope = feedbackScope,
        initialQuery = initialQuery,
        onPlaySelection = onPlaySelection,
        initialSelectionMode = initialSelectionMode,
        onSelectionConfirmed = onSelectionConfirmed,
    )
}

/** A browse entry is a BV, not a fake playable track. It never changes the queue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliVideoPartsSheet(
    bvid: String,
    fallbackTitle: String,
    cover: String?,
    preferredCid: Long?,
    onDismiss: () -> Unit,
    onPlay: (SongItem) -> Unit,
    snackbarHostState: SnackbarHostState? = null,
    feedbackScope: CoroutineScope? = null,
    resolvedInfo: BiliClient.VideoBasicInfo? = null,
    initialQuery: String = "",
    onPlaySelection: ((List<SongItem>) -> Unit)? = null,
    initialSelectionMode: Boolean = false,
    onSelectionConfirmed: ((List<SongItem>) -> Unit)? = null,
) {
    var info by remember(bvid, resolvedInfo) { mutableStateOf(resolvedInfo) }
    var failed by remember(bvid) { mutableStateOf(false) }
    var attempt by remember(bvid) { mutableIntStateOf(0) }
    var query by remember(bvid, initialQuery) { mutableStateOf(initialQuery.trim()) }
    var locateRequest by remember(bvid) { mutableIntStateOf(0) }
    var showOriginalTitles by remember(bvid) { mutableStateOf(false) }
    var originalInfo by remember(bvid) { mutableStateOf<BiliClient.VideoBasicInfo?>(null) }
    var loadingOriginalInfo by remember(bvid) { mutableStateOf(false) }
    var expandedOriginalIndex by remember(bvid) { mutableStateOf<Int?>(null) }
    var selectionMode by remember(bvid, initialSelectionMode) { mutableStateOf(initialSelectionMode) }
    var selectedIndices by remember(bvid) { mutableStateOf<Set<Int>>(emptySet()) }
    var collectAllPending by remember(bvid) { mutableStateOf(false) }
    var showExportSheet by remember(bvid) { mutableStateOf(false) }
    var exportCompleted by remember(bvid) { mutableStateOf(false) }
    var showMultiSelectHint by remember(bvid) { mutableStateOf(false) }
    val context = LocalContext.current
    val appContext = context.applicationContext
    val sheetScope = rememberCoroutineScope()
    val localPlaylistRepo = remember(appContext) { LocalPlaylistRepository.getInstance(appContext) }
    val allLocalPlaylists by localPlaylistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val biliExternalApp = rememberBiliExternalAppPreference()
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val current by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val currentCid = current?.takeIf { it.biliBvidOrNull() == bvid }?.biliCidOrNull()
    val listState = rememberLazyListState()
    LaunchedEffect(bvid, attempt, resolvedInfo) {
        if (resolvedInfo != null) return@LaunchedEffect
        failed = false
        try {
            info = sharedBiliVideoInfoCache.get(bvid) ?: withContext(Dispatchers.IO) {
                PlayerManager.biliClient.getVideoBasicInfoByBvid(bvid)
            }.also { sharedBiliVideoInfoCache.put(bvid, it) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { failed = true }
    }
    LaunchedEffect(info?.bvid) {
        val parent = info ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            recordBiliVideoBrowse(parent, cover)
        }
    }
    val parts = remember(info, cover) {
        info?.let { buildBiliVideoPartSongs(it, cover?.takeIf(String::isNotBlank) ?: it.coverUrl) }.orEmpty()
    }
    val pages = info?.pages.orEmpty()
    LaunchedEffect(pages.size > 1 && !selectionMode) {
        if (pages.size <= 1 || selectionMode) return@LaunchedEffect
        if (moe.ouom.neriplayer.core.demo.MovDemoStub.enabled && !moe.ouom.neriplayer.core.demo.MovDemoStub.showCoachHints) {
            return@LaunchedEffect
        }
        val prefs = withContext(Dispatchers.IO) {
            appContext.getSharedPreferences(MOV_PARTS_GUIDE_PREFS, Context.MODE_PRIVATE)
                .takeUnless { it.getBoolean("shown", false) }
        } ?: return@LaunchedEffect
        showMultiSelectHint = true
        try {
            withFrameNanos { }
            prefs.edit().putBoolean("shown", true).apply()
            delay(4_500)
        } finally {
            showMultiSelectHint = false
        }
    }
    val hasTranslatedParts = remember(info, pages) {
        info?.isTranslated == true || pages.any { !it.originalPart.isNullOrBlank() }
    }
    val originalPartByCid = remember(originalInfo) {
        originalInfo?.pages?.associate { it.cid to it.part }.orEmpty()
    }
    val rows = remember(parts, pages, showOriginalTitles, originalPartByCid) {
        parts.mapIndexed { index, song ->
            val page = pages[index]
            val translatedTitle = if (pages.size == 1) song.displayName() else page.part.ifBlank { song.displayName() }
            val originalPartTitle = page.originalPart?.takeIf { it.isNotBlank() }
                ?: originalPartByCid[page.cid]?.takeIf { it.isNotBlank() }
            val rawTitle = if (showOriginalTitles && originalPartTitle != null) originalPartTitle else translatedTitle
            BiliVideoPartPresentation(
                pageNumber = page.page.takeIf { it > 0 } ?: index + 1,
                rawTitle = rawTitle,
                display = ClassicalDisplayFields(headline = rawTitle, rawTitle = rawTitle),
            )
        }
    }
    val visibleParts = remember(rows, query) {
        rows.indices.filter { rows[it].matches(query) }
    }
    val selectedSongs = remember(parts, selectedIndices) {
        selectedPartsInOrder(parts, selectedIndices)
    }
    val exportSongs = remember(parts, selectedSongs, collectAllPending) {
        if (collectAllPending) parts else selectedSongs
    }
    fun exitSelection() {
        selectionMode = false
        selectedIndices = emptySet()
        collectAllPending = false
    }
    LaunchedEffect(info, locateRequest) {
        if (info != null && query.isBlank()) {
            val index = parts.indexOfFirst { it.biliCidOrNull() == (currentCid ?: preferredCid) }
            if (index >= 0) listState.scrollToItem(index)
        }
    }
    if (showExportSheet) {
        PlaylistExportSheet(
            title = stringResource(R.string.playlist_export_to_local),
            playlists = allLocalPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            selectedCount = exportSongs.size,
            skipConfirmation = true,
            onDismissRequest = {
                showExportSheet = false
                collectAllPending = false
                if (exportCompleted) {
                    exitSelection()
                    onDismiss()
                }
            },
            onCreateAndExport = { name ->
                val songsToExport = exportSongs
                if (songsToExport.isEmpty()) return@PlaylistExportSheet
                if (feedbackScope != null && snackbarHostState != null) {
                    exportCompleted = true
                    feedbackScope.launchLocalPlaylistMutation(
                        operation = "createPlaylistFromBiliPartsSheet",
                        onResult = { result ->
                            feedbackScope.showPlaylistBatchExportCreatedResult(
                                context = context,
                                snackbarHostState = snackbarHostState,
                                repository = localPlaylistRepo,
                                result = result
                            )
                        }
                    ) {
                        localPlaylistRepo.createPlaylistWithSongs(name, songsToExport)
                    }
                } else {
                    sheetScope.launch {
                        val result = runLocalPlaylistMutationSafely("createPlaylistFromBiliPartsSheet") {
                            localPlaylistRepo.createPlaylistWithSongs(name, songsToExport)
                        }
                        val message = result.getOrNull()?.let { created ->
                            appContext.resources.getQuantityString(
                                R.plurals.playlist_batch_export_success,
                                created.songs.size,
                                created.songs.size,
                                created.name
                            )
                        } ?: appContext.getString(R.string.playlist_export_failed)
                        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                        exitSelection()
                        onDismiss()
                    }
                }
            },
            onExportToPlaylist = { playlist ->
                val songsToExport = exportSongs
                if (songsToExport.isEmpty()) return@PlaylistExportSheet
                if (feedbackScope != null && snackbarHostState != null) {
                    exportCompleted = true
                    feedbackScope.launchLocalPlaylistMutation(
                        operation = "exportSongsFromBiliPartsSheet",
                        onResult = { result ->
                            feedbackScope.showPlaylistBatchExportAddedResult(
                                context = context,
                                snackbarHostState = snackbarHostState,
                                repository = localPlaylistRepo,
                                targetPlaylistId = playlist.id,
                                targetPlaylistName = playlist.name,
                                result = result,
                                requestedCount = songsToExport.size
                            )
                        }
                    ) {
                        localPlaylistRepo.addSongsToPlaylistWithResult(playlist.id, songsToExport)
                    }
                } else {
                    sheetScope.launch {
                        val result = runLocalPlaylistMutationSafely("exportSongsFromBiliPartsSheet") {
                            localPlaylistRepo.addSongsToPlaylistWithResult(playlist.id, songsToExport)
                        }
                        val message = result.getOrNull()?.let { addResult ->
                            val added = addResult.addedSongs.size
                            val skipped = (songsToExport.size - added).coerceAtLeast(0)
                            when {
                                added == 0 && skipped > 0 -> appContext.getString(
                                    R.string.bili_parts_all_already_in_playlist,
                                    skipped,
                                    playlist.name
                                )
                                added > 0 && skipped > 0 -> appContext.getString(
                                    R.string.bili_parts_added_and_skipped,
                                    added,
                                    playlist.name,
                                    skipped
                                )
                                else -> appContext.resources.getQuantityString(
                                    R.plurals.playlist_batch_export_success,
                                    added,
                                    added,
                                    playlist.name
                                )
                            }
                        } ?: appContext.getString(R.string.playlist_export_failed)
                        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                        exitSelection()
                        onDismiss()
                    }
                }
            }
        )
    } else {
        BackHandler(enabled = selectionMode) { exitSelection() }
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
                    .pointerInput(showMultiSelectHint) {
                        if (showMultiSelectHint) {
                            awaitPointerEventScope {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                showMultiSelectHint = false
                            }
                        }
                    }
            ) {
                if (selectionMode) {
                    val allVisibleSelected = visibleParts.isNotEmpty() && visibleParts.all { it in selectedIndices }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HapticIconButton(onClick = { exitSelection() }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_exit_multi_select)
                            )
                        }
                        Text(
                            text = pluralStringResource(
                                R.plurals.common_selected_count,
                                selectedIndices.size,
                                selectedIndices.size
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        HapticIconButton(
                            onClick = {
                                selectedIndices = toggleVisiblePartSelection(
                                    selectedIndices = selectedIndices,
                                    visibleIndices = visibleParts
                                )
                            },
                            enabled = visibleParts.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = if (allVisibleSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = stringResource(
                                    if (allVisibleSelected) R.string.action_deselect_all else R.string.action_select_all
                                )
                            )
                        }
                        if (onPlaySelection != null) {
                            moe.ouom.neriplayer.ui.component.playback.SelectionQueueMenu(
                                selectedSongs, onPlaySelection, onDismiss
                            )
                        }
                        HapticIconButton(
                            onClick = {
                                if (selectedIndices.isNotEmpty()) {
                                    if (onSelectionConfirmed != null) {
                                        onSelectionConfirmed(selectedSongs)
                                    } else {
                                        collectAllPending = false
                                        exportCompleted = false
                                        showExportSheet = true
                                    }
                                }
                            },
                            enabled = selectedIndices.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                contentDescription = stringResource(R.string.explore_export_to_playlist)
                            )
                        }
                    }
                } else {
                    val sheetCover = cover?.takeIf(String::isNotBlank) ?: info?.coverUrl?.takeIf(String::isNotBlank)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (sheetCover != null) {
                                AsyncImage(
                                    model = sheetCover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp).clip(MovShapes.RowArtwork)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (showOriginalTitles && !originalInfo?.title.isNullOrBlank()) {
                                        originalInfo!!.title
                                    } else {
                                        info?.title ?: fallbackTitle
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when {
                                        failed -> stringResource(R.string.classical_parts_failed)
                                        info == null -> stringResource(R.string.classical_parts_loading)
                                        else -> stringResource(R.string.classical_parts_count, parts.size)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val activeCid = currentCid ?: preferredCid
                                    val activePage = activeCid?.let { cid ->
                                        info?.pages?.firstOrNull { it.cid == cid }?.page
                                    }
                                    BiliExternalNavigator.open(
                                        context = context,
                                        target = BiliExternalTarget.Video(
                                            bvid = bvid,
                                            aid = info?.aid?.takeIf { it > 0L },
                                            cid = activeCid,
                                            page = activePage
                                        ),
                                        preference = biliExternalApp
                                    )
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = biliOpenActionLabel(biliExternalApp)
                                )
                            }
                            TextButton(
                                onClick = {
                                    showMultiSelectHint = false
                                    selectionMode = true
                                    selectedIndices = emptySet()
                                    expandedOriginalIndex = null
                                },
                                enabled = parts.isNotEmpty()
                            ) {
                                Text(stringResource(R.string.action_multi_select))
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showMultiSelectHint,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 72.dp),
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(160))
                        ) {
                            val background = MaterialTheme.colorScheme.inverseSurface
                            Text(
                                text = stringResource(R.string.bili_parts_long_press_hint),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier
                                    .drawBehind {
                                        drawPath(Path().apply {
                                            moveTo(size.width - 1f, center.y - 6.dp.toPx())
                                            lineTo(size.width + 6.dp.toPx(), center.y)
                                            lineTo(size.width - 1f, center.y + 6.dp.toPx())
                                            close()
                                        }, background)
                                    }
                                    .background(background, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                if (selectionMode) {
                    Text(
                        info?.title ?: fallbackTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (info != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true,
                            placeholder = { Text(stringResource(R.string.classical_parts_search)) })
                        if (currentCid != null) TextButton(onClick = { query = ""; locateRequest++ }) {
                            Text(stringResource(R.string.classical_parts_locate))
                        }
                        if (hasTranslatedParts) {
                            TextButton(
                                enabled = !loadingOriginalInfo,
                                onClick = {
                                    if (showOriginalTitles) {
                                        showOriginalTitles = false
                                    } else if (originalInfo != null || info?.isTranslated != true) {
                                        showOriginalTitles = true
                                    } else {
                                        loadingOriginalInfo = true
                                        sheetScope.launch {
                                            val fetched = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    PlayerManager.biliClient.getOriginalVideoBasicInfoByBvid(bvid)
                                                }.getOrNull()
                                            }
                                            loadingOriginalInfo = false
                                            if (fetched != null) {
                                                originalInfo = fetched
                                                showOriginalTitles = true
                                            }
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    when {
                                        loadingOriginalInfo -> stringResource(R.string.bili_loading_original)
                                        showOriginalTitles -> stringResource(R.string.bili_show_translation)
                                        else -> stringResource(R.string.bili_view_original)
                                    }
                                )
                            }
                        }
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                        items(visibleParts, key = { it }) { index ->
                            val part = parts[index]
                            val row = rows[index]
                            val selected = currentCid != null && part.biliCidOrNull() == currentCid
                            val checked = selectionMode && index in selectedIndices
                            Surface(
                                color = when {
                                    checked -> MaterialTheme.colorScheme.secondaryContainer
                                    selected -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier.fillMaxWidth().combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            selectedIndices = togglePartSelection(selectedIndices, index)
                                        } else {
                                            onPlay(part)
                                        }
                                    },
                                    onLongClick = {
                                        if (!selectionMode) {
                                            selectionMode = true
                                            selectedIndices = setOf(index)
                                        } else {
                                            selectedIndices = togglePartSelection(selectedIndices, index)
                                        }
                                    },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (selectionMode) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = {
                                                selectedIndices = togglePartSelection(selectedIndices, index)
                                            },
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                    MovRecordingLeadingColumn(
                                        cover = null,
                                        offlineMode = false,
                                        durationMs = part.durationMs,
                                        indexText = "P${row.pageNumber}",
                                        current = selected,
                                        showCover = false,
                                    )
                                    Text(
                                        text = row.rawTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        if (visibleParts.isEmpty()) item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.classical_parts_empty),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (query.isNotBlank()) {
                                    TextButton(onClick = { query = "" }) {
                                        Text(stringResource(R.string.classical_parts_clear_search))
                                    }
                                }
                            }
                        }
                    }
                    if (selectionMode) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    selectedIndices = toggleVisiblePartSelection(
                                        selectedIndices = selectedIndices,
                                        visibleIndices = visibleParts
                                    )
                                },
                                enabled = visibleParts.isNotEmpty()
                            ) {
                                val allVisibleSelected = visibleParts.isNotEmpty() && visibleParts.all { it in selectedIndices }
                                Text(
                                    when {
                                        allVisibleSelected -> stringResource(R.string.action_deselect_all)
                                        query.isNotBlank() -> stringResource(R.string.classical_parts_select_matched, visibleParts.size)
                                        else -> stringResource(R.string.action_select_all)
                                    }
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = {
                                    if (selectedIndices.isNotEmpty()) {
                                        if (onSelectionConfirmed != null) {
                                            onSelectionConfirmed(selectedSongs)
                                        } else {
                                            collectAllPending = false
                                            exportCompleted = false
                                            showExportSheet = true
                                        }
                                    }
                                },
                                enabled = selectedIndices.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (selectedIndices.isNotEmpty()) {
                                        stringResource(R.string.classical_parts_add_count, selectedIndices.size)
                                    } else {
                                        stringResource(R.string.explore_export_to_playlist)
                                    }
                                )
                            }
                        }
                    } else if (parts.size > 1) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = {
                                    if (onSelectionConfirmed != null) {
                                        onSelectionConfirmed(parts)
                                    } else {
                                        collectAllPending = true
                                        exportCompleted = false
                                        showExportSheet = true
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.bili_parts_collect_all))
                            }
                        }
                    }
                } else if (failed) {
                    Text(stringResource(R.string.classical_parts_failed), modifier = Modifier.padding(20.dp))
                    TextButton(onClick = { attempt++ }, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(stringResource(R.string.classical_parts_retry))
                    }
                } else {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}
