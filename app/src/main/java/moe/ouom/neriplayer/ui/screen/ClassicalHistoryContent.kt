package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

private val HistoryTopic.category: Int get() = when (dimension) {
    ListeningDimension.COMPOSER -> R.string.classical_stat_composer
    ListeningDimension.PERFORMER -> R.string.classical_stat_performer
    ListeningDimension.WORK -> R.string.classical_stat_work
    ListeningDimension.RECORDING -> error("Recordings are not discovery topics")
}

@Composable
internal fun HistoryToolsContent(
    topics: List<HistoryTopic>?, discover: Boolean, offline: Boolean, songs: Map<String, SongItem>,
    browse: suspend (HistoryTopic) -> HistoryBrowseResults,
    save: suspend (List<HistorySaveRequest<SongItem>>) -> HistorySaveResult,
    onSongClick: (List<SongItem>, Int) -> Unit,
) {
    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    var browseKey by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (discover) R.string.mov_recommendation_title else R.string.smart_pl_title),
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { showPlaylists = true }, modifier = Modifier.testTag("history-playlists-open"),
                enabled = !topics.isNullOrEmpty()) {
                Text(stringResource(if (discover) R.string.smart_pl_title else R.string.history_pl_open))
            }
        }
        if (topics == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (topics.isEmpty()) Text(stringResource(R.string.history_pl_empty), style = MaterialTheme.typography.bodySmall)
        else if (discover) {
            val tags = remember(topics) { historyDiscoveryTags(topics).groupBy { it.dimension } }
            tags.values.forEach { row ->
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(row.first().category), style = MaterialTheme.typography.labelMedium)
                    row.forEach { tag ->
                        SuggestionChip(onClick = { browseKey = tag.key }, modifier = Modifier.testTag("discover:${tag.key}"),
                            label = { Text(tag.name, Modifier.widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
            }
        }
    }
    // Periods are separate pager pages. Counters can update while this dialog is open; choose IDs,
    // not row indexes, and materialize only from the same current snapshot on the save tap.
    if (showPlaylists) HistoryBatchDialog(topics, onSave = { picked ->
        save(picked.map { t -> HistorySaveRequest(t.key, t.name, t.sourceKeys.mapNotNull(songs::get)) })
    }, onDismiss = { showPlaylists = false })
    if (discover && browseKey != null) {
        val selected = topics?.firstOrNull { it.key == browseKey }
        if (selected != null) key(selected.key, offline) {
            HistoryBrowseDialog(selected, songs, offline, browse, onSongClick, onDismiss = { browseKey = null })
        } else if (topics != null) LaunchedEffect(browseKey) { browseKey = null }
    }
}

@Composable
private fun HistoryBrowseDialog(
    topic: HistoryTopic, songs: Map<String, SongItem>, offline: Boolean,
    browse: suspend (HistoryTopic) -> HistoryBrowseResults,
    onSongClick: (List<SongItem>, Int) -> Unit, onDismiss: () -> Unit,
) {
    var extra by remember { mutableStateOf<HistoryBrowseResults?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val latestBrowse by rememberUpdatedState(browse)
    LaunchedEffect(topic.key, topic.allHeardKeys, retry) {
        extra = null; failed = false
        try { extra = latestBrowse(topic) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val heard = topic.sourceKeys.mapNotNull { key -> songs[key]?.let { key to it } }
    fun title(s: SongItem) = s.customName?.takeIf { it.isNotBlank() } ?: s.name
    AlertDialog(onDismissRequest = onDismiss, title = { Text(topic.name) }, text = {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
            item { Text(stringResource(R.string.history_discovery_heard), style = MaterialTheme.typography.labelLarge) }
            items(heard, key = { "heard:" + it.first }) { (key, s) ->
                val playable = if (offline) extra?.localHeard?.get(key) else s
                Text(title(s), Modifier.fillMaxWidth().clickable(enabled = playable != null) {
                    playable?.let { onDismiss(); onSongClick(listOf(it), 0) }
                }
                    .padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
            item { Text(stringResource(R.string.history_discovery_library), Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.labelLarge) }
            if (failed) item {
                Text(stringResource(R.string.smart_pl_load_error))
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.smart_pl_retry)) }
            } else if (extra == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (extra!!.other.isEmpty()) item { Text(stringResource(R.string.history_discovery_no_more),
                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall) }
            else items(extra?.other.orEmpty(), key = { "library:" + it.stableKey() }) { s ->
                Text(title(s), Modifier.fillMaxWidth().clickable { onDismiss(); onSongClick(listOf(s), 0) }
                    .padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } })
}

@Composable
private fun HistoryBatchDialog(
    topics: List<HistoryTopic>?, onSave: suspend (List<HistoryTopic>) -> HistorySaveResult, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Bulk selection is ephemeral: large libraries must not fill Android’s saved-state Bundle.
    var selectedSet by remember { mutableStateOf(emptySet<String>()) }
    var finishedSet by remember { mutableStateOf(emptySet<String>()) }
    var savedNames by remember { mutableStateOf(emptyMap<String, String>()) }
    var result by remember { mutableStateOf<HistorySaveResult?>(null) }
    var writing by remember { mutableStateOf(false) }
    val pool = remember(topics, finishedSet) { topics.orEmpty().filterNot { it.key in finishedSet } }
    val picked = remember(pool, selectedSet) { pool.filter { it.key in selectedSet } }
    val all = pool.isNotEmpty() && picked.size == pool.size
    fun commit(items: List<HistoryTopic>) {
        if (writing || items.isEmpty()) return
        writing = true
        scope.launch {
            try {
                val reply = try { onSave(items) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { HistorySaveResult(emptyMap(), emptySet(), items.map { it.key }.toSet()) }
                result = reply
                val done = reply.saved.keys + reply.skipped
                finishedSet = finishedSet + done
                savedNames = savedNames + reply.saved
                selectedSet = selectedSet - done
            } finally { writing = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!writing) onDismiss() }, title = { Text(stringResource(R.string.smart_pl_title)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                TextButton(onClick = { selectedSet = if (all) emptySet() else pool.mapTo(hashSetOf()) { it.key } },
                    enabled = !writing && pool.isNotEmpty(), modifier = Modifier.testTag("history-pl-select-all")) {
                    Text(stringResource(if (all) R.string.history_pl_select_none else R.string.history_pl_select_all))
                }
                if (topics == null || writing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (topics?.isEmpty() == true) Text(stringResource(R.string.history_pl_empty))
                result?.let { r ->
                    Text(stringResource(R.string.history_pl_result, r.saved.size, r.skipped.size, r.failed.size),
                        Modifier.testTag("history-pl-result"), style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag("history-pl-candidates")) {
                    items(topics.orEmpty(), key = { it.key }) { t ->
                        val enabled = !writing && t.key !in finishedSet
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).toggleable(value = t.key in selectedSet, enabled = enabled,
                                role = Role.Checkbox, onValueChange = { on ->
                                    selectedSet = if (on) selectedSet + t.key else selectedSet - t.key
                                }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(t.key in selectedSet, onCheckedChange = null, enabled = enabled)
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text(savedNames[t.key] ?: t.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    Text(stringResource(R.string.history_pl_facts, stringResource(t.category), t.sourceKeys.size,
                                        statsListenDuration(t.milliseconds), t.plays), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            TextButton(enabled = enabled, onClick = { commit(listOf(t)) }, modifier = Modifier.testTag("history-pl-save:${t.key}")) {
                                Text(stringResource(when {
                                    t.key in savedNames -> R.string.history_pl_saved
                                    t.key in finishedSet -> R.string.history_pl_skipped
                                    t.key in result?.failed.orEmpty() -> R.string.smart_pl_retry
                                    else -> R.string.history_pl_save_one
                                }))
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = picked.isNotEmpty() && !writing, onClick = { commit(picked) },
            modifier = Modifier.testTag("history-pl-save-selection")) { Text(stringResource(R.string.history_pl_save, picked.size)) } },
        dismissButton = { TextButton(enabled = !writing, onClick = onDismiss) { Text(stringResource(R.string.action_done)) } })
}
