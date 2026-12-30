package moe.ouom.neriplayer.data.stats

import java.time.LocalDate
import java.time.ZoneId
import moe.ouom.neriplayer.core.classical.catalog.Composer
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.PerformanceCluster
import moe.ouom.neriplayer.core.classical.catalog.Performer
import moe.ouom.neriplayer.core.classical.catalog.PlayableSource
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.Work
import moe.ouom.neriplayer.data.sync.model.SyncPlaybackCounterShard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MovOpenStatsTest {
    @Test
    fun buildOpenStatsDays_filtersLocalDeviceAndStripsPrivateFields() {
        val zone = ZoneId.of("UTC")
        val day = LocalDate.of(2026, 12, 27)
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val now = dayStart + 12 * 3600_000L

        val bucketA = PlaybackStatBucket(
            dayStartAt = dayStart,
            identityKey = "kA",
            id = 1L,
            name = "Private Title",
            artist = "Private Uploader",
            album = "Bilibili|456|BV1xx411c7mD",
            albumId = 0L,
            coverUrl = null,
            durationMs = 300_000L,
            totalListenMs = 999_000L,
            playCount = 9,
            lastPlayedAt = now,
            firstPlayedAt = dayStart,
            mediaUri = null,
            localFilePath = "/secret/path.flac",
            localFileName = null,
            customName = null,
            customArtist = null,
            customCoverUrl = null,
        )
        val snapshot = PlaybackStatsSyncCounterSnapshot(
            dailyShardsByBucketKey = mapOf(
                PlaybackStatsSyncCounterSnapshot.dailyCounterKey(dayStart, "kA") to listOf(
                    SyncPlaybackCounterShard(
                        deviceId = "mine",
                        epochStartedAt = 1L,
                        totalListenMs = 180_000L,
                        playCount = 2,
                    ),
                    SyncPlaybackCounterShard(
                        deviceId = "other",
                        epochStartedAt = 1L,
                        totalListenMs = 600_000L,
                        playCount = 5,
                    ),
                )
            )
        )
        val rec = RecordingRecognition(
            kind = ContentKind.PERFORMANCE,
            source = PlayableSource("s1", "g1", "Private Title", "Part 1"),
            composer = Composer("wd:Q255", "Beethoven"),
            works = listOf(
                Work("oo:work-03f56b84116d7c127fb63640bf8c0376~2", "Sym 9", "wd:Q255"),
                Work("title:bad", "Raw", "wd:Q255"),
            ),
            performers = listOf(
                Performer("local:abbado", "Abbado", setOf("conductor")),
                Performer("阿巴多", "Bad", emptySet()),
            ),
            performanceCluster = PerformanceCluster("ref:mb:08277ab8-b69c-4ba6-b021-461b14be059f"),
        )

        val days = buildOpenStatsDays(
            buckets = listOf(bucketA),
            counterSnapshot = snapshot,
            localDeviceId = "mine",
            evidence = mapOf("kA" to rec),
            channelByIdentity = mapOf("kA" to "bilibili"),
            nowMillis = now,
            zone = zone,
            windowDays = 7,
        )

        assertEquals(1, days.size)
        val entry = days[0].entries.single()
        assertEquals("bilibili", entry.source)
        assertEquals("BV1xx411c7mD:456", entry.itemId)
        assertEquals("wd:Q255", entry.composerId)
        assertEquals(listOf("oo:work-03f56b84116d7c127fb63640bf8c0376~2"), entry.workIds)
        assertEquals(listOf("local:abbado"), entry.performerIds)
        assertEquals("ref:mb:08277ab8-b69c-4ba6-b021-461b14be059f", entry.clusterId)
        assertEquals(180_000L, entry.listenMs)
        assertEquals(2, entry.plays)

        val json = days[0].toJson().toString()
        assertFalse(json.contains("Private Title"))
        assertFalse(json.contains("Private Uploader"))
        assertFalse(json.contains("/secret/path.flac"))
    }
}
