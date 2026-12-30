package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.classical.catalog.CatalogKeys
import moe.ouom.neriplayer.core.player.PlayerManager
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.*
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchExpansion
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlan
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform
import moe.ouom.neriplayer.data.platform.netease.NeteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchEntitlements
import moe.ouom.neriplayer.ui.viewmodel.tab.classifySongPlayability
import moe.ouom.neriplayer.ui.viewmodel.tab.playabilitySortTier
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback

@Composable
internal fun QqBadge(song: SongItem) {
    when (song.qqAccess) {
        null -> Unit
        "vip" -> NeteaseVipBadge(NeteaseAccessTag.VIP, accessibilityLabel = "QQ " + stringResource(R.string.netease_vip_badge))
        else -> Text(stringResource(R.string.qq_restricted),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
internal fun QqBrowser(
    query: String, bottom: Dp, modifier: Modifier, onPlay: (List<SongItem>, Int) -> Unit,
    onNext: (SongItem) -> Unit, onQueue: (SongItem) -> Unit,
    favoriteKeys: Set<String>, ready: Boolean, onFavorite: (SongItem) -> Unit,
    libraryPlaylist: QqCollection? = null, onClosePlaylist: () -> Unit = {},
    initialSinger: QqSingerRef? = null, onConsumeInitialSinger: () -> Unit = {},
    onSearchPlay: ((SongItem) -> Unit)? = null,
    selectedKind: QqKind? = null,
    onKindChange: ((QqKind) -> Unit)? = null,
    showInlineKindBar: Boolean = true,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onToggleSelect: ((SongItem) -> Unit)? = null,
    onLongPressSong: ((SongItem) -> Unit)? = null,
    onCollectToPlaylist: ((SongItem) -> Unit)? = null,
    onSelectableSongsChanged: ((List<SongItem>) -> Unit)? = null,
    emptyQueryContent: (@Composable () -> Unit)? = null
) {
    var localKind by rememberSaveable(libraryPlaylist) {
        mutableStateOf(
            when {
                libraryPlaylist != null -> QqKind.MINE
                initialSinger != null -> QqKind.SINGER
                else -> QqKind.SONG
            }
        )
    }
    val kind = if (libraryPlaylist != null) QqKind.MINE else (selectedKind ?: localKind)
    fun updateKind(next: QqKind) {
        localKind = next
        onKindChange?.invoke(next)
    }
    val qqAccountRevision by QqMusic.accountRevision.collectAsState()
    var qqEntitlement by remember { mutableStateOf(QqEntitlementStatus.UNKNOWN) }
    LaunchedEffect(qqAccountRevision) {
        qqEntitlement = QqMusic.vipEntitlement()
    }
    Column(modifier) {
        if (libraryPlaylist == null && showInlineKindBar) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val labels = listOf(R.string.qq_song, R.string.qq_album, R.string.qq_singer, R.string.qq_playlist, R.string.qq_mine)
                QqKind.entries.filter { it != QqKind.MINE }.forEach { item ->
                    FilterChip(
                        selected = kind == item,
                        onClick = { updateKind(item) },
                        label = { Text(stringResource(labels[item.ordinal])) },
                        shape = MovShapes.Pill
                    )
                }
            }
        }
        key(kind, if (kind == QqKind.MINE) "" else query, libraryPlaylist?.key) {
            var page by remember { mutableIntStateOf(1) }
            var retry by remember { mutableIntStateOf(0) }
            var result by remember { mutableStateOf(QqPage()) }
            var selected by remember { mutableStateOf<QqCollection?>(null) }
            var parentSinger by remember { mutableStateOf<QqCollection?>(null) }
            var singerAlbumsMode by remember { mutableStateOf(false) }
            var singerPage by remember { mutableIntStateOf(1) }
            var singerMore by remember { mutableStateOf(false) }
            var singerAlbums by remember { mutableStateOf<List<QqCollection>>(emptyList()) }
            var details by remember { mutableStateOf<List<QqTrack>>(emptyList()) }
            var loading by remember { mutableStateOf(false) }
            var error by remember { mutableIntStateOf(0) }
            var loaded by remember { mutableIntStateOf(0) }
            var expandedQueries by remember { mutableStateOf<List<String>>(emptyList()) }
            val context = LocalContext.current
            var signingIn by rememberSaveable { mutableStateOf(false) }
            if (signingIn) {
                QqLoginDialog(onDismiss = { signingIn = false }) {
                    signingIn = false
                    selected = null
                    parentSinger = null
                    details = emptyList()
                    singerAlbums = emptyList()
                    result = QqPage()
                    loaded = 0
                    page = 1
                    retry++
                }
            }
            val listState = rememberLazyListState()
            val current = libraryPlaylist ?: selected
            val isSingerDetail = current != null && current.kind == QqKind.SINGER
            val close: () -> Unit = {
                if (libraryPlaylist != null) {
                    onClosePlaylist()
                } else if (parentSinger != null && current?.kind != QqKind.SINGER) {
                    selected = parentSinger
                    parentSinger = null
                    details = emptyList()
                    singerAlbums = emptyList()
                    singerPage = 1
                    singerMore = false
                } else {
                    selected = null
                    parentSinger = null
                }
            }
            fun openSinger(ref: QqSingerRef) {
                parentSinger = null
                singerAlbumsMode = false
                singerPage = 1
                singerMore = false
                details = emptyList()
                singerAlbums = emptyList()
                selected = QqCollection(
                    key = ref.mid,
                    id = "",
                    title = ref.name,
                    artist = "",
                    cover = "https://y.gtimg.cn/music/photo_new/T001R300x300M000${ref.mid}.jpg",
                    year = "",
                    count = 0,
                    kind = QqKind.SINGER
                )
            }
            LaunchedEffect(initialSinger) {
                if (initialSinger != null && libraryPlaylist == null) {
                    if (kind != QqKind.SINGER) updateKind(QqKind.SINGER)
                    openSinger(initialSinger)
                    onConsumeInitialSinger()
                }
            }
            val needsQuery = query.isBlank() && kind != QqKind.MINE && current == null
            BackHandler(current != null, onBack = close)
            LaunchedEffect(page, current, singerAlbumsMode, singerPage, retry) {
                error = 0
                if (needsQuery || (current == null && page == loaded)) return@LaunchedEffect
                loading = true
                try {
                    if (current != null) {
                        if (current.kind == QqKind.SINGER) {
                            if (singerAlbumsMode) {
                                val next = QqMusic.singerAlbums(current.key, singerPage)
                                singerAlbums = if (singerPage == 1) next.collections else (singerAlbums + next.collections).distinctBy { it.key }
                                singerMore = next.more
                            } else {
                                val next = QqMusic.singerSongs(current.key, singerPage)
                                details = if (singerPage == 1) next.tracks else (details + next.tracks).distinctBy { it.song.audioId }
                                singerMore = next.more
                            }
                        } else {
                            details = emptyList()
                            details = QqMusic.tracks(current.key, current.kind == QqKind.ALBUM)
                            singerMore = false
                        }
                    } else {
                        val next = if (ClassicalLowPower.enabled && kind == QqKind.SONG && page == 1 && query.isNotBlank()) {
                            val plan = ClassicalCatalog.buildSearchPlan(context.applicationContext, query)
                            val queries = plan.queriesFor(ClassicalSearchPlatform.QQ)
                            if (plan.isClassical && queries.size > 1) {
                                val outcomes = supervisorScope {
                                    queries.map { q ->
                                        async {
                                            try {
                                                Result.success(QqMusic.browse(QqKind.SONG, q, 1))
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                Result.failure(e)
                                            }
                                        }
                                    }.awaitAll()
                                }
                                val succeededPairs = queries.zip(outcomes).mapNotNull { (q, r) -> r.getOrNull()?.let { q to it } }
                                if (succeededPairs.isEmpty()) {
                                    throw outcomes.firstNotNullOfOrNull { it.exceptionOrNull() }
                                        ?: IllegalStateException("QQ Music search failed")
                                }
                                val succeeded = succeededPairs.map { it.second }
                                val origIdx = succeededPairs.indexOfFirst { (q, _) -> CatalogKeys.normalize(q) == CatalogKeys.normalize(plan.original) }
                                expandedQueries = succeededPairs
                                    .map { it.first }
                                    .filterNot { it.equals(query.trim(), ignoreCase = true) }
                                    .distinctBy { it.lowercase() }
                                val mergedTracks = if (succeeded.size == 1) {
                                    succeeded.first().tracks
                                } else {
                                    mergeClassicalQqTracks(succeeded.map { it.tracks }, plan, origIdx)
                                }
                                QqPage(
                                    tracks = mergedTracks,
                                    collections = emptyList(),
                                    more = succeeded.first().more
                                )
                            } else {
                                expandedQueries = emptyList()
                                QqMusic.browse(kind, query, page)
                            }
                        } else {
                            if (page == 1) expandedQueries = emptyList()
                            QqMusic.browse(kind, query, page)
                        }
                        val tracks = (result.tracks + next.tracks).distinctBy { it.song.audioId }
                        val ids = mutableSetOf<String>()
                        val collections = (result.collections + next.collections).distinctBy { it.key }
                            .filter { it.id.isEmpty() || it.id == "0" || ids.add(it.id) }
                        result = QqPage(tracks, collections, next.more &&
                            (tracks.size > result.tracks.size || collections.size > result.collections.size))
                        loaded = page
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = if (e.message == "qq_expired") R.string.qq_expired else R.string.qq_error }
                finally { loading = false }
            }
            val tracks = remember(current, isSingerDetail, singerAlbumsMode, details, result.tracks, kind, qqEntitlement) {
                if (current != null) {
                    if (isSingerDetail && singerAlbumsMode) emptyList() else details
                } else if (kind == QqKind.SONG) {
                    val entitlements = SearchEntitlements(qq = qqEntitlement)
                    result.tracks.sortedBy { playabilitySortTier(it.song, classifySongPlayability(it.song, entitlements)) }
                } else {
                    result.tracks
                }
            }
            val displayedCollections = if (isSingerDetail && singerAlbumsMode) singerAlbums else if (current == null) result.collections else emptyList()
            val songs = remember(tracks) { tracks.map { it.song } }
            LaunchedEffect(songs) {
                onSelectableSongsChanged?.invoke(songs)
            }
            DisposableEffect(Unit) {
                onDispose { onSelectableSongsChanged?.invoke(emptyList()) }
            }
            if (current == null && expandedQueries.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.classical_search_expanded),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        expandedQueries.joinToString("  ·  "),
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            if (current != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(close) { Text(stringResource(R.string.qq_back)) }
                    Text(listOf(current.title, if (isSingerDetail) "" else current.year.ifEmpty { tracks.firstOrNull()?.date.orEmpty().take(4) })
                        .filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f), maxLines = 2)
                    if (!isSingerDetail || !singerAlbumsMode) {
                        TextButton({ onPlay(songs,0) }, enabled = songs.isNotEmpty() && !loading) { Text(stringResource(R.string.qq_all)) }
                    }
                }
                if (isSingerDetail) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!singerAlbumsMode, {
                            if (singerAlbumsMode) {
                                singerAlbumsMode = false
                                singerPage = 1
                                singerMore = false
                                details = emptyList()
                            }
                        }, { Text(stringResource(R.string.qq_song)) }, shape = MovShapes.Pill)
                        FilterChip(singerAlbumsMode, {
                            if (!singerAlbumsMode) {
                                singerAlbumsMode = true
                                singerPage = 1
                                singerMore = false
                                singerAlbums = emptyList()
                            }
                        }, { Text(stringResource(R.string.qq_album)) }, shape = MovShapes.Pill)
                    }
                }
            }
            val isInitialLoading = loading && tracks.isEmpty() && displayedCollections.isEmpty()
            val isBlockingError = error != 0 && tracks.isEmpty() && displayedCollections.isEmpty()
            val isBlockingEmpty = !loading && error == 0 && !needsQuery && tracks.isEmpty() && displayedCollections.isEmpty()
            when {
                needsQuery && emptyQueryContent != null -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    emptyQueryContent()
                }
                needsQuery -> ClassicalSearchFeedback(
                    message = stringResource(R.string.qq_hint),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom)
                )
                isInitialLoading -> Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
                isBlockingError && error == R.string.qq_expired -> Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(if (kind == QqKind.MINE) R.string.qq_mine_login else R.string.qq_expired),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button({ signingIn = true }) { Text(stringResource(R.string.qq_login)) }
                    }
                }
                isBlockingError -> ClassicalSearchFeedback(
                    message = stringResource(error),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom),
                    onRetry = { retry++ }
                )
                isBlockingEmpty -> ClassicalSearchFeedback(
                    message = stringResource(R.string.qq_empty),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottom)
                )
                else -> LazyColumn(
                    state = if (current == null) listState else rememberLazyListState(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(displayedCollections, key = { it.key }) { item ->
                        val subtitle = listOfNotNull(
                            item.year.takeIf(String::isNotBlank),
                            if (item.count > 0 && item.kind != QqKind.SINGER) {
                                pluralStringResource(R.plurals.count_songs_format, item.count, item.count)
                            } else null,
                            item.artist.takeIf(String::isNotBlank)
                        ).joinToString(" · ")
                        LinkedCollectionRow(
                            title = item.title,
                            subtitle = subtitle,
                            coverUrl = item.cover,
                            offlineMode = false,
                            source = MovRecordingSource.QQ,
                            artworkShape = if (item.kind == QqKind.SINGER) CircleShape else MovShapes.RowArtwork,
                            fallbackIcon = {
                                when (item.kind) {
                                    QqKind.SINGER -> Icon(
                                        imageVector = Icons.Filled.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    QqKind.ALBUM -> Icon(
                                        imageVector = Icons.Filled.Album,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            },
                            onClick = {
                                if (isSingerDetail && item.kind == QqKind.ALBUM) {
                                    parentSinger = current
                                } else if (item.kind == QqKind.SINGER) {
                                    parentSinger = null
                                    singerAlbumsMode = false
                                    singerPage = 1
                                    singerMore = false
                                    singerAlbums = emptyList()
                                }
                                details = emptyList()
                                selected = item
                            }
                        )
                    }
                    itemsIndexed(tracks, key = { idx, t -> "qq:${t.song.stableKey()}:$idx" }) { index, track ->
                        val song = track.song
                        val songKey = song.stableKey()
                        val isFavoriteSong = songKey in favoriteKeys
                        var menu by remember(songKey) { mutableStateOf(false) }
                        if (current != null && current.kind == QqKind.ALBUM) {
                            Text(
                                text = "${stringResource(R.string.qq_disc)} ${track.disc} · ${track.number.takeIf { it > 0 } ?: index + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)
                            )
                        }
                        ClassicalSearchSongRow(
                            song = song,
                            offlineMode = false,
                            selectionMode = selectionMode,
                            selected = selectionMode && songKey in selectedKeys,
                            onClick = {
                                if (selectionMode && onToggleSelect != null) {
                                    onToggleSelect(song)
                                } else if (current == null && onSearchPlay != null) {
                                    onSearchPlay(song)
                                } else {
                                    PlayerManager.playListRow(songs, index, onPlay)
                                }
                            },
                            onLongClick = onLongPressSong?.let { cb -> { cb(song) } },
                            trailingContent = {
                                if (!selectionMode) {
                                    Box {
                                        HapticIconButton(onClick = { menu = true }) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = stringResource(R.string.cd_more_actions),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        DropdownMenu(menu, { menu = false }) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.local_playlist_play_next)) },
                                                onClick = { menu = false; onNext(song) }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.search_result_add_to_current_queue)) },
                                                onClick = { menu = false; onQueue(song) }
                                            )
                                            if (onCollectToPlaylist != null) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.classical_collect_to)) },
                                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null) },
                                                    onClick = {
                                                        context.performHapticFeedback()
                                                        menu = false
                                                        onCollectToPlaylist(song)
                                                    }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.qq_favorite)) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = if (isFavoriteSong) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                                        contentDescription = null,
                                                        tint = if (isFavoriteSong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                },
                                                onClick = { menu = false; onFavorite(song) },
                                                enabled = ready
                                            )
                                            if (track.singers.isNotEmpty() && libraryPlaylist == null) {
                                                val firstSinger = track.singers.first()
                                                DropdownMenuItem(
                                                    text = { Text("${stringResource(R.string.qq_view_artist)} · ${firstSinger.name}") },
                                                    leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                                                    onClick = {
                                                        menu = false
                                                        openSinger(firstSinger)
                                                    }
                                                )
                                            }
                                            QqSongActions(song) { menu = false }
                                        }
                                    }
                                }
                            }
                        )
                    }
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                error != 0 -> TextButton({ retry++ }) {
                                    Text(stringResource(error) + " · " + stringResource(R.string.qq_retry))
                                }
                                current == null && result.more -> TextButton({ page++ }) {
                                    Text(stringResource(R.string.qq_more))
                                }
                                isSingerDetail && singerMore -> TextButton({ singerPage++ }) {
                                    Text(stringResource(R.string.qq_more))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val QQ_HOME = "https://y.qq.com/"
private const val QQ_API = "https://u.y.qq.com/"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun QqLoginDialog(onDismiss: () -> Unit, onSignedIn: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var cookies by remember { mutableStateOf<CookieManager?>(null) }
    val isolated = remember { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
    val login = remember { QqWebLogin() }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    fun closeLogin() {
        if (isolated) cookies?.removeAllCookies(null)
        onDismiss()
    }
    fun checkLogin(manual: Boolean) {
        val manager = cookies ?: return
        if (busy) return
        val raw = login.candidate(manager.getCookie(QQ_HOME), manager.getCookie(QQ_API), manual)
        if (raw == null) {
            if (manual) message = R.string.qq_waiting
            return
        }
        busy = true
        message = 0
        scope.launch {
            try {
                val account = QqMusic.setAccount(raw)
                if (isolated) manager.removeAllCookies(null)
                Toast.makeText(context, R.string.qq_signed_in, Toast.LENGTH_SHORT).show()
                onSignedIn(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = if (e.message == "qq_expired") R.string.qq_rejected else R.string.qq_verify_failed
            } finally {
                busy = false
            }
        }
    }
    // The website finishes scanning inside an iframe, without a top-level navigation.
    LaunchedEffect(cookies) {
        if (cookies == null) return@LaunchedEffect
        while (true) {
            delay(800)
            checkLogin(manual = false)
        }
    }
    Dialog({ if (!busy) closeLogin() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(::closeLogin, enabled = !busy) { Text(stringResource(R.string.qq_cancel)) }
                    Text(stringResource(R.string.qq_source), style = MaterialTheme.typography.titleMedium)
                    TextButton({ checkLogin(manual = true) }, enabled = !busy && cookies != null) {
                        Text(stringResource(if (busy) R.string.qq_loading else R.string.qq_confirm))
                    }
                }
                Text(stringResource(when {
                    busy -> R.string.qq_verifying
                    message != 0 -> message
                    else -> R.string.qq_web_hint
                }),
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = if (message == R.string.qq_rejected || message == R.string.qq_verify_failed)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
                AndroidView(factory = { context ->
                    WebView(context).apply {
                        val manager = if (isolated) {
                            WebViewCompat.setProfile(this, "MovQQLogin")
                            WebViewCompat.getProfile(this).cookieManager
                        } else CookieManager.getInstance()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                if (!url.startsWith(QQ_HOME)) return
                                view.evaluateJavascript(
                                    """if (location.origin === 'https://y.qq.com') {
                                        document.querySelector('.top_login__link.js_login, .top_login__link')?.click()
                                    }""", null)
                            }
                        }
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/132.0.0.0 Safari/537.36"
                        manager.setAcceptThirdPartyCookies(this, true)
                        // A process death during authorization can leave a completed web login.
                        // Require confirmation for existing cookies, auto-accept only new sessions.
                        val home = login.candidate(manager.getCookie(QQ_HOME), null)
                        val api = login.candidate(null, manager.getCookie(QQ_API))
                        if (home != null || api != null) message = R.string.qq_resume_login
                        cookies = manager
                        loadUrl(QQ_HOME)
                    }
                }, modifier = Modifier.fillMaxSize(), onRelease = {
                    cookies = null
                    it.destroy()
                }, update = {})
            }
        }
    }
}

