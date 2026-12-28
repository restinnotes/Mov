package moe.ouom.neriplayer.data.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import moe.ouom.neriplayer.data.sync.model.SyncPlaybackStatBucket
import org.junit.Assert.*
import org.junit.Test

class PlaybackStatsHoursTest {
    private val zone = ZoneId.of("Asia/Kathmandu") // UTC+05:45, not an epoch-hour boundary.
    private val date = LocalDate.of(2026, 12, 18)
    private fun at(hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun parts(end: Long, ms: Long, plays: Int = 1) = playbackClockDeltas(end, ms, plays, zone)
    private val track = TrackStat(
        id = 1, name = "Finale", artist = "Pianist", album = "Album", coverUrl = null,
        durationMs = 120_000, totalListenMs = 0, playCount = 0, firstPlayedAt = 0, lastPlayedAt = 0,
        mediaUri = null, localFilePath = null, localFileName = null,
        customName = null, customArtist = null, customCoverUrl = null, identityKey = "track-1"
    )

    private fun facts(vararg deltas: PlaybackClockDelta): List<PlaybackStatBucket> =
        deltas.fold(emptyList()) { list, p ->
            recordPlaybackStatBucket(list, track, p.listenMs, p.playCount, p.playedAt, p.dayStartAt, p.hour)
        }

    private fun day(buckets: List<PlaybackStatBucket>) =
        playbackStatsPanel(emptyList(), buckets, PlaybackStatsPeriod.DAY, at(23), zone)

    @Test fun repeatedTrackGetsSeparateClockHoursAndEachMetricConservesItsDayTotal() {
        val records = facts(*(parts(at(8) + 10_345, 30_345) + parts(at(21, 15), 80_000, 0)).toTypedArray())
        assertEquals(1, records.size)
        val panel = day(records)
        assertEquals((0..23).toList(), panel.trend.map { it.clockHour })
        assertEquals(20_000L, panel.trend[7].listenMs)
        assertEquals(0L, panel.trend[7].playCount)
        assertEquals(10_345L, panel.trend[8].listenMs)
        assertEquals(1L, panel.trend[8].playCount)
        assertNull(panel.trend[12].listenMs)
        assertEquals(80_000L, panel.trend[21].listenMs)
        assertEquals(panel.tracks.single().totalListenMs, panel.trend.sumOf { it.listenMs ?: 0L })
        assertEquals(panel.tracks.single().playCount.toLong(), panel.trend.sumOf { it.playCount ?: 0L })
        assertFalse(panel.missingClockHours)
    }

    @Test fun midnightSplitsElapsedTimeAndCreditsTheCountExactlyOnceEvenAtTheBoundary() {
        val midnight = at(0)
        val bothDays = facts(*parts(midnight + 500, 1_500).toTypedArray())
        assertEquals(1_000L, bothDays.first().totalListenMs)
        val today = day(bothDays)
        assertEquals(500L, today.trend[0].listenMs)
        assertEquals(1L, today.trend[0].playCount)
        assertNull(today.trend[23].listenMs)
        val boundary = day(facts(*parts(midnight, 1_500).toTypedArray()))
        assertEquals(0L, boundary.trend[0].listenMs)
        assertEquals(1L, boundary.trend[0].playCount)
        assertEquals(0L, boundary.tracks.single().totalListenMs)
    }

    @Test fun dstSkipsSpringClockHourAndCombinesBothRealOccurrencesOfTheFallHour() {
        val ny = ZoneId.of("America/New_York")
        fun across(end: String, ms: Long) = playbackClockDeltas(Instant.parse(end).toEpochMilli(), ms, 1, ny)
        val gap = across("2026-03-08T07:00:05Z", 10_000)
        assertEquals(listOf(1, 3), gap.map { it.hour })
        assertEquals(listOf(5_000L, 5_000L), gap.map { it.listenMs })
        val fold = across("2026-11-01T06:00:05Z", 10_000)
        assertEquals(listOf(1), fold.map { it.hour })
        assertEquals(10_000L, fold.single().listenMs)
        assertEquals(1, fold.single().playCount)
        val dateWithMidnightGap = LocalDate.of(2024, 9, 8)
        val santiago = ZoneId.of("America/Santiago")
        val range = PlaybackStatsPeriod.DAY.resolvePlaybackStatsTimeRange(
            dateWithMidnightGap.atTime(12, 0).atZone(santiago).toInstant().toEpochMilli(), santiago
        )
        assertEquals(23 * 3_600_000L, range.endExclusive - range.startInclusive!!)
    }

    @Test fun halfHourDstTransitionDoesNotShiftSubsequentTopOfHour() {
        val zone = ZoneId.of("Australia/Lord_Howe")
        val end = Instant.parse("2026-10-03T16:01:00Z").toEpochMilli()
        // 01:59 -> 02:30 at the transition, then 03:00 half an hour later.
        val parts = playbackClockDeltas(end, 32 * 60_000L, 1, zone)
        assertEquals(listOf(1, 2, 3), parts.map { it.hour })
        assertEquals(listOf(60_000L, 30 * 60_000L, 60_000L), parts.map { it.listenMs })
    }

    @Test fun wallClockCorrectionKeepsDurationUnassignedButCountsTheObservedEvent() {
        val parts = playbackClockDeltas(at(14, 15), 30_000, 1, zone, clockContinuous = false)
        val panel = day(facts(*parts.toTypedArray()))
        assertEquals(30_000L, panel.tracks.single().totalListenMs)
        assertEquals(1, panel.tracks.single().playCount)
        assertEquals(0L, panel.trend.sumOf { it.listenMs ?: 0L })
        assertEquals(1L, panel.trend[14].playCount)
        assertTrue(panel.missingClockHours)
    }

    @Test fun neverFabricatesHoursForLegacyOrSyncedTotalsIncludingFirstAndLastInOneHour() {
        val known = facts(*parts(at(15, 20), 30_000).toTypedArray()).single()
        val legacy = known.copy(clockHours = null)
        val onlyLegacy = day(listOf(legacy))
        assertEquals(30_000L, onlyLegacy.tracks.single().totalListenMs)
        assertTrue(onlyLegacy.trend.isEmpty())
        assertTrue(onlyLegacy.missingClockHours)

        val remote = SyncPlaybackStatBucket(dayStartAt = at(0), identityKey = track.identityKey,
            totalListenMs = 90_000L, playCount = 2, firstPlayedAt = at(15), lastPlayedAt = at(17))
        val combined = mergeDailyBucket(known, remote)
        val mixed = day(listOf(combined))
        assertTrue(mixed.missingClockHours)
        assertEquals(90_000L, mixed.tracks.single().totalListenMs)
        assertEquals(30_000L, mixed.trend[15].listenMs)
        assertNull(mixed.trend[17].listenMs)
        assertNull(mergeDailyBucket(known, remote, newClearBarrier = at(12)).clockHours)
        assertTrue(day(emptyList()).trend.isEmpty())
    }
}
