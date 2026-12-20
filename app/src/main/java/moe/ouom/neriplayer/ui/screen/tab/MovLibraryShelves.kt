package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.catalog.ClassicalBiliFolderFilter
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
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
    query: String
) {
    val context = LocalContext.current
    val repo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val saved by repo.favorites.collectAsStateWithLifecycle()
    val local = stringResource(R.string.library_tab_local)
    val bili = stringResource(R.string.mov_bili)
    val netease = stringResource(R.string.library_tab_netease)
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

@Composable
internal fun MovOfflineShelf(
    playlists: List<LocalPlaylist>,
    query: String,
    onPlay: (List<SongItem>, Int) -> Unit,
    onImport: () -> Unit,
    onManageDownloads: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val catalog by GlobalDownloadManager.downloadedSongs.collectAsStateWithLifecycle()
    val downloads by produceState<List<moe.ouom.neriplayer.core.download.DownloadedSong>?>(null, catalog) {
        value = withContext(Dispatchers.IO) { catalog.filter(LibraryDownloadEvidence(context)::confirmed) }
    }
    LaunchedEffect(context) { GlobalDownloadManager.refreshDownloadedSongsForManager(context) }
    val imports = remember(context, playlists) { LocalFilesPlaylist.firstOrNull(playlists, context)?.songs.orEmpty() }
    val sourceRows = remember(imports, downloads) { imports + downloads.orEmpty().map { it.toPlaybackSongItem() } }
    val verified = rememberOfflinePlaybackCopies(sourceRows, imports, downloads.orEmpty(), true)
    val songs = remember(verified, sourceRows) { sourceRows.mapNotNull { verified?.get(it) }.distinctBy(SongItem::stableKey) }
    val filteredSongs = remember(songs, query) {
        songs.filter {
            query.isBlank() || it.displayName().contains(query.trim(), true) || it.displayArtist().contains(query.trim(), true)
        }
    }
    val importIds = remember(imports) { imports.mapTo(mutableSetOf(), SongItem::stableKey) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End
        ) {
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
        LazyColumn(
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = LocalMiniPlayerHeight.current + 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (downloads == null || verified == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (filteredSongs.isEmpty()) item {
                Text(
                    text = stringResource(R.string.mov_empty_library),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
            items(filteredSongs.size, key = { filteredSongs[it].stableKey() }) { index ->
                val song = filteredSongs[index]
                val origin = if (song.stableKey() in importIds) stringResource(R.string.mov_file) else when (song.channelId?.lowercase()) {
                    "bilibili" -> stringResource(R.string.mov_bili)
                    "netease" -> stringResource(R.string.library_tab_netease)
                    "youtubemusic", "youtube" -> "YouTube"
                    else -> null
                }
                CollectionRow(
                    title = song.displayName(),
                    subtitle = listOfNotNull(origin, song.displayArtist().takeIf { it.isNotBlank() }).joinToString(" · "),
                    cover = song.customCoverUrl ?: song.coverUrl,
                    offline = true,
                    isSong = true
                ) { onPlay(filteredSongs, index) }
            }
        }
    }
}
