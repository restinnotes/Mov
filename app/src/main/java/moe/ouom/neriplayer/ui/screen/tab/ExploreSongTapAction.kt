package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem

internal enum class ExploreSongTapAction {
    PLAY_RESULTS, RESOLVE_BILI_PARTS, PICK_BILI_PART, PLAY_PRESERVING_QUEUE, BILI_PARTS_UNAVAILABLE
}

internal fun shouldShowBiliPartsPicker(song: SongItem): Boolean {
    return song.album == PlayerManager.BILI_SOURCE_TAG ||
        song.album.startsWith("${PlayerManager.BILI_SOURCE_TAG}|")
}

internal fun isClassicalBiliSearchResult(song: SongItem): Boolean =
    shouldShowBiliPartsPicker(song) || song.channelId.equals("bilibili", ignoreCase = true)

/** Row taps alone resolve parts. The explicit play icon bypasses the picker. */
internal fun exploreSongTapAction(
    song: SongItem,
    classical: Boolean,
    pageCount: Int? = null,
): ExploreSongTapAction {
    val isBili = if (classical) isClassicalBiliSearchResult(song) else shouldShowBiliPartsPicker(song)
    return when {
        !isBili && classical -> ExploreSongTapAction.PLAY_PRESERVING_QUEUE
        !isBili -> ExploreSongTapAction.PLAY_RESULTS
        pageCount == null -> ExploreSongTapAction.RESOLVE_BILI_PARTS
        pageCount > 1 -> ExploreSongTapAction.PICK_BILI_PART
        !classical -> ExploreSongTapAction.PLAY_RESULTS
        pageCount == 1 -> ExploreSongTapAction.PLAY_PRESERVING_QUEUE
        else -> ExploreSongTapAction.BILI_PARTS_UNAVAILABLE
    }
}
