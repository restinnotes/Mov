package moe.ouom.neriplayer.core.api.bili

import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

internal class BiliLoginRequired : IOException()

internal data class BiliFollow(
    val mid: Long,
    val name: String,
    val avatar: String,
    val sign: String,
)

internal data class BiliVideoPartition(
    val tid: Int,
    val tname: String,
    val tidV2: Int = 0,
    val tnameV2: String = "",
    val pubdateSec: Long = 0L,
) {
    val isMusic: Boolean
        get() = isBiliMusicPartition(tid, tname, tidV2, tnameV2)

    val displayName: String
        get() = tname.trim().ifBlank { tnameV2.trim() }
}

internal data class BiliFeedVideo(
    val video: BiliClient.UploaderVideo,
    val partitionName: String = "",
)

internal data class BiliDynamicVideoPage(
    val items: List<BiliClient.UploaderVideo>,
    val offset: String,
    val hasMore: Boolean,
)

internal data class BiliForwardedOrigin(
    val authorMid: Long,
    val authorName: String,
    val authorAvatar: String,
    val text: String,
    val images: List<String> = emptyList(),
    val video: BiliClient.UploaderVideo? = null,
)

internal data class BiliPost(
    val id: String,
    val up: BiliFollow,
    val published: Long,
    val publishedLabel: String = "",
    val title: String = "",
    val text: String = "",
    val images: List<String> = emptyList(),
    val forwarded: BiliForwardedOrigin? = null,
    val isMusicRelated: Boolean = false,
)

internal data class BiliDynamicPostPage(
    val items: List<BiliPost>,
    val offset: String,
    val hasMore: Boolean,
)

internal val BILI_MUSIC_TIDS: Set<Int> = setOf(
    3,   // 音乐
    28,  // 原创音乐
    29,  // 音乐现场
    30,  // VOCALOID·UTAU
    31,  // 翻唱
    59,  // 演奏
    130, // 音乐综合
    193, // MV
    194, // 电音
    243, // 乐评盘点
    244, // 音乐教学
    265, // AI音乐
    266, // 音乐粉丝饭拍
    267, // 电台
)

internal val BILI_MUSIC_TID_V2S: Set<Int> = setOf(
    1003, // 音乐
    2016, // 原创音乐
    2017, // MV
    2018, // 音乐现场
    2019, // 乐迷饭拍
    2020, // 翻唱
    2021, // 演奏
    2022, // VOCALOID
    2023, // AI音乐
    2024, // 音乐教学
    2025, // 乐评盘点
    2026, // 音乐综合
    2027, // 电台
)

internal val BILI_MUSIC_TNAMES: Set<String> = setOf(
    "音乐",
    "原创音乐",
    "音乐现场",
    "VOCALOID·UTAU",
    "VOCALOID",
    "翻唱",
    "演奏",
    "音乐综合",
    "MV",
    "电音",
    "乐评盘点",
    "音乐教学",
    "AI音乐",
    "音乐粉丝饭拍",
    "乐迷饭拍",
)

internal fun isBiliMusicPartition(
    tid: Int,
    tname: String = "",
    tidV2: Int = 0,
    tnameV2: String = "",
): Boolean {
    if (tid in BILI_MUSIC_TIDS || tidV2 in BILI_MUSIC_TID_V2S) return true
    val cleanName = tname.trim()
    val cleanNameV2 = tnameV2.trim()
    return (cleanName.isNotEmpty() && cleanName in BILI_MUSIC_TNAMES) ||
        (cleanNameV2.isNotEmpty() && cleanNameV2 in BILI_MUSIC_TNAMES)
}

internal fun parseBiliVideoPartition(data: JSONObject): BiliVideoPartition {
    return BiliVideoPartition(
        tid = data.optInt("tid", 0),
        tname = data.optCleanString("tname"),
        tidV2 = data.optInt("tid_v2", 0),
        tnameV2 = data.optCleanString("tname_v2"),
        pubdateSec = data.optLong("pubdate", 0L).takeIf { it > 0L } ?: data.optLong("ctime", 0L),
    )
}

internal suspend fun collectBiliFollowings(fetch: suspend (Int) -> JSONObject): List<BiliFollow> {
    val result = linkedMapOf<Long, BiliFollow>()
    var page = 1
    var received = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val data = fetch(page++)
        val rows = data.optJSONArray("list")
        val total = data.optInt("total", -1)
        if (rows == null || rows.length() == 0) {
            if (received < total || (rows == null && total < 0)) throw IOException("Incomplete followings")
            break
        }
        val before = result.size
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val mid = row.optLong("mid")
            val name = row.optCleanString("uname")
            if (mid > 0 && name.isNotEmpty()) {
                result[mid] = BiliFollow(
                    mid = mid,
                    name = name,
                    avatar = normalizeBiliImageUrl(row.optCleanString("face")),
                    sign = row.optCleanString("sign"),
                )
            }
        }
        received += rows.length()
        if (before == result.size) throw IOException("No new followings")
        if (if (total >= 0) received >= total else rows.length() < 50) break
    }
    return result.values.toList()
}

