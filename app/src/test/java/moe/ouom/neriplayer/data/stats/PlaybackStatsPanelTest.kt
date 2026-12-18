package moe.ouom.neriplayer.data.stats

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStatsPanelTest {
    private val today = LocalDate.of(2026, 12, 18)
    private fun dayStart(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val now = dayStart(today) + 6 * 60 * 60 * 1000L

    @Test
    fun `week reads only recorded in-range minutes and keeps missing days unknown`() {
        val inRange = bucket(today.minusDays(3), 180_000L, 2)
        val earlier = bucket(today.minusDays(7), 7_200_000L, 80)
        val inFuture = bucket(today.plusDays(1), 45_000L, 1)
        val panel = playbackStatsPanel(emptyList(), listOf(inRange, earlier, inFuture), PlaybackStatsPeriod.WEEK, now)
        assertEquals(180_000L, panel.tracks.single().totalListenMs)
        assertEquals(2, panel.tracks.single().playCount)
        assertEquals(today.minusDays(6), panel.displayStart)
        assertEquals(today, panel.displayEnd)
        assertEquals(7, panel.trend.size)
        assertNull(panel.trend.first().listenMs)
        assertEquals(180_000L, panel.trend.single { it.date == today.minusDays(3) }.listenMs)
        assertNull(panel.trend.last().listenMs)
    }

    @Test
    fun `undated lifetime totals are never copied as a selected period or a chart`() {
        val actual = listOf(bucket(today, 180_000L, 2))
        val stats = aggregatePlaybackStatBucketsForPeriod(actual, PlaybackStatsPeriod.ALL, now)
        val week = playbackStatsPanel(stats, emptyList(), PlaybackStatsPeriod.WEEK, now)
        assertTrue(week.missingPeriodBreakdown)
        assertTrue(week.tracks.isEmpty())
        assertTrue(week.trend.isEmpty())
        val all = playbackStatsPanel(stats, emptyList(), PlaybackStatsPeriod.ALL, now)
        assertEquals(stats, all.tracks)
        assertTrue(all.trend.isEmpty())
        assertNull(all.displayStart)
    }

    @Test
    fun `annual chart bins calendar months after cutting the exact selected dates`() {
        val start = today.minusDays(364)
        val before = bucket(start.minusDays(1), 500_000L, 15)
        val first = bucket(start, 50_000L, 1)
        val firstMonthToday = bucket(today.withDayOfMonth(1), 40_000L, 1)
        val current = bucket(today, 90_000L, 1)
        val panel = playbackStatsPanel(
            emptyList(), listOf(before, first, firstMonthToday, current), PlaybackStatsPeriod.YEAR, now
        )
        assertTrue(panel.trendByMonth)
        assertEquals(180_000L, panel.tracks.single().totalListenMs)
        assertEquals(start.withDayOfMonth(1), panel.trend.first().date)
        assertEquals(50_000L, panel.trend.first().listenMs)
        assertEquals(130_000L, panel.trend.last().listenMs)
    }


    @Test
    fun `counts use the same recorded date and month bins as duration including measured zero`() {
        val yesterday = today.minusDays(1)
        val facts = listOf(bucket(today, 62_345L, 2), bucket(today, 5_000L, 1).copy(identityKey = "track-2"),
            bucket(yesterday, 12_000L, 0))
        val week = playbackStatsPanel(emptyList(), facts, PlaybackStatsPeriod.WEEK, now)
        assertEquals(67_345L, week.trend.last().listenMs)
        assertEquals(3L, week.trend.last().playCount)
        assertEquals(0L, week.trend[5].playCount)
        assertNull(week.trend[4].playCount)
        val year = playbackStatsPanel(emptyList(), facts, PlaybackStatsPeriod.YEAR, now)
        assertEquals(3L, year.trend.last().playCount)
        assertEquals(79_345L, year.trend.last().listenMs)
    }

    @Test
    fun `plays without a duration still have a real count bar and are never read from lifetime totals`() {
        val onlyPlays = bucket(today, 0L, 3)
        val all = aggregatePlaybackStatBucketsForPeriod(listOf(bucket(today, 0L, 999)), PlaybackStatsPeriod.ALL, now)
        val year = playbackStatsPanel(all, listOf(onlyPlays), PlaybackStatsPeriod.YEAR, now)
        assertEquals(3L, year.trend.last().playCount)
        assertEquals(0L, year.trend.last().listenMs)
        assertNull(year.trend.first().playCount)
        assertEquals(3, year.tracks.single().playCount)
    }

    private fun bucket(date: LocalDate, ms: Long, count: Int): PlaybackStatBucket = PlaybackStatBucket(
        dayStartAt = dayStart(date),
        id = 1L,
        name = "Finale",
        artist = "Pianist",
        album = "Album",
        coverUrl = null,
        durationMs = 900_000L,
        totalListenMs = ms,
        playCount = count,
        lastPlayedAt = dayStart(date) + 3_600_000L,
        firstPlayedAt = dayStart(date) + 3_600_000L,
        mediaUri = null,
        localFilePath = null,
        localFileName = null,
        customName = null,
        customArtist = null,
        customCoverUrl = null,
        identityKey = "track-1"
    )
}
