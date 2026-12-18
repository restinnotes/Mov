package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode

/** Classical uses a single source selector. Link mode is a temporary tool, not a startup preference. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassicalSearchModeRow(
    defaultMode: ClassicalDefaultSearchMode,
    linkSelected: Boolean,
    onDefaultModeChange: (ClassicalDefaultSearchMode) -> Unit,
    onLinkClick: () -> Unit,
    youtubeAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FilterChip(
            selected = !linkSelected && defaultMode == ClassicalDefaultSearchMode.BILIBILI,
            onClick = { onDefaultModeChange(ClassicalDefaultSearchMode.BILIBILI) },
            label = { Text(stringResource(R.string.platform_bilibili)) },
        )
        FilterChip(
            selected = !linkSelected && defaultMode == ClassicalDefaultSearchMode.NETEASE,
            onClick = { onDefaultModeChange(ClassicalDefaultSearchMode.NETEASE) },
            label = { Text(stringResource(R.string.platform_netease_short)) },
        )
        FilterChip(
            selected = !linkSelected && defaultMode == ClassicalDefaultSearchMode.AGGREGATE,
            onClick = { onDefaultModeChange(ClassicalDefaultSearchMode.AGGREGATE) },
            label = { Text(stringResource(R.string.explore_classical_aggregate)) },
        )
        if (youtubeAvailable) {
            FilterChip(
                selected = !linkSelected && defaultMode == ClassicalDefaultSearchMode.YOUTUBE,
                onClick = { onDefaultModeChange(ClassicalDefaultSearchMode.YOUTUBE) },
                label = { Text(stringResource(R.string.explore_tab_youtube)) },
            )
        }
        FilterChip(
            selected = linkSelected,
            onClick = onLinkClick,
            label = { Text(stringResource(R.string.explore_tab_links)) }
        )
    }
}
