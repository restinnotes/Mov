package moe.ouom.neriplayer.ui.screen

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.PlaybackTrendPoint

private fun PlaybackTrendPoint.value(mode: StatsSortMode): Long? = when (mode) {
    StatsSortMode.LISTEN_TIME -> listenMs
    StatsSortMode.PLAY_COUNT -> playCount
}

/** Same logical bin for drawing, touch, mouse hover and accessibility, including empty bins. */
internal fun trendBinAt(x: Float, width: Int, count: Int, rtl: Boolean): Int? {
    if (!x.isFinite() || width <= 0 || count <= 0 || x < 0f || x > width) return null
    val physical = (x / width * count).toInt().coerceIn(0, count - 1)
    return if (rtl) count - 1 - physical else physical
}

@Composable
internal fun ListeningTrend(
    points: List<PlaybackTrendPoint>,
    byMonth: Boolean,
    period: PlaybackStatsPeriod,
    mode: StatsSortMode
) {
    if (points.isEmpty()) return
    val hourly = period == PlaybackStatsPeriod.DAY
    val locale = LocalConfiguration.current.locales[0]
    val dates = remember(locale, byMonth) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (byMonth) "yMMM" else "yMMMd"), locale)
    }
    val ticks = remember(locale, byMonth) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (byMonth) "MMM" else "Md"), locale)
    }
    val secondsFormatter = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3; isGroupingUsed = false }
    }
    val labels = points.map { point ->
        val v = point.value(mode)
        val text = when {
            v == null -> stringResource(R.string.stats_trend_no_record)
            mode == StatsSortMode.PLAY_COUNT ->
                pluralStringResource(R.plurals.stats_play_count_value, v.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), v)
            hourly -> exactHourDuration(v, secondsFormatter)
            else -> statsListenDuration(v)
        }
        val binLabel = point.clockHour?.let { hour ->
            stringResource(R.string.stats_trend_hour_range, hour, hour + 1)
        } ?: dates.format(point.date)
        stringResource(R.string.stats_trend_readout, binLabel, text)
    }
    val firstBin = points.first().date
    val count = points.size
    // A new 15-second sample changes values, not the location being inspected.
    var selected by remember(firstBin, count, period, mode) { mutableStateOf<Int?>(null) }
    val maximum = points.maxOf { it.value(mode) ?: 0L }
    val msPerUnit = if (mode == StatsSortMode.LISTEN_TIME) 60_000L else 1L
    val ceiling = (maximum / msPerUnit + if (maximum % msPerUnit != 0L) 1 else 0).coerceAtLeast(1L)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                selected?.let { labels[it] } ?: stringResource(when {
                    hourly -> R.string.stats_trend_hour
                    byMonth -> R.string.stats_mov_trend_month
                    else -> R.string.stats_mov_trend_day
                }),
                Modifier.weight(1f).testTag("stats-trend-readout"),
                style = if (selected == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(if (mode == StatsSortMode.LISTEN_TIME) R.string.stats_mov_trend_unit else R.string.stats_trend_plays_unit),
                style = MaterialTheme.typography.labelSmall,
                color = secondary
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.height(94.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(ceiling.toString(), style = MaterialTheme.typography.labelSmall, color = secondary)
                Text("0", style = MaterialTheme.typography.labelSmall, color = secondary)
            }
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(94.dp)
                        .testTag("stats-listening-trend")
                        .drawBehind {
                            for (line in 0..2) {
                                val y = size.height * line / 2
                                drawLine(grid, Offset(0f, y), Offset(size.width, y))
                            }
                        }
                        .pointerInput(firstBin, count, period, mode, rtl) {
                            awaitPointerEventScope {
                                var downPos: Offset? = null
                                var lockedHorizontal = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull()
                                    when (event.type) {
                                        PointerEventType.Release, PointerEventType.Exit -> {
                                            selected = null
                                            downPos = null
                                            lockedHorizontal = false
                                        }
                                        PointerEventType.Press -> {
                                            downPos = change?.position
                                            lockedHorizontal = false
                                            selected = if (change != null && change.position.y in 0f..size.height.toFloat()) {
                                                trendBinAt(change.position.x, size.width, count, rtl)
                                            } else null
                                        }
                                        PointerEventType.Enter -> {
                                            selected = if (change != null && change.position.y in 0f..size.height.toFloat()) {
                                                trendBinAt(change.position.x, size.width, count, rtl)
                                            } else null
                                        }
                                        PointerEventType.Move -> {
                                            if (change == null) {
                                                selected = null
                                            } else if (change.type == PointerType.Touch) {
                                                if (!change.pressed) {
                                                    selected = null
                                                    downPos = null
                                                    lockedHorizontal = false
                                                } else {
                                                    val start = downPos
                                                    if (!lockedHorizontal && start != null) {
                                                        val dx = abs(change.position.x - start.x)
                                                        val dy = abs(change.position.y - start.y)
                                                        if (dx > 6f && dx >= dy) lockedHorizontal = true
                                                    }
                                                    if (lockedHorizontal) {
                                                        change.consume()
                                                        val clampedX = change.position.x.coerceIn(0f, size.width.toFloat())
                                                        selected = trendBinAt(clampedX, size.width, count, rtl)
                                                    } else if (change.position.y in 0f..size.height.toFloat()) {
                                                        selected = trendBinAt(change.position.x, size.width, count, rtl)
                                                    } else {
                                                        selected = null
                                                    }
                                                }
                                            } else {
                                                selected = if (change.position.y in 0f..size.height.toFloat()) {
                                                    trendBinAt(change.position.x, size.width, count, rtl)
                                                } else null
                                            }
                                        }
                                        else -> {
                                            if (event.changes.none { it.pressed }) {
                                                selected = null
                                                downPos = null
                                                lockedHorizontal = false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    points.forEachIndexed { i, point ->
                        val value = point.value(mode) ?: 0L
                        val fraction = (value / (ceiling.toDouble() * msPerUnit)).toFloat().coerceIn(0f, 1f)
                        val label = labels[i]
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .then(if (selected == i) Modifier.background(primary.copy(alpha = 0.10f)) else Modifier)
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            if (value > 0L) {
                                Spacer(
                                    Modifier
                                        .fillMaxWidth(0.55f)
                                        .heightIn(min = 1.dp)
                                        .fillMaxHeight(fraction)
                                        .background(primary.copy(alpha = if (selected == i || i == points.lastIndex) 1f else 0.62f))
                                )
                            }
                        }
                    }
                }
                if (hourly) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val step = if (maxWidth >= 240.dp * LocalDensity.current.fontScale) 6 else 12
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            for (hour in 0..24 step step) {
                                Text(stringResource(R.string.stats_trend_hour_tick, hour), maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall, color = secondary)
                            }
                        }
                    }
                } else {
                    val shortTicks = if (points.size <= 7) points else listOf(points.first(), points[points.size / 2], points.last())
                    Row(Modifier.fillMaxWidth()) {
                        shortTicks.forEachIndexed { i, point ->
                            val alignment = when {
                                points.size <= 7 -> Alignment.Center
                                i == 0 -> Alignment.CenterStart
                                i == shortTicks.lastIndex -> Alignment.CenterEnd
                                else -> Alignment.Center
                            }
                            Box(Modifier.weight(1f), contentAlignment = alignment) {
                                Text(
                                    ticks.format(point.date),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondary
                                )
                            }
                        }
                    }
                }
            }
        }
        if (period == PlaybackStatsPeriod.ALL) {
            Text(stringResource(R.string.stats_mov_recorded_dates_only), style = MaterialTheme.typography.bodySmall, color = secondary)
        }
    }
}

/** Keep the overview compact; inspection of an individual recorded hour retains milliseconds. */
@Composable
private fun exactHourDuration(ms: Long, formatter: NumberFormat): String {
    val seconds = formatter.format(ms % 60_000L / 1000.0)
    val minutes = ms / 60_000L
    return when {
        minutes >= 60 -> stringResource(R.string.stats_exact_hours, minutes / 60, minutes % 60, seconds)
        minutes > 0 -> stringResource(R.string.stats_exact_minutes, minutes, seconds)
        else -> stringResource(R.string.stats_exact_seconds, seconds)
    }
}
