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

internal enum class MovRecordingSource { BILIBILI, YOUTUBE, NETEASE, LOCAL, UNKNOWN }

internal data class ClassicalRecentPlayback(
    val key: String,
    val title: String,
    val lastPartTitle: String?,
    val source: MovRecordingSource,
    val song: SongItem
)

internal fun SongItem.movRecordingSource(): MovRecordingSource {
    return when {
        channelId.equals("bilibili", ignoreCase = true) ||
            album.substringBefore('|').equals(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true) ->
            MovRecordingSource.BILIBILI
        channelId?.lowercase(Locale.ROOT) in setOf("youtube", "youtubemusic", "youtube_music") ||
            extractYouTubeMusicVideoId(mediaUri) != null -> MovRecordingSource.YOUTUBE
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
internal fun classicalRecentWorks(songs: List<SongItem>): List<ClassicalRecentPlayback> {
    val sourcePairs = songs.map { song -> song to song.movRecordingSource() }
    val officialBvByAid = sourcePairs.asSequence()
        .filter { (_, source) -> source == MovRecordingSource.BILIBILI }
        .mapNotNull { (song) ->
            val av = song.explicitBiliAid()
            val bv = song.biliBvidOrNull()
            if (av != null && bv != null) av to bv else null
        }
        .groupBy({ it.first }, { it.second }).mapValues { (_, ids) -> ids.distinct().singleOrNull() }

    val groups = sourcePairs.groupBy { (song, source) ->
        val av = song.explicitBiliAid()
        val bvid = if (source == MovRecordingSource.BILIBILI) {
            song.biliBvidOrNull() ?: officialBvByAid[av]
        } else null
        when {
            bvid != null -> "bili:bv:$bvid"
            source == MovRecordingSource.BILIBILI && av != null -> "bili:av:$av"
            else -> "${source.name}:${song.stableKey()}"
        }
    }

    return groups.map { (key, entries) ->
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
            song = latest
        )
    }
}

internal fun expandedBrowseCount(current: Int, total: Int): Int =
    (current.toLong().coerceAtLeast(3) + 6).coerceAtMost(total.coerceAtLeast(0).toLong()).toInt()

internal fun formatClassicalDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}
