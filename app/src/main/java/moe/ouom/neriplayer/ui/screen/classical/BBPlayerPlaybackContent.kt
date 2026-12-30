package moe.ouom.neriplayer.ui.screen.classical

import moe.ouom.neriplayer.ui.component.classical.rememberClassicalDisplay
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.playback.PlaybackOrderMode
import moe.ouom.neriplayer.ui.component.playback.PlaybackControlIndicator
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.ui.component.classical.rememberSingleBiliTitle
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest

/**
 * Classical 中央播放页，作品信息和队列由相邻页面承载。
 *
 * 结构：
 * - 顶部仅保留返回和更多操作
 * - 封面：居中大圆角矩形封面 (RoundedCornerShape 28dp)，无任何角标
 * - 标题栏：左侧标题与来源署名，B 站仅由明确的 UP 主入口跳转，右侧爱心收藏
 * - 进度条：简洁 Slider + 左右两端时间 ("00:04" / "01:45:52")，无杂乱码率文本
 * - 主控区：播放模式、上一首、播放或暂停、下一首、定时
 */
internal fun resolveClassicalNowPlayingCoverSizePx(
    screenWidthDp: Int,
    screenHeightDp: Int,
    density: Float
): Int {
    val coverSizeDp = minOf((screenWidthDp - 64).toFloat(), screenHeightDp * 0.40f)
        .coerceIn(160f, 320f)
    return kotlin.math.round(coverSizeDp * density).toInt().coerceAtLeast(256)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BBPlayerPlaybackPortraitContent(
    playerVisible: Boolean,
    currentSong: SongItem?,
    coverUrl: String?,
    isPlaying: Boolean,
    isPlaybackWaiting: Boolean,
    isAudioRouteMuted: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onChooseCollection: () -> Unit,
    playbackDurationMs: Long,
    chapters: BiliPartChapters?,
    seekEnabled: Boolean,
    onChapterSelected: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenMoreOptions: () -> Unit,
    onNavigateUp: () -> Unit,
    onOpenArtist: () -> Unit,
    biliUploaderByline: (@Composable (TextStyle) -> Unit)?,
    playbackMode: PlaybackOrderMode,
    onCyclePlaybackMode: () -> Unit,
    onOpenParts: (() -> Unit)?,
    sleepTimerActive: Boolean,
    onOpenSleepTimer: () -> Unit,
    offlineMode: Boolean = false,
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
    pagerCurrentPageProvider: (() -> Int)? = null
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val screenWidthDp = configuration.screenWidthDp.dp
    val coverSize = minOf((screenWidthDp - 64.dp).value, configuration.screenHeightDp * 0.40f)
        .coerceIn(160f, 320f).dp
    val coverSizePx = resolveClassicalNowPlayingCoverSizePx(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
        density = density.density
    )
    val isPlayerPageActive by remember(pagerCurrentPageProvider) {
        derivedStateOf { pagerCurrentPageProvider == null || pagerCurrentPageProvider() == 1 }
    }
    val guide = rememberPlayerGestureGuide(
        active = playerVisible && isPlayerPageActive && currentSong != null,
        hasParts = onOpenParts != null
    )
    val coverPartsGuide = rememberCoverPartsGuide(
        active = playerVisible && isPlayerPageActive && currentSong != null && onOpenParts != null && !guide.visible
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (embedded) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars))
            .dismissGuideOnTouch(guide, coverPartsGuide)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        val displayTitle = currentSong?.let { rememberSingleBiliTitle(it) ?: it.displayName() }
        // 1. 顶栏：返回和更多。Pager 在中间空位绘制指示器。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateUp, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_back),
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (pagerCurrentPageProvider != null) ClassicalPlayerPagerDots(pagerCurrentPageProvider)
            }
            IconButton(onClick = onOpenMoreOptions, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.action_more),
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 2. 封面：大圆角矩形，居中，无任何 badge
        Box(
            modifier = Modifier
                .size(coverSize)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (onOpenParts != null) Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = onOpenParts,
                    onLongClickLabel = stringResource(R.string.classical_all_parts)
                ) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (!coverUrl.isNullOrBlank()) {
                val coverModel = remember(context, coverUrl, coverSizePx, offlineMode) {
                    offlineCachedImageRequest(
                        context = context,
                        data = coverUrl,
                        sizePx = coverSizePx,
                        allowHardware = true,
                        crossfade = true,
                        offlineMode = offlineMode
                    )
                }
                AsyncImage(
                    model = coverModel,
                    contentDescription = displayTitle.orEmpty(),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PlayerSwipeHints(
                visible = guide.visible,
                hasParts = onOpenParts != null,
                modifier = Modifier.matchParentSize()
            )
            CoverLongPressPartsHint(
                visible = coverPartsGuide.visible && !guide.visible,
                modifier = Modifier.matchParentSize()
            )
        }

        Spacer(Modifier.height(16.dp))

        // 3. 标题与来源署名：忠实展示原标题，B 站保留 UP 主入口，其它来源展示艺术家与平台图标。
        PlayerSongInfoRow(
            showHint = guide.visible,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle?.takeIf { it.isNotBlank() } ?: androidx.compose.ui.res.stringResource(moe.ouom.neriplayer.R.string.mov_not_playing),
                    softWrap = true,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = FontFamily.Serif,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "lnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
                val artist = currentSong?.displayArtist()?.takeIf { it.isNotBlank() }
                val source = remember(currentSong) {
                    currentSong?.movRecordingSource() ?: MovRecordingSource.UNKNOWN
                }
                val neteaseAccessTag = currentSong?.neteaseAccessTag()
                val bylineStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                if (biliUploaderByline != null) {
                    Spacer(Modifier.height(6.dp))
                    biliUploaderByline(bylineStyle)
                } else if (artist != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.clickable(onClick = onOpenArtist)
                    ) {
                        if (source != MovRecordingSource.UNKNOWN) {
                            MovSourceMark(
                                source = source,
                                size = 14.dp,
                                tint = moe.ouom.neriplayer.ui.component.classical.movSourceMarkTint(
                                    source,
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        Text(
                            text = artist,
                            style = bylineStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        neteaseAccessTag?.let { tag ->
                            NeteaseVipBadge(tag = tag)
                        }
                    }
                } else if (source != MovRecordingSource.UNKNOWN || neteaseAccessTag != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (source != MovRecordingSource.UNKNOWN) {
                            MovSourceMark(
                                source = source,
                                size = 14.dp,
                                tint = moe.ouom.neriplayer.ui.component.classical.movSourceMarkTint(
                                    source,
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        neteaseAccessTag?.let { tag ->
                            NeteaseVipBadge(tag = tag)
                        }
                    }
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                    onClick = onToggleFavorite,
                    onLongClick = onChooseCollection,
                    onLongClickLabel = stringResource(R.string.classical_collect_to)
                )
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = stringResource(if (isFavorite) R.string.classical_unlike_song else R.string.classical_like_song),
                    tint = if (isFavorite) Color(0xFFE91E63) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 4. 进度条：独立子组合订阅播放进度，避免 250ms tick 触发整页重组
        key(currentSong?.stableKey(), currentSong?.biliPlaybackCidOrNull()) {
            BBPlayerProgressSection(playbackDurationMs, chapters, seekEnabled, onSeekTo, onChapterSelected)
        }

        Spacer(Modifier.height(16.dp))

        // 5. 主控制区
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCyclePlaybackMode, modifier = Modifier.size(48.dp)) {
                val (icon, label) = when (playbackMode) {
                    PlaybackOrderMode.SEQUENTIAL -> ImageVector.vectorResource(R.drawable.ic_play_sequential) to R.string.classical_repeat_off
                    PlaybackOrderMode.REPEAT_ALL -> Icons.Outlined.Repeat to R.string.classical_repeat_all
                    PlaybackOrderMode.REPEAT_ONE -> Icons.Filled.RepeatOne to R.string.classical_repeat_one
                    PlaybackOrderMode.SHUFFLE -> Icons.Outlined.Shuffle to R.string.player_shuffle_play
                }
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(label),
                    tint = if (playbackMode == PlaybackOrderMode.SEQUENTIAL) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = onPrev,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous),
                    modifier = Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center
            ) {
                PlaybackControlIndicator(
                    isPlaying = isPlaying,
                    isPlaybackWaiting = isPlaybackWaiting,
                    isAudioRouteMuted = isAudioRouteMuted,
                    playContentDescription = stringResource(R.string.player_play),
                    pauseContentDescription = stringResource(R.string.player_pause),
                    waitingContentDescription = stringResource(R.string.player_waiting),
                    restoreVolumeContentDescription = stringResource(R.string.player_restore_volume),
                    modifier = Modifier.size(38.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    progressIndicatorSize = 38.dp,
                    progressStrokeWidth = 3.dp
                )
            }

            IconButton(
                onClick = onNext,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.player_next),
                    modifier = Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = onOpenSleepTimer, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Timer,
                    stringResource(if (sleepTimerActive) R.string.sleep_timer_running else R.string.sleep_timer_title),
                    tint = if (sleepTimerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun BBPlayerProgressSection(
    playbackDurationMs: Long,
    chapters: BiliPartChapters?,
    seekEnabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onChapterSelected: (Long) -> Unit
) {
    val positionMs by PlayerManager.playbackPositionFlow.collectAsStateWithLifecycle()
    ChapterProgress(
        positionMs = positionMs,
        durationMs = playbackDurationMs,
        part = chapters,
        seekEnabled = seekEnabled,
        onSeekTo = onSeekTo,
        onChapterSelected = onChapterSelected,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
    )
}
