@file:Suppress("DEPRECATION")

package moe.ouom.neriplayer.data.stats

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.data.sync.github.SecureTokenStorage
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS_STATE = "mov_open_stats"
private const val PREFS_SECRET = "mov_open_stats_secret"
private const val KEY_ENABLED = "enabled"
private const val KEY_LAST_UPLOAD = "last_upload_at"
private const val KEY_TOKEN = "token"
private const val WORK_PERIODIC = "mov_open_stats_periodic"
private const val WORK_ONCE = "mov_open_stats_once"
private const val MAX_DAYS_PER_BATCH = 31
private const val MAX_ENTRIES_PER_DAY = 100
private const val MAX_DAILY_LISTEN_MS = 24L * 60L * 60L * 1000L
private const val MAX_DAILY_PLAYS = 1000
private const val MAX_PLAYS_PER_ENTRY = 500
private const val MAX_WORKS_PER_ENTRY = 8
private const val MAX_PERFORMERS_PER_ENTRY = 12
private const val MIN_ENTRY_LISTEN_MS = 1000L
private val EARLIEST_DAY = LocalDate.of(2025, 1, 1)

internal val OPEN_STATS_ENTITY_ID_RE = Regex("""^(?:local|wd|oo|mb):[a-zA-Z0-9._~-]{1,96}$""")
internal val OPEN_STATS_CLUSTER_ID_RE = Regex("""^(?:ref:(?:local|mb|wd|oo):[a-zA-Z0-9._~-]{1,96}|take:[a-f0-9]{64})$""")
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

internal data class OpenStatsEntryData(
    val source: String,
    val composerId: String? = null,
    val workIds: List<String> = emptyList(),
    val clusterId: String? = null,
    val performerIds: List<String> = emptyList(),
    val listenMs: Long,
    val plays: Int,
) {
    fun key(): String = listOf(
        source,
        composerId.orEmpty(),
        workIds.joinToString(","),
        clusterId.orEmpty(),
        performerIds.joinToString(","),
    ).joinToString("|")

    fun toJson(): JSONObject {
        val obj = JSONObject()
            .put("source", source)
            .put("listenMs", listenMs)
            .put("plays", plays)
        if (composerId != null) obj.put("composerId", composerId)
        if (workIds.isNotEmpty()) obj.put("workIds", JSONArray(workIds))
        if (clusterId != null) obj.put("clusterId", clusterId)
        if (performerIds.isNotEmpty()) obj.put("performerIds", JSONArray(performerIds))
        return obj
    }
}

internal data class OpenStatsDayData(
    val day: String,
    val entries: List<OpenStatsEntryData>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("day", day)
        .put("entries", JSONArray().apply { entries.forEach { put(it.toJson()) } })
}

internal data class OpenStatsPreview(
    val dayCount: Int,
    val entryCount: Int,
    val recognizedEntryCount: Int,
    val totalListenMs: Long,
    val totalPlays: Int,
    val sources: Map<String, Long>,
    val days: List<OpenStatsDayData>,
)

internal fun openStatsSourceFor(bucket: PlaybackStatBucket, channelId: String?): String {
    val raw = channelId ?: bucket.identityKey.substringAfter('|', "").substringBefore('|', "")
    return when (raw.trim().lowercase()) {
        "bilibili", "bili" -> "bilibili"
        "netease" -> "netease"
        "youtube", "youtube_music", "ytmusic" -> "youtube"
        "qq", "qqmusic" -> "qq"
        "local" -> "local"
        else -> if (bucket.localFilePath != null || bucket.mediaUri?.startsWith("content:") == true || bucket.mediaUri?.startsWith("file:") == true) {
            "local"
        } else {
            "other"
        }
    }
}

private fun uniqueValidIds(ids: Iterable<String>, maxLen: Int): List<String> =
    ids.map { it.trim() }
        .filter { OPEN_STATS_ENTITY_ID_RE.matches(it) }
        .distinct()
        .sorted()
        .take(maxLen)

