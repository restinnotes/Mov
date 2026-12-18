package moe.ouom.neriplayer.core.classical

import java.util.Locale
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

/** A display projection only: same parent, different CIDs are separate performances. */
internal fun classicalRecentWorks(songs: List<SongItem>): List<SongItem> =
    songs.distinctBy { song ->
        val parent = song.biliBvidOrNull()
        val part = song.biliCidOrNull()
        if (parent != null && part != null) "bv:$parent:$part" else "song:${song.stableKey()}"
    }

internal fun expandedBrowseCount(current: Int, total: Int): Int =
    (current.toLong().coerceAtLeast(3) + 6).coerceAtMost(total.coerceAtLeast(0).toLong()).toInt()

internal fun formatClassicalDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}
