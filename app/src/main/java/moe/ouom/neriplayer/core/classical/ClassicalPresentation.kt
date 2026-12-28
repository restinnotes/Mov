package moe.ouom.neriplayer.core.classical

import java.util.Locale
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.playlist.usage.PlaylistUsageRepository
import moe.ouom.neriplayer.data.playlist.usage.UsageEntry

internal enum class MovRecordingSource { BILIBILI, YOUTUBE, NETEASE, QQ, LOCAL, UNKNOWN }

internal data class ClassicalRecentPlayback(
    val key: String,
    val title: String,
    val lastPartTitle: String?,
    val source: MovRecordingSource,
    val song: SongItem,
    val groupSongs: List<SongItem> = listOf(song),
)

internal fun SongItem.movRecordingSource(): MovRecordingSource {
    return when {
        channelId.equals("bilibili", ignoreCase = true) ||
            album.substringBefore('|').equals(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true) ->
            MovRecordingSource.BILIBILI
        channelId?.lowercase(Locale.ROOT) in setOf("youtube", "youtubemusic", "youtube_music") ||
            extractYouTubeMusicVideoId(mediaUri) != null -> MovRecordingSource.YOUTUBE
        channelId.equals("qq", ignoreCase = true) -> MovRecordingSource.QQ
        channelId.equals("netease", ignoreCase = true) ||
            album.substringBefore('|').equals(PlayerManager.NETEASE_SOURCE_TAG, ignoreCase = true) ->
            MovRecordingSource.NETEASE
        LocalSongSupport.isLocalSong(this) -> MovRecordingSource.LOCAL
        else -> MovRecordingSource.UNKNOWN
    }
}

private fun SongItem.explicitBiliAid(): Long? =
    audioId?.trim()?.toLongOrNull()?.takeIf { it > 0L }

/** Latest-first home projection only. Group manuscripts, never modify the selected recording or
 * the underlying per-recording history. Only use official relations to bridge legacy AV and BV. */
internal fun classicalRecentWorks(
    songs: List<SongItem>,
    currentSong: SongItem? = null,
): List<ClassicalRecentPlayback> {
    val sourcePairs = songs.map { song -> song to song.movRecordingSource() }
    val current = currentSong?.let { it to it.movRecordingSource() }
    val officialBvByAid = (sourcePairs.asSequence() + sequenceOf(current).filterNotNull())
        .filter { (_, source) -> source == MovRecordingSource.BILIBILI }
        .mapNotNull { (song) ->
            val av = song.explicitBiliAid()
            val bv = song.biliBvidOrNull()
            if (av != null && bv != null) av to bv else null
        }
        .groupBy({ it.first }, { it.second }).mapValues { (_, ids) -> ids.distinct().singleOrNull() }

    fun recordingKey(song: SongItem, source: MovRecordingSource): String {
        val av = song.explicitBiliAid()
        val bvid = if (source == MovRecordingSource.BILIBILI) {
            song.biliBvidOrNull() ?: officialBvByAid[av]
        } else null
        return when {
            bvid != null -> "bili:bv:$bvid"
            source == MovRecordingSource.BILIBILI && av != null -> "bili:av:$av"
            else -> "${source.name}:${song.stableKey()}"
        }
    }

    val currentKey = current?.let { (song, source) -> recordingKey(song, source) }
    val groups = sourcePairs.groupBy { (song, source) -> recordingKey(song, source) }
    return groups.filterKeys { it != currentKey }.map { (key, entries) ->
        val (latest, source) = entries.first()
        val parentTitle = if (source == MovRecordingSource.BILIBILI) {
            entries.firstNotNullOfOrNull { it.first.biliVideoTitleOrNull()?.takeIf(String::isNotBlank) }
        } else null
        val lastTitle = latest.displayName().trim()
        ClassicalRecentPlayback(
            key = key,
            title = parentTitle ?: lastTitle,
            lastPartTitle = lastTitle.takeIf { parentTitle != null && it.isNotBlank() && !it.equals(parentTitle.trim(), ignoreCase = true) },
            source = source,
            song = latest,
            groupSongs = entries.map { it.first },
        )
    }
}

/** Recent browsing entries for Bilibili videos are parent manuscripts, not individual parts. */
internal fun classicalRecentBrowsingEntries(entries: List<UsageEntry>, currentSong: SongItem?): List<UsageEntry> {
    if (currentSong == null || currentSong.movRecordingSource() != MovRecordingSource.BILIBILI) return entries
    val currentBvid = currentSong.biliBvidOrNull()
    val currentAid = currentSong.explicitBiliAid()
    return entries.filterNot { entry ->
        if (entry.source != PlaylistUsageRepository.SOURCE_BILI_VIDEO) return@filterNot false
        val browsedBvid = entry.browseId?.trim()?.takeIf(String::isNotEmpty)
        if (currentBvid != null && browsedBvid != null) {
            currentBvid == browsedBvid
        } else {
            currentAid != null && currentAid == entry.id
        }
    }
}

internal fun formatClassicalDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}
