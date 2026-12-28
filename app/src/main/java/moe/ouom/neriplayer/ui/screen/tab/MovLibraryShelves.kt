package moe.ouom.neriplayer.ui.screen.tab

import android.widget.Toast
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
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.QqCollection
import moe.ouom.neriplayer.core.classical.catalog.ClassicalBiliFolderFilter
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.local.LocalTrackOrganizer
import moe.ouom.neriplayer.core.classical.local.LocalTrackSortHint
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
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
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.screen.playlist.rememberOfflinePlaybackCopies
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.LibraryUiState
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.toBiliPlaylist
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

private enum class OfflineShelfViewMode {
    ALL,
    CLASSICAL,
    ALBUM
}

private data class PendingOfflinePlaylistExport(
    val songs: List<SongItem>,
    val initialName: String = ""
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OfflineSongRow(
    song: SongItem,
    subtitle: String,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val cover = song.customCoverUrl ?: song.coverUrl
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
            }
        )
    }
}

@Composable
internal fun MovOfflineShelf(
    playlists: List<LocalPlaylist>,
    query: String,
    onPlay: (List<SongItem>, Int) -> Unit,
    onImport: () -> Unit,
    onManageDownloads: () -> Unit
) {
    val uiContext = LocalContext.current
    val context = uiContext.applicationContext
    val scope = rememberCoroutineScope()
    val repo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    val catalog by GlobalDownloadManager.downloadedSongs.collectAsStateWithLifecycle()
    val downloads by produceState<List<moe.ouom.neriplayer.core.download.DownloadedSong>?>(null, catalog) {
        value = withContext(Dispatchers.IO) { catalog.filter(LibraryDownloadEvidence(context)::confirmed) }
    }
    LaunchedEffect(context) { GlobalDownloadManager.refreshDownloadedSongsForManager(context) }
    val imports = remember(context, playlists) { LocalFilesPlaylist.firstOrNull(playlists, context)?.songs.orEmpty() }
    val sourceRows = remember(imports, downloads) { imports + downloads.orEmpty().map { it.toPlaybackSongItem() } }
    val verified = rememberOfflinePlaybackCopies(sourceRows, imports, downloads.orEmpty(), true)
    val rawSongs = remember(verified, sourceRows) { sourceRows.mapNotNull { verified?.get(it) }.distinctBy(SongItem::stableKey) }

    var viewMode by rememberSaveable { mutableStateOf(OfflineShelfViewMode.ALL) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }
    var pendingExport by remember { mutableStateOf<PendingOfflinePlaylistExport?>(null) }

    val sortHints by produceState<Map<String, LocalTrackSortHint>>(emptyMap(), rawSongs) {
        if (rawSongs.isEmpty() || rawSongs.size > 250) {
            value = emptyMap()
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val map = HashMap<String, LocalTrackSortHint>()
            for (song in rawSongs) {
                if (!LocalSongSupport.isLocalSong(song, context)) continue
                val details = runCatching { LocalMediaSupport.inspectMetadataOnly(context, song) }.getOrNull() ?: continue
                if (details.discNumber != null || details.trackNumber != null) {
                    map[song.stableKey()] = LocalTrackSortHint(
                        discNumber = details.discNumber,
                        trackNumber = details.trackNumber
                    )
                }
            }
            map
        }
    }

    val recognitions by produceState<Map<String, RecordingRecognition>>(emptyMap(), rawSongs, viewMode) {
        if (viewMode != OfflineShelfViewMode.CLASSICAL || rawSongs.isEmpty()) {
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val map = HashMap<String, RecordingRecognition>(rawSongs.size)
            for (song in rawSongs) {
                map[song.stableKey()] = ClassicalCatalog.recognize(
                    context = context,
                    song = song,
                    allowNetwork = false
                )
            }
            map
        }
    }

    val orderedSongs = remember(rawSongs, sortHints, recognitions, viewMode) {
        when (viewMode) {
            OfflineShelfViewMode.CLASSICAL ->
                LocalTrackOrganizer.sortByClassical(rawSongs, recognitions, sortHints)
            OfflineShelfViewMode.ALL,
            OfflineShelfViewMode.ALBUM ->
                LocalTrackOrganizer.sortByAlbumAndTrack(rawSongs, sortHints)
        }
    }

    val filteredSongs = remember(orderedSongs, query, recognitions) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            orderedSongs
        } else {
            orderedSongs.filter { song ->
                val rec = recognitions[song.stableKey()]
                song.displayName().contains(trimmed, true) ||
                    song.displayArtist().contains(trimmed, true) ||
                    LocalTrackOrganizer.albumOrFolderGroupLabel(song)?.contains(trimmed, true) == true ||
                    rec?.composer?.name?.contains(trimmed, true) == true ||
                    rec?.works?.any { it.name.contains(trimmed, true) } == true ||
                    rec?.performers?.any { it.name.contains(trimmed, true) } == true
            }
        }
    }

    val ungroupedTitle = stringResource(R.string.mov_offline_ungrouped)
    val groupedSections = remember(filteredSongs, viewMode, recognitions, sortHints, ungroupedTitle) {
        when (viewMode) {
            OfflineShelfViewMode.ALL -> emptyList()
            OfflineShelfViewMode.ALBUM ->
                LocalTrackOrganizer.groupByAlbumOrFolder(filteredSongs, ungroupedTitle, sortHints)
            OfflineShelfViewMode.CLASSICAL ->
                LocalTrackOrganizer.groupByClassical(filteredSongs, recognitions, ungroupedTitle, sortHints)
        }
    }
    val playQueue = remember(viewMode, filteredSongs, groupedSections) {
        if (viewMode == OfflineShelfViewMode.ALL) {
            filteredSongs
        } else {
            groupedSections.flatMap { it.songs }
        }
    }
    val playIndexByKey = remember(playQueue) {
        playQueue.withIndex().associate { it.value.stableKey() to it.index }
    }

    val importIds = remember(imports) { imports.mapTo(mutableSetOf(), SongItem::stableKey) }
    val exportablePlaylists = remember(playlists, context) {
        playlists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) }
    }
    var menu by remember { mutableStateOf(false) }

    fun toggleSelect(song: SongItem) {
        val key = song.stableKey()
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedKeys = emptySet()
    }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            val visibleKeys = remember(playQueue) { playQueue.map(SongItem::stableKey).toSet() }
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
                            val chosen = playQueue.filter { it.stableKey() in selectedKeys }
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
                    HapticIconButton(onClick = { exitSelectionMode() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_exit_select))
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = viewMode == OfflineShelfViewMode.ALL,
                        onClick = { viewMode = OfflineShelfViewMode.ALL },
                        label = { Text(stringResource(R.string.mov_offline_view_all)) }
                    )
                    FilterChip(
                        selected = viewMode == OfflineShelfViewMode.CLASSICAL,
                        onClick = { viewMode = OfflineShelfViewMode.CLASSICAL },
                        label = { Text(stringResource(R.string.mov_offline_view_classical)) }
                    )
                    FilterChip(
                        selected = viewMode == OfflineShelfViewMode.ALBUM,
                        onClick = { viewMode = OfflineShelfViewMode.ALBUM },
                        label = { Text(stringResource(R.string.mov_offline_view_album)) }
                    )
                }
                if (playQueue.isNotEmpty()) {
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
                Box {
                    HapticIconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.mov_manage_copy))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mov_manage_copy)) },
                            onClick = { menu = false; onManageDownloads() }
                        )
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = LocalMiniPlayerHeight.current + 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (downloads == null || verified == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (playQueue.isEmpty()) item {
                Text(
                    text = stringResource(R.string.mov_empty_library),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            } else if (viewMode == OfflineShelfViewMode.ALL) {
                items(playQueue.size, key = { playQueue[it].stableKey() }) { index ->
                    val song = playQueue[index]
                    val origin = if (song.stableKey() in importIds) stringResource(R.string.mov_file) else when (song.channelId?.lowercase()) {
                        "bilibili" -> stringResource(R.string.mov_bili)
                        "netease" -> stringResource(R.string.library_tab_netease)
                        "youtubemusic", "youtube" -> "YouTube"
                        else -> null
                    }
                    val albumLabel = LocalTrackOrganizer.albumOrFolderGroupLabel(song)
                    val subtitle = listOfNotNull(
                        origin,
                        albumLabel,
                        song.displayArtist().takeIf { it.isNotBlank() && it != albumLabel }
                    ).joinToString(" · ")
                    OfflineSongRow(
                        song = song,
                        subtitle = subtitle,
                        selectionMode = selectionMode,
                        selected = song.stableKey() in selectedKeys,
                        onClick = {
                            if (selectionMode) toggleSelect(song) else onPlay(playQueue, index)
                        },
                        onLongClick = {
                            if (!selectionMode) {
                                selectionMode = true
                                selectedKeys = setOf(song.stableKey())
                            } else {
                                toggleSelect(song)
                            }
                        }
                    )
                }
            } else {
                groupedSections.forEach { group ->
                    item(key = "header:${group.id}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = group.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val countLabel = pluralStringResource(
                                    R.plurals.library_song_count,
                                    group.songs.size,
                                    group.songs.size
                                )
                                val groupSubtitle = listOfNotNull(group.subtitle, countLabel).joinToString(" · ")
                                Text(
                                    text = groupSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HapticIconButton(
                                onClick = {
                                    pendingExport = PendingOfflinePlaylistExport(
                                        songs = group.songs,
                                        initialName = group.title.take(LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
                                    )
                                }
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = stringResource(R.string.mov_offline_save_group_playlist)
                                )
                            }
                        }
                    }
                    items(group.songs, key = { "${group.id}:${it.stableKey()}" }) { song ->
                        val origin = if (song.stableKey() in importIds) stringResource(R.string.mov_file) else when (song.channelId?.lowercase()) {
                            "bilibili" -> stringResource(R.string.mov_bili)
                            "netease" -> stringResource(R.string.library_tab_netease)
                            "youtubemusic", "youtube" -> "YouTube"
                            else -> null
                        }
                        val subtitle = listOfNotNull(
                            origin,
                            song.displayArtist().takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        val queueIdx = playIndexByKey[song.stableKey()] ?: 0
                        OfflineSongRow(
                            song = song,
                            subtitle = subtitle,
                            selectionMode = selectionMode,
                            selected = song.stableKey() in selectedKeys,
                            onClick = {
                                if (selectionMode) toggleSelect(song) else onPlay(playQueue, queueIdx)
                            },
                            onLongClick = {
                                if (!selectionMode) {
                                    selectionMode = true
                                    selectedKeys = setOf(song.stableKey())
                                } else {
                                    toggleSelect(song)
                                }
                            }
                        )
                    }
                }
            }
        }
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
