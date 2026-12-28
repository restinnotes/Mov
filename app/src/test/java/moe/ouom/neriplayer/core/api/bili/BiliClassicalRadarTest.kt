package moe.ouom.neriplayer.core.api.bili

import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliClassicalRadarTest {
    private val pattern = radarPattern(File("../desktop/src-tauri/radar/bili_classical_patterns.txt").readText())
    private val exclusion = radarPattern(File("../desktop/src-tauri/radar/bili_radar_exclusions.txt").readText())

    private fun video(id: Int, title: String = "巴赫 BWV 1007", duration: Int = 80) = JSONObject()
        .put("id", id).put("bvid", "BV1" + id.toString().padStart(9, '0')).put("goto", "av").put("title", title)
        .put("owner", JSONObject().put("name", "UP").put("mid", 50))
        .put("duration", duration).put("pic", "//i.example/cover")

    @Test fun acceptsMusicButSkipsAdsLiveNoiseAndMissingIds() {
        val items = JSONArray().put(video(1)).put(video(2, "Beethoven")).put(video(3, "鋼琴協奏曲"))
            .put(video(4, "迈巴赫试驾")).put(video(5, "古典园林")).put(video(6, "新番 OP"))
            .put(video(7).put("ad_info", JSONObject())).put(video(8).put("goto", "live"))
            .put(video(9).put("bvid", "")).put(video(10, "Op. 27 No. 2"))
            .put(video(11, "现场").put("owner", JSONObject().put("name", "London Symphony Orchestra")))
            .put(video(12, "肖邦钢琴教程")).put(video(13, "富特文格勒 1942 历史录音"))
        val videos = parseRadarVideos(items, pattern, exclusion)
        assertEquals(listOf(1L, 2L, 3L, 10L, 11L, 13L), videos.map { it.aid })
        assertEquals("https://i.example/cover", videos.first().coverUrl)
        assertEquals(80, videos.first().durationSec)
    }

    @Test fun parsesRelatedArchiveItemsWithoutGotoField() {
        val related = JSONArray().put(
            JSONObject().put("aid", 77).put("bvid", "BV1999999999")
                .put("title", "富特文格勒 1942 贝多芬第九交响曲 历史录音")
                .put("duration", 4200).put("pic", "http://i.example/r.jpg")
                .put("owner", JSONObject().put("name", "老唱片馆").put("mid", 9))
        )
        val videos = parseRadarVideos(related, pattern, exclusion, requireGotoAv = false)
        assertEquals(listOf(77L), videos.map { it.aid })
        assertEquals("https://i.example/r.jpg", videos.first().coverUrl)
    }

    @Test fun ranksHistoricalAndMatchingPerformersFirstAndDemotesPlayed() {
        val candidates = parseRadarVideos(
            JSONArray()
                .put(video(1, "肖邦练习曲", duration = 120))
                .put(video(2, "富特文格勒 1942 贝多芬第九交响曲 历史录音", duration = 4200))
                .put(video(3, "莫扎特小夜曲", duration = 600)),
            pattern,
            exclusion,
        )
        val history = listOf(
            RadarHistorySignal(bvid = candidates[0].bvid, title = "肖邦练习曲", artist = "UP"),
            RadarHistorySignal(title = "富特文格勒 1944 历史录音 老唱片", artist = "古典留声机"),
            RadarHistorySignal(title = "富特文格勒 贝多芬第五交响曲 1943", artist = "古典留声机"),
        )
        val ranked = rankRadarVideos(candidates, history)
        assertEquals(listOf(2L, 3L, 1L), ranked.map { it.aid })
        assertEquals(listOf(candidates[0].bvid), extractRadarSeedBvids(history))
    }

    @Test fun boundedScanKeepsOrderAndRetriesOnlyTheFailedPage() = runTest {
        val session = BiliRadarSession()
        val pages = mutableListOf<Int>()
        val first = session.scan { page ->
            pages += page
            if (page == 3) throw IOException()
            parseRadarVideos(JSONArray().put(video(9)).put(video(page)), pattern, exclusion)
        }
        assertEquals(listOf(9L, 1L, 2L), first.map { it.aid })
        assertTrue(session.scan { pages += it; first }.isEmpty())
        assertEquals(listOf(1, 2, 3, 3, 4, 5), pages)
        val many = parseRadarVideos(JSONArray().apply { for (id in 11..18) put(video(id)) }, pattern, exclusion)
        assertEquals(many, session.scan { pages += it; many })
        assertEquals(6, pages.last())
    }
}
