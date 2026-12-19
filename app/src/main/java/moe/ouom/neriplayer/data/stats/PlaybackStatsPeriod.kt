package moe.ouom.neriplayer.data.stats

import java.time.Instant
import java.time.ZoneId

private const val HOT_PLAYLIST_MINUTE_MS = 60_000L
private const val WEEKLY_HOT_PLAYLIST_MIN_LISTEN_MS = 10 * HOT_PLAYLIST_MINUTE_MS
private const val MONTHLY_HOT_PLAYLIST_MIN_LISTEN_MS = 30 * HOT_PLAYLIST_MINUTE_MS

enum class PlaybackStatsPeriod {
    DAY,
    WEEK,
    MONTH,
    YEAR,
    ALL
}

data class PlaybackStatsTimeRange(
    val startInclusive: Long?,
    val endExclusive: Long
)

data class PlaybackStatBucket(
    val dayStartAt: Long,
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val coverUrl: String?,
    val durationMs: Long,
    val totalListenMs: Long,
    val playCount: Int,
    val lastPlayedAt: Long,
    val firstPlayedAt: Long,
    val mediaUri: String?,
    val localFilePath: String?,
    val localFileName: String?,
    val customName: String?,
    val customArtist: String?,
    val customCoverUrl: String?,
    val identityKey: String,
    val clockHours: List<PlaybackClockHour>? = null
)

data class PlaybackStatsHotPlaylist(
    val period: PlaybackStatsPeriod,
    val tracks: List<TrackStat>,
    val totalPlayCount: Long,
    val totalListenMs: Long,
    val usesLegacyBreakdown: Boolean
)

fun PlaybackStatsPeriod.resolvePlaybackStatsTimeRange(
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): PlaybackStatsTimeRange {
    if (this == PlaybackStatsPeriod.ALL) {
        return PlaybackStatsTimeRange(
            startInclusive = null,
            endExclusive = Long.MAX_VALUE
        )
    }

    val tomorrow = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().plusDays(1)
    val days = when (this) {
        PlaybackStatsPeriod.DAY -> 1
        PlaybackStatsPeriod.WEEK -> 7
        PlaybackStatsPeriod.MONTH -> 30
        PlaybackStatsPeriod.YEAR -> 365
        PlaybackStatsPeriod.ALL -> 0
    }
    return PlaybackStatsTimeRange(
        startInclusive = tomorrow.minusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli(),
        endExclusive = tomorrow.atStartOfDay(zone).toInstant().toEpochMilli()
    )
}

fun playbackStatsDayStartAt(millis: Long): Long {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
}

fun aggregatePlaybackStatBuckets(
    buckets: List<PlaybackStatBucket>,
    range: PlaybackStatsTimeRange
): List<TrackStat> {
    val startInclusive = range.startInclusive
    val aggregated = linkedMapOf<String, TrackStat>()
    buckets.asSequence()
        .filter { bucket ->
            startInclusive == null ||
                (bucket.dayStartAt >= startInclusive && bucket.dayStartAt < range.endExclusive)
        }
        .forEach { bucket ->
            val existing = aggregated[bucket.identityKey]
            aggregated[bucket.identityKey] = existing?.mergeWith(bucket) ?: bucket.toTrackStat()
        }
    return aggregated.values.toList()
}

fun aggregatePlaybackStatBucketsForPeriod(
    buckets: List<PlaybackStatBucket>,
    period: PlaybackStatsPeriod,
    nowMillis: Long = System.currentTimeMillis()
): List<TrackStat> {
    return aggregatePlaybackStatBuckets(
        buckets = buckets,
        range = period.resolvePlaybackStatsTimeRange(nowMillis)
    )
}

fun aggregatePlaybackStatsCompatForPeriod(
    stats: List<TrackStat>,
    period: PlaybackStatsPeriod,
    nowMillis: Long = System.currentTimeMillis()
): List<TrackStat> {
    if (period == PlaybackStatsPeriod.ALL) return stats

    val range = period.resolvePlaybackStatsTimeRange(nowMillis)
    val startInclusive = range.startInclusive ?: return stats
    return stats.filter { stat ->
        val firstPlayedAt = stat.firstPlayedAt.takeIf { it > 0L } ?: stat.lastPlayedAt
        firstPlayedAt >= startInclusive && stat.lastPlayedAt < range.endExclusive
    }
}

