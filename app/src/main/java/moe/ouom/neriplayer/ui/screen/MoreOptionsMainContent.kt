package moe.ouom.neriplayer.ui.screen

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.DownloadStatus
import moe.ouom.neriplayer.core.download.DownloadTask
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.shouldHideRemoteDownloadAction
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.download.AudioDownloadManager
import moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetScrollGuard
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.viewmodel.NowPlayingViewModel
import moe.ouom.neriplayer.ui.viewmodel.album.isNeteaseAlbumNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.neteaseAlbumDisplayName
import moe.ouom.neriplayer.ui.viewmodel.album.resolveNeteaseAlbum
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.util.media.buildRemoteSongShareUrl
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator
import moe.ouom.neriplayer.util.platform.YouTubeExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference
import kotlin.math.roundToInt

@Composable
internal fun MoreOptionsMainContent(
    viewModel: NowPlayingViewModel,
    originalSong: SongItem,
    queue: List<SongItem>,
    isLocalSong: Boolean,
    currentPlaybackAudioInfo: PlaybackAudioInfo?,
    isDismissing: Boolean,
    snackbarHostState: SnackbarHostState,
    onOpenSearch: () -> Unit,
    onOpenEditInfo: () -> Unit,
    onOpenPlaybackSound: () -> Unit,
    onOpenNoiseMasking: () -> Unit,
    onOpenBiliVideoSkip: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onShowSongDetails: () -> Unit,
    onShowClassicalSource: (() -> Unit)?,
    onShowQualitySwitch: () -> Unit,
    onEnterAlbum: (AlbumSummary) -> Unit,
    onOpenArtist: (() -> Unit)? = null,
    onViewCover: (() -> Unit)? = null,
    onDismissSheet: (() -> Unit) -> Unit
) {
    val scrollState = rememberScrollState()
    Column(
        Modifier
            .bottomSheetScrollGuard { scrollState.value == 0 }
            .verticalScroll(scrollState)
            .padding(bottom = 32.dp)
    ) {
        MetadataAndPlaybackActions(
            audioInfo = currentPlaybackAudioInfo,
            isDismissing = isDismissing,
            onOpenSearch = onOpenSearch,
            onOpenEditInfo = onOpenEditInfo,
            onShowQualitySwitch = onShowQualitySwitch
        )
        if (!ClassicalLowPower.enabled) {
            PlaybackSoundActions(onOpenPlaybackSound, onOpenNoiseMasking)
        }
        if (onViewCover != null) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.mov_cover_view_original_title)) },
                supportingContent = { Text(stringResource(R.string.mov_cover_view_original_desc)) },
                leadingContent = { Icon(Icons.Outlined.Info, null) },
                modifier = Modifier.clickable(onClick = { onDismissSheet(onViewCover) })
            )
        }
        if (onShowClassicalSource != null) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.classical_source_page_action)) },
                leadingContent = { Icon(Icons.Outlined.ChatBubbleOutline, null) },
                modifier = Modifier.clickable(onClick = onShowClassicalSource)
            )
        }
        if (!ClassicalLowPower.enabled && PlayerManager.isBiliTrack(originalSong) && !isLocalSong) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.classical_song_details)) },
                leadingContent = { Icon(Icons.Outlined.Info, null) },
                modifier = Modifier.clickable(onClick = onShowSongDetails)
            )
        }
        DownloadOrDetailsAction(
            viewModel = viewModel,
            song = originalSong,
            isLocalSong = isLocalSong,
            onShowSongDetails = onShowSongDetails
        )
        AlbumAndArtistActions(
            song = originalSong,
            onEnterAlbum = onEnterAlbum,
            onOpenArtist = onOpenArtist,
            snackbarHostState = snackbarHostState
        )
        originalSong.neteaseAccessTag()?.let { accessTag ->
            ListItem(
                headlineContent = { Text(stringResource(accessTag.labelRes)) },
                supportingContent = { Text(stringResource(accessTag.descriptionRes)) },
                leadingContent = { NeteaseVipBadge(tag = accessTag) }
            )
        }
        if (PlayerManager.isBiliTrack(originalSong)) {
            OpenInBiliExternalAction(
                song = originalSong,
                queue = queue,
                onDismissSheet = onDismissSheet
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.bili_video_skip_manage)) },
                leadingContent = { Icon(Icons.Outlined.SkipNext, null) },
                modifier = Modifier.clickable(onClick = onOpenBiliVideoSkip)
            )
        }
        OpenInYouTubeExternalAction(
            song = originalSong,
            onDismissSheet = onDismissSheet
        )
        ShareSongAction(
            song = originalSong,
            queue = queue,
            snackbarHostState = snackbarHostState,
            onDismissSheet = onDismissSheet
        )
        if (!ClassicalLowPower.enabled) {
            PlaybackStatsAction(originalSong)
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.listen_together_title)) },
            leadingContent = { Icon(Icons.Outlined.Headphones, null) },
            modifier = Modifier.clickable(onClick = onOpenListenTogether)
        )
        if (ClassicalLowPower.enabled) {
            PlaybackSoundActions(onOpenPlaybackSound, onOpenNoiseMasking)
        }
    }
}

