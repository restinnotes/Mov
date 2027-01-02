package moe.ouom.neriplayer.ui.screen

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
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
import moe.ouom.neriplayer.core.player.playback.PlaybackOrderMode
import moe.ouom.neriplayer.data.library.LibraryDownloadEvidence
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.data.settings.MAX_NOW_PLAYING_QUICK_ACTIONS
import moe.ouom.neriplayer.data.settings.NowPlayingQuickAction
import moe.ouom.neriplayer.data.settings.resolveOverflowNowPlayingQuickActions
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetScrollGuard
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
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
    onDismissSheet: (() -> Unit) -> Unit,
    visiblePlayerQuickActions: List<NowPlayingQuickAction>? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onChooseCollection: (() -> Unit)? = null,
    playbackMode: PlaybackOrderMode = PlaybackOrderMode.SEQUENTIAL,
    onCyclePlaybackMode: (() -> Unit)? = null,
    sleepTimerActive: Boolean = false,
    onOpenSleepTimer: (() -> Unit)? = null,
    volumeNormalizationEnabled: Boolean = false,
    onToggleVolumeNormalization: ((Boolean) -> Unit)? = null,
    onOpenCustomizeActions: (() -> Unit)? = null
) {
    val overflowPool = remember(visiblePlayerQuickActions) {
        visiblePlayerQuickActions?.let(::resolveOverflowNowPlayingQuickActions)
    }

    val context = LocalContext.current
    val composeResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val biliExternalApp = rememberBiliExternalAppPreference()
    val noiseMasking by PlayerManager.backgroundSoundState.collectAsStateWithLifecycle()
    val accentPrimary = nowPlayingAccentPrimary()
    val defaultTint = MaterialTheme.colorScheme.onSurfaceVariant

    val biliTarget = remember(originalSong, queue) {
        if (PlayerManager.isBiliTrack(originalSong)) {
            BiliExternalTarget.fromSong(originalSong, queue)
        } else null
    }
    val youtubeTarget = remember(originalSong) {
        YouTubeExternalTarget.fromSong(originalSong)
    }
    val canSwitchQuality = currentPlaybackAudioInfo?.qualityOptions.orEmpty().size > 1

    // Download state (computed once so quick tile & list row share it cleanly)
    val downloadPresenceVersion by GlobalDownloadManager.downloadPresenceVersion
        .collectAsStateWithLifecycle()
    val downloadSongKey = remember(originalSong) { originalSong.stableKey() }
    val currentTaskFlow = remember(downloadSongKey) {
        GlobalDownloadManager.downloadTasks
            .map { tasks -> tasks.firstOrNull { it.song.stableKey() == downloadSongKey } }
            .distinctUntilChanged()
    }
    val initialTask = remember(downloadSongKey) {
        GlobalDownloadManager.downloadTasks.value.firstOrNull { it.song.stableKey() == downloadSongKey }
    }
    val currentDownloadTask by currentTaskFlow.collectAsStateWithLifecycle(initialValue = initialTask)
    val hasLocalDownload = remember(downloadPresenceVersion, originalSong, isLocalSong) {
        !isLocalSong && hasCachedLocalDownload(originalSong)
    }
    val confirmedLocalCopy = if (isLocalSong && ClassicalLowPower.enabled) {
        val copy = remember(downloadPresenceVersion, originalSong) {
            GlobalDownloadManager.findDownloadedSongCached(originalSong)?.takeIf { download ->
                originalSong.localReferences().any { it == download.filePath || it == download.mediaUri }
            }
        }
        produceState(false, copy, downloadPresenceVersion) {
            value = copy != null && withContext(Dispatchers.IO) {
                LibraryDownloadEvidence(context).confirmed(copy)
            }
        }.value
    } else false
    val remoteDownloadAction = remember(hasLocalDownload, currentDownloadTask) {
        songDownloadAction(hasLocalDownload, currentDownloadTask)
    }

    val performShare: () -> Unit = share@{
        if (originalSong.isLocalSong()) {
            coroutineScope.launch {
                val shared = runCatching {
                    LocalMediaSupport.shareSongFile(context, originalSong)
                }.getOrDefault(false)
                onDismissSheet {}
                if (!shared) {
                    snackbarHostState.showNeriSnackbar(
                        composeResources.getString(R.string.local_song_share_failed)
                    )
                }
            }
            return@share
        }
        val shareUrl = buildRemoteSongShareUrl(originalSong, queue)
        val shareText = if (shareUrl.isNullOrBlank()) {
            "${originalSong.displayName()} - ${originalSong.displayArtist()}"
        } else {
            composeResources.getString(
                R.string.nowplaying_share_song,
                originalSong.displayName(),
                originalSong.displayArtist(),
                shareUrl
            )
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, shareText)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, null)
        onDismissSheet { context.startActivity(shareIntent) }
    }

    val performOpenSource: () -> Unit = {
        val isCurrent = PlayerManager.currentSongFlow.value?.stableKey() == originalSong.stableKey()
        val progressMs = if (isCurrent) PlayerManager.playbackPositionFlow.value else null
        when {
            biliTarget != null -> {
                val launchTarget = biliTarget.copy(progressMs = progressMs)
                onDismissSheet { BiliExternalNavigator.open(context, launchTarget, biliExternalApp) }
            }
            youtubeTarget != null -> {
                val launchTarget = youtubeTarget.copy(progressMs = progressMs)
                onDismissSheet { YouTubeExternalNavigator.open(context, launchTarget) }
            }
        }
    }

    val performDownloadAction: () -> Unit = {
        when (remoteDownloadAction) {
            SongDownloadAction.CANCEL -> viewModel.cancelDownload(downloadSongKey)
            SongDownloadAction.RESUME -> viewModel.resumeDownload(context, downloadSongKey)
            SongDownloadAction.RETRY -> viewModel.retryDownload(context, originalSong)
            SongDownloadAction.DOWNLOAD -> viewModel.downloadSong(context, originalSong)
            SongDownloadAction.DOWNLOADED -> Unit
        }
    }

    // Track stats (only when non-classical)
    val trackStat by produceState<TrackStat?>(initialValue = null, downloadSongKey) {
        if (!ClassicalLowPower.enabled) {
            value = withContext(Dispatchers.IO) {
                AppContainer.playbackStatsRepo.getStatForTrack(downloadSongKey)
            }
        }
    }
    var showStatsDialog by remember { mutableStateOf(false) }

    // Netease album resolution
    val showNeteaseAlbum = isNeteaseAlbumNavigationSource(originalSong)
    val showNeteaseArtist = onOpenArtist != null && isNeteaseArtistNavigationSource(originalSong)
    var albumResolveRequest by remember(originalSong) { mutableIntStateOf(0) }
    var resolvingAlbum by remember(originalSong) { mutableStateOf(false) }
    if (showNeteaseAlbum) {
        LaunchedEffect(originalSong, albumResolveRequest) {
            if (albumResolveRequest == 0) return@LaunchedEffect
            val album = try {
                resolveNeteaseAlbum(originalSong)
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
    }

    // Build compact 4-column quick tiles from overflowed actions only
    val quickTiles = buildList {
        if (overflowPool == null) return@buildList
        if (NowPlayingQuickAction.FAVORITE in overflowPool && onToggleFavorite != null) {
            add(
                QuickTileSpec(
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    label = stringResource(R.string.mov_player_quick_favorite),
                    active = isFavorite,
                    tintOverride = if (isFavorite) Color(0xFFE91E63) else null,
                    onClick = {
                        onToggleFavorite()
                        onDismissSheet {}
                    }
                )
            )
        }
        if (NowPlayingQuickAction.SOUND in overflowPool) {
            add(
                QuickTileSpec(
                    icon = Icons.Outlined.Tune,
                    label = stringResource(R.string.mov_player_quick_sound),
                    onClick = onOpenPlaybackSound
                )
            )
        }
        if (NowPlayingQuickAction.NORMALIZE in overflowPool && onToggleVolumeNormalization != null) {
            add(
                QuickTileSpec(
                    icon = Icons.Outlined.GraphicEq,
                    label = stringResource(R.string.mov_player_quick_normalize),
                    active = volumeNormalizationEnabled,
                    onClick = { onToggleVolumeNormalization(!volumeNormalizationEnabled) }
                )
            )
        }
        if (NowPlayingQuickAction.PLAYBACK_MODE in overflowPool && onCyclePlaybackMode != null) {
            val (modeIcon, modeLabelRes) = when (playbackMode) {
                PlaybackOrderMode.SEQUENTIAL ->
                    ImageVector.vectorResource(R.drawable.ic_play_sequential) to R.string.classical_repeat_off
                PlaybackOrderMode.REPEAT_ALL ->
                    Icons.Outlined.Repeat to R.string.classical_repeat_all
                PlaybackOrderMode.REPEAT_ONE ->
                    Icons.Filled.RepeatOne to R.string.classical_repeat_one
                PlaybackOrderMode.SHUFFLE ->
                    Icons.Outlined.Shuffle to R.string.player_shuffle_play
            }
            add(
                QuickTileSpec(
                    icon = modeIcon,
                    label = stringResource(modeLabelRes),
                    active = playbackMode != PlaybackOrderMode.SEQUENTIAL,
                    onClick = onCyclePlaybackMode
                )
            )
        }
        if (NowPlayingQuickAction.SLEEP_TIMER in overflowPool && onOpenSleepTimer != null) {
            add(
                QuickTileSpec(
                    icon = Icons.Outlined.Timer,
                    label = stringResource(
                        if (sleepTimerActive) R.string.sleep_timer_running else R.string.mov_player_quick_sleep_timer
                    ),
                    active = sleepTimerActive,
                    onClick = { onDismissSheet(onOpenSleepTimer) }
                )
            )
        }
        if (NowPlayingQuickAction.PLAYLIST in overflowPool && onChooseCollection != null) {
            add(
                QuickTileSpec(
                    icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                    label = stringResource(R.string.mov_player_quick_playlist),
                    onClick = { onDismissSheet(onChooseCollection) }
                )
            )
        }
        if (NowPlayingQuickAction.QUALITY in overflowPool && canSwitchQuality) {
            add(
                QuickTileSpec(
                    icon = Icons.Outlined.MusicNote,
                    label = stringResource(R.string.mov_player_quick_quality),
                    onClick = onShowQualitySwitch
                )
            )
        }
        if (NowPlayingQuickAction.DOWNLOAD in overflowPool) {
            when {
                isLocalSong && confirmedLocalCopy -> add(
                    QuickTileSpec(
                        icon = Icons.Outlined.DownloadDone,
                        label = stringResource(R.string.downloaded),
                        active = true,
                        onClick = {}
                    )
                )
                !isLocalSong -> {
                    val isDone = remoteDownloadAction == SongDownloadAction.DOWNLOADED
                    val isBusy = remoteDownloadAction == SongDownloadAction.CANCEL
                    val tileLabelRes = when (remoteDownloadAction) {
                        SongDownloadAction.DOWNLOAD -> R.string.mov_player_quick_download
                        SongDownloadAction.CANCEL -> R.string.download_cancel_download
                        SongDownloadAction.RESUME -> R.string.download_resume
                        SongDownloadAction.RETRY -> R.string.action_retry
                        SongDownloadAction.DOWNLOADED -> R.string.downloaded
                    }
                    add(
                        QuickTileSpec(
                            icon = if (isDone) Icons.Outlined.DownloadDone else Icons.Outlined.Download,
                            label = stringResource(tileLabelRes),
                            active = isDone || isBusy,
                            isLoading = isBusy,
                            onClick = performDownloadAction
                        )
                    )
                }
            }
        }
        if (NowPlayingQuickAction.SHARE in overflowPool) {
            add(
                QuickTileSpec(
                    icon = Icons.Outlined.Share,
                    label = stringResource(R.string.mov_player_quick_share),
                    onClick = performShare
                )
            )
        }
        if (NowPlayingQuickAction.OPEN_SOURCE in overflowPool && (biliTarget != null || youtubeTarget != null)) {
            add(
                QuickTileSpec(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    label = stringResource(R.string.mov_player_quick_open_source),
                    onClick = performOpenSource
                )
            )
        }
    }

    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .bottomSheetScrollGuard { scrollState.value == 0 }
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 顶部 4 列紧凑快捷图标格（仅放未外露在播放页的快捷操作）
        if (quickTiles.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickTiles.chunked(4).forEach { rowTiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            QuickActionTile(
                                spec = tile,
                                accentPrimary = accentPrimary,
                                defaultTint = defaultTint,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(4 - rowTiles.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 2. 分组卡片一：声音与播放（避免与快捷格中的「声音与响度」重复）
        val playbackRows = buildList<@Composable () -> Unit> {
            if (overflowPool == null) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Tune,
                        title = stringResource(
                            if (ClassicalLowPower.enabled) R.string.mov_sound_title
                            else R.string.nowplaying_audio_effects_title
                        ),
                        onClick = onOpenPlaybackSound
                    )
                }
            }
            val noiseActive = noiseMasking.enabled && PlayerManager.backgroundSoundAvailable()
            add {
                CompactActionRow(
                    icon = Icons.Outlined.Headphones,
                    title = stringResource(R.string.noise_masking_title),
                    trailingText = if (noiseActive) stringResource(R.string.mov_more_status_on) else null,
                    trailingActive = noiseActive,
                    onClick = onOpenNoiseMasking
                )
            }
            if (PlayerManager.isBiliTrack(originalSong)) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.SkipNext,
                        title = stringResource(R.string.bili_video_skip_manage),
                        onClick = onOpenBiliVideoSkip
                    )
                }
            }
            add {
                CompactActionRow(
                    icon = Icons.Outlined.Headphones,
                    title = stringResource(R.string.listen_together_title),
                    onClick = onOpenListenTogether
                )
            }
        }
        if (playbackRows.isNotEmpty()) {
            MoreOptionsSectionCard(
                title = stringResource(R.string.mov_more_section_playback),
                rows = playbackRows
            )
        }

        // 3. 分组卡片二：曲目与来源
        val trackRows = buildList<@Composable () -> Unit> {
            if (overflowPool == null && canSwitchQuality) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.MusicNote,
                        title = stringResource(R.string.nowplaying_quality_switch_title),
                        trailingText = currentPlaybackAudioInfo?.qualityLabel?.takeIf { it.isNotBlank() },
                        onClick = onShowQualitySwitch
                    )
                }
            }
            if (onViewCover != null) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Image,
                        title = stringResource(R.string.mov_cover_view_original_title),
                        onClick = { onDismissSheet(onViewCover) }
                    )
                }
            }
            if (onShowClassicalSource != null) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        title = stringResource(R.string.classical_source_page_action),
                        onClick = onShowClassicalSource
                    )
                }
            }
            if (!ClassicalLowPower.enabled) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Info,
                        title = stringResource(R.string.player_match_metadata),
                        enabled = !isDismissing,
                        onClick = onOpenSearch
                    )
                }
            }
            add {
                CompactActionRow(
                    icon = Icons.Outlined.Edit,
                    title = stringResource(R.string.player_edit_metadata),
                    onClick = onOpenEditInfo
                )
            }
            if (!ClassicalLowPower.enabled && PlayerManager.isBiliTrack(originalSong) && !isLocalSong) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Info,
                        title = stringResource(R.string.classical_song_details),
                        onClick = onShowSongDetails
                    )
                }
            }
            if (isLocalSong && !ClassicalLowPower.enabled) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Info,
                        title = stringResource(R.string.local_song_open_details),
                        onClick = onShowSongDetails
                    )
                }
            }
            if (overflowPool == null) {
                if (isLocalSong && confirmedLocalCopy) {
                    add {
                        CompactActionRow(
                            icon = Icons.Outlined.DownloadDone,
                            title = stringResource(R.string.downloaded),
                            onClick = {}
                        )
                    }
                } else if (!isLocalSong) {
                    add {
                        DownloadOrDetailsActionRow(
                            action = remoteDownloadAction,
                            task = currentDownloadTask,
                            onClick = performDownloadAction
                        )
                    }
                }
            }
            if (showNeteaseAlbum) {
                val albumName = neteaseAlbumDisplayName(originalSong)
                val albumLabel = if (albumName.isNotBlank()) {
                    stringResource(R.string.music_view_album, albumName)
                } else {
                    stringResource(R.string.music_view_album_generic)
                }
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.LibraryMusic,
                        title = albumLabel,
                        isLoading = resolvingAlbum,
                        enabled = !resolvingAlbum,
                        onClick = {
                            resolvingAlbum = true
                            albumResolveRequest++
                        }
                    )
                }
            }
            if (showNeteaseArtist) {
                val artistName = originalSong.displayArtist().trim()
                val artistLabel = if (artistName.isNotBlank()) {
                    stringResource(R.string.music_view_artist, artistName)
                } else {
                    stringResource(R.string.music_view_artist_generic)
                }
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Person,
                        title = artistLabel,
                        onClick = onOpenArtist
                    )
                }
            }
            if (overflowPool == null && biliTarget != null) {
                add {
                    CompactActionRow(
                        icon = Icons.AutoMirrored.Outlined.OpenInNew,
                        title = biliOpenActionLabel(biliExternalApp),
                        onClick = performOpenSource
                    )
                }
            }
            if (overflowPool == null && youtubeTarget != null) {
                add {
                    CompactActionRow(
                        icon = Icons.AutoMirrored.Outlined.OpenInNew,
                        title = stringResource(R.string.youtube_open_in_youtube),
                        onClick = performOpenSource
                    )
                }
            }
            if (overflowPool == null) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.Share,
                        title = stringResource(R.string.action_share),
                        onClick = performShare
                    )
                }
            }
            val resolvedTrackStat = trackStat
            if (!ClassicalLowPower.enabled && resolvedTrackStat != null) {
                add {
                    CompactActionRow(
                        icon = Icons.Outlined.BarChart,
                        title = stringResource(R.string.stats_title),
                        onClick = { showStatsDialog = true }
                    )
                }
            }
            originalSong.neteaseAccessTag()?.let { accessTag ->
                add {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        NeteaseVipBadge(tag = accessTag)
                        Text(
                            text = stringResource(accessTag.labelRes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        if (trackRows.isNotEmpty()) {
            MoreOptionsSectionCard(
                title = stringResource(R.string.mov_more_section_track),
                rows = trackRows
            )
        }

        // 4. 底部低频入口：自定义播放页按钮（不再占着顶部黄金位置）
        if (onOpenCustomizeActions != null) {
            val selectedCount = visiblePlayerQuickActions?.size ?: 0
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onOpenCustomizeActions)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DashboardCustomize,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = stringResource(R.string.mov_player_customize_actions_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (visiblePlayerQuickActions != null) {
                        Text(
                            text = stringResource(
                                R.string.mov_player_customize_actions_count,
                                selectedCount,
                                MAX_NOW_PLAYING_QUICK_ACTIONS
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    val resolvedStats = trackStat
    if (showStatsDialog && resolvedStats != null) {
        val totalListenText = statsListenDuration(resolvedStats.totalListenMs)
        AlertDialog(
            onDismissRequest = { showStatsDialog = false },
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
                            resolvedStats.playCount,
                            resolvedStats.playCount
                        )
                    )
                }
            },
            confirmButton = {
                HapticTextButton(onClick = { showStatsDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

private data class QuickTileSpec(
    val icon: ImageVector,
    val label: String,
    val active: Boolean = false,
    val isLoading: Boolean = false,
    val tintOverride: Color? = null,
    val onClick: () -> Unit
)

@Composable
private fun QuickActionTile(
    spec: QuickTileSpec,
    accentPrimary: Color,
    defaultTint: Color,
    modifier: Modifier = Modifier
) {
    val containerColor = if (spec.active) {
        (spec.tintOverride ?: accentPrimary).copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    }
    val contentTint = spec.tintOverride ?: if (spec.active) accentPrimary else defaultTint

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = modifier
            .height(68.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = spec.onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (spec.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = contentTint
                )
            } else {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = spec.label,
                    tint = contentTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                color = if (spec.active) contentTint else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MoreOptionsSectionCard(
    title: String,
    rows: List<@Composable () -> Unit>
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp)
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                rows.forEachIndexed { index, row ->
                    row()
                    if (index < rows.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 50.dp, end = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionRow(
    icon: ImageVector,
    title: String,
    trailingText: String? = null,
    trailingActive: Boolean = false,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = if (trailingActive) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DownloadOrDetailsActionRow(
    action: SongDownloadAction,
    task: DownloadTask?,
    onClick: () -> Unit
) {
    if (action == SongDownloadAction.DOWNLOADED) {
        CompactActionRow(
            icon = Icons.Outlined.DownloadDone,
            title = stringResource(R.string.downloaded),
            onClick = {}
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = stringResource(action.label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        if (action != SongDownloadAction.DOWNLOAD) {
            Spacer(Modifier.height(6.dp))
            Box(modifier = Modifier.padding(start = 34.dp)) {
                DownloadProgressContent(task)
            }
        }
    }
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
                Text(
                    stringResource(R.string.download_finalizing),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
        task?.status == DownloadStatus.FAILED -> Text(
            stringResource(R.string.download_failed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
        task?.status == DownloadStatus.WAITING_NETWORK -> Text(
            stringResource(R.string.download_waiting_network_recovery),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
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
