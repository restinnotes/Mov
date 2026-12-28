package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.classical.queue.BiliVideoInfoCache
import moe.ouom.neriplayer.data.model.SongItem

internal sealed interface HomeBiliAction {
    data class Play(val song: SongItem, val info: BiliClient.VideoBasicInfo) : HomeBiliAction
    data class Pick(val info: BiliClient.VideoBasicInfo) : HomeBiliAction
    data object Unavailable : HomeBiliAction
}

// Both home shelves browse one submission. A season's other videos are not its parts.
internal suspend fun resolveHomeBiliAction(
    bvid: String,
    cover: String?,
    cache: BiliVideoInfoCache,
    fetch: suspend (String) -> BiliClient.VideoBasicInfo,
): HomeBiliAction {
    if (bvid.isBlank()) return HomeBiliAction.Unavailable
    fun valid(info: BiliClient.VideoBasicInfo) = info.bvid == bvid &&
        info.pages.isNotEmpty() && (info.pages.size > 1 || info.pages.first().cid > 0L)
    val cached = cache.get(bvid)?.takeIf(::valid)
    val info = cached ?: fetch(bvid).takeIf(::valid) ?: return HomeBiliAction.Unavailable
    val page = info.pages.singleOrNull()
    if (cached == null) cache.put(bvid, info)
    if (page == null) return HomeBiliAction.Pick(info)
    val song = buildBiliPartSong(page, info, cover?.takeIf { it.isNotBlank() } ?: info.coverUrl)
    return HomeBiliAction.Play(song, info)
}
