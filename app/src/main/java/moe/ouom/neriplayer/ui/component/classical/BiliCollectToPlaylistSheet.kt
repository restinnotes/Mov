package moe.ouom.neriplayer.ui.component.classical

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.classical.queue.buildBiliVideoPartSongs
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.runLocalPlaylistMutationSafely
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.theme.MovShapes

internal enum class BiliCollectScope {
    PART,
    WHOLE,
    PICKED,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BiliCollectToPlaylistSheet(
    song: SongItem,
    playlists: List<LocalPlaylist>,
    repository: LocalPlaylistRepository,
    onDismissRequest: () -> Unit,
    title: String = stringResource(R.string.classical_collect_to),
    createActionLabel: String? = null,
    snackbarHostState: SnackbarHostState? = null,
    feedbackScope: CoroutineScope? = null,
    defaultScope: BiliCollectScope? = null,
    runWithGuard: ((action: () -> Unit) -> Unit)? = null,
) {
    val bvid = song.biliBvidOrNull()
    val hasCid = song.biliCidOrNull() != null
    val context = LocalContext.current
    val appContext = context.applicationContext
    val localScope = rememberCoroutineScope()

    var info by remember(bvid) { mutableStateOf<BiliClient.VideoBasicInfo?>(null) }
    var failed by remember(bvid) { mutableStateOf(false) }
    var attempt by remember(bvid) { mutableIntStateOf(0) }
    var scopeMode by remember(bvid, song.biliCidOrNull(), defaultScope) {
        mutableStateOf(defaultScope ?: if (hasCid) BiliCollectScope.PART else BiliCollectScope.WHOLE)
    }
    var pickedSongs by remember(bvid) { mutableStateOf<List<SongItem>>(emptyList()) }
    var showPartsPicker by remember(bvid) { mutableStateOf(false) }

    LaunchedEffect(bvid, attempt) {
        if (bvid == null) return@LaunchedEffect
        failed = false
        try {
            info = sharedBiliVideoInfoCache.getOriginal(bvid) ?: withContext(Dispatchers.IO) {
                PlayerManager.biliClient.getOriginalVideoBasicInfoByBvid(bvid)
            }.also { sharedBiliVideoInfoCache.putOriginal(bvid, it) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }

    val allParts = remember(info, song.coverUrl) {
        info?.let { buildBiliVideoPartSongs(it, song.coverUrl?.takeIf(String::isNotBlank) ?: it.coverUrl) }.orEmpty()
    }
    val isLoadingParts = bvid != null && info == null && !failed

    val songsToExport = remember(scopeMode, allParts, pickedSongs, song) {
        when {
            bvid == null -> listOf(song)
            allParts.size == 1 -> allParts
            scopeMode == BiliCollectScope.PICKED -> pickedSongs
            scopeMode == BiliCollectScope.WHOLE && allParts.isNotEmpty() -> allParts
            else -> listOf(song)
        }
    }

    if (showPartsPicker && bvid != null) {
        BiliVideoPartsSheet(
            song = song,
            initialSelectionMode = true,
            onSelectionConfirmed = { chosen ->
                pickedSongs = chosen
                scopeMode = BiliCollectScope.PICKED
                showPartsPicker = false
            },
            onDismiss = { showPartsPicker = false },
            onPlay = { _ -> showPartsPicker = false },
            snackbarHostState = snackbarHostState,
            feedbackScope = feedbackScope,
        )
        return
    }

    fun execute(block: () -> Unit) {
        if (runWithGuard != null) runWithGuard(block) else block()
    }

    fun performCreate(name: String) {
        val batch = songsToExport
        if (batch.isEmpty()) return
        execute {
            if (feedbackScope != null && snackbarHostState != null) {
                feedbackScope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromBiliCollectSheet",
                    onResult = { result ->
                        feedbackScope.showPlaylistBatchExportCreatedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repository,
                            result = result
                        )
                    }
                ) {
                    repository.createPlaylistWithSongs(name, batch)
                }
            } else {
                localScope.launch {
                    val result = runLocalPlaylistMutationSafely("createPlaylistFromBiliCollectSheet") {
                        repository.createPlaylistWithSongs(name, batch)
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
                }
            }
        }
    }

    fun performAdd(playlist: LocalPlaylist) {
        val batch = songsToExport
        if (batch.isEmpty()) return
        execute {
            if (feedbackScope != null && snackbarHostState != null) {
                feedbackScope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromBiliCollectSheet",
                    onResult = { result ->
                        feedbackScope.showPlaylistBatchExportAddedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repository,
                            targetPlaylistId = playlist.id,
                            targetPlaylistName = playlist.name,
                            result = result,
                            requestedCount = batch.size
                        )
                    }
                ) {
                    repository.addSongsToPlaylistWithResult(playlist.id, batch)
                }
            } else {
                localScope.launch {
                    val result = runLocalPlaylistMutationSafely("exportSongsFromBiliCollectSheet") {
                        repository.addSongsToPlaylistWithResult(playlist.id, batch)
                    }
                    val message = result.getOrNull()?.let { addResult ->
                        val added = addResult.addedSongs.size
                        val skipped = (batch.size - added).coerceAtLeast(0)
                        when {
                            added == 0 && skipped > 0 -> context.getString(R.string.mov_playlist_selected_exist, skipped, playlist.name)
                            added > 0 && skipped > 0 -> context.getString(R.string.mov_playlist_added_and_skipped, added, playlist.name, skipped)
                            else -> context.resources.getQuantityString(
                                R.plurals.playlist_batch_export_success,
                                added,
                                added,
                                playlist.name
                            )
                        }
                    } ?: appContext.getString(R.string.playlist_export_failed)
                    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    PlaylistExportSheet(
        title = title,
        playlists = playlists,
        selectedCount = songsToExport.size,
        createActionLabel = createActionLabel,
        skipConfirmation = true,
        confirmEnabled = !(scopeMode == BiliCollectScope.WHOLE && (isLoadingParts || (failed && allParts.isEmpty()))),
        headerContent = if (bvid != null && (isLoadingParts || failed || allParts.size > 1)) {
            {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        isLoadingParts -> Text(
                            text = stringResource(R.string.classical_parts_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        failed -> {
                            Text(
                                text = stringResource(R.string.classical_parts_failed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { attempt++ }) {
                                Text(stringResource(R.string.classical_parts_retry))
                            }
                        }
                        scopeMode == BiliCollectScope.PICKED -> {
                            Text(
                                text = stringResource(R.string.mov_bili_parts_picked, pickedSongs.size, allParts.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { scopeMode = BiliCollectScope.WHOLE }) {
                                Text(stringResource(R.string.mov_bili_parts_all_btn))
                            }
                            TextButton(onClick = { showPartsPicker = true }) {
                                Text(stringResource(R.string.mov_bili_parts_repick_btn))
                            }
                        }
                        hasCid -> {
                            FilterChip(
                                selected = scopeMode == BiliCollectScope.PART,
                                onClick = { scopeMode = BiliCollectScope.PART },
                                label = { Text(stringResource(R.string.mov_bili_parts_current_chip)) },
                                shape = MovShapes.Pill,
                            )
                            FilterChip(
                                selected = scopeMode == BiliCollectScope.WHOLE,
                                onClick = { scopeMode = BiliCollectScope.WHOLE },
                                label = { Text(stringResource(R.string.mov_bili_parts_whole_chip, allParts.size)) },
                                shape = MovShapes.Pill,
                            )
                            TextButton(onClick = { showPartsPicker = true }) {
                                Text(stringResource(R.string.mov_bili_parts_pick_btn))
                            }
                        }
                        else -> {
                            Text(
                                text = stringResource(R.string.mov_bili_parts_all_count, allParts.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { showPartsPicker = true }) {
                                Text(stringResource(R.string.mov_bili_parts_pick_btn))
                            }
                        }
                    }
                }
            }
        } else null,
        onDismissRequest = onDismissRequest,
        onCreateAndExport = { name -> performCreate(name) },
        onExportToPlaylist = { playlist -> performAdd(playlist) },
    )
}
