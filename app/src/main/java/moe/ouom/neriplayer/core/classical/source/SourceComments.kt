package moe.ouom.neriplayer.core.classical.source

import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.qq.QqMusic
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.util.platform.appString
import org.json.JSONArray
import org.json.JSONObject

enum class SourceCommentProvider {
    BILIBILI,
    NETEASE,
    QQ
}

data class SourceCommentTarget(
    val provider: SourceCommentProvider,
    val id: String,
    val title: String = "",
    val subtitle: String = ""
) {
    val key: String get() = "${provider.name.lowercase()}:$id"
}

data class SourceCommentPage(
    val items: List<BiliClient.BiliRichComment>,
    val hasMore: Boolean,
    val nextPage: Int,
    val nextCursor: String = "",
    val total: Long = 0L
)

/**
 * Pure API surface for non-Bilibili song comments (NetEase Cloud Music & QQ Music).
 * Tests supply fakes without touching [AppContainer] or the network.
 */
interface ExternalSourceCommentsApi {
    suspend fun getComments(
        provider: SourceCommentProvider,
        id: String,
        featured: Boolean,
        page: Int,
        pageSize: Int = 20,
        cursor: String = ""
    ): SourceCommentPage

    suspend fun getReplies(
        provider: SourceCommentProvider,
        id: String,
        rootCommentId: String,
        pageSize: Int = 10,
        cursor: String = ""
    ): SourceCommentPage

    suspend fun sendComment(
        provider: SourceCommentProvider,
        id: String,
        message: String,
        rootCommentId: String? = null,
        parentCommentId: String? = null
    ): BiliClient.BiliRichComment
}

private class AppExternalSourceCommentsApi : ExternalSourceCommentsApi {
    override suspend fun getComments(
        provider: SourceCommentProvider,
        id: String,
        featured: Boolean,
        page: Int,
        pageSize: Int,
        cursor: String
    ): SourceCommentPage = when (provider) {
        SourceCommentProvider.NETEASE -> {
            val songId = id.toLongOrNull()?.takeIf { it > 0L }
                ?: throw IOException(appString(R.string.source_netease_invalid_song_id, "Invalid NetEase song ID"))
            AppContainer.neteaseClient.getSongComments(
                songId = songId,
                featured = featured,
                page = page,
                pageSize = pageSize,
                cursor = cursor
            )
        }
        SourceCommentProvider.QQ -> {
            QqMusic.getSongComments(
                songMid = id,
                featured = featured,
                page = page,
                pageSize = pageSize,
                cursor = cursor
            )
        }
        SourceCommentProvider.BILIBILI -> error("Use BiliSourceApi for Bilibili")
    }

    override suspend fun getReplies(
        provider: SourceCommentProvider,
        id: String,
        rootCommentId: String,
        pageSize: Int,
        cursor: String
    ): SourceCommentPage = when (provider) {
        SourceCommentProvider.NETEASE -> {
            val songId = id.toLongOrNull()?.takeIf { it > 0L }
                ?: throw IOException(appString(R.string.source_netease_invalid_song_id, "Invalid NetEase song ID"))
            AppContainer.neteaseClient.getSongCommentReplies(
                songId = songId,
                parentCommentId = rootCommentId,
                limit = pageSize,
                timeCursor = cursor
            )
        }
        SourceCommentProvider.QQ -> SourceCommentPage(
            items = emptyList(),
            hasMore = false,
            nextPage = 1
        )
        SourceCommentProvider.BILIBILI -> error("Use BiliSourceApi for Bilibili")
    }

    override suspend fun sendComment(
        provider: SourceCommentProvider,
        id: String,
        message: String,
        rootCommentId: String?,
        parentCommentId: String?
    ): BiliClient.BiliRichComment = when (provider) {
        SourceCommentProvider.NETEASE -> {
            val songId = id.toLongOrNull()?.takeIf { it > 0L }
                ?: throw IOException(appString(R.string.source_netease_invalid_song_id, "Invalid NetEase song ID"))
            AppContainer.neteaseClient.sendSongComment(
                songId = songId,
                content = message,
                parentCommentId = parentCommentId?.takeIf { it.isNotBlank() }
                    ?: rootCommentId?.takeIf { it.isNotBlank() }
            )
        }
        SourceCommentProvider.QQ -> {
            QqMusic.sendSongComment(
                songMid = id,
                message = message,
                rootCommentId = rootCommentId,
                parentCommentId = parentCommentId
            )
        }
        SourceCommentProvider.BILIBILI -> error("Use BiliSourceApi for Bilibili")
    }
}

/**
 * Bounded LRU cache (first page of featured comments only) for NetEase & QQ Music.
 * Mirrors [BiliSourceRepository]: never blocks playback, never throws on preload.
 */
