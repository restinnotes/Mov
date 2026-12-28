package moe.ouom.neriplayer.core.api.bili

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.videoPage(): BiliClient.VideoPage {
    val dim = optJSONObject("dimension")
    return BiliClient.VideoPage(optLong("cid"), optInt("page"), optString("part"), optInt("duration"),
        dim?.optInt("width") ?: 0, dim?.optInt("height") ?: 0)
}

internal fun parseBiliVideoPages(array: JSONArray?): List<BiliClient.VideoPage> =
    buildList {
        if (array != null) for (i in 0 until array.length()) {
            array.optJSONObject(i)?.videoPage()?.let(::add)
        }
    }

internal fun parseBiliUgcSeason(season: JSONObject, includeEpisodes: Boolean): BiliClient.UgcSeason? {
    val id = season.optLong("id", season.optLong("season_id")).takeIf { it > 0 } ?: return null
    val episodes = buildList {
        val sections = if (includeEpisodes) season.optJSONArray("sections") else null
        if (sections != null) for (s in 0 until sections.length()) {
            val entries = sections.optJSONObject(s)?.optJSONArray("episodes") ?: continue
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val arc = entry.optJSONObject("arc")
                val aid = entry.optLong("aid", arc?.optLong("aid") ?: 0L)
                val bvid = entry.optString("bvid")
                if (aid <= 0 || bvid.isBlank()) continue
                val count = arc?.optInt("videos") ?: 0
                val pages = parseBiliVideoPages(entry.optJSONArray("pages"))
                    .filter { it.cid > 0 && it.page > 0 }.distinctBy { it.cid }
                // Some responses have just the first page of a 65-P video. That is not the whole work.
                val completePages = when {
                    pages.isNotEmpty() && pages.size >= count -> pages
                    count == 1 -> listOfNotNull(entry.optJSONObject("page")?.videoPage()?.takeIf { it.cid > 0 && it.page > 0 })
                    else -> emptyList()
                }
                val episodeTitle = entry.optString("title")
                val archiveTitle = arc?.optString("title").orEmpty()
                val title = if (count == 1 || completePages.size == 1) {
                    archiveTitle.ifBlank { episodeTitle }
                } else episodeTitle.ifBlank { archiveTitle }
                add(BiliClient.SeasonEpisode(aid, bvid, title,
                    arc?.optJSONObject("author")?.optString("name").orEmpty(),
                    normalizeBiliImageUrl(arc?.optString("pic")), arc?.optInt("duration") ?: 0, completePages))
            }
        }
    }.distinctBy { it.bvid }
    return BiliClient.UgcSeason(id, season.optLong("mid"), season.optString("title"), season.optInt("ep_count"), episodes)
}
