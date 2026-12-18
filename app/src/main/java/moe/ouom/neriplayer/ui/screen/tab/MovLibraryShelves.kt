package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.*
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.screen.playlist.rememberOfflinePlaybackCopies
import moe.ouom.neriplayer.ui.viewmodel.tab.*
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun MovLibrarySourceRow(tabs: List<LibraryTab>, selected: Int, onSelect: (Int) -> Unit,
                                 refreshEnabled: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, tab ->
                Column(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                    .selectable(i == selected, role = Role.Tab, onClick = { onSelect(i) }).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (tab == LibraryTab.BILI) R.string.mov_bili else tab.labelResId),
                        color = if (i == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Spacer(Modifier.height(3.dp))
                    Spacer(Modifier.width(18.dp).height(2.dp).background(if (i == selected)
                        MaterialTheme.colorScheme.primary else Color.Transparent))
                }
            }
        }
        if (refreshEnabled) IconButton(onClick = onRefresh) {
            Icon(Icons.Outlined.Refresh, stringResource(R.string.action_refresh))
        }
    }
}

private data class ShelfRow(val key: String, val title: String, val cover: String?, val tag: String, val open: () -> Unit)

@Composable
private fun CollectionRow(title: String, subtitle: String, cover: String?, offline: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp)
        .padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.MusicNote, null, Modifier.size(18.dp))
            if (!cover.isNullOrBlank()) AsyncImage(fastScrollableImageRequest(context, cover, sizePx = 136, offlineMode = offline),
                null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun MovAllCollections(ui: LibraryUiState, youtubeEnabled: Boolean, offlineMode: Boolean,
                              listState: LazyListState, onLocal: (LocalPlaylist) -> Unit,
                              onBili: (BiliPlaylist) -> Unit, onNetease: (PlaylistSummary) -> Unit,
                              onAlbum: (AlbumSummary) -> Unit, onYoutube: (YouTubeMusicPlaylist) -> Unit,
                              scope: LibraryTab, query: String) {
    val context = LocalContext.current
    val repo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val saved by repo.favorites.collectAsStateWithLifecycle()
    val local = stringResource(R.string.library_tab_local)
    val bili = stringResource(R.string.mov_bili)
    val netease = stringResource(R.string.library_tab_netease)
    val rows = buildList {
        ui.localPlaylists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) }.forEach { p ->
            val name = SystemLocalPlaylists.resolve(p.id, p.name, context)?.currentName ?: p.name
            add(ShelfRow("local:${p.id}", name, p.customCoverUrl ?: p.songs.firstOrNull()?.coverUrl, local) { onLocal(p) })
        }
        ui.biliPlaylists.forEach { p -> add(ShelfRow("bili:${p.kind}:${p.mediaId}", p.title, p.coverUrl, bili) { onBili(p) }) }
        ui.neteasePlaylists.forEach { p -> add(ShelfRow("netease:${p.id}", p.name, p.picUrl, netease) { onNetease(p) }) }
        ui.neteaseAlbums.forEach { p -> add(ShelfRow("neteaseAlbum:${p.id}", p.name, p.picUrl, netease) { onAlbum(p) }) }
        if (youtubeEnabled) ui.youtubeMusicPlaylists.forEach { p ->
            add(ShelfRow("youtubeMusic:${p.playlistId.ifBlank { p.browseId.removePrefix("VL") }}", p.title, p.coverUrl, "YouTube") { onYoutube(p) })
        }
        saved.filterNot { it.isDeleted }.forEach { f ->
            when (f.source) {
                "bili" -> { val p = f.toBiliPlaylist(); add(ShelfRow("bili:${p.kind}:${p.mediaId}", f.name, f.coverUrl, bili) { onBili(p) }) }
                "netease" -> add(ShelfRow("netease:${f.id}", f.name, f.coverUrl, netease) {
                    onNetease(PlaylistSummary(f.id, f.name, f.coverUrl.orEmpty(), 0, f.trackCount)) })
                "neteaseAlbum" -> add(ShelfRow("neteaseAlbum:${f.id}", f.name, f.coverUrl, netease) {
                    onAlbum(AlbumSummary(f.id, f.name, f.coverUrl.orEmpty(), f.trackCount)) })
                "youtubeMusic" -> if (youtubeEnabled) {
                    val id = f.playlistId?.takeIf { it.isNotBlank() } ?: f.browseId?.removePrefix("VL")
                    if (!id.isNullOrBlank()) add(ShelfRow("youtubeMusic:$id", f.name, f.coverUrl, "YouTube") {
                        onYoutube(YouTubeMusicPlaylist(f.browseId?.takeIf { it.isNotBlank() } ?: "VL$id", id, f.name, f.subtitle.orEmpty(), f.coverUrl.orEmpty(), f.trackCount)) })
                }
            }
        }
    }.distinctBy { it.key }.filter {
        (when (scope) {
            LibraryTab.BILI -> it.key.startsWith("bili:")
            LibraryTab.NETEASE -> it.key.startsWith("netease:") || it.key.startsWith("neteaseAlbum:")
            LibraryTab.YTMUSIC -> it.key.startsWith("youtubeMusic:")
            else -> true
        }) && (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true))
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = LocalMiniPlayerHeight.current + 8.dp)) {
        if (rows.isEmpty()) item {
            val error = when (scope) {
                LibraryTab.BILI -> ui.biliError
                LibraryTab.NETEASE -> ui.neteaseError
                LibraryTab.YTMUSIC -> ui.youtubeMusicError
                else -> null
            }
            val message = if (query.isNotBlank()) stringResource(R.string.mov_empty_library) else error?.takeIf { it.isNotBlank() }
                ?: if (scope == LibraryTab.NETEASE && !ui.neteaseLoggedIn) stringResource(R.string.mov_netease_logged_out)
                else stringResource(R.string.mov_empty_library)
            Text(message, Modifier.padding(16.dp))
        }
        items(rows, key = { it.key }) { row -> CollectionRow(row.title, row.tag, row.cover, offlineMode, row.open) }
    }
}

