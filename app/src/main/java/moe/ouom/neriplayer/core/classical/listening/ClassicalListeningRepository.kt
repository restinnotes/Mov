package moe.ouom.neriplayer.core.classical.listening

import android.content.Context
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.data.model.remoteSourceIdentityOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem

internal fun TrackStat.listeningMeasure() = SourceMeasure(identityKey, customName?.takeIf { it.isNotBlank() } ?: name, totalListenMs, playCount, customCoverUrl ?: coverUrl)

// A downloaded Bili/YouTube source can have a localFilePath; it is still not an artist tag.
// The original provider lives in the canonical key even when the old TrackStat omitted channelId.
internal fun SongItem.withListeningOrigin(key: String): SongItem {
    val withKey = copy(sourceStableKey = key)
    return when (val provider = withKey.remoteSourceIdentityOrNull()?.album) {
        "bilibili", "netease", "youtube_music" -> withKey.copy(channelId = provider)
        else -> withKey
    }
}

/** Stats snapshots omit artist provenance and descriptions. No cross-provider search or synthetic credits. */
internal fun listeningSources(stats: List<TrackStat>, dailyStats: List<PlaybackStatBucket>): Map<String, SongItem> {
    val out = linkedMapOf<String, SongItem>()
    for (s in stats) out[s.identityKey] = s.toPlaybackStatsSongItem().withListeningOrigin(s.identityKey)
    for (b in dailyStats) {
        if (b.identityKey !in out) out[b.identityKey] = SongItem(
            id = b.id, name = b.name, artist = b.artist, album = b.album, albumId = b.albumId,
            durationMs = b.durationMs, coverUrl = b.coverUrl, mediaUri = b.mediaUri,
            localFilePath = b.localFilePath, localFileName = b.localFileName,
            customName = b.customName, customArtist = b.customArtist
        ).withListeningOrigin(b.identityKey)
    }
    return out
}

/** Scoped to the open screen or explicit request; stale sources are discarded along with private history. */
internal class LocalListeningEvidence {
    private data class Snapshot(
        val generation: Long,
        val entries: Map<String, Pair<SongItem, RecordingRecognition?>>,
    )
    @Volatile private var last = Snapshot(-1, emptyMap())

    suspend fun resolve(context: Context, sources: Map<String, SongItem>): Map<String, RecordingRecognition> =
        withContext(Dispatchers.IO) {
            if (!ClassicalCatalog.enabled) return@withContext emptyMap()
            val generation = ClassicalCatalog.listeningEvidenceGeneration()
            val previous = last.takeIf { it.generation == generation }?.entries.orEmpty()
            val next = linkedMapOf<String, Pair<SongItem, RecordingRecognition?>>()
            for ((key, song) in sources) {
                currentCoroutineContext().ensureActive()
                val cached = previous[key]
                next[key] = if (cached != null && cached.first == song) cached else {
                    val recognition = try {
                        ClassicalCatalog.recognize(context.applicationContext, song, allowNetwork = false).let { r ->
                            // Stats need confirmed credits + join keys, not an archive of raw descriptions/comments.
                            r.copy(source = r.source.copy(parentTitle = "", partTitle = "", uploader = "",
                                description = "", artistCredit = ""), candidates = emptyList(), years = emptyList(), arrangers = emptyList())
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: java.io.IOException) {
                        null // Missing/corrupt local catalogue cannot be replaced by the uploader's name.
                    } catch (_: android.database.sqlite.SQLiteException) {
                        null
                    } catch (_: org.json.JSONException) {
                        null // A corrupt cached source is unrecognised; the rest of the stats list remains usable.
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                    song to recognition
                }
            }
            currentCoroutineContext().ensureActive()
            last = Snapshot(generation, next)
            next.mapNotNull { (key, value) -> value.second?.let { key to it } }.toMap()
        }
}

/** Used by smart playlists and recommendations. Pull once, when opened/triggered. No timer, account, or network. */
suspend fun loadClassicalListeningProfile(
    context: Context, stats: List<TrackStat>, dailyStats: List<PlaybackStatBucket>,
    nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()
): ClassicalListeningProfile {
    if (!ClassicalCatalog.enabled || (stats.isEmpty() && dailyStats.isEmpty())) return ClassicalListeningProfile()
    return withContext(Dispatchers.Default) {
        val evidence = LocalListeningEvidence().resolve(context, listeningSources(stats, dailyStats))
        buildClassicalListeningProfile(stats.map { it.listeningMeasure() },
            dailyStats.map { DayMeasure(it.identityKey, it.dayStartAt, it.totalListenMs) }, evidence, nowMillis, zone)
    }
}
