package moe.ouom.neriplayer.core.api.bili

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.core.api.bili/BiliSongResolver
 * Updated: 2026/3/23
 */

import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem

private val biliPartPrefixRegex = Regex("^\\d+\\.\\s*")
private val biliPartSeparatorRegex = Regex("\\s[-\\u2013\\u2014]\\s")
private val biliPartBareOrdinalRegex = Regex(
    """(?i)^(?:\d{1,3}|[IVX]{1,5}|(?:CD|Disc|Track|Part|P)\s*\d{1,3})$"""
)
private val biliPartTrackNumberRegex = Regex(
    """(?i)^(?:\d{1,3}\.\s+\S|(?:no|nr)\.?\s*\d{1,3}(?:\s*[,.:–—-]|\s+\S)|[IVX]{1,5}\.\s+\S|第[一二三四五六七八九十\d]+[乐樂]章)"""
)

data class ResolvedBiliSong(
    val avid: Long,
    val cid: Long,
    val videoInfo: BiliClient.VideoBasicInfo,
    val pageInfo: BiliClient.VideoPage?
)

internal fun buildBiliSongAlbum(
    cid: Long? = null,
    bvid: String? = null,
    videoTitle: String? = null,
    resolvedRootCid: Long? = null
): String {
    val normalizedCid = cid?.takeIf { it > 0L }
    // The optional fifth segment pins a resolved root to a page without changing its stable key.
    val rootCid = resolvedRootCid?.takeIf { it > 0L && normalizedCid == null }
    val normalizedBvid = bvid?.trim()?.takeIf { it.isNotEmpty() }
    // 4th segment carries the video title for queue group headers.
    // Parsers only read indices 1/2, and stableKey never includes the raw
    // album string, so old and new items keep identical identity.
    val normalizedTitle = videoTitle?.replace('|', ' ')?.trim()?.takeIf { it.isNotEmpty() }
    if (normalizedCid == null && normalizedBvid == null && normalizedTitle == null && rootCid == null) {
        return PlayerManager.BILI_SOURCE_TAG
    }
    return buildString {
        append(PlayerManager.BILI_SOURCE_TAG)
        append('|')
        normalizedCid?.let(::append)
        if (normalizedBvid != null || normalizedTitle != null || rootCid != null) {
            append('|')
            normalizedBvid?.let(::append)
        }
        if (normalizedTitle != null || rootCid != null) {
            append('|')
            normalizedTitle?.let(::append)
        }
        if (rootCid != null) {
            append('|')
            append(rootCid)
        }
    }
}

internal fun SongItem.biliVideoTitleOrNull(): String? {
    val isBiliSong = channelId.equals("bilibili", ignoreCase = true) ||
        album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)
    if (!isBiliSong) return null

    return album
        .split('|')
        .getOrNull(3)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

// A single page's "part" may just be the uploader's local filename.
internal fun biliPageTitle(videoTitle: String, part: String, pageCount: Int): String =
    if (pageCount == 1 && videoTitle.isNotBlank()) videoTitle else part.ifBlank { videoTitle }

internal fun BiliClient.VideoBasicInfo.pageTitle(page: BiliClient.VideoPage?): String =
    biliPageTitle(title, page?.part.orEmpty(), pages.size)

fun buildBiliPartSong(
    page: BiliClient.VideoPage,
    basicInfo: BiliClient.VideoBasicInfo,
    coverUrl: String,
    videoTitle: String? = null
): SongItem {
    val canonicalTitle = videoTitle
        ?: basicInfo.originalTitle?.takeIf { it.isNotBlank() }
        ?: basicInfo.title
    return buildBiliPartSong(page, basicInfo.aid, basicInfo.bvid, canonicalTitle,
        basicInfo.ownerName, coverUrl, pageCount = basicInfo.pages.size)
}

