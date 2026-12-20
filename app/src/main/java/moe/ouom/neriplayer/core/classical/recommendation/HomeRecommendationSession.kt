package moe.ouom.neriplayer.core.classical.recommendation

import android.content.Context
import android.os.SystemClock
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalLibrarySource
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.readClassicalLibrarySources
import moe.ouom.neriplayer.core.classical.catalog.verifyClassicalLibrarySource
import moe.ouom.neriplayer.core.classical.listening.ClassicalListeningProfile
import moe.ouom.neriplayer.core.classical.listening.loadClassicalListeningProfile
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.TrackStat

internal data class HomeRecording(val source: ClassicalLibrarySource, val song: SongItem,
    val reason: ListeningReason, val expires: Long, val verification: RecordingRecognition)

/** Scoped to the visible home/lifecycle and current account. Stores no signed URLs or credentials.
 * Network checks are only made on opening/explicit refresh, never on playback progress, by a worker
 * or by the expiry deadline. On tap a fresh check still precedes handing the song to Mov's player. */
/** Fresh video info can enrich a bare folder title with description credits (e.g. orchestra).
 * Allow monotonic enrichment while still failing closed on non-performances, changed works/cast,
 * or a newly discovered performance cluster that the listener already heard. */
internal fun stillMatchesHomeRecommendation(
    old: RecordingRecognition,
    fresh: RecordingRecognition,
    profile: ClassicalListeningProfile? = null
): Boolean {
    if (fresh.kind != old.kind || fresh.kind != ContentKind.PERFORMANCE) return false
    val freshWorks = fresh.works.map { it.id }.toSet()
    if (!freshWorks.containsAll(old.works.map { it.id })) return false
    val freshPerformers = fresh.performers.map { it.id }.toSet()
    if (!freshPerformers.containsAll(old.performers.map { it.id })) return false
    val freshCluster = fresh.performanceCluster?.id
    val oldCluster = old.performanceCluster?.id
    if (oldCluster != null && freshCluster != oldCluster) return false
    if (oldCluster == null && freshCluster != null && profile != null) {
        if (freshWorks.any { w -> (profile.listenedMsByRecording[freshCluster to w] ?: 0L) > 0L }) {
            return false
        }
    }
    return true
}

internal class HomeRecommendationSession(private val context: Context) {
    private data class LocalRanking(val totals: List<TrackStat>, val days: List<PlaybackStatBucket>, val at: Long,
        val profile: ClassicalListeningProfile, val sources: Map<String, ClassicalLibrarySource>,
        val ranked: List<List<Suggested>>)
    // Only reuse a manual page turn in the same session, for the same historical snapshots.
    // Local playlist/download/account changes replace this session. Reopening page 1 rereads the library.
    private var lastRanking: LocalRanking? = null
    private data class Proof(val checked: SongItem?, val until: Long)
    private val proofs = object : LinkedHashMap<SongItem, Proof>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SongItem, Proof>?) = size > 64
    }
    // Recognition already has its own generation-aware LRU. Don't keep a second stale result
    // keyed only by SongItem: the same title may acquire fresh upstream evidence on playback.
    private suspend fun recognize(song: SongItem): RecordingRecognition =
        ClassicalCatalog.recognize(context, song, allowNetwork = false)
    private suspend fun proofFor(source: ClassicalLibrarySource, online: Boolean, force: Boolean = false): Proof {
        if (source.isReadableLocal) return Proof(verifyClassicalLibrarySource(context, source, false), Long.MAX_VALUE)
        val now = SystemClock.elapsedRealtime()
        if (!online) return Proof(null, now)
        if (!force) synchronized(proofs) { proofs[source.song] }?.takeIf { it.until > now }?.let { return it }
        val song = withTimeoutOrNull(4_000L) { verifyClassicalLibrarySource(context, source, true) }
        val proof = Proof(song, SystemClock.elapsedRealtime() + if (song == null) 60_000L else 120_000L)
        synchronized(proofs) { proofs[source.song] = proof }
        return proof
    }
    suspend fun load(online: Boolean, batch: Int, updateGroups: suspend (Int) -> Unit, publish: suspend (List<HomeRecording>) -> Unit) = withContext(Dispatchers.IO) {
        if (!ClassicalCatalog.enabled) { publish(emptyList()); return@withContext }
        val stats = AppContainer.playbackStatsRepo
        val totals = stats.statsFlow.value
        val days = stats.dailyStatsFlow.value
        val now = SystemClock.elapsedRealtime()
        val cached = lastRanking?.takeIf {
            batch > 0 && it.totals === totals && it.days === days && now - it.at in 0L..120_000L
        }
        val snapshot = cached ?: run {
            val profile = loadClassicalListeningProfile(context, totals, days)
            if (profile.workScores.isEmpty() && profile.performerScores.isEmpty() &&
                profile.periodScores.isEmpty() && profile.genreScores.isEmpty()) {
                lastRanking = null; publish(emptyList()); return@withContext
            }
            val sources = readClassicalLibrarySources(context, includeBili = online).associateBy { it.song.stableKey() }
            val facts = sources.map { (key, source) ->
                coroutineContext.ensureActive()
                HomeFact(key, source.isReadableLocal, recognize(source.song))
            }
            LocalRanking(totals, days, now, profile, sources, rankForHome(facts, profile)).also { lastRanking = it }
        }
        val sources = snapshot.sources
        val ranked = snapshot.ranked
        updateGroups(ranked.size)
        val accepted = mutableListOf<HomeRecording>()
        chooseVerifiedHomePage(ranked, batch, verify = { suggestion ->
            val source = sources.getValue(suggestion.fact.key)
            val proof = proofFor(source, online)
            val fresh = proof.checked ?: return@chooseVerifiedHomePage null
            val freshRecognition = recognize(fresh)
            if (!stillMatchesHomeRecommendation(suggestion.fact.recognition, freshRecognition, snapshot.profile)) null else {
                HomeRecording(source, fresh, suggestion.reason, proof.until, freshRecognition).also {
                    accepted += it
                    publish(accepted.toList())
                }
            }
        })
        publish(accepted.toList())
    }

    suspend fun resolveTap(row: HomeRecording, online: Boolean): SongItem? = withContext(Dispatchers.IO) {
        val song = proofFor(row.source, online, force = true).checked ?: return@withContext null
        song.takeIf { stillMatchesHomeRecommendation(row.verification, recognize(it), lastRanking?.profile) }
    }
}