open class ExternalSourceCommentsRepository(
    private val api: ExternalSourceCommentsApi = AppExternalSourceCommentsApi()
) {
    companion object {
        const val MAX_CACHED_SOURCES = 5
        const val FIRST_PAGE_SIZE = 20
    }

    private val lock = Mutex()
    private val firstPageCache = object : LinkedHashMap<String, SourceCommentPage>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SourceCommentPage>): Boolean {
            return size > MAX_CACHED_SOURCES
        }
    }

    open suspend fun cachedFirstPage(key: String): SourceCommentPage? {
        if (key.isBlank()) return null
        return lock.withLock { firstPageCache[key] }
    }

    open suspend fun loadComments(
        provider: SourceCommentProvider,
        id: String,
        featured: Boolean,
        page: Int,
        pageSize: Int = FIRST_PAGE_SIZE,
        cursor: String = ""
    ): SourceCommentPage? {
        if (id.isBlank() || page < 1) return null
        val cacheKey = "${provider.name.lowercase()}:$id"
        val result = runCatching {
            api.getComments(provider, id, featured, page, pageSize, cursor)
        }.getOrNull() ?: return null
        if (featured && page == 1) {
            lock.withLock { firstPageCache[cacheKey] = result }
        }
        return result
    }

    open suspend fun loadReplies(
        provider: SourceCommentProvider,
        id: String,
        rootCommentId: String,
        pageSize: Int = 10,
        cursor: String = ""
    ): SourceCommentPage? {
        if (id.isBlank() || rootCommentId.isBlank()) return null
        return runCatching {
            api.getReplies(provider, id, rootCommentId, pageSize, cursor)
        }.getOrNull()
    }

    open suspend fun sendComment(
        provider: SourceCommentProvider,
        id: String,
        message: String,
        rootCommentId: String? = null,
        parentCommentId: String? = null
    ): Result<BiliClient.BiliRichComment> = runCatching {
        api.sendComment(provider, id, message, rootCommentId, parentCommentId)
    }
}

// ---------- Pure JSON parsers (shared by clients and JVM unit tests) ----------

internal fun parseNeteaseCommentItem(
    jo: JSONObject,
    rootIdOverride: String? = null
): BiliClient.BiliRichComment? {
    val commentId = jo.optLong("commentId", 0L).takeIf { it > 0L }?.toString()
        ?: jo.optString("commentId").trim().takeIf { it.isNotEmpty() && it != "0" }
        ?: return null
    val user = jo.optJSONObject("user")
    val userName = user?.optString("nickname").orEmpty().trim()
    val userId = user?.optLong("userId", 0L) ?: 0L
    val avatarUrl = user?.optString("avatarUrl").orEmpty().trim().replaceFirst("http://", "https://")
    val content = jo.optString("content").trim()
    val timeMs = jo.optLong("time", 0L)
    val ctimeSec = if (timeMs > 1_000_000_000_000L) timeMs / 1000L else timeMs
    val likedCount = jo.optLong("likedCount", 0L).coerceAtLeast(0L)
    val liked = jo.optBoolean("liked", false)
    val floorInfo = jo.optJSONObject("showFloorComment")
    val replyCount = floorInfo?.optInt("replyCount", 0)
        ?: jo.optInt("replyCount", 0)
    val parentId = jo.optLong("parentCommentId", 0L).takeIf { it > 0L }?.toString() ?: "0"
    val rootId = rootIdOverride ?: if (parentId != "0") parentId else commentId

    val repliedPreview = buildList {
        val beReplied = jo.optJSONArray("beReplied") ?: return@buildList
        for (i in 0 until minOf(beReplied.length(), 3)) {
            val r = beReplied.optJSONObject(i) ?: continue
            val rText = r.optString("content").trim()
            if (rText.isEmpty()) continue
            val rUser = r.optJSONObject("user")
            val rId = r.optLong("beRepliedCommentId", 0L).takeIf { it > 0L }?.toString()
                ?: "${commentId}_r$i"
            add(
                BiliClient.BiliRichComment(
                    rpid = rId,
                    parent = commentId,
                    root = rootId,
                    userMid = rUser?.optLong("userId", 0L) ?: 0L,
                    userName = rUser?.optString("nickname").orEmpty().trim(),
                    avatarUrl = rUser?.optString("avatarUrl").orEmpty().trim()
                        .replaceFirst("http://", "https://"),
                    message = rText,
                    likeCount = 0L,
                    replyCount = 0,
                    ctimeSec = ctimeSec
                )
            )
        }
    }

    return BiliClient.BiliRichComment(
        rpid = commentId,
        parent = parentId,
        root = rootId,
        userMid = userId,
        userName = userName,
        avatarUrl = avatarUrl,
        message = content,
        likeCount = likedCount,
        replyCount = replyCount.coerceAtLeast(0),
        ctimeSec = ctimeSec,
        liked = liked,
        repliesPreview = if (rootIdOverride == null) repliedPreview else emptyList()
    )
}