internal fun buildBiliPartSong(
    page: BiliClient.VideoPage,
    aid: Long,
    bvid: String,
    videoTitle: String,
    ownerName: String,
    coverUrl: String,
    pageCount: Int,
    preserveFullTitle: Boolean = false,
): SongItem {
    val canonicalPart = page.originalPart?.takeIf { it.isNotBlank() } ?: page.part
    val (title, artist) = parseBiliPartMetadata(
        biliPageTitle(videoTitle, canonicalPart, pageCount),
        ownerName,
        preserveFullClassicalTitle = preserveFullTitle || pageCount == 1 ||
            moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled,
    )
    return SongItem(
        id = aid,
        name = title,
        artist = artist,
        album = buildBiliSongAlbum(
            cid = page.cid,
            bvid = bvid,
            videoTitle = videoTitle
        ),
        albumId = 0L,
        durationMs = page.durationSec * 1000L,
        coverUrl = coverUrl,
        channelId = "bilibili",
        audioId = aid.toString(),
        subAudioId = page.cid.toString()
    )
}

internal fun parseBiliPartMetadata(
    part: String,
    fallbackArtist: String,
    preserveFullClassicalTitle: Boolean = false
): Pair<String, String> {
    val rawTitle = part.trim()
    if (preserveFullClassicalTitle) {
        return rawTitle to fallbackArtist
    }
    val normalizedTitle = rawTitle.replace(biliPartPrefixRegex, "").trim().ifBlank { rawTitle }
    val separators = biliPartSeparatorRegex.findAll(normalizedTitle).toList()
    val separatorMatch = separators.singleOrNull() ?: return normalizedTitle to fallbackArtist

    val title = normalizedTitle.substring(0, separatorMatch.range.first).trim()
    val artist = normalizedTitle.substring(separatorMatch.range.last + 1).trim()
    return if (
        title.isBlank() ||
        artist.isBlank() ||
        biliPartBareOrdinalRegex.matches(title) ||
        biliPartTrackNumberRegex.containsMatchIn(artist)
    ) {
        normalizedTitle to fallbackArtist
    } else {
        title to artist
    }
}

suspend fun resolveBiliSong(song: SongItem, client: BiliClient): ResolvedBiliSong? {
    val resolutionSong = song.toBiliResolutionSongOrNull() ?: return null

    val storedCid = resolutionSong.biliPlaybackCidOrNull()
    val storedBvid = resolutionSong.biliBvidOrNull()

    if (storedBvid != null) {
        val resolved = resolveByBvid(
            song = resolutionSong,
            client = client,
            bvid = storedBvid,
            preferredCid = storedCid
        )
        if (resolved != null) return resolved
    }

    if (storedCid != null) {
        val resolved = resolveByCandidates(
            song = resolutionSong,
            client = client,
            preferredCid = storedCid
        )
        if (resolved != null) return resolved
    }

    val direct = resolveDirect(resolutionSong, client)
    val legacy = resolveLegacy(resolutionSong, client)

    return legacy ?: direct
}

/** The same saved IDs [resolveBiliSong] uses for its first view request. */
internal fun SongItem.storedBiliPlaybackIdsOrNull(): BiliPlaybackIds? {
    val source = toBiliResolutionSongOrNull() ?: return null
    val bvid = source.biliBvidOrNull() ?: return null
    val cid = source.biliCidOrNull() ?: return null
    return BiliPlaybackIds(bvid, cid)
}

internal fun SongItem.toBiliResolutionSongOrNull(): SongItem? {
    if (album.startsWith(PlayerManager.BILI_SOURCE_TAG)) {
        return this
    }
    if (!channelId.equals("bilibili", ignoreCase = true)) {
        return null
    }
    val avid = audioId?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: return null
    val cid = biliCidOrNull()
    val bvid = biliBvidOrNull()
    return copy(
        id = avid,
        album = buildBiliSongAlbum(cid = cid, bvid = bvid)
    )
}

internal fun SongItem.biliCidOrNull(): Long? {
    val isBiliSong = channelId.equals("bilibili", ignoreCase = true) ||
        album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)
    if (!isBiliSong) return null

    return subAudioId
        ?.trim()
        ?.toLongOrNull()
        ?.takeIf { it > 0L }
        ?: album
            .substringAfter('|', "")
            .substringBefore('|')
            .trim()
            .toLongOrNull()
            ?.takeIf { it > 0L }
}

