package moe.ouom.neriplayer.ui.screen.tab

import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.classical.queue.BiliVideoInfoCache
import org.junit.Assert.*
import org.junit.Test

class HomeBiliVideoTest {
    private val bv = "BV1Q4y1x7x9z"
    private val cache = BiliVideoInfoCache()
    private fun video(count: Int) = BiliClient.VideoBasicInfo(
        42, bv, "Schubert D 956", "cover", "", 60, 100, "UP", "",
        BiliClient.VideoStats(0, 0, 0, 0, 0, 0, 0),
        (1..count).map { BiliClient.VideoPage(100L + it, it, "P$it", 60, 0, 0) },
    )

    @Test fun firstTapAndRecentTapPlaySinglePageWithArchiveTitleAndCid() = runTest {
        val first = resolveHomeBiliAction(bv, null, cache) { video(1) } as HomeBiliAction.Play
        assertEquals(bv, first.info.bvid)
        assertEquals(1, first.info.pages.size)
        assertEquals("Schubert D 956", first.song.name)
        assertEquals("101", first.song.subAudioId)
        assertEquals("cover", first.song.coverUrl)
        val recent = resolveHomeBiliAction(bv, "updated", cache) { error("expected cached pages") }
        assertEquals("updated", (recent as HomeBiliAction.Play).song.coverUrl)
        assertEquals(first.song.subAudioId, recent.song.subAudioId)
    }

    @Test fun multiPageOpensPickerWithoutPlayingFirstPart() = runTest {
        val info = video(3)
        assertSame(info, (resolveHomeBiliAction(bv, null, cache) { info } as HomeBiliAction.Pick).info)
    }

    @Test fun invalidOrWrongVideoDoesNotPlayOrOpenPicker() = runTest {
        for (invalid in listOf(video(0), video(1).copy(bvid = "wrong"))) {
            assertSame(HomeBiliAction.Unavailable, resolveHomeBiliAction(bv, null, cache) { invalid })
            assertNull(cache.get(bv))
        }
    }

    @Test fun staleEmptyEntryIsRefetchedAndInvalidCidDoesNotStartPlayback() = runTest {
        cache.put(bv, video(0))
        val bad = video(1).copy(pages = listOf(video(1).pages.single().copy(cid = 0L)))
        assertSame(HomeBiliAction.Unavailable, resolveHomeBiliAction(bv, null, cache) { bad })
        assertTrue(resolveHomeBiliAction(bv, null, cache) { video(1) } is HomeBiliAction.Play)
    }

    @Test fun singleVideoInSeasonDoesNotShowSeasonAsParts() = runTest {
        val info = video(1).copy(ugcSeason = BiliClient.UgcSeason(9, 100, "Season", 5, emptyList()))
        assertTrue(resolveHomeBiliAction(bv, null, cache) { info } is HomeBiliAction.Play)
    }
}
