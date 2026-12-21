package moe.ouom.neriplayer.ui.component.classical

import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull

/** Loads the complete page list independently of which parts happen to be queued. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliVideoPartsSheet(song: SongItem, onDismiss: () -> Unit, onPlay: (SongItem) -> Unit) {
    val bvid = song.biliBvidOrNull() ?: return
    BiliVideoPartsSheet(bvid, song.biliVideoTitleOrNull() ?: song.displayName(), song.coverUrl, song.biliCidOrNull(), onDismiss, onPlay)
}

/** A browse entry is a BV, not a fake playable track. It never changes the queue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliVideoPartsSheet(bvid: String, fallbackTitle: String, cover: String?, preferredCid: Long?,
                                onDismiss: () -> Unit, onPlay: (SongItem) -> Unit) {
    var info by remember(bvid) { mutableStateOf<BiliClient.VideoBasicInfo?>(null) }
    var failed by remember(bvid) { mutableStateOf(false) }
    var attempt by remember(bvid) { mutableIntStateOf(0) }
    var query by remember(bvid) { mutableStateOf("") }
    var locateRequest by remember(bvid) { mutableIntStateOf(0) }
    var expandedOriginalIndex by remember(bvid) { mutableStateOf<Int?>(null) }
    val appContext = LocalContext.current.applicationContext
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val current by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val currentCid = current?.takeIf { it.biliBvidOrNull() == bvid }?.biliCidOrNull()
    val listState = rememberLazyListState()
    LaunchedEffect(bvid, attempt) {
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
            moe.ouom.neriplayer.core.di.AppContainer.playlistUsageRepo.recordOpen(
                id = parent.aid, name = parent.title, picUrl = cover ?: parent.coverUrl,
                trackCount = parent.pages.size, source = moe.ouom.neriplayer.data.playlist.usage.PlaylistUsageRepository.SOURCE_BILI_VIDEO,
                browseId = parent.bvid
            )
        }
    }
    val parts = remember(info, cover) { info?.let { buildBiliVideoPartSongs(it, cover.orEmpty()) }.orEmpty() }
    val pages = info?.pages.orEmpty()
    val initialRows = remember(parts, pages) {
        parts.mapIndexed { index, song ->
            val page = pages[index]
            val rawTitle = page.part.ifBlank { song.displayName() }
            BiliVideoPartPresentation(
                pageNumber = page.page.takeIf { it > 0 } ?: index + 1,
                rawTitle = rawTitle,
                display = ClassicalDisplayFields(headline = rawTitle, rawTitle = rawTitle),
            )
        }
    }
    // Build one projection for search and rows. Never look up a second network resource,
    // and never use the presentation copy to play or change a queue item.
    var rows by remember(initialRows, evidenceGen) { mutableStateOf(initialRows) }
    LaunchedEffect(initialRows, parts, evidenceGen, appContext) {
        rows = withContext(Dispatchers.Default) {
            initialRows.mapIndexed { index, row ->
                ensureActive()
                val displaySong = parts[index].copy(name = row.rawTitle)
                val display = try {
                    ClassicalCatalog.cachedDisplayFields(displaySong) ?: run {
                        if (ClassicalCatalog.enabled) {
                            ClassicalCatalog.recognize(appContext, displaySong, allowNetwork = false)
                        }
                        ClassicalCatalog.displayFields(displaySong)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    ClassicalCatalog.displayFields(displaySong)
                }
                row.copy(display = display)
            }
        }
    }
    val metadataLanguage = AppContainer.settingsRepo.classicalMetadataLanguageFlow.collectAsStateWithLifecycle(initialValue = ClassicalMetadataLanguage.ENGLISH).value
    // Locale changes only reformat already-resolved rows; do not reread the catalogue or change the queue.
    val localizedRows = remember(rows, metadataLanguage) {
        rows.map { row ->
            row.copy(display = ClassicalDisplayNormalizer.localized(row.display, metadataLanguage))
        }
    }
    val visibleParts = remember(rows, localizedRows, query) {
        rows.indices.filter { rows[it].matches(query) || localizedRows[it].matches(query) }
    }
    LaunchedEffect(info, locateRequest) {
        if (info != null && query.isBlank()) {
            val index = parts.indexOfFirst { it.biliCidOrNull() == (currentCid ?: preferredCid) }
            if (index >= 0) listState.scrollToItem(index)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.classical_all_parts), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp))
            Text(info?.title ?: fallbackTitle, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (info != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(stringResource(R.string.classical_parts_search)) })
                    if (currentCid != null) TextButton(onClick = { query = ""; locateRequest++ }) {
                        Text(stringResource(R.string.classical_parts_locate))
                    }
                }
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    items(visibleParts, key = { it }) { index ->
                        val part = parts[index]
                        val row = localizedRows[index]
                        val selected = currentCid != null && part.biliCidOrNull() == currentCid
                        val originalExpanded = expandedOriginalIndex == index
                        val originalLabel = stringResource(R.string.classical_parts_original_title)
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().combinedClickable(
                                onClick = { onPlay(part) },
                                onLongClickLabel = originalLabel,
                                onLongClick = {
                                    expandedOriginalIndex = if (originalExpanded) null else index
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    "P${row.pageNumber}",
                                    modifier = Modifier.widthIn(min = 30.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Medium,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        row.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "lnum"),
                                    )
                                    row.display.performer?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (row.details.isNotEmpty()) {
                                        Text(row.details, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (originalExpanded) {
                                        SelectionContainer {
                                            Text(
                                                row.rawTitle,
                                                modifier = Modifier.padding(top = 4.dp),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (part.durationMs > 0) {
                                    Text(
                                        formatClassicalDuration(part.durationMs),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (visibleParts.isEmpty()) item {
                        Text(stringResource(R.string.classical_parts_empty), modifier = Modifier.padding(24.dp))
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
