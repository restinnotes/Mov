package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey

internal data class QueueAppendPlan(val queue: List<SongItem>, val targetIndex: Int)

/** Only pending entries may move. A replay leaves the previous occurrence in history. */
internal fun planQueueAppendAndPlay(
    queue: List<SongItem>, song: SongItem, currentIndex: Int, atEnd: Boolean = false
): QueueAppendPlan {
    val current = currentIndex.takeIf { it in queue.indices } ?: -1
    fun matches(item: SongItem): Boolean {
        if (item.sameIdentityAs(song)) return true
        val bvid = song.biliBvidOrNull() ?: return false
        if (bvid != item.biliBvidOrNull()) return false
        val cid = song.biliPlaybackCidOrNull()
        return if (cid != null) cid == item.biliPlaybackCidOrNull()
        else song.biliCidOrNull() == null && item.biliCidOrNull() != null
    }
    if (current >= 0 && matches(queue[current])) return QueueAppendPlan(queue, current)
    val existing = (current + 1..queue.lastIndex).firstOrNull { matches(queue[it]) }
    if (existing != null && (atEnd || existing == current + 1)) return QueueAppendPlan(queue, existing)
    val updated = queue.toMutableList()
    val target = if (atEnd) updated.size else current + 1
    updated.add(target, existing?.let { updated.removeAt(it) } ?: song)
    return QueueAppendPlan(updated, target)
}

/** Apply a selection in one pass, preserving the order in which the rows were displayed. */
internal fun planQueueSelection(
    queue: List<SongItem>, currentIndex: Int, selection: List<SongItem>, atEnd: Boolean
): List<SongItem> {
    if (currentIndex !in queue.indices || selection.isEmpty()) return queue
    val selected = selection.distinctBy { it.stableKey() }.filterNot { it.sameIdentityAs(queue[currentIndex]) }
    val pending = queue.drop(currentIndex + 1)
    if (atEnd) {
        val seen = pending.mapTo(hashSetOf()) { it.stableKey() }
        val additions = selected.filter { seen.add(it.stableKey()) }
        return if (additions.isEmpty()) queue else queue + additions
    }
    val moving = selected.mapTo(hashSetOf()) { it.stableKey() }
    val remaining = pending.filterNot { moving.remove(it.stableKey()) }
    return queue.take(currentIndex + 1) + selected + remaining
}
