package moe.ouom.neriplayer.core.classical.queue

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.api.bili.selectBiliPlaybackPage
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.persistence.mergeBiliPartsIntoQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

/**
 * Bilibili 整视频进队列 + 队列分组合显示。
 *
 * 背景：点播只会把当前分P（常为 P1）放入队列，同一视频的其余分P丢失；
 * 队列里同一视频的多个分P应该成组显示（合集大标题默认展开，点标题收缩）。
 *
 * - 视频标题存在 album 第 4 段（见 buildBiliSongAlbum），随队列持久化；
 *   stableKey 不含 album 原文，新旧格式身份一致。
 * - 扩展永不阻塞点播：先播当前分P，后台拉取整视频后把缺失分P插到当前项之后；
 *   切歌后晚到结果直接丢弃。
 */

/** Build whole-video part songs for [info] (all pages, titled for group headers). */
fun buildBiliVideoPartSongs(
    info: BiliClient.VideoBasicInfo,
    coverUrl: String
): List<SongItem> {
    val canonicalTitle = info.originalTitle?.takeIf { it.isNotBlank() } ?: info.title
    return info.pages.map { page ->
        buildBiliPartSong(page, info, coverUrl, canonicalTitle)
    }
}

data class BiliPartsMergeResult(
    val queue: List<SongItem>,
    val currentIndex: Int
)

/**
 * Complete the tapped work in page order, retaining the other queued works.
 *
 * - Aborts (null) when the playing item no longer matches [tappedKey].
 * - Parts already present anywhere in the queue (same bvid + cid) are skipped.
 * - Single-part videos can repair a stale title without adding or moving rows.
 * Pure function, unit tested.
 */
fun mergeBiliVideoPartsAfterCurrent(
    queue: List<SongItem>,
    currentIndex: Int,
    tappedKey: String,
    parts: List<SongItem>,
    resolvedRootCid: Long? = null
): BiliPartsMergeResult? {
    val tapped = queue.getOrNull(currentIndex) ?: return null
    if (tapped.stableKey() != tappedKey) return null
    if (parts.isEmpty()) return null
    val tappedBvid = tapped.biliBvidOrNull() ?: return null
    if (parts.size == 1) {
        val part = parts.single()
        val cid = resolvedRootCid ?: tapped.biliPlaybackCidOrNull()
        if (part.biliBvidOrNull() != tappedBvid || (cid != null && cid != part.biliCidOrNull())) return null
        if (part.biliVideoTitleOrNull() == null || tapped.name == part.name) return null
        val updated = queue.toMutableList()
        updated[currentIndex] = tapped.withBiliPageMetadata(part, isMultiPart = false)
        return BiliPartsMergeResult(updated, currentIndex)
    }
    // Search results represent a whole video without a CID. Playback resolves
    // those to the matching page (or P1); retain that item's stable identity so
    // the active media remains valid while completing the rest of the work.
    val rootPage = if (tapped.biliCidOrNull() == null) {
        parts.firstOrNull { it.biliCidOrNull() == (resolvedRootCid ?: tapped.biliPlaybackCidOrNull()) }
            ?: parts.firstOrNull { it.name == tapped.name } ?: parts.first()
    } else null
    val presentCids = queue.mapNotNullTo(HashSet()) { song ->
        if (song.biliBvidOrNull() == tappedBvid) song.biliCidOrNull() else null
    }
    val hasDuplicateRoot = rootPage != null && rootPage.biliCidOrNull() in presentCids
    rootPage?.biliCidOrNull()?.let(presentCids::add)
    val missing = parts.filter { part ->
        val cid = part.biliCidOrNull()
        cid == null || cid !in presentCids
    }
    if (missing.isEmpty() && !hasDuplicateRoot) return null
    // Keep the work in page order even when the resumed part is P5. Other works
    // retain their relative order, and existing duplicates/extra parts are retained.
    val firstVideoIndex = queue.indexOfFirst { it.biliBvidOrNull() == tappedBvid }
    val remaining = queue.filter { it.biliBvidOrNull() == tappedBvid }.toMutableList()
    val orderedParts = parts.map { part ->
        if (part === rootPage) {
            remaining.remove(tapped)
            val rootCid = part.biliCidOrNull()
            if (rootCid != null) {
                remaining.removeAll { it.biliCidOrNull() == rootCid }
            }
            tapped.withBiliPageMetadata(part, isMultiPart = true)
        } else {
            val existingIndex = remaining.indexOfFirst { it.biliCidOrNull() == part.biliCidOrNull() }
            if (existingIndex >= 0) remaining.removeAt(existingIndex).copy(album = part.album) else part
        }
    } + remaining
    val merged = queue.take(firstVideoIndex) + orderedParts +
        queue.drop(firstVideoIndex).filterNot { it.biliBvidOrNull() == tappedBvid }
    return BiliPartsMergeResult(merged, merged.indexOfFirst { it.stableKey() == tappedKey })
}