internal fun buildPlaybackStatsHotPlaylist(
    stats: List<TrackStat>,
    dailyStats: List<PlaybackStatBucket>,
    period: PlaybackStatsPeriod,
    nowMillis: Long = System.currentTimeMillis()
): PlaybackStatsHotPlaylist {
    val usesLegacyBreakdown = period != PlaybackStatsPeriod.ALL &&
        dailyStats.isEmpty() && stats.isNotEmpty()
    val periodStats = when {
        period == PlaybackStatsPeriod.ALL -> stats
        dailyStats.isEmpty() -> aggregatePlaybackStatsCompatForPeriod(
            stats = stats,
            period = period,
            nowMillis = nowMillis
        )
        else -> aggregatePlaybackStatBucketsForPeriod(
            buckets = dailyStats,
            period = period,
            nowMillis = nowMillis
        )
    }
    val minimumListenMs = period.hotPlaylistMinimumListenMs()
    val tracks = periodStats.asSequence()
        .filter { stat ->
            stat.playCount > 0 && stat.totalListenMs >= minimumListenMs
        }
        .sortedWith(
            compareByDescending<TrackStat> { stat -> stat.playCount }
                .thenByDescending { stat -> stat.totalListenMs }
                .thenByDescending { stat -> stat.lastPlayedAt }
                .thenBy { stat -> stat.identityKey }
        )
        .toList()

    return PlaybackStatsHotPlaylist(
        period = period,
        tracks = tracks,
        totalPlayCount = tracks.sumOf { stat -> stat.playCount.toLong() },
        totalListenMs = tracks.sumOf { stat -> stat.totalListenMs },
        usesLegacyBreakdown = usesLegacyBreakdown
    )
}

private fun PlaybackStatsPeriod.hotPlaylistMinimumListenMs(): Long = when (this) {
    PlaybackStatsPeriod.MONTH -> MONTHLY_HOT_PLAYLIST_MIN_LISTEN_MS
    else -> WEEKLY_HOT_PLAYLIST_MIN_LISTEN_MS
}

private fun TrackStat.mergeWith(bucket: PlaybackStatBucket): TrackStat {
    val latest = bucket.takeIf { it.lastPlayedAt >= lastPlayedAt }
    return copy(
        id = latest?.id ?: id,
        name = latest?.name ?: name,
        artist = latest?.artist ?: artist,
        album = latest?.album ?: album,
        albumId = latest?.albumId ?: albumId,
        coverUrl = latest?.coverUrl ?: coverUrl,
        durationMs = latest?.durationMs?.takeIf { it > 0L } ?: durationMs,
        totalListenMs = totalListenMs + bucket.totalListenMs,
        playCount = playCount + bucket.playCount,
        lastPlayedAt = maxOf(lastPlayedAt, bucket.lastPlayedAt),
        firstPlayedAt = minPositive(firstPlayedAt, bucket.firstPlayedAt),
        mediaUri = latest?.mediaUri ?: mediaUri,
        localFilePath = latest?.localFilePath ?: localFilePath,
        localFileName = latest?.localFileName ?: localFileName,
        customName = latest?.customName ?: customName,
        customArtist = latest?.customArtist ?: customArtist,
        customCoverUrl = latest?.customCoverUrl ?: customCoverUrl
    )
}

private fun PlaybackStatBucket.toTrackStat(): TrackStat {
    return TrackStat(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = albumId,
        coverUrl = coverUrl,
        durationMs = durationMs,
        totalListenMs = totalListenMs,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        firstPlayedAt = firstPlayedAt,
        mediaUri = mediaUri,
        localFilePath = localFilePath,
        localFileName = localFileName,
        customName = customName,
        customArtist = customArtist,
        customCoverUrl = customCoverUrl,
        identityKey = identityKey
    )
}

private fun minPositive(left: Long, right: Long): Long {
    return when {
        left <= 0L -> right
        right <= 0L -> left
        else -> minOf(left, right)
    }
}
