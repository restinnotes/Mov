package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliQueueGroupingTest {

    private fun biliPart(
        bvid: String,
        cid: Long,
        name: String = "P$cid",
        videoTitle: String? = null
    ): SongItem {
        return SongItem(
            id = 100L,
            name = name,
            artist = "UP",
            album = buildBiliSongAlbum(cid = cid, bvid = bvid, videoTitle = videoTitle),
            albumId = 0L,
            durationMs = 60_000L,
            coverUrl = null,
            channelId = "bilibili",
            audioId = "100",
            subAudioId = cid.toString()
        )
    }

    private fun local(name: String): SongItem {
        return SongItem(
            id = name.hashCode().toLong(),
            name = name,
            artist = "a",
            album = "专辑",
            albumId = 0L,
            durationMs = 1000L,
            coverUrl = null
        )
    }

    private fun info(bvid: String, cids: List<Long>): BiliClient.VideoBasicInfo {
        return BiliClient.VideoBasicInfo(
            aid = 100L,
            bvid = bvid,
            title = "视频标题 $bvid",
            coverUrl = "",
            desc = "",
            durationSec = 300,
            ownerMid = 2L,
            ownerName = "UP",
            ownerFace = "",
            stats = BiliClient.VideoStats(0, 0, 0, 0, 0, 0, 0),
            pages = cids.mapIndexed { i, cid ->
                BiliClient.VideoPage(
                    cid = cid,
                    page = i + 1,
                    part = "P${i + 1}",
                    durationSec = 60,
                    width = 0,
                    height = 0
                )
            }
        )
    }

    @Test
    fun `album title round-trips and identity is stable`() {
        val song = biliPart("BV1x", 11L, videoTitle = " Goldberg | Variations ")
        assertEquals("BV1x", song.biliBvidOrNull())
        assertEquals(11L, song.biliCidOrNull())
        assertEquals("Goldberg   Variations", song.biliVideoTitleOrNull())
        val legacy = biliPart("BV1x", 11L)
        assertNull(legacy.biliVideoTitleOrNull())
        // Same part, old vs new album format: identical stable identity.
        assertEquals(legacy.stableKey(), song.stableKey())
    }

    @Test
    fun `consecutive same-video run forms one group`() {
        val songs = listOf(
            local("前"),
            biliPart("BV1a", 1L, videoTitle = "标题A"),
            biliPart("BV1a", 2L, videoTitle = "标题A"),
            biliPart("BV1a", 3L, videoTitle = "标题A"),
            local("后")
        )
        val rows = groupConsecutiveBiliRuns(songs)
        assertEquals(6, rows.size)
        val header = rows[1] as BiliQueueRow.GroupHeader
        assertEquals("标题A", header.title)
        assertEquals(3, header.count)
        assertEquals(1, header.firstQueueIndex)
        assertTrue(rows[2] is BiliQueueRow.Song)
    }

    @Test
    fun `group header sums part durations and knows its range`() {
        val songs = listOf(
            local("前"),
            biliPart("BV1a", 1L, videoTitle = "A"),
            biliPart("BV1a", 2L, videoTitle = "A").copy(durationMs = 0L),
            biliPart("BV1a", 3L, videoTitle = "A").copy(durationMs = 90_000L)
        )
        val header = groupConsecutiveBiliRuns(songs)
            .filterIsInstance<BiliQueueRow.GroupHeader>()
            .single()
        assertEquals(150_000L, header.totalDurationMs)
        assertTrue(header.containsQueueIndex(1))
        assertTrue(header.containsQueueIndex(3))
        assertTrue(!header.containsQueueIndex(0))
        assertTrue(!header.containsQueueIndex(4))
    }

    @Test
    fun `queue summary counts groups and standalone items as works`() {
        val songs = listOf(
            biliPart("BV1a", 1L, videoTitle = "A"),
            biliPart("BV1a", 2L, videoTitle = "A"),
            biliPart("BV1b", 3L, videoTitle = "B"),
            local("本地"),
            biliPart("BV1c", 4L, videoTitle = "C"),
            biliPart("BV1c", 5L, videoTitle = "C")
        )
        val summary = summarizeBiliQueue(songs)
        assertEquals(4, summary.workCount)
        assertEquals(6, summary.itemCount)
        assertEquals(5 * 60_000L + 1000L, summary.totalDurationMs)
    }

    @Test
    fun `queue summary of empty queue is zero`() {
        assertEquals(BiliQueueSummary(0, 0, 0L), summarizeBiliQueue(emptyList()))
    }

    @Test
    fun `single bili item renders as plain row`() {
        val songs = listOf(local("前"), biliPart("BV1a", 1L), local("后"))
        val rows = groupConsecutiveBiliRuns(songs)
        assertEquals(3, rows.size)
        assertTrue(rows.all { it is BiliQueueRow.Song })
    }

    @Test
    fun `non-consecutive runs form independent groups`() {
        val songs = listOf(
            biliPart("BV1a", 1L, videoTitle = "A"),
            biliPart("BV1a", 2L, videoTitle = "A"),
            local("中"),
            biliPart("BV1a", 3L, videoTitle = "A"),
            biliPart("BV1a", 4L, videoTitle = "A")
        )
        val headers = groupConsecutiveBiliRuns(songs)
            .filterIsInstance<BiliQueueRow.GroupHeader>()
        assertEquals(2, headers.size)
    }

    @Test
    fun `search video without cid expands without duplicating P1 or losing current index`() {
        val tapped = biliPart("BV1a", 1L, name = "Video").copy(
            album = buildBiliSongAlbum(bvid = "BV1a"),
            subAudioId = null,
            durationMs = 180_000L
        )
        val before = local("Before")
        val after = local("After")
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val result = mergeBiliVideoPartsAfterCurrent(
            listOf(before, tapped, after), 1, tapped.stableKey(), parts
        )!!

        assertEquals(listOf("Before", "P1", "P2", "P3", "After"), result.queue.map { it.name })
        assertEquals(before, result.queue.first())
        assertEquals(after, result.queue.last())
        assertEquals(60_000L, result.queue[1].durationMs)
        assertEquals(parts[0].biliVideoTitleOrNull(), result.queue[1].biliVideoTitleOrNull())
        assertEquals(1, result.currentIndex)
        assertEquals(tapped.stableKey(), result.queue[result.currentIndex].stableKey())
        assertNull(mergeBiliVideoPartsAfterCurrent(
            result.queue, result.currentIndex, tapped.stableKey(), parts
        ))
    }

    @Test
    fun `video without cid matching a middle page keeps that page playing`() {
        val tapped = biliPart("BV1a", 2L, name = "P2").copy(
            album = buildBiliSongAlbum(bvid = "BV1a"),
            subAudioId = null
        )
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val result = mergeBiliVideoPartsAfterCurrent(
            listOf(tapped), 0, tapped.stableKey(), parts
        )!!

        assertEquals(listOf("P1", "P2", "P3"), result.queue.map { it.name })
        assertEquals(tapped.stableKey(), result.queue[1].stableKey())
        assertEquals(1, result.currentIndex)
    }

    @Test
    fun `resolved root cid wins over parsed part titles`() {
        val tapped = biliPart("BV1a", 2L, name = "2. Movement - Composer").copy(
            album = buildBiliSongAlbum(bvid = "BV1a"),
            subAudioId = null
        )
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val result = mergeBiliVideoPartsAfterCurrent(
            listOf(tapped), 0, tapped.stableKey(), parts, resolvedRootCid = 2L
        )!!

        assertEquals(listOf("P1", "P2", "P3"), result.queue.map { it.name })
        assertEquals(tapped.stableKey(), result.queue[1].stableKey())
        assertEquals(1, result.currentIndex)
    }

    @Test
    fun `merge inserts missing parts after current`() {
        val tapped = biliPart("BV1a", 1L)
        val queue = listOf(local("前"), tapped, local("后"))
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val merged = mergeBiliVideoPartsAfterCurrent(
            queue = queue,
            currentIndex = 1,
            tappedKey = tapped.stableKey(),
            parts = parts
        )!!
        assertEquals(1, merged.currentIndex)
        assertEquals(
            listOf("前", "P1", "P2", "P3", "后"),
            merged.queue.map { it.name }
        )
    }

    @Test
    fun `merge skips parts already queued`() {
        val queue = listOf(
            biliPart("BV1a", 1L),
            biliPart("BV1a", 3L)
        )
        val tapped = queue[0]
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val merged = mergeBiliVideoPartsAfterCurrent(
            queue = queue,
            currentIndex = 0,
            tappedKey = tapped.stableKey(),
            parts = parts
        )!!
        assertEquals(listOf(1L, 2L, 3L), merged.queue.map { it.biliCidOrNull() })
    }

    @Test
    fun `resuming a middle part completes ordered work and keeps other queued songs`() {
        val before = local("Before")
        val after = local("After")
        val tapped = biliPart("BV1a", 3L)
        val otherPart = biliPart("BV1a", 1L)
        val queue = listOf(before, tapped, after, otherPart)
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L, 4L)), "")
        val result = mergeBiliVideoPartsAfterCurrent(queue, 1, tapped.stableKey(), parts)!!
        assertEquals(listOf(before, otherPart.copy(album = parts[0].album), parts[1], tapped.copy(album = parts[2].album), parts[3], after), result.queue)
        assertEquals(3, result.currentIndex)
        assertEquals(tapped.stableKey(), result.queue[result.currentIndex].stableKey())
        assertNull(mergeBiliVideoPartsAfterCurrent(result.queue, result.currentIndex, tapped.stableKey(), parts))
    }

    @Test
    fun `merge aborts when song changed`() {
        val queue = listOf(biliPart("BV1a", 1L))
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L)), "")
        assertNull(
            mergeBiliVideoPartsAfterCurrent(
                queue = queue,
                currentIndex = 0,
                tappedKey = "stale-key",
                parts = parts
            )
        )
    }

    @Test
    fun `cache honors ttl and bound`() {
        var now = 0L
        val cache = BiliVideoInfoCache(maxEntries = 2, ttlMs = 1000L, nowMs = { now })
        val a = info("A", listOf(1L))
        cache.put("A", a)
        assertEquals(a, cache.get("A"))
        now = 2000L
        assertNull(cache.get("A"))
        cache.put("A", a)
        cache.put("B", info("B", listOf(1L)))
        cache.put("C", info("C", listOf(1L)))
        assertNull(cache.get("A"))
        assertTrue(cache.get("C") != null)
    }

    @Test
    fun `whole video tap when parts are already queued reuses P1 without duplicating`() {
        val parts = buildBiliVideoPartSongs(info("BV1a", listOf(1L, 2L, 3L)), "")
        val wholeVideo = biliPart("BV1a", 1L, name = "Video").copy(
            album = buildBiliSongAlbum(bvid = "BV1a"),
            subAudioId = null
        )
        val plan = planQueueAppendAndPlay(parts, wholeVideo, 0)
        assertEquals(3, plan.queue.size)
        assertEquals(0, plan.targetIndex)

        val dupQueue = parts + wholeVideo
        val merged = mergeBiliVideoPartsAfterCurrent(dupQueue, 3, wholeVideo.stableKey(), parts)!!
        assertEquals(3, merged.queue.size)
        assertEquals(0, merged.currentIndex)
    }
}
