package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Year
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.data.stats.Contributions
import moe.ouom.neriplayer.data.stats.OpenStatsManager
import moe.ouom.neriplayer.data.stats.OpenStatsPreview
import org.json.JSONObject

@Composable
internal fun ListeningStatsSetting() {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("mov_listening", Context.MODE_PRIVATE) }
    var recording by remember(prefs) { mutableStateOf(prefs.getBoolean("record", true)) }
    ListItem(
        headlineContent = { Text("记录本机收听统计") },
        supportingContent = { Text("记录收听时长和播放次数。关闭后保留已有统计，最近播放照常记录。") },
        trailingContent = {
            Switch(checked = recording, onCheckedChange = {
                recording = it
                prefs.edit().putBoolean("record", it).apply()
            })
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    OpenStatsSetting(context)
    LegacyWithdrawals(context)
}

private fun formatOpenStatsDuration(ms: Long): String {
    val minutes = ms / 60000L
    if (minutes < 1L) return "${(ms / 1000L).coerceAtLeast(1L)} 秒"
    if (minutes < 60L) return "$minutes 分钟"
    val hours = minutes / 60L
    val rem = minutes % 60L
    return if (rem > 0L) "$hours 小时 $rem 分钟" else "$hours 小时"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenStatsSetting(context: Context) {
    val manager = remember(context) { OpenStatsManager(context) }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(manager.isEnabled()) }
    var hasToken by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var activeDialog by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<OpenStatsPreview?>(null) }
    var mine by remember { mutableStateOf<JSONObject?>(null) }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var confirmWithdraw by remember { mutableStateOf(false) }

    LaunchedEffect(manager) {
        hasToken = withContext(Dispatchers.IO) { manager.hasToken() }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text("开放统计") },
            supportingContent = {
                Text(
                    status
                        ?: if (enabled) "已开启 · 每 6 小时自动贡献一次去标识化的按日统计。"
                        else "默认关闭。自愿贡献曲库标准 ID、来源与收听时长，不上传标题、路径、歌单或账号信息。"
                )
            },
            trailingContent = {
                Switch(
                    checked = enabled,
                    enabled = !busy,
                    onCheckedChange = { next ->
                        enabled = next
                        manager.setEnabled(next)
                        status = if (next) "已开启，将在联网时自动贡献。" else "已暂停自动贡献。已上传的数据可随时撤回。"
                    }
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
        FlowRow(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = false,
                onClick = {
                    activeDialog = "preview"
                    preview = null
                    scope.launch {
                        runCatching { manager.buildPreview(30) }
                            .onSuccess { preview = it }
                            .onFailure { status = "预览失败：${it.message}" }
                    }
                },
                label = { Text("查看贡献内容") },
            )
            FilterChip(
                selected = false,
                onClick = {
                    activeDialog = "mine"
                    mine = null
                    scope.launch {
                        runCatching { manager.fetchMine() }
                            .onSuccess { mine = it }
                            .onFailure { status = "读取失败：${it.message}" }
                    }
                },
                label = { Text("我的贡献") },
            )
            FilterChip(
                selected = false,
                onClick = {
                    activeDialog = "community"
                    summary = null
                    scope.launch {
                        runCatching { manager.fetchSummary("month") }
                            .onSuccess { summary = it }
                            .onFailure { status = "读取失败：${it.message}" }
                    }
                },
                label = { Text("社区概况") },
            )
            if (enabled) {
                FilterChip(
                    selected = false,
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            runCatching { manager.uploadNow(30) }
                                .onSuccess { days ->
                                    hasToken = manager.hasToken()
                                    status = if (days > 0) "已贡献 $days 天的统计。" else "近期暂无可贡献记录。"
                                }
                                .onFailure { status = "上传失败：${it.message}" }
                            busy = false
                        }
                    },
                    label = { Text(if (busy) "同步中…" else "立即贡献") },
                )
            }
            if (enabled || hasToken) {
                FilterChip(
                    selected = false,
                    enabled = !busy,
                    onClick = { confirmWithdraw = true },
                    label = { Text("撤回全部") },
                )
            }
        }
    }

    when (activeDialog) {
        "preview" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("待贡献内容预览") },
            text = {
                val p = preview
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (p == null) {
                        Text("正在计算近 30 天本机统计…")
                    } else {
                        Text("仅包含这台设备的记录（不含其他同步设备），不含原始标题、路径、歌单或账号信息。")
                        Spacer(Modifier.height(8.dp))
                        Text("${p.dayCount} 天 · ${formatOpenStatsDuration(p.totalListenMs)} · ${p.totalPlays} 次播放")
                        Text("已识别曲库 ID：${p.recognizedEntryCount}/${p.entryCount} 条")
                        if (p.days.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = p.days.takeLast(2).joinToString("\n\n") { it.toJson().toString(2) },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) { Text("关闭") }
            },
        )
        "mine" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("我的云端贡献") },
            text = {
                val m = mine
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (m == null) {
                        Text("正在读取…")
                    } else {
                        Text("共 ${m.optInt("totalDays")} 天 · ${formatOpenStatsDuration(m.optLong("totalListenMs"))} · ${m.optInt("totalPlays")} 次播放")
                        val days = m.optJSONArray("days")
                        if (days != null && days.length() > 0) {
                            Spacer(Modifier.height(8.dp))
                            for (i in 0 until minOf(days.length(), 14)) {
                                val d = days.getJSONObject(i)
                                Text("${d.optString("day")} · ${formatOpenStatsDuration(d.optLong("listenMs"))} · ${d.optInt("entryCount")} 条")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) { Text("关闭") }
            },
        )
        "community" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("社区概况（近 30 天）") },
            text = {
                val s = summary
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (s == null) {
                        Text("正在读取…")
                    } else if (!s.optBoolean("available")) {
                        Text("当前参与设备不足 ${s.optInt("threshold", 10)} 台，暂不展示汇总结果以保护隐私。")
                    } else {
                        Text("${s.optInt("participants")} 台设备 · ${formatOpenStatsDuration(s.optLong("totalListenMs"))} · ${s.optInt("totalPlays")} 次播放")
                        Text("区间：${s.optString("from")} 至 ${s.optString("to")}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) { Text("关闭") }
            },
        )
    }

    if (confirmWithdraw) {
        AlertDialog(
            onDismissRequest = { confirmWithdraw = false },
            title = { Text("撤回全部开放统计贡献？") },
            text = { Text("这会关闭开放统计开关，并删除云端与本机随机凭据关联的全部按日记录。本机播放统计不会被删除。") },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            runCatching { manager.withdrawAll() }
                                .onSuccess { deleted ->
                                    enabled = false
                                    hasToken = false
                                    confirmWithdraw = false
                                    status = "已撤回 $deleted 天的云端贡献。"
                                }
                                .onFailure {
                                    status = "撤回失败，请重试。"
                                }
                            busy = false
                        }
                    }
                ) { Text("确认撤回") }
            },
            dismissButton = {
                TextButton(onClick = { confirmWithdraw = false }) { Text("取消") }
            },
        )
    }
}

