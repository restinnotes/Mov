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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.Year
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.stats.Contributions
import moe.ouom.neriplayer.data.stats.OpenStatsManager
import moe.ouom.neriplayer.data.stats.OpenStatsPreview
import moe.ouom.neriplayer.ui.theme.MovShapes
import org.json.JSONObject

@Composable
internal fun MovOpenStatsAutoSync() {
    val appContext = LocalContext.current.applicationContext
    val manager = remember(appContext) { OpenStatsManager(appContext) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var initialDelayPassed by remember { mutableStateOf(false) }

    LaunchedEffect(manager) {
        delay(30_000L)
        initialDelayPassed = true
        while (true) {
            manager.uploadIfDue()
            delay(60L * 60L * 1000L)
        }
    }

    DisposableEffect(lifecycleOwner, manager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && initialDelayPassed) {
                scope.launch { manager.uploadIfDue() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun ListeningStatsSetting() {
    val uiContext = LocalContext.current
    val context = uiContext.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("mov_listening", Context.MODE_PRIVATE) }
    var recording by remember(prefs) { mutableStateOf(prefs.getBoolean("record", true)) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.mov_stats_record_title)) },
        supportingContent = { Text(stringResource(R.string.mov_stats_record_desc)) },
        trailingContent = {
            Switch(checked = recording, onCheckedChange = {
                recording = it
                prefs.edit().putBoolean("record", it).apply()
            })
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    OpenStatsSetting(uiContext)
    LegacyWithdrawals(context)
}

private fun formatOpenStatsDuration(context: Context, ms: Long): String {
    val minutes = ms / 60000L
    if (minutes < 1L) return context.getString(R.string.mov_stats_dur_sec, (ms / 1000L).coerceAtLeast(1L))
    if (minutes < 60L) return context.getString(R.string.mov_stats_dur_min, minutes)
    val hours = minutes / 60L
    val rem = minutes % 60L
    return if (rem > 0L) {
        context.getString(R.string.mov_stats_dur_hour_min, hours, rem)
    } else {
        context.getString(R.string.mov_stats_dur_hour, hours)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenStatsSetting(context: Context) {
    val appContext = remember(context) { context.applicationContext }
    val manager = remember(appContext) { OpenStatsManager(appContext) }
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
            headlineContent = { Text(stringResource(R.string.mov_open_stats_title)) },
            supportingContent = {
                Text(
                    status ?: stringResource(
                        if (enabled) R.string.mov_open_stats_desc_on else R.string.mov_open_stats_desc_off
                    )
                )
            },
            trailingContent = {
                Switch(
                    checked = enabled,
                    enabled = !busy,
                    onCheckedChange = { next ->
                        enabled = next
                        manager.setEnabled(next)
                        status = context.getString(
                            if (next) R.string.mov_open_stats_status_on else R.string.mov_open_stats_status_off
                        )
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
                            .onFailure { status = context.getString(R.string.mov_open_stats_preview_failed, it.message ?: "") }
                    }
                },
                label = { Text(stringResource(R.string.mov_open_stats_view_details)) },
                shape = MovShapes.Pill,
            )
            if (enabled || hasToken) {
                FilterChip(
                    selected = false,
                    enabled = !busy,
                    onClick = { confirmWithdraw = true },
                    label = { Text(stringResource(R.string.mov_open_stats_withdraw_all)) },
                    shape = MovShapes.Pill,
                )
            }
        }
    }

    when (activeDialog) {
        "preview" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text(stringResource(R.string.mov_open_stats_preview_title)) },
            text = {
                val p = preview
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (p == null) {
                        Text(stringResource(R.string.mov_open_stats_preview_loading))
                    } else {
                        Text(stringResource(R.string.mov_open_stats_preview_note))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(
                                R.string.mov_open_stats_preview_summary,
                                p.dayCount,
                                formatOpenStatsDuration(context, p.totalListenMs),
                                p.totalPlays
                            )
                        )
                        Text(stringResource(R.string.mov_open_stats_recognized_ids, p.recognizedEntryCount, p.entryCount))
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
                TextButton(onClick = { activeDialog = null }) { Text(stringResource(R.string.mov_common_close)) }
            },
        )
        "mine" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text(stringResource(R.string.mov_open_stats_mine_title)) },
            text = {
                val m = mine
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (m == null) {
                        Text(stringResource(R.string.mov_open_stats_loading))
                    } else {
                        Text(
                            stringResource(
                                R.string.mov_open_stats_mine_summary,
                                m.optInt("totalDays"),
                                formatOpenStatsDuration(context, m.optLong("totalListenMs")),
                                m.optInt("totalPlays")
                            )
                        )
                        val days = m.optJSONArray("days")
                        if (days != null && days.length() > 0) {
                            Spacer(Modifier.height(8.dp))
                            for (i in 0 until minOf(days.length(), 14)) {
                                val d = days.getJSONObject(i)
                                Text(
                                    stringResource(
                                        R.string.mov_open_stats_mine_day_row,
                                        d.optString("day"),
                                        formatOpenStatsDuration(context, d.optLong("listenMs")),
                                        d.optInt("entryCount")
                                    )
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) { Text(stringResource(R.string.mov_common_close)) }
            },
        )
        "community" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text(stringResource(R.string.mov_open_stats_community_title)) },
            text = {
                val s = summary
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (s == null) {
                        Text(stringResource(R.string.mov_open_stats_loading))
                    } else if (!s.optBoolean("available")) {
                        Text(stringResource(R.string.mov_open_stats_below_threshold, s.optInt("threshold", 10)))
                    } else {
                        Text(
                            stringResource(
                                R.string.mov_open_stats_community_summary,
                                s.optInt("participants"),
                                formatOpenStatsDuration(context, s.optLong("totalListenMs")),
                                s.optInt("totalPlays")
                            )
                        )
                        Text(stringResource(R.string.mov_open_stats_range, s.optString("from"), s.optString("to")))
                        val items = s.optJSONArray("items")
                        if (items != null && items.length() > 0) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                stringResource(R.string.mov_open_stats_top_items),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(4.dp))
                            for (i in 0 until items.length()) {
                                val item = items.getJSONObject(i)
                                Text(
                                    "${item.optString("source")}: ${item.optString("itemId")} · " +
                                        "${formatOpenStatsDuration(context, item.optLong("listenMs"))} · " +
                                        "${item.optInt("listeners")}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) { Text(stringResource(R.string.mov_common_close)) }
            },
        )
    }

    if (confirmWithdraw) {
        AlertDialog(
            onDismissRequest = { confirmWithdraw = false },
            title = { Text(stringResource(R.string.mov_open_stats_withdraw_title)) },
            text = { Text(stringResource(R.string.mov_open_stats_withdraw_desc)) },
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
                                    status = context.getString(R.string.mov_open_stats_withdrawn, deleted)
                                }
                                .onFailure {
                                    status = context.getString(R.string.mov_open_stats_withdraw_failed)
                                }
                            busy = false
                        }
                    }
                ) { Text(stringResource(R.string.mov_open_stats_confirm_withdraw)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmWithdraw = false }) { Text(stringResource(R.string.mov_common_cancel)) }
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
            headlineContent = { Text(stringResource(R.string.mov_legacy_summary_title, year)) },
            supportingContent = { Text(stringResource(when {
                error -> R.string.mov_legacy_summary_error
                waiting -> R.string.mov_legacy_summary_waiting
                else -> R.string.mov_legacy_summary_desc
            })) },
            trailingContent = {
                TextButton(onClick = {
                    scope.launch {
                        error = runCatching { contributions.withdraw(year) }.isFailure
                        refresh++
                    }
                }) { Text(stringResource(if (waiting) R.string.mov_legacy_retry_withdraw else R.string.mov_legacy_withdraw)) }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}
