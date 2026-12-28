package moe.ouom.neriplayer.data.stats

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Sparse, local-only breakdown of one track/day; absent detail is not zero. */
data class PlaybackClockHour(val hour: Int, val listenMs: Long, val playCount: Int)

internal data class PlaybackClockDelta(
    val dayStartAt: Long,
    val hour: Int?,
    val playedAt: Long,
    val listenMs: Long,
    val playCount: Int
)

/**
 * The tracker flushes a measured active segment on pause, song change and periodic ticks.
 * Distribute [endAt - listenMs, endAt) by civil hour. A play is a separate event credited
 * at endAt (even exactly at midnight); splitting a duration never creates a second play.
 */
internal fun playbackClockDeltas(
    endAt: Long,
    listenMs: Long,
    playCount: Int,
    zone: ZoneId,
    clockContinuous: Boolean = true
): List<PlaybackClockDelta> {
    val parts = mutableListOf<PlaybackClockDelta>()
    fun add(at: Long, ms: Long, plays: Int, hourKnown: Boolean = true) {
        val clock = Instant.ofEpochMilli(at).atZone(zone)
        val day = clock.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val hour = clock.hour.takeIf { hourKnown }
        val last = parts.lastOrNull()
        if (last != null && last.dayStartAt == day && last.hour == hour) {
            parts[parts.lastIndex] = last.copy(playedAt = at, listenMs = last.listenMs + ms,
                playCount = last.playCount + plays)
        } else {
            parts += PlaybackClockDelta(day, hour, at, ms, plays)
        }
    }
    if (!clockContinuous) {
        // A wall-clock or zone change between samples leaves the duration unplaceable.
        // Keep the measured time in the day total and only timestamp the actual count event.
        if (listenMs > 0L) add(endAt, listenMs, 0, hourKnown = false)
        if (playCount > 0) add(endAt, 0L, playCount)
        return parts
    }
    var cursor = endAt - listenMs
    while (cursor < endAt) {
        val instant = Instant.ofEpochMilli(cursor)
        val local = instant.atZone(zone)
        val nextHour = local.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
            .toInstant(local.offset).toEpochMilli()
        // An offset change can jump across an hour, or even land on a half-hour.
        val nextTransition = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: Long.MAX_VALUE
        val until = minOf(endAt, nextHour, nextTransition)
        add(until - 1, until - cursor, 0)
        cursor = until
    }
    if (playCount > 0) add(endAt, 0L, playCount)
    return parts
}

internal fun List<PlaybackClockHour>?.withClockDelta(hour: Int, ms: Long, count: Int): List<PlaybackClockHour> {
    val current = orEmpty()
    val previous = current.firstOrNull { it.hour == hour }
    val next = PlaybackClockHour(hour, (previous?.listenMs ?: 0L) + ms, (previous?.playCount ?: 0) + count)
    return if (previous == null) current + next else current.map { if (it.hour == hour) next else it }
}
