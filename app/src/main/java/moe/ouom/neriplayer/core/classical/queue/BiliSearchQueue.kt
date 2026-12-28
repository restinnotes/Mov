package moe.ouom.neriplayer.core.classical.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.BiliClient.SeasonEpisode
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.api.bili.selectBiliPlaybackPage
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.persistence.applyBiliQueueExpansion
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

private const val MAX_EAGER_PAGELISTS = 8
private const val PARALLEL_PAGELISTS = 2
// Blocking HTTP reads can take a moment to drain after a newer tap cancels the job.
private val searchMetadataSlots = Semaphore(2)

private suspend fun <T> optionalMetadata(block: suspend () -> T): T? = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null // A metadata error must not interrupt playback or switch to a different work.
}

/** Use the publisher's section/episode order, not search rank, title or publication date. */
internal suspend fun resolveBiliSearchWorks(
    info: BiliClient.VideoBasicInfo,
    loadArchives: suspend (Long, Long) -> List<BiliClient.CollectionArchiveItem>,
    loadPages: suspend (String) -> List<BiliClient.VideoPage>
): List<SeasonEpisode> {
    val hit = SeasonEpisode(info.aid, info.bvid, info.title, info.ownerName, info.coverUrl, info.durationSec, info.pages)
    val season = info.ugcSeason ?: return listOf(hit)
    val embedded = season.episodes
    val byBvid = embedded.associateBy { it.bvid }
    val mid = season.mid.takeIf { it > 0 } ?: info.ownerMid
    val works = if (hit.bvid in byBvid && embedded.size >= season.episodeCount) embedded else {
        // Not every view response embeds all sections. Use the existing ordered, paged collection API.
        val listing = if (mid > 0) optionalMetadata { loadArchives(mid, season.id) }.orEmpty() else emptyList()
        val listed = listing.filter { it.aid > 0 && it.bvid.isNotBlank() }.distinctBy { it.bvid }
        val listedIds = listed.mapTo(hashSetOf()) { it.bvid }
        if (hit.bvid in listedIds && listedIds.containsAll(byBvid.keys)) {
            listed.map { a -> byBvid[a.bvid] ?: SeasonEpisode(a.aid, a.bvid, a.title, "", a.coverUrl, a.durationSec, emptyList()) }
        } else if (hit.bvid in byBvid) embedded else return listOf(hit) // unknown position: never move the hit to P1 of another work
    }
    val ordered = works.map { work ->
        if (work.bvid == hit.bvid) hit.copy(pages = hit.pages.ifEmpty { work.pages }) else work
    }
    val missing = ordered.filter { it.pages.isEmpty() }
    if (missing.isEmpty() || missing.size > MAX_EAGER_PAGELISTS) return ordered
    // Fill small gaps without a per-episode "view" fan-out. Large/failed gaps retain one playable
    // row per work; the normal player expansion loads that work's pages when it is reached.
    val pages = coroutineScope {
        missing.chunked(PARALLEL_PAGELISTS).flatMap { chunk ->
            chunk.map { work -> async { work.bvid to optionalMetadata { loadPages(work.bvid) }.orEmpty() } }.awaitAll()
        }.toMap()
    }
    return ordered.map { work -> pages[work.bvid]?.let { work.copy(pages = it) } ?: work }
}

private fun SeasonEpisode.toRootSong() = SongItem(
    id = aid, name = title, artist = ownerName, album = buildBiliSongAlbum(bvid = bvid),
    albumId = 0L, durationMs = durationSec * 1_000L, coverUrl = coverUrl,
    channelId = "bilibili", audioId = aid.toString()
)

/**
 * Insert one ordered block at the first related queue row. All unrelated rows retain their
 * relative order. Keep the active item's identity even if it is a whole-video result without a CID.
 * The true selection is a cursor inside the block, not a reason to rotate it.
 */
