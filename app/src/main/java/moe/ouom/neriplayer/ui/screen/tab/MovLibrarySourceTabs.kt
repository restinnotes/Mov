package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.R

/** Source scopes only. The selected tab follows the pager (including swipes and restored state). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MovLibrarySourceTabs(
    tabs: List<LibraryTab>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val minTarget = 48.dp
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        val minTargetPx = with(LocalDensity.current) { minTarget.roundToPx() }
        val row = Modifier
            .widthIn(max = 64.dp * tabs.size)
            .fillMaxWidth()
            .clip(MovShapes.TabContainer)
        val container = MaterialTheme.colorScheme.surfaceContainer
        val buttons: @Composable () -> Unit = {
            tabs.forEachIndexed { index, tab ->
                key(tab) {
                    val label = stringResource(
                        when (tab) {
                            LibraryTab.LOCAL -> R.string.mov_library_local_playlists
                            LibraryTab.BILI -> R.string.mov_bili
                            else -> tab.labelResId
                        }
                    )
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                        tooltip = { PlainTooltip { Text(label) } },
                        state = rememberTooltipState()
                    ) {
                        Tab(
                            selected = index == selectedTabIndex,
                            onClick = { onTabSelected(index) },
                            modifier = Modifier.widthIn(min = minTarget).height(minTarget),
                            selectedContentColor = MaterialTheme.colorScheme.primary,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ) { LibrarySourceIcon(tab, label) }
                    }
                }
            }
        }
        // Fixed tabs keep both ends visible on a phone. Only scroll when all touch targets cannot fit.
        if (constraints.maxWidth >= minTargetPx * tabs.size) {
            PrimaryTabRow(selectedTabIndex, row, containerColor = container, divider = {}, tabs = buttons)
        } else {
            PrimaryScrollableTabRow(
                selectedTabIndex, row, containerColor = container, edgePadding = 0.dp,
                minTabWidth = minTarget, divider = {}, tabs = buttons
            )
        }
    }
}

@Composable
private fun LibrarySourceIcon(tab: LibraryTab, label: String) {
    when (tab) {
        LibraryTab.COLLECTION -> Icon(Icons.Outlined.GridView, label)
        LibraryTab.OFFLINE -> Icon(Icons.Outlined.FileDownload, label)
        // The small export of the actual launcher mov_mark_mask avoids a 1254px bitmap decode.
        LibraryTab.LOCAL -> Icon(
            painterResource(R.drawable.mov_library_mark), label, Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurface
        )
        LibraryTab.BILI -> Icon(
            painterResource(R.drawable.ic_bilibili), label, Modifier.size(28.dp), tint = Color.Unspecified
        )
        LibraryTab.YTMUSIC -> Icon(
            painterResource(R.drawable.ic_youtube), label, Modifier.size(24.dp), tint = Color.Unspecified
        )
        // The bundled NetEase disc is a white mask; tint it so it remains legible on light surfaces.
        LibraryTab.NETEASE, LibraryTab.NETEASEALBUM -> Icon(
            painterResource(R.drawable.ic_netease_cloud_music), label, Modifier.size(24.dp), tint = Color(0xFFDF2637)
        )
        LibraryTab.FAVORITE -> Icon(Icons.Outlined.Bookmarks, label)
        LibraryTab.QQMUSIC -> Icon(
            painterResource(R.drawable.ic_qq_music), label, Modifier.size(24.dp), tint = Color.Unspecified
        )
    }
}