@Composable
private fun MetadataAndPlaybackActions(
    audioInfo: PlaybackAudioInfo?,
    isDismissing: Boolean,
    onOpenSearch: () -> Unit,
    onOpenEditInfo: () -> Unit,
    onShowQualitySwitch: () -> Unit
) {
    if (!ClassicalLowPower.enabled) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.player_match_metadata)) },
            leadingContent = { Icon(Icons.Outlined.Info, null) },
            modifier = Modifier.clickable(
                enabled = !isDismissing,
                onClick = onOpenSearch
            )
        )
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.player_edit_metadata)) },
        leadingContent = { Icon(Icons.Outlined.Edit, null) },
        modifier = Modifier.clickable(onClick = onOpenEditInfo)
    )
    if (audioInfo?.qualityOptions.orEmpty().size > 1) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.nowplaying_quality_switch_title)) },
            leadingContent = { Icon(Icons.Outlined.MusicNote, null) },
            supportingContent = audioInfo?.qualityLabel
                ?.takeIf { it.isNotBlank() }
                ?.let { label -> { Text(label) } },
            modifier = Modifier.clickable(onClick = onShowQualitySwitch)
        )
    }
}

@Composable
private fun PlaybackSoundActions(
    onOpenPlaybackSound: () -> Unit,
    onOpenNoiseMasking: () -> Unit
) {
    ListItem(
        headlineContent = {
            Text(stringResource(if (ClassicalLowPower.enabled) R.string.mov_sound_title else R.string.nowplaying_audio_effects_title))
        },
        leadingContent = { Icon(Icons.Outlined.Tune, null) },
        modifier = Modifier.clickable(onClick = onOpenPlaybackSound)
    )
    val noiseMasking by PlayerManager.backgroundSoundState.collectAsStateWithLifecycle()
    ListItem(
        headlineContent = { Text(stringResource(R.string.noise_masking_title)) },
        leadingContent = { Icon(Icons.Outlined.Headphones, null) },
        supportingContent = {
            Text(stringResource(if (noiseMasking.enabled && PlayerManager.backgroundSoundAvailable())
                R.string.noise_masking_active else R.string.noise_masking_desc))
        },
        modifier = Modifier.clickable(onClick = onOpenNoiseMasking)
    )
}

@Composable
private fun DownloadOrDetailsAction(
    viewModel: NowPlayingViewModel,
    song: SongItem,
    isLocalSong: Boolean,
    onShowSongDetails: () -> Unit
) {
    if (isLocalSong && !ClassicalLowPower.enabled) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.local_song_open_details)) },
            leadingContent = { Icon(Icons.Outlined.Info, null) },
            modifier = Modifier.clickable(onClick = onShowSongDetails)
        )
        return
    }

    val context = LocalContext.current
    val downloadPresenceVersion by GlobalDownloadManager.downloadPresenceVersion
        .collectAsStateWithLifecycle()
    if (isLocalSong) {
        // An imported file can share a recording identity with a different downloaded copy.
        val copy = remember(downloadPresenceVersion, song) {
            GlobalDownloadManager.findDownloadedSongCached(song)?.takeIf { download ->
                song.localReferences().any { it == download.filePath || it == download.mediaUri }
            }
        } ?: return
        val confirmed by produceState(false, copy, downloadPresenceVersion) {
            value = withContext(Dispatchers.IO) { LibraryDownloadEvidence(context).confirmed(copy) }
        }
        if (confirmed) DownloadedStatus()
        return
    }
    val hasLocalDownload = remember(downloadPresenceVersion, song) { hasCachedLocalDownload(song) }
    val downloadSongKey = remember(song) { song.stableKey() }
    val currentTaskFlow = remember(downloadSongKey) {
        GlobalDownloadManager.downloadTasks
            .map { tasks -> tasks.firstOrNull { it.song.stableKey() == downloadSongKey } }
            .distinctUntilChanged()
    }
    val initialTask = remember(downloadSongKey) {
        GlobalDownloadManager.downloadTasks.value.firstOrNull { it.song.stableKey() == downloadSongKey }
    }
    val currentTask by currentTaskFlow.collectAsStateWithLifecycle(initialValue = initialTask)
    val action = songDownloadAction(hasLocalDownload, currentTask)
    if (action == SongDownloadAction.DOWNLOADED) {
        DownloadedStatus()
        return
    }

    ListItem(
        headlineContent = { Text(stringResource(action.label)) },
        leadingContent = { Icon(Icons.Outlined.Download, null) },
        supportingContent = {
            if (action != SongDownloadAction.DOWNLOAD) DownloadProgressContent(currentTask)
        },
        modifier = Modifier.clickable {
            when (action) {
                SongDownloadAction.CANCEL -> viewModel.cancelDownload(downloadSongKey)
                SongDownloadAction.RESUME -> viewModel.resumeDownload(context, downloadSongKey)
                SongDownloadAction.RETRY -> viewModel.retryDownload(context, song)
                SongDownloadAction.DOWNLOAD -> viewModel.downloadSong(context, song)
                SongDownloadAction.DOWNLOADED -> Unit
            }
        }
    )
}