/** A resolved search row keeps its original queue/cache identity, but no longer guesses its page from its display title. */
internal fun SongItem.biliPlaybackCidOrNull(): Long? = biliCidOrNull()
    ?: biliBvidOrNull()?.let { album.split('|').getOrNull(4)?.toLongOrNull()?.takeIf { cid -> cid > 0L } }

internal fun SongItem.biliBvidOrNull(): String? {
    val isBiliSong = channelId.equals("bilibili", ignoreCase = true) ||
        album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)
    if (!isBiliSong) return null

    return album
        .split('|')
        .getOrNull(2)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

internal fun selectBiliPlaybackPage(
    pages: List<BiliClient.VideoPage>,
    songName: String,
    preferredCid: Long? = null
): BiliClient.VideoPage? {
    if (preferredCid != null) {
        return pages.firstOrNull { page -> page.cid == preferredCid }
    }
    return pages.firstOrNull { page -> page.part == songName }
        ?: pages.firstOrNull()
}

private suspend fun resolveByBvid(
    song: SongItem,
    client: BiliClient,
    bvid: String,
    preferredCid: Long?
): ResolvedBiliSong? {
    val videoInfo = runCatching { client.getVideoBasicInfoByBvid(bvid) }.getOrNull() ?: return null
    val pageInfo = selectBiliPlaybackPage(
        pages = videoInfo.pages,
        songName = song.name,
        preferredCid = preferredCid
    )
    if (preferredCid != null && pageInfo == null) return null
    return ResolvedBiliSong(
        avid = videoInfo.aid,
        cid = pageInfo?.cid ?: 0L,
        videoInfo = videoInfo,
        pageInfo = pageInfo
    )
}

private suspend fun resolveByCandidates(
    song: SongItem,
    client: BiliClient,
    preferredCid: Long
): ResolvedBiliSong? {
    val direct = runCatching { client.getVideoBasicInfoByAvid(song.id) }.getOrNull()
    val directPage = direct?.pages?.firstOrNull { it.cid == preferredCid }
    if (direct != null && directPage != null) {
        return ResolvedBiliSong(
            avid = song.id,
            cid = directPage.cid,
            videoInfo = direct,
            pageInfo = directPage
        )
    }

    val legacyAvid = song.id / 10_000L
    if (legacyAvid <= 0L) return null

    val legacy = runCatching { client.getVideoBasicInfoByAvid(legacyAvid) }.getOrNull()
    val legacyPage = legacy?.pages?.firstOrNull { it.cid == preferredCid }
    if (legacy != null && legacyPage != null) {
        return ResolvedBiliSong(
            avid = legacyAvid,
            cid = legacyPage.cid,
            videoInfo = legacy,
            pageInfo = legacyPage
        )
    }

    return null
}

private suspend fun resolveDirect(song: SongItem, client: BiliClient): ResolvedBiliSong? {
    val videoInfo = runCatching { client.getVideoBasicInfoByAvid(song.id) }.getOrNull() ?: return null
    val pageInfo = selectBiliPlaybackPage(
        pages = videoInfo.pages,
        songName = song.name
    )

    val looksDirect = pageInfo?.part == song.name || videoInfo.title == song.name ||
        videoInfo.pages.size == 1
    if (!looksDirect) return null

    val cid = pageInfo?.cid ?: 0L
    return ResolvedBiliSong(
        avid = song.id,
        cid = cid,
        videoInfo = videoInfo,
        pageInfo = pageInfo
    )
}

private suspend fun resolveLegacy(song: SongItem, client: BiliClient): ResolvedBiliSong? {
    val legacyAvid = song.id / 10_000L
    val legacyPage = (song.id % 10_000L).toInt()
    if (legacyAvid <= 0L || legacyPage <= 0) return null

    val videoInfo = runCatching { client.getVideoBasicInfoByAvid(legacyAvid) }.getOrNull() ?: return null
    val pageInfo = videoInfo.pages.firstOrNull { page ->
        page.page == legacyPage || page.part == song.name
    } ?: return null

    return ResolvedBiliSong(
        avid = legacyAvid,
        cid = pageInfo.cid,
        videoInfo = videoInfo,
        pageInfo = pageInfo
    )
}
