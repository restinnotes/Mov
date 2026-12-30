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
    neteaseLoggedIn: Boolean = false,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSources()
): List<LibraryTab> {
    val orderedTabs = if (classical) {
        listOf(
            LibraryTab.COLLECTION,
            LibraryTab.LOCAL,
            LibraryTab.BILI,
            LibraryTab.NETEASE,
            LibraryTab.QQMUSIC,
            LibraryTab.OFFLINE
        )
    } else if (isInternational && youtubeEnabled) {
        listOf(
            LibraryTab.LOCAL,
            LibraryTab.FAVORITE,
            LibraryTab.YTMUSIC,
            LibraryTab.NETEASE,
            LibraryTab.BILI
        )
    } else {
        listOf(
            LibraryTab.LOCAL,
            LibraryTab.FAVORITE,
            LibraryTab.NETEASE,
            LibraryTab.YTMUSIC,
            LibraryTab.BILI
        )
    }
    return orderedTabs.filter { tab ->
        when (tab) {
            LibraryTab.YTMUSIC -> youtubeEnabled && enabledSources.youtube
            LibraryTab.BILI -> enabledSources.bilibili
            LibraryTab.NETEASE, LibraryTab.NETEASEALBUM -> enabledSources.netease
            LibraryTab.QQMUSIC -> enabledSources.qq
            else -> true
        }
    }
}

/** Old saved tabs still open their corresponding shelf; no playlist IDs or contents change. */
internal fun LibraryTab.asVisibleLibraryTab(classical: Boolean): LibraryTab = when {
    this == LibraryTab.NETEASEALBUM -> LibraryTab.NETEASE
    !classical && this == LibraryTab.QQMUSIC -> LibraryTab.LOCAL
    classical && (this == LibraryTab.FAVORITE || this == LibraryTab.YTMUSIC) -> LibraryTab.COLLECTION
    else -> this
}
