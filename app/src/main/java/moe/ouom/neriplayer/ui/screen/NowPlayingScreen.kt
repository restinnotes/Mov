package moe.ouom.neriplayer.ui.screen

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.screen/NowPlayingScreen
 * Updated: 2026/3/23
 */

import moe.ouom.neriplayer.ui.component.classical.rememberClassicalDisplay
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import moe.ouom.neriplayer.core.player.audio.isBluetoothOutputType
import moe.ouom.neriplayer.core.player.audio.isUsbOutputType
import moe.ouom.neriplayer.core.player.audio.isWiredOutputType
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Timer
import moe.ouom.neriplayer.ui.component.classical.rememberClassicalTitleDisplay
import moe.ouom.neriplayer.ui.component.classical.rememberSingleBiliTitle
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.resolveBiliVideoSkipTargetOptions
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.core.classical.classicalBiliUploaderTarget
import moe.ouom.neriplayer.core.classical.queue.BiliQueueRow
import moe.ouom.neriplayer.core.classical.queue.groupConsecutiveBiliRuns
import moe.ouom.neriplayer.core.classical.queue.hasSplitBiliGroupRuns
import moe.ouom.neriplayer.core.classical.queue.mergeSplitBiliGroup
import moe.ouom.neriplayer.core.classical.queue.moveQueueBlock
import moe.ouom.neriplayer.core.classical.isClassicalBiliCreditSource
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.screen.classical.ClassicalBiliUploaderByline
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.core.api.search.MusicPlatform
import moe.ouom.neriplayer.core.api.search.SongSearchInfo
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.ManagedDownloadStorage
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.playback.PlaybackOrderMode
import moe.ouom.neriplayer.core.player.download.AudioDownloadManager
import moe.ouom.neriplayer.core.player.playback.BiliVideoSkipPlaybackController
import moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.PlaybackAudioSource
import moe.ouom.neriplayer.core.player.model.forSource
import moe.ouom.neriplayer.core.player.model.PlaybackQualityOption
import moe.ouom.neriplayer.core.player.model.PlayerQueueDisplayItem
import moe.ouom.neriplayer.core.player.model.buildPlayerQueueDisplayState
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.model.identity
import moe.ouom.neriplayer.data.model.isSyncableRemoteSong
import moe.ouom.neriplayer.data.local.media.CustomSongCoverStorage
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.system.FavoritesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayCoverUrl
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.model.BiliUploaderSummary
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.data.platform.youtube.isYouTubeMusicSong
import moe.ouom.neriplayer.data.settings.DEFAULT_CLOUD_MUSIC_LYRIC_OFFSET_MS
import moe.ouom.neriplayer.data.settings.DEFAULT_QQ_MUSIC_LYRIC_OFFSET_MS
import moe.ouom.neriplayer.data.settings.LYRIC_DEFAULT_OFFSET_STEP_MS
import moe.ouom.neriplayer.data.settings.LyricFontScalePage
import moe.ouom.neriplayer.data.settings.LyricFontScaleTarget
import moe.ouom.neriplayer.data.settings.LyricFontScales
import moe.ouom.neriplayer.data.settings.MAX_LYRIC_DEFAULT_OFFSET_MS
import moe.ouom.neriplayer.data.settings.MAX_LYRIC_FONT_SCALE
import moe.ouom.neriplayer.data.settings.MIN_LYRIC_DEFAULT_OFFSET_MS
import moe.ouom.neriplayer.data.settings.MIN_LYRIC_FONT_SCALE
import moe.ouom.neriplayer.data.settings.PlaybackControlLayoutPreferences
import moe.ouom.neriplayer.data.settings.ThemeDefaults
import moe.ouom.neriplayer.data.settings.normalizeLyricFontScale
import moe.ouom.neriplayer.data.settings.resolveEffectiveLyricOffsetMs
import moe.ouom.neriplayer.data.settings.scaledLyricFontSize
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.local.LocalSongDetailsDialog
import moe.ouom.neriplayer.ui.component.local.LocalSongSyncConfirmDialog
import moe.ouom.neriplayer.ui.component.playback.NoiseMaskingSheet
import moe.ouom.neriplayer.ui.component.playback.PlaybackSoundSheet
import moe.ouom.neriplayer.ui.component.playback.SongMetadataSearchContent
import moe.ouom.neriplayer.ui.component.playback.NowPlayingCoverPreviewDialog
import moe.ouom.neriplayer.ui.component.playback.PlaybackControlIndicator
import moe.ouom.neriplayer.ui.component.playback.NowPlayingSongTitle
import moe.ouom.neriplayer.ui.component.playback.scaleButtonSize
import moe.ouom.neriplayer.ui.component.playback.scaleIconSize
import moe.ouom.neriplayer.ui.component.playback.PlaybackSourceBadge
import moe.ouom.neriplayer.ui.component.playback.PlaybackSourceType
import moe.ouom.neriplayer.ui.component.playback.rememberDelayedPlaybackWaiting
import moe.ouom.neriplayer.ui.component.playback.SleepTimerDialog
import moe.ouom.neriplayer.ui.component.playback.resolvePlaybackWaiting
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetDragBlocker
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetScrollGuard
import moe.ouom.neriplayer.ui.feedback.NeriOverlaySnackbarHost
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.ui.theme.LocalNeriTargetColorScheme
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.screen.debug.ListenTogetherRoomPanel
import moe.ouom.neriplayer.ui.viewmodel.NowPlayingViewModel
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.screen.classical.ClassicalSourcePane
import moe.ouom.neriplayer.ui.component.classical.rememberPlayingChapters
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel
import moe.ouom.neriplayer.ui.haptic.HapticFeedbackEffect
import moe.ouom.neriplayer.ui.haptic.HapticFilledIconButton
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.util.media.saveCoverToPictures
import org.burnoutcrew.reorderable.ItemPosition
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.SpringDragCancelledAnimation
import org.burnoutcrew.reorderable.detectReorder
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import java.util.Locale
import kotlin.math.roundToInt

private const val LyricsPageTransitionDurationMs = 300
private const val CoverSourceBadgeRevealBufferMs = 120
private const val CoverSourceBadgeRevealDelayMs =
    LyricsPageTransitionDurationMs + CoverSourceBadgeRevealBufferMs
private const val NowPlayingCoverImageCrossfadeMs = 220
private const val QueueSheetMaxHeightFraction = 0.9f
internal val NowPlayingQueueReorderAutoScrollMaxPerFrame = 2.dp
private val QueueReorderDragCancelStiffness = Spring.StiffnessMediumLow
private const val QueueReorderDraggedItemScale = 1.01f
private const val HighUiDensityScaleThreshold = 1.1f
private const val CompactNowPlayingPortraitMaxHeightDp = 600f
private const val PlaybackActionToolbarItemCount = 5
private val PlaybackActionToolbarMinimumTouchTarget = 48.dp
private val PlaybackActionToolbarSmallSlotThreshold = 40.dp
private val NowPlayingMainControlsMinimumSpacing = 4.dp
private val LyricOffsetStepMsFloat = LYRIC_DEFAULT_OFFSET_STEP_MS.toFloat()

internal fun resolveDisplayedNowPlayingCoverUrl(
    requestedCoverUrl: String?,
    displayedCoverUrl: String?,
    requestSucceeded: Boolean
): String? {
    val requested = requestedCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
    val displayed = displayedCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        requested == null -> null
        requested == displayed || requestSucceeded -> requested
        else -> displayed
    }
}