internal fun buildOpenStatsDays(
    buckets: List<PlaybackStatBucket>,
    counterSnapshot: PlaybackStatsSyncCounterSnapshot,
    localDeviceId: String,
    evidence: Map<String, RecordingRecognition>,
    channelByIdentity: Map<String, String?>,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    windowDays: Int = 30,
): List<OpenStatsDayData> {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val earliest = maxOf(EARLIEST_DAY, today.minusDays(windowDays.coerceIn(1, 400).toLong() - 1L))
    val byDay = linkedMapOf<LocalDate, MutableMap<String, OpenStatsEntryData>>()

    for (bucket in buckets) {
        if (bucket.dayStartAt <= 0L || bucket.dayStartAt > nowMillis) continue
        val date = Instant.ofEpochMilli(bucket.dayStartAt).atZone(zone).toLocalDate()
        if (date < earliest || date > today) continue

        // Filter strictly to this device's shards to prevent cross-device double-counting.
        val shards = counterSnapshot.dailyShards(bucket.dayStartAt, bucket.identityKey)
            .filter { it.deviceId == localDeviceId }
        val listenMs = shards.sumOf { it.totalListenMs.coerceAtLeast(0L) }
        val plays = shards.sumOf { it.playCount.coerceAtLeast(0) }.coerceIn(0, MAX_PLAYS_PER_ENTRY)
        if (listenMs < MIN_ENTRY_LISTEN_MS) continue

        val source = openStatsSourceFor(bucket, channelByIdentity[bucket.identityKey])
        val rec = evidence[bucket.identityKey]?.takeIf { it.kind == ContentKind.PERFORMANCE }
        val composerId = rec?.composers?.singleOrNull()?.id?.takeIf { OPEN_STATS_ENTITY_ID_RE.matches(it) }
        val workIds = rec?.let { uniqueValidIds(it.works.map { w -> w.id }, MAX_WORKS_PER_ENTRY) }.orEmpty()
        val clusterId = rec?.performanceCluster?.id?.takeIf { OPEN_STATS_CLUSTER_ID_RE.matches(it) }
        val performerIds = rec?.let { uniqueValidIds(it.performers.map { p -> p.id }, MAX_PERFORMERS_PER_ENTRY) }.orEmpty()

        val entry = OpenStatsEntryData(
            source = source,
            composerId = composerId,
            workIds = workIds,
            clusterId = clusterId,
            performerIds = performerIds,
            listenMs = listenMs.coerceAtMost(MAX_DAILY_LISTEN_MS),
            plays = plays,
        )
        val merged = byDay.getOrPut(date) { linkedMapOf() }
        val key = entry.key()
        val existing = merged[key]
        merged[key] = if (existing == null) entry else existing.copy(
            listenMs = (existing.listenMs + entry.listenMs).coerceAtMost(MAX_DAILY_LISTEN_MS),
            plays = (existing.plays + entry.plays).coerceAtMost(MAX_PLAYS_PER_ENTRY),
        )
    }

    return byDay.entries.sortedBy { it.key }.mapNotNull { (date, entriesMap) ->
        val sorted = entriesMap.values.sortedByDescending { it.listenMs }.take(MAX_ENTRIES_PER_DAY)
        val bounded = mutableListOf<OpenStatsEntryData>()
        var dayMs = 0L
        var dayPlays = 0
        for (candidate in sorted) {
            val remainingMs = MAX_DAILY_LISTEN_MS - dayMs
            if (remainingMs < MIN_ENTRY_LISTEN_MS) break
            val cappedMs = candidate.listenMs.coerceAtMost(remainingMs)
            val cappedPlays = candidate.plays.coerceAtMost(MAX_DAILY_PLAYS - dayPlays)
            dayMs += cappedMs
            dayPlays += cappedPlays
            bounded.add(candidate.copy(listenMs = cappedMs, plays = cappedPlays))
        }
        if (bounded.isEmpty()) null else OpenStatsDayData(date.toString(), bounded)
    }
}

internal fun summarizeOpenStats(days: List<OpenStatsDayData>): OpenStatsPreview {
    var entryCount = 0
    var recognized = 0
    var totalMs = 0L
    var totalPlays = 0
    val sources = linkedMapOf<String, Long>()
    for (day in days) {
        for (entry in day.entries) {
            entryCount++
            totalMs += entry.listenMs
            totalPlays += entry.plays
            sources[entry.source] = (sources[entry.source] ?: 0L) + entry.listenMs
            if (entry.composerId != null || entry.workIds.isNotEmpty() || entry.clusterId != null || entry.performerIds.isNotEmpty()) {
                recognized++
            }
        }
    }
    return OpenStatsPreview(
        dayCount = days.size,
        entryCount = entryCount,
        recognizedEntryCount = recognized,
        totalListenMs = totalMs,
        totalPlays = totalPlays,
        sources = sources,
        days = days,
    )
}

