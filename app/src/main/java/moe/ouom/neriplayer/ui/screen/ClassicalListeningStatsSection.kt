package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.ListeningRow
import moe.ouom.neriplayer.core.classical.listening.Unlabelled

private fun ListeningDimension.label() = when (this) {
    ListeningDimension.RECORDING -> R.string.classical_stat_recording
    ListeningDimension.COMPOSER -> R.string.classical_stat_composer
    ListeningDimension.PERFORMER -> R.string.classical_stat_performer
    ListeningDimension.WORK -> R.string.classical_stat_work
}

@Composable
internal fun ClassicalStatsDimensionSelector(selected: ListeningDimension, onSelect: (ListeningDimension) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ListeningDimension.entries.forEach { dim ->
            FilterChip(selected = selected == dim, onClick = { onSelect(dim) },
                modifier = Modifier.testTag("classical-stats-${dim.name}"),
                label = { Text(stringResource(dim.label())) })
        }
    }
}

private fun unknownLabel(dimension: ListeningDimension) = when (dimension) {
    ListeningDimension.COMPOSER -> R.string.classical_stat_unknown_composer
    ListeningDimension.PERFORMER -> R.string.classical_stat_unknown_performer
    ListeningDimension.WORK -> R.string.classical_stat_unknown_work
    ListeningDimension.RECORDING -> R.string.classical_stat_unknown_recording
}

internal fun LazyListScope.classicalStatRows(
    rows: List<ListeningRow>, dimension: ListeningDimension, metric: StatsSortMode,
    expandedKey: String?, offlineMode: Boolean, onExpand: (String?) -> Unit, onPlaySource: (String) -> Unit
) {
    fun LazyListScope.rowRange(list: List<ListeningRow>, offset: Int) {
        itemsIndexed(list, key = { _, r -> "classical:${dimension.name}:${r.key}" }) { i, row ->
            val index = offset + i
            val expanded = row.key == expandedKey
            val directPlay = dimension == ListeningDimension.RECORDING && row.sources.size == 1
            ListItem(
                modifier = Modifier.testTag("classical-row:${row.key}").clickable {
                    if (directPlay) onPlaySource(row.sources.single().key) else onExpand(if (expanded) null else row.key)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    val cover = if (dimension == ListeningDimension.RECORDING) {
                        row.sources.firstNotNullOfOrNull { it.coverUrl?.takeIf(String::isNotBlank) }
                    } else null
                    if (cover != null) {
                        StatRankAndCover(index + 1, cover, offlineMode)
                    } else Text((index + 1).toString(), style = MaterialTheme.typography.labelMedium)
                },
                headlineContent = {
                    Text(row.label ?: stringResource(when (row.unlabelled) {
                        Unlabelled.MULTIPLE_WORKS -> R.string.classical_stat_multiple
                        Unlabelled.NON_PERFORMANCE -> R.string.classical_stat_other
                        else -> unknownLabel(dimension)
                    }), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Column {
                        if (dimension == ListeningDimension.RECORDING) {
                            Text(when {
                                row.performers.isNotEmpty() -> row.performers.joinToString(" · ")
                                row.unlabelled == Unlabelled.NON_PERFORMANCE -> stringResource(R.string.classical_stat_other)
                                else -> stringResource(R.string.classical_stat_unknown_performer)
                            }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!directPlay) Text(stringResource(if (expanded) R.string.classical_stat_hide
                            else R.string.classical_stat_sources, row.sources.size), style = MaterialTheme.typography.labelSmall)
                    }
                },
                trailingContent = { Text(
                    if (metric == StatsSortMode.LISTEN_TIME) statsListenDuration(row.ms)
                    else stringResource(R.string.classical_stat_plays, row.plays),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                ) }
            )
        }
    }
    val expandedIndex = if (expandedKey == null) -1 else rows.indexOfFirst { it.key == expandedKey }
    if (expandedIndex < 0) {
        rowRange(rows, 0)
    } else {
        rowRange(rows.subList(0, expandedIndex + 1), 0)
        val row = rows[expandedIndex]
        if (dimension != ListeningDimension.RECORDING || row.sources.size > 1) {
            itemsIndexed(row.sources, key = { _, source -> "detail:${dimension.name}:${row.key.length}:${row.key}${source.key}" }) { _, source ->
                Text(source.title.ifBlank { stringResource(R.string.classical_stat_unknown_recording) },
                    modifier = Modifier.fillMaxWidth().clickable { onPlaySource(source.key) }.padding(start = 48.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
        }
        rowRange(rows.subList(expandedIndex + 1, rows.size), expandedIndex + 1)
    }
}
