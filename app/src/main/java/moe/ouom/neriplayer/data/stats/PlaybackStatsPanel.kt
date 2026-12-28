package moe.ouom.neriplayer.data.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class PlaybackTrendPoint(
    val date: LocalDate,
    // Null means there is no record for this bar; it is not a fabricated zero.
    val listenMs: Long?,
    val playCount: Long?,
    val clockHour: Int? = null
)

internal data class PlaybackStatsPanel(
    val tracks: List<TrackStat>,
    val hasAnyStats: Boolean,
    val missingPeriodBreakdown: Boolean,
    val displayStart: LocalDate?,
    val displayEnd: LocalDate?,
    val trend: List<PlaybackTrendPoint>,
    val trendByMonth: Boolean,
    val missingClockHours: Boolean
)

/** Ranged stats use daily facts; never estimate a week from an undated lifetime total. */
internal fun playbackStatsPanel(
    stats: List<TrackStat>,
    buckets: List<PlaybackStatBucket>,
    period: PlaybackStatsPeriod,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault()
): PlaybackStatsPanel {
    fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val range = period.resolvePlaybackStatsTimeRange(nowMillis, zone)
    val today = date(nowMillis)
    val ranged = period != PlaybackStatsPeriod.ALL
    val selectedBuckets = buckets.filter { bucket ->
        bucket.dayStartAt > 0L && date(bucket.dayStartAt) <= today &&
            (range.startInclusive == null || bucket.dayStartAt >= range.startInclusive) &&
            bucket.dayStartAt < range.endExclusive
    }
    val displayStart = range.startInclusive?.let(::date)
    val byMonth = period == PlaybackStatsPeriod.YEAR || period == PlaybackStatsPeriod.ALL
    fun bin(day: LocalDate) = if (byMonth) day.withDayOfMonth(1) else day
    val hourly = period == PlaybackStatsPeriod.DAY
    val trend = if (hourly) {
        val known = selectedBuckets.flatMap { it.clockHours.orEmpty() }.groupBy { it.hour }
        if (known.isEmpty()) emptyList() else (0..23).map { hour ->
            val entries = known[hour]
            PlaybackTrendPoint(today, entries?.sumOf { it.listenMs }, entries?.sumOf { it.playCount.toLong() }, hour)
        }
    } else {
        val recordedBins = selectedBuckets.groupBy { bin(date(it.dayStartAt)) }.mapValues { (day, entries) ->
            PlaybackTrendPoint(day,
                listenMs = entries.sumOf { it.totalListenMs.coerceAtLeast(0L) },
                playCount = entries.sumOf { it.playCount.coerceAtLeast(0).toLong() })
        }
        val availableStart = selectedBuckets.minOfOrNull { date(it.dayStartAt) }
        val trendStart = if (byMonth && !ranged) {
            // All totals include older imported history; the chart only shows retained daily detail.
            availableStart?.let { maxOf(it, today.minusDays(400)) }
        } else displayStart
        if (trendStart != null && recordedBins.isNotEmpty()) {
            generateSequence(bin(trendStart)) { if (byMonth) it.plusMonths(1) else it.plusDays(1) }
                .takeWhile { it <= bin(today) }
                .map { recordedBins[it] ?: PlaybackTrendPoint(it, listenMs = null, playCount = null) }.toList()
        } else emptyList()
    }
    val exact = if (!ranged && stats.isNotEmpty()) stats else aggregatePlaybackStatBuckets(selectedBuckets, range)
    return PlaybackStatsPanel(
        tracks = exact,
        hasAnyStats = stats.isNotEmpty() || buckets.isNotEmpty(),
        missingPeriodBreakdown = ranged && stats.isNotEmpty() && buckets.isEmpty(),
        displayStart = displayStart,
        displayEnd = if (ranged) today else null,
        trend = trend,
        trendByMonth = byMonth,
        missingClockHours = hourly && selectedBuckets.any { bucket ->
            val hours = bucket.clockHours.orEmpty()
            hours.isEmpty() || hours.sumOf { it.listenMs } < bucket.totalListenMs ||
                hours.sumOf { it.playCount.toLong() } < bucket.playCount
        }
    )
}