internal fun mergeClassicalQqTracks(
    variantLists: List<List<QqTrack>>,
    plan: ClassicalSearchPlan,
    originalVariantIdx: Int = 0,
): List<QqTrack> {
    if (variantLists.isEmpty()) return emptyList()
    if (variantLists.size == 1) return variantLists.first()
    data class Entry(
        val track: QqTrack,
        var bestScore: Int,
        var bestRank: Int,
        var hits: Int,
        var fromOriginal: Boolean,
        var hasRelevantHit: Boolean,
    )
    val merged = LinkedHashMap<String, Entry>()
    variantLists.forEachIndexed { variantIdx, list ->
        val isOriginal = variantIdx == originalVariantIdx
        val isPrimary = if (originalVariantIdx >= 0) isOriginal else variantIdx == 0
        val baseBonus = if (isPrimary) 220 else 90
        val minRankScore = if (isPrimary) 100 else 1
        list.forEachIndexed { rank, track ->
            val relAdj = ClassicalSearchExpansion.relevanceAdjustment(
                title = track.song.name,
                artist = track.song.artist,
                album = track.song.album,
                plan = plan,
                variantIndex = variantIdx,
            )
            val rankScore = (baseBonus - rank * 3).coerceAtLeast(minRankScore) + relAdj
            val key = track.song.audioId?.takeIf(String::isNotBlank) ?: track.song.stableKey()
            val existing = merged[key]
            if (existing != null) {
                existing.hits += 1
                existing.fromOriginal = existing.fromOriginal || isOriginal
                existing.hasRelevantHit = existing.hasRelevantHit || relAdj >= 0
                if (rankScore > existing.bestScore) existing.bestScore = rankScore
                if (rank < existing.bestRank) existing.bestRank = rank
            } else {
                merged[key] = Entry(
                    track = track,
                    bestScore = rankScore,
                    bestRank = rank,
                    hits = 1,
                    fromOriginal = isOriginal,
                    hasRelevantHit = relAdj >= 0,
                )
            }
        }
    }
    return merged.values
        .sortedWith(
            compareByDescending<Entry> { entry ->
                val consensus = if (!entry.hasRelevantHit || entry.hits <= 1) 0 else if (entry.fromOriginal) 55 else 24
                entry.bestScore + consensus
            }.thenBy { it.bestRank }
        )
        .map { it.track }
}