@Composable
private fun DownloadedStatus() {
    ListItem(
        headlineContent = { Text(stringResource(R.string.downloaded)) },
        leadingContent = { Icon(Icons.Outlined.DownloadDone, null) },
        supportingContent = if (ClassicalLowPower.enabled) {
            { Text(stringResource(R.string.nav_library) + " → " + stringResource(R.string.library_offline)) }
        } else null
    )
}

internal enum class SongDownloadAction(val label: Int) {
    DOWNLOAD(R.string.download_to_local),
    CANCEL(R.string.download_cancel_download),
    RESUME(R.string.download_resume),
    RETRY(R.string.action_retry),
    DOWNLOADED(R.string.downloaded)
}

internal fun songDownloadAction(hasLocalDownload: Boolean, task: DownloadTask?): SongDownloadAction {
    if (shouldHideRemoteDownloadAction(hasLocalDownload, task)) return SongDownloadAction.DOWNLOADED
    return when (task?.status) {
        DownloadStatus.QUEUED,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.WAITING_NETWORK -> SongDownloadAction.CANCEL
        DownloadStatus.FAILED -> SongDownloadAction.RETRY
        DownloadStatus.CANCELLED -> SongDownloadAction.RESUME
        DownloadStatus.COMPLETED, null -> SongDownloadAction.DOWNLOAD
    }
}