sealed interface BiliQueueRow {
    /** Collapsible group header for one consecutive same-video run (2+ items). */
    data class GroupHeader(
        val groupKey: String,
        val bvid: String,
        val title: String,
        val count: Int,
        val firstQueueIndex: Int,
        /** Sum of part durations; unknown (0) durations contribute nothing. */
        val totalDurationMs: Long = 0L
    ) : BiliQueueRow {
        fun containsQueueIndex(queueIndex: Int): Boolean =
            queueIndex >= firstQueueIndex && queueIndex < firstQueueIndex + count
    }

    data class Song(
        val song: SongItem,
        val queueIndex: Int,
        /** Non-null when rendered under a group header. */
        val groupKey: String?
    ) : BiliQueueRow
}

/**
 * Group consecutive same-bvid runs (2+ items) under collapsible headers.
 * Single items and non-Bili songs render as plain rows. Non-consecutive runs
 * of one bvid form independent groups. When [isolatedIndices] is non-empty,
 * items inside [isolatedIndices] never merge with items outside it (used to
 * keep a dragged group header key stable until drop). Pure function, unit tested.
 */
fun groupConsecutiveBiliRuns(
    songs: List<SongItem>,
    isolatedIndices: Set<Int> = emptySet()
): List<BiliQueueRow> {
    if (songs.isEmpty()) return emptyList()
    val rows = ArrayList<BiliQueueRow>(songs.size)
    var index = 0
    while (index < songs.size) {
        val song = songs[index]
        val bvid = song.biliBvidOrNull()
        if (bvid.isNullOrBlank()) {
            rows += BiliQueueRow.Song(song = song, queueIndex = index, groupKey = null)
            index += 1
            continue
        }
        val startIsolated = index in isolatedIndices
        var end = index + 1
        while (
            end < songs.size &&
            songs[end].biliBvidOrNull() == bvid &&
            (end in isolatedIndices) == startIsolated
        ) {
            end += 1
        }
        if (end - index < 2) {
            rows += BiliQueueRow.Song(song = song, queueIndex = index, groupKey = null)
            index += 1
            continue
        }
        val groupKey = "$bvid@${songs[index].stableKey()}"
        val title = songs[index].biliVideoTitleOrNull()?.takeIf { it.isNotBlank() }
            ?: songs[index].name
        rows += BiliQueueRow.GroupHeader(
            groupKey = groupKey,
            bvid = bvid,
            title = title,
            count = end - index,
            firstQueueIndex = index,
            totalDurationMs = (index until end).sumOf { songs[it].durationMs.coerceAtLeast(0L) }
        )
        for (i in index until end) {
            rows += BiliQueueRow.Song(
                song = songs[i],
                queueIndex = i,
                groupKey = groupKey
            )
        }
        index = end
    }
    return rows
}

/** True when [bvid] appears in two or more non-contiguous runs in [songs]. */
fun hasSplitBiliGroupRuns(songs: List<SongItem>, bvid: String): Boolean {
    if (bvid.isBlank() || songs.size < 2) return false
    var runs = 0
    var inRun = false
    for (song in songs) {
        if (song.biliBvidOrNull() == bvid) {
            if (!inRun) {
                runs += 1
                if (runs >= 2) return true
                inRun = true
            }
        } else {
            inRun = false
        }
    }
    return false
}

/**
 * Move a contiguous block [fromStart, fromStart + fromCount) to [destStart] in the
 * resulting list. Pure function, unit tested.
 */
