package moe.ouom.neriplayer.ui.component.common

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import moe.ouom.neriplayer.ui.screen.classical.CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD

/**
 * 可折叠头部 + 固定标签栏 + 跟手横向分页容器。
 *
 * 头部通过嵌套滚动平滑收起/展开，标签栏停留在顶部，分页区使用固定高度
 * （容器高度减去标签栏高度）避免滚动过程中每一帧触发内层列表重新测量。
 */
@Composable
internal fun CollapsibleHeaderTabPager(
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    userScrollEnabled: Boolean = true,
    beyondViewportPageCount: Int = PagerDefaults.BeyondViewportPageCount,
    header: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    pageContent: @Composable (page: Int) -> Unit
) {
    val headerHeightHolder = remember { IntArray(1) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }

    fun consumeHeaderDelta(deltaY: Float): Float {
        val maxScroll = headerHeightHolder[0]
        if (maxScroll <= 0 || deltaY == 0f) return 0f
        val newOffset = (headerOffsetPx + deltaY).coerceIn(-maxScroll.toFloat(), 0f)
        val consumed = newOffset - headerOffsetPx
        headerOffsetPx = newOffset
        return consumed
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || headerHeightHolder[0] <= 0) return Offset.Zero
                val consumed = consumeHeaderDelta(available.y)
                return if (consumed != 0f) Offset(0f, consumed) else Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (available.y <= 0f || headerHeightHolder[0] <= 0) return Offset.Zero
                val used = consumeHeaderDelta(available.y)
                return if (used != 0f) Offset(0f, used) else Offset.Zero
            }
        }
    }

    val headerScrollableState = rememberScrollableState { delta ->
        consumeHeaderDelta(delta)
    }

    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapPositionalThreshold = CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
    )

    Layout(
        modifier = modifier
            .clipToBounds()
            .nestedScroll(nestedScrollConnection),
        content = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollable(
                        state = headerScrollableState,
                        orientation = Orientation.Vertical
                    )
            ) {
                header()
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                tabs()
            }
            HorizontalPager(
                state = pagerState,
                flingBehavior = flingBehavior,
                userScrollEnabled = userScrollEnabled,
                beyondViewportPageCount = beyondViewportPageCount,
                modifier = Modifier.fillMaxWidth()
            ) { page ->
                pageContent(page)
            }
        }
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val headerConstraints = looseConstraints.copy(maxHeight = Constraints.Infinity)
        val headerPlaceable = measurables[0].measure(headerConstraints)
        val tabsPlaceable = measurables[1].measure(looseConstraints)

        val measuredHeaderHeight = headerPlaceable.height
        headerHeightHolder[0] = measuredHeaderHeight

        val pagerHeight = if (constraints.hasBoundedHeight) {
            (constraints.maxHeight - tabsPlaceable.height).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val pagerConstraints = if (pagerHeight == Constraints.Infinity) {
            looseConstraints
        } else {
            constraints.copy(minHeight = pagerHeight, maxHeight = pagerHeight)
        }
        val pagerPlaceable = measurables[2].measure(pagerConstraints)

        val layoutWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            maxOf(headerPlaceable.width, tabsPlaceable.width, pagerPlaceable.width)
        }
        val layoutHeight = if (constraints.hasBoundedHeight) {
            constraints.maxHeight
        } else {
            headerPlaceable.height + tabsPlaceable.height + pagerPlaceable.height
        }

        layout(layoutWidth, layoutHeight) {
            val offsetY = headerOffsetPx.roundToInt().coerceIn(-measuredHeaderHeight, 0)
            headerPlaceable.placeRelative(0, offsetY)
            val tabsY = measuredHeaderHeight + offsetY
            tabsPlaceable.placeRelative(0, tabsY)
            pagerPlaceable.placeRelative(0, tabsY + tabsPlaceable.height)
        }
    }
}
