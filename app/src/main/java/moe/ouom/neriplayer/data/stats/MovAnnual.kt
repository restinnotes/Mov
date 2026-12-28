@file:Suppress("DEPRECATION")

package moe.ouom.neriplayer.data.stats

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.*
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal fun annualBuckets(all: List<PlaybackStatBucket>, year: Int, zone: ZoneId, now: Long) =
    all.filter {
        it.totalListenMs > 0 && it.dayStartAt in 1..now &&
            Instant.ofEpochMilli(it.dayStartAt).atZone(zone).year == year
    }.groupBy { it.identityKey to it.dayStartAt }.values.map { rows -> rows.maxBy { it.totalListenMs } }

private val publicName = Regex("""[\p{L}\p{M} .’'·・-]{1,80}""")

internal suspend fun annualSummary(context: Context, year: Int): JSONObject = withContext(Dispatchers.IO) {
    val zone = ZoneId.systemDefault()
    val repo = PlaybackStatsRepository.getInstance(context)
    val rows = annualBuckets(repo.dailyStatsFlow.value, year, zone, System.currentTimeMillis())
    val days = rows.map { Instant.ofEpochMilli(it.dayStartAt).atZone(zone).toLocalDate() }.distinct().size
    val songs = listeningSources(emptyList(), rows)
    val evidence = LocalListeningEvidence().resolve(context, songs)
    val composers = mutableMapOf<String, Long>()
    val sources = mutableMapOf<String, Long>()
    for (row in rows) {
        val track = songs[row.identityKey]
        val source = when (track?.channelId ?: row.identityKey.substringAfter('|').substringBefore('|')) {
            "bilibili" -> "bilibili"
            "netease" -> "netease"
            "youtube_music" -> "youtube"
            "qq", "qqmusic" -> "qq"
            else -> if (row.localFilePath != null || row.mediaUri?.startsWith("content:") == true) "local" else "other"
        }
        sources.merge(source, row.totalListenMs, Long::plus)
        val name = evidence[row.identityKey]?.takeIf { it.kind == ContentKind.PERFORMANCE }
            ?.composers?.singleOrNull()?.name?.trim() ?: continue
        if (publicName.matches(name)) composers.merge(name, row.totalListenMs, Long::plus)
    }
    val ranked = JSONArray()
    composers.entries.sortedByDescending { it.value }.take(20).forEach { (name, ms) ->
        if (ms >= 60000) ranked.put(JSONObject().put("name", name).put("minutes", ms / 60000))
    }
    JSONObject().put("minutes", rows.sumOf { it.totalListenMs } / 60000)
        .put("days", days).put("composers", ranked)
        .put("sources", JSONObject(sources.mapValues { it.value / 60000 }.filterValues { it > 0 }))
}

private fun endpoint(year: Int) = "$MOV_CLOUD_SERVER_URL/v1/community/$year"

// Keep community credentials independent from sync login, including when logging out.
internal class Contributions(private val context: Context) {
    private companion object { val lock = Any() }
    private val prefs = EncryptedSharedPreferences.create(
        context, "mov_community", MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun submitted(year: Int) = prefs.getString("last:$year", null)
    fun pending(year: Int) = prefs.getString("pending:$year", null)

    fun withdraw(year: Int) {
        synchronized(lock) {
            check(prefs.contains("id:$year"))
            check(prefs.edit().putString("pending:$year", "delete").commit())
        }
        val request = OneTimeWorkRequestBuilder<ContributionWorker>()
            .setInputData(workDataOf("year" to year))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("mov_community:$year", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun deliver(year: Int): Boolean {
        val data = pending(year) ?: return true
        // An upgrade may still have a pre-existing upload queued in WorkManager.
        if (data != "delete") return true
        val token = prefs.getString("id:$year", null) ?: return false
        val request = Request.Builder().url(endpoint(year)).header("Authorization", "Bearer $token")
        request.delete()
        MovCloudAuthClient.client.newCall(request.build()).execute().use {
            if (it.code >= 500 || it.code == 429) throw IOException()
            if (!it.isSuccessful) return false
        }
        synchronized(lock) {
            val change = prefs.edit().remove("last:$year")
            if (pending(year) == data) change.remove("pending:$year")
            check(change.commit())
        }
        return true
    }
}

class ContributionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (Contributions(applicationContext).deliver(inputData.getInt("year", 0))) Result.success()
            else Result.failure()
        } catch (_: IOException) { Result.retry() }
    }
}
