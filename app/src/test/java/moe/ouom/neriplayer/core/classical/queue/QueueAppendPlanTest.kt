package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueAppendPlanTest {
    private fun song(id: Long) = SongItem(id, "Song $id", "Artist", "Album", 0L, 60_000L, null)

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
}
