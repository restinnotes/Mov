package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs

internal data class QueueAppendPlan(val queue: List<SongItem>, val targetIndex: Int)

/** A direct tap selects an existing entry or appends it without deleting any queue item. */
internal fun planQueueAppendAndPlay(queue: List<SongItem>, song: SongItem): QueueAppendPlan {
    val existing = queue.indexOfFirst { it.sameIdentityAs(song) }
    if (existing >= 0) return QueueAppendPlan(queue, existing)

    // Whole-video Bilibili items (cid == null) and already-expanded parts (cid != null) of the
    // same BVID represent the same playback target; reuse the queued part instead of appending
    // a duplicate P1 at the end of the queue.
    val songBvid = song.biliBvidOrNull()
    if (songBvid != null) {
        val songPlaybackCid = song.biliPlaybackCidOrNull()
        val cidMatch = if (songPlaybackCid != null) {
            queue.indexOfFirst {
                it.biliBvidOrNull() == songBvid && it.biliPlaybackCidOrNull() == songPlaybackCid
            }
        } else {
            -1
        }
        if (cidMatch >= 0) return QueueAppendPlan(queue, cidMatch)

        if (song.biliCidOrNull() == null) {
            val existingForVideo = queue.indexOfFirst { it.biliBvidOrNull() == songBvid && it.biliCidOrNull() != null }
            if (existingForVideo >= 0) return QueueAppendPlan(queue, existingForVideo)
        }
    }

    return QueueAppendPlan(queue + song, queue.size)
}
