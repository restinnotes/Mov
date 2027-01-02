package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.BuildConfig
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

internal const val MOV_DOWNLOAD_PRIMARY = "https://mov.restinnotes.me/"
internal const val MOV_DOWNLOAD_FALLBACK = "https://mov-download.pages.dev/"
internal val MOV_UPDATE_URLS = listOf("${MOV_DOWNLOAD_PRIMARY}update.json", "${MOV_DOWNLOAD_FALLBACK}update.json")
private const val MOV_UPDATE_LOG_TAG = "MovUpdate"
private data class Update(val build: Long, val name: String, val notes: String, val downloadUrl: String)

private val movUpdateClient by lazy {
    MovCloudAuthClient.client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
}

internal fun resolveMovDownloadUrl(manifestUrl: String, declaredUrl: String? = null): String {
    val origin = when {
        manifestUrl.startsWith(MOV_DOWNLOAD_PRIMARY, ignoreCase = true) -> MOV_DOWNLOAD_PRIMARY
        manifestUrl.startsWith(MOV_DOWNLOAD_FALLBACK, ignoreCase = true) -> MOV_DOWNLOAD_FALLBACK
        else -> MOV_DOWNLOAD_PRIMARY
    }
    val candidate = declaredUrl?.trim().orEmpty()
    return if (candidate.startsWith(origin, ignoreCase = true)) candidate else origin
}

internal fun androidBuildNumber(epoch: Long): Long =
    DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT).withZone(ZoneId.of("Asia/Singapore"))
        .format(Instant.ofEpochMilli(epoch)).toLong()

internal suspend fun fetchFirstSuccessfulManifest(
    urls: List<String>,
    fetcher: suspend (String) -> String
): Pair<String, String> = coroutineScope {
    require(urls.isNotEmpty()) { "update url list must not be empty" }
    val winner = CompletableDeferred<Pair<String, String>>()
    val remaining = AtomicInteger(urls.size)
    val lastError = AtomicReference<Throwable?>(null)
    val jobs = urls.map { url ->
        launch(Dispatchers.IO) {
            runCatching { fetcher(url) }
                .onSuccess { body -> winner.complete(url to body) }
                .onFailure { err ->
                    lastError.set(err)
                    NPLogger.w(MOV_UPDATE_LOG_TAG, "Failed to fetch $url: ${err.javaClass.simpleName}: ${err.message}")
                    if (remaining.decrementAndGet() == 0) {
                        winner.completeExceptionally(err)
                    }
                }
        }
    }
    try {
        winner.await()
    } catch (err: Throwable) {
        throw (lastError.get() ?: err)
    } finally {
        jobs.forEach { it.cancel() }
    }
}

private suspend fun checkUpdate(): Update? = withContext(Dispatchers.IO) {
    val (manifestUrl, body) = fetchFirstSuccessfulManifest(MOV_UPDATE_URLS) { url ->
        val request = Request.Builder().url(url).build()
        movUpdateClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.peekBody(65536).string()
        }
    }
    val item = JSONObject(body).getJSONObject("android")
    val build = item.getLong("build")
    check(build in 202001010000L..299912312359L)
    if (build > androidBuildNumber(BuildConfig.BUILD_TIMESTAMP)) {
        Update(
            build = build,
            name = item.getString("version").take(64),
            notes = item.optString("notes").take(600),
            downloadUrl = resolveMovDownloadUrl(manifestUrl, item.optString("url")),
        )
    } else null
}

@Composable
internal fun MovUpdate(settings: Boolean = false) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("mov_updates", Context.MODE_PRIVATE)
    var enabled by remember { mutableStateOf(prefs.getBoolean("auto", true)) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<Update?>(null) }
    val scope = rememberCoroutineScope()
    if (!settings) {
        LaunchedEffect(Unit) {
            val now = System.currentTimeMillis()
            if (!enabled || now - prefs.getLong("checked", 0) in 0L until 86_400_000L) return@LaunchedEffect
            prefs.edit().putLong("checked", now).apply()
            val result = runCatching { checkUpdate() }.getOrNull() ?: return@LaunchedEffect
            if (prefs.getBoolean("auto", true) && prefs.getLong("seen", 0) != result.build) update = result
        }
    } else {
        ListItem(headlineContent = { Text(stringResource(R.string.mov_update_auto_title)) },
            supportingContent = { Text(stringResource(R.string.mov_update_auto_desc)) },
            trailingContent = { Switch(enabled, {
                enabled = it
                prefs.edit().putBoolean("auto", it).apply()
            }) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
        ListItem(headlineContent = { Text(stringResource(R.string.mov_update_check_title)) },
            supportingContent = { Text(message.ifBlank { "mov.restinnotes.me" }) },
            trailingContent = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = runCatching { checkUpdate() }.fold(
                            onSuccess = {
                                update = it
                                if (it == null) context.getString(R.string.mov_update_up_to_date)
                                else context.getString(R.string.mov_update_available_short, it.name)
                            },
                            onFailure = { context.getString(R.string.mov_update_check_failed) }
                        )
                        busy = false
                    }
                }) { Text(stringResource(if (busy) R.string.mov_onboard_status_checking else R.string.mov_update_check_btn)) }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
    }
    update?.let { pending ->
        val close = {
            prefs.edit().putLong("seen", pending.build).apply()
            update = null
        }
        AlertDialog(onDismissRequest = close,
            title = { Text(stringResource(R.string.mov_update_dialog_title, pending.name)) },
            text = { Text(pending.notes.ifBlank { stringResource(R.string.mov_update_dialog_fallback_notes) }) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pending.downloadUrl))) }
                    close()
                }) { Text(stringResource(R.string.mov_update_open_website)) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.mov_update_later)) } }
        )
    }
}