internal fun parseNeteaseCommentsPage(rawJson: String, page: Int): SourceCommentPage {
    val root = JSONObject(rawJson)
    val code = root.optInt("code", -1)
    if (code != 200) {
        val msg = root.optString("message").ifBlank { root.optString("msg") }
        throw IOException(
            msg.ifBlank {
                appString(R.string.source_netease_comments_load_failed, "Failed to load NetEase comments (code=%d)", code)
            }
        )
    }
    val data = root.optJSONObject("data") ?: JSONObject()
    val arr = data.optJSONArray("comments") ?: JSONArray()
    val items = buildList {
        for (i in 0 until arr.length()) {
            val jo = arr.optJSONObject(i) ?: continue
            parseNeteaseCommentItem(jo)?.let(::add)
        }
    }
    val hasMore = data.optBoolean("hasMore", false)
    val nextCursor = data.optString("cursor").takeIf { it != "null" }.orEmpty().trim()
    val total = data.optLong("totalCount", 0L).coerceAtLeast(0L)
    return SourceCommentPage(
        items = items,
        hasMore = hasMore && items.isNotEmpty(),
        nextPage = page + 1,
        nextCursor = nextCursor,
        total = total
    )
}

internal fun parseNeteaseFloorRepliesPage(
    rawJson: String,
    rootCommentId: String
): SourceCommentPage {
    val root = JSONObject(rawJson)
    val code = root.optInt("code", -1)
    if (code != 200) {
        val msg = root.optString("message").ifBlank { root.optString("msg") }
        throw IOException(
            msg.ifBlank {
                appString(R.string.source_netease_replies_load_failed, "Failed to load NetEase replies (code=%d)", code)
            }
        )
    }
    val data = root.optJSONObject("data") ?: JSONObject()
    val arr = data.optJSONArray("comments") ?: JSONArray()
    val items = buildList {
        for (i in 0 until arr.length()) {
            val jo = arr.optJSONObject(i) ?: continue
            parseNeteaseCommentItem(jo, rootIdOverride = rootCommentId)?.let(::add)
        }
    }
    val hasMore = data.optBoolean("hasMore", false)
    val nextTime = data.optLong("time", 0L).takeIf { it > 0L }?.toString().orEmpty()
    val total = data.optLong("totalCount", 0L).coerceAtLeast(0L)
    return SourceCommentPage(
        items = items,
        hasMore = hasMore && nextTime.isNotEmpty(),
        nextPage = 1,
        nextCursor = nextTime,
        total = total
    )
}

internal fun mapNeteaseSendError(code: Int, message: String): String = when (code) {
    301, 302 -> appString(R.string.source_netease_send_not_logged_in, "Not signed in. Please sign in to NetEase Cloud Music in Settings.")
    250 -> appString(R.string.source_netease_send_restricted, "Action restricted or posting too frequently. Please try again later.")
    405 -> appString(R.string.source_netease_send_too_frequent, "Posting too frequently. Please try again later.")
    400, -462 -> appString(R.string.source_netease_send_risk_control, "Security verification required. Please complete it in the NetEase app.")
    else -> message.ifBlank { appString(R.string.source_netease_send_failed, "Failed to post comment (code=%d)", code) }
}

