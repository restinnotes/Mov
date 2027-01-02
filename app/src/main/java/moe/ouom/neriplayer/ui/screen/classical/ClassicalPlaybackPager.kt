package moe.ouom.neriplayer.ui.screen.classical

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentPrimary

private const val SIDE_PAGE_WARMUP_DELAY_MS = 320L
internal const val CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD = 0.32f
internal const val CLASSICAL_PAGER_SIDE_PAGE_SLOP_MULTIPLIER = 1.45f
private val CLASSICAL_PAGER_SIDE_PAGE_MAX_EXTRA_SLOP = 6.dp

internal fun resolveClassicalPagerSidePageTouchSlop(
    baseTouchSlopPx: Float,
    maxExtraSlopPx: Float,
    multiplier: Float = CLASSICAL_PAGER_SIDE_PAGE_SLOP_MULTIPLIER
): Float {
    if (baseTouchSlopPx <= 0f || maxExtraSlopPx <= 0f || multiplier <= 1f) {
        return baseTouchSlopPx
    }
    val extra = (baseTouchSlopPx * (multiplier - 1f)).coerceAtMost(maxExtraSlopPx)
    return baseTouchSlopPx + extra
}

private class ClassicalPagerSidePageViewConfiguration(
    private val delegate: ViewConfiguration,
    override val touchSlop: Float
) : ViewConfiguration {
    override val longPressTimeoutMillis: Long
        get() = delegate.longPressTimeoutMillis
    override val doubleTapTimeoutMillis: Long
        get() = delegate.doubleTapTimeoutMillis
    override val doubleTapMinTimeMillis: Long
        get() = delegate.doubleTapMinTimeMillis
    override val minimumTouchTargetSize: DpSize
        get() = delegate.minimumTouchTargetSize
    override val maximumFlingVelocity: Float
        get() = delegate.maximumFlingVelocity
    override val handwritingSlop: Float
        get() = delegate.handwritingSlop
    override val handwritingGestureLineMargin: Float
        get() = delegate.handwritingGestureLineMargin
}

@Composable
internal fun ClassicalPlaybackPager(
    visible: Boolean,
    source: @Composable (isActivePage: Boolean, isNearPage: Boolean, returnToPlayer: () -> Unit) -> Unit,
    queue: @Composable (isActivePage: Boolean, isNearPage: Boolean, returnToPlayer: () -> Unit) -> Unit,
    player: @Composable (currentPageProvider: () -> Int) -> Unit
) {
    val pager = rememberPagerState(initialPage = 1, pageCount = { 3 })
    val flingBehavior = PagerDefaults.flingBehavior(
        state = pager,
        snapPositionalThreshold = CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
    )
    val baseViewConfiguration = LocalViewConfiguration.current
    val maxExtraSlopPx = with(LocalDensity.current) {
        CLASSICAL_PAGER_SIDE_PAGE_MAX_EXTRA_SLOP.toPx()
    }
    // 评论区与队列页只有纵向列表；适当抬高其内部 touchSlop，让略带斜角的左右滑
    // 更容易由外层 HorizontalPager 先接管，同时不改变主播放页进度条的原生手感。
    val sidePageViewConfiguration = remember(baseViewConfiguration, maxExtraSlopPx) {
        val sidePageTouchSlop = resolveClassicalPagerSidePageTouchSlop(
            baseTouchSlopPx = baseViewConfiguration.touchSlop,
            maxExtraSlopPx = maxExtraSlopPx
        )
        ClassicalPagerSidePageViewConfiguration(
            delegate = baseViewConfiguration,
            touchSlop = sidePageTouchSlop
        )
    }
    val scope = rememberCoroutineScope()
    val returnToPlayer = remember(scope, pager) {
        {
            scope.launch { pager.animateScrollToPage(1) }
            Unit
        }
    }
    val currentPageProvider = remember(pager) { { pager.currentPage } }
    var warmSidePages by remember { mutableStateOf(false) }

    // The overlay can reopen before its exit animation disposes this composition.
    LaunchedEffect(visible) {
        if (visible) {
            warmSidePages = false
            pager.scrollToPage(
                if (MovDemoStub.enabled && MovDemoStub.pendingScreen.value == "comment") 0 else 1
            )
            // Defer side-page precomposition until the NowPlaying enter transition finishes.
            delay(SIDE_PAGE_WARMUP_DELAY_MS)
            warmSidePages = true
        } else {
            warmSidePages = false
        }
    }
    if (MovDemoStub.enabled) {
        val demoScreen by MovDemoStub.pendingScreen.collectAsStateWithLifecycle()
        val demoSeq by MovDemoStub.pendingScreenSeq.collectAsStateWithLifecycle()
        LaunchedEffect(visible, demoScreen, demoSeq) {
            if (!visible) return@LaunchedEffect
            when (demoScreen) {
                "comment" -> pager.scrollToPage(0)
                "player", "title" -> pager.scrollToPage(1)
            }
        }
    }
    BackHandler(enabled = visible && pager.currentPage != 1) { returnToPlayer() }
    HorizontalPager(
        state = pager,
        flingBehavior = flingBehavior,
        beyondViewportPageCount = if (warmSidePages) 1 else 0,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
        key = { it }
    ) { page ->
        when (page) {
            0 -> {
                val isActivePage by remember(visible, pager) {
                    derivedStateOf { visible && pager.settledPage == 0 }
                }
                val isNearPage by remember(visible, pager) {
                    derivedStateOf {
                        visible && (
                            pager.currentPage == 0 ||
                                pager.targetPage == 0 ||
                                pager.currentPageOffsetFraction < -0.001f
                            )
                    }
                }
                CompositionLocalProvider(LocalViewConfiguration provides sidePageViewConfiguration) {
                    source(isActivePage, isNearPage, returnToPlayer)
                }
            }
            1 -> player(currentPageProvider)
            2 -> {
                val isActivePage by remember(visible, pager) {
                    derivedStateOf { visible && pager.currentPage == 2 }
                }
                val isNearPage by remember(visible, pager) {
                    derivedStateOf {
                        visible && (
                            pager.currentPage == 2 ||
                                pager.targetPage == 2 ||
                                pager.currentPageOffsetFraction > 0.001f
                            )
                    }
                }
                CompositionLocalProvider(LocalViewConfiguration provides sidePageViewConfiguration) {
                    queue(isActivePage, isNearPage, returnToPlayer)
                }
            }
        }
    }
}

@Composable
internal fun ClassicalPlayerPagerDots(
    currentPageProvider: () -> Int,
    modifier: Modifier = Modifier
) {
    val currentPage = currentPageProvider()
    val accentPrimary = nowPlayingAccentPrimary()
    val hint = stringResource(R.string.classical_player_swipe_hint)
    Row(
        modifier = modifier.semantics { contentDescription = hint },
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        repeat(3) { page ->
            Box(
                Modifier.size(6.dp).background(
                    color = if (page == currentPage) accentPrimary
                    else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
            )
        }
    }
}
