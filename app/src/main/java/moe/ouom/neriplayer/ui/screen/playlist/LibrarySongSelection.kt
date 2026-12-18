package moe.ouom.neriplayer.ui.screen.playlist

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

internal enum class LocalFilesSongTab {
    MANUALLY_ADDED,
    DOWNLOADED
}

internal fun localFilesSongsForTab(
    manuallyAddedSongs: List<SongItem>,
    downloadedSongs: List<SongItem>,
    tab: LocalFilesSongTab
): List<SongItem> {
    return when (tab) {
        LocalFilesSongTab.MANUALLY_ADDED -> manuallyAddedSongs
        LocalFilesSongTab.DOWNLOADED -> downloadedSongs
    }
}

internal fun areDisplayedSongKeysSelected(
    selectedKeys: Set<String>,
    displayedKeys: Set<String>
): Boolean {
    return displayedKeys.isNotEmpty() && displayedKeys.all(selectedKeys::contains)
}

internal fun toggleDisplayedSongSelection(
    selectedKeys: Set<String>,
    displayedKeys: Set<String>
): Set<String> {
    if (displayedKeys.isEmpty()) return selectedKeys
    return if (areDisplayedSongKeysSelected(selectedKeys, displayedKeys)) {
        selectedKeys - displayedKeys
    } else {
        selectedKeys + displayedKeys
    }
}

internal fun <T> snapshotDisplayOrderList(items: List<T>): List<T> {
    return items.toList()
}

internal fun librarySongRowKey(song: SongItem, downloadedFiles: Boolean): String =
    if (downloadedFiles) "download:${song.mediaUri ?: song.localFilePath}" else song.stableKey()

internal fun selectedStoredLocalSongsForExport(
    storedSongs: List<SongItem>,
    selectedKeys: Set<String>,
    downloadedFiles: Boolean = false
): List<SongItem> {
    return storedSongs.filter { librarySongRowKey(it, downloadedFiles) in selectedKeys }
}