internal fun parseBiliDynamicVideoFeed(data: JSONObject): BiliDynamicVideoPage {
    val items = data.optJSONArray("items")
    val videos = buildList {
        if (items != null) {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                if (!item.optBoolean("visible", true)) continue
                val modules = item.optJSONObject("modules") ?: continue
                val author = modules.optJSONObject("module_author") ?: continue
                val dynamic = modules.optJSONObject("module_dynamic") ?: continue
                val major = dynamic.optJSONObject("major") ?: continue
                val video = parseDynamicVideoMajor(major, author) ?: continue
                add(video)
            }
        }
    }
    val offset = data.optCleanString("offset")
    val hasMore = data.optBoolean("has_more", false) && offset.isNotEmpty()
    return BiliDynamicVideoPage(items = videos, offset = offset, hasMore = hasMore)
}

internal fun parseBiliDynamicPostFeed(data: JSONObject): BiliDynamicPostPage {
    val items = data.optJSONArray("items")
    val posts = buildList {
        if (items != null) {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                if (!item.optBoolean("visible", true)) continue
                val post = parseBiliDynamicPostItem(item) ?: continue
                add(post)
            }
        }
    }
    val offset = data.optCleanString("offset")
    val hasMore = data.optBoolean("has_more", false) && offset.isNotEmpty()
    return BiliDynamicPostPage(items = posts, offset = offset, hasMore = hasMore)
}

internal fun parseBiliDynamicPostItem(item: JSONObject): BiliPost? {
    val id = item.optCleanString("id_str")
    if (id.isEmpty()) return null
    val type = item.optCleanString("type")
    if (type == "DYNAMIC_TYPE_AV" || type == "DYNAMIC_TYPE_UGC_SEASON" || type == "DYNAMIC_TYPE_PGC") {
        return null
    }
    val modules = item.optJSONObject("modules") ?: return null
    val author = modules.optJSONObject("module_author") ?: return null
    val mid = author.optLong("mid")
    val name = author.optCleanString("name")
    if (mid <= 0L || name.isEmpty()) return null
    val dynamic = modules.optJSONObject("module_dynamic") ?: return null
    val major = dynamic.optJSONObject("major")
    if (major?.has("archive") == true || major?.has("ugc_season") == true) return null

    val (title, bodyText, images) = extractDynamicContent(dynamic)
    val forwarded = item.optJSONObject("orig")?.let(::parseForwardedOrigin)
    if (title.isEmpty() && bodyText.isEmpty() && images.isEmpty() && forwarded == null) return null

    val up = BiliFollow(
        mid = mid,
        name = name,
        avatar = normalizeBiliImageUrl(author.optCleanString("face")),
        sign = "",
    )
    return BiliPost(
        id = id,
        up = up,
        published = author.optLong("pub_ts", 0L),
        publishedLabel = author.optCleanString("pub_time"),
        title = title,
        text = bodyText,
        images = images,
        forwarded = forwarded,
    )
}

private fun parseForwardedOrigin(orig: JSONObject): BiliForwardedOrigin? {
    val modules = orig.optJSONObject("modules") ?: return null
    val author = modules.optJSONObject("module_author")
    val dynamic = modules.optJSONObject("module_dynamic") ?: return null
    val major = dynamic.optJSONObject("major")
    val video = if (major != null && author != null) parseDynamicVideoMajor(major, author) else null
    val (origTitle, origBody, origImages) = extractDynamicContent(dynamic)
    val noneTips = major?.optJSONObject("none")?.optCleanString("tips").orEmpty()
    val text = listOf(origTitle, origBody, noneTips)
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString("\n")
        .trim()
    if (video == null && text.isEmpty() && origImages.isEmpty()) return null
    return BiliForwardedOrigin(
        authorMid = author?.optLong("mid", 0L) ?: 0L,
        authorName = author?.optCleanString("name").orEmpty(),
        authorAvatar = normalizeBiliImageUrl(author?.optCleanString("face")),
        text = text,
        images = origImages,
        video = video,
    )
}

private data class ExtractedDynamicContent(
    val title: String,
    val text: String,
    val images: List<String>,
)