// Keep withdrawal available only on devices with an older contribution.
@Composable
private fun LegacyWithdrawals(context: Context) {
    val store by produceState<Contributions?>(null, context) {
        value = withContext(Dispatchers.IO) {
            if (context.getSharedPreferences("mov_community", Context.MODE_PRIVATE).all.isEmpty()) null
            else runCatching { Contributions(context) }.getOrNull()
        }
    }
    val contributions = store ?: return
    for (year in Year.now().value downTo 2025) key(year) {
        var exists by remember { mutableStateOf(false) }
        var waiting by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(contributions, refresh) {
            do {
                val pending = contributions.pending(year)
                exists = pending != null || contributions.submitted(year) != null
                waiting = pending == "delete"
                if (waiting) delay(2000)
            } while (waiting)
        }
        if (exists) ListItem(
            headlineContent = { Text("$year 年已提交或待提交的社区摘要") },
            supportingContent = { Text(when {
                error -> "撤回失败，请重试"
                waiting -> "等待联网撤回"
                else -> "撤回不会清除本机收听统计。"
            }) },
            trailingContent = {
                TextButton(onClick = {
                    scope.launch {
                        error = runCatching { contributions.withdraw(year) }.isFailure
                        refresh++
                    }
                }) { Text(if (waiting) "重试撤回" else "撤回") }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}
