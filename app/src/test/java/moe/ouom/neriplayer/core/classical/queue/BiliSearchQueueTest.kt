package moe.ouom.neriplayer.core.classical.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.core.api.bili.*
import moe.ouom.neriplayer.core.api.bili.BiliClient.SeasonEpisode
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BiliSearchQueueTest {
    private fun work(id: Int, name: String, count: Int) = SeasonEpisode(id.toLong(), "BV$id", name, "UP", "", 60,
        (1..count).map { p -> BiliClient.VideoPage(id * 1000L + p, p, "$name P$p", 60, 0, 0) })

    private val ordered = listOf(work(5, "Chopin", 65), work(2, "Schumann", 41), work(4, "German", 53),
        work(1, "French", 40), work(3, "Other", 6))
    private val hit = ordered[1]
    private fun info(season: BiliClient.UgcSeason?, selected: SeasonEpisode = hit) =
        BiliClient.VideoBasicInfo(selected.aid, selected.bvid, selected.title, selected.coverUrl, "", 60, 100, "UP", "",
            BiliClient.VideoStats(0,0,0,0,0,0,0), selected.pages, season)
    private fun song(w: SeasonEpisode, page: Int? = null): SongItem {
        val cid = page?.let { w.pages[it - 1].cid }
        return SongItem(w.aid, w.title, "UP", buildBiliSongAlbum(cid, w.bvid), 0L, 60_000L, null,
            channelId = "bilibili", audioId = w.aid.toString(), subAudioId = cid?.toString())
    }
    private fun outside(name: String) = SongItem(name.hashCode().toLong(), name, "", "Other source", 0L, 0L, null)

    @Test fun schumannTapWithOrWithoutExplicitPInsertsAll205PartsWithoutReplacingTheQueue() = runTest {
        val season = BiliClient.UgcSeason(9, 100, "Cortot", ordered.size, ordered)
        val works = resolveBiliSearchWorks(info(season), { _, _ -> throw AssertionError("no archive request expected") },
            { throw AssertionError("no pagelist request expected") })
        assertEquals(ordered, works)
        for (page in listOf(null, 1, 2, 41)) {
            val selected = song(hit, page)
            val before = outside("before"); val after = outside("after")
            val result = mergeBiliSearchWorks(listOf(before, selected, after), 1, selected.stableKey(), works)!!
            assertEquals(listOf(before, after), listOf(result.queue.first(), result.queue.last()))
            assertEquals(207, result.queue.size)
            val groups = groupConsecutiveBiliRuns(result.queue).filterIsInstance<BiliQueueRow.GroupHeader>()
            assertEquals(ordered.map { it.bvid }, groups.map { it.bvid })
            assertEquals(listOf(65,41,53,40,6), groups.map { it.count })
            assertEquals(1 + 65 + (page ?: 1) - 1, result.currentIndex)
            val active = result.queue[result.currentIndex]
            assertEquals(selected.stableKey(), active.stableKey())
            assertEquals("Schumann P${page ?: 1}", active.name)
            assertEquals("Schumann", groups[1].title)
            assertEquals(hit.pages[(page ?: 1) - 1].cid, active.biliPlaybackCidOrNull())
            assertEquals("Chopin P65", result.queue[65].name)
            assertEquals("German P1", result.queue[107].name)
            assertNull(mergeBiliSearchWorks(result.queue, result.currentIndex, selected.stableKey(), works))
        }
    }

    @Test fun cleanedPartTitleCannotChangeThePageOnReplay() {
        val laterPage = hit.pages[1].copy(part = "2. Adagio - Pianist")
        val work = hit.copy(pages = listOf(hit.pages[0].copy(part = "Adagio"), laterPage))
        val selected = song(work).copy(name = laterPage.part)
        val result = mergeBiliSearchWorks(listOf(selected), 0, selected.stableKey(), listOf(work))!!
        val active = result.queue[result.currentIndex]

        assertEquals(1, result.currentIndex)
        val classical = moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled
        assertEquals(if (classical) laterPage.part else "Adagio", active.name)
        // Older saved entries can still have the same cleaned name as page 1.
        val legacy = result.queue.toMutableList()
        legacy[result.currentIndex] = active.copy(name = "Adagio")
        val replay = mergeBiliSearchWorks(legacy, result.currentIndex, active.stableKey(), listOf(work))
        val replayIndex = replay?.currentIndex ?: result.currentIndex
        assertEquals(1, replayIndex)
        assertEquals(laterPage.cid, (replay?.queue ?: legacy)[replayIndex].biliPlaybackCidOrNull())
        assertEquals(laterPage.cid, active.biliPlaybackCidOrNull())
        assertNull(active.biliCidOrNull())
        assertEquals(selected.stableKey(), active.stableKey())
        assertNull(mergeBiliSearchWorks(result.queue, result.currentIndex, active.stableKey(), listOf(work)))
    }

    @Test fun singlePageUsesFullArchiveTitleForNewAndSavedSeasonEntries() {
        val name = "01. Bach | Recital - Live"
        val single = work(7, name, 1)
        val selected = song(hit)
        val stale = song(single, 1).copy(name = "camera_original_audio_2026_x264")
        for (queue in listOf(listOf(selected), listOf(selected, stale))) {
            val merged = mergeBiliSearchWorks(queue, 0, selected.stableKey(), listOf(hit, single))!!
            val row = merged.queue.last()
            assertEquals(name, row.name)
            assertEquals("UP", row.artist)
            assertEquals(stale.stableKey(), row.stableKey())
        }
    }

    @Test fun singlePageQueueRepairKeepsPositionIdentityAndManualTitle() {
        val single = work(7, "Concert - Archive", 1)
        val parts = buildBiliVideoPartSongs(info(null, single), "")
        for (page in listOf(null, 1)) {
            val stale = song(single, page).copy(name = "final_mix_20260101", customName = "My title")
            val before = outside("before")
            val queue = listOf(before, stale)
            val fixed = mergeBiliVideoPartsAfterCurrent(queue, 1, stale.stableKey(), parts)!!
            assertEquals(1, fixed.currentIndex)
            assertEquals(2, fixed.queue.size)
            assertEquals(before, fixed.queue.first())
            assertEquals(single.title, fixed.queue.last().name)
            assertEquals("My title", fixed.queue.last().customName)
            assertEquals(stale.stableKey(), fixed.queue.last().stableKey())
            assertNull(mergeBiliVideoPartsAfterCurrent(fixed.queue, 1, stale.stableKey(), parts))
        }
        val unlisted = song(single).copy(subAudioId = "99999", name = "Other")
        assertNull(mergeBiliVideoPartsAfterCurrent(listOf(unlisted), 0, unlisted.stableKey(), parts))
    }

    @Test fun singlePagePicksArchiveOverSeasonLabelAndRawFilename() {
        val raw = JSONObject("""{"id":9,"sections":[{"episodes":[
            {"aid":1,"bvid":"BV1","title":"Episode 1","arc":{"videos":1,"title":"Public concert"},
             "page":{"cid":1,"page":1,"part":"file.mov"}}]}]}""")
        assertEquals("Public concert", parseBiliUgcSeason(raw, true)!!.episodes.single().title)
    }

    @Test fun singlePartAndUserTitleKeepTheirCurrentLabels() {
        val standalone = work(7, "Single video", 1)
        val single = song(standalone)
        val one = mergeBiliSearchWorks(listOf(single), 0, single.stableKey(), listOf(standalone))!!
        assertEquals("Single video", one.queue.single().name)

        val selected = song(hit, 2).copy(customName = "My title")
        val many = mergeBiliSearchWorks(listOf(selected), 0, selected.stableKey(), listOf(hit))!!
        assertEquals(hit.title, many.queue[many.currentIndex].name)
        assertEquals("My title", many.queue[many.currentIndex].customName)
    }

    @Test fun existingOverlappingWorksAreNotDuplicatedAndUnrelatedSongsKeepTheirOrder() {
        val selected = song(hit, 2)
        val before = outside("before"); val between = outside("between")
        val old = listOf(before, song(ordered.first(), 5), between, selected, song(hit, 1))
        val result = mergeBiliSearchWorks(old, 3, selected.stableKey(), ordered)!!
        assertEquals(207, result.queue.size)
        assertEquals(listOf(before, between), result.queue.filter { it.biliBvidOrNull() == null })
        assertEquals(65 + 2, result.currentIndex)
        assertNull(mergeBiliSearchWorks(old, 1, selected.stableKey(), ordered))
    }

    @Test fun standaloneMiddlePAndUnlistedCidAreNeverReplacedWithFirstP() = runTest {
        val works = resolveBiliSearchWorks(info(null), { _, _ -> throw AssertionError("unexpected") }, { throw AssertionError("unexpected") })
        val p2 = song(hit, 2)
        val result = mergeBiliSearchWorks(listOf(p2), 0, p2.stableKey(), works)!!
        assertEquals(41, result.queue.size)
        assertEquals(1, result.currentIndex)
        val unlisted = song(hit).copy(subAudioId = "999999")
        val kept = mergeBiliSearchWorks(listOf(unlisted), 0, unlisted.stableKey(), works)!!
        assertEquals(unlisted, kept.queue[kept.currentIndex])
    }

    @Test fun partialOrMissingSectionsUsePagedOrderAndFailureLeavesAPlayableSibling() = runTest {
        val partial = BiliClient.UgcSeason(9, 100, "Cortot", 5, listOf(hit))
        val attempts = mutableListOf<String>()
        val works = resolveBiliSearchWorks(info(partial), { mid, id ->
            assertEquals(100L, mid); assertEquals(9L, id)
            ordered.map { BiliClient.CollectionArchiveItem(it.aid, it.bvid, it.title, it.coverUrl, 60, null, null) }
        }, { bvid ->
            attempts += bvid
            if (bvid == ordered.last().bvid) throw IOException("unavailable")
            ordered.first { it.bvid == bvid }.pages
        })
        assertEquals(ordered.map { it.bvid }, works.map { it.bvid })
        assertEquals(4, attempts.size)
        val selected = song(hit)
        val result = mergeBiliSearchWorks(listOf(selected), 0, selected.stableKey(), works)!!
        assertEquals(65, result.currentIndex)
        assertEquals("Other", result.queue.last().name)
        assertEquals(ordered.last().bvid, result.queue.last().biliBvidOrNull())
        assertEquals(listOf(hit), resolveBiliSearchWorks(info(partial.copy(episodes = emptyList())),
            { _, _ -> throw IOException("no listing") }, { throw AssertionError("unexpected") }))
    }

    @Test fun canceledLookupIsNotTurnedIntoAnEmptySuccessfulCollection() = runTest {
        val season = BiliClient.UgcSeason(9, 100, "Cortot")
        try {
            resolveBiliSearchWorks(info(season), { _, _ -> throw CancellationException("new tap") }, { emptyList() })
            fail("must propagate cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun sectionsRetainPublisherOrderAndAFirstPagePreviewIsNotACompleteVideo() {
        val raw = JSONObject("""{"id":9,"mid":1,"ep_count":2,"sections":[{"episodes":[
           {"aid":5,"bvid":"BV5","title":"Z","arc":{"videos":65},"page":{"cid":10,"page":1}}]},
           {"episodes":[{"aid":2,"bvid":"BV2","title":"A","arc":{"videos":1},
           "page":{"cid":20,"page":1,"part":"music"}}]}]}""")
        assertTrue(parseBiliUgcSeason(raw, false)!!.episodes.isEmpty())
        val works = parseBiliUgcSeason(raw, true)!!.episodes
        assertEquals(listOf("BV5", "BV2"), works.map { it.bvid })
        assertTrue(works.first().pages.isEmpty())
        assertEquals(20L, works.last().pages.single().cid)
    }
}