internal fun mergeBiliSearchWorks(
    queue: List<SongItem>,
    currentIndex: Int,
    tappedKey: String,
    works: List<SeasonEpisode>
): BiliPartsMergeResult? {
    val tapped = queue.getOrNull(currentIndex) ?: return null
    if (tapped.stableKey() != tappedKey) return null
    val ids = works.mapTo(hashSetOf()) { it.bvid }
    if (tapped.biliBvidOrNull() !in ids) return null
    val related = queue.withIndex().filter { it.value.biliBvidOrNull() in ids }
    val anchor = related.first().index
    val existingByWork = related.groupBy { it.value.biliBvidOrNull() }
    var selected = -1
    val block = buildList {
        for (work in works) {
            val old = existingByWork[work.bvid].orEmpty()
            val pages = work.pages.filter { it.cid > 0 && it.page > 0 }.sortedBy { it.page }.distinctBy { it.cid }
            if (pages.isEmpty()) {
                if (old.isEmpty()) add(work.toRootSong()) else old.forEach { row ->
                    if (row.index == currentIndex) selected = size
                    add(row.value)
                }
                continue
            }
            val knownCids = pages.mapTo(hashSetOf()) { it.cid }
            val byCid = old.groupBy { row ->
                row.value.biliPlaybackCidOrNull() ?: selectBiliPlaybackPage(pages, row.value.name)?.cid
            }
            for (page in pages) {
                val matches = byCid[page.cid].orEmpty()
                val active = matches.firstOrNull { it.index == currentIndex }
                val part = buildBiliPartSong(page, work.aid, work.bvid, work.title, work.ownerName, work.coverUrl, pages.size)
                if (active != null) {
                    selected = size
                    add(tapped.withBiliPageMetadata(part, isMultiPart = pages.size > 1))
                } else {
                    val saved = matches.firstOrNull { it.value.biliCidOrNull() == page.cid }?.value
                    add(saved?.let { it.withBiliPageMetadata(part, isMultiPart = pages.size > 1)
                        .copy(durationMs = it.durationMs) } ?: part)
                }
            }
            // An explicit, now-unlisted CID still belongs to the work. Never silently select a substitute.
            for ((cid, rows) in byCid) if (cid !in knownCids) rows.forEach { row ->
                if (row.index == currentIndex) selected = size
                add(row.value)
            }
        }
    }
    if (selected < 0) return null
    val merged = queue.take(anchor) + block + queue.drop(anchor).filterNot { it.biliBvidOrNull() in ids }
    val index = anchor + selected
    return if (merged == queue && index == currentIndex) null else BiliPartsMergeResult(merged, index)
}

internal fun SongItem.withBiliPageMetadata(part: SongItem, isMultiPart: Boolean): SongItem {
    val archiveTitle = part.biliVideoTitleOrNull()
    val cid = biliCidOrNull()
    val matchesArchiveTitle = name.replace('|', ' ').trim() == archiveTitle || name == biliVideoTitleOrNull()
    val usePartTitle = isMultiPart && customName.isNullOrBlank() && part.name.isNotBlank() &&
        (cid == null || matchesArchiveTitle)
    val albumWithPage = if (cid == null) {
        buildBiliSongAlbum(
            bvid = part.biliBvidOrNull(),
            videoTitle = archiveTitle,
            resolvedRootCid = part.biliCidOrNull()?.takeIf { usePartTitle || biliPlaybackCidOrNull() != null }
        )
    } else part.album
    return copy(
        name = when {
            !isMultiPart && archiveTitle != null -> part.name
            usePartTitle -> part.name
            else -> name
        },
        durationMs = part.durationMs.takeIf { it > 0L } ?: durationMs,
        album = albumWithPage
    )
}

internal suspend fun PlayerManager.expandBiliSearchQueue(tapped: SongItem, client: BiliClient) {
    val bvid = tapped.biliBvidOrNull() ?: return
    val works = searchMetadataSlots.withPermit {
        val cached = sharedBiliVideoInfoCache.get(bvid)
        val info = cached?.takeIf { it.ugcSeason == null || it.ugcSeason.episodes.isNotEmpty() }
            ?: optionalMetadata { client.getSearchQueueVideo(bvid) }?.takeIf { it.bvid == bvid && it.aid > 0 }
                ?.also { sharedBiliVideoInfoCache.put(bvid, it) }
            ?: cached ?: return
        resolveBiliSearchWorks(info, client::getAllCollectionArchives, client::getVideoPageList)
    }
    val key = tapped.stableKey()
    withContext(Dispatchers.Main.immediate) {
        if (currentSongFlow.value?.stableKey() == key && !isListenTogetherActive()) {
            applyBiliQueueExpansion { queue, index -> mergeBiliSearchWorks(queue, index, key, works) }
        }
    }
}
