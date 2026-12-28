package moe.ouom.neriplayer.ui.screen.tab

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.*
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
    libraryPlaylist: QqCollection? = null, onClosePlaylist: () -> Unit = {}
) {
    var kind by rememberSaveable(libraryPlaylist) {
        mutableStateOf(if (libraryPlaylist == null) QqKind.SONG else QqKind.MINE)
    }
    Column(modifier.padding(horizontal = 16.dp)) {
        if (libraryPlaylist == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val labels = listOf(R.string.qq_song, R.string.qq_album, R.string.qq_playlist, R.string.qq_mine)
            QqKind.entries.forEach { item ->
                FilterChip(kind == item, { kind = item }, { Text(stringResource(labels[item.ordinal])) })
            }
        }
        key(kind, if (kind == QqKind.MINE) "" else query, libraryPlaylist?.key) {
            var page by remember { mutableIntStateOf(1) }
            var retry by remember { mutableIntStateOf(0) }
            var result by remember { mutableStateOf(QqPage()) }
            var selected by remember { mutableStateOf<QqCollection?>(null) }
            var details by remember { mutableStateOf<List<QqTrack>>(emptyList()) }
            var loading by remember { mutableStateOf(false) }
            var error by remember { mutableIntStateOf(0) }
            var loaded by remember { mutableIntStateOf(0) }
            var signingIn by rememberSaveable { mutableStateOf(false) }
            if (signingIn) {
                QqLoginDialog(onDismiss = { signingIn = false }) {
                    signingIn = false
                    selected = null
                    details = emptyList()
                    result = QqPage()
                    loaded = 0
                    page = 1
                    retry++
                }
            }
            val listState = rememberLazyListState()
            val current = libraryPlaylist ?: selected
            val close = { if (libraryPlaylist != null) onClosePlaylist() else selected = null }
            val needsQuery = query.isBlank() && kind != QqKind.MINE
            BackHandler(current != null, onBack = close)
            LaunchedEffect(page, current, retry) {
                error = 0
                if (needsQuery || (current == null && page == loaded)) return@LaunchedEffect
                loading = true
                try {
                    if (current != null) {
                        details = emptyList()
                        details = QqMusic.tracks(current.key, kind == QqKind.ALBUM)
                    } else {
                        val next = QqMusic.browse(kind, query, page)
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
            val tracks = if (current != null) details else result.tracks
            val songs = remember(tracks) { tracks.map { it.song } }
            if (current != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(close) { Text(stringResource(R.string.qq_back)) }
                    Text(listOf(current.title,current.year.ifEmpty { tracks.firstOrNull()?.date.orEmpty().take(4) })
                        .filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f), maxLines = 2)
                    TextButton({ onPlay(songs,0) }, enabled = songs.isNotEmpty() && !loading) { Text(stringResource(R.string.qq_all)) }
                }
            }
            LazyColumn(state = if (current == null) listState else rememberLazyListState(),
                contentPadding = PaddingValues(bottom = bottom)) {
                if (current == null) items(result.collections, key = { it.key }) { album ->
                    Row(Modifier.fillMaxWidth().clickable { details = emptyList(); selected = album }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(album.cover, null, Modifier.size(56.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(album.title, maxLines = 2)
                            Text(listOf(album.year, album.artist).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (album.count > 0) Text(album.count.toString())
                    }
                }
                itemsIndexed(tracks) { index, track ->
                    val song = track.song
                    var menu by remember(song) { mutableStateOf(false) }
                    if (current != null && kind == QqKind.ALBUM) {
                        Text("${stringResource(R.string.qq_disc)} ${track.disc} · ${track.number.takeIf { it > 0 } ?: index + 1}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                    ClassicalSearchSongRow(song, false, { onPlay(songs, index) }) {
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.cd_more_actions)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.qq_next)) }, { menu = false; onNext(song) })
                                DropdownMenuItem({ Text(stringResource(R.string.qq_queue)) }, { menu = false; onQueue(song) })
                                DropdownMenuItem({ Text((if (song.stableKey() in favoriteKeys) "♥ " else "♡ ") +
                                    stringResource(R.string.qq_favorite)) }, { menu = false; onFavorite(song) }, enabled = ready)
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
                        tracks.isEmpty() && (current != null || result.collections.isEmpty()) -> Text(stringResource(R.string.qq_empty))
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
