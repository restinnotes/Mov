package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey

internal data class QueueAppendPlan(val queue: List<SongItem>, val targetIndex: Int)

/**
 * Only pending entries may move. A replay leaves the previous occurrence in history.
 * When [preserveMultiPartGroup] is true (ordinary tap from search/recent/parts sheet),
 * selecting a part inside an active or current multi-part Bilibili group jumps in-place
 * instead of extracting it out of order.
 */
internal fun planQueueAppendAndPlay(
    queue: List<SongItem>,
    song: SongItem,
    currentIndex: Int,
    atEnd: Boolean = false,
    preserveMultiPartGroup: Boolean = false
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
    if (preserveMultiPartGroup && !atEnd) {
        val jumpIndex = findExistingBiliPartJumpIndex(queue, current, song, ::matches)
        if (jumpIndex >= 0) return QueueAppendPlan(queue, jumpIndex)
    }
    val existing = (current + 1..queue.lastIndex).firstOrNull { matches(queue[it]) }
    if (existing != null && (atEnd || existing == current + 1)) return QueueAppendPlan(queue, existing)
    val updated = queue.toMutableList()
    val target = if (atEnd) updated.size else current + 1
    updated.add(target, existing?.let { updated.removeAt(it) } ?: song)
    return QueueAppendPlan(updated, target)
}

private fun findExistingBiliPartJumpIndex(
    queue: List<SongItem>,
    current: Int,
    song: SongItem,
    matches: (SongItem) -> Boolean
): Int {
    val bvid = song.biliBvidOrNull() ?: return -1
    if (queue.isEmpty()) return -1

    val runs = mutableListOf<List<Int>>()
    var i = 0
    while (i < queue.size) {
        if (queue[i].biliBvidOrNull() != bvid) {
            i += 1
            continue
        }
        val run = mutableListOf(i)
        var j = i + 1
        while (j < queue.size && queue[j].biliBvidOrNull() == bvid) {
            run += j
            j += 1
        }
        runs += run
        i = j
    }
    if (runs.isEmpty()) return -1

    // Merge adjacent runs of the same submission split only by temporary outside tracks around current
    // when their part identities are disjoint (not two independent copies).
    val groups = mutableListOf<List<Int>>()
    var runIdx = 0
    while (runIdx < runs.size) {
        val merged = runs[runIdx].toMutableList()
        var mergedKeys = merged.mapTo(hashSetOf()) { queue[it].stableKey() }
        while (runIdx + 1 < runs.size) {
            val nextRun = runs[runIdx + 1]
            val straddlesCurrent = current >= 0 && merged.last() < current && nextRun.first() > current
            if (!straddlesCurrent) break
            val nextKeys = nextRun.mapTo(hashSetOf()) { queue[it].stableKey() }
            if (mergedKeys.any { it in nextKeys }) break
            merged.addAll(nextRun)
            mergedKeys.addAll(nextKeys)
            runIdx += 1
        }
        if (merged.size >= 2) groups += merged
        runIdx += 1
    }
    if (groups.isEmpty()) return -1

    // 1. Prefer the group containing the currently playing track (forward or backward jump).
    if (current >= 0) {
        val currentGroup = groups.firstOrNull { current in it }
        if (currentGroup != null) {
            val hit = currentGroup.firstOrNull { matches(queue[it]) }
            if (hit != null) return hit
        }
    }

    // 2. Prefer an active/pending group (spanning current first, then earliest pending).
    val candidates = groups.mapNotNull { group ->
        if (group.none { it >= current }) return@mapNotNull null
        val hit = group.firstOrNull { matches(queue[it]) } ?: return@mapNotNull null
        val spansCurrent = current >= 0 && group.first() < current && group.last() > current
        Triple(spansCurrent, group.first(), hit)
    }
    return candidates
        .sortedWith(compareByDescending<Triple<Boolean, Int, Int>> { it.first }.thenBy { it.second })
        .firstOrNull()?.third ?: -1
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