@Composable
private fun DownloadProgressContent(task: DownloadTask?) {
    val progress = task?.progress
    when {
        progress?.stage == AudioDownloadManager.DownloadStage.FINALIZING -> {
            Column {
                Text(stringResource(R.string.download_finalizing))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        progress != null -> {
            Column {
                Text(
                    stringResource(
                        R.string.download_progress_file_label,
                        progress.percentage,
                        progress.fileName
                    )
                )
                if (progress.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = {
                            (progress.bytesRead.toFloat() / progress.totalBytes.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
        task?.status == DownloadStatus.FAILED -> Text(stringResource(R.string.download_failed))
        task?.status == DownloadStatus.WAITING_NETWORK -> {
            Text(stringResource(R.string.download_waiting_network_recovery))
        }
    }
}

@Composable
private fun AlbumAndArtistActions(
    song: SongItem,
    onEnterAlbum: (AlbumSummary) -> Unit,
    onOpenArtist: (() -> Unit)?,
    snackbarHostState: SnackbarHostState
) {
    val showNeteaseAlbum = isNeteaseAlbumNavigationSource(song)
    val showNeteaseArtist = onOpenArtist != null && isNeteaseArtistNavigationSource(song)
    if (!showNeteaseAlbum && !showNeteaseArtist) return

    if (showNeteaseAlbum) {
        val albumName = neteaseAlbumDisplayName(song)
        val composeResources = LocalResources.current
        var albumResolveRequest by remember(song) { mutableIntStateOf(0) }
        var resolvingAlbum by remember(song) { mutableStateOf(false) }

        LaunchedEffect(song, albumResolveRequest) {
            if (albumResolveRequest == 0) return@LaunchedEffect
            val album = try {
                resolveNeteaseAlbum(song)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                NPLogger.e("MoreOptionsMainContent", "解析网易云专辑失败", error)
                null
            }
            resolvingAlbum = false
            if (album != null) {
                onEnterAlbum(album)
            } else {
                snackbarHostState.showNeriSnackbar(composeResources.getString(R.string.music_get_detail_failed))
            }
        }

        val albumLabel = if (albumName.isNotBlank()) {
            stringResource(R.string.music_view_album, albumName)
        } else {
            stringResource(R.string.music_view_album_generic)
        }
        ListItem(
            headlineContent = { Text(albumLabel) },
            leadingContent = {
                if (resolvingAlbum) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Outlined.LibraryMusic, null)
                }
            },
            modifier = Modifier.clickable(enabled = !resolvingAlbum) {
                resolvingAlbum = true
                albumResolveRequest++
            }
        )
    }

    if (showNeteaseArtist) {
        val artistName = song.displayArtist().trim()
        val artistLabel = if (artistName.isNotBlank()) {
            stringResource(R.string.music_view_artist, artistName)
        } else {
            stringResource(R.string.music_view_artist_generic)
        }
        ListItem(
            headlineContent = { Text(artistLabel) },
            leadingContent = { Icon(Icons.Outlined.Person, null) },
            modifier = Modifier.clickable(onClick = onOpenArtist)
        )
    }
}

@Composable
private fun OpenInBiliExternalAction(
    song: SongItem,
    queue: List<SongItem>,
    onDismissSheet: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val biliExternalApp = rememberBiliExternalAppPreference()
    val target = remember(song, queue) {
        BiliExternalTarget.fromSong(song, queue)
    } ?: return
    ListItem(
        headlineContent = { Text(biliOpenActionLabel(biliExternalApp)) },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
        modifier = Modifier.clickable {
            val isCurrent = PlayerManager.currentSongFlow.value?.stableKey() == song.stableKey()
            val progressMs = if (isCurrent) PlayerManager.playbackPositionFlow.value else null
            val launchTarget = target.copy(progressMs = progressMs)
            onDismissSheet {
                BiliExternalNavigator.open(context, launchTarget, biliExternalApp)
            }
        }
    )
}

@Composable
private fun OpenInYouTubeExternalAction(
    song: SongItem,
    onDismissSheet: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val target = remember(song) {
        YouTubeExternalTarget.fromSong(song)
    } ?: return
    ListItem(
        headlineContent = { Text(stringResource(R.string.youtube_open_in_youtube)) },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
        modifier = Modifier.clickable {
            val isCurrent = PlayerManager.currentSongFlow.value?.stableKey() == song.stableKey()
            val progressMs = if (isCurrent) PlayerManager.playbackPositionFlow.value else null
            val launchTarget = target.copy(progressMs = progressMs)
            onDismissSheet {
                YouTubeExternalNavigator.open(context, launchTarget)
            }
        }
    )
}

@Composable
private fun ShareSongAction(
    song: SongItem,
    queue: List<SongItem>,
    snackbarHostState: SnackbarHostState,
    onDismissSheet: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val composeResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val share: () -> Unit = share@{
        if (song.isLocalSong()) {
            coroutineScope.launch {
                val shared = runCatching {
                    LocalMediaSupport.shareSongFile(context, song)
                }.getOrDefault(false)
                if (shared) {
                    onDismissSheet {}
                } else {
                    onDismissSheet {}
                    snackbarHostState.showNeriSnackbar(
                        composeResources.getString(R.string.local_song_share_failed)
                    )
                }
            }
            return@share
        }

        val shareUrl = buildRemoteSongShareUrl(song, queue)
        val shareText = if (shareUrl.isNullOrBlank()) {
            "${song.displayName()} - ${song.displayArtist()}"
        } else {
            composeResources.getString(
                R.string.nowplaying_share_song,
                song.displayName(),
                song.displayArtist(),
                shareUrl,
            )
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, shareText)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, null)
        onDismissSheet { context.startActivity(shareIntent) }
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.action_share)) },
        leadingContent = { Icon(Icons.Outlined.Share, null) },
        modifier = Modifier.clickable(onClick = share)
    )
}

@Composable
internal fun PlaybackStatsAction(song: SongItem) {
    val songKey = remember(song) { song.stableKey() }
    val trackStat by produceState<TrackStat?>(initialValue = null, songKey) {
        value = withContext(Dispatchers.IO) {
            AppContainer.playbackStatsRepo.getStatForTrack(songKey)
        }
    }
    val resolvedTrackStat = trackStat ?: return
    var showDialog by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.stats_title)) },
        leadingContent = { Icon(Icons.Outlined.BarChart, null) },
        modifier = Modifier.clickable { showDialog = true }
    )
    if (!showDialog) return

    val totalListenText = statsListenDuration(resolvedTrackStat.totalListenMs)
    AlertDialog(
        onDismissRequest = { showDialog = false },
        icon = { Icon(Icons.Outlined.BarChart, null) },
        title = { Text(stringResource(R.string.stats_title)) },
        shape = RoundedCornerShape(28.dp),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatsCard(R.string.stats_song_total_listen, totalListenText)
                StatsCard(
                    labelRes = R.string.stats_song_play_count_label,
                    value = pluralStringResource(
                        R.plurals.stats_play_count_value,
                        resolvedTrackStat.playCount,
                        resolvedTrackStat.playCount
                    )
                )
            }
        },
        confirmButton = {
            HapticTextButton(onClick = { showDialog = false }) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun StatsCard(labelRes: Int, value: String) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f)
        )
    ) {
        ListItem(
            headlineContent = { Text(stringResource(labelRes)) },
            supportingContent = { Text(value) }
        )
    }
}
