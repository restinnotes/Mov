package moe.ouom.neriplayer.ui.viewmodel.album

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.platform.youtube.isYouTubeMusicSong
import moe.ouom.neriplayer.ui.viewmodel.artist.parseNeteaseArtistsFromSongDetail
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import org.json.JSONObject

internal fun isNeteaseAlbumNavigationSource(song: SongItem): Boolean {
    val channelId = song.channelId?.trim()
    val isNeteaseChannel = channelId.equals("netease", ignoreCase = true)
    if (!channelId.isNullOrBlank() && !isNeteaseChannel) return false
    if (song.album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)) return false
    if (channelId.equals("youtubeMusic", ignoreCase = true) || isYouTubeMusicSong(song)) {
        return false
    }

    val isManagedNeteaseDownload = song.id > 0L && listOfNotNull(
        song.localFileName,
        song.localFilePath,
        song.mediaUri
    ).any { reference ->
        reference.contains("netease -", ignoreCase = true) ||
            reference.contains("netease%20-", ignoreCase = true)
    }
    if (isNeteaseChannel ||
        song.album.startsWith(PlayerManager.NETEASE_SOURCE_TAG, ignoreCase = true) ||
        song.mediaUri?.contains("music.163.com", ignoreCase = true) == true ||
        isManagedNeteaseDownload
    ) {
        return true
    }

    if (song.isLocalSong()) return false
    val hasCachedArtists = song.neteaseArtists.orEmpty().any { it.id > 0L && it.name.isNotBlank() }
    val hasNeteaseCover = listOfNotNull(
        song.coverUrl,
        song.originalCoverUrl,
        song.customCoverUrl
    ).any { it.contains("music.126.net", ignoreCase = true) }
    return song.albumId > 0L || hasCachedArtists || hasNeteaseCover
}

internal fun neteaseAlbumDisplayName(song: SongItem): String {
    return song.album.removePrefix(PlayerManager.NETEASE_SOURCE_TAG).trim()
}

internal fun buildKnownNeteaseAlbumSummary(song: SongItem): AlbumSummary? {
    if (!isNeteaseAlbumNavigationSource(song)) return null
    if (song.albumId <= 0L) return null

    return AlbumSummary(
        id = song.albumId,
        name = neteaseAlbumDisplayName(song),
        picUrl = song.coverUrl.orEmpty(),
        size = 0
    )
}

internal fun resolveNeteaseSongDetailId(song: SongItem): Long? {
    if (!isNeteaseAlbumNavigationSource(song)) return null
    return song.audioId?.toLongOrNull()?.takeIf { it > 0L }
        ?: song.id.takeIf { it > 0L }
        ?: song.matchedSongId?.toLongOrNull()?.takeIf { it > 0L }
}

internal suspend fun resolveNeteaseAlbum(song: SongItem): AlbumSummary? {
    buildKnownNeteaseAlbumSummary(song)?.let { return it }
    val songId = resolveNeteaseSongDetailId(song) ?: return null

    return withContext(Dispatchers.IO) {
        val raw = AppContainer.neteaseClient.getSongDetail(listOf(songId))
        parseNeteaseAlbumSummaryFromSongDetail(
            raw = raw,
            fallbackName = song.album,
            fallbackCoverUrl = song.coverUrl
        )
    }
}

internal suspend fun resolveNeteaseArtistsForNavigation(song: SongItem): List<NeteaseArtistSummary> {
    val cached = song.neteaseArtists.orEmpty().filter { it.id > 0L && it.name.isNotBlank() }
    if (cached.isNotEmpty()) return cached.distinctBy { it.id }
    val songId = resolveNeteaseSongDetailId(song) ?: return emptyList()
    return withContext(Dispatchers.IO) {
        val raw = AppContainer.neteaseClient.getSongDetail(listOf(songId))
        parseNeteaseArtistsFromSongDetail(raw).distinctBy { it.id }
    }
}

internal fun parseNeteaseAlbumSummaryFromSongDetail(
    raw: String,
    fallbackName: String,
    fallbackCoverUrl: String?
): AlbumSummary? {
    val root = JSONObject(raw)
    if (root.optInt("code", -1) != 200) return null

    val song = root.optJSONArray("songs")?.optJSONObject(0) ?: return null
    val album = song.optJSONObject("al") ?: song.optJSONObject("album") ?: return null
    val albumId = album.optLong("id", 0L)
    if (albumId <= 0L) return null

    val name = album.optString("name", "").trim().ifBlank {
        fallbackName.removePrefix(PlayerManager.NETEASE_SOURCE_TAG).trim()
    }
    val coverUrl = album.optString("picUrl", "").trim()
        .ifBlank { fallbackCoverUrl.orEmpty() }
        .replaceFirst("http://", "https://")

    return AlbumSummary(
        id = albumId,
        name = name,
        picUrl = coverUrl,
        size = album.optInt("size", 0).coerceAtLeast(0)
    )
}
