package moe.ouom.neriplayer.core.classical.playlists

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A candidate was heard, not merely in a catalogue; keep its real source/part references. */
internal data class HistorySaveRequest<T>(val key: String, val name: String, val tracks: List<T>)
internal data class HistorySaveResult(
    val saved: Map<String, String>,
    val skipped: Set<String>,
    val failed: Set<String>,
    val savedTrackCounts: Map<String, Int> = emptyMap(),
)

// Older versions persisted the middle-ellipsized name. Recognise it without renaming
// an existing local playlist or creating a second copy when the name limit changes.
private const val LEGACY_PLAYLIST_NAME_LENGTH = 10

internal fun legacyHistoryPlaylistName(name: String): String =
    historyPlaylistName(name, LEGACY_PLAYLIST_NAME_LENGTH)

internal fun historyPlaylistNames(name: String, maxLength: Int): Set<String> =
    linkedSetOf(historyPlaylistName(name, maxLength), name.trim(), legacyHistoryPlaylistName(name))

internal fun historyPlaylistName(name: String, maxLength: Int): String {
    val full = name.trim()
    if (full.length <= maxLength) return full
    // Preserve both the readable prefix and the catalogue/No. at the end. Never split a surrogate pair.
    val front = (maxLength - 1) / 2
    return full.take(front).dropLastWhile(Char::isHighSurrogate) + "…" +
        full.takeLast(maxLength - 1 - front).dropWhile(Char::isLowSurrogate)
}

/** A single mutex covers all smart saves on this device, including another statistics screen or a
 * second tap. Re-read normal local names for every write: never replace an existing user playlist. */
internal class HistoryPlaylistSaver {
    private val writes = Mutex()
    suspend fun <T> save(
        requests: List<HistorySaveRequest<T>>,
        maxNameLength: Int,
        occupied: (String) -> Boolean,
        create: suspend (String, List<T>) -> String,
    ): HistorySaveResult = writes.withLock {
        val saved = linkedMapOf<String, String>()
        val savedTrackCounts = linkedMapOf<String, Int>()
        val skipped = linkedSetOf<String>()
        val failed = linkedSetOf<String>()
        val used = hashSetOf<String>()
        for (item in requests.distinctBy { it.key }) {
            currentCoroutineContext().ensureActive()
            val short = historyPlaylistName(item.name, maxNameLength)
            val key = short.lowercase(Locale.ROOT)
            try {
                when {
                    short.isBlank() || item.tracks.isEmpty() -> failed += item.key
                    key in used || historyPlaylistNames(item.name, maxNameLength).any(occupied) -> skipped += item.key
                    else -> {
                        saved[item.key] = create(short, item.tracks)
                        savedTrackCounts[item.key] = item.tracks.size
                        used += key
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed += item.key }
        }
        HistorySaveResult(saved, skipped, failed, savedTrackCounts)
    }
}