@Composable
private fun StableNowPlayingCoverImage(
    coverUrl: String?,
    songKey: String?,
    context: Context,
    coverRequestSizePx: Int,
    offlineMode: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val requestedCoverUrl = coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    var displayedCoverUrl by remember(songKey) { mutableStateOf(requestedCoverUrl) }
    val latestRequestedCoverUrl by rememberUpdatedState(requestedCoverUrl)

    LaunchedEffect(requestedCoverUrl) {
        if (requestedCoverUrl == null) {
            displayedCoverUrl = null
        } else if (displayedCoverUrl == requestedCoverUrl) {
            displayedCoverUrl = requestedCoverUrl
        }
    }

    Box(modifier = modifier) {
        val targetDisplayedCoverUrl = when {
            requestedCoverUrl == null -> null
            displayedCoverUrl == null -> requestedCoverUrl
            else -> displayedCoverUrl
        }
        Crossfade(
            targetState = targetDisplayedCoverUrl,
            animationSpec = if (targetDisplayedCoverUrl == null) {
                snap()
            } else {
                tween(durationMillis = NowPlayingCoverImageCrossfadeMs)
            },
            label = "NowPlayingCoverImage"
        ) { displayedCover ->
            if (displayedCover.isNullOrBlank()) {
                Box(modifier = Modifier.fillMaxSize())
            } else {
                AsyncImage(
                    model = remember(
                        context,
                        displayedCover,
                        coverRequestSizePx,
                        offlineMode
                    ) {
                        offlineCachedImageRequest(
                            context = context,
                            data = displayedCover,
                            sizePx = coverRequestSizePx,
                            allowHardware = false,
                            crossfade = false,
                            offlineMode = offlineMode
                        )
                    },
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (requestedCoverUrl != null && requestedCoverUrl != displayedCoverUrl) {
            AsyncImage(
                model = remember(
                    context,
                    requestedCoverUrl,
                    coverRequestSizePx,
                    offlineMode
                ) {
                    offlineCachedImageRequest(
                        context = context,
                        data = requestedCoverUrl,
                        sizePx = coverRequestSizePx,
                        allowHardware = false,
                        crossfade = false,
                        offlineMode = offlineMode
                    )
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0f },
                onSuccess = {
                    if (latestRequestedCoverUrl == requestedCoverUrl) {
                        displayedCoverUrl = resolveDisplayedNowPlayingCoverUrl(
                            requestedCoverUrl = requestedCoverUrl,
                            displayedCoverUrl = displayedCoverUrl,
                            requestSucceeded = true
                        )
                    }
                }
            )
        }
    }
}

internal enum class NowPlayingWideLyricsMode {
    NO_LYRICS,
    ADVANCED,
    SYNCED
}

internal enum class NowPlayingLyricsSharedTransitionElement(
    val key: String
) {
    BACK("btn_back"),
    COVER("cover_image"),
    ARTIST("song_artist"),
    PROGRESS("progress_bar"),
    PREVIOUS("player_previous"),
    PLAY("play_button"),
    NEXT("player_next")
}

internal fun resolveNowPlayingWideLyricsMode(
    hasLyrics: Boolean,
    advancedLyricsEnabled: Boolean
): NowPlayingWideLyricsMode = when {
    !hasLyrics -> NowPlayingWideLyricsMode.NO_LYRICS
    advancedLyricsEnabled -> NowPlayingWideLyricsMode.ADVANCED
    else -> NowPlayingWideLyricsMode.SYNCED
}

internal fun shouldUseCompactNowPlayingPortraitLayout(
    isLandscape: Boolean,
    availableHeightDp: Float,
    uiDensityScale: Float
): Boolean {
    if (isLandscape) {
        return false
    }
    return uiDensityScale >= HighUiDensityScaleThreshold ||
        (availableHeightDp > 0f && availableHeightDp <= CompactNowPlayingPortraitMaxHeightDp)
}

internal fun shouldShowNowPlayingCoverLyrics(
    coverLyricsEnabled: Boolean,
    useCompactPortraitLayout: Boolean
): Boolean = coverLyricsEnabled && !useCompactPortraitLayout

internal fun shouldOpenNowPlayingCoverPreviewOnTap(song: SongItem?): Boolean =
    song != null && !song.isLocalSong()

internal fun shouldOpenNowPlayingCoverPreviewOnLongPress(song: SongItem?): Boolean =
    song != null

internal fun shouldUseNowPlayingToolbarDock(
    toolbarDockEnabled: Boolean,
    useCompactPortraitLayout: Boolean,
    controlsAtBottom: Boolean = false
): Boolean = toolbarDockEnabled && !useCompactPortraitLayout && !controlsAtBottom

internal data class PlaybackActionToolbarLayout(
    val horizontalPadding: Dp,
    val minimumInteractiveComponentSize: Dp,
    val iconSize: Dp,
    val useEqualWidthSlots: Boolean
)

internal fun resolvePlaybackActionToolbarLayout(
    availableWidth: Dp,
    preferredHorizontalPadding: Dp,
    defaultIconSize: Dp,
    preferredMinimumTouchTarget: Dp = PlaybackActionToolbarMinimumTouchTarget
): PlaybackActionToolbarLayout {
    val minimumTouchTarget = preferredMinimumTouchTarget.coerceAtLeast(0.dp)
    val preferredSlotWidth = (
        (availableWidth - preferredHorizontalPadding * 2) / PlaybackActionToolbarItemCount
        ).coerceAtLeast(0.dp)
    if (preferredSlotWidth >= minimumTouchTarget) {
        return PlaybackActionToolbarLayout(
            horizontalPadding = preferredHorizontalPadding,
            minimumInteractiveComponentSize = minimumTouchTarget,
            iconSize = defaultIconSize,
            useEqualWidthSlots = false
        )
    }

    val compactSlotWidth = (availableWidth / PlaybackActionToolbarItemCount).coerceAtLeast(0.dp)
    return PlaybackActionToolbarLayout(
        horizontalPadding = 0.dp,
        minimumInteractiveComponentSize = minOf(
            minimumTouchTarget,
            compactSlotWidth
        ),
        iconSize = if (compactSlotWidth < PlaybackActionToolbarSmallSlotThreshold) {
            18.dp
        } else {
            defaultIconSize
        },
        useEqualWidthSlots = true
    )
}

internal data class NowPlayingMainControlsLayout(
    val secondaryButtonSize: Dp,
    val primaryButtonSize: Dp,
    val spacing: Dp
)

internal fun resolveNowPlayingMainControlsLayout(
    availableWidth: Dp,
    secondaryButtonSize: Dp,
    primaryButtonSize: Dp,
    preferredSpacing: Dp
): NowPlayingMainControlsLayout {
    val gapCount = PlaybackActionToolbarItemCount - 1
    val requestedButtonWidth = secondaryButtonSize * 4 + primaryButtonSize
    val minimumSpacing = minOf(
        NowPlayingMainControlsMinimumSpacing,
        availableWidth / gapCount
    )
    val availableButtonWidth = (availableWidth - minimumSpacing * gapCount)
        .coerceAtLeast(0.dp)
    val buttonScale = if (
        requestedButtonWidth.value > 0f && requestedButtonWidth > availableButtonWidth
    ) {
        (availableButtonWidth.value / requestedButtonWidth.value).coerceIn(0f, 1f)
    } else {
        1f
    }
    val resolvedSecondaryButtonSize = secondaryButtonSize * buttonScale
    val resolvedPrimaryButtonSize = primaryButtonSize * buttonScale
    val maximumSpacing = (
        (availableWidth - resolvedSecondaryButtonSize * 4 - resolvedPrimaryButtonSize) /
            gapCount
        ).coerceAtLeast(0.dp)
    return NowPlayingMainControlsLayout(
        secondaryButtonSize = resolvedSecondaryButtonSize,
        primaryButtonSize = resolvedPrimaryButtonSize,
        spacing = minOf(preferredSpacing, maximumSpacing)
    )
}

internal data class NowPlayingQueueEntry(
    val key: String,
    val queueIndex: Int,
    val song: SongItem
)

internal fun buildNowPlayingQueueEntries(queue: List<SongItem>): List<NowPlayingQueueEntry> {
    return buildNowPlayingQueueEntriesFromDisplayItems(
        queue.mapIndexed { index, song ->
            PlayerQueueDisplayItem(
                queueIndex = index,
                song = song
            )
        }
    )
}

internal fun buildNowPlayingQueueEntriesFromDisplayItems(
    displayItems: List<PlayerQueueDisplayItem>
): List<NowPlayingQueueEntry> {
    val occurrenceByStableKey = mutableMapOf<String, Int>()
    return displayItems.map { item ->
        val stableKey = item.song.stableKey()
        val occurrence = occurrenceByStableKey.getOrDefault(stableKey, 0)
        occurrenceByStableKey[stableKey] = occurrence + 1
        NowPlayingQueueEntry(
            key = "$occurrence:$stableKey",
            queueIndex = item.queueIndex,
            song = item.song
        )
    }
}

internal fun moveNowPlayingQueueEntry(
    entries: MutableList<NowPlayingQueueEntry>,
    fromKey: String,
    toKey: String
): Boolean {
    val fromIndex = entries.indexOfFirst { it.key == fromKey }
    val toIndex = entries.indexOfFirst { it.key == toKey }
    if (fromIndex == -1 || toIndex == -1 || fromIndex == toIndex) return false
    entries.add(toIndex, entries.removeAt(fromIndex))
    return true
}

internal fun moveNowPlayingQueueBlock(
    entries: MutableList<NowPlayingQueueEntry>,
    rows: List<BiliQueueRow>,
    collapsedGroups: Set<String>,
    fromKey: String,
    toKey: String
): Boolean {
    if (fromKey == toKey) return false
    val headersByKey = rows
        .filterIsInstance<BiliQueueRow.GroupHeader>()
        .associateBy { "header:${it.groupKey}" }
    val groupByQueueIndex = buildMap<Int, BiliQueueRow.GroupHeader> {
        headersByKey.values.forEach { header ->
            for (idx in header.firstQueueIndex until (header.firstQueueIndex + header.count)) {
                put(idx, header)
            }
        }
    }

    val fromHeader = headersByKey[fromKey]
    if (fromHeader != null) {
        val fromStart = fromHeader.firstQueueIndex
        val fromCount = fromHeader.count
        val fromEnd = fromStart + fromCount
        val toHeader = headersByKey[toKey]
        val (targetStart, targetEnd) = if (toHeader != null) {
            toHeader.firstQueueIndex to (toHeader.firstQueueIndex + toHeader.count)
        } else {
            val toIndex = entries.indexOfFirst { it.key == toKey }
            if (toIndex == -1 || toIndex in fromStart until fromEnd) return false
            val enclosing = groupByQueueIndex[toIndex]
            if (enclosing != null) {
                enclosing.firstQueueIndex to (enclosing.firstQueueIndex + enclosing.count)
            } else {
                toIndex to (toIndex + 1)
            }
        }
        if (targetStart < fromEnd && targetEnd > fromStart) return false
        val destStart = if (fromStart > targetStart) targetStart else targetEnd - fromCount
        val reordered = moveQueueBlock(entries.toList(), fromStart, fromCount, destStart)
            ?: return false
        entries.clear()
        entries.addAll(reordered)
        return true
    }

    val toHeader = headersByKey[toKey]
    if (toHeader != null) {
        val fromIndex = entries.indexOfFirst { it.key == fromKey }
        if (fromIndex == -1) return false
        val toStart = toHeader.firstQueueIndex
        val toEnd = toStart + toHeader.count
        if (fromIndex in toStart until toEnd) return false
        val isCollapsed = toHeader.groupKey in collapsedGroups
        val destIndex = if (isCollapsed) {
            if (fromIndex > toStart) toStart else toEnd - 1
        } else {
            if (fromIndex > toStart) toStart
            else if (fromIndex == toStart - 1) return false
            else toStart - 1
        }
        if (destIndex == fromIndex || destIndex !in entries.indices) return false
        entries.add(destIndex, entries.removeAt(fromIndex))
        return true
    }

    return moveNowPlayingQueueEntry(entries, fromKey, toKey)
}

internal fun syncNowPlayingQueueEntries(
    entries: MutableList<NowPlayingQueueEntry>,
    sourceEntries: List<NowPlayingQueueEntry>
): Boolean {
    if (entries == sourceEntries) return false
    entries.clear()
    entries.addAll(sourceEntries)
    return true
}

internal fun resolveNowPlayingQueueCurrentIndexAfterReorder(
    queueSize: Int,
    currentIndex: Int,
    currentIndexByKey: Int
): Int {
    if (queueSize <= 0) return -1
    if (currentIndexByKey in 0 until queueSize) return currentIndexByKey
    return currentIndex.coerceIn(0, queueSize - 1)
}

internal fun resolveNowPlayingQueueScrollTarget(
    queueSize: Int,
    currentIndex: Int
): Int? = currentIndex.takeIf { it in 0 until queueSize }

internal fun shouldUpdateNowPlayingQueueScroll(
    targetIndex: Int,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int
): Boolean = firstVisibleItemIndex != targetIndex || firstVisibleItemScrollOffset != 0

internal fun shouldAutoLocateNowPlayingQueue(
    selectionMode: Boolean,
    queueOrderDirty: Boolean
): Boolean = !selectionMode && !queueOrderDirty

internal fun isNowPlayingQueueReorderEnabled(
    selectionMode: Boolean,
    allowQueueReorder: Boolean
): Boolean = selectionMode && allowQueueReorder

internal fun shouldShowNowPlayingQueueDragHandle(
    selectionMode: Boolean,
    allowQueueReorder: Boolean
): Boolean = isNowPlayingQueueReorderEnabled(
    selectionMode = selectionMode,
    allowQueueReorder = allowQueueReorder
)

internal fun resolveNowPlayingQueueSelectedSongs(
    queue: List<SongItem>,
    selectedKeys: Set<String>
): List<SongItem> {
    if (selectedKeys.isEmpty()) return emptyList()
    return buildNowPlayingQueueEntries(queue).mapNotNull { entry ->
        entry.song.takeIf { entry.key in selectedKeys }
    }
}

internal fun invertNowPlayingQueueSelection(
    queue: List<SongItem>,
    selectedKeys: Set<String>
): Set<String> {
    return buildNowPlayingQueueEntries(queue).mapNotNullTo(LinkedHashSet()) { entry ->
        entry.key.takeUnless(selectedKeys::contains)
    }
}

/**
 * Classical 队列分组合头：同一视频的连续分P成组显示，大标题默认展开，
 * 点标题收缩/展开。仅 classical；official 走平面列表。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingQueueGroupHeader(
    title: String,
    count: Int,
    totalDurationMs: Long,
    coverUrl: String?,
    offlineMode: Boolean,
    marksCurrent: Boolean,
    expanded: Boolean,
    selectionMode: Boolean,
    canMergeSplit: Boolean,
    canMoveToEnd: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    onOpenParts: () -> Unit,
    onMergeSplit: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemoveGroup: () -> Unit,
    dragHandle: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val currentDescription = stringResource(R.string.classical_queue_group_contains_current)
    var showMenu by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onToggle,
                onLongClick = onLongPress,
            )
            .then(if (marksCurrent) Modifier.semantics { stateDescription = currentDescription } else Modifier),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MovRecordingLeadingColumn(
                cover = coverUrl,
                offlineMode = offlineMode,
                durationMs = totalDurationMs,
                current = marksCurrent,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (marksCurrent) {
                        Box(Modifier.size(7.dp).background(nowPlayingAccentPrimary(), CircleShape))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.classical_queue_part_count, count, count),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.classical_all_parts),
                        style = MaterialTheme.typography.labelMedium,
                        color = nowPlayingAccentPrimary(),
                        modifier = Modifier.clickable(onClick = onOpenParts).padding(vertical = 2.dp)
                    )
                }
            }
            if (selectionMode && dragHandle != null) {
                dragHandle()
            } else if (!selectionMode) {
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.action_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        if (canMergeSplit) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.classical_queue_merge_split_group)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.CallMerge, null) },
                                onClick = {
                                    showMenu = false
                                    onMergeSplit()
                                }
                            )
                        }
                        if (canMoveToEnd) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.classical_queue_move_group_to_end)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null) },
                                onClick = {
                                    showMenu = false
                                    onMoveToEnd()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.classical_queue_remove_group),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMenu = false
                                onRemoveGroup()
                            }
                        )
                    }
                }
            }
            Icon(
                imageVector = if (expanded) {
                    Icons.Filled.ExpandLess
                } else {
                    Icons.Filled.ExpandMore
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

internal data class ClassicalQueueTrackText(val title: String, val subtitle: String)

internal fun classicalQueueTrackText(
    display: ClassicalDisplayFields,
    inGroup: Boolean,
    fallbackArtist: String,
    showPartArtist: Boolean,
): ClassicalQueueTrackText {
    val title = display.titleWithWorkNumber(includeComposer = false)
    val composer = display.composer?.trim()?.takeIf { !inGroup && it.isNotEmpty() && !title.contains(it, ignoreCase = true) }
    val subtitle = if (inGroup) {
        listOfNotNull(
            display.recordingDate,
            display.performer ?: fallbackArtist.takeIf { showPartArtist && it.isNotBlank() },
            display.note,
        ).distinct().joinToString(" · ")
    } else {
        listOfNotNull(
            composer,
            display.secondaryLine(uploader = fallbackArtist, includeCatalogue = false).takeIf(String::isNotBlank),
        ).distinct().joinToString(" · ")
    }
    return ClassicalQueueTrackText(title, subtitle)
}

@Composable
private fun NowPlayingQueueRow(
    modifier: Modifier = Modifier,
    index: Int,
    song: SongItem,
    isCurrent: Boolean,
    isFavoriteSong: Boolean,
    offlineMode: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    classical: Boolean,
    compactPart: Boolean = false,
    partLabel: String? = null,
    showPartArtist: Boolean = false,
    onPlay: () -> Unit,
    onLongPress: () -> Unit,
    onToggleSelect: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToEnd: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onRemoveFromQueue: () -> Unit,
    onOpenPlaybackSource: (() -> Unit)?,
    dragHandle: @Composable (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coverUrl = remember(song, context) { song.displayCoverUrl(context) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val classicalRow = if (classical) {
        val rawTitle = rememberSingleBiliTitle(song) ?: song.displayName()
        remember(song, compactPart, showPartArtist, rawTitle) {
            val credit = classicalRecordingCredit(song)
            val uploader = credit.uploader ?: credit.platform
            if (compactPart) {
                ClassicalRecordingRowText(
                    title = rawTitle,
                    composer = null,
                    performer = song.customArtist?.trim()?.takeIf(String::isNotEmpty)
                        ?: song.displayArtist().trim().takeIf { showPartArtist && it.isNotEmpty() },
                    recordingInfo = null,
                    uploader = null,
                )
            } else {
                val artist = if (uploader != null) {
                    song.customArtist?.trim()?.takeIf { it.isNotEmpty() && !it.equals(uploader, ignoreCase = true) }
                } else {
                    song.displayArtist().trim().takeIf(String::isNotEmpty)
                }
                ClassicalRecordingRowText(
                    title = rawTitle,
                    composer = null,
                    performer = if (uploader != null) artist else null,
                    recordingInfo = if (uploader == null) artist else null,
                    uploader = uploader,
                )
            }
        }
    } else null
    val isCurrentClassical = classical && isCurrent
    val rowShape = if (classical) MovShapes.Row else RoundedCornerShape(20.dp)
    val accentPrimary = nowPlayingAccentPrimary()
    val accentPrimaryContainer = nowPlayingAccentPrimaryContainer()
    val containerColor = when {
        isCurrentClassical -> accentPrimaryContainer.copy(alpha = 0.55f)
        selected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.64f)
        isCurrent -> accentPrimaryContainer.copy(alpha = 0.42f)
        compactPart -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (compactPart) 48.dp else 64.dp)
            .clip(rowShape)
            .combinedClickable(
                onClick = {
                    if (selectionMode) {
                        onToggleSelect()
                    } else {
                        onPlay()
                    }
                },
                onLongClick = onLongPress
            ),
        shape = rowShape,
        color = containerColor
    ) {
        if (classical && classicalRow != null) {
            val source = remember(song) { song.movRecordingSource() }
            Row(
                modifier = Modifier.padding(
                    start = 10.dp,
                    end = if (selectionMode && dragHandle != null) 6.dp else 12.dp,
                    top = if (compactPart) 6.dp else 8.dp,
                    bottom = if (compactPart) 6.dp else 8.dp,
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    Icon(
                        imageVector = if (selected) {
                            Icons.Filled.CheckBox
                        } else {
                            Icons.Filled.CheckBoxOutlineBlank
                        },
                        contentDescription = if (selected) {
                            stringResource(R.string.common_selected)
                        } else {
                            stringResource(R.string.action_select)
                        },
                        tint = if (selected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                MovRecordingLeadingColumn(
                    cover = if (compactPart) null else coverUrl,
                    offlineMode = offlineMode,
                    durationMs = song.durationMs,
                    indexText = if (compactPart) partLabel else null,
                    current = isCurrentClassical,
                    showCover = !compactPart,
                )
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = classicalRow.title.ifBlank { song.displayName() },
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp),
                        color = if (isCurrentClassical) accentPrimary
                            else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ClassicalRecordingRowMetadata(
                        line = classicalRow,
                        color = if (isCurrentClassical) {
                            accentPrimary.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        source = if (compactPart) MovRecordingSource.UNKNOWN else source,
                    )
                }
                if (selectionMode && dragHandle != null) {
                    dragHandle()
                }
            }
            return@Surface
        }
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Icon(
                    imageVector = if (selected) {
                        Icons.Filled.CheckBox
                    } else {
                        Icons.Filled.CheckBoxOutlineBlank
                    },
                    contentDescription = if (selected) {
                        stringResource(R.string.common_selected)
                    } else {
                        stringResource(R.string.action_select)
                    },
                    tint = if (selected) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            Box(
                modifier = Modifier.width(34.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isCurrent) {
                        accentPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1
                )
            }
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = offlineCachedImageRequest(
                        context = context,
                        data = coverUrl,
                        sizePx = 128,
                        allowHardware = false,
                        crossfade = true,
                        offlineMode = offlineMode
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            } else {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.64f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = song.displayName(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = song.displayArtist(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isCurrent && !selectionMode) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = stringResource(R.string.nowplaying_queue_current_item),
                    tint = accentPrimary,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            if (!selectionMode) {
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.common_more_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_playlist_play_next)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.SkipNext,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                onPlayNext()
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_add_to_end)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                onAddToEnd()
                                showMoreMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (isFavoriteSong) {
                                            R.string.favorite_remove
                                        } else {
                                            R.string.favorite_add
                                        }
                                    )
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isFavoriteSong) {
                                        Icons.Filled.Favorite
                                    } else {
                                        Icons.Outlined.FavoriteBorder
                                    },
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                onFavoriteToggle()
                                showMoreMenu = false
                            }
                        )
                        if (onOpenPlaybackSource != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cd_open_current_playback_source)) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.LibraryMusic, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenPlaybackSource()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.nowplaying_queue_remove)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                onRemoveFromQueue()
                                showMoreMenu = false
                            }
                        )
                    }
                }
            } else if (dragHandle != null) {
                dragHandle()
            }
        }
    }
}

@Composable
private fun NowPlayingQueueSelectionToolbar(
    selectedCount: Int,
    allSelected: Boolean,
    canExport: Boolean,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onExport: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onRemoveSelected: (() -> Unit)? = null,
    onExitSelection: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HapticIconButton(onClick = onExitSelection) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_cancel)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.common_selected),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = pluralStringResource(
                    R.plurals.common_selected_count,
                    selectedCount,
                    selectedCount
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HapticIconButton(onClick = onSelectAll) {
            Icon(
                imageVector = if (allSelected) {
                    Icons.Filled.CheckBox
                } else {
                    Icons.Filled.CheckBoxOutlineBlank
                },
                contentDescription = if (allSelected) {
                    stringResource(R.string.action_deselect_all)
                } else {
                    stringResource(R.string.action_select_all)
                }
            )
        }
        HapticTextButton(onClick = onInvertSelection) {
            Text(stringResource(R.string.action_inverse_select))
        }
        if (onDownload != null) {
            HapticIconButton(
                enabled = canExport,
                onClick = onDownload
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = stringResource(R.string.cd_download_selected)
                )
            }
        }
        if (onRemoveSelected != null) {
            HapticIconButton(
                enabled = canExport,
                onClick = onRemoveSelected
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.nowplaying_queue_remove)
                )
            }
        }
        HapticIconButton(
            enabled = canExport,
            onClick = onExport
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                contentDescription = stringResource(R.string.cd_export_playlist)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingQueueSheet(
    displayedQueueItems: List<PlayerQueueDisplayItem>,
    currentIndexInDisplay: Int,
    offlineMode: Boolean,
    allowQueueReorder: Boolean,
    onDismissRequest: () -> Unit,
    onQueueCleared: () -> Unit,
    onOpenCurrentPlaybackSource: (() -> Unit)? = null,
    onOpenBiliParts: (SongItem) -> Unit = {},
    embedded: Boolean = false,
    isActivePage: Boolean = true
) {
    val context = LocalContext.current
    val screenScope = rememberCoroutineScope()
    val localPlaylistRepo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val previousQueue by PlayerManager.previousQueue.collectAsStateWithLifecycle()
    val playerPlaylists by PlayerManager.playlistsFlow.collectAsStateWithLifecycle()
    val allLocalPlaylists by localPlaylistRepo.playlists.collectAsStateWithLifecycle(
        initialValue = playerPlaylists
    )
    val displayedQueue = remember(displayedQueueItems) {
        displayedQueueItems.map { it.song }
    }
    val favoriteSongs = remember(allLocalPlaylists, context) {
        FavoritesPlaylist.firstOrNull(allLocalPlaylists, context)?.songs.orEmpty()
    }
    val favoriteIdentities = remember(favoriteSongs) {
        favoriteSongs.mapTo(HashSet(favoriteSongs.size)) { it.identity() }
    }
    val favoriteLocalSongs = remember(favoriteSongs) {
        favoriteSongs.filter { LocalSongSupport.isLocalSong(it, null) }
    }
    val latestIsActivePage by rememberUpdatedState(isActivePage)
    val sheetState = if (embedded) null else rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showClearQueueDialog by remember { mutableStateOf(false) }
    val sourceEntries = remember(displayedQueueItems) {
        buildNowPlayingQueueEntriesFromDisplayItems(displayedQueueItems)
    }
    val initialQueueScrollTarget = remember(sourceEntries, currentIndexInDisplay) {
        resolveNowPlayingQueueScrollTarget(
            queueSize = sourceEntries.size,
            currentIndex = currentIndexInDisplay
        )
    }
    val queueListState = rememberLazyListState(
        initialFirstVisibleItemIndex = run {
            val entryTarget = initialQueueScrollTarget ?: return@run 0
            // Classical 分组显示时显示位置与队列序号不一致：初次定位直接包含分组抬头与相邻分 P。
            if (!moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled) {
                return@run entryTarget
            }
            val rows = moe.ouom.neriplayer.core.classical.queue.groupConsecutiveBiliRuns(
                sourceEntries.map { it.song }
            )
            val activeGroup = rows
                .filterIsInstance<BiliQueueRow.Song>()
                .firstOrNull { it.queueIndex == currentIndexInDisplay }
                ?.groupKey
            val initialCollapsed = rows
                .filterIsInstance<BiliQueueRow.GroupHeader>()
                .mapNotNullTo(HashSet()) { header ->
                    header.groupKey.takeIf { it != activeGroup }
                }
            val initialDisplay = buildWindowedNowPlayingQueueRows(
                rows = rows,
                collapsedGroups = initialCollapsed,
                activeQueueIndex = currentIndexInDisplay
            )
            resolveWindowedQueueScrollTarget(initialDisplay, currentIndexInDisplay) ?: 0
        }
    )
    var initialQueuePositioned by remember { mutableStateOf(initialQueueScrollTarget != null) }
    var queueOrderDirty by remember { mutableStateOf(false) }
    val queueEntries = remember {
        mutableStateListOf<NowPlayingQueueEntry>().apply {
            addAll(sourceEntries)
        }
    }
    // 仅在 queueEntries 实际变更时生成快照，避免滑动切页或切歌重组时重复拷贝与 O(N) 相等性扫描
    val queueEntriesSnapshot by remember {
        derivedStateOf { queueEntries.toList() }
    }
    val entryPosByKey = remember(queueEntriesSnapshot) {
        queueEntriesSnapshot.mapIndexed { i, e -> e.key to i }.toMap()
    }
    val currentEntryKey = sourceEntries.getOrNull(currentIndexInDisplay)?.key
    val currentIndexInQueueEntries = currentEntryKey
        ?.let { key -> entryPosByKey[key] }
        ?: currentIndexInDisplay
    val latestCurrentEntryKey by rememberUpdatedState(currentEntryKey)
    val latestCurrentIndexInQueueEntries by rememberUpdatedState(currentIndexInQueueEntries)
    val latestQueueReorderEnabled by rememberUpdatedState(
        isNowPlayingQueueReorderEnabled(
            selectionMode = selectionMode,
            allowQueueReorder = allowQueueReorder
        )
    )
    val latestSourceEntries by rememberUpdatedState(sourceEntries)
    val queueItemKeys by remember {
        derivedStateOf {
            queueEntries.mapTo(LinkedHashSet()) { it.key }
        }
    }
    // Classical groups consecutive Bilibili parts; other builds keep a flat list.
    val classicalQueueGrouping = ClassicalLowPower.enabled
    var collapsedQueueGroups by remember { mutableStateOf(setOf<String>()) }
    var knownQueueGroupKeys by remember { mutableStateOf(setOf<String>()) }
    var lastAutoExpandedGroupKey by remember { mutableStateOf<String?>(null) }
    var draggingGroupEntryKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var draggingGroupHeaderKey by remember { mutableStateOf<String?>(null) }
    var draggingGroupFirstEntryKey by remember { mutableStateOf<String?>(null) }
    var draggingGroupWasExpanded by remember { mutableStateOf(false) }
    var pendingExpandedEntryKey by remember { mutableStateOf<String?>(null) }
    val draggingGroupIndices = remember(queueEntriesSnapshot, draggingGroupEntryKeys) {
        if (draggingGroupEntryKeys.isEmpty()) emptySet()
        else buildSet {
            queueEntriesSnapshot.forEachIndexed { idx, entry ->
                if (entry.key in draggingGroupEntryKeys) add(idx)
            }
        }
    }
    val allQueueRows: List<BiliQueueRow> = remember(
        queueEntriesSnapshot,
        classicalQueueGrouping,
        draggingGroupIndices
    ) {
        if (classicalQueueGrouping) {
            groupConsecutiveBiliRuns(
                songs = queueEntriesSnapshot.map { it.song },
                isolatedIndices = draggingGroupIndices
            )
        } else {
            queueEntriesSnapshot.mapIndexed { index, entry ->
                BiliQueueRow.Song(song = entry.song, queueIndex = index, groupKey = null)
            }
        }
    }
    val splitQueueBvids = remember(allQueueRows, queueEntriesSnapshot) {
        val songs = queueEntriesSnapshot.map { it.song }
        buildSet {
            allQueueRows
                .filterIsInstance<BiliQueueRow.GroupHeader>()
                .mapTo(HashSet()) { it.bvid }
                .forEach { bvid ->
                    if (hasSplitBiliGroupRuns(songs, bvid)) add(bvid)
                }
        }
    }
    val activeQueueGroupKey = remember(allQueueRows, currentIndexInQueueEntries) {
        allQueueRows
            .filterIsInstance<BiliQueueRow.Song>()
            .firstOrNull { it.queueIndex == currentIndexInQueueEntries }
            ?.groupKey
    }
    LaunchedEffect(allQueueRows, activeQueueGroupKey, classicalQueueGrouping, pendingExpandedEntryKey) {
        if (!classicalQueueGrouping) return@LaunchedEffect
        val validGroupKeys = allQueueRows
            .filterIsInstance<BiliQueueRow.GroupHeader>()
            .mapTo(HashSet()) { it.groupKey }
        val newlyAdded = validGroupKeys - knownQueueGroupKeys
        val nextCollapsed = collapsedQueueGroups.intersect(validGroupKeys).toMutableSet()
        // 新增多 P 分组默认折叠，只展开当前正在播放的那一组；保留用户已有手动展开/折叠状态。
        newlyAdded.forEach { key ->
            if (key != activeQueueGroupKey) {
                nextCollapsed.add(key)
            }
        }
        // 切歌进入另一组时，自动展开新激活的组。
        if (activeQueueGroupKey != null && activeQueueGroupKey != lastAutoExpandedGroupKey) {
            nextCollapsed.remove(activeQueueGroupKey)
        }
        // 整组拖拽/合并后，如果原分组处于展开状态，确保合并/移动后的分组保持展开。
        val pendingKey = pendingExpandedEntryKey
        if (pendingKey != null) {
            val targetIdx = queueEntriesSnapshot.indexOfFirst { it.key == pendingKey }
            val targetGroupKey = allQueueRows
                .filterIsInstance<BiliQueueRow.Song>()
                .firstOrNull { it.queueIndex == targetIdx }
                ?.groupKey
            if (targetGroupKey != null) {
                nextCollapsed.remove(targetGroupKey)
                pendingExpandedEntryKey = null
            }
        }
        lastAutoExpandedGroupKey = activeQueueGroupKey
        knownQueueGroupKeys = validGroupKeys
        if (nextCollapsed != collapsedQueueGroups) {
            collapsedQueueGroups = nextCollapsed
        }
    }
    val effectiveCollapsedQueueGroups = remember(collapsedQueueGroups, draggingGroupHeaderKey) {
        val draggingKey = draggingGroupHeaderKey?.removePrefix("header:")
        if (draggingKey != null) collapsedQueueGroups + draggingKey else collapsedQueueGroups
    }
    val queueDisplayRows = remember(
        allQueueRows,
        effectiveCollapsedQueueGroups,
        currentIndexInQueueEntries,
        selectionMode,
        classicalQueueGrouping
    ) {
        if (classicalQueueGrouping) {
            buildWindowedNowPlayingQueueRows(
                rows = allQueueRows,
                collapsedGroups = effectiveCollapsedQueueGroups,
                activeQueueIndex = currentIndexInQueueEntries,
                selectionMode = selectionMode
            )
        } else {
            allQueueRows.map { row ->
                when (row) {
                    is BiliQueueRow.GroupHeader -> NowPlayingQueueDisplayRow.Header(row)
                    is BiliQueueRow.Song -> NowPlayingQueueDisplayRow.Song(row)
                }
            }
        }
    }
    val queueGroupHeaders = remember(queueDisplayRows) {
        queueDisplayRows.filterIsInstance<NowPlayingQueueDisplayRow.Header>()
            .associate { it.row.groupKey to it.row }
    }
    val queueRowKey: (NowPlayingQueueDisplayRow) -> String = { displayRow ->
        when (displayRow) {
            is NowPlayingQueueDisplayRow.Header ->
                "header:${displayRow.row.groupKey}"
            is NowPlayingQueueDisplayRow.Song ->
                queueEntriesSnapshot.getOrNull(displayRow.row.queueIndex)?.key
                    ?: "song:${displayRow.row.queueIndex}"
        }
    }
    val displayPosByRowKey = remember(queueDisplayRows) {
        buildMap {
            queueDisplayRows.forEachIndexed { di, row -> put(queueRowKey(row), di) }
        }
    }
    val selectedSongs by remember {
        derivedStateOf {
            queueEntries.filter { it.key in selectedKeys }.map { it.song }
        }
    }
    val allItemsSelected = queueEntries.isNotEmpty() &&
        selectedKeys.size == queueItemKeys.size &&
        selectedKeys.containsAll(queueItemKeys)
    val latestClassicalQueueGrouping by rememberUpdatedState(classicalQueueGrouping)
    val reorderState = rememberReorderableLazyListState(
        listState = queueListState,
        onMove = { from: ItemPosition, to: ItemPosition ->
            if (!latestQueueReorderEnabled) {
                return@rememberReorderableLazyListState
            }
            val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
            val toKey = to.key as? String ?: return@rememberReorderableLazyListState
            if (!latestClassicalQueueGrouping) {
                if (fromKey.startsWith("header:") || toKey.startsWith("header:")) {
                    return@rememberReorderableLazyListState
                }
                if (moveNowPlayingQueueEntry(queueEntries, fromKey, toKey)) {
                    queueOrderDirty = true
                }
                return@rememberReorderableLazyListState
            }
            val currentSongs = queueEntries.map { it.song }
            var currentIsolated = if (draggingGroupEntryKeys.isEmpty()) {
                emptySet()
            } else {
                buildSet {
                    queueEntries.forEachIndexed { idx, entry ->
                        if (entry.key in draggingGroupEntryKeys) add(idx)
                    }
                }
            }
            var currentRows = groupConsecutiveBiliRuns(currentSongs, isolatedIndices = currentIsolated)
            // 如果首次触发整组拖拽移动早于 LaunchedEffect(isDragging)，立即锁定该分组键避免中途合并丢失 key。
            if (fromKey.startsWith("header:") && draggingGroupHeaderKey != fromKey) {
                val gKey = fromKey.removePrefix("header:")
                val header = currentRows
                    .filterIsInstance<BiliQueueRow.GroupHeader>()
                    .firstOrNull { it.groupKey == gKey }
                if (header != null) {
                    val keys = (header.firstQueueIndex until (header.firstQueueIndex + header.count))
                        .mapNotNullTo(LinkedHashSet()) { queueEntries.getOrNull(it)?.key }
                    draggingGroupHeaderKey = fromKey
                    draggingGroupEntryKeys = keys
                    draggingGroupFirstEntryKey = queueEntries.getOrNull(header.firstQueueIndex)?.key
                    draggingGroupWasExpanded = gKey !in collapsedQueueGroups
                    currentIsolated = (header.firstQueueIndex until (header.firstQueueIndex + header.count)).toSet()
                    currentRows = groupConsecutiveBiliRuns(currentSongs, isolatedIndices = currentIsolated)
                }
            }
            val collapsedNow = draggingGroupHeaderKey
                ?.removePrefix("header:")
                ?.let { collapsedQueueGroups + it }
                ?: collapsedQueueGroups
            if (moveNowPlayingQueueBlock(queueEntries, currentRows, collapsedNow, fromKey, toKey)) {
                queueOrderDirty = true
            }
        },
        onDragEnd = { _, _ ->
            val wasGroupExpanded = draggingGroupWasExpanded
            val draggedFirstKey = draggingGroupFirstEntryKey
            draggingGroupEntryKeys = emptySet()
            draggingGroupHeaderKey = null
            draggingGroupFirstEntryKey = null
            draggingGroupWasExpanded = false
            if (!latestQueueReorderEnabled) {
                if (queueOrderDirty) {
                    queueOrderDirty = false
                    syncNowPlayingQueueEntries(queueEntries, latestSourceEntries)
                }
                return@rememberReorderableLazyListState
            }
            if (!queueOrderDirty) {
                return@rememberReorderableLazyListState
            }
            if (wasGroupExpanded && draggedFirstKey != null) {
                pendingExpandedEntryKey = draggedFirstKey
            }
            val currentKey = latestCurrentEntryKey
            val currentIndexByKey = currentKey
                ?.let { key -> queueEntries.indexOfFirst { it.key == key } }
                ?: -1
            val currentIndexAfterReorder = resolveNowPlayingQueueCurrentIndexAfterReorder(
                queueSize = queueEntries.size,
                currentIndex = latestCurrentIndexInQueueEntries,
                currentIndexByKey = currentIndexByKey
            )
            PlayerManager.reorderQueue(
                queue = queueEntries.map { it.song },
                currentIndexInQueue = currentIndexAfterReorder
            )
            queueOrderDirty = false
        },
        maxScrollPerFrame = NowPlayingQueueReorderAutoScrollMaxPerFrame,
        dragCancelledAnimation = SpringDragCancelledAnimation(
            stiffness = QueueReorderDragCancelStiffness
        )
    )

    fun exitSelection() {
        selectionMode = false
        selectedKeys = emptySet()
    }

    var dismissingQueue by remember { mutableStateOf(false) }

    fun dismissQueue() {
        if (dismissingQueue) return
        dismissingQueue = true
        showExportSheet = false
        showClearQueueDialog = false
        exitSelection()
        screenScope.launch {
            if (!embedded) runCatching { sheetState?.hide() }
            onDismissRequest()
            if (embedded) dismissingQueue = false
        }
    }

    fun locateCurrentQueueItem() {
        val location = resolveWindowedNowPlayingQueueLocation(
            rows = allQueueRows,
            collapsedGroups = collapsedQueueGroups,
            currentQueueIndex = currentIndexInQueueEntries,
            selectionMode = selectionMode
        ) ?: return
        val groupToExpand = location.groupToExpand
        if (groupToExpand != null) {
            collapsedQueueGroups = collapsedQueueGroups - groupToExpand
            // Scroll on the next remeasure, after the previously hidden part has a list row.
            reorderState.listState.requestScrollToItem(location.displayIndex)
        } else {
            screenScope.launch { reorderState.listState.animateScrollToItem(location.displayIndex) }
        }
    }

    fun toggleItem(key: String) {
        selectedKeys = if (key in selectedKeys) {
            selectedKeys - key
        } else {
            selectedKeys + key
        }
    }

    fun toggleQueueSongFavorite(song: SongItem, isFavoriteSong: Boolean) {
        screenScope.launchLocalPlaylistMutation("toggleNowPlayingQueueSongFavorite") {
            if (isFavoriteSong) {
                localPlaylistRepo.removeFromFavorites(song)
            } else {
                localPlaylistRepo.addToFavorites(song)
            }
        }
    }

    LaunchedEffect(sourceEntries) {
        if (!queueOrderDirty) {
            syncNowPlayingQueueEntries(queueEntries, sourceEntries)
        }
    }

    LaunchedEffect(allowQueueReorder) {
        if (!allowQueueReorder && queueOrderDirty) {
            queueOrderDirty = false
            syncNowPlayingQueueEntries(queueEntries, sourceEntries)
        }
    }

    LaunchedEffect(queueEntries.size, currentIndexInQueueEntries, selectionMode, queueOrderDirty, isActivePage) {
        if (!shouldAutoLocateNowPlayingQueue(selectionMode, queueOrderDirty)) {
            return@LaunchedEffect
        }
        val targetIndex = resolveNowPlayingQueueScrollTarget(
            queueSize = queueEntries.size,
            currentIndex = currentIndexInQueueEntries
        ) ?: return@LaunchedEffect
        if (targetIndex !in queueEntries.indices) return@LaunchedEffect
        // 分组显示时优先将抬头与当前相邻分 P 一起纳入首屏视野。
        val targetDisplayIndex = if (classicalQueueGrouping) {
            resolveWindowedQueueScrollTarget(queueDisplayRows, currentIndexInQueueEntries)
        } else {
            queueEntries.getOrNull(targetIndex)?.key?.let { key ->
                displayPosByRowKey[key]
            }
        } ?: return@LaunchedEffect
        if (!shouldUpdateNowPlayingQueueScroll(
                targetIndex = targetDisplayIndex,
                firstVisibleItemIndex = queueListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = queueListState.firstVisibleItemScrollOffset
            )
        ) {
            if (!initialQueuePositioned) initialQueuePositioned = true
            return@LaunchedEffect
        }
        if (!initialQueuePositioned) {
            queueListState.scrollToItem(targetDisplayIndex)
            initialQueuePositioned = true
        } else if (!latestIsActivePage) {
            // 离屏队列页延迟对齐，避免切歌首帧与离屏 LazyColumn 重新布局争抢主线程
            delay(320L)
            queueListState.scrollToItem(targetDisplayIndex)
        } else {
            queueListState.animateScrollToItem(targetDisplayIndex)
        }
    }

    LaunchedEffect(queueItemKeys, selectedKeys) {
        val cleanedKeys = selectedKeys.intersect(queueItemKeys)
        if (cleanedKeys != selectedKeys) selectedKeys = cleanedKeys
        if (queueItemKeys.isEmpty() && selectionMode) exitSelection()
    }

    val queueContent: @Composable () -> Unit = {
        BackHandler(enabled = isActivePage && selectionMode && !showExportSheet) {
            exitSelection()
        }

        BackHandler(enabled = isActivePage && showExportSheet) {
            showExportSheet = false
        }

        if (showClearQueueDialog) {
            NowPlayingQueueClearDialog(
                canClear = displayedQueue.isNotEmpty(),
                sharedQueue = PlayerManager.isListenTogetherActive(),
                onDismiss = { showClearQueueDialog = false },
                onConfirm = {
                    showClearQueueDialog = false
                    if (PlayerManager.clearQueue()) onQueueCleared()
                }
            )
        }

        Box(
            modifier = Modifier
                .then(if (embedded) Modifier.fillMaxSize() else Modifier.fillMaxHeight(QueueSheetMaxHeightFraction)
                    .windowInsetsPadding(WindowInsets.navigationBars))
        ) {
            Column(Modifier.fillMaxSize()) {
                if (selectionMode) {
                    NowPlayingQueueSelectionToolbar(
                        selectedCount = selectedKeys.size,
                        allSelected = allItemsSelected,
                        canExport = selectedSongs.isNotEmpty(),
                        onSelectAll = {
                            selectedKeys = if (allItemsSelected) {
                                emptySet()
                            } else {
                                queueItemKeys
                            }
                        },
                        onInvertSelection = {
                            selectedKeys = invertNowPlayingQueueSelection(
                                queueEntries.map { it.song },
                                selectedKeys
                            )
                        },
                        onDownload = {
                            val onlineSongs = selectedSongs.filterNot { it.isLocalSong() }
                            if (onlineSongs.isNotEmpty()) {
                                moe.ouom.neriplayer.core.download.GlobalDownloadManager.startBatchDownload(
                                    context,
                                    onlineSongs
                                )
                                exitSelection()
                                screenScope.launch {
                                    snackbarHostState.showNeriSnackbar(
                                        context.getString(R.string.mov_queue_download_enqueued, onlineSongs.size)
                                    )
                                }
                            } else {
                                screenScope.launch {
                                    snackbarHostState.showNeriSnackbar(
                                        context.getString(R.string.mov_queue_all_local_no_download)
                                    )
                                }
                            }
                        },
                        onExport = {
                            if (selectedSongs.isNotEmpty()) {
                                showExportSheet = true
                            }
                        },
                        onRemoveSelected = if (classicalQueueGrouping) {
                            {
                                val positions = queueEntries.indices
                                    .filter { queueEntries[it].key in selectedKeys }
                                    .sortedDescending()
                                positions.forEach { PlayerManager.removeQueueItem(it) }
                                exitSelection()
                            }
                        } else null,
                        onExitSelection = ::exitSelection
                    )
                } else {
                    val summary = if (classicalQueueGrouping) {
                        val queueSummary = remember(displayedQueue) {
                            moe.ouom.neriplayer.core.classical.queue.summarizeBiliQueue(displayedQueue)
                        }
                        stringResource(
                            R.string.classical_queue_summary_format,
                            pluralStringResource(R.plurals.classical_queue_work_count, queueSummary.workCount, queueSummary.workCount),
                            pluralStringResource(R.plurals.classical_queue_part_count, queueSummary.itemCount, queueSummary.itemCount),
                            moe.ouom.neriplayer.core.classical.formatClassicalDuration(queueSummary.totalDurationMs)
                        )
                    } else pluralStringResource(
                        R.plurals.nowplaying_queue_count_format, displayedQueue.size, displayedQueue.size
                    )
                    NowPlayingQueueHeader(
                        summary = summary,
                        classical = classicalQueueGrouping,
                        queueSize = displayedQueue.size,
                        hasCurrentItem = currentEntryKey != null,
                        allowQueueReorder = allowQueueReorder,
                        onLocateCurrent = ::locateCurrentQueueItem,
                        onEnterSelection = {
                            selectionMode = true
                            selectedKeys = emptySet()
                        },
                        onRequestClear = { showClearQueueDialog = true },
                        onRestore = previousQueue?.takeUnless { PlayerManager.isListenTogetherActive() }
                            ?.let { snapshot -> { PlayerManager.restorePreviousQueue(snapshot) } }
                    )
                }

                if (classicalQueueGrouping && displayedQueue.size > 1) {
                    moe.ouom.neriplayer.ui.component.classical.MovCoachHintBanner(
                        hintKey = "queue_long_press_v1",
                        text = stringResource(if (allowQueueReorder) R.string.mov_queue_hint_reorder else R.string.mov_queue_hint_multiselect),
                        active = isActivePage && !selectionMode,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                if (displayedQueue.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.nowplaying_queue_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else LazyColumn(
                    state = reorderState.listState,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (allowQueueReorder) {
                                Modifier.reorderable(reorderState)
                            } else {
                                Modifier
                            }
                        )
                        .bottomSheetScrollGuard(),
                    contentPadding = PaddingValues(
                        start = if (classicalQueueGrouping) 12.dp else 16.dp,
                        end = if (classicalQueueGrouping) 12.dp else 16.dp,
                        top = 4.dp,
                        bottom = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (classicalQueueGrouping) 4.dp else 8.dp)
                ) {
                    items(
                        items = queueDisplayRows,
                        key = queueRowKey,
                        contentType = { displayRow ->
                            when (displayRow) {
                                is NowPlayingQueueDisplayRow.Header -> "queue_group_header"
                                is NowPlayingQueueDisplayRow.Song -> "queue_song"
                            }
                        }
                    ) { displayRow ->
                        when (displayRow) {
                            is NowPlayingQueueDisplayRow.Header -> {
                                val row = displayRow.row
                                val headerKey = "header:${row.groupKey}"
                                val firstEntry = queueEntriesSnapshot.getOrNull(row.firstQueueIndex)
                                val firstSong = firstEntry?.song
                                val firstCover = firstSong?.let { remember(it) { it.displayCoverUrl(context) } }
                                // A group represents the whole submission, not the first part's work/date.
                                val parentTitle = firstSong?.biliVideoTitleOrNull()?.takeIf { it.isNotBlank() }
                                val groupTitle = parentTitle ?: row.title
                                ReorderableItem(state = reorderState, key = headerKey) { isDragging ->
                                    LaunchedEffect(isDragging) {
                                        if (isDragging && draggingGroupHeaderKey != headerKey) {
                                            val keys = (row.firstQueueIndex until (row.firstQueueIndex + row.count))
                                                .mapNotNullTo(LinkedHashSet()) { queueEntries.getOrNull(it)?.key }
                                            draggingGroupHeaderKey = headerKey
                                            draggingGroupEntryKeys = keys
                                            draggingGroupFirstEntryKey = firstEntry?.key
                                            draggingGroupWasExpanded = row.groupKey !in collapsedQueueGroups
                                        }
                                    }
                                    val headerScale by animateFloatAsState(
                                        targetValue = if (isDragging) {
                                            QueueReorderDraggedItemScale
                                        } else {
                                            1f
                                        },
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        ),
                                        label = "queue_group_header_scale"
                                    )
                                    NowPlayingQueueGroupHeader(
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = headerScale
                                            scaleY = headerScale
                                        },
                                        title = groupTitle,
                                        count = row.count,
                                        totalDurationMs = row.totalDurationMs,
                                        coverUrl = firstCover,
                                        offlineMode = offlineMode,
                                        marksCurrent = shouldMarkCollapsedQueueGroup(
                                            row, effectiveCollapsedQueueGroups, currentIndexInQueueEntries
                                        ),
                                        expanded = row.groupKey !in effectiveCollapsedQueueGroups,
                                        selectionMode = selectionMode,
                                        canMergeSplit = allowQueueReorder && row.bvid in splitQueueBvids,
                                        canMoveToEnd = allowQueueReorder &&
                                            (row.firstQueueIndex + row.count) < queueEntriesSnapshot.size,
                                        onToggle = {
                                            collapsedQueueGroups = if (row.groupKey in collapsedQueueGroups) {
                                                collapsedQueueGroups - row.groupKey
                                            } else {
                                                collapsedQueueGroups + row.groupKey
                                            }
                                        },
                                        onLongPress = {
                                            val groupKeys = (row.firstQueueIndex until (row.firstQueueIndex + row.count))
                                                .mapNotNullTo(LinkedHashSet()) { queueEntriesSnapshot.getOrNull(it)?.key }
                                            selectionMode = true
                                            selectedKeys = selectedKeys + groupKeys
                                        },
                                        onOpenParts = {
                                            queueEntriesSnapshot.getOrNull(row.firstQueueIndex)?.song?.let {
                                                onDismissRequest()
                                                onOpenBiliParts(it)
                                            }
                                        },
                                        onMergeSplit = {
                                            val songs = queueEntriesSnapshot.map { it.song }
                                            val pageOrder = moe.ouom.neriplayer.core.classical.queue
                                                .sharedBiliVideoInfoCache
                                                .get(row.bvid)
                                                ?.pages
                                                ?.associate { it.cid to it.page }
                                                .orEmpty()
                                            val merged = mergeSplitBiliGroup(
                                                songs = songs,
                                                bvid = row.bvid,
                                                anchorIndex = row.firstQueueIndex,
                                                currentIndex = currentIndexInQueueEntries,
                                                pageOrderByCid = pageOrder
                                            )
                                            if (merged != null) {
                                                if (row.groupKey !in collapsedQueueGroups) {
                                                    pendingExpandedEntryKey = firstEntry?.key
                                                }
                                                PlayerManager.reorderQueue(
                                                    queue = merged.queue,
                                                    currentIndexInQueue = merged.currentIndex
                                                )
                                            }
                                        },
                                        onMoveToEnd = {
                                            val songs = queueEntriesSnapshot.map { it.song }
                                            val destStart = songs.size - row.count
                                            val reordered = moveQueueBlock(
                                                items = songs,
                                                fromStart = row.firstQueueIndex,
                                                fromCount = row.count,
                                                destStart = destStart
                                            )
                                            if (reordered != null) {
                                                if (row.groupKey !in collapsedQueueGroups) {
                                                    pendingExpandedEntryKey = firstEntry?.key
                                                }
                                                val reorderedEntries = moveQueueBlock(
                                                    items = queueEntriesSnapshot,
                                                    fromStart = row.firstQueueIndex,
                                                    fromCount = row.count,
                                                    destStart = destStart
                                                )
                                                val nextCurrent = currentEntryKey?.let { key ->
                                                    reorderedEntries?.indexOfFirst { it.key == key }
                                                } ?: currentIndexInQueueEntries
                                                PlayerManager.reorderQueue(
                                                    queue = reordered,
                                                    currentIndexInQueue = resolveNowPlayingQueueCurrentIndexAfterReorder(
                                                        queueSize = reordered.size,
                                                        currentIndex = currentIndexInQueueEntries,
                                                        currentIndexByKey = nextCurrent
                                                    )
                                                )
                                            }
                                        },
                                        onRemoveGroup = {
                                            if (row.count >= queueEntriesSnapshot.size) {
                                                showClearQueueDialog = true
                                            } else {
                                                PlayerManager.removeQueueRange(row.firstQueueIndex, row.count)
                                            }
                                        },
                                        dragHandle = if (
                                            shouldShowNowPlayingQueueDragHandle(
                                                selectionMode = selectionMode,
                                                allowQueueReorder = allowQueueReorder
                                            )
                                        ) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .padding(start = 6.dp, end = 2.dp)
                                                        .size(40.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(
                                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.48f)
                                                        )
                                                        .detectReorder(reorderState)
                                                        .padding(8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.DragHandle,
                                                        contentDescription = stringResource(R.string.classical_queue_drag_group_handle),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            }
                            is NowPlayingQueueDisplayRow.Song -> {
                                val row = displayRow.row
                                val entryKey = queueEntriesSnapshot
                                    .getOrNull(row.queueIndex)?.key ?: return@items
                                val entryPos = entryPosByKey[entryKey] ?: return@items
                                val entry = queueEntries.getOrNull(entryPos) ?: return@items
                                ReorderableItem(state = reorderState, key = entry.key) { isDragging ->
                            val isFavoriteSong = remember(favoriteIdentities, favoriteLocalSongs, entry.song) {
                                entry.song.identity() in favoriteIdentities ||
                                    (LocalSongSupport.isLocalSong(entry.song, null) &&
                                        favoriteLocalSongs.any { it.sameIdentityAs(entry.song) })
                            }
                            val rowScale by animateFloatAsState(
                                targetValue = if (isDragging) {
                                    QueueReorderDraggedItemScale
                                } else {
                                    1f
                                },
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "queue_row_scale"
                            )
                            val queuePartLabel = remember(row.groupKey, row.queueIndex, entry.song) {
                                val groupKey = row.groupKey ?: return@remember null
                                val bvid = entry.song.biliBvidOrNull()
                                val cid = entry.song.biliCidOrNull()
                                val cachedPage = if (bvid != null && cid != null) {
                                    moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
                                        .get(bvid)?.pages?.firstOrNull { it.cid == cid }?.page
                                        ?.takeIf { it > 0 }
                                } else null
                                val fallbackOrder = queueGroupHeaders[groupKey]?.firstQueueIndex?.let { firstIndex ->
                                    (row.queueIndex - firstIndex + 1).takeIf { it > 0 }
                                }
                                (cachedPage ?: fallbackOrder)?.let { "P$it" }
                            }
                            NowPlayingQueueRow(
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = rowScale
                                        scaleY = rowScale
                                    },
                                // 显示序号用真实队列位置（分组头不占队列序号）。
                                index = entryPos,
                                song = entry.song,
                                isCurrent = entry.key == currentEntryKey,
                                isFavoriteSong = isFavoriteSong,
                                offlineMode = offlineMode,
                                selectionMode = selectionMode,
                                selected = entry.key in selectedKeys,
                                classical = classicalQueueGrouping,
                                compactPart = classicalQueueGrouping && row.groupKey != null,
                                partLabel = queuePartLabel,
                                showPartArtist = row.groupKey?.let { key ->
                                    val firstIdx = queueGroupHeaders[key]?.firstQueueIndex ?: return@let false
                                    val count = queueGroupHeaders[key]?.count ?: 0
                                    val artists = (firstIdx until (firstIdx + count))
                                        .mapNotNull { idx ->
                                            queueEntriesSnapshot.getOrNull(idx)?.song?.displayArtist()
                                                ?.trim()?.takeIf(String::isNotEmpty)
                                        }
                                        .toSet()
                                    artists.size > 1
                                } == true,
                                onPlay = {
                                    if (entryPos != currentIndexInQueueEntries) PlayerManager.playFromQueue(entryPos)
                                    if (!embedded) dismissQueue()
                                },
                                onLongPress = {
                                    selectionMode = true
                                    selectedKeys = selectedKeys + entry.key
                                },
                                onToggleSelect = { toggleItem(entry.key) },
                                onPlayNext = { PlayerManager.addToQueueNext(entry.song) },
                                onAddToEnd = { PlayerManager.addToQueueEnd(entry.song) },
                                onFavoriteToggle = {
                                    toggleQueueSongFavorite(entry.song, isFavoriteSong)
                                },
                                onRemoveFromQueue = {
                                    PlayerManager.removeQueueItem(entryPos)
                                },
                                onOpenPlaybackSource = if (entry.key == currentEntryKey) {
                                    onOpenCurrentPlaybackSource?.let { openSource ->
                                        {
                                            dismissQueue()
                                            openSource()
                                        }
                                    }
                                } else null,
                                dragHandle = if (
                                    shouldShowNowPlayingQueueDragHandle(
                                        selectionMode = selectionMode,
                                        allowQueueReorder = allowQueueReorder
                                    )
                                ) {
                                    {
                                        Box(
                                            modifier = Modifier
                                                .padding(start = 8.dp)
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.48f)
                                                )
                                                .detectReorder(reorderState)
                                                .padding(10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DragHandle,
                                                contentDescription = stringResource(R.string.common_drag_handle),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    null
                                }
                            )
                        }
                        }
                        }
                    }
                }
            }

            NeriOverlaySnackbarHost(
                hostState = snackbarHostState,
                applyNavigationBarsPadding = false
            )
        }
    }

    if (embedded) queueContent() else ModalBottomSheet(
        onDismissRequest = ::dismissQueue,
        sheetState = requireNotNull(sheetState),
        sheetGesturesEnabled = false
    ) { queueContent() }

    if (showExportSheet) {
        PlaylistExportSheet(
            title = stringResource(R.string.playlist_export_to_local),
            playlists = allLocalPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            selectedCount = selectedSongs.size,
            onDismissRequest = { showExportSheet = false },
            onCreateAndExport = { name ->
                val songs = selectedSongs
                screenScope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromNowPlayingQueue",
                    onResult = { result ->
                        screenScope.showPlaylistBatchExportCreatedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = localPlaylistRepo,
                            result = result
                        )
                    }
                ) {
                    localPlaylistRepo.createPlaylistWithSongs(name, songs)
                }
                showExportSheet = false
                dismissQueue()
            },
            onExportToPlaylist = { playlist ->
                val songs = selectedSongs
                screenScope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromNowPlayingQueue",
                    onResult = { result ->
                        screenScope.showPlaylistBatchExportAddedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = localPlaylistRepo,
                            targetPlaylistId = playlist.id,
                            targetPlaylistName = playlist.name,
                            result = result
                        )
                    }
                ) {
                    localPlaylistRepo.addSongsToPlaylistWithResult(playlist.id, songs)
                }
                showExportSheet = false
                dismissQueue()
            }
        )
    }
}

internal fun resolveNowPlayingPlaybackSourceType(
    isLocalSong: Boolean,
    isYouTubeMusicSong: Boolean,
    isFromNeteaseTag: Boolean,
    isFromBiliTag: Boolean,
    currentMediaUrl: String?,
    playbackAudioSource: PlaybackAudioSource?,
    isNeteaseLocalFallback: Boolean = false
): PlaybackSourceType? {
    if (isLocalSong || isNeteaseLocalFallback) return PlaybackSourceType.LOCAL

    when (playbackAudioSource) {
        PlaybackAudioSource.QQ -> return PlaybackSourceType.QQ
        PlaybackAudioSource.NETEASE -> return PlaybackSourceType.NETEASE
        PlaybackAudioSource.BILIBILI -> return PlaybackSourceType.BILIBILI
        PlaybackAudioSource.YOUTUBE_MUSIC -> return PlaybackSourceType.YOUTUBE_MUSIC
        PlaybackAudioSource.LOCAL,
        null -> Unit
    }

    if (isYouTubeMusicSong) return PlaybackSourceType.YOUTUBE_MUSIC

    val isFromNeteaseUrl = currentMediaUrl?.contains("music.126.net", ignoreCase = true) == true
    val isFromBiliUrl = currentMediaUrl?.contains("bilivideo.", ignoreCase = true) == true
    return when {
        isFromBiliTag || (!isFromNeteaseTag && isFromBiliUrl) -> PlaybackSourceType.BILIBILI
        isFromNeteaseTag || (!isFromBiliTag && isFromNeteaseUrl) -> PlaybackSourceType.NETEASE
        else -> null
    }
}

internal fun hasCachedLocalDownload(song: SongItem): Boolean {
    return GlobalDownloadManager.hasDownloadedSongCached(song) ||
        ManagedDownloadStorage.peekDownloadedAudio(song) != null
}

internal fun resolveListenTogetherProgressSeekEnabled(
    sessionUserUuid: String?,
    fallbackRole: String?,
    roomId: String?,
    controllerUserUuid: String?,
    controllerUserId: String?,
    allowMemberControl: Boolean?
): Boolean {
    if (roomId.isNullOrBlank()) return true
    if (allowMemberControl != false) return true
    val normalizedUserId = sessionUserUuid?.trim()?.takeIf { it.isNotBlank() }
    val controllerId = controllerUserUuid?.trim()?.takeIf { it.isNotBlank() }
        ?: controllerUserId?.trim()?.takeIf { it.isNotBlank() }
    val role = if (normalizedUserId != null && controllerId != null) {
        if (normalizedUserId == controllerId) "controller" else "listener"
    } else {
        fallbackRole
    }
    return role == "controller"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
@Suppress("AssignedValueIsNeverRead")
fun NowPlayingScreen(
    onNavigateUp: () -> Unit,
    onOpenCurrentPlaybackSource: (() -> Unit)? = null,
    showLyricsScreen: Boolean,
    onShowLyricsScreenChange: (Boolean) -> Unit,
    onEnterAlbum: (AlbumSummary) -> Unit,
    onEnterArtist: (NeteaseArtistSummary) -> Unit = {},
    onEnterBiliUploader: (BiliUploaderSummary) -> Unit = {},
    onEnterYouTubeCreator: (YouTubeMusicCreatorSummary) -> Unit = {},
    onEnterQqSinger: (mid: String, name: String) -> Unit = { _, _ -> },
    lyricBlurEnabled: Boolean,
    lyricBlurAmount: Float,
    lyricFontScales: LyricFontScales,
    onLyricFontScaleChange: (LyricFontScaleTarget, Float) -> Unit,
    advancedLyricsEnabled: Boolean = true,
    showCoverSourceBadge: Boolean = true,
    showLyricTranslation: Boolean = true,
    showNowPlayingTitle: Boolean = true,
    offlineMode: Boolean = false,
    resolvedCoverUrl: String? = null,
    visualCoverUrl: String? = null,
    playbackSongKey: String? = null,
    sourceViewModel: ClassicalSourceViewModel = viewModel(),
    playerVisible: Boolean = true,
    onPlaybackQueueCleared: () -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val windowWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val windowHeightDp = with(density) { windowInfo.containerSize.height.toDp() }
    val isWideLayout = windowWidthDp >= 480.dp
    val useWideLandscapeLayout = isWideLayout && isLandscape
    val useClassicalPortraitPager =
        ClassicalLowPower.enabled && !isLandscape && !useWideLandscapeLayout

    val coverLyricFontScale = lyricFontScales.coverLyric
    val coverTranslationFontScale = lyricFontScales.coverTranslation
    val currentSong by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val isPlaying by PlayerManager.isPlayingFlow.collectAsStateWithLifecycle()
    val isPlaybackControlPlaying by PlayerManager.playbackControlPlayingFlow.collectAsStateWithLifecycle()
    val isAudioRouteMuted by PlayerManager.audioRouteMuteSuppressedFlow.collectAsStateWithLifecycle()
    val usbPlaybackPreparing by PlayerManager.usbExclusivePlaybackPreparingFlow.collectAsStateWithLifecycle()
    val isPlaybackWaiting = resolvePlaybackWaiting(
        playbackRequested = isPlaybackControlPlaying,
        isPlaying = isPlaying,
        usbPlaybackPreparing = usbPlaybackPreparing
    )
    val shuffleEnabled by PlayerManager.shuffleModeFlow.collectAsStateWithLifecycle()
    val repeatMode by PlayerManager.repeatModeFlow.collectAsStateWithLifecycle()
    val durationMs by PlayerManager.playbackDurationFlow.collectAsStateWithLifecycle()
    val sleepTimerState by PlayerManager.sleepTimerManager.timerState.collectAsStateWithLifecycle()
    var showMoreOptions by remember { mutableStateOf(false) }
    var moreOptionsInitialPage by remember { mutableStateOf(MoreOptionsPage.MAIN) }
    var showQualitySwitchDialog by remember { mutableStateOf(false) }
    val settingsRepo = remember { AppContainer.settingsRepo }
    val configuredQuickActions by settingsRepo.nowPlayingQuickActionsFlow.collectAsStateWithLifecycle(
        initialValue = moe.ouom.neriplayer.data.settings.NowPlayingQuickAction.DEFAULT_ACTIONS
    )
    val activeTrackLoudness by PlayerManager.activeTrackLoudnessFlow.collectAsStateWithLifecycle()
    // Classical 竖屏播放页不展示角标和进度条音质串，仅在打开更多/音质弹窗或用户将「音质」放到主界面时订阅，
    // 避免切歌期间 currentPlaybackAudioInfo / currentMediaUrl 多次翻动触发整页与 3 屏 Pager 重组。
    val observePlaybackAudioInfo = !useClassicalPortraitPager ||
        showMoreOptions ||
        showQualitySwitchDialog ||
        (moe.ouom.neriplayer.data.settings.NowPlayingQuickAction.QUALITY in configuredQuickActions)
    val currentPlaybackAudioInfo = if (observePlaybackAudioInfo) {
        PlayerManager.currentPlaybackAudioInfoFlow.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val preferredQualityKeys = if (showQualitySwitchDialog) {
        PlayerManager.preferredQualityKeys.collectAsStateWithLifecycle().value
    } else {
        remember { moe.ouom.neriplayer.core.player.model.PreferredQualityKeys() }
    }
    val playbackSoundState = if (!useClassicalPortraitPager) {
        PlayerManager.playbackSoundStateFlow.collectAsStateWithLifecycle().value
    } else {
        remember { PlayerManager.playbackSoundStateFlow.value }
    }
    val themeSeedColorHex by settingsRepo.themeSeedColorFlow.collectAsStateWithLifecycle(
        initialValue = ThemeDefaults.DEFAULT_SEED_COLOR_HEX
    )
    val targetNowPlayingColorScheme = LocalNeriTargetColorScheme.current
    val targetNowPlayingActiveIconColor = resolveNowPlayingActiveIconColor(
        accentColor = nowPlayingAccentPrimary(),
        seedColor = resolveNowPlayingThemeSeedColor(themeSeedColorHex),
        inactiveContentColor = targetNowPlayingColorScheme.onSurface,
        backgroundColor = targetNowPlayingColorScheme.background
    )
    val nowPlayingActiveIconColor = rememberStableNowPlayingActiveContentColor(
        targetColor = targetNowPlayingActiveIconColor
    )
    val listenTogetherSessionManager = remember { AppContainer.listenTogetherSessionManager }
    val listenTogetherSessionState by listenTogetherSessionManager.sessionState.collectAsStateWithLifecycle()
    val listenTogetherRoomState by listenTogetherSessionManager.roomState.collectAsStateWithLifecycle()
    val playbackProgressSeekEnabled = resolveListenTogetherProgressSeekEnabled(
        sessionUserUuid = listenTogetherSessionState.userUuid,
        fallbackRole = listenTogetherSessionState.role,
        roomId = listenTogetherSessionState.roomId,
        controllerUserUuid = listenTogetherRoomState?.controllerUserUuid,
        controllerUserId = listenTogetherRoomState?.controllerUserId,
        allowMemberControl = listenTogetherRoomState?.settings?.allowMemberControl
    )
    val showProgressQualitySwitch by settingsRepo
        .nowPlayingProgressShowQualitySwitchFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val nowPlayingToolbarDockEnabled by settingsRepo
        .nowPlayingToolbarDockEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val playbackControlLayoutPreferences by settingsRepo
        .playbackControlLayoutPreferencesFlow
        .collectAsStateWithLifecycle(initialValue = PlaybackControlLayoutPreferences())
    val nowPlayingCoverLyricsEnabled = false
    val nowPlayingSongTitleMarqueeEnabled by settingsRepo
        .nowPlayingSongTitleMarqueeEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val uiDensityScale by settingsRepo
        .uiDensityScaleFlow
        .collectAsStateWithLifecycle(initialValue = 1.0f)
    val showProgressAudioCodec by settingsRepo
        .nowPlayingProgressShowAudioCodecFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val showProgressAudioSpec by settingsRepo
        .nowPlayingProgressShowAudioSpecFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val cloudMusicLyricDefaultOffsetMs = DEFAULT_CLOUD_MUSIC_LYRIC_OFFSET_MS
    val qqMusicLyricDefaultOffsetMs = DEFAULT_QQ_MUSIC_LYRIC_OFFSET_MS
    val lyricTranslationUsePhonetic = false

    // 订阅当前播放链接（Classical 竖屏关闭歌词且无封面角标，避免切歌时 null->url 二次触发顶层重组）
    val currentMediaUrl = if (!useClassicalPortraitPager || !ClassicalLowPower.lyricsDisabled) {
        PlayerManager.currentMediaUrlFlow.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val isFromNeteaseTag =
        currentSong?.album?.startsWith(PlayerManager.NETEASE_SOURCE_TAG) == true
    val isFromBiliTag =
        currentSong?.album?.startsWith(PlayerManager.BILI_SOURCE_TAG) == true
    val rawPlaybackSourceType = resolveNowPlayingPlaybackSourceType(
        isLocalSong = currentSong?.isLocalSong() == true,
        isYouTubeMusicSong = currentSong?.let { isYouTubeMusicSong(it) } == true,
        isFromNeteaseTag = isFromNeteaseTag,
        isFromBiliTag = isFromBiliTag,
        currentMediaUrl = currentMediaUrl,
        playbackAudioSource = currentPlaybackAudioInfo?.source,
        isNeteaseLocalFallback = currentPlaybackAudioInfo?.isNeteaseLocalFallback == true
    )
    val playbackSourceSongKey = currentSong?.let {
        listOf(it.id.toString(), it.album, it.mediaUri.orEmpty(), it.localFilePath.orEmpty())
            .joinToString(separator = "|")
    }
    var playbackSourceType by remember { mutableStateOf<PlaybackSourceType?>(null) }

    val playlists by PlayerManager.playlistsFlow.collectAsStateWithLifecycle()
    val localPlaylistsReady by PlayerManager.localPlaylistsReadyFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val composeResources = LocalResources.current
    val actualCoverUrl = resolvedCoverUrl ?: visualCoverUrl
    val currentCoverUrl = visualCoverUrl ?: actualCoverUrl
    val coverSongKey = playbackSongKey ?: currentSong?.stableKey()
    val coverPreviewOnTapEnabled = shouldOpenNowPlayingCoverPreviewOnTap(currentSong)
    val coverPreviewOnLongPressEnabled =
        shouldOpenNowPlayingCoverPreviewOnLongPress(currentSong)

    // 点击即切换, 回流后撤销覆盖
    var favOverride by remember(currentSong) { mutableStateOf<Boolean?>(null) }
    val favoriteSongs = remember(playlists, context) {
        playlists
            .firstOrNull { FavoritesPlaylist.isSystemPlaylist(it, context) }
            ?.songs
            .orEmpty()
    }
    val favoriteSongIdentities = remember(favoriteSongs) {
        favoriteSongs.mapTo(HashSet(favoriteSongs.size)) { it.identity() }
    }
    val isFavoriteComputed = remember(currentSong, favoriteSongs, favoriteSongIdentities) {
        val song = currentSong ?: return@remember false
        if (song.identity() in favoriteSongIdentities) {
            true
        } else if (song.isLocalSong()) {
            favoriteSongs.any { it.sameIdentityAs(song) }
        } else {
            false
        }
    }
    LaunchedEffect(isFavoriteComputed) {
        if (favOverride == isFavoriteComputed) {
            favOverride = null
        }
    }
    val isFavorite = favOverride ?: isFavoriteComputed

    val queue by PlayerManager.currentQueueFlow.collectAsStateWithLifecycle()
    val queueDisplayRevision by PlayerManager.currentQueueDisplayRevisionFlow.collectAsStateWithLifecycle()
    // 队列顺序仅随 queue 变更；切歌只更新 currentIndexInDisplay，避免每次切歌重造整份队列对象并触发队列页全量比对
    val displayedQueueItems = remember(queue) {
        buildPlayerQueueDisplayState(playlist = queue, currentIndex = 0).items
    }
    val displayedQueue = queue
    val currentIndexInDisplay = remember(queue, currentSong, shuffleEnabled, queueDisplayRevision) {
        PlayerManager.currentQueueDisplayIndex()
    }

    var showAddSheet by remember { mutableStateOf(false) }
    var collectionSong by remember { mutableStateOf<SongItem?>(null) }
    val collectionRepo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var biliPartsSong by remember { mutableStateOf<SongItem?>(null) }
    // Landscape does not have the side pager; its overflow opens the same source page.
    var showCommentsScreen by remember { mutableStateOf(false) }
    // Bilibili 来源预加载：切歌即在后台拉简介 + 第一页评论，不阻塞播放。
    val sourceSongKey = currentSong?.stableKey()
    fun playFromSourceTime(positionMs: Long): Boolean =
        sourceSongKey != null && playbackProgressSeekEnabled &&
            PlayerManager.seekToAndPlay(sourceSongKey, positionMs)
    LaunchedEffect(sourceSongKey) {
        if (moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled) {
            // 延后离屏来源/评论预加载，避免切歌首帧与音轨解析、首块下载及主线程绘制竞争
            delay(350L)
            sourceViewModel.onSongChanged(currentSong)
        }
    }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showCoverPageSourceBadge by remember { mutableStateOf(false) }
    var animateCoverPageSourceBadge by remember { mutableStateOf(false) }
    var previousLyricsScreenState by remember { mutableStateOf(false) }
    var showCoverPreview by remember(playbackSourceSongKey) { mutableStateOf(false) }
    var showSongNameMenu by remember { mutableStateOf(false) }
    var showArtistMenu by remember { mutableStateOf(false) }
    val addSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Snackbar状态
    val snackbarHostState = remember { SnackbarHostState() }
    val previousQueue by PlayerManager.previousQueue.collectAsStateWithLifecycle()
    LaunchedEffect(previousQueue) {
        val snapshot = previousQueue ?: return@LaunchedEffect
        if (PlayerManager.notifiedSnapshot === snapshot) return@LaunchedEffect
        PlayerManager.notifiedSnapshot = snapshot
        if (snackbarHostState.showNeriSnackbar(
                message = composeResources.getString(R.string.queue_replaced),
                actionLabel = composeResources.getString(R.string.playlist_batch_export_undo),
                duration = androidx.compose.material3.SnackbarDuration.Short
            ) == androidx.compose.material3.SnackbarResult.ActionPerformed
        ) PlayerManager.restorePreviousQueue(snapshot)
    }
    var detailSong by remember { mutableStateOf<SongItem?>(null) }
    var pendingSyncConfirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingSyncConfirmLabel by remember { mutableStateOf("") }

    val clipboard = LocalClipboard.current
    val screenScope = rememberCoroutineScope()

    val downloadCurrentCover: () -> Unit = {
        val song = currentSong
        if (song == null || actualCoverUrl.isNullOrBlank()) {
            screenScope.launch {
                snackbarHostState.showNeriSnackbar(
                    composeResources.getString(R.string.cover_download_unavailable)
                )
            }
        } else {
            screenScope.launch {
                saveCoverToPictures(
                    context = context,
                    imageUrl = actualCoverUrl,
                    suggestedName = "${song.displayArtist()} - ${song.displayName()} ${composeResources.getString(R.string.mov_cover_file_suffix)}"
                ).onSuccess { fileName ->
                    snackbarHostState.showNeriSnackbar(
                        composeResources.getString(R.string.cover_download_success, fileName)
                    )
                }.onFailure { error ->
                    val errorMessage = error.message ?: composeResources.getString(R.string.download_failed)
                    snackbarHostState.showNeriSnackbar(
                        composeResources.getString(R.string.cover_download_failed, errorMessage)
                    )
                }
            }
        }
    }

    val coverPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            downloadCurrentCover()
        } else {
            screenScope.launch {
                snackbarHostState.showNeriSnackbar(
                    composeResources.getString(R.string.cover_download_permission_required)
                )
            }
        }
    }

    val requestCoverDownload: () -> Unit = {
        showCoverPreview = false
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                downloadCurrentCover()
            } else {
                coverPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        } else {
            downloadCurrentCover()
        }
    }

    // 内容的进入动画
    var contentVisible by remember { mutableStateOf(false) }

    // 控制音量弹窗的显示
    var showVolumeSheet by remember { mutableStateOf(false) }
    val volumeSheetState = rememberModalBottomSheetState()

    val nowPlayingViewModel: NowPlayingViewModel = viewModel()
    var artistPickerCandidates by remember { mutableStateOf<List<NeteaseArtistSummary>>(emptyList()) }
    var youtubeCreatorPickerCandidates by remember {
        mutableStateOf<List<YouTubeMusicCreatorSummary>>(emptyList())
    }
    var resolvingArtistNavigation by remember { mutableStateOf(false) }
    var resolvingQqSinger by remember { mutableStateOf(false) }
    var qqSingerPickerCandidates by remember {
        mutableStateOf<List<moe.ouom.neriplayer.core.api.qq.QqSingerRef>>(emptyList())
    }
    var resolvingBiliUploader by remember { mutableStateOf(false) }
    var resolvingYouTubeCreator by remember { mutableStateOf(false) }

    fun openResolvedArtist(artist: NeteaseArtistSummary) {
        onEnterArtist(artist)
        onNavigateUp()
    }

    fun openResolvedBiliUploader(uploader: BiliUploaderSummary) {
        onEnterBiliUploader(uploader)
        onNavigateUp()
    }

    fun openResolvedYouTubeCreator(creator: YouTubeMusicCreatorSummary) {
        onEnterYouTubeCreator(creator)
        onNavigateUp()
    }

    fun openArtistCandidates(artists: List<NeteaseArtistSummary>) {
        val distinctArtists = artists.distinctBy { it.id }
        when (distinctArtists.size) {
            0 -> screenScope.launch {
                snackbarHostState.showNeriSnackbar(composeResources.getString(R.string.artist_not_available))
            }
            1 -> openResolvedArtist(distinctArtists.first())
            else -> artistPickerCandidates = distinctArtists
        }
    }

    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

    fun openYouTubeCreatorCandidates(creators: List<YouTubeMusicCreatorSummary>) {
        val distinctCreators = creators
            .filter { it.browseId.isNotBlank() && it.title.isNotBlank() }
            .distinctBy(YouTubeMusicCreatorSummary::browseId)
        when (distinctCreators.size) {
            0 -> {
                val song = currentSong
                val videoId = song?.let { moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId(it.mediaUri) }
                if (videoId.isNullOrBlank()) {
                    screenScope.launch {
                        snackbarHostState.showNeriSnackbar(
                            composeResources.getString(R.string.youtube_creator_not_available)
                        )
                    }
                } else {
                    screenScope.launch {
                        val channelUrl = withContext(Dispatchers.IO) {
                            runCatching {
                                val req = okhttp3.Request.Builder()
                                    .url("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json")
                                    .header("User-Agent", "Mozilla/5.0")
                                    .build()
                                AppContainer.sharedOkHttpClient.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) return@use null
                                    val json = org.json.JSONObject(resp.body.string())
                                    json.optString("author_url").takeIf { it.startsWith("https://") }
                                }
                            }.getOrNull()
                        }
                        if (!channelUrl.isNullOrBlank()) {
                            runCatching { uriHandler.openUri(channelUrl) }.onFailure {
                                snackbarHostState.showNeriSnackbar(
                                    composeResources.getString(R.string.youtube_creator_not_available)
                                )
                            }
                        } else {
                            snackbarHostState.showNeriSnackbar(
                                composeResources.getString(R.string.youtube_creator_not_available)
                            )
                        }
                    }
                }
            }
            1 -> openResolvedYouTubeCreator(distinctCreators.first())
            else -> youtubeCreatorPickerCandidates = distinctCreators
        }
    }

    val openCurrentNeteaseArtist: () -> Unit = {
        val song = currentSong
        if (song != null && isNeteaseArtistNavigationSource(song) && !resolvingArtistNavigation) {
            resolvingArtistNavigation = true
            nowPlayingViewModel.resolveNeteaseArtists(
                song = song,
                onResult = { artists ->
                    resolvingArtistNavigation = false
                    openArtistCandidates(artists)
                },
                onError = {
                    resolvingArtistNavigation = false
                    screenScope.launch {
                        snackbarHostState.showNeriSnackbar(composeResources.getString(R.string.artist_not_available))
                    }
                }
            )
        }
    }

    val classical = ClassicalLowPower.enabled
    val classicalUploaderTarget = if (classical) currentSong?.classicalBiliUploaderTarget() else null
    val openCurrentBiliUploader: () -> Unit = {
        val song = currentSong
        val canOpenUploader = if (classical) {
            !offlineMode && classicalUploaderTarget != null
        } else {
            song?.let(::isBiliUploaderNavigationSource) == true
        }
        if (song != null && canOpenUploader && !resolvingBiliUploader) {
            resolvingBiliUploader = true
            nowPlayingViewModel.resolveBiliUploader(
                song = song,
                classicalTarget = classicalUploaderTarget,
                onResult = { uploader ->
                    resolvingBiliUploader = false
                    if (currentSong?.sameIdentityAs(song) == true) {
                        openResolvedBiliUploader(uploader)
                    }
                },
                onUnavailable = {
                    resolvingBiliUploader = false
                    screenScope.launch {
                        snackbarHostState.showNeriSnackbar(
                            composeResources.getString(R.string.bili_uploader_owner_unavailable)
                        )
                    }
                },
                onError = { error ->
                    resolvingBiliUploader = false
                    screenScope.launch {
                        snackbarHostState.showNeriSnackbar(
                            composeResources.getString(
                                R.string.bili_uploader_open_failed,
                                error.message ?: error.javaClass.simpleName
                            )
                        )
                    }
                }
            )
        }
    }

    val openCurrentYouTubeCreator: () -> Unit = {
        val song = currentSong
        if (song != null && isYouTubeMusicArtistNavigationSource(song) && !resolvingYouTubeCreator) {
            resolvingYouTubeCreator = true
            nowPlayingViewModel.resolveYouTubeMusicCreators(
                song = song,
                onResult = { creators ->
                    resolvingYouTubeCreator = false
                    if (currentSong?.sameIdentityAs(song) == true) {
                        openYouTubeCreatorCandidates(creators)
                    }
                },
                onError = { error ->
                    resolvingYouTubeCreator = false
                    screenScope.launch {
                        snackbarHostState.showNeriSnackbar(
                            composeResources.getString(
                                R.string.youtube_creator_open_failed,
                                error.message ?: error.javaClass.simpleName
                            )
                        )
                    }
                }
            )
        }
    }

    val openCurrentQqSinger: () -> Unit = {
        val song = currentSong
        val mid = song?.audioId?.trim().orEmpty()
        if (song != null && song.channelId.equals("qq", ignoreCase = true) && mid.isNotBlank() && !resolvingQqSinger) {
            resolvingQqSinger = true
            screenScope.launch {
                val singers = try {
                    moe.ouom.neriplayer.core.api.qq.QqMusic.resolveSingers(mid)
                } catch (e: CancellationException) {
                    resolvingQqSinger = false
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                resolvingQqSinger = false
                if (currentSong?.sameIdentityAs(song) != true) return@launch
                when (singers.size) {
                    0 -> snackbarHostState.showNeriSnackbar(composeResources.getString(R.string.artist_not_available))
                    1 -> {
                        val first = singers.first()
                        onEnterQqSinger(first.mid, first.name)
                        onNavigateUp()
                    }
                    else -> qqSingerPickerCandidates = singers
                }
            }
        } else if (song != null && song.channelId.equals("qq", ignoreCase = true)) {
            screenScope.launch {
                snackbarHostState.showNeriSnackbar(composeResources.getString(R.string.artist_not_available))
            }
        }
    }

    val openCurrentArtist: () -> Unit = {
        when {
            classical && currentSong?.isClassicalBiliCreditSource() == true -> Unit
            !classical && currentSong?.let(::isBiliUploaderNavigationSource) == true -> {
                openCurrentBiliUploader()
            }
            currentSong?.let(::isYouTubeMusicArtistNavigationSource) == true -> {
                openCurrentYouTubeCreator()
            }
            currentSong?.channelId.equals("qq", ignoreCase = true) -> {
                openCurrentQqSinger()
            }
            else -> {
                openCurrentNeteaseArtist()
            }
        }
    }

    // Classical playback does not infer a performer from Bilibili title or artist text.
    val classicalBiliByline: (@Composable (TextStyle) -> Unit)? =
        if (classical && currentSong?.isClassicalBiliCreditSource() == true) {
            { style ->
                ClassicalBiliUploaderByline(
                    target = classicalUploaderTarget,
                    sourceViewModel = sourceViewModel,
                    onOpenUploader = if (offlineMode) null else openCurrentBiliUploader,
                    style = style
                )
            }
        } else {
            null
        }

    LaunchedEffect(Unit) { contentVisible = true }
    LaunchedEffect(currentSong?.id) { showQualitySwitchDialog = false }
    LaunchedEffect(showLyricsScreen, showCoverSourceBadge) {
        val returningFromLyrics = previousLyricsScreenState && !showLyricsScreen
        previousLyricsScreenState = showLyricsScreen
        if (!showCoverSourceBadge) {
            showCoverPageSourceBadge = false
            animateCoverPageSourceBadge = false
            return@LaunchedEffect
        }
        if (showLyricsScreen) {
            showCoverPageSourceBadge = false
            animateCoverPageSourceBadge = false
        } else {
            animateCoverPageSourceBadge = returningFromLyrics
            if (returningFromLyrics) {
                delay(CoverSourceBadgeRevealDelayMs.toLong())
            }
            showCoverPageSourceBadge = true
        }
    }
    LaunchedEffect(playbackSourceSongKey, rawPlaybackSourceType, showCoverSourceBadge) {
        when {
            !showCoverSourceBadge -> playbackSourceType = null
            rawPlaybackSourceType != null -> playbackSourceType = rawPlaybackSourceType
            playbackSourceSongKey == null -> playbackSourceType = null
            else -> {
                delay(250)
                playbackSourceType = null
            }
        }
    }

    // 当仓库回流或歌曲切换时, 撤销本地乐观覆盖, 用真实状态对齐
    LaunchedEffect(playlists, currentSong?.id) { favOverride = null }

    fun launchWithLocalSyncWarning(
        song: SongItem?,
        actionLabel: String,
        warnForLocalSync: Boolean = true,
        action: () -> Unit
    ) {
        if (warnForLocalSync && song?.isSyncableRemoteSong(context) == false) {
            pendingSyncConfirmLabel = actionLabel
            pendingSyncConfirmAction = action
        } else {
            action()
        }
    }

    // 自适应布局判断（基础窗口尺寸已在顶部计算，供状态订阅与 Classical 竖屏分支复用）
    val useCompactPortraitLayout = shouldUseCompactNowPlayingPortraitLayout(
        isLandscape = isLandscape,
        availableHeightDp = windowHeightDp.value,
        uiDensityScale = uiDensityScale
    )
    val showCoverPageLyrics = shouldShowNowPlayingCoverLyrics(
        coverLyricsEnabled = nowPlayingCoverLyricsEnabled,
        useCompactPortraitLayout = useCompactPortraitLayout
    )
    val nowPlayingControlsAtBottom =
        playbackControlLayoutPreferences.nowPlayingPlacement.placesControlsAtBottom
    val nowPlayingProgressAtBottom =
        playbackControlLayoutPreferences.nowPlayingPlacement.placesProgressAtBottom
    val nowPlayingControlSize = playbackControlLayoutPreferences.nowPlayingSize
    val useNowPlayingToolbarDock = shouldUseNowPlayingToolbarDock(
        toolbarDockEnabled = nowPlayingToolbarDockEnabled,
        useCompactPortraitLayout = useCompactPortraitLayout,
        controlsAtBottom = nowPlayingControlsAtBottom
    )
    val isCompactTabletLandscape = useWideLandscapeLayout && windowWidthDp < 720.dp
    val baseSecondaryControlButtonSize = when {
        useWideLandscapeLayout && isCompactTabletLandscape -> 42.dp
        useWideLandscapeLayout -> 46.dp
        else -> 42.dp
    }
    val basePrimaryControlButtonSize = when {
        useWideLandscapeLayout && isCompactTabletLandscape -> 46.dp
        useWideLandscapeLayout -> 50.dp
        else -> 42.dp
    }
    val baseControlButtonSpacing = when {
        useWideLandscapeLayout && isCompactTabletLandscape -> 18.dp
        useWideLandscapeLayout -> 22.dp
        useCompactPortraitLayout -> 12.dp
        else -> 20.dp
    }
    val nowPlayingTopActionButtonSize = nowPlayingControlSize.scaleButtonSize(48.dp)
    val nowPlayingTopActionIconSize = nowPlayingControlSize.scaleIconSize(24.dp)
    val nowPlayingTopBarHeight = maxOf(56.dp, nowPlayingTopActionButtonSize)
    val secondaryControlButtonSize = nowPlayingControlSize.scaleButtonSize(
        baseSecondaryControlButtonSize
    )
    val primaryControlButtonSize = nowPlayingControlSize.scaleButtonSize(
        basePrimaryControlButtonSize
    )
    val controlButtonSpacing = baseControlButtonSpacing * nowPlayingControlSize.scale
    val nowPlayingToolbarIconSize = nowPlayingControlSize.scaleIconSize(
        if (useWideLandscapeLayout) 22.dp else 20.dp
    )
    val nowPlayingMainControlIconSize = nowPlayingControlSize.scaleIconSize(24.dp)
    val nowPlayingToolbarMinimumTouchTarget = nowPlayingControlSize.scaleButtonSize(
        PlaybackActionToolbarMinimumTouchTarget
    )

    val progressInfoSegments = remember(
        currentPlaybackAudioInfo,
        showProgressQualitySwitch,
        showProgressAudioCodec,
        showProgressAudioSpec,
        playbackSoundState.speed
    ) {
        buildNowPlayingProgressInfoSegments(
            audioInfo = currentPlaybackAudioInfo,
            showQualitySwitch = showProgressQualitySwitch && !ClassicalLowPower.progressAudioInfoDisabled,
            showAudioCodec = showProgressAudioCodec && !ClassicalLowPower.progressAudioInfoDisabled,
            showAudioSpec = showProgressAudioSpec && !ClassicalLowPower.progressAudioInfoDisabled,
            playbackSpeed = playbackSoundState.speed
        )
    }

    val coverFullKeys by AppContainer.settingsRepo.coverFullAspectKeysFlow
        .collectAsStateWithLifecycle(initialValue = emptySet())
    val coverModeKey = remember(currentSong) {
        val song = currentSong ?: return@remember null
        val bvid = song.biliBvidOrNull()
        when {
            !bvid.isNullOrBlank() -> "bilibili:$bvid"
            song.albumId > 0L && (song.channelId.equals("netease", ignoreCase = true) || song.channelId.equals("qq", ignoreCase = true)) ->
                "${song.channelId?.lowercase()}:album:${song.albumId}"
            else -> song.stableKey()
        }
    }
    val coverFullMode = coverModeKey != null && coverModeKey in coverFullKeys

    val previewCoverUrl = actualCoverUrl
    if (showCoverPreview && !previewCoverUrl.isNullOrBlank()) {
        NowPlayingCoverPreviewDialog(
            coverUrl = previewCoverUrl,
            songName = currentSong?.displayName().orEmpty(),
            offlineMode = offlineMode,
            onDownload = requestCoverDownload,
            onDismiss = { showCoverPreview = false },
            fullAspect = coverFullMode,
            onSetFullAspect = coverModeKey?.let { key ->
                { full ->
                    screenScope.launch {
                        AppContainer.settingsRepo.setCoverFullAspect(key, full)
                        snackbarHostState.showNeriSnackbar(
                            composeResources.getString(
                                if (full) R.string.mov_cover_set_full_msg else R.string.mov_cover_set_square_msg
                            )
                        )
                    }
                }
            }
        )
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        if (useClassicalPortraitPager) {
            Box(modifier = Modifier.fillMaxSize()) {
                val chapters = rememberPlayingChapters(currentSong, playerVisible, offlineMode)
                moe.ouom.neriplayer.ui.screen.classical.ClassicalPlaybackPager(
                    visible = playerVisible,
                    source = { isActivePage, isNearPage, returnToPlayer ->
                        ClassicalSourcePane(
                            viewModel = sourceViewModel,
                            song = currentSong,
                            offlineMode = offlineMode,
                            seekEnabled = playbackProgressSeekEnabled,
                            onSeekTo = { if (playFromSourceTime(it)) returnToPlayer() },
                            onReturnToPlayer = returnToPlayer,
                            chapters = chapters,
                            isActivePage = isActivePage,
                            isNearPage = isNearPage
                        )
                    },
                    queue = { isActivePage, isNearPage, returnToPlayer ->
                        // 用户停留在主播放页时冻结离屏队列页的当前索引与自动滚动，避免切歌首帧触发离屏 LazyColumn 重组与布局；
                        // 手指右滑 1px 靠近队列页时立刻对齐最新曲目。
                        var frozenQueueIndex by remember { mutableIntStateOf(currentIndexInDisplay) }
                        if (isNearPage) {
                            frozenQueueIndex = currentIndexInDisplay
                        }
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                NowPlayingQueueSheet(
                                    displayedQueueItems = displayedQueueItems,
                                    currentIndexInDisplay = frozenQueueIndex,
                                    offlineMode = offlineMode,
                                    allowQueueReorder = playbackProgressSeekEnabled,
                                    onDismissRequest = returnToPlayer,
                                    onQueueCleared = onPlaybackQueueCleared,
                                    onOpenCurrentPlaybackSource = onOpenCurrentPlaybackSource,
                                    onOpenBiliParts = { biliPartsSong = it },
                                    embedded = true,
                                    isActivePage = isActivePage
                                )
                            }
                        }
                    },
                    player = { currentPageProvider ->
                        val songForActions = currentSong
                        val biliExternalApp = moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference()
                        val biliExternalTarget = remember(songForActions, displayedQueue) {
                            songForActions?.let {
                                moe.ouom.neriplayer.util.platform.BiliExternalTarget.fromSong(it, displayedQueue)
                            }
                        }
                        val ytExternalTarget = remember(songForActions) {
                            songForActions?.let {
                                moe.ouom.neriplayer.util.platform.YouTubeExternalTarget.fromSong(it)
                            }
                        }
                        val canOpenExternalSource = biliExternalTarget != null || ytExternalTarget != null
                        val canSwitchQuality = currentPlaybackAudioInfo?.qualityOptions.orEmpty().size > 1
                        val downloadPresenceVersion by GlobalDownloadManager.downloadPresenceVersion
                            .collectAsStateWithLifecycle()
                        val currentDownloadTasks by GlobalDownloadManager.downloadTasks
                            .collectAsStateWithLifecycle()
                        val currentDownloadKey = songForActions?.stableKey()
                        val currentDownloadTask = remember(currentDownloadKey, currentDownloadTasks) {
                            currentDownloadKey?.let { key ->
                                currentDownloadTasks.firstOrNull { it.song.stableKey() == key }
                            }
                        }
                        val currentHasDownload = remember(downloadPresenceVersion, songForActions) {
                            songForActions != null &&
                                (songForActions.isLocalSong() || hasCachedLocalDownload(songForActions))
                        }
                        val currentDownloadAction = remember(currentHasDownload, currentDownloadTask) {
                            songDownloadAction(currentHasDownload, currentDownloadTask)
                        }
                        val handleToggleFavorite: () -> Unit = {
                            val song = currentSong
                            if (song != null) {
                                val willFav = nextFavoriteStateAfterTap(isFavorite)
                                launchWithLocalSyncWarning(
                                    song = song,
                                    actionLabel = composeResources.getString(R.string.favorite_add),
                                    warnForLocalSync = willFav
                                ) {
                                    favOverride = willFav
                                    PlayerManager.toggleCurrentFavorite()
                                }
                            }
                        }
                        moe.ouom.neriplayer.ui.screen.classical.BBPlayerPlaybackPortraitContent(
                            playerVisible = playerVisible,
                            pagerCurrentPageProvider = currentPageProvider,
                            currentSong = currentSong,
                            coverUrl = currentCoverUrl,
                            isPlaying = isPlaybackControlPlaying,
                            isPlaybackWaiting = isPlaybackWaiting,
                            isAudioRouteMuted = isAudioRouteMuted,
                            isFavorite = isFavorite,
                            onChooseCollection = { collectionSong = currentSong },
                            offlineMode = offlineMode,
                            embedded = true,
                            onToggleFavorite = handleToggleFavorite,
                            playbackDurationMs = durationMs,
                            chapters = chapters,
                            seekEnabled = playbackProgressSeekEnabled,
                            onChapterSelected = { playFromSourceTime(it) },
                            onSeekTo = remember { { pos: Long -> PlayerManager.seekTo(pos) } },
                            onPrev = remember { { PlayerManager.previous() } },
                            onNext = remember { { PlayerManager.next() } },
                            onTogglePlayPause = remember { { PlayerManager.togglePlayPause() } },
                            onOpenMoreOptions = remember {
                                {
                                    moreOptionsInitialPage = MoreOptionsPage.MAIN
                                    showMoreOptions = true
                                }
                            },
                            onNavigateUp = onNavigateUp,
                            onOpenArtist = openCurrentArtist,
                            biliUploaderByline = classicalBiliByline,
                            playbackMode = PlaybackOrderMode.from(repeatMode, shuffleEnabled),
                            onCyclePlaybackMode = PlayerManager::cyclePlaybackMode,
                            onOpenParts = remember(currentSong) {
                                if (currentSong?.biliBvidOrNull() != null) {
                                    { biliPartsSong = currentSong }
                                } else null
                            },
                            sleepTimerActive = sleepTimerState.isActive,
                            onOpenSleepTimer = remember { { showSleepTimerDialog = true } },
                            quickActions = configuredQuickActions,
                            volumeNormalizationEnabled = activeTrackLoudness.normalizationEnabled,
                            onToggleVolumeNormalization = {
                                PlayerManager.setPlaybackVolumeNormalizationEnabled(
                                    !activeTrackLoudness.normalizationEnabled
                                )
                            },
                            onOpenSound = {
                                moreOptionsInitialPage = MoreOptionsPage.PLAYBACK_SOUND
                                showMoreOptions = true
                            },
                            isDownloaded = currentDownloadAction == SongDownloadAction.DOWNLOADED,
                            isDownloading = currentDownloadAction == SongDownloadAction.CANCEL,
                            onDownloadClick = {
                                val song = songForActions ?: return@BBPlayerPlaybackPortraitContent
                                val key = song.stableKey()
                                when (currentDownloadAction) {
                                    SongDownloadAction.CANCEL -> nowPlayingViewModel.cancelDownload(key)
                                    SongDownloadAction.RESUME -> nowPlayingViewModel.resumeDownload(context, key)
                                    SongDownloadAction.RETRY -> nowPlayingViewModel.retryDownload(context, song)
                                    SongDownloadAction.DOWNLOAD -> nowPlayingViewModel.downloadSong(context, song)
                                    SongDownloadAction.DOWNLOADED -> Unit
                                }
                            },
                            onShareClick = {
                                val song = songForActions ?: return@BBPlayerPlaybackPortraitContent
                                if (song.isLocalSong()) {
                                    screenScope.launch {
                                        val shared = runCatching {
                                            moe.ouom.neriplayer.data.local.media.LocalMediaSupport
                                                .shareSongFile(context, song)
                                        }.getOrDefault(false)
                                        if (!shared) {
                                            snackbarHostState.showNeriSnackbar(
                                                composeResources.getString(R.string.local_song_share_failed)
                                            )
                                        }
                                    }
                                } else {
                                    val shareUrl = moe.ouom.neriplayer.util.media
                                        .buildRemoteSongShareUrl(song, displayedQueue)
                                    val shareText = if (shareUrl.isNullOrBlank()) {
                                        "${song.displayName()} - ${song.displayArtist()}"
                                    } else {
                                        composeResources.getString(
                                            R.string.nowplaying_share_song,
                                            song.displayName(),
                                            song.displayArtist(),
                                            shareUrl
                                        )
                                    }
                                    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                                        type = "text/plain"
                                    }
                                    context.startActivity(android.content.Intent.createChooser(sendIntent, null))
                                }
                            },
                            canOpenSource = canOpenExternalSource,
                            onOpenSourceClick = {
                                val posMs = PlayerManager.playbackPositionFlow.value
                                when {
                                    biliExternalTarget != null -> {
                                        moe.ouom.neriplayer.util.platform.BiliExternalNavigator.open(
                                            context,
                                            biliExternalTarget.copy(progressMs = posMs),
                                            biliExternalApp
                                        )
                                    }
                                    ytExternalTarget != null -> {
                                        moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator.open(
                                            context,
                                            ytExternalTarget.copy(progressMs = posMs)
                                        )
                                    }
                                }
                            },
                            canSwitchQuality = canSwitchQuality,
                            onShowQualitySwitch = { showQualitySwitchDialog = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                )
            }
        } else SharedTransitionLayout {
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = false,
                    transitionSpec = {
                        fadeIn(
                            animationSpec = tween(
                                durationMillis = LyricsPageTransitionDurationMs,
                                easing = LinearEasing
                            )
                        ) togetherWith fadeOut(
                            animationSpec = tween(
                                durationMillis = LyricsPageTransitionDurationMs,
                                easing = LinearEasing
                            )
                        )
                    },
                    label = "lyrics_transition"
                ) { _ ->
                // 播放页面
                val horizontalPadding = if (isLandscape) 16.dp else 20.dp
                val verticalPadding = if (isLandscape) 8.dp else 12.dp
                var contentModifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount -> if (dragAmount > 60) onNavigateUp() }
                    }

                val mainPlaybackControls: @Composable () -> Unit = {
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val controlsLayout = resolveNowPlayingMainControlsLayout(
                            availableWidth = maxWidth,
                            secondaryButtonSize = secondaryControlButtonSize,
                            primaryButtonSize = primaryControlButtonSize,
                            preferredSpacing = controlButtonSpacing
                        )
                        val secondaryIconSize = (
                            nowPlayingMainControlIconSize *
                                (controlsLayout.secondaryButtonSize.value /
                                    secondaryControlButtonSize.value)
                            ).coerceAtLeast(18.dp)
                        val primaryIconSize = (
                            nowPlayingMainControlIconSize *
                                (controlsLayout.primaryButtonSize.value /
                                    primaryControlButtonSize.value)
                            ).coerceAtLeast(18.dp)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(controlsLayout.spacing),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HapticIconButton(
                                onClick = { PlayerManager.setShuffle(!shuffleEnabled) },
                                modifier = Modifier.size(controlsLayout.secondaryButtonSize)
                            ) {
                                Icon(
                                    Icons.Outlined.Shuffle,
                                    contentDescription = stringResource(R.string.player_shuffle),
                                    modifier = Modifier.size(secondaryIconSize),
                                    tint = if (shuffleEnabled) {
                                        nowPlayingActiveIconColor
                                    } else {
                                        LocalContentColor.current
                                    }
                                )
                            }

                            HapticIconButton(
                                onClick = { PlayerManager.previous() },
                                modifier = Modifier
                                    .sharedElement(
                                        rememberSharedContentState(
                                            key = NowPlayingLyricsSharedTransitionElement.PREVIOUS.key
                                        ),
                                        animatedVisibilityScope = this@AnimatedContent
                                    )
                                    .size(controlsLayout.secondaryButtonSize)
                            ) {
                                Icon(
                                    Icons.Outlined.SkipPrevious,
                                    contentDescription = stringResource(R.string.player_previous),
                                    modifier = Modifier.size(secondaryIconSize)
                                )
                            }

                            HapticFilledIconButton(
                                onClick = { PlayerManager.togglePlayPause() },
                                enabled = !usbPlaybackPreparing,
                                modifier = Modifier
                                    .sharedElement(
                                        rememberSharedContentState(
                                            key = NowPlayingLyricsSharedTransitionElement.PLAY.key
                                        ),
                                        animatedVisibilityScope = this@AnimatedContent
                                    )
                                    .size(controlsLayout.primaryButtonSize)
                            ) {
                                PlaybackControlIndicator(
                                    isPlaying = isPlaybackControlPlaying,
                                    isPlaybackWaiting = isPlaybackWaiting,
                                    isAudioRouteMuted = isAudioRouteMuted,
                                    playContentDescription = stringResource(R.string.player_play),
                                    pauseContentDescription = stringResource(R.string.player_pause),
                                    restoreVolumeContentDescription = stringResource(R.string.player_restore_volume),
                                    waitingContentDescription = stringResource(R.string.player_waiting),
                                    modifier = Modifier.size(primaryIconSize),
                                    progressIndicatorSize = primaryIconSize
                                )
                            }

                            HapticIconButton(
                                onClick = { PlayerManager.next() },
                                modifier = Modifier
                                    .sharedElement(
                                        rememberSharedContentState(
                                            key = NowPlayingLyricsSharedTransitionElement.NEXT.key
                                        ),
                                        animatedVisibilityScope = this@AnimatedContent
                                    )
                                    .size(controlsLayout.secondaryButtonSize)
                            ) {
                                Icon(
                                    Icons.Outlined.SkipNext,
                                    contentDescription = stringResource(R.string.player_next),
                                    modifier = Modifier.size(secondaryIconSize)
                                )
                            }

                            HapticIconButton(
                                onClick = { PlayerManager.cycleRepeatMode() },
                                modifier = Modifier.size(controlsLayout.secondaryButtonSize)
                            ) {
                                Icon(
                                    imageVector = if (repeatMode == Player.REPEAT_MODE_ONE) {
                                        Icons.Filled.RepeatOne
                                    } else {
                                        Icons.Outlined.Repeat
                                    },
                                    contentDescription = stringResource(R.string.player_repeat),
                                    modifier = Modifier.size(secondaryIconSize),
                                    tint = if (repeatMode != Player.REPEAT_MODE_OFF) {
                                        nowPlayingActiveIconColor
                                    } else {
                                        LocalContentColor.current
                                    }
                                )
                            }
                        }
                    }
                }

                val nowPlayingProgressSection: @Composable () -> Unit = {
                    NowPlayingProgressSection(
                        songKey = currentSong?.stableKey(),
                        durationMs = durationMs,
                        progressInfoSegments = progressInfoSegments,
                        seekEnabled = playbackProgressSeekEnabled,
                        activeContentColor = targetNowPlayingActiveIconColor,
                        useWideLandscapeLayout = useWideLandscapeLayout,
                        progressRowModifier = Modifier
                            .sharedBounds(
                                rememberSharedContentState(
                                    key = NowPlayingLyricsSharedTransitionElement.PROGRESS.key
                                ),
                                animatedVisibilityScope = this@AnimatedContent
                            )
                            .zIndex(1f),
                        modifier = Modifier
                            .fillMaxWidth(if (useWideLandscapeLayout) 0.88f else 1f)
                    )
                }

                // 主列内容
                val mainColumnContent: @Composable ColumnScope.() -> Unit = {
                    // 顶部栏
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(nowPlayingTopBarHeight)
                    ) {
                        // 返回按钮 - 左侧
                        HapticIconButton(
                            onClick = onNavigateUp,
                            modifier = Modifier.align(Alignment.CenterStart)
                                .size(nowPlayingTopActionButtonSize)
                                .sharedBounds(
                                    rememberSharedContentState(
                                        key = NowPlayingLyricsSharedTransitionElement.BACK.key
                                    ),
                                    animatedVisibilityScope = this@AnimatedContent,
                                    enter = EnterTransition.None,
                                    exit = ExitTransition.None,
                                ).zIndex(1f)
                        ) {
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.action_back),
                                modifier = Modifier.size(nowPlayingTopActionIconSize)
                            )
                        }

                        // 标题 - 居中
                        if (showNowPlayingTitle) {
                            Text(
                                text = stringResource(R.string.player_now_playing),
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }

                        // 收藏、评论和更多按钮 - 右侧
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            HapticIconButton(
                                onClick = {
                                    val song = currentSong ?: return@HapticIconButton
                                    val willFav = nextFavoriteStateAfterTap(isFavorite)
                                    launchWithLocalSyncWarning(
                                        song = song,
                                        actionLabel = composeResources.getString(R.string.favorite_add),
                                        warnForLocalSync = willFav
                                    ) {
                                        favOverride = willFav
                                        PlayerManager.toggleCurrentFavorite()
                                    }
                                },
                                enabled = localPlaylistsReady,
                                modifier = Modifier.size(nowPlayingTopActionButtonSize)
                                    .sharedElement(
                                        rememberSharedContentState(key = "btn_favorite"),
                                        animatedVisibilityScope = this@AnimatedContent
                                    ).zIndex(1f)
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = if (isFavorite) stringResource(R.string.nowplaying_favorited) else stringResource(R.string.nowplaying_favorite),
                                    modifier = Modifier.size(nowPlayingTopActionIconSize),
                                    tint = if (isFavorite) {
                                        Color.Red.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }

                            HapticIconButton(
                                onClick = { showMoreOptions = true },
                                modifier = Modifier.size(nowPlayingTopActionButtonSize)
                                    .sharedBounds(
                                        rememberSharedContentState(key = "btn_more"),
                                        animatedVisibilityScope = this@AnimatedContent,
                                        enter = EnterTransition.None,
                                        exit = ExitTransition.None,
                                    ).zIndex(1f)
                            ) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.nowplaying_more_options),
                                    modifier = Modifier.size(nowPlayingTopActionIconSize)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // 封面
                    BoxWithConstraints(
                        modifier = if (useWideLandscapeLayout) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier.align(Alignment.CenterHorizontally)
                        }
                    ) {
                        val coverSize = when {
                            useWideLandscapeLayout -> minOf(
                                windowWidthDp * 0.40f,
                                maxWidth * 0.82f,
                                maxHeight * 0.42f
                            )
                            isLandscape -> minOf(windowWidthDp * 0.45f, maxHeight * 0.5f, maxWidth)
                            else -> minOf(maxWidth * 0.6f, maxHeight * 0.65f)
                        }
                        val coverRequestSizePx = with(LocalDensity.current) {
                            coverSize.roundToPx().coerceAtLeast(256)
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(coverSize)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .sharedElement(
                                        rememberSharedContentState(
                                            key = NowPlayingLyricsSharedTransitionElement.COVER.key
                                        ),
                                        animatedVisibilityScope = this@AnimatedContent
                                    )
                                    // Classical 竖屏：方形默认用 BBPlayer 圆形封面；用户切为「完整显示」时改用圆角矩形不裁剪。
                                    .clip(
                                        if (moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled &&
                                            !useWideLandscapeLayout && !isLandscape && !coverFullMode
                                        ) {
                                            CircleShape
                                        } else {
                                            RoundedCornerShape(24.dp)
                                        }
                                    )
                                    .background(
                                        color = if (currentCoverUrl != null) {
                                            Color.Transparent
                                        } else {
                                            nowPlayingAccentPrimaryContainer()
                                        }
                                    )
                                    .then(
                                        if (
                                            coverPreviewOnTapEnabled ||
                                                coverPreviewOnLongPressEnabled
                                        ) {
                                            Modifier.combinedClickable(
                                                onClick = {
                                                    if (coverPreviewOnTapEnabled) {
                                                        if (actualCoverUrl.isNullOrBlank()) {
                                                            screenScope.launch {
                                                                snackbarHostState.showNeriSnackbar(
                                                                    composeResources.getString(
                                                                        R.string.cover_preview_unavailable
                                                                    )
                                                                )
                                                            }
                                                        } else {
                                                            showCoverPreview = true
                                                        }
                                                    }
                                                },
                                                onLongClick = {
                                                    if (coverPreviewOnLongPressEnabled) {
                                                        if (actualCoverUrl.isNullOrBlank()) {
                                                            screenScope.launch {
                                                                snackbarHostState.showNeriSnackbar(
                                                                    composeResources.getString(
                                                                        R.string.cover_preview_unavailable
                                                                    )
                                                                )
                                                            }
                                                        } else {
                                                            showCoverPreview = true
                                                        }
                                                    }
                                                }
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                StableNowPlayingCoverImage(
                                    coverUrl = currentCoverUrl,
                                    songKey = coverSongKey,
                                    context = context,
                                    coverRequestSizePx = coverRequestSizePx,
                                    offlineMode = offlineMode,
                                    contentDescription = currentSong?.customName
                                        ?: currentSong?.name
                                        ?: "",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = if (coverFullMode) ContentScale.Fit else ContentScale.Crop
                                )
                            }

                            val coverPageSourceBadgeScale by animateFloatAsState(
                                targetValue = if (showCoverPageSourceBadge && playbackSourceType != null) {
                                    1f
                                } else {
                                    0f
                                },
                                animationSpec = if (animateCoverPageSourceBadge) {
                                    tween(
                                        durationMillis = 520,
                                        easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                                    )
                                } else {
                                    snap()
                                },
                                label = "cover_source_badge_scale"
                            )

                            if (showCoverPageSourceBadge && playbackSourceType != null) {
                                playbackSourceType?.let { sourceType ->
                                    PlaybackSourceBadge(
                                        source = sourceType,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(10.dp)
                                            .graphicsLayer {
                                                scaleX = coverPageSourceBadgeScale
                                                scaleY = coverPageSourceBadgeScale
                                                alpha = coverPageSourceBadgeScale
                                            }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // 标题
                    AnimatedVisibility(
                        visible = contentVisible,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        enter = slideInVertically(
                            animationSpec = tween(durationMillis = 400, delayMillis = 150),
                            initialOffsetY = { it / 4 }
                        ) + fadeIn(animationSpec = tween(durationMillis = 400, delayMillis = 150))
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BoxWithConstraints {
                                val displayTitle = currentSong?.let { rememberSingleBiliTitle(it) ?: it.displayName() }
                                NowPlayingSongTitle(
                                    text = displayTitle.orEmpty(),
                                    marqueeEnabled = nowPlayingSongTitleMarqueeEnabled,
                                    wrap = moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = targetNowPlayingColorScheme.onSurface,
                                    modifier = Modifier
                                        .widthIn(max = maxWidth)
                                        .clip(RoundedCornerShape(8.dp))
                                        .combinedClickable(
                                            onClick = {},
                                            onLongClick = { showSongNameMenu = true }
                                        )
                                )
                                DropdownMenu(
                                    expanded = showSongNameMenu,
                                    onDismissRequest = { showSongNameMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_copy_song_name)) },
                                        onClick = {
                                            displayTitle?.let { text ->
                                                screenScope.launch {
                                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("text", text)))
                                                }
                                            }
                                            showSongNameMenu = false
                                        }
                                    )
                                }
                            }
                            if (classicalBiliByline != null) {
                                classicalBiliByline(MaterialTheme.typography.bodyLarge)
                            } else Box {
                                Text(
                                    text = currentSong?.customArtist ?: currentSong?.artist ?: "",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .sharedElement(
                                            rememberSharedContentState(
                                                key = NowPlayingLyricsSharedTransitionElement.ARTIST.key
                                            ),
                                            animatedVisibilityScope = this@AnimatedContent
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .combinedClickable(
                                            onClick = openCurrentArtist,
                                            onLongClick = { showArtistMenu = true }
                                        )
                                )
                                DropdownMenu(
                                    expanded = showArtistMenu,
                                    onDismissRequest = { showArtistMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_copy_artist)) },
                                        onClick = {
                                            val displayArtist = currentSong?.customArtist ?: currentSong?.artist
                                            displayArtist?.let { text ->
                                                screenScope.launch {
                                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("text", text)))
                                                }
                                            }
                                            showArtistMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!nowPlayingProgressAtBottom) {
                        Spacer(Modifier.height(12.dp))
                        nowPlayingProgressSection()
                        Spacer(Modifier.height(if (useWideLandscapeLayout) 14.dp else 10.dp))
                    }

                    if (!nowPlayingControlsAtBottom) {
                        mainPlaybackControls()
                    }

                    // 将下面的内容推到底部, 平板横屏也保持贴近底部的手感
                    Spacer(modifier = Modifier.weight(1f))

                    if (nowPlayingControlsAtBottom) {
                        if (nowPlayingProgressAtBottom) {
                            nowPlayingProgressSection()
                            Spacer(Modifier.height(if (useWideLandscapeLayout) 14.dp else 10.dp))
                        }
                        mainPlaybackControls()
                        Spacer(Modifier.height(4.dp))
                    }

                    // 底部操作栏 (固定在底部)
                    Column(
                        modifier = if (useWideLandscapeLayout) {
                            Modifier
                                .fillMaxWidth(0.9f)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(
                                    horizontal = if (useCompactPortraitLayout) 4.dp else 16.dp,
                                    vertical = 8.dp
                                )
                                .padding(bottom = if (useNowPlayingToolbarDock) 2.dp else 0.dp)
                        },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val toolbarContainerModifier = Modifier.fillMaxWidth()
                        val toolbarContent: @Composable () -> Unit = {
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val preferredToolbarPadding = when {
                                    useCompactPortraitLayout -> 0.dp
                                    useNowPlayingToolbarDock || useWideLandscapeLayout -> 18.dp
                                    else -> 6.dp
                                }
                                val toolbarLayout = resolvePlaybackActionToolbarLayout(
                                    availableWidth = maxWidth,
                                    preferredHorizontalPadding = preferredToolbarPadding,
                                    defaultIconSize = nowPlayingToolbarIconSize,
                                    preferredMinimumTouchTarget =
                                        nowPlayingToolbarMinimumTouchTarget
                                )
                                CompositionLocalProvider(
                                    LocalMinimumInteractiveComponentSize provides
                                        toolbarLayout.minimumInteractiveComponentSize
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                horizontal = toolbarLayout.horizontalPadding,
                                                vertical = if (useNowPlayingToolbarDock || useWideLandscapeLayout) {
                                                    12.dp
                                                } else {
                                                    8.dp
                                                }
                                            ),
                                        horizontalArrangement = when {
                                            toolbarLayout.useEqualWidthSlots -> Arrangement.Start
                                            useWideLandscapeLayout || useNowPlayingToolbarDock -> {
                                                Arrangement.SpaceEvenly
                                            }
                                            else -> Arrangement.SpaceBetween
                                        },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val toolbarActionModifier = if (toolbarLayout.useEqualWidthSlots) {
                                            Modifier.weight(1f)
                                        } else {
                                            Modifier
                                        }
                                // 播放队列
                                HapticIconButton(onClick = { showQueueSheet = true },
                                    modifier = toolbarActionModifier
                                        .sharedBounds(
                                        rememberSharedContentState(key = "btn_queue"),
                                            animatedVisibilityScope = this@AnimatedContent,
                                            enter = EnterTransition.None,
                                            exit = ExitTransition.None,
                                        ).zIndex(1f)) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.QueueMusic,
                                        contentDescription = stringResource(R.string.playlist_queue),
                                        modifier = Modifier.size(toolbarLayout.iconSize)
                                    )
                                }

                                // 定时器按钮
                                HapticIconButton(onClick = { showSleepTimerDialog = true },
                                    modifier = toolbarActionModifier
                                    .sharedBounds(
                                        rememberSharedContentState(key = "btn_timer"),
                                        animatedVisibilityScope = this@AnimatedContent,
                                        enter = EnterTransition.None,
                                        exit = ExitTransition.None,
                                    ).zIndex(1f)) {
                                    Icon(
                                        Icons.Outlined.Timer,
                                        contentDescription = stringResource(R.string.sleep_timer_short),
                                        tint = if (sleepTimerState.isActive) {
                                            nowPlayingActiveIconColor
                                        } else {
                                            LocalContentColor.current
                                        },
                                        modifier = Modifier.size(toolbarLayout.iconSize)
                                    )
                                }

                                // 音量按钮 (根据设备显示不同图标, 居中)
                                val audioDeviceInfo = rememberAudioDeviceInfo()
                                HapticIconButton(onClick = { showVolumeSheet = true },
                                    modifier = toolbarActionModifier
                                        .sharedBounds(
                                        rememberSharedContentState(key = "btn_volume"),
                                        animatedVisibilityScope = this@AnimatedContent,
                                        enter = EnterTransition.None,
                                        exit = ExitTransition.None,
                                    ).zIndex(1f)
                                ) {
                                    Icon(
                                        audioDeviceInfo.second,
                                        contentDescription = audioDeviceInfo.first,
                                        modifier = Modifier.size(toolbarLayout.iconSize)
                                    )
                                }

                                // 添加到歌单
                                HapticIconButton(onClick = {
                                    val song = currentSong
                                    if (song?.biliBvidOrNull() != null) {
                                        collectionSong = song
                                    } else {
                                        showAddSheet = true
                                    }
                                },
                                    modifier = toolbarActionModifier
                                        .sharedBounds(
                                            rememberSharedContentState(key = "btn_add"),
                                            animatedVisibilityScope = this@AnimatedContent,
                                            enter = EnterTransition.None,
                                            exit = ExitTransition.None,
                                        ).zIndex(1f)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.PlaylistAdd,
                                        contentDescription = stringResource(R.string.playlist_add_to),
                                        modifier = Modifier.size(toolbarLayout.iconSize)
                                    )
                                }
                                    }
                                }
                            }
                        }

                        if (useNowPlayingToolbarDock) {
                            Surface(
                                modifier = toolbarContainerModifier,
                                shape = RoundedCornerShape(30.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f)
                                )
                            ) {
                                toolbarContent()
                            }
                        } else {
                            toolbarContent()
                        }
                    }
                }

                // 平板横屏
                if (useWideLandscapeLayout) {
                    Row(
                        modifier = contentModifier,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            content = mainColumnContent
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LibraryMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = stringResource(R.string.lyrics_no_lyrics),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = contentModifier,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        content = mainColumnContent
                    )
                }
            }
        }
        }

            // 更多选项弹窗（根层级挂载，Classical 竖屏与通用布局均可正常呼出）
            if (showMoreOptions && currentSong != null) {
                val activeSong = currentSong!!
                val canOpenSourceInSheet = remember(activeSong, displayedQueue) {
                    moe.ouom.neriplayer.util.platform.BiliExternalTarget.fromSong(activeSong, displayedQueue) != null ||
                        moe.ouom.neriplayer.util.platform.YouTubeExternalTarget.fromSong(activeSong) != null
                }
                val visiblePlayerActions = if (useClassicalPortraitPager) {
                    moe.ouom.neriplayer.data.settings.resolveVisibleNowPlayingQuickActions(
                        configured = configuredQuickActions,
                        canOpenSource = canOpenSourceInSheet,
                        canSwitchQuality = currentPlaybackAudioInfo?.qualityOptions.orEmpty().size > 1
                    )
                } else {
                    null
                }
                MoreOptionsSheet(
                    viewModel = nowPlayingViewModel,
                    originalSong = activeSong,
                    queue = displayedQueue,
                    initialPage = moreOptionsInitialPage,
                    onDismiss = {
                        showMoreOptions = false
                        moreOptionsInitialPage = MoreOptionsPage.MAIN
                    },
                    onShowSongDetails = { detailSong = it },
                    onShowClassicalSource = if (isLandscape && classical &&
                        currentSong?.movRecordingSource() in setOf(MovRecordingSource.BILIBILI, MovRecordingSource.NETEASE)
                    ) ({ showCommentsScreen = true }) else null,
                    onEnterAlbum = onEnterAlbum,
                    onOpenArtist = openCurrentArtist,
                    onViewCover = if (!actualCoverUrl.isNullOrBlank()) {
                        { showCoverPreview = true }
                    } else null,
                    onNavigateUp = onNavigateUp,
                    snackbarHostState = snackbarHostState,
                    currentPlaybackAudioInfo = currentPlaybackAudioInfo,
                    onShowQualitySwitch = { showQualitySwitchDialog = true },
                    offlineMode = offlineMode,
                    configuredQuickActions = configuredQuickActions,
                    visiblePlayerQuickActions = visiblePlayerActions,
                    onUpdateQuickActions = { updated ->
                        screenScope.launch {
                            settingsRepo.setNowPlayingQuickActions(updated)
                        }
                    },
                    isFavorite = isFavorite,
                    onToggleFavorite = {
                        val willFav = nextFavoriteStateAfterTap(isFavorite)
                        launchWithLocalSyncWarning(
                            song = activeSong,
                            actionLabel = composeResources.getString(R.string.favorite_add),
                            warnForLocalSync = willFav
                        ) {
                            favOverride = willFav
                            PlayerManager.toggleCurrentFavorite()
                        }
                    },
                    onChooseCollection = { collectionSong = activeSong },
                    playbackMode = PlaybackOrderMode.from(repeatMode, shuffleEnabled),
                    onCyclePlaybackMode = PlayerManager::cyclePlaybackMode,
                    sleepTimerActive = sleepTimerState.isActive,
                    onOpenSleepTimer = { showSleepTimerDialog = true }
                )
            }

            // 音量控制弹窗
            if (showVolumeSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showVolumeSheet = false },
                    sheetState = volumeSheetState,
                    sheetGesturesEnabled = false
                ) {
                    VolumeControlSheetContent()
                }
            }

            if (artistPickerCandidates.isNotEmpty()) {
                NeteaseArtistPickerSheet(
                    artists = artistPickerCandidates,
                    onDismiss = { artistPickerCandidates = emptyList() },
                    onSelect = { artist ->
                        artistPickerCandidates = emptyList()
                        openResolvedArtist(artist)
                    }
                )
            }

            if (qqSingerPickerCandidates.isNotEmpty()) {
                AlertDialog(
                    onDismissRequest = { qqSingerPickerCandidates = emptyList() },
                    title = { Text(stringResource(R.string.music_view_artist_generic)) },
                    text = {
                        Column {
                            qqSingerPickerCandidates.forEach { singer ->
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        qqSingerPickerCandidates = emptyList()
                                        onEnterQqSinger(singer.mid, singer.name)
                                        onNavigateUp()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(singer.name)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { qqSingerPickerCandidates = emptyList() }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                )
            }

            if (youtubeCreatorPickerCandidates.isNotEmpty()) {
                YouTubeMusicCreatorPickerSheet(
                    creators = youtubeCreatorPickerCandidates,
                    onDismiss = { youtubeCreatorPickerCandidates = emptyList() },
                    onSelect = { creator ->
                        youtubeCreatorPickerCandidates = emptyList()
                        openResolvedYouTubeCreator(creator)
                    }
                )
            }

            biliPartsSong?.let { partsSong ->
                moe.ouom.neriplayer.ui.component.classical.BiliVideoPartsSheet(
                    song = partsSong,
                    onPlaySelection = { PlayerManager.playPlaylist(it, 0) },
                    onDismiss = { biliPartsSong = null },
                    onPlay = { part ->
                        PlayerManager.playSongAppendingToQueue(part)
                        biliPartsSong = null
                    },
                    snackbarHostState = snackbarHostState,
                    feedbackScope = screenScope
                )
            }
            if (showQueueSheet) {
                NowPlayingQueueSheet(
                    displayedQueueItems = displayedQueueItems,
                    currentIndexInDisplay = currentIndexInDisplay,
                    offlineMode = offlineMode,
                    allowQueueReorder = playbackProgressSeekEnabled,
                    onDismissRequest = { showQueueSheet = false },
                    onQueueCleared = onPlaybackQueueCleared,
                    onOpenCurrentPlaybackSource = onOpenCurrentPlaybackSource,
                    onOpenBiliParts = { biliPartsSong = it }
                )
            }

            if (showQualitySwitchDialog && currentPlaybackAudioInfo != null) {
                NowPlayingQualityOptionsDialog(
                    title = stringResource(R.string.nowplaying_quality_switch_title),
                    selectedKey = currentPlaybackAudioInfo
                        ?.source
                        ?.let(preferredQualityKeys::forSource)
                        ?: currentPlaybackAudioInfo?.qualityKey,
                    options = currentPlaybackAudioInfo?.qualityOptions.orEmpty(),
                    onDismiss = { showQualitySwitchDialog = false },
                    onSelect = { option ->
                        PlayerManager.changeCurrentPlaybackQuality(option.key)
                        showQualitySwitchDialog = false
                    }
                )
            }

            collectionSong?.let { song ->
                moe.ouom.neriplayer.ui.component.classical.BiliCollectToPlaylistSheet(
                    song = song,
                    title = stringResource(R.string.classical_collect_to),
                    playlists = playlists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) },
                    repository = collectionRepo,
                    createActionLabel = stringResource(R.string.classical_create_collection),
                    snackbarHostState = snackbarHostState,
                    feedbackScope = screenScope,
                    onDismissRequest = { collectionSong = null },
                    runWithGuard = { action ->
                        launchWithLocalSyncWarning(song, composeResources.getString(R.string.classical_collect_to)) {
                            action()
                        }
                    },
                )
            }

            if (showAddSheet) {
                val selectablePlaylists = remember(playlists, context) {
                    playlists.filterNot { LocalFilesPlaylist.isSystemPlaylist(it, context) }
                }
                ModalBottomSheet(
                    onDismissRequest = { showAddSheet = false },
                    sheetState = addSheetState,
                    sheetGesturesEnabled = false
                ) {
                    LazyColumn(modifier = Modifier.bottomSheetScrollGuard()) {
                        itemsIndexed(
                            items = selectablePlaylists,
                            key = { _, pl -> pl.id },
                            contentType = { _, _ -> "playlist_option" }
                        ) { _, pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        launchWithLocalSyncWarning(
                                            song = currentSong,
                                            actionLabel = composeResources.getString(R.string.playlist_add_to)
                                        ) {
                                            PlayerManager.addCurrentToPlaylist(pl.id)
                                            showAddSheet = false
                                        }
                                    }
                                    .padding(horizontal = 24.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(pl.name, style = MaterialTheme.typography.bodyLarge)
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    pluralStringResource(
                                        R.plurals.nowplaying_song_count_format,
                                        pl.songs.size,
                                        pl.songs.size
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            // 睡眠定时器对话框
            if (showSleepTimerDialog) {
                SleepTimerDialog(
                    onDismiss = { showSleepTimerDialog = false }
                )
            }

            detailSong?.let { song ->
                if (song.biliBvidOrNull() != null && !song.isLocalSong()) {
                    moe.ouom.neriplayer.ui.screen.classical.BiliTrackDetailsDialog(song, sourceViewModel) { detailSong = null }
                } else LocalSongDetailsDialog(
                    song = song,
                    onDismiss = { detailSong = null },
                    onShowMessage = { message ->
                        screenScope.launch {
                            snackbarHostState.showNeriSnackbar(message)
                        }
                    }
                )
            }

            pendingSyncConfirmAction?.let { action ->
                LocalSongSyncConfirmDialog(
                    actionLabel = pendingSyncConfirmLabel,
                    onConfirm = {
                        pendingSyncConfirmAction = null
                        pendingSyncConfirmLabel = ""
                        action()
                    },
                    onDismiss = {
                        pendingSyncConfirmAction = null
                        pendingSyncConfirmLabel = ""
                    }
                )
            }
                // Classic landscape uses the same source surface without adding a second pager.
                AnimatedVisibility(
                    visible = showCommentsScreen && moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    BackHandler { showCommentsScreen = false }
                    ClassicalSourcePane(
                        viewModel = sourceViewModel,
                        song = currentSong,
                        offlineMode = offlineMode,
                        seekEnabled = playbackProgressSeekEnabled,
                        onSeekTo = { if (playFromSourceTime(it)) showCommentsScreen = false },
                        onReturnToPlayer = { showCommentsScreen = false },
                        embedded = false
                    )
                }
    }
}

@Composable
fun rememberAudioDeviceInfo(): Pair<String, ImageVector> {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var deviceInfo by remember { mutableStateOf(getCurrentAudioDevice(audioManager, context)) }

    DisposableEffect(Unit) {
        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                deviceInfo = getCurrentAudioDevice(audioManager, context)
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                deviceInfo = getCurrentAudioDevice(audioManager, context)
            }
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        onDispose { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
    }

    return deviceInfo
}

fun getCurrentAudioDevice(audioManager: AudioManager, context: Context): Pair<String, ImageVector> {
    val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val bluetoothDevice = devices.firstOrNull { isBluetoothOutputType(it.type) }
    if (bluetoothDevice != null) {
        return try {
            Pair(bluetoothDevice.productName.toString().ifBlank { context.getString(R.string.nowplaying_bluetooth_device) }, Icons.Default.Headset)
        } catch (_: SecurityException) {
            Pair(context.getString(R.string.nowplaying_bluetooth_device), Icons.Default.Headset)
        }
    }
    val wiredHeadset = devices.firstOrNull { isWiredOutputType(it.type) }
    if (wiredHeadset != null) {
        val label = if (isUsbOutputType(wiredHeadset.type)) {
            wiredHeadset.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.nowplaying_wired_headset)
        } else {
            context.getString(R.string.nowplaying_wired_headset)
        }
        return Pair(label, Icons.Default.Headset)
    }
    return Pair(context.getString(R.string.nowplaying_phone_speaker), Icons.Default.SpeakerGroup)
}

internal fun isNeteaseArtistNavigationSource(song: SongItem): Boolean {
    val channelId = song.channelId?.trim()
    val isNeteaseChannel = channelId.equals("netease", ignoreCase = true)
    if (!channelId.isNullOrBlank() && !isNeteaseChannel) return false
    if (song.album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)) return false
    if (channelId.equals("youtubeMusic", ignoreCase = true) || isYouTubeMusicSong(song)) {
        return false
    }

    val hasCachedArtists = song.neteaseArtists.orEmpty().any { it.id > 0L && it.name.isNotBlank() }
    val hasNeteaseCover = listOfNotNull(
        song.coverUrl,
        song.originalCoverUrl,
        song.customCoverUrl
    ).any { it.contains("music.126.net", ignoreCase = true) }
    val isManagedNeteaseDownload = song.id > 0L && listOfNotNull(
        song.localFileName,
        song.localFilePath,
        song.mediaUri
    ).any { reference ->
        reference.contains("netease -", ignoreCase = true) ||
            reference.contains("netease%20-", ignoreCase = true)
    }
    if (isNeteaseChannel ||
        song.album.startsWith(PlayerManager.NETEASE_SOURCE_TAG, ignoreCase = true) ||
        song.mediaUri?.contains("music.163.com", ignoreCase = true) == true ||
        isManagedNeteaseDownload
    ) {
        return true
    }

    if (song.isLocalSong()) return false
    return hasCachedArtists || hasNeteaseCover
}

internal fun isBiliUploaderNavigationSource(song: SongItem): Boolean {
    return song.id > 0L && song.album.startsWith(
        PlayerManager.BILI_SOURCE_TAG,
        ignoreCase = true
    )
}

internal fun isYouTubeMusicArtistNavigationSource(song: SongItem): Boolean {
    return song.artist.isNotBlank() && (
        song.channelId.equals("youtubeMusic", ignoreCase = true) || isYouTubeMusicSong(song)
        )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NeteaseArtistPickerSheet(
    artists: List<NeteaseArtistSummary>,
    onDismiss: () -> Unit,
    onSelect: (NeteaseArtistSummary) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .bottomSheetScrollGuard()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.artist_choose_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            artists.forEach { artist ->
                ListItem(
                    headlineContent = { Text(artist.name) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onSelect(artist) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YouTubeMusicCreatorPickerSheet(
    creators: List<YouTubeMusicCreatorSummary>,
    onDismiss: () -> Unit,
    onSelect: (YouTubeMusicCreatorSummary) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .bottomSheetScrollGuard()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.youtube_creator_choose_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            creators.forEach { creator ->
                ListItem(
                    headlineContent = { Text(creator.title) },
                    supportingContent = creator.subtitle
                        .takeIf(String::isNotBlank)
                        ?.let { subtitle -> { Text(subtitle) } },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onSelect(creator) }
                )
            }
        }
    }
}

internal enum class MoreOptionsPage {
    MAIN,
    SEARCH,
    EDIT_INFO,
    BILI_VIDEO_SKIP,
    LISTEN_TOGETHER,
    PLAYBACK_SOUND,
    NOISE_MASKING,
    CUSTOMIZE_ACTIONS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoreOptionsSheet(
    viewModel: NowPlayingViewModel,
    originalSong: SongItem,
    queue: List<SongItem>,
    onDismiss: () -> Unit,
    onShowSongDetails: (SongItem) -> Unit = {},
    onEnterAlbum: (AlbumSummary) -> Unit,
    onOpenArtist: (() -> Unit)? = null,
    onViewCover: (() -> Unit)? = null,
    onNavigateUp: () -> Unit,
    snackbarHostState: SnackbarHostState,
    currentPlaybackAudioInfo: PlaybackAudioInfo? = null,
    onShowQualitySwitch: () -> Unit = {},
    onShowClassicalSource: (() -> Unit)? = null,
    offlineMode: Boolean = false,
    initialPage: MoreOptionsPage = MoreOptionsPage.MAIN,
    configuredQuickActions: List<moe.ouom.neriplayer.data.settings.NowPlayingQuickAction> =
        moe.ouom.neriplayer.data.settings.NowPlayingQuickAction.DEFAULT_ACTIONS,
    visiblePlayerQuickActions: List<moe.ouom.neriplayer.data.settings.NowPlayingQuickAction>? = null,
    onUpdateQuickActions: ((List<moe.ouom.neriplayer.data.settings.NowPlayingQuickAction>) -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onChooseCollection: (() -> Unit)? = null,
    playbackMode: PlaybackOrderMode = PlaybackOrderMode.SEQUENTIAL,
    onCyclePlaybackMode: (() -> Unit)? = null,
    sleepTimerActive: Boolean = false,
    onOpenSleepTimer: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var page by remember(initialPage) { mutableStateOf(initialPage) }
    var isDismissing by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val currentSong by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val actualSong = currentSong?.takeIf { it.sameIdentityAs(originalSong) } ?: originalSong
    val isLocalSong = actualSong.isLocalSong()
    val playbackSoundState by PlayerManager.playbackSoundStateFlow.collectAsStateWithLifecycle()
    val activeTrackLoudness by PlayerManager.activeTrackLoudnessFlow.collectAsStateWithLifecycle()

    fun dismissSheet(afterHidden: () -> Unit = {}) {
        if (isDismissing) return
        isDismissing = true
        coroutineScope.launch {
            try {
                sheetState.hide()
                afterHidden()
            } finally {
                try {
                    onDismiss()
                } finally {
                    isDismissing = false
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { dismissSheet() },
        sheetState = sheetState,
        sheetGesturesEnabled = page != MoreOptionsPage.LISTEN_TOGETHER,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        BackHandler(
            enabled = page != MoreOptionsPage.MAIN
        ) {
            page = MoreOptionsPage.MAIN
        }

        BackHandler(
            enabled = page == MoreOptionsPage.MAIN
        ) {
            dismissSheet()
        }

        Box(modifier = Modifier.fillMaxWidth()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                (fadeIn(animationSpec = tween(220, delayMillis = 90)) +
                        scaleIn(initialScale = 0.92f, animationSpec = tween(220, delayMillis = 90)))
                    .togetherWith(fadeOut(animationSpec = tween(90)))
            },
            label = "more_options_sheet_content"
        ) { targetState ->
            when (targetState) {
                MoreOptionsPage.MAIN -> {
                    MoreOptionsMainContent(
                        viewModel = viewModel,
                        originalSong = originalSong,
                        queue = queue,
                        isLocalSong = isLocalSong,
                        currentPlaybackAudioInfo = currentPlaybackAudioInfo,
                        isDismissing = isDismissing,
                        snackbarHostState = snackbarHostState,
                        onOpenSearch = { page = MoreOptionsPage.SEARCH },
                        onOpenEditInfo = { page = MoreOptionsPage.EDIT_INFO },
                        onOpenPlaybackSound = { page = MoreOptionsPage.PLAYBACK_SOUND },
                        onOpenNoiseMasking = { page = MoreOptionsPage.NOISE_MASKING },
                        onOpenBiliVideoSkip = { page = MoreOptionsPage.BILI_VIDEO_SKIP },
                        onOpenListenTogether = { page = MoreOptionsPage.LISTEN_TOGETHER },
                        onShowClassicalSource = onShowClassicalSource?.let { open -> { dismissSheet(open) } },
                        onShowSongDetails = {
                            dismissSheet { onShowSongDetails(originalSong) }
                        },
                        onShowQualitySwitch = {
                            dismissSheet { onShowQualitySwitch() }
                        },
                        onEnterAlbum = { album ->
                            dismissSheet {
                                onEnterAlbum(album)
                                onNavigateUp()
                            }
                        },
                        onOpenArtist = onOpenArtist?.let { open ->
                            {
                                dismissSheet { open() }
                            }
                        },
                        onViewCover = onViewCover,
                        onDismissSheet = { afterHidden ->
                            dismissSheet(afterHidden)
                        },
                        visiblePlayerQuickActions = visiblePlayerQuickActions,
                        isFavorite = isFavorite,
                        onToggleFavorite = onToggleFavorite,
                        onChooseCollection = onChooseCollection,
                        playbackMode = playbackMode,
                        onCyclePlaybackMode = onCyclePlaybackMode,
                        sleepTimerActive = sleepTimerActive,
                        onOpenSleepTimer = onOpenSleepTimer,
                        volumeNormalizationEnabled = playbackSoundState.volumeNormalizationEnabled,
                        onToggleVolumeNormalization = { enabled ->
                            viewModel.setPlaybackVolumeNormalizationEnabled(enabled)
                        },
                        onOpenCustomizeActions = if (visiblePlayerQuickActions != null && onUpdateQuickActions != null) {
                            { page = MoreOptionsPage.CUSTOMIZE_ACTIONS }
                        } else null
                    )
                }

                MoreOptionsPage.LISTEN_TOGETHER -> {
                    val listenTogetherScrollState = rememberScrollState()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .bottomSheetScrollGuard()
                            .verticalScroll(listenTogetherScrollState)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        ListenTogetherRoomPanel(
                            modifier = Modifier.fillMaxWidth(),
                            showBaseUrlEditor = false
                        )
                    }
                }

                MoreOptionsPage.BILI_VIDEO_SKIP -> {
                    val currentPosition by PlayerManager.playbackPositionFlow
                        .collectAsStateWithLifecycle()
                    val isPlaying by PlayerManager.isPlayingFlow.collectAsStateWithLifecycle()
                    val activeBiliTargetGeneration by BiliVideoSkipPlaybackController
                        .activeTrackGeneration
                        .collectAsStateWithLifecycle()
                    val currentBiliTarget = remember(actualSong, activeBiliTargetGeneration) {
                        BiliVideoSkipPlaybackController.activeTargetFor(actualSong)
                    }
                    BiliVideoSkipIntervalsContent(
                        title = stringResource(R.string.bili_video_skip_title),
                        targetResolverKey = actualSong.stableKey(),
                        loadTargetOptions = {
                            resolveBiliVideoSkipTargetOptions(
                                song = actualSong,
                                client = AppContainer.biliClient
                            )
                        },
                        initialTarget = currentBiliTarget,
                        currentPlaybackPositionMs = currentPosition,
                        currentPlaybackTarget = currentBiliTarget,
                        currentPlaybackIsPlaying = isPlaying,
                        onTogglePlayback = { PlayerManager.togglePlayPauseWithoutFade() },
                        onSeekToPlaybackPosition = { positionMs ->
                            PlayerManager.seekTo(positionMs)
                        },
                        onDismiss = { page = MoreOptionsPage.MAIN }
                    )
                }

                MoreOptionsPage.SEARCH -> {
                    SongMetadataSearchContent(
                        viewModel = viewModel,
                        song = actualSong,
                        offlineMode = offlineMode,
                        enabled = !isDismissing,
                        onSongSelected = { songResult ->
                            dismissSheet {
                                viewModel.onSongSelected(actualSong, songResult)
                            }
                        },
                        onDone = { page = MoreOptionsPage.MAIN }
                    )
                }

                MoreOptionsPage.EDIT_INFO -> {
                    EditSongInfoSheet(
                        viewModel = viewModel,
                        originalSong = actualSong,
                        onDismiss = { page = MoreOptionsPage.MAIN },
                        snackbarHostState = snackbarHostState,
                        offlineMode = offlineMode
                    )
                }

                MoreOptionsPage.NOISE_MASKING -> {
                    NoiseMaskingSheet(onDismiss = { page = MoreOptionsPage.MAIN })
                }

                MoreOptionsPage.PLAYBACK_SOUND -> {
                    PlaybackSoundSheet(
                        state = playbackSoundState,
                        onSpeedChange = { value, persist -> viewModel.setPlaybackSpeed(value, persist) },
                        onPitchChange = { value, persist -> viewModel.setPlaybackPitch(value, persist) },
                        onLoudnessGainChange = { value, persist -> viewModel.setPlaybackLoudnessGain(value, persist) },
                        onEqualizerEnabledChange = viewModel::setPlaybackEqualizerEnabled,
                        onPresetSelected = viewModel::selectPlaybackEqualizerPreset,
                        onBandLevelChange = { index, value, persist ->
                            viewModel.updatePlaybackEqualizerBandLevel(index, value, persist)
                        },
                        onReset = {
                            viewModel.resetPlaybackSoundSettings()
                            viewModel.resetAppVolume()
                            viewModel.resetCurrentTrackBoost()
                        },
                        onDismiss = {
                            if (initialPage == MoreOptionsPage.PLAYBACK_SOUND) {
                                dismissSheet()
                            } else {
                                page = MoreOptionsPage.MAIN
                            }
                        },
                        activeTrackLoudness = activeTrackLoudness,
                        onVolumeNormalizationChange = { enabled ->
                            viewModel.setPlaybackVolumeNormalizationEnabled(enabled)
                        },
                        onAppVolumeChange = { pct, persist ->
                            viewModel.setAppVolumePct(pct, persist)
                        },
                        onTrackBoostChange = { pct, persist ->
                            viewModel.setCurrentTrackBoostPct(pct, persist)
                        },
                        onResetTrackBoost = viewModel::resetCurrentTrackBoost
                    )
                }

                MoreOptionsPage.CUSTOMIZE_ACTIONS -> {
                    moe.ouom.neriplayer.ui.screen.classical.CustomizeNowPlayingActionsSheet(
                        selectedActions = configuredQuickActions,
                        onUpdateActions = { updated -> onUpdateQuickActions?.invoke(updated) },
                        onDismiss = { page = MoreOptionsPage.MAIN }
                    )
                }
            }
        }

        NeriOverlaySnackbarHost(
            hostState = snackbarHostState,
            bottomPadding = LocalMiniPlayerHeight.current
        )
        }
    }
}

private data class NowPlayingProgressInfoSegment(
    val label: String,
    val highlighted: Boolean = false
)

private fun buildNowPlayingProgressInfoSegments(
    audioInfo: PlaybackAudioInfo?,
    showQualitySwitch: Boolean,
    showAudioCodec: Boolean,
    showAudioSpec: Boolean,
    playbackSpeed: Float
): List<NowPlayingProgressInfoSegment> {
    if (audioInfo == null) return emptyList()
    val segments = mutableListOf<NowPlayingProgressInfoSegment>()
    val qualityLabel = audioInfo.qualityLabel
    if (showQualitySwitch && !qualityLabel.isNullOrBlank()) {
        segments += NowPlayingProgressInfoSegment(
            label = qualityLabel,
            highlighted = true
        )
    }
    if (shouldShowPlaybackSpeedBadge(playbackSpeed)) {
        segments += NowPlayingProgressInfoSegment(label = formatNowPlayingPlaybackSpeed(playbackSpeed))
    }
    val codecLabel = audioInfo.codecLabel
    if (showAudioCodec && !codecLabel.isNullOrBlank()) {
        segments += NowPlayingProgressInfoSegment(label = codecLabel)
    }
    val specLabel = audioInfo.specLabel?.takeIf { it.isNotBlank() }
    if (showAudioSpec && specLabel != null) {
        segments += NowPlayingProgressInfoSegment(label = specLabel)
    }
    return segments
}

private fun shouldShowPlaybackSpeedBadge(playbackSpeed: Float): Boolean {
    return (playbackSpeed * 100).roundToInt() != 100
}

private fun formatNowPlayingPlaybackSpeed(playbackSpeed: Float): String {
    return String.format(Locale.US, "%.2fx", playbackSpeed)
}

@Composable
private fun NowPlayingProgressInfoRow(
    segments: List<NowPlayingProgressInfoSegment>,
    highlightedContentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 2.dp, vertical = 0.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            segments.forEachIndexed { index, segment ->
                if (index > 0) {
                    Text(
                        text = "  ·  ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.46f)
                    )
                }
                Text(
                    text = segment.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (segment.highlighted) {
                        highlightedContentColor.copy(alpha = 0.92f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                    }
                )
            }
        }
    }
}

@Composable
fun NowPlayingQualityOptionsDialog(
    title: String,
    selectedKey: String?,
    options: List<PlaybackQualityOption>,
    onDismiss: () -> Unit,
    onSelect: (PlaybackQualityOption) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { option ->
                    ListItem(
                        headlineContent = { Text(option.label) },
                        trailingContent = {
                            if (option.key == selectedKey) {
                                Text(
                                    text = stringResource(R.string.common_selected),
                                    color = nowPlayingAccentPrimary(),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(option) },
                        colors = androidx.compose.material3.ListItemDefaults.colors(
                            containerColor = Color.Transparent
                        )
                    )
                }
            }
        },
        confirmButton = {
            HapticTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun VolumeControlSheetContent() {
    val context = LocalContext.current
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var currentVolume by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }

    // 获取当前音频设备信息
    val audioDeviceInfo = rememberAudioDeviceInfo()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bottomSheetDragBlocker()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .windowInsetsPadding(WindowInsets.navigationBars),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(audioDeviceInfo.first, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(imageVector = audioDeviceInfo.second, contentDescription = audioDeviceInfo.first)
            Slider(
                value = currentVolume.toFloat(),
                onValueChange = {
                    currentVolume = it.toInt()
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, currentVolume, 0)
                },
                valueRange = 0f..maxVolume.toFloat(),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("AssignedValueIsNeverRead")
fun EditSongInfoSheet(
    viewModel: NowPlayingViewModel,
    originalSong: SongItem,
    onDismiss: () -> Unit,
    snackbarHostState: SnackbarHostState,
    offlineMode: Boolean = false
) {
    val context = LocalContext.current
    val composeResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun clearEditSongInfoFocus() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    // 监听当前播放的歌曲, 以便在"获取歌曲信息"后更新UI
    val currentSong by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val actualSong = if (currentSong?.sameIdentityAs(originalSong) == true) {
        currentSong!!
    } else {
        originalSong
    }
    val canReplaceCoverFromLocalFile = shouldAllowLocalCoverReplacement(actualSong, context)

    var coverUrl by remember { mutableStateOf(actualSong.customCoverUrl ?: actualSong.coverUrl ?: "") }
    var songName by remember { mutableStateOf(actualSong.customName ?: actualSong.name) }
    var artistName by remember { mutableStateOf(actualSong.customArtist ?: actualSong.artist) }
    var showSearchResults by remember { mutableStateOf(false) }
    var selectedSongForFill by remember { mutableStateOf<SongSearchInfo?>(null) }
    var shouldClearLyrics by remember { mutableStateOf(false) }  // 标记是否应该清除歌词(B站)
    var shouldRestoreLyrics by remember { mutableStateOf(false) }  // 标记是否应该恢复歌词(网易云)
    var originalLyric by remember { mutableStateOf<String?>(null) }  // 保存要恢复的原始歌词
    var originalTranslatedLyric by remember { mutableStateOf<String?>(null) }  // 保存要恢复的原始翻译歌词
    var shouldRestoreCoverBase by remember { mutableStateOf(false) }
    var shouldRestoreTitleBase by remember { mutableStateOf(false) }
    var shouldRestoreArtistBase by remember { mutableStateOf(false) }
    var shouldClearMatchedMetadata by remember { mutableStateOf(false) }
    var showLocalMetadataWriteBackConfirm by remember { mutableStateOf(false) }
    var showLocalCoverSyncConfirm by remember { mutableStateOf(false) }
    var pendingCoverReplacementSong by remember { mutableStateOf<SongItem?>(null) }

    // 标记用户是否手动编辑过, 避免自动重置
    var userHasEdited by remember { mutableStateOf(false) }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { sourceUri ->
        val targetSong = pendingCoverReplacementSong
        pendingCoverReplacementSong = null
        sourceUri ?: return@rememberLauncherForActivityResult
        val verifiedTargetSong = resolvePendingLocalCoverReplacementTarget(
            pendingSong = targetSong,
            currentSong = currentSong,
            context = context
        ) ?: return@rememberLauncherForActivityResult

        coroutineScope.launch {
            val importedCover = CustomSongCoverStorage.importFromUri(
                context = context,
                song = verifiedTargetSong,
                sourceUri = sourceUri
            )
            if (importedCover == null) {
                snackbarHostState.showNeriSnackbar(
                    composeResources.getString(R.string.music_cover_import_failed)
                )
            } else {
                coverUrl = importedCover.toString()
                userHasEdited = true
                shouldRestoreCoverBase = false
            }
        }
    }

    val searchState by viewModel.manualSearchState.collectAsStateWithLifecycle()

    val scrollState = rememberScrollState()

    // 当歌曲信息更新时, 同步更新UI (仅在用户未手动编辑时)
    LaunchedEffect(actualSong) {
        if (!userHasEdited) {
            coverUrl = actualSong.customCoverUrl ?: actualSong.coverUrl ?: ""
            songName = actualSong.customName ?: actualSong.name
            artistName = actualSong.customArtist ?: actualSong.artist
            shouldRestoreCoverBase = false
            shouldRestoreTitleBase = false
            shouldRestoreArtistBase = false
            shouldClearMatchedMetadata = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.prepareForSearch(actualSong.displayName())
    }

    fun applyOriginalInfo(
        restoreCover: Boolean,
        restoreTitle: Boolean,
        restoreArtist: Boolean,
        restoreLyrics: Boolean
    ) {
        viewModel.fetchOriginalInfo(context, actualSong) { success, info, _ ->
            if (success && info != null) {
                if (restoreTitle) {
                    songName = info.name
                    shouldRestoreTitleBase = true
                }
                if (restoreArtist) {
                    artistName = info.artist
                    shouldRestoreArtistBase = true
                }
                if (restoreCover) {
                    coverUrl = info.coverUrl ?: ""
                    shouldRestoreCoverBase = true
                }
                if (restoreLyrics) {
                    if (info.shouldClearLyrics) {
                        shouldClearLyrics = true
                        shouldRestoreLyrics = false
                        originalLyric = null
                        originalTranslatedLyric = null
                    } else {
                        shouldClearLyrics = false
                        shouldRestoreLyrics = info.lyric != null || info.translatedLyric != null
                        originalLyric = info.lyric
                        originalTranslatedLyric = info.translatedLyric
                    }
                }
                if (restoreCover && restoreTitle && restoreArtist && restoreLyrics) {
                    shouldClearMatchedMetadata = true
                }
                userHasEdited = true
            }
        }
    }

    fun saveEditedSongInfo(writeLocalMetadata: Boolean) {
        coroutineScope.launch {
            try {
                val writeLyricsToLocalMetadata = writeLocalMetadata &&
                    (shouldClearLyrics || shouldRestoreLyrics)
                // 处理歌词: 清除(B站)或恢复(网易云)
                if (shouldClearLyrics) {
                    // B站音源: 清除歌词
                    NPLogger.d("NowPlayingScreen", "=== 开始清除歌词流程 ===")
                    NPLogger.d("NowPlayingScreen", "actualSong详情: id=${actualSong.id}, album='${actualSong.album}', name='${actualSong.name}', artist='${actualSong.artist}'")
                    NPLogger.d("NowPlayingScreen", "当前歌词状态: matchedLyric=${actualSong.matchedLyric?.take(50)}, matchedTranslatedLyric=${actualSong.matchedTranslatedLyric?.take(50)}")

                    NPLogger.d("NowPlayingScreen", "准备调用PlayerManager.updateSongLyricsAndTranslation清除歌词")
                    PlayerManager.updateSongLyricsAndTranslation(
                        actualSong,
                        "",  // 清空歌词
                        "",  // 清空翻译歌词
                        writeLocalMetadata = false
                    )
                    NPLogger.d("NowPlayingScreen", "PlayerManager.updateSongLyricsAndTranslation调用完成")
                    shouldClearLyrics = false  // 重置标志
                    NPLogger.d("NowPlayingScreen", "=== 清除歌词流程完成 ===")
                } else if (shouldRestoreLyrics) {
                    // 网易云音源: 恢复歌词
                    NPLogger.d("NowPlayingScreen", "=== 开始恢复歌词流程 ===")
                    NPLogger.d("NowPlayingScreen", "actualSong详情: id=${actualSong.id}, album='${actualSong.album}'")
                    NPLogger.d("NowPlayingScreen", "原始歌词: lyric=${originalLyric?.take(50)}, translatedLyric=${originalTranslatedLyric?.take(50)}")

                    NPLogger.d("NowPlayingScreen", "准备调用PlayerManager.updateSongLyricsAndTranslation恢复歌词")
                    PlayerManager.updateSongLyricsAndTranslation(
                        actualSong,
                        originalLyric,  // 恢复原始歌词
                        originalTranslatedLyric,  // 恢复原始翻译歌词
                        writeLocalMetadata = false
                    )
                    NPLogger.d("NowPlayingScreen", "PlayerManager.updateSongLyricsAndTranslation调用完成")
                    shouldRestoreLyrics = false  // 重置标志
                    originalLyric = null
                    originalTranslatedLyric = null
                    NPLogger.d("NowPlayingScreen", "=== 恢复歌词流程完成 ===")
                }

                // 然后更新歌曲信息
                viewModel.updateSongInfo(
                    originalSong = actualSong,
                    newCoverUrl = coverUrl.ifBlank { null },
                    newName = songName,
                    newArtist = artistName,
                    restoreBaseCover = shouldRestoreCoverBase,
                    restoreBaseName = shouldRestoreTitleBase,
                    restoreBaseArtist = shouldRestoreArtistBase,
                    clearMatchedMetadata = shouldClearMatchedMetadata,
                    writeLocalMetadata = writeLocalMetadata,
                    writeLyrics = writeLyricsToLocalMetadata
                )

                // 重置编辑标志, 允许自动更新
                userHasEdited = false
                shouldRestoreCoverBase = false
                shouldRestoreTitleBase = false
                shouldRestoreArtistBase = false
                shouldClearMatchedMetadata = false
                clearEditSongInfoFocus()
                onDismiss()
            } catch (e: Exception) {
                NPLogger.e("NowPlayingScreen", "保存歌曲信息失败", e)
                snackbarHostState.showNeriSnackbar(
                    composeResources.getString(R.string.toast_save_failed, e.message.orEmpty()),
                )
            }
        }
    }

    // 使用 AnimatedVisibility 控制内容显示, 避免重叠
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        // 标题栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.music_edit_info),
                style = MaterialTheme.typography.titleMedium
            )

            HapticTextButton(
                onClick = {
                    clearEditSongInfoFocus()
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .bottomSheetScrollGuard { scrollState.value == 0 }
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 封面链接输入框
            OutlinedTextField(
                value = coverUrl,
                onValueChange = {
                    coverUrl = it
                    userHasEdited = true
                    shouldRestoreCoverBase = false
                },
                label = { Text(stringResource(R.string.music_cover_url)) },
                placeholder = { Text(stringResource(R.string.music_cover_url_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    HapticIconButton(
                        onClick = {
                            applyOriginalInfo(
                                restoreCover = true,
                                restoreTitle = false,
                                restoreArtist = false,
                                restoreLyrics = false
                            )
                        }
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.music_restore_cover)
                        )
                    }
                }
            )

            // 封面预览
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = canReplaceCoverFromLocalFile) {
                            clearEditSongInfoFocus()
                            showLocalCoverSyncConfirm = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = offlineCachedImageRequest(
                                context = context,
                                data = coverUrl,
                                sizePx = 384,
                                allowHardware = false,
                                offlineMode = offlineMode
                            ),
                            contentDescription = if (canReplaceCoverFromLocalFile) {
                                stringResource(R.string.music_edit_cover)
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = if (canReplaceCoverFromLocalFile) {
                                stringResource(R.string.music_edit_cover)
                            } else {
                                null
                            }
                        )
                    }
                }
            }

            // 标题输入框
            OutlinedTextField(
                value = songName,
                onValueChange = {
                    songName = it
                    userHasEdited = true
                    shouldRestoreTitleBase = false
                },
                label = { Text(stringResource(R.string.music_edit_title)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    HapticIconButton(
                        onClick = {
                            applyOriginalInfo(
                                restoreCover = false,
                                restoreTitle = true,
                                restoreArtist = false,
                                restoreLyrics = false
                            )
                        }
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.music_restore_title)
                        )
                    }
                }
            )

            // 艺术家输入框
            OutlinedTextField(
                value = artistName,
                onValueChange = {
                    artistName = it
                    userHasEdited = true
                    shouldRestoreArtistBase = false
                },
                label = { Text(stringResource(R.string.music_edit_artist)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    HapticIconButton(
                        onClick = {
                            applyOriginalInfo(
                                restoreCover = false,
                                restoreTitle = false,
                                restoreArtist = true,
                                restoreLyrics = false
                            )
                        }
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.music_restore_artist)
                        )
                    }
                }
            )

        }

        val actionButtonContainerWidth = with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width.toDp()
        }
        val actionButtonFontSize = if (actionButtonContainerWidth < 420.dp) 11.sp else 13.sp

        // 搜索自动填充按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HapticTextButton(
                onClick = {
                    viewModel.prepareForSearch(songName)
                    viewModel.performSearch()
                    showSearchResults = true
                    focusManager.clearFocus()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.music_auto_fill),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = actionButtonFontSize
                )
            }

            HapticTextButton(
                onClick = {
                    applyOriginalInfo(
                        restoreCover = true,
                        restoreTitle = true,
                        restoreArtist = true,
                        restoreLyrics = true
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.music_restore_original),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = actionButtonFontSize
                )
            }

            HapticTextButton(
                onClick = {
                    if (
                        shouldConfirmLocalMetadataWriteBack(
                            song = actualSong,
                            title = songName,
                            artist = artistName,
                            coverUrl = coverUrl
                        )
                    ) {
                        clearEditSongInfoFocus()
                        showLocalMetadataWriteBackConfirm = true
                    } else {
                        saveEditedSongInfo(writeLocalMetadata = false)
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.music_save_changes),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = actionButtonFontSize
                )
            }
        }
    }
    } // 关闭 AnimatedVisibility

    if (showLocalCoverSyncConfirm) {
        LocalSongSyncConfirmDialog(
            actionLabel = composeResources.getString(R.string.music_edit_cover),
            onConfirm = {
                showLocalCoverSyncConfirm = false
                if (shouldAllowLocalCoverReplacement(actualSong, context)) {
                    pendingCoverReplacementSong = actualSong
                    clearEditSongInfoFocus()
                    coverPickerLauncher.launch("image/*")
                }
            },
            onDismiss = { showLocalCoverSyncConfirm = false }
        )
    }

    if (showLocalMetadataWriteBackConfirm) {
        AlertDialog(
            onDismissRequest = { showLocalMetadataWriteBackConfirm = false },
            title = { Text(stringResource(R.string.local_song_metadata_write_confirm_title)) },
            text = { Text(stringResource(R.string.local_song_metadata_write_confirm_message)) },
            confirmButton = {
                HapticTextButton(
                    onClick = {
                        showLocalMetadataWriteBackConfirm = false
                        saveEditedSongInfo(writeLocalMetadata = true)
                    }
                ) {
                    Text(stringResource(R.string.local_song_metadata_write_confirm_write))
                }
            },
            dismissButton = {
                HapticTextButton(
                    onClick = {
                        showLocalMetadataWriteBackConfirm = false
                        saveEditedSongInfo(writeLocalMetadata = false)
                    }
                ) {
                    Text(stringResource(R.string.local_song_metadata_write_confirm_app_only))
                }
            }
        )
    }

    // 填充选项对话框
    if (selectedSongForFill != null) {
        FillOptionsDialog(
            songResult = selectedSongForFill!!,
            onDismiss = { selectedSongForFill = null },
            onConfirm = { fillCover, fillTitle, fillArtist ->
                // 标记用户已编辑, 防止自动重置
                userHasEdited = true

                if (fillCover) {
                    coverUrl = selectedSongForFill!!.coverUrl?.replaceFirst("http://", "https://") ?: ""
                    shouldRestoreCoverBase = false
                }
                if (fillTitle) {
                    songName = selectedSongForFill!!.songName
                    shouldRestoreTitleBase = false
                }
                if (fillArtist) {
                    artistName = selectedSongForFill!!.singer
                    shouldRestoreArtistBase = false
                }
                selectedSongForFill = null
                showSearchResults = false
            }
        )
    }

    // 搜索结果Sheet
    if (showSearchResults) {
        ModalBottomSheet(
            onDismissRequest = {
                clearEditSongInfoFocus()
                showSearchResults = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            sheetGesturesEnabled = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 标题栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.music_select_result),
                        style = MaterialTheme.typography.titleMedium
                    )

                    HapticTextButton(
                        onClick = {
                            clearEditSongInfoFocus()
                            showSearchResults = false
                        }
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }

                OutlinedTextField(
                    value = searchState.keyword,
                    onValueChange = { viewModel.onKeywordChange(it) },
                    label = { Text(stringResource(R.string.music_auto_fill_custom_title)) },
                    placeholder = {
                        Text(stringResource(R.string.music_auto_fill_custom_title_hint))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    trailingIcon = {
                        HapticIconButton(
                            onClick = {
                                viewModel.performSearch()
                                focusManager.clearFocus()
                            },
                            enabled = searchState.selectedPlatform != MusicPlatform.CLOUD_MUSIC ||
                                searchState.isCloudMusicAvailable
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = stringResource(R.string.cd_search)
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (
                            searchState.selectedPlatform != MusicPlatform.CLOUD_MUSIC ||
                            searchState.isCloudMusicAvailable
                        ) {
                            viewModel.performSearch()
                        }
                        focusManager.clearFocus()
                    })
                )
                if (
                    searchState.selectedPlatform == MusicPlatform.CLOUD_MUSIC &&
                    !searchState.isCloudMusicAvailable
                ) {
                    Text(
                        text = stringResource(R.string.netease_login_required_metadata),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                // 平台切换
                val platformPagerState = androidx.compose.foundation.pager.rememberPagerState(
                    initialPage = searchState.selectedPlatform.ordinal,
                    pageCount = { MusicPlatform.entries.size }
                )
                val platformPagerFlingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                    state = platformPagerState,
                    snapPositionalThreshold = moe.ouom.neriplayer.ui.screen.classical.CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
                )
                LaunchedEffect(platformPagerState.settledPage) {
                    val settledPlatform = MusicPlatform.entries.getOrNull(platformPagerState.settledPage)
                        ?: return@LaunchedEffect
                    if (settledPlatform != searchState.selectedPlatform) {
                        viewModel.selectPlatform(settledPlatform)
                    }
                }
                LaunchedEffect(searchState.selectedPlatform) {
                    val targetIndex = searchState.selectedPlatform.ordinal
                    if (!platformPagerState.isScrollInProgress && platformPagerState.targetPage != targetIndex) {
                        platformPagerState.scrollToPage(targetIndex)
                    }
                }

                androidx.compose.material3.PrimaryTabRow(
                    selectedTabIndex = platformPagerState.currentPage,
                    containerColor = Color.Transparent,
                    contentColor = nowPlayingAccentPrimary()
                ) {
                    MusicPlatform.entries.forEachIndexed { index, platform ->
                        Tab(
                            selected = platformPagerState.currentPage == index,
                            onClick = {
                                viewModel.selectPlatform(platform)
                                if (platformPagerState.currentPage != index) {
                                    coroutineScope.launch { platformPagerState.animateScrollToPage(index) }
                                }
                            },
                            text = { Text(musicPlatformLabel(platform)) }
                        )
                    }
                }

                // 搜索结果列表
                androidx.compose.foundation.pager.HorizontalPager(
                    state = platformPagerState,
                    flingBehavior = platformPagerFlingBehavior,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    val pagePlatform = MusicPlatform.entries[page]
                    val isActivePlatform = pagePlatform == searchState.selectedPlatform
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!isActivePlatform || searchState.isLoading) {
                            CircularProgressIndicator()
                        } else if (searchState.searchResults.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().bottomSheetScrollGuard(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    items = searchState.searchResults,
                                    key = { songResult ->
                                        "${songResult.source.name}:${songResult.id}"
                                    },
                                    contentType = { "search_result" }
                                ) { songResult ->
                                    androidx.compose.material3.Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(18.dp),
                                        colors = androidx.compose.material3.CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
                                        ),
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                                        )
                                    ) {
                                        ListItem(
                                            colors = androidx.compose.material3.ListItemDefaults.colors(
                                                containerColor = Color.Transparent
                                            ),
                                            headlineContent = { Text(songResult.songName, maxLines = 1) },
                                            supportingContent = { Text(songResult.singer, maxLines = 1) },
                                            leadingContent = {
                                                AsyncImage(
                                                    model = offlineCachedImageRequest(
                                                        context = context,
                                                        data = songResult.coverUrl?.replaceFirst("http://", "https://"),
                                                        offlineMode = offlineMode
                                                    ),
                                                    contentDescription = songResult.songName,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(MovShapes.RowArtwork)
                                                )
                                            },
                                            modifier = Modifier.clickable {
                                                clearEditSongInfoFocus()
                                                selectedSongForFill = songResult
                                                showSearchResults = false
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = searchState.error ?: stringResource(R.string.nowplaying_no_search_result),
                                color = if (searchState.error != null) MaterialTheme.colorScheme.error else LocalContentColor.current
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun shouldConfirmLocalMetadataWriteBack(
    song: SongItem,
    title: String,
    artist: String,
    coverUrl: String
): Boolean {
    if (!song.isLocalSong()) {
        return false
    }
    val resolvedTitle = title.trim().ifBlank { song.name }
    val resolvedArtist = artist.trim().ifBlank { song.artist }
    val resolvedCoverUrl = coverUrl.trim().ifBlank { null }
    val currentCoverUrl = song.customCoverUrl ?: song.coverUrl
    return !song.displayName().trim().equals(resolvedTitle, ignoreCase = false) ||
        !song.displayArtist().trim().equals(resolvedArtist, ignoreCase = false) ||
        currentCoverUrl?.trim() != resolvedCoverUrl
}

internal fun shouldAllowLocalCoverReplacement(
    song: SongItem,
    context: Context? = null
): Boolean {
    return !song.isSyncableRemoteSong(context)
}

internal fun resolvePendingLocalCoverReplacementTarget(
    pendingSong: SongItem?,
    currentSong: SongItem?,
    context: Context? = null
): SongItem? {
    if (pendingSong == null || currentSong == null) return null
    if (!pendingSong.sameIdentityAs(currentSong)) return null
    if (!shouldAllowLocalCoverReplacement(pendingSong, context)) return null
    if (!shouldAllowLocalCoverReplacement(currentSong, context)) return null
    return pendingSong
}

@Composable
private fun NowPlayingProgressSection(
    songKey: String?,
    durationMs: Long,
    progressInfoSegments: List<NowPlayingProgressInfoSegment>,
    seekEnabled: Boolean,
    activeContentColor: Color,
    useWideLandscapeLayout: Boolean,
    modifier: Modifier = Modifier,
    progressRowModifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentPosition by PlayerManager.playbackPositionFlow.collectAsStateWithLifecycle()
    var isUserDraggingSlider by remember(songKey) { mutableStateOf(false) }
    var sliderPosition by remember(songKey) {
        mutableFloatStateOf(PlayerManager.playbackPositionFlow.value.toFloat())
    }
    LaunchedEffect(currentPosition, isUserDraggingSlider) {
        if (!isUserDraggingSlider) {
            sliderPosition = currentPosition.toFloat()
        }
    }
    val displayedPositionMs = if (isUserDraggingSlider) sliderPosition.toLong() else currentPosition

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(progressRowModifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = formatDuration(displayedPositionMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Slider(
                modifier = Modifier.weight(1f),
                value = if (durationMs > 0) {
                    (displayedPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                },
                enabled = seekEnabled && durationMs > 0L,
                onValueChange = { newPercentage ->
                    isUserDraggingSlider = true
                    sliderPosition = newPercentage * durationMs
                },
                onValueChangeFinished = {
                    PlayerManager.seekTo(sliderPosition.toLong())
                    isUserDraggingSlider = false
                    context.performHapticFeedback(HapticFeedbackEffect.Confirm)
                },
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = activeContentColor,
                    activeTrackColor = activeContentColor,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )

            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (progressInfoSegments.isNotEmpty()) {
            Spacer(Modifier.height(0.dp))
            NowPlayingProgressInfoRow(
                segments = progressInfoSegments,
                highlightedContentColor = activeContentColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = if (useWideLandscapeLayout) (-5).dp else (-6).dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillOptionsDialog(
    songResult: SongSearchInfo,
    onDismiss: () -> Unit,
    onConfirm: (fillCover: Boolean, fillTitle: Boolean, fillArtist: Boolean) -> Unit
) {
    var fillCover by remember { mutableStateOf(true) }
    var fillTitle by remember { mutableStateOf(true) }
    var fillArtist by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_auto_fill_select)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 显示选中的歌曲信息
                androidx.compose.material3.Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f)
                    ),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = songResult.songName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = songResult.singer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 填充选项
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { fillCover = !fillCover }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = fillCover,
                        onCheckedChange = { fillCover = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.music_auto_fill_cover))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { fillTitle = !fillTitle }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = fillTitle,
                        onCheckedChange = { fillTitle = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.music_auto_fill_title))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { fillArtist = !fillArtist }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = fillArtist,
                        onCheckedChange = { fillArtist = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.music_auto_fill_artist))
                }
            }
        },
        confirmButton = {
            HapticTextButton(
                onClick = { onConfirm(fillCover, fillTitle, fillArtist) }
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            HapticTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun musicPlatformLabel(platform: MusicPlatform): String {
    return when (platform) {
        MusicPlatform.CLOUD_MUSIC -> stringResource(R.string.platform_netease_short)
        MusicPlatform.QQ_MUSIC -> stringResource(R.string.settings_qq_music)
    }
}
