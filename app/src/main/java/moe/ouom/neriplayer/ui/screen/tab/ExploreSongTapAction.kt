package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem

internal enum class ExploreSongTapAction { PLAY_RESULTS, PICK_BILI_PART, PLAY_BILI_COLLECTION }

internal fun shouldShowBiliPartsPicker(song: SongItem): Boolean {
    return song.album == PlayerManager.BILI_SOURCE_TAG ||
        song.album.startsWith("${PlayerManager.BILI_SOURCE_TAG}|")
}

internal fun exploreSongTapAction(song: SongItem, classical: Boolean): ExploreSongTapAction = when {
    !shouldShowBiliPartsPicker(song) -> ExploreSongTapAction.PLAY_RESULTS
    classical -> ExploreSongTapAction.PLAY_BILI_COLLECTION
    else -> ExploreSongTapAction.PICK_BILI_PART
}
