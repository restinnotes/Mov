package moe.ouom.neriplayer.ui.viewmodel.tab

enum class SearchSource {
    YOUTUBE_MUSIC,
    NETEASE,
    BILIBILI,
    LINK_RECOGNITION
}

enum class NeteaseExploreSearchType(val apiType: Int) {
    SONG(apiType = 1),
    PLAYLIST(apiType = 1000),
    ARTIST(apiType = 100),
    PODCAST(apiType = 1009),
    VOICE(apiType = 2000)
}

internal val classicalNeteaseSearchTypes = listOf(
    NeteaseExploreSearchType.SONG,
    NeteaseExploreSearchType.PLAYLIST,
    NeteaseExploreSearchType.PODCAST,
    NeteaseExploreSearchType.VOICE
)

internal fun NeteaseExploreSearchType.forClassical(): NeteaseExploreSearchType =
    takeIf { it in classicalNeteaseSearchTypes } ?: NeteaseExploreSearchType.SONG