fun <T> moveQueueBlock(
    items: List<T>,
    fromStart: Int,
    fromCount: Int,
    destStart: Int
): List<T>? {
    if (fromCount < 1 || fromStart < 0 || fromStart + fromCount > items.size) return null
    if (destStart < 0 || destStart > items.size - fromCount || destStart == fromStart) return null
    val moved = items.subList(fromStart, fromStart + fromCount).toList()
    val remaining = ArrayList<T>(items.size - fromCount)
    for (i in items.indices) {
        if (i < fromStart || i >= fromStart + fromCount) remaining += items[i]
    }
    val result = ArrayList<T>(items.size)
    result.addAll(remaining.subList(0, destStart))
    result.addAll(moved)
    result.addAll(remaining.subList(destStart, remaining.size))
    return result
}

/**
 * Gather all non-contiguous runs of [bvid] into one contiguous group anchored at
 * [anchorIndex]. Pure permutation: preserves all items, remaps [currentIndex], and
 * sorts by [pageOrderByCid] when all gathered parts have distinct identities.
 */
fun mergeSplitBiliGroup(
    songs: List<SongItem>,
    bvid: String,
    anchorIndex: Int,
    currentIndex: Int,
    pageOrderByCid: Map<Long, Int> = emptyMap()
): BiliPartsMergeResult? {
    if (bvid.isBlank() || songs.size < 2) return null
    if (!hasSplitBiliGroupRuns(songs, bvid)) return null

    val matchIndices = ArrayList<Int>()
    val nonMatchIndices = ArrayList<Int>()
    songs.forEachIndexed { idx, song ->
        if (song.biliBvidOrNull() == bvid) matchIndices += idx else nonMatchIndices += idx
    }
    if (matchIndices.size < 2) return null

    val effectiveAnchor = if (anchorIndex in songs.indices && songs[anchorIndex].biliBvidOrNull() == bvid) {
        anchorIndex
    } else {
        matchIndices.first()
    }
    val nonMatchBefore = nonMatchIndices.count { it < effectiveAnchor }

    val orderedMatches = matchIndices.toMutableList()
    if (pageOrderByCid.isNotEmpty()) {
        val seenKeys = HashSet<String>(matchIndices.size)
        val distinctParts = matchIndices.all { idx -> seenKeys.add(songs[idx].stableKey()) }
        if (distinctParts) {
            val pageByIndex = HashMap<Int, Int>(matchIndices.size)
            for (idx in matchIndices) {
                val cid = songs[idx].biliCidOrNull() ?: songs[idx].biliPlaybackCidOrNull()
                val page = cid?.let { pageOrderByCid[it] }?.takeIf { it > 0 }
                if (page != null) pageByIndex[idx] = page
            }
            if (pageByIndex.size >= 2) {
                orderedMatches.sortWith(compareBy<Int>({ pageByIndex[it] ?: Int.MAX_VALUE }, { it }))
            }
        }
    }

    val newOrder = ArrayList<Int>(songs.size)
    newOrder.addAll(nonMatchIndices.subList(0, nonMatchBefore))
    newOrder.addAll(orderedMatches)
    newOrder.addAll(nonMatchIndices.subList(nonMatchBefore, nonMatchIndices.size))

    val merged = newOrder.map { songs[it] }
    val nextCurrent = if (currentIndex in songs.indices) {
        newOrder.indexOf(currentIndex).takeIf { it >= 0 } ?: currentIndex
    } else {
        currentIndex
    }
    return BiliPartsMergeResult(queue = merged, currentIndex = nextCurrent)
}

data class BiliQueueSummary(
    /** Group headers plus ungrouped items: one per video/standalone song. */
    val workCount: Int,
    val itemCount: Int,
    val totalDurationMs: Long
)

/**
 * Queue header stats for the classical sheet ("3 个作品 · 9 个分P · 共 …").
 * Uses the same grouping as the list, so counts match what is rendered.
 * Pure function, unit tested.
 */
fun summarizeBiliQueue(songs: List<SongItem>): BiliQueueSummary {
    val rows = groupConsecutiveBiliRuns(songs)
    val workCount = rows.count { row ->
        row is BiliQueueRow.GroupHeader || (row is BiliQueueRow.Song && row.groupKey == null)
    }
    return BiliQueueSummary(
        workCount = workCount,
        itemCount = songs.size,
        totalDurationMs = songs.sumOf { it.durationMs.coerceAtLeast(0L) }
    )
}

/**
 * Tiny TTL LRU for video page lists: tapping the same video repeatedly must
 * not hit the view API every time. Pure logic (time injected), unit tested.
 */