internal fun parseQqH5HotCommentsPage(rawJson: String): SourceCommentPage {
    val root = JSONObject(rawJson)
    val code = root.optInt("code", -1)
    if (code != 0) {
        throw IOException(appString(R.string.source_qq_hot_comments_load_failed, "Failed to load QQ Music top comments (code=%d)", code))
    }
    val hot = root.optJSONObject("hot_comment") ?: JSONObject()
    val arr = hot.optJSONArray("commentlist") ?: JSONArray()
    val total = hot.optLong("commenttotal", 0L).coerceAtLeast(0L)
        .takeIf { it > 0L }
        ?: root.optJSONObject("comment")?.optLong("commenttotal", 0L)?.coerceAtLeast(0L)
        ?: 0L
    val items = buildList {
        for (i in 0 until arr.length()) {
            val jo = arr.optJSONObject(i) ?: continue
            val cmId = jo.optString("commentid").trim().ifEmpty { continue }
            val rootId = jo.optString("rootcommentid").trim().ifEmpty { cmId }
            val middle = jo.optJSONArray("middlecommentcontent")
            val previews = buildList {
                if (middle != null) {
                    for (j in 0 until minOf(middle.length(), 3)) {
                        val m = middle.optJSONObject(j) ?: continue
                        val content = m.optString("subcommentcontent").trim().ifEmpty { continue }
                        val nick = m.optString("replynick").trim()
                        add(
                            BiliClient.BiliRichComment(
                                rpid = m.optString("subcommentid").trim().ifEmpty { "${cmId}_sub$j" },
                                parent = cmId,
                                root = rootId,
                                userMid = 0L,
                                userName = nick,
                                avatarUrl = "",
                                message = content,
                                likeCount = 0L,
                                replyCount = 0,
                                ctimeSec = jo.optLong("time", 0L)
                            )
                        )
                    }
                }
            }
            add(
                BiliClient.BiliRichComment(
                    rpid = cmId,
                    parent = "0",
                    root = rootId,
                    userMid = 0L,
                    userName = jo.optString("nick").trim(),
                    avatarUrl = jo.optString("avatarurl").trim().replaceFirst("http://", "https://"),
                    message = jo.optString("rootcommentcontent").trim(),
                    likeCount = jo.optLong("praisenum", 0L).coerceAtLeast(0L),
                    replyCount = middle?.length() ?: 0,
                    ctimeSec = jo.optLong("time", 0L),
                    liked = jo.optInt("ispraise", 0) == 1,
                    repliesPreview = previews
                )
            )
        }
    }
    return SourceCommentPage(
        items = items,
        hasMore = false,
        nextPage = 2,
        nextCursor = "",
        total = total
    )
}

internal fun parseQqNewCommentsPage(data: JSONObject, page: Int): SourceCommentPage {
    val cl = data.optJSONObject("CommentList") ?: JSONObject()
    val arr = cl.optJSONArray("Comments") ?: JSONArray()
    val total = cl.optLong("Total", 0L).coerceAtLeast(0L)
    val items = buildList {
        for (i in 0 until arr.length()) {
            val jo = arr.optJSONObject(i) ?: continue
            val cmId = jo.optString("CmId").trim().ifEmpty { continue }
            val subArr = jo.optJSONArray("SubComments")
            val previews = buildList {
                if (subArr != null) {
                    for (j in 0 until minOf(subArr.length(), 3)) {
                        val sub = subArr.optJSONObject(j) ?: continue
                        val content = sub.optString("Content").trim().ifEmpty { continue }
                        add(
                            BiliClient.BiliRichComment(
                                rpid = sub.optString("CmId").trim().ifEmpty { "${cmId}_sub$j" },
                                parent = cmId,
                                root = cmId,
                                userMid = 0L,
                                userName = sub.optString("Nick").trim(),
                                avatarUrl = sub.optString("Avatar").trim()
                                    .replaceFirst("http://", "https://"),
                                message = content,
                                likeCount = sub.optLong("PraiseNum", 0L).coerceAtLeast(0L),
                                replyCount = 0,
                                ctimeSec = sub.optLong("PubTime", 0L)
                            )
                        )
                    }
                }
            }
            val replyCnt = maxOf(jo.optInt("ReplyCnt", 0), subArr?.length() ?: 0)
            add(
                BiliClient.BiliRichComment(
                    rpid = cmId,
                    parent = "0",
                    root = cmId,
                    userMid = 0L,
                    userName = jo.optString("Nick").trim(),
                    avatarUrl = jo.optString("Avatar").trim().replaceFirst("http://", "https://"),
                    message = jo.optString("Content").trim(),
                    likeCount = jo.optLong("PraiseNum", 0L).coerceAtLeast(0L),
                    replyCount = replyCnt,
                    ctimeSec = jo.optLong("PubTime", 0L),
                    liked = jo.optInt("IsPraised", 0) == 1,
                    repliesPreview = previews
                )
            )
        }
    }
    val hasMore = cl.optInt("HasMore", 0) == 1 && items.isNotEmpty()
    val nextCursor = items.lastOrNull()?.rpid.orEmpty()
    return SourceCommentPage(
        items = items,
        hasMore = hasMore,
        nextPage = page + 1,
        nextCursor = nextCursor,
        total = total
    )
}

internal fun mapQqSendError(code: Int, message: String): String = when (code) {
    1000, 104400, 104401 -> appString(R.string.source_qq_send_not_logged_in, "Not signed in or session expired. Please sign in to QQ Music in Settings.")
    10000 -> appString(R.string.source_qq_send_rejected, "QQ Music comment request rejected (invalid parameters or rate limit).")
    else -> message.ifBlank { appString(R.string.source_qq_send_failed, "Failed to post QQ Music comment (code=%d)", code) }
}
