package moe.ouom.neriplayer.ui.component.classical

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.recommendation.HomeRecommendationSession
import moe.ouom.neriplayer.core.classical.recommendation.HomeRecording
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.model.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar

// Device preference, deliberately outside synchronised user data and upstream settings.
internal class RecommendationSwitch(val enabled: Boolean, val set: (Boolean) -> Unit)
@Composable
internal fun rememberRecommendationSwitch(): RecommendationSwitch {
    val app = LocalContext.current.applicationContext
    val prefs = remember(app) { app.getSharedPreferences("mov_classical_home", Context.MODE_PRIVATE) }
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean("recommendations", true)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "recommendations") enabled = p.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        enabled = prefs.getBoolean("recommendations", true)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return RecommendationSwitch(enabled) { value ->
        enabled = value
        prefs.edit().putBoolean("recommendations", value).apply()
    }
}

/** This effect is owned by the home screen, not by a disposable lazy-grid row. Scrolling does
 * not rescan the library. Cancel when leaving the foreground, disabling the setting, or switching
 * accounts. Expiry only removes stale rows; expiry does not cause any network requests. */
@Composable
internal fun rememberHomeShelf(
    offlineMode: Boolean, playlists: List<LocalPlaylist>, repo: LocalPlaylistRepository,
    snackbar: SnackbarHostState, onPlay: (SongItem) -> Unit
): HomeShelf? {
    if (!rememberRecommendationSwitch().enabled) return null
    val context = LocalContext.current
    val app = context.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val cookies by AppContainer.biliCookieRepo.cookieFlow.collectAsStateWithLifecycle()
    val downloads by GlobalDownloadManager.downloadPresenceVersion.collectAsStateWithLifecycle()
    val session = remember(app, cookies, offlineMode, playlists, downloads) { HomeRecommendationSession(app) }
    val scope = rememberCoroutineScope()
    val onPlayNow by rememberUpdatedState(onPlay)
    var rows by remember(session) { mutableStateOf(emptyList<HomeRecording>()) }
    var canRefresh by remember(session) { mutableStateOf(false) }
    var hasShownVerifiedRows by remember(session) { mutableStateOf(false) }
    var epoch by remember(session) { mutableIntStateOf(0) }
    var saved by remember(session) { mutableStateOf<SongItem?>(null) }
    var tap by remember(session) { mutableStateOf<Job?>(null) }
    DisposableEffect(session) { onDispose { tap?.cancel() } }
    LaunchedEffect(lifecycle, session, playlists, downloads, epoch) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val stats = withContext(Dispatchers.IO) { AppContainer.playbackStatsRepo }
            var lastClear = stats.statsClearedAtFlow.value
            stats.statsClearedAtFlow.collectLatest { clear ->
                if (clear != lastClear) { hasShownVerifiedRows = false; lastClear = clear }
                rows = emptyList()
                canRefresh = false
                try {
                    session.load(!offlineMode, epoch,
                        updateGroups = { count -> withContext(Dispatchers.Main.immediate) { canRefresh = count > 5 } }
                    ) { fresh -> withContext(Dispatchers.Main.immediate) {
                        rows = fresh.filter { it.expires > SystemClock.elapsedRealtime() }
                        if (rows.isNotEmpty()) hasShownVerifiedRows = true
                    } }
                    // A one-shot UI deadline per expired card, with no new background work.
                    while (rows.any { it.expires != Long.MAX_VALUE }) {
                        val expiry = rows.minOf { it.expires }
                        delay((expiry - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                        val retained = rows.filter { it.expires > SystemClock.elapsedRealtime() }
                        if (retained.size < rows.size) canRefresh = true
                        rows = retained
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { rows = emptyList() }
            }
        }
    }
    saved?.let { song ->
        PlaylistExportSheet(
            title = stringResource(R.string.playlist_add_to),
            playlists = playlists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) },
            selectedCount = 1,
            onDismissRequest = { saved = null },
            createActionLabel = stringResource(R.string.playlist_create_and_add),
            onCreateAndExport = { name ->
                saved = null
                scope.launchLocalPlaylistMutation("createPlaylistFromClassicalHome", onResult = {
                    scope.showPlaylistBatchExportCreatedResult(context, snackbar, repo, it)
                }) { repo.createPlaylistWithSongs(name, listOf(song)) }
            },
            onExportToPlaylist = { p ->
                saved = null
                scope.launchLocalPlaylistMutation("addFromClassicalHome", onResult = {
                    scope.showPlaylistBatchExportAddedResult(context, snackbar, repo, p.id, p.name, it)
                }) { repo.addSongsToPlaylistWithResult(p.id, listOf(song)) }
            }
        )
    }
    // No empty recommendation heading on a first visit with only inaccessible archives.
    // If an already shown batch expires, still let the listener explicitly request a new one.
    if (rows.isEmpty() && (!canRefresh || !hasShownVerifiedRows)) return null
    val play: (HomeRecording) -> Unit = { row ->
        tap?.cancel()
        tap = scope.launch {
            val song = try { session.resolveTap(row, !offlineMode) }
                catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (song != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onPlayNow(song)
            else if (song == null) {
                rows = rows.filterNot { it == row }
                canRefresh = true
                snackbar.showNeriSnackbar(context.getString(R.string.mov_recommendation_unavailable))
            }
        }
    }
    return HomeShelf(rows.map { row ->
        HomeShelfRow(row.song.customName?.takeIf(String::isNotBlank) ?: row.song.name, row.reason.label,
            play = { play(row) }, save = { saved = row.song })
    }, refresh = {
        tap?.cancel()
        epoch = if (epoch == Int.MAX_VALUE) 0 else epoch + 1
    }, canRefresh = canRefresh)
}