internal class OpenStatsManager(private val context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
    private val secretPrefs by lazy {
        EncryptedSharedPreferences.create(
            app,
            PREFS_SECRET,
            MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun hasExplicitChoice(): Boolean = prefs.contains(KEY_ENABLED)

    fun lastUploadedAt(): Long = prefs.getLong(KEY_LAST_UPLOAD, 0L)

    fun hasToken(): Boolean = runCatching {
        !secretPrefs.getString(KEY_TOKEN, null).isNullOrBlank()
    }.getOrDefault(false)

    private fun readToken(): String? = secretPrefs.getString(KEY_TOKEN, null)
        ?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }

    private fun getOrCreateToken(): String {
        readToken()?.let { return it }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        check(secretPrefs.edit().putString(KEY_TOKEN, hex).commit())
        return hex
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        val wm = WorkManager.getInstance(app)
        if (enabled) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<OpenStatsWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
            val immediate = OneTimeWorkRequestBuilder<OpenStatsWorker>()
                .setConstraints(constraints)
                .build()
            wm.enqueueUniqueWork(WORK_ONCE, ExistingWorkPolicy.REPLACE, immediate)
        } else {
            wm.cancelUniqueWork(WORK_PERIODIC)
            wm.cancelUniqueWork(WORK_ONCE)
        }
    }

    suspend fun buildPreview(windowDays: Int = 30): OpenStatsPreview = withContext(Dispatchers.IO) {
        val repo = PlaybackStatsRepository.getInstance(app)
        val buckets = repo.dailyStatsFlow.value
        val snapshot = repo.syncCounterSnapshot()
        val localDeviceId = runCatching { SecureTokenStorage(app).getOrCreateDeviceId() }.getOrDefault("local")
        val songs = listeningSources(emptyList(), buckets)
        val evidence = LocalListeningEvidence().resolve(app, songs)
        val channels = songs.mapValues { (_, song) -> song.channelId }
        val days = buildOpenStatsDays(
            buckets = buckets,
            counterSnapshot = snapshot,
            localDeviceId = localDeviceId,
            evidence = evidence,
            channelByIdentity = channels,
            nowMillis = System.currentTimeMillis(),
            windowDays = windowDays,
        )
        summarizeOpenStats(days)
    }

    suspend fun uploadNow(windowDays: Int = 30): Int = withContext(Dispatchers.IO) {
        val preview = buildPreview(windowDays)
        if (preview.days.isEmpty()) return@withContext 0
        val token = getOrCreateToken()
        var accepted = 0
        for (chunk in preview.days.chunked(MAX_DAYS_PER_BATCH)) {
            val payload = JSONObject().put(
                "days",
                JSONArray().apply { chunk.forEach { put(it.toJson()) } },
            ).toString()
            val request = Request.Builder()
                .url("$MOV_CLOUD_SERVER_URL/v1/open-stats/daily")
                .header("Authorization", "Bearer $token")
                .put(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            MovCloudAuthClient.client.newCall(request).execute().use { resp ->
                if (resp.code >= 500 || resp.code == 429) throw IOException("Server busy (${resp.code})")
                if (!resp.isSuccessful) throw IOException("Upload failed (${resp.code})")
                val body = runCatching { JSONObject(resp.body.string()) }.getOrNull()
                accepted += body?.optInt("acceptedDays", chunk.size) ?: chunk.size
            }
        }
        prefs.edit().putLong(KEY_LAST_UPLOAD, System.currentTimeMillis()).apply()
        accepted
    }

    suspend fun fetchMine(): JSONObject = withContext(Dispatchers.IO) {
        val token = readToken() ?: return@withContext JSONObject()
            .put("totalDays", 0)
            .put("totalListenMs", 0)
            .put("totalPlays", 0)
            .put("days", JSONArray())
        val request = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL/v1/open-stats/mine")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        MovCloudAuthClient.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            JSONObject(resp.body.string())
        }
    }

    suspend fun fetchSummary(period: String = "month"): JSONObject = withContext(Dispatchers.IO) {
        val safePeriod = if (period == "week" || period == "year") period else "month"
        val request = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL/v1/open-stats/summary?period=$safePeriod")
            .get()
            .build()
        MovCloudAuthClient.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            JSONObject(resp.body.string())
        }
    }

    suspend fun withdrawAll(): Int = withContext(Dispatchers.IO) {
        val token = readToken()
        var deleted = 0
        if (token != null) {
            val request = Request.Builder()
                .url("$MOV_CLOUD_SERVER_URL/v1/open-stats")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
            MovCloudAuthClient.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = runCatching { JSONObject(resp.body.string()) }.getOrNull()
                deleted = body?.optInt("deletedDays", 0) ?: 0
            }
            secretPrefs.edit().remove(KEY_TOKEN).commit()
        }
        setEnabled(false)
        prefs.edit().remove(KEY_LAST_UPLOAD).apply()
        deleted
    }
}

class OpenStatsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val manager = OpenStatsManager(applicationContext)
        if (!manager.isEnabled()) return@withContext Result.success()
        try {
            manager.uploadNow(30)
            Result.success()
        } catch (_: IOException) {
            Result.retry()
        } catch (_: Throwable) {
            Result.failure()
        }
    }
}
