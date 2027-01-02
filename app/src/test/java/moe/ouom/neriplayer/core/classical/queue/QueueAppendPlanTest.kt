package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class QueueAppendPlanTest {
    private fun song(id: Long) = SongItem(id, "Song $id", "Artist", "Album", 0L, 60_000L, null)

    private fun biliPart(bvid: String, page: Int) = SongItem(
        id = 100L,
        name = "P$page",
        artist = "UP",
        album = buildBiliSongAlbum(cid = 1000L + page, bvid = bvid, videoTitle = "Collection"),
        albumId = 0L,
        durationMs = 60_000L,
        coverUrl = null,
        channelId = "bilibili",
        audioId = "100",
        subAudioId = (1000L + page).toString()
    )

    private val queue = listOf(song(1), song(2), song(3), song(4))

    @Test fun insertAndReturn() {
        val plan = planQueueAppendAndPlay(queue, song(5), 1)
        assertEquals(listOf(1L, 2L, 5L, 3L, 4L), plan.queue.map { it.id })
        assertEquals(2, plan.targetIndex)
        val next = planQueueAppendAndPlay(plan.queue, song(4), plan.targetIndex)
        assertEquals(listOf(1L, 2L, 5L, 4L, 3L), next.queue.map { it.id })
    }

    @Test fun replayLeavesHistoryIntact() {
        val plan = planQueueAppendAndPlay(queue, song(1), 1)
        assertEquals(listOf(1L, 2L, 1L, 3L, 4L), plan.queue.map { it.id })
        assertEquals(QueueAppendPlan(queue, 1), planQueueAppendAndPlay(queue, song(2), 1))
    }

    @Test fun appendDeduplicatesOnlyPendingTracks() {
        assertEquals(queue, planQueueAppendAndPlay(queue, song(4), 1, true).queue)
        assertEquals(queue + song(1), planQueueAppendAndPlay(queue, song(1), 1, true).queue)
        assertEquals(QueueAppendPlan(listOf(song(1)), 0), planQueueAppendAndPlay(emptyList(), song(1), -1))
    }

    @Test fun groupedSelectionUsesDisplayedOrderAndNeverRewritesHistory() {
        val selected = listOf(song(4), song(5), song(1), song(5), song(2))
        assertEquals(listOf(1L, 2L, 4L, 5L, 1L, 3L),
            planQueueSelection(queue, 1, selected, atEnd = false).map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 1L),
            planQueueSelection(queue, 1, selected, atEnd = true).map { it.id })
    }

    @Test fun multiPartBiliGroupJumpsInPlaceForOrdinaryTap() {
        val parts = (1..5).map { biliPart("BV1liszt", it) }
        val full = listOf(song(1)) + parts + listOf(song(2))

        // Forward jump in current group (P1 -> P4) keeps original order
        val forward = planQueueAppendAndPlay(full, parts[3], currentIndex = 1, preserveMultiPartGroup = true)
        assertSame(full, forward.queue)
        assertEquals(4, forward.targetIndex)

        // Backward jump in current group (P4 -> P1) keeps original order without duplicating
        val backward = planQueueAppendAndPlay(full, parts[0], currentIndex = 4, preserveMultiPartGroup = true)
        assertSame(full, backward.queue)
        assertEquals(1, backward.targetIndex)

        // Pending complete group ahead of current (song(1) -> P4) jumps into group
        val pending = planQueueAppendAndPlay(full, parts[3], currentIndex = 0, preserveMultiPartGroup = true)
        assertSame(full, pending.queue)
        assertEquals(4, pending.targetIndex)

        // Split by outside track inserted between P2 and P3 still jumps in-place
        val split = listOf(song(1), parts[0], parts[1], song(99), parts[2], parts[3], parts[4], song(2))
        val afterOutside = planQueueAppendAndPlay(split, parts[3], currentIndex = 3, preserveMultiPartGroup = true)
        assertSame(split, afterOutside.queue)
        assertEquals(5, afterOutside.targetIndex)
        val backAfterOutside = planQueueAppendAndPlay(split, parts[0], currentIndex = 3, preserveMultiPartGroup = true)
        assertSame(split, backAfterOutside.queue)
        assertEquals(1, backAfterOutside.targetIndex)

        // Completed historical group strictly before current allows fresh replay
        val finished = parts + listOf(song(2))
        val freshReplay = planQueueAppendAndPlay(finished, parts[2], currentIndex = 5, preserveMultiPartGroup = true)
        assertEquals(7, freshReplay.queue.size)
        assertEquals(6, freshReplay.targetIndex)

        // Explicit play-next (preserveMultiPartGroup = false) is still allowed to pull P4 after current
        val explicitNext = planQueueAppendAndPlay(full, parts[3], currentIndex = 1, preserveMultiPartGroup = false)
        assertEquals(2, explicitNext.targetIndex)
        assertEquals("P4", explicitNext.queue[2].name)
    }
}