class BiliVideoInfoCache(
    private val maxEntries: Int = 32,
    private val ttlMs: Long = 30 * 60 * 1000L,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private data class Entry(val info: BiliClient.VideoBasicInfo, val storedAtMs: Long)

    private val map = LinkedHashMap<String, Entry>(16, 0.75f, true)

    @Synchronized
    fun get(
        bvid: String,
        localeTag: String = moe.ouom.neriplayer.core.api.bili.BiliLocale.currentTargetLanguage() ?: "raw"
    ): BiliClient.VideoBasicInfo? {
        val key = "$bvid|$localeTag"
        val entry = map[key] ?: return null
        if (nowMs() - entry.storedAtMs > ttlMs) {
            map.remove(key)
            return null
        }
        return entry.info
    }

    @Synchronized
    fun put(
        bvid: String,
        info: BiliClient.VideoBasicInfo,
        localeTag: String = if (info.isTranslated) {
            moe.ouom.neriplayer.core.api.bili.BiliLocale.currentTargetLanguage() ?: "raw"
        } else {
            "raw"
        }
    ) {
        map["$bvid|$localeTag"] = Entry(info, nowMs())
        while (map.size > maxEntries) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }

    @Synchronized
    fun getOriginal(bvid: String): BiliClient.VideoBasicInfo? = get(bvid, "raw")

    @Synchronized
    fun putOriginal(bvid: String, info: BiliClient.VideoBasicInfo) = put(bvid, info, "raw")

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/**
 * Decide whether starting playback on [song] should auto-expand its sibling parts in the queue.
 *
 * Whole-video Bilibili items (no CID, e.g. favorites, playlists, search, auto-advance) expand by
 * default; explicit single-part items (CID present, e.g. a saved part in a local playlist) only
 * expand when the caller opts in via [expandParts].
 */
internal fun shouldExpandBiliPartsOnPlayback(
    song: SongItem,
    expandParts: Boolean,
    classicalEnabled: Boolean,
    isLocalCommand: Boolean,
    isListenTogetherActive: Boolean,
    previousQueueSong: SongItem?,
    allowWholeVideoAutoExpand: Boolean = true
): Boolean {
    val bvid = song.biliBvidOrNull() ?: return false
    if (!classicalEnabled || !isLocalCommand || isListenTogetherActive) return false
    if (bvid == previousQueueSong?.biliBvidOrNull()) return false
    return expandParts || (allowWholeVideoAutoExpand && song.biliCidOrNull() == null)
}

/** Process-wide page-list cache shared by play-path expansions. */
internal val sharedBiliVideoInfoCache = BiliVideoInfoCache()

/**
 * Expand the currently playing Bilibili video to its whole page list.
 *
 * Called in background right after a direct tap starts playback: the tapped
 * part keeps playing, missing sibling parts are inserted right after it.
 * Aborts when the user has moved on (song key mismatch). Returns true when the queue changed.
 */
internal suspend fun PlayerManager.expandBiliVideoPartsAfterCurrent(
    tappedKey: String,
    client: BiliClient,
    infoCache: BiliVideoInfoCache = sharedBiliVideoInfoCache,
    expectedQueue: List<SongItem>? = null
): Boolean {
    val tapped = withContext(Dispatchers.Main.immediate) {
        currentPlaylist.getOrNull(currentIndex)
    } ?: return false
    if (tapped.stableKey() != tappedKey) return false
    val bvid = tapped.biliBvidOrNull() ?: return false
    val info = infoCache.getOriginal(bvid)
        ?: runCatching { client.getOriginalVideoBasicInfoByBvid(bvid) }.getOrNull()
            ?.also { infoCache.putOriginal(bvid, it) }
        ?: return false
    if (info.pages.isEmpty()) return false
    if (currentSongFlow.value?.stableKey() != tappedKey) return false
    val parts = buildBiliVideoPartSongs(info, tapped.coverUrl.orEmpty())
    return withContext(Dispatchers.Main.immediate) {
        if (currentSongFlow.value?.stableKey() != tappedKey ||
            (expectedQueue != null && currentPlaylist !== expectedQueue)) false
        else mergeBiliPartsIntoQueue(
            tappedKey, parts,
            resolvedRootCid = tapped.biliPlaybackCidOrNull() ?: selectBiliPlaybackPage(info.pages, tapped.name)?.cid
        )
    }
}
