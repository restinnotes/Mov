package moe.ouom.neriplayer.ui.screen.tab

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.QqCollection
import moe.ouom.neriplayer.core.classical.catalog.ClassicalBiliFolderFilter
import moe.ouom.neriplayer.core.classical.local.LocalTrackOrganizer
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.core.player.download.AudioDownloadManager
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.download.ActiveDownloadTaskList
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.screen.playlist.rememberOfflinePlaybackCopies
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.LibraryUiState
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.toBiliPlaylist
import moe.ouom.neriplayer.util.format.formatFileSize
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

private val ShelfCardShape = RoundedCornerShape(12.dp)

private data class ShelfRow(
    val key: String,
    val title: String,
    val cover: String?,
    val tag: String,
    val trackCount: Int,
    val open: () -> Unit
)

@Composable
private fun CollectionRow(
    title: String,
    subtitle: String,
    cover: String?,
    offline: Boolean,
    isSong: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Card(
        shape = ShelfCardShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(ShelfCardShape)
            .clickable(onClick = onClick)
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                if (!cover.isNullOrBlank()) {
                    AsyncImage(
                        model = fastScrollableImageRequest(context, cover, sizePx = 192, offlineMode = offline),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSong) Icons.Outlined.MusicNote else Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            },
            headlineContent = {
                Text(
                    text = title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            supportingContent = subtitle.takeIf { it.isNotBlank() }?.let { text ->
                {
                    Text(
                        text = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }
}

@Composable
internal fun MovAllCollections(
    ui: LibraryUiState,
    youtubeEnabled: Boolean,
    offlineMode: Boolean,
    listState: LazyListState,
    onLocal: (LocalPlaylist) -> Unit,
    onBili: (BiliPlaylist) -> Unit,
    onNetease: (PlaylistSummary) -> Unit,
    onAlbum: (AlbumSummary) -> Unit,
    onYoutube: (YouTubeMusicPlaylist) -> Unit,
    scope: LibraryTab,
    query: String,
    qqPlaylists: List<QqCollection>,
    onQq: (QqCollection) -> Unit
) {
    val context = LocalContext.current
    val repo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val saved by repo.favorites.collectAsStateWithLifecycle()
    val local = stringResource(R.string.library_tab_local)
    val bili = stringResource(R.string.mov_bili)
    val netease = stringResource(R.string.library_tab_netease)
    val qq = stringResource(R.string.qq_source)
    var showHiddenBili by rememberSaveable { mutableStateOf(false) }

    val biliFolderCandidates = remember(ui.biliPlaylists, saved) {
        buildList {
            ui.biliPlaylists.forEach { p ->
                add(Triple("bili:${p.kind}:${p.mediaId}", p.title, p.mediaId to p.kind))
            }
            saved.filterNot { it.isDeleted }.filter { it.source == "bili" }.forEach { f ->
                val p = f.toBiliPlaylist()
                add(Triple("bili:${p.kind}:${p.mediaId}", f.name, p.mediaId to p.kind))
            }
        }.distinctBy { it.first }
    }
    val excludedBiliKeys by produceState<Set<String>>(
        initialValue = biliFolderCandidates
            .filter { (_, title, _) -> ClassicalBiliFolderFilter.isObviouslyNonClassical(title) }
            .mapTo(hashSetOf()) { it.first },
        biliFolderCandidates
    ) {
        value = withContext(Dispatchers.IO) {
            biliFolderCandidates.mapNotNull { (key, title, idAndKind) ->
                val (mediaId, kind) = idAndKind
                val cachedTitles = when (kind) {
                    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind.CREATED_FAVORITE,
                    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind.COLLECTED_FAVORITE ->
                        AppContainer.biliFavoriteFolderCacheRepo.read(mediaId)?.videos.orEmpty().map { it.title }
                    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind.COLLECTION,
                    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind.SERIES ->
                        AppContainer.biliArchiveCacheRepo.read(mediaId, kind.name)?.videos.orEmpty().map { it.title }
                }
                if (ClassicalBiliFolderFilter.isObviouslyNonClassical(title, cachedTitles)) key else null
            }.toHashSet()
        }
    }

    val allRows = buildList {
        ui.localPlaylists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) }.forEach { p ->
            val name = SystemLocalPlaylists.resolve(p.id, p.name, context)?.currentName ?: p.name
            add(ShelfRow("local:${p.id}", name, p.customCoverUrl ?: p.songs.firstOrNull()?.coverUrl, local, p.songs.size) { onLocal(p) })
        }
        ui.biliPlaylists.forEach { p ->
            add(ShelfRow("bili:${p.kind}:${p.mediaId}", p.title, p.coverUrl, bili, p.count) { onBili(p) })
        }
        ui.neteasePlaylists.forEach { p ->
            add(ShelfRow("netease:${p.id}", p.name, p.picUrl, netease, p.trackCount) { onNetease(p) })
        }
        ui.neteaseAlbums.forEach { p ->
            add(ShelfRow("neteaseAlbum:${p.id}", p.name, p.picUrl, netease, p.size) { onAlbum(p) })
        }
        if (scope == LibraryTab.COLLECTION || scope == LibraryTab.QQMUSIC) {
            qqPlaylists.forEach { p ->
                add(ShelfRow("qq:${p.key}", p.title, p.cover, qq, p.count) { onQq(p) })
            }
        }
        saved.filterNot { it.isDeleted }.forEach { f ->
            when (f.source) {
                "bili" -> {
                    val p = f.toBiliPlaylist()
                    add(ShelfRow("bili:${p.kind}:${p.mediaId}", f.name, f.coverUrl, bili, f.trackCount) { onBili(p) })
                }
                "netease" -> add(ShelfRow("netease:${f.id}", f.name, f.coverUrl, netease, f.trackCount) {
                    onNetease(PlaylistSummary(f.id, f.name, f.coverUrl.orEmpty(), 0, f.trackCount))
                })
                "neteaseAlbum" -> add(ShelfRow("neteaseAlbum:${f.id}", f.name, f.coverUrl, netease, f.trackCount) {
                    onAlbum(AlbumSummary(f.id, f.name, f.coverUrl.orEmpty(), f.trackCount))
                })
            }
        }
    }.distinctBy { it.key }.filter {
        (when (scope) {
            LibraryTab.BILI -> it.key.startsWith("bili:")
            LibraryTab.QQMUSIC -> it.key.startsWith("qq:")
            LibraryTab.NETEASE -> it.key.startsWith("netease:") || it.key.startsWith("neteaseAlbum:")
            else -> true
        }) && (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true))
    }
    val hiddenNonClassicalBili = remember(allRows, excludedBiliKeys, query) {
        if (query.isNotBlank()) emptyList()
        else allRows.filter { it.key in excludedBiliKeys }
    }
    val rows = remember(allRows, excludedBiliKeys, query) {
        if (query.isNotBlank()) allRows
        else allRows.filterNot { it.key in excludedBiliKeys }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = LocalMiniPlayerHeight.current + 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (rows.isEmpty() && hiddenNonClassicalBili.isEmpty()) item {
            val error = when (scope) {
                LibraryTab.BILI -> ui.biliError
                LibraryTab.NETEASE -> ui.neteaseError
                else -> null
            }
            val message = if (query.isNotBlank()) stringResource(R.string.mov_empty_library) else error?.takeIf { it.isNotBlank() }
                ?: if (scope == LibraryTab.NETEASE && !ui.neteaseLoggedIn) stringResource(R.string.mov_netease_logged_out)
                else stringResource(R.string.mov_empty_library)
            Box(
                modifier = Modifier
                    .fillParentMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        items(rows, key = { it.key }) { row ->
            val countText = row.trackCount.takeIf { it > 0 }?.let {
                pluralStringResource(R.plurals.library_song_count, it, it)
            }
            val subtitle = listOfNotNull(
                countText,
                row.tag.takeIf { scope == LibraryTab.COLLECTION || countText == null }
            ).joinToString(" · ")
            CollectionRow(row.title, subtitle, row.cover, offlineMode, onClick = row.open)
        }
        if (scope == LibraryTab.BILI && hiddenNonClassicalBili.isNotEmpty()) {
            item(key = "bili-hidden-non-classical-toggle") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.library_bili_hidden_non_classical, hiddenNonClassicalBili.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { showHiddenBili = !showHiddenBili }) {
                        Text(
                            stringResource(
                                if (showHiddenBili) R.string.library_bili_hide_hidden
                                else R.string.library_bili_show_hidden
                            )
                        )
                    }
                }
            }
            if (showHiddenBili) {
                items(hiddenNonClassicalBili, key = { "hidden:${it.key}" }) { row ->
                    val countText = row.trackCount.takeIf { it > 0 }?.let {
                        pluralStringResource(R.plurals.library_song_count, it, it)
                    }
                    val subtitle = listOfNotNull(countText, row.tag.takeIf { countText == null }).joinToString(" · ")
                    CollectionRow(row.title, subtitle, row.cover, offlineMode, onClick = row.open)
                }
            }
        }
    }
}

internal enum class OfflineSourceFilter {
    ALL,
    BILIBILI,
    NETEASE,
    QQ,
    YOUTUBE,
    LOCAL,
    OTHER
}

internal data class OfflineShelfEntry(
    val key: String,
    val song: SongItem,
    val source: OfflineSourceFilter,
    val downloadedSong: DownloadedSong?,
    val isImported: Boolean,
    val fileSize: Long,
    val timestamp: Long
)

internal fun resolveOfflineSourceFilter(
    song: SongItem,
    isImported: Boolean,
    downloadedSong: DownloadedSong? = null
): OfflineSourceFilter {
    if (isImported && downloadedSong == null) return OfflineSourceFilter.LOCAL
    val rawChannel = downloadedSong?.sourceChannelId?.trim()?.takeIf { it.isNotEmpty() }
        ?: song.channelId?.trim()?.takeIf { it.isNotEmpty() }
    return when (rawChannel?.lowercase()) {
        "bilibili" -> OfflineSourceFilter.BILIBILI
        "netease" -> OfflineSourceFilter.NETEASE
        "qq" -> OfflineSourceFilter.QQ
        "youtube", "youtubemusic" -> OfflineSourceFilter.YOUTUBE
        "local" -> OfflineSourceFilter.LOCAL
        else -> when {
            downloadedSong?.album?.startsWith("Bilibili", ignoreCase = true) == true ||
                song.album.startsWith("Bilibili", ignoreCase = true) -> OfflineSourceFilter.BILIBILI
            isImported -> OfflineSourceFilter.LOCAL
            else -> OfflineSourceFilter.OTHER
        }
    }
}

@Composable
private fun offlineSourceLabel(source: OfflineSourceFilter): String = when (source) {
    OfflineSourceFilter.ALL -> stringResource(R.string.mov_library_all)
    OfflineSourceFilter.BILIBILI -> stringResource(R.string.mov_bili)
    OfflineSourceFilter.NETEASE -> stringResource(R.string.library_tab_netease)
    OfflineSourceFilter.QQ -> stringResource(R.string.qq_source)
    OfflineSourceFilter.YOUTUBE -> "YouTube"
    OfflineSourceFilter.LOCAL -> stringResource(R.string.local_files)
    OfflineSourceFilter.OTHER -> stringResource(R.string.mov_offline_source_other)
}

private data class PendingOfflinePlaylistExport(
    val songs: List<SongItem>,
    val initialName: String = ""
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OfflineSongRow(
    entry: OfflineShelfEntry,
    subtitle: String,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueueEnd: () -> Unit,
    onExportSingle: () -> Unit,
    onShare: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val song = entry.song
    val cover = song.customCoverUrl ?: song.coverUrl
    var rowMenuExpanded by remember(entry.key) { mutableStateOf(false) }

    Card(
        shape = ShelfCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                Color.Transparent
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(ShelfCardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectionMode) {
                        Checkbox(checked = selected, onCheckedChange = { onClick() })
                    }
                    if (!cover.isNullOrBlank()) {
                        AsyncImage(
                            model = fastScrollableImageRequest(context, cover, sizePx = 192, offlineMode = true),
                            contentDescription = song.displayName(),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            },
            headlineContent = {
                Text(
                    text = song.displayName(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            supportingContent = subtitle.takeIf { it.isNotBlank() }?.let { text ->
                {
                    Text(
                        text = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            trailingContent = if (!selectionMode) {
                {
                    Box {
                        HapticIconButton(onClick = { rowMenuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_actions),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = rowMenuExpanded,
                            onDismissRequest = { rowMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.local_playlist_play_next)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, contentDescription = null)
                                },
                                onClick = {
                                    rowMenuExpanded = false
                                    onPlayNext()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.playlist_add_to_end)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null)
                                },
                                onClick = {
                                    rowMenuExpanded = false
                                    onAddToQueueEnd()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.mov_offline_save_playlist)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                                },
                                onClick = {
                                    rowMenuExpanded = false
                                    onExportSingle()
                                }
                            )
                            if (onShare != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_share)) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Share, contentDescription = null)
                                    },
                                    onClick = {
                                        rowMenuExpanded = false
                                        onShare()
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(
                                            if (entry.downloadedSong != null) {
                                                R.string.mov_offline_delete_download_action
                                            } else {
                                                R.string.mov_offline_remove_import_action
                                            }
                                        ),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    rowMenuExpanded = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            } else {
                null
            }
        )
    }
}

@Composable
internal fun MovOfflineShelf(
    playlists: List<LocalPlaylist>,
    query: String,
    onPlay: (List<SongItem>, Int) -> Unit,
    onPlayNext: (SongItem) -> Unit,
    onAddToQueueEnd: (SongItem) -> Unit,
    onImport: () -> Unit,
    onBrowseLegacyDownloads: (() -> Unit)? = null
) {
    val uiContext = LocalContext.current
    val context = uiContext.applicationContext
    val scope = rememberCoroutineScope()
    val repo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    val catalog by GlobalDownloadManager.downloadedSongs.collectAsStateWithLifecycle()
    val isRefreshing by GlobalDownloadManager.isRefreshing.collectAsStateWithLifecycle()
    val downloadTasks by GlobalDownloadManager.downloadTasks.collectAsStateWithLifecycle()
    val taskSummary by GlobalDownloadManager.downloadTaskSummary.collectAsStateWithLifecycle()
    val activeDownloadOperations by GlobalDownloadManager.activeDownloadOperationsFlow.collectAsStateWithLifecycle()
    val batchDownloadProgress by AudioDownloadManager.batchProgressFlow.collectAsStateWithLifecycle()

    val downloads by produceState<List<DownloadedSong>?>(null, catalog) {
        value = withContext(Dispatchers.IO) { catalog.filter(LibraryDownloadEvidence(context)::confirmed) }
    }
    LaunchedEffect(context) { GlobalDownloadManager.refreshDownloadedSongsForManager(context) }

    val imports = remember(context, playlists) { LocalFilesPlaylist.firstOrNull(playlists, context)?.songs.orEmpty() }
    val importIds = remember(imports) { imports.mapTo(mutableSetOf(), SongItem::stableKey) }
    val orderedDownloadPairs = remember(downloads) {
        downloads.orEmpty()
            .sortedByDescending { it.downloadTime }
            .map { dl -> dl to dl.toPlaybackSongItem() }
    }
    val sourceRows = remember(imports, orderedDownloadPairs) {
        orderedDownloadPairs.map { it.second } + imports
    }
    val verified = rememberOfflinePlaybackCopies(sourceRows, imports, downloads.orEmpty(), true)

    val allEntries = remember(verified, orderedDownloadPairs, imports, importIds) {
        if (verified == null) {
            emptyList()
        } else {
            val seenStableKeys = HashSet<String>()
            buildList {
                for ((dl, rawSong) in orderedDownloadPairs) {
                    val playable = verified[rawSong] ?: continue
                    val stable = playable.stableKey()
                    if (!seenStableKeys.add(stable)) continue
                    val isImp = stable in importIds
                    add(
                        OfflineShelfEntry(
                            key = "dl:${dl.deletionIdentity()}",
                            song = playable,
                            source = resolveOfflineSourceFilter(playable, isImp, dl),
                            downloadedSong = dl,
                            isImported = isImp,
                            fileSize = dl.fileSize,
                            timestamp = dl.downloadTime
                        )
                    )
                }
                for (imp in imports) {
                    val playable = verified[imp] ?: continue
                    val stable = playable.stableKey()
                    if (!seenStableKeys.add(stable)) continue
                    add(
                        OfflineShelfEntry(
                            key = "imp:$stable",
                            song = playable,
                            source = resolveOfflineSourceFilter(playable, isImported = true, downloadedSong = null),
                            downloadedSong = null,
                            isImported = true,
                            fileSize = 0L,
                            timestamp = 0L
                        )
                    )
                }
            }
        }
    }

    var sourceFilter by rememberSaveable { mutableStateOf(OfflineSourceFilter.ALL) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }
    var pendingExport by remember { mutableStateOf<PendingOfflinePlaylistExport?>(null) }
    var pendingDeleteEntries by remember { mutableStateOf<List<OfflineShelfEntry>>(emptyList()) }

    val sourceCounts = remember(allEntries) {
        val counts = LinkedHashMap<OfflineSourceFilter, Int>()
        for (entry in allEntries) {
            counts[entry.source] = (counts[entry.source] ?: 0) + 1
        }
        counts
    }
    val availableSources = remember(sourceCounts) {
        listOf(
            OfflineSourceFilter.BILIBILI,
            OfflineSourceFilter.NETEASE,
            OfflineSourceFilter.QQ,
            OfflineSourceFilter.YOUTUBE,
            OfflineSourceFilter.LOCAL,
            OfflineSourceFilter.OTHER
        ).filter { (sourceCounts[it] ?: 0) > 0 }
    }

    LaunchedEffect(availableSources, sourceFilter) {
        if (sourceFilter != OfflineSourceFilter.ALL && sourceFilter !in availableSources) {
            sourceFilter = OfflineSourceFilter.ALL
        }
    }

    val filteredEntries = remember(allEntries, sourceFilter, query) {
        val trimmed = query.trim()
        allEntries.filter { entry ->
            (sourceFilter == OfflineSourceFilter.ALL || entry.source == sourceFilter) &&
                (trimmed.isBlank() ||
                    entry.song.displayName().contains(trimmed, ignoreCase = true) ||
                    entry.song.displayArtist().contains(trimmed, ignoreCase = true) ||
                    LocalTrackOrganizer.albumOrFolderGroupLabel(entry.song)?.contains(trimmed, ignoreCase = true) == true)
        }
    }

    LaunchedEffect(allEntries, selectionMode) {
        if (!selectionMode) return@LaunchedEffect
        val validKeys = allEntries.mapTo(mutableSetOf()) { it.key }
        val next = selectedKeys.intersect(validKeys)
        if (validKeys.isEmpty()) {
            selectionMode = false
            selectedKeys = emptySet()
        } else if (next != selectedKeys) {
            selectedKeys = next
        }
    }

    val playQueue = remember(filteredEntries) { filteredEntries.map { it.song } }
    val totalBytes = remember(filteredEntries) { filteredEntries.sumOf { it.fileSize } }
    val exportablePlaylists = remember(playlists, context) {
        playlists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) }
    }
    val hasActiveDownloads = taskSummary.hasPendingTasks || activeDownloadOperations

    fun toggleSelect(entry: OfflineShelfEntry) {
        selectedKeys = if (entry.key in selectedKeys) selectedKeys - entry.key else selectedKeys + entry.key
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedKeys = emptySet()
    }

    fun performDelete(targets: List<OfflineShelfEntry>) {
        if (targets.isEmpty()) return
        val downloadsToDelete = targets.mapNotNull { it.downloadedSong }.distinctBy { it.deletionIdentity() }
        val importsToRemove = targets.filter { it.isImported }.map { it.song }
        scope.launch {
            var deletedDownloadsCount = 0
            var failedDownloadsCount = 0
            var removedImportsCount = 0
            withContext(NonCancellable + Dispatchers.IO) {
                if (downloadsToDelete.isNotEmpty()) {
                    val result = GlobalDownloadManager.deleteDownloadedSongsWithResult(context, downloadsToDelete)
                    deletedDownloadsCount = result.deletedSongs.size
                    failedDownloadsCount = result.failedSongs.size
                }
                if (importsToRemove.isNotEmpty()) {
                    val removed = repo.removeSongsFromPlaylistByIdentityWithResult(
                        LocalFilesPlaylist.SYSTEM_ID,
                        importsToRemove
                    )
                    removedImportsCount = removed.size
                }
            }
            val message = when {
                downloadsToDelete.isNotEmpty() && failedDownloadsCount > 0 -> {
                    if (deletedDownloadsCount == 0) {
                        uiContext.getString(R.string.local_files_delete_downloaded_failed)
                    } else {
                        uiContext.getString(
                            R.string.local_files_delete_downloaded_partial,
                            deletedDownloadsCount,
                            failedDownloadsCount
                        )
                    }
                }
                deletedDownloadsCount > 0 -> {
                    uiContext.resources.getQuantityString(
                        R.plurals.local_files_delete_downloaded_success,
                        deletedDownloadsCount,
                        deletedDownloadsCount
                    )
                }
                removedImportsCount > 0 -> {
                    uiContext.getString(R.string.mov_offline_removed_imports, removedImportsCount)
                }
                else -> uiContext.getString(R.string.local_files_delete_downloaded_failed)
            }
            Toast.makeText(uiContext, message, Toast.LENGTH_SHORT).show()
            if (selectionMode) exitSelectionMode()
        }
    }

    BackHandler(enabled = selectionMode) { exitSelectionMode() }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            val visibleKeys = remember(filteredEntries) { filteredEntries.map { it.key }.toSet() }
            val allSelected = visibleKeys.isNotEmpty() && visibleKeys.all { it in selectedKeys }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = pluralStringResource(
                        R.plurals.common_selected_count,
                        selectedKeys.size,
                        selectedKeys.size
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HapticIconButton(
                        onClick = {
                            selectedKeys = if (allSelected) emptySet() else visibleKeys
                        }
                    ) {
                        Icon(
                            if (allSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                            contentDescription = stringResource(
                                if (allSelected) R.string.action_deselect_all else R.string.action_select_all
                            )
                        )
                    }
                    HapticIconButton(
                        enabled = selectedKeys.isNotEmpty(),
                        onClick = {
                            val chosen = filteredEntries.filter { it.key in selectedKeys }.map { it.song }
                            if (chosen.isNotEmpty()) {
                                pendingExport = PendingOfflinePlaylistExport(songs = chosen)
                            }
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = stringResource(R.string.mov_offline_save_playlist)
                        )
                    }
                    HapticIconButton(
                        enabled = selectedKeys.isNotEmpty(),
                        onClick = {
                            val chosen = filteredEntries.filter { it.key in selectedKeys }
                            if (chosen.isNotEmpty()) {
                                pendingDeleteEntries = chosen
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.download_delete_selected),
                            tint = if (selectedKeys.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        )
                    }
                    HapticIconButton(onClick = { exitSelectionMode() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_exit_select))
                    }
                }
            }
        } else {
            if (availableSources.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = sourceFilter == OfflineSourceFilter.ALL,
                        onClick = { sourceFilter = OfflineSourceFilter.ALL },
                        label = { Text("${stringResource(R.string.mov_library_all)} (${allEntries.size})") }
                    )
                    availableSources.forEach { source ->
                        val count = sourceCounts[source] ?: 0
                        FilterChip(
                            selected = sourceFilter == source,
                            onClick = { sourceFilter = source },
                            label = { Text("${offlineSourceLabel(source)} ($count)") }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val countLabel = pluralStringResource(
                    R.plurals.library_song_count,
                    filteredEntries.size,
                    filteredEntries.size
                )
                val summary = if (totalBytes > 0L) {
                    "$countLabel · ${formatFileSize(totalBytes)}"
                } else {
                    countLabel
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                HapticIconButton(
                    onClick = { GlobalDownloadManager.refreshDownloadedSongsForManager(context) }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.action_refresh)
                    )
                }
                if (filteredEntries.isNotEmpty()) {
                    HapticIconButton(
                        onClick = {
                            pendingExport = PendingOfflinePlaylistExport(songs = playQueue)
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = stringResource(R.string.mov_offline_save_playlist)
                        )
                    }
                    HapticIconButton(onClick = { selectionMode = true }) {
                        Icon(
                            Icons.Filled.CheckBoxOutlineBlank,
                            contentDescription = stringResource(R.string.action_multi_select)
                        )
                    }
                }
                HapticIconButton(onClick = onImport) {
                    Icon(Icons.Outlined.Add, stringResource(R.string.mov_import_audio))
                }
            }
        }

        if (isRefreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = LocalMiniPlayerHeight.current + 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (hasActiveDownloads) {
                item(key = "active-downloads") {
                    Card(
                        shape = ShelfCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.download_progress),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val progressSubtitle = batchDownloadProgress?.let { progress ->
                                        stringResource(
                                            R.string.download_progress_format,
                                            progress.completedSongs,
                                            progress.totalSongs
                                        )
                                    } ?: pluralStringResource(
                                        R.plurals.download_tasks_count,
                                        taskSummary.pendingTaskCount,
                                        taskSummary.pendingTaskCount
                                    )
                                    Text(
                                        text = progressSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (taskSummary.pendingTaskCount > 0) {
                                    HapticTextButton(
                                        onClick = { GlobalDownloadManager.cancelAllDownloadTasks() }
                                    ) {
                                        Text(
                                            text = stringResource(R.string.mov_offline_cancel_all_downloads),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                            ActiveDownloadTaskList(
                                tasks = downloadTasks,
                                maxHeight = 200.dp
                            )
                            if (taskSummary.queuedTaskCount > 0) {
                                Text(
                                    text = "${stringResource(R.string.download_queued_status)} · ${
                                        pluralStringResource(
                                            R.plurals.download_tasks_count,
                                            taskSummary.queuedTaskCount,
                                            taskSummary.queuedTaskCount
                                        )
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (downloads != null && onBrowseLegacyDownloads != null && downloads!!.size < catalog.size) {
                item(key = "legacy-downloads-hint") {
                    HapticTextButton(
                        onClick = onBrowseLegacyDownloads,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(stringResource(R.string.library_legacy_files_hint))
                    }
                }
            }

            if (downloads == null || verified == null) {
                item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else if (filteredEntries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.mov_empty_library),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                items(filteredEntries.size, key = { filteredEntries[it].key }) { index ->
                    val entry = filteredEntries[index]
                    val song = entry.song
                    val originLabel = offlineSourceLabel(entry.source)
                    val sizeLabel = entry.fileSize.takeIf { it > 0L }?.let { formatFileSize(it) }
                    val albumLabel = LocalTrackOrganizer.albumOrFolderGroupLabel(song)
                    val artistLabel = song.displayArtist().takeIf { it.isNotBlank() && it != albumLabel }
                    val subtitle = listOfNotNull(
                        originLabel,
                        sizeLabel,
                        artistLabel ?: albumLabel
                    ).joinToString(" · ")
                    OfflineSongRow(
                        entry = entry,
                        subtitle = subtitle,
                        selectionMode = selectionMode,
                        selected = entry.key in selectedKeys,
                        onClick = {
                            if (selectionMode) toggleSelect(entry) else onPlay(playQueue, index)
                        },
                        onLongClick = {
                            if (!selectionMode) {
                                selectionMode = true
                                selectedKeys = setOf(entry.key)
                            } else {
                                toggleSelect(entry)
                            }
                        },
                        onPlayNext = { onPlayNext(song) },
                        onAddToQueueEnd = { onAddToQueueEnd(song) },
                        onExportSingle = {
                            pendingExport = PendingOfflinePlaylistExport(songs = listOf(song))
                        },
                        onShare = if (song.isLocalSong()) {
                            {
                                scope.launch {
                                    val shared = runCatching {
                                        LocalMediaSupport.shareSongFile(uiContext, song)
                                    }.getOrElse { false }
                                    if (!shared) {
                                        Toast.makeText(
                                            uiContext,
                                            uiContext.getString(R.string.local_song_share_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        } else {
                            null
                        },
                        onDelete = { pendingDeleteEntries = listOf(entry) }
                    )
                }
            }
        }
    }

    if (pendingDeleteEntries.isNotEmpty()) {
        val targets = pendingDeleteEntries
        val downloadTargets = targets.filter { it.downloadedSong != null }
        val importOnlyTargets = targets.filter { it.downloadedSong == null && it.isImported }
        val titleText = when {
            downloadTargets.isNotEmpty() -> stringResource(R.string.local_files_delete_downloaded_title)
            else -> stringResource(R.string.mov_offline_remove_import_title)
        }
        val bodyText = when {
            targets.size == 1 && downloadTargets.size == 1 ->
                stringResource(R.string.download_delete_confirm, targets.first().song.displayName())
            targets.size == 1 && importOnlyTargets.size == 1 ->
                stringResource(R.string.mov_offline_remove_import_confirm, targets.first().song.displayName())
            downloadTargets.isNotEmpty() && importOnlyTargets.isNotEmpty() ->
                stringResource(
                    R.string.mov_offline_remove_mixed_confirm,
                    downloadTargets.size,
                    importOnlyTargets.size
                )
            downloadTargets.isNotEmpty() ->
                stringResource(R.string.local_files_delete_downloaded_confirm, downloadTargets.size)
            else ->
                stringResource(R.string.mov_offline_remove_imports_confirm, importOnlyTargets.size)
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteEntries = emptyList() },
            title = { Text(titleText) },
            text = { Text(bodyText) },
            confirmButton = {
                HapticTextButton(
                    onClick = {
                        pendingDeleteEntries = emptyList()
                        performDelete(targets)
                    }
                ) {
                    Text(
                        text = if (targets.size > 1) {
                            stringResource(R.string.local_playlist_delete_count, targets.size)
                        } else {
                            stringResource(R.string.action_delete)
                        },
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                HapticTextButton(onClick = { pendingDeleteEntries = emptyList() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    pendingExport?.let { request ->
        PlaylistExportSheet(
            title = stringResource(R.string.mov_offline_save_playlist),
            playlists = exportablePlaylists,
            selectedCount = request.songs.size,
            initialNewName = request.initialName,
            onDismissRequest = { pendingExport = null },
            onCreateAndExport = { name ->
                val songsToExport = request.songs
                pendingExport = null
                scope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromOfflineShelf",
                    onResult = { result ->
                        val msg = result.getOrNull()?.let { created ->
                            uiContext.getString(
                                R.string.mov_offline_saved_playlist_created,
                                created.name,
                                created.songs.size
                            )
                        } ?: uiContext.getString(R.string.mov_offline_saved_playlist_failed)
                        Toast.makeText(uiContext, msg, Toast.LENGTH_SHORT).show()
                        if (result.isSuccess && selectionMode) exitSelectionMode()
                    }
                ) {
                    repo.createPlaylistWithPreparedSongs(name, songsToExport)
                }
            },
            onExportToPlaylist = { target ->
                val songsToExport = request.songs
                pendingExport = null
                scope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromOfflineShelf",
                    onResult = { result ->
                        val msg = result.getOrNull()?.let { addResult ->
                            if (addResult.addedCount > 0) {
                                uiContext.getString(
                                    R.string.mov_offline_saved_playlist_added,
                                    target.name,
                                    addResult.addedCount
                                )
                            } else {
                                uiContext.getString(R.string.mov_offline_saved_playlist_no_new, target.name)
                            }
                        } ?: uiContext.getString(R.string.mov_offline_saved_playlist_failed)
                        Toast.makeText(uiContext, msg, Toast.LENGTH_SHORT).show()
                        if (result.isSuccess && selectionMode) exitSelectionMode()
                    }
                ) {
                    repo.addPreparedSongsToPlaylistWithResult(target.id, songsToExport)
                }
            }
        )
    }
}