private fun extractDynamicContent(dynamic: JSONObject): ExtractedDynamicContent {
    val major = dynamic.optJSONObject("major")
    val opus = major?.optJSONObject("opus")
    val draw = major?.optJSONObject("draw")
    val article = major?.optJSONObject("article")
    val music = major?.optJSONObject("music")
    val common = major?.optJSONObject("common")
    val liveRcmd = major?.optJSONObject("live_rcmd")

    val title = opus?.optCleanString("title")?.takeIf { it.isNotEmpty() }
        ?: article?.optCleanString("title")?.takeIf { it.isNotEmpty() }
        ?: music?.optCleanString("title")?.takeIf { it.isNotEmpty() }
        ?: common?.optCleanString("title")?.takeIf { it.isNotEmpty() }
        ?: ""

    val descObj = dynamic.optJSONObject("desc")
    val descText = descObj?.optCleanString("text")?.takeIf { it.isNotEmpty() }
        ?: extractRichTextNodes(descObj?.optJSONArray("rich_text_nodes"))
    val opusText = opus?.optJSONObject("summary")?.let { summary ->
        summary.optCleanString("text").ifEmpty { extractRichTextNodes(summary.optJSONArray("rich_text_nodes")) }
    }.orEmpty()
    val liveInfo = parseLiveRcmd(liveRcmd)

    val text = when {
        opusText.isNotEmpty() -> opusText
        descText.isNotEmpty() -> descText
        article != null -> article.optCleanString("desc")
        music != null -> music.optCleanString("label")
        common != null -> common.optCleanString("desc")
        liveInfo != null -> liveInfo.first
        else -> ""
    }

    val images = buildList {
        opus?.optJSONArray("pics")?.let { pics ->
            for (i in 0 until pics.length()) {
                val url = normalizeBiliImageUrl(pics.optJSONObject(i)?.optCleanString("url"))
                if (url.isNotEmpty()) add(url)
            }
        }
        draw?.optJSONArray("items")?.let { items ->
            for (i in 0 until items.length()) {
                val url = normalizeBiliImageUrl(items.optJSONObject(i)?.optCleanString("src"))
                if (url.isNotEmpty()) add(url)
            }
        }
        article?.optJSONArray("covers")?.let { covers ->
            for (i in 0 until covers.length()) {
                val url = normalizeBiliImageUrl(covers.optString(i))
                if (url.isNotEmpty()) add(url)
            }
        }
        music?.optCleanString("cover")?.let(::normalizeBiliImageUrl)?.takeIf { it.isNotEmpty() }?.let(::add)
        common?.optCleanString("cover")?.let(::normalizeBiliImageUrl)?.takeIf { it.isNotEmpty() }?.let(::add)
        liveInfo?.second?.takeIf { it.isNotEmpty() }?.let(::add)
    }.distinct()

    return ExtractedDynamicContent(title = title, text = text, images = images)
}

private fun parseLiveRcmd(liveRcmd: JSONObject?): Pair<String, String>? {
    val raw = liveRcmd?.optCleanString("content").orEmpty()
    if (raw.isEmpty()) return null
    return runCatching {
        val obj = JSONObject(raw)
        val info = obj.optJSONObject("live_play_info") ?: return@runCatching null
        val title = info.optCleanString("title")
        val cover = normalizeBiliImageUrl(info.optCleanString("cover"))
        if (title.isEmpty() && cover.isEmpty()) null else title to cover
    }.getOrNull()
}

private fun extractRichTextNodes(nodes: JSONArray?): String {
    if (nodes == null || nodes.length() == 0) return ""
    return buildString {
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            val text = node.optCleanString("text").ifEmpty { node.optCleanString("orig_text") }
            append(text)
        }
    }.trim()
}

private fun parseDynamicVideoMajor(
    major: JSONObject,
    author: JSONObject,
): BiliClient.UploaderVideo? {
    val archive = major.optJSONObject("archive") ?: major.optJSONObject("ugc_season") ?: return null
    val bvid = archive.optCleanString("bvid")
    val title = archive.optCleanString("title")
    val aid = archive.optFlexibleLong("aid")
    if (bvid.isEmpty() || title.isEmpty()) return null
    val authorMid = author.optLong("mid", 0L)
    val authorName = author.optCleanString("name")
    val pubTs = author.optLong("pub_ts", 0L).takeIf { it > 0L }
    val play = parseCompactCount(archive.optJSONObject("stat")?.optCleanString("play"))
    return BiliClient.UploaderVideo(
        aid = aid,
        bvid = bvid,
        title = title,
        coverUrl = normalizeBiliImageUrl(archive.optCleanString("cover")),
        durationSec = parseDynamicDurationSeconds(archive.optCleanString("duration_text")),
        uploaderMid = authorMid,
        uploaderName = authorName,
        play = play,
        pubdate = pubTs,
    )
}

private fun parseDynamicDurationSeconds(text: String): Int {
    if (text.isBlank()) return 0
    var total = 0
    for (part in text.trim().split(':')) {
        val value = part.toIntOrNull() ?: return 0
        total = total * 60 + value
    }
    return total
}

private fun parseCompactCount(text: String?): Long? {
    val clean = text?.trim().orEmpty()
    if (clean.isEmpty()) return null
    clean.toLongOrNull()?.let { return it }
    return when {
        clean.endsWith("万") -> clean.dropLast(1).toDoubleOrNull()?.let { (it * 10_000).toLong() }
        clean.endsWith("亿") -> clean.dropLast(1).toDoubleOrNull()?.let { (it * 100_000_000).toLong() }
        else -> null
    }
}

private fun JSONObject.optCleanString(key: String): String {
    if (!has(key) || isNull(key)) return ""
    val value = optString(key, "").trim()
    return if (value == "null") "" else value
}

private fun JSONObject.optFlexibleLong(key: String): Long {
    if (!has(key) || isNull(key)) return 0L
    val value = opt(key)
    return (value as? Number)?.toLong() ?: value?.toString()?.trim()?.toLongOrNull() ?: 0L
}
