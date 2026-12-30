package moe.ouom.neriplayer.core.api.bili

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.videoPage(): BiliClient.VideoPage {
    val dim = optJSONObject("dimension")
    val rawPart = optString("part")
    val (part, originalPart) = BiliLocale.preferTranslated(
        optString("translated_part").takeIf { it.isNotBlank() },
        rawPart
    )
    return BiliClient.VideoPage(
        cid = optLong("cid"),
        page = optInt("page"),
        part = part,
        durationSec = optInt("duration"),
        width = dim?.optInt("width") ?: 0,
        height = dim?.optInt("height") ?: 0,
        originalPart = originalPart
    )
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
                val rawEpisodeTitle = entry.optString("title")
                val (episodeTitle, origEpisodeTitle) = BiliLocale.preferTranslated(
                    entry.optString("translated_title").takeIf { it.isNotBlank() },
                    rawEpisodeTitle
                )
                val rawArchiveTitle = arc?.optString("title").orEmpty()
                val (archiveTitle, origArchiveTitle) = BiliLocale.preferTranslated(
                    arc?.optString("translated_title")?.takeIf { it.isNotBlank() },
                    rawArchiveTitle
                )
                val useArchiveTitle = count == 1 || completePages.size == 1
                val title = if (useArchiveTitle) {
                    archiveTitle.ifBlank { episodeTitle }
                } else episodeTitle.ifBlank { archiveTitle }
                val originalTitle = if (useArchiveTitle && archiveTitle.isNotBlank()) {
                    origArchiveTitle
                } else if (!useArchiveTitle && episodeTitle.isNotBlank()) {
                    origEpisodeTitle
                } else {
                    origArchiveTitle ?: origEpisodeTitle
                }
                add(BiliClient.SeasonEpisode(aid, bvid, title,
                    arc?.optJSONObject("author")?.optString("name").orEmpty(),
                    normalizeBiliImageUrl(arc?.optString("pic")), arc?.optInt("duration") ?: 0, completePages,
                    originalTitle = originalTitle))
            }
        }
    }.distinctBy { it.bvid }
    return BiliClient.UgcSeason(id, season.optLong("mid"), season.optString("title"), season.optInt("ep_count"), episodes)
}