@Composable
internal fun MovOfflineShelf(playlists: List<LocalPlaylist>, query: String, onPlay: (List<SongItem>, Int) -> Unit,
                             onImport: () -> Unit, onManageDownloads: () -> Unit) {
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
    val filteredSongs = remember(songs, query) { songs.filter {
        query.isBlank() || it.displayName().contains(query.trim(), true) || it.displayArtist().contains(query.trim(), true)
    } }
    val importIds = remember(imports) { imports.mapTo(mutableSetOf(), SongItem::stableKey) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onImport) { Icon(Icons.Outlined.Add, stringResource(R.string.mov_import_audio)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.mov_manage_copy)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.mov_manage_copy)) }, onClick = { menu = false; onManageDownloads() })
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = LocalMiniPlayerHeight.current + 8.dp)) {
            if (downloads == null || verified == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (filteredSongs.isEmpty()) item { Text(stringResource(R.string.mov_empty_library), Modifier.padding(16.dp)) }
            items(filteredSongs.size, key = { filteredSongs[it].stableKey() }) { index ->
                val song = filteredSongs[index]
                val origin = if (song.stableKey() in importIds) stringResource(R.string.mov_file) else when (song.channelId?.lowercase()) {
                    "bilibili" -> stringResource(R.string.mov_bili)
                    "netease" -> stringResource(R.string.library_tab_netease)
                    "youtubemusic", "youtube" -> "YouTube"
                    else -> null
                }
                CollectionRow(song.displayName(), listOfNotNull(origin, song.displayArtist().takeIf { it.isNotBlank() }).joinToString(" · "),
                    song.customCoverUrl ?: song.coverUrl, true) { onPlay(filteredSongs, index) }
            }
        }
    }
}
