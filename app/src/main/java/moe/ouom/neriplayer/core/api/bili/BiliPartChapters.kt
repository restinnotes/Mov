package moe.ouom.neriplayer.core.api.bili

import org.json.JSONObject
import java.io.IOException

internal data class BiliChapter(val label: String, val startSeconds: Long) {
    val startMs: Long get() = startSeconds * 1_000L
}

internal data class BiliPartChapters(
    val aid: Long,
    val cid: Long,
    val page: Int?,
    val chapters: List<BiliChapter>
) {
    /** A queue index is not a Bilibili page number. Never guess P1 when sharing. */
    fun shareUrl(chapter: BiliChapter): String? =
        page?.let { "https://www.bilibili.com/video/av$aid/?p=$it&t=${chapter.startSeconds}" }
}

/** Only structured type-2 chapters in this part's player response, not heatmap peaks/comments. */
internal fun parseBiliPartChapters(
    data: JSONObject,
    aid: Long,
    cid: Long,
    knownPage: Int? = null
): BiliPartChapters {
    if (aid <= 0 || cid <= 0 || data.optLong("aid") != aid || data.optLong("cid") != cid) {
        throw IOException("Bilibili returned metadata for a different part")
    }
    val points = data.optJSONArray("view_points")
    val chapters = buildList {
        for (i in 0 until (points?.length() ?: 0)) {
            val point = points?.optJSONObject(i) ?: continue
            if (point.optInt("type") != 2) continue
            val label = point.opt("content") as? String ?: continue
            val start = point.optLong("from", -1L)
            if (label.isNotBlank() && start in 0L..Int.MAX_VALUE.toLong()) add(BiliChapter(label, start))
        }
    }.distinctBy { it.startSeconds }.sortedBy { it.startSeconds }
    val page = data.optInt("page_no").takeIf { it > 0 } ?: knownPage?.takeIf { it > 0 }
    return BiliPartChapters(aid, cid, page, chapters)
}
