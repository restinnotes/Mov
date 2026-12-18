package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.stats.PlaybackStatsPanel
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.PlaybackTrendPoint
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.ui.component.classical.MovItemTitle
import moe.ouom.neriplayer.ui.component.classical.MovSectionTitle
import moe.ouom.neriplayer.ui.component.classical.MovSquareCover

// Also used by the existing traffic management settings. Leave that selector unchanged.
@Composable
internal fun StatsPeriodSelector(
    selectedPeriod: PlaybackStatsPeriod,
    onPeriodSelected: (PlaybackStatsPeriod) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PlaybackStatsPeriod.entries.forEach { period ->
            FilterChip(
                selected = selectedPeriod == period,
                onClick = { onPeriodSelected(period) },
                label = { Text(stringResource(period.labelResId())) }
            )
        }
    }
}

@Composable
internal fun MovStatsPeriodTabs(selected: PlaybackStatsPeriod, onSelect: (PlaybackStatsPeriod) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaybackStatsPeriod.entries.forEach { period ->
            val active = period == selected
            val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                Modifier.widthIn(min = 58.dp).heightIn(min = 48.dp)
                    .testTag("stats-period-${period.name}")
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(period) }),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(period.movLabelResId()), Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = color)
                Spacer(Modifier.height(5.dp))
                Spacer(Modifier.width(22.dp).height(2.dp).then(if (active) Modifier.background(color) else Modifier))
            }
        }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MovStatsOverview(panel: PlaybackStatsPanel) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale) }
    val totalMs = remember(panel.tracks) { panel.tracks.sumOf { it.totalListenMs.coerceAtLeast(0L) } }
    val plays = remember(panel.tracks) { panel.tracks.sumOf { it.playCount.toLong().coerceAtLeast(0L) } }
    val summaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.stats_mov_duration), style = MaterialTheme.typography.bodyMedium, color = summaryColor)
            val start = panel.displayStart
            val end = panel.displayEnd
            if (start != null && end != null) {
                Text(
                    if (start == end) formatter.format(start) else
                        stringResource(R.string.stats_mov_date_range, formatter.format(start), formatter.format(end)),
                    style = MaterialTheme.typography.bodySmall, color = summaryColor
                )
            }
        }
        Text(movListenDuration(totalMs), style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("stats-listening-total"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.stats_mov_effective_plays, plays),
                style = MaterialTheme.typography.bodyMedium, color = summaryColor)
            Text(stringResource(R.string.stats_mov_track_total, panel.tracks.size),
                style = MaterialTheme.typography.bodyMedium, color = summaryColor)
        }
    }
    HorizontalDivider()
}

