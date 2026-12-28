package moe.ouom.neriplayer.data.stats

import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem

internal fun TrackStat.toPlaybackStatsSongItem(): SongItem {
    val isBili = album.startsWith(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)
    val base = SongItem(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        coverUrl = coverUrl,
        mediaUri = localFilePath ?: mediaUri,
        localFilePath = localFilePath,
        localFileName = localFileName,
        customName = customName,
        customArtist = customArtist,
        customCoverUrl = customCoverUrl,
        channelId = if (isBili) "bilibili" else null,
        audioId = if (isBili && id > 0L) id.toString() else null,
    )
    val biliCid = if (isBili) base.biliCidOrNull() else null
    return if (biliCid != null) base.copy(subAudioId = biliCid.toString()) else base
}
