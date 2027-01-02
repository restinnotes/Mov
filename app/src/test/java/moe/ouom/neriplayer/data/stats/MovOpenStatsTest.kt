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
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.sync.model.SyncPlaybackCounterShard
import moe.ouom.neriplayer.ui.screen.tab.settings.about.MOV_DOWNLOAD_FALLBACK
import moe.ouom.neriplayer.ui.screen.tab.settings.about.MOV_DOWNLOAD_PRIMARY
import moe.ouom.neriplayer.ui.screen.tab.settings.about.MOV_UPDATE_URLS
import moe.ouom.neriplayer.ui.screen.tab.settings.about.resolveMovDownloadUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun shouldAutoUploadOpenStats_enforcesIntervalAndCooldown() {
        val now = 1_700_000_000_000L
        assertFalse(shouldAutoUploadOpenStats(false, 0L, 0L, now))
        assertTrue(shouldAutoUploadOpenStats(true, 0L, 0L, now))
        assertFalse(shouldAutoUploadOpenStats(true, now - OPEN_STATS_AUTO_INTERVAL_MS + 1_000L, 0L, now))
        assertTrue(shouldAutoUploadOpenStats(true, now - OPEN_STATS_AUTO_INTERVAL_MS, 0L, now))
        assertFalse(shouldAutoUploadOpenStats(true, 0L, now - OPEN_STATS_RETRY_COOLDOWN_MS + 1_000L, now))
        assertTrue(shouldAutoUploadOpenStats(true, 0L, now - OPEN_STATS_RETRY_COOLDOWN_MS, now))
    }

    @Test
    fun openStatsItemIdFor_fallsBackToSongAudioIdAndIdentityKeyForBilibili() {
        val base = PlaybackStatBucket(
            dayStartAt = 1L,
            identityKey = "k|bilibili|BV11N411e7u1",
            id = 1L,
            name = "Sym",
            artist = "Up",
            album = "Renamed Album",
            albumId = 0L,
            coverUrl = null,
            durationMs = 100_000L,
            totalListenMs = 10_000L,
            playCount = 1,
            lastPlayedAt = 2L,
            firstPlayedAt = 1L,
            mediaUri = null,
            localFilePath = null,
            localFileName = null,
            customName = null,
            customArtist = null,
            customCoverUrl = null,
        )
        assertEquals("BV11N411e7u1", openStatsItemIdFor(base, "bilibili"))

        val withSong = SongItem(
            id = 1L,
            name = "Sym",
            artist = "Up",
            album = "Renamed Album",
            albumId = 0L,
            durationMs = 100_000L,
            coverUrl = null,
            channelId = "bilibili",
            audioId = "BV1oS4y1w7W8",
            subAudioId = "577376724",
        )
        assertEquals("BV1oS4y1w7W8:577376724", openStatsItemIdFor(base.copy(identityKey = "k|bilibili|other"), "bilibili", withSong))
    }

    @Test
    fun movUpdateUrls_prefersCustomDomainAndMatchesWinningOrigin() {
        assertEquals(
            listOf("${MOV_DOWNLOAD_PRIMARY}update.json", "${MOV_DOWNLOAD_FALLBACK}update.json"),
            MOV_UPDATE_URLS,
        )
        assertEquals(
            MOV_DOWNLOAD_PRIMARY,
            resolveMovDownloadUrl("${MOV_DOWNLOAD_PRIMARY}update.json", "https://mov-download.pages.dev/"),
        )
        assertEquals(
            MOV_DOWNLOAD_FALLBACK,
            resolveMovDownloadUrl("${MOV_DOWNLOAD_FALLBACK}update.json", "https://mov.restinnotes.me/"),
        )
        assertEquals(
            "${MOV_DOWNLOAD_PRIMARY}download/",
            resolveMovDownloadUrl("${MOV_DOWNLOAD_PRIMARY}update.json", "${MOV_DOWNLOAD_PRIMARY}download/"),
        )
    }
}
