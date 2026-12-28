package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.BuildConfig
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DOWNLOAD = "https://mov-download.pages.dev/"
private data class Update(val build: Long, val name: String, val notes: String)

internal fun androidBuildNumber(epoch: Long): Long =
    DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT).withZone(ZoneId.of("Asia/Singapore"))
        .format(Instant.ofEpochMilli(epoch)).toLong()

private suspend fun checkUpdate(): Update? = withContext(Dispatchers.IO) {
    val request = Request.Builder().url("${DOWNLOAD}update.json").build()
    MovCloudAuthClient.client.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val item = JSONObject(response.peekBody(65536).string()).getJSONObject("android")
        val build = item.getLong("build")
        check(build in 202001010000L..299912312359L)
        if (build > androidBuildNumber(BuildConfig.BUILD_TIMESTAMP)) {
            Update(build, item.getString("version").take(64), item.optString("notes").take(600))
        } else null
    }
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
        ListItem(headlineContent = { Text("自动检查更新") },
            supportingContent = { Text("启动时每天最多访问一次官网版本清单。") },
            trailingContent = { Switch(enabled, {
                enabled = it
                prefs.edit().putBoolean("auto", it).apply()
            }) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
        ListItem(headlineContent = { Text("检查新版 Mov.") },
            supportingContent = { Text(message.ifBlank { "mov-download.pages.dev" }) },
            trailingContent = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = runCatching { checkUpdate() }.fold(
                            onSuccess = { update = it; if (it == null) "已是最新版本" else "可更新至 ${it.name}" },
                            onFailure = { "暂时无法获取版本，请稍后再试" }
                        )
                        busy = false
                    }
                }) { Text(if (busy) "检查中…" else "检查") }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
    }
    update?.let { pending ->
        val close = {
            prefs.edit().putLong("seen", pending.build).apply()
            update = null
        }
        AlertDialog(onDismissRequest = close,
            title = { Text("发现新版 Mov. ${pending.name}") },
            text = { Text(pending.notes.ifBlank { "可前往官网下载。更新前请妥善保存同步恢复码。" }) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD))) }
                    close()
                }) { Text("打开官网") }
            },
            dismissButton = { TextButton(onClick = close) { Text("稍后") } }
        )
    }
}