@Composable
internal fun MovListeningTrend(points: List<PlaybackTrendPoint>, byMonth: Boolean, period: PlaybackStatsPeriod) {
    if (points.isEmpty()) return
    val locale = LocalConfiguration.current.locales[0]
    val dateLabel = remember(locale, byMonth) {
        DateTimeFormatter.ofPattern(if (byMonth) "MMM" else "M/d", locale)
    }
    val maxMs = points.maxOf { it.listenMs ?: 0L }
    val topMinutes = (maxMs / 60_000L + if (maxMs % 60_000L != 0L) 1L else 0L).coerceAtLeast(1L)
    val barColor = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val summary = points.mapNotNull { point ->
        point.listenMs?.takeIf { it > 0L }?.let { "${dateLabel.format(point.date)}: ${movListenDuration(it)}" }
    }.joinToString("; ")
    val shortTicks = if (points.size <= 7) points else listOf(points.first(), points[points.size / 2], points.last())
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MovSectionTitle(stringResource(
                if (byMonth) R.string.stats_mov_trend_month else R.string.stats_mov_trend_day
            ), Modifier.weight(1f))
            Text(stringResource(R.string.stats_mov_trend_unit),
                style = MaterialTheme.typography.bodySmall, color = secondary)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.height(94.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(topMinutes.toString(), style = MaterialTheme.typography.labelMedium, color = secondary)
                Text("0", style = MaterialTheme.typography.labelMedium, color = secondary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(Modifier.fillMaxWidth().height(94.dp).testTag("stats-listening-trend")
                    .semantics { contentDescription = summary }) {
                    val slotWidth = size.width / points.size
                    val barWidth = slotWidth * 0.55f
                    drawLine(gridColor, Offset.Zero, Offset(size.width, 0f))
                    drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f))
                    drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height))
                    points.forEachIndexed { index, point ->
                        val value = point.listenMs ?: return@forEachIndexed
                        if (value <= 0L) return@forEachIndexed
                        val fraction = (value / (topMinutes * 60_000.0)).toFloat().coerceIn(0f, 1f)
                        val bars = (size.height * fraction).coerceAtLeast(1f)
                        drawRect(
                            color = barColor.copy(alpha = if (index == points.lastIndex) 1f else 0.62f),
                            topLeft = Offset((index + 0.5f) * slotWidth - barWidth / 2, size.height - bars),
                            size = Size(barWidth, bars)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    shortTicks.forEachIndexed { index, point ->
                        val alignment = when {
                            points.size <= 7 -> Alignment.Center
                            index == 0 -> Alignment.CenterStart
                            index == shortTicks.lastIndex -> Alignment.CenterEnd
                            else -> Alignment.Center
                        }
                        Box(Modifier.weight(1f), contentAlignment = alignment) {
                            Text(dateLabel.format(point.date), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium, color = secondary)
                        }
                    }
                }
            }
        }
        if (period == PlaybackStatsPeriod.ALL) {
            Text(stringResource(R.string.stats_mov_recorded_dates_only), style = MaterialTheme.typography.bodySmall,
                color = secondary)
        }
    }
}

@Composable
internal fun StatTrackRow(
    rank: Int? = null,
    stat: TrackStat,
    offlineMode: Boolean = false,
    onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp)
        .padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) {
            Text(rank.toString(), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MovSquareCover(stat.customCoverUrl ?: stat.coverUrl, offlineMode, Modifier.size(42.dp), sizePx = 136)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            MovItemTitle(stat.customName ?: stat.name, maxLines = 2)
            val artist = stat.customArtist ?: stat.artist
            if (artist.isNotBlank()) {
                Text(artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(movListenDuration(stat.totalListenMs), style = MaterialTheme.typography.bodySmall)
            Text(pluralStringResource(R.plurals.stats_play_count_value, stat.playCount, stat.playCount),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

private fun PlaybackStatsPeriod.labelResId(): Int = when (this) {
    PlaybackStatsPeriod.DAY -> R.string.stats_period_day
    PlaybackStatsPeriod.WEEK -> R.string.stats_period_week
    PlaybackStatsPeriod.MONTH -> R.string.stats_period_month
    PlaybackStatsPeriod.YEAR -> R.string.stats_period_year
    PlaybackStatsPeriod.ALL -> R.string.stats_period_all
}

private fun PlaybackStatsPeriod.movLabelResId(): Int = when (this) {
    PlaybackStatsPeriod.DAY -> R.string.stats_mov_today
    PlaybackStatsPeriod.WEEK -> R.string.stats_mov_recent_week
    PlaybackStatsPeriod.MONTH -> R.string.stats_mov_recent_month
    PlaybackStatsPeriod.YEAR -> R.string.stats_mov_recent_year
    PlaybackStatsPeriod.ALL -> R.string.stats_mov_all
}

@Composable
private fun movListenDuration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    val hours = seconds / 3600L
    val mins = seconds / 60L % 60L
    return when {
        hours > 0L -> stringResource(R.string.stats_mov_hours_minutes, hours, mins)
        mins > 0L -> stringResource(R.string.stats_mov_minutes, mins)
        else -> stringResource(R.string.stats_mov_seconds, seconds)
    }
}
