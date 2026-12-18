package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.R

enum class LibraryTab(val labelResId: Int) {
    COLLECTION(R.string.mov_library_all),
    OFFLINE(R.string.library_offline),
    LOCAL(R.string.library_tab_local),
    FAVORITE(R.string.library_tab_favorite),
    YTMUSIC(R.string.library_tab_youtube_music),
    NETEASE(R.string.library_tab_netease),
    NETEASEALBUM(R.string.library_tab_netease_album),
    BILI(R.string.library_tab_bilibili),
    QQMUSIC(R.string.library_tab_qqmusic)
}

internal fun libraryTabDisplayOrder(
    isInternational: Boolean,
    youtubeEnabled: Boolean = true,
    classical: Boolean = false,
    neteaseLoggedIn: Boolean = false
): List<LibraryTab> {
    val orderedTabs = if (classical) {
        buildList {
            add(LibraryTab.COLLECTION)
            add(LibraryTab.LOCAL)
            add(LibraryTab.BILI)
            add(LibraryTab.NETEASE)
            if (youtubeEnabled) add(LibraryTab.YTMUSIC)
            add(LibraryTab.OFFLINE)
        }
    } else if (isInternational && youtubeEnabled) {
        listOf(
            LibraryTab.LOCAL,
            LibraryTab.FAVORITE,
            LibraryTab.YTMUSIC,
            LibraryTab.NETEASE,
            LibraryTab.BILI,
            LibraryTab.QQMUSIC
        )
    } else {
        listOf(
            LibraryTab.LOCAL,
            LibraryTab.FAVORITE,
            LibraryTab.NETEASE,
            LibraryTab.YTMUSIC,
            LibraryTab.BILI,
            LibraryTab.QQMUSIC
        )
    }
    return if (youtubeEnabled) orderedTabs else orderedTabs - LibraryTab.YTMUSIC
}

/** Old saved tabs still open their corresponding shelf; no playlist IDs or contents change. */
internal fun LibraryTab.asVisibleLibraryTab(classical: Boolean): LibraryTab = when {
    this == LibraryTab.NETEASEALBUM -> LibraryTab.NETEASE
    classical && this == LibraryTab.FAVORITE -> LibraryTab.COLLECTION
    else -> this
}
