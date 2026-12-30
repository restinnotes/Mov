package moe.ouom.neriplayer.ui.screen.tab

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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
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
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchExpansion
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlan
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform
import moe.ouom.neriplayer.data.platform.netease.NeteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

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
    emptyQueryContent: (@Composable () -> Unit)? = null
) {
    var kind by rememberSaveable(libraryPlaylist) {
        mutableStateOf(
            when {
                libraryPlaylist != null -> QqKind.MINE
                initialSinger != null -> QqKind.SINGER
                else -> QqKind.SONG
            }
        )
    }
    Column(modifier.padding(horizontal = 16.dp)) {
        if (libraryPlaylist == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val labels = listOf(R.string.qq_song, R.string.qq_album, R.string.qq_singer, R.string.qq_playlist, R.string.qq_mine)
            QqKind.entries.filter { it != QqKind.MINE }.forEach { item ->
                FilterChip(kind == item, { kind = item }, { Text(stringResource(labels[item.ordinal])) })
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
                    if (kind != QqKind.SINGER) kind = QqKind.SINGER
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
                                val succeeded = outcomes.mapNotNull { it.getOrNull() }
                                if (succeeded.isEmpty()) {
                                    throw outcomes.firstNotNullOfOrNull { it.exceptionOrNull() }
                                        ?: IllegalStateException("QQ Music search failed")
                                }
                                expandedQueries = queries
                                    .filterIndexed { i, _ -> outcomes[i].isSuccess }
                                    .filterNot { it.equals(query.trim(), ignoreCase = true) }
                                    .distinctBy { it.lowercase() }
                                val mergedTracks = if (succeeded.size == 1) {
                                    succeeded.first().tracks
                                } else {
                                    mergeClassicalQqTracks(succeeded.map { it.tracks }, plan)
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
            val tracks = if (current != null) (if (isSingerDetail && singerAlbumsMode) emptyList() else details) else result.tracks
            val displayedCollections = if (isSingerDetail && singerAlbumsMode) singerAlbums else if (current == null) result.collections else emptyList()
            val songs = remember(tracks) { tracks.map { it.song } }
            if (current == null && expandedQueries.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(close) { Text(stringResource(R.string.qq_back)) }
                    Text(listOf(current.title, if (isSingerDetail) "" else current.year.ifEmpty { tracks.firstOrNull()?.date.orEmpty().take(4) })
                        .filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f), maxLines = 2)
                    if (!isSingerDetail || !singerAlbumsMode) {
                        TextButton({ onPlay(songs,0) }, enabled = songs.isNotEmpty() && !loading) { Text(stringResource(R.string.qq_all)) }
                    }
                }
                if (isSingerDetail) {
                    Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!singerAlbumsMode, {
                            if (singerAlbumsMode) {
                                singerAlbumsMode = false
                                singerPage = 1
                                singerMore = false
                                details = emptyList()
                            }
                        }, { Text(stringResource(R.string.qq_song)) })
                        FilterChip(singerAlbumsMode, {
                            if (!singerAlbumsMode) {
                                singerAlbumsMode = true
                                singerPage = 1
                                singerMore = false
                                singerAlbums = emptyList()
                            }
                        }, { Text(stringResource(R.string.qq_album)) })
                    }
                }
            }
            if (needsQuery && emptyQueryContent != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    emptyQueryContent()
                }
            } else LazyColumn(state = if (current == null) listState else rememberLazyListState(),
                contentPadding = PaddingValues(bottom = bottom)) {
                items(displayedCollections, key = { it.key }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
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
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            item.cover,
                            null,
                            if (item.kind == QqKind.SINGER) Modifier.size(56.dp).clip(CircleShape) else Modifier.size(56.dp)
                        )
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(item.title, maxLines = 2)
                            Text(listOf(item.year, item.artist).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (item.count > 0 && item.kind != QqKind.SINGER) Text(item.count.toString())
                    }
                }
                itemsIndexed(tracks) { index, track ->
                    val song = track.song
                    var menu by remember(song) { mutableStateOf(false) }
                    if (current != null && current.kind == QqKind.ALBUM) {
                        Text("${stringResource(R.string.qq_disc)} ${track.disc} · ${track.number.takeIf { it > 0 } ?: index + 1}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                    ClassicalSearchSongRow(song, false, {
                        if (current == null && onSearchPlay != null) onSearchPlay(song)
                        else PlayerManager.playListRow(songs, index, onPlay)
                    }) {
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.cd_more_actions)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.qq_next)) }, { menu = false; onNext(song) })
                                DropdownMenuItem({ Text(stringResource(R.string.qq_queue)) }, { menu = false; onQueue(song) })
                                DropdownMenuItem({ Text((if (song.stableKey() in favoriteKeys) "♥ " else "♡ ") +
                                    stringResource(R.string.qq_favorite)) }, { menu = false; onFavorite(song) }, enabled = ready)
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
                item {
                    when {
                        needsQuery -> Text(stringResource(R.string.qq_hint))
                        loading -> CircularProgressIndicator(Modifier.size(28.dp))
                        error == R.string.qq_expired -> Column(
                            Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(stringResource(if (kind == QqKind.MINE) R.string.qq_mine_login else R.string.qq_expired))
                            Button({ signingIn = true }) { Text(stringResource(R.string.qq_login)) }
                        }
                        error != 0 -> TextButton({ retry++ }) { Text(stringResource(error) + " · " + stringResource(R.string.qq_retry)) }
                        current == null && result.more -> TextButton({ page++ }) { Text(stringResource(R.string.qq_more)) }
                        isSingerDetail && singerMore -> TextButton({ singerPage++ }) { Text(stringResource(R.string.qq_more)) }
                        tracks.isEmpty() && displayedCollections.isEmpty() -> Text(stringResource(R.string.qq_empty))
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
): List<QqTrack> {
    if (variantLists.isEmpty()) return emptyList()
    if (variantLists.size == 1) return variantLists.first()
    data class Entry(
        val track: QqTrack,
        var score: Int,
        var bestRank: Int,
    )
    val merged = LinkedHashMap<String, Entry>()
    variantLists.forEachIndexed { variantIdx, list ->
        val baseBonus = if (variantIdx == 0) 120 else 88
        list.forEachIndexed { rank, track ->
            val relAdj = ClassicalSearchExpansion.relevanceAdjustment(
                title = track.song.name,
                artist = track.song.artist,
                album = track.song.album,
                plan = plan,
                variantIndex = variantIdx,
            )
            val rankScore = (baseBonus - rank * 3).coerceAtLeast(1) + relAdj
            val key = track.song.audioId?.takeIf(String::isNotBlank) ?: track.song.stableKey()
            val existing = merged[key]
            if (existing != null) {
                if (relAdj >= 0) {
                    existing.score += rankScore.coerceAtLeast(10) + 45
                } else {
                    existing.score = maxOf(existing.score, rankScore)
                }
                if (rank < existing.bestRank) existing.bestRank = rank
            } else {
                merged[key] = Entry(track = track, score = rankScore, bestRank = rank)
            }
        }
    }
    return merged.values
        .sortedWith(compareByDescending<Entry> { it.score }.thenBy { it.bestRank })
        .map { it.track }
}
