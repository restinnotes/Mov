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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SIDE_PAGE_WARMUP_DELAY_MS = 320L

@Composable
internal fun ClassicalPlaybackPager(
    visible: Boolean,
    source: @Composable (isActivePage: Boolean, returnToPlayer: () -> Unit) -> Unit,
    queue: @Composable (isActivePage: Boolean, returnToPlayer: () -> Unit) -> Unit,
    player: @Composable (currentPage: Int) -> Unit
) {
    val pager = rememberPagerState(initialPage = 1, pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val returnToPlayer = remember(scope, pager) {
        {
            scope.launch { pager.animateScrollToPage(1) }
            Unit
        }
    }
    var warmSidePages by remember { mutableStateOf(false) }

    // The overlay can reopen before its exit animation disposes this composition.
    LaunchedEffect(visible) {
        if (visible) {
            warmSidePages = false
            pager.scrollToPage(1)
            // Defer side-page precomposition until the NowPlaying enter transition finishes.
            delay(SIDE_PAGE_WARMUP_DELAY_MS)
            warmSidePages = true
        } else {
            warmSidePages = false
        }
    }
    BackHandler(enabled = visible && pager.currentPage != 1) { returnToPlayer() }
    HorizontalPager(
        state = pager,
        beyondViewportPageCount = if (warmSidePages) 1 else 0,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
        key = { it }
    ) { page ->
        val isActivePage by remember(page, visible) {
            derivedStateOf {
                // Keep the source visit active during a partial drag that settles back to it.
                // Reset its viewport only once the user has actually left that page.
                val activePage = if (page == 0) pager.settledPage else pager.currentPage
                visible && activePage == page
            }
        }
        when (page) {
            0 -> source(isActivePage, returnToPlayer)
            1 -> player(pager.currentPage)
            2 -> queue(isActivePage, returnToPlayer)
        }
    }
}

@Composable
internal fun ClassicalPlayerPagerDots(currentPage: Int, modifier: Modifier = Modifier) {
    val hint = stringResource(R.string.classical_player_swipe_hint)
    Row(
        modifier = modifier.semantics { contentDescription = hint },
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        repeat(3) { page ->
            Box(
                Modifier.size(6.dp).background(
                    color = if (page == currentPage) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
            )
        }
    }
}
