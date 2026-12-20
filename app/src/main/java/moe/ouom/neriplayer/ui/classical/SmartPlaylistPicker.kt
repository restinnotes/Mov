package moe.ouom.neriplayer.ui.classical

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.playlists.*

private val RuleKind.label: Int get() = when (this) {
    RuleKind.COMPOSER -> R.string.smart_pl_composer
    RuleKind.PERFORMER -> R.string.smart_pl_performer
    RuleKind.COMPARE -> R.string.smart_pl_compare
    RuleKind.DISCOVER -> R.string.smart_pl_discover
}

@Composable
internal fun <T> SmartPlaylistPicker(
    offline: Boolean,
    catalogConfigured: Boolean = true,
    titleOf: (T) -> String,
    load: suspend (Boolean) -> SmartPlaylistRules<T>,
    save: suspend (String, PlaylistPreview<T>) -> String?,
    onDismiss: () -> Unit, onSaved: (String) -> Unit
) {
    var kind by rememberSaveable { mutableStateOf(RuleKind.COMPOSER) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var unheard by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var requestCatalog by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var engine by remember(offline, refresh) { mutableStateOf<SmartPlaylistRules<T>?>(null) }
    val currentLoad by rememberUpdatedState(load)
    val scope = rememberCoroutineScope()

    LaunchedEffect(offline, refresh) {
        engine = null
        failed = false
        try { engine = currentLoad(requestCatalog && !offline) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
    }
    val topics by key(engine, kind) {
        produceState<List<Topic>>(emptyList()) {
            val e = engine
            if (e != null) value = withContext(Dispatchers.Default) { e.topics(kind) }
        }
    }
    val target = topics.firstOrNull { it.id == selected }
    val rule = Rule(kind, target?.id, unheard)
    // Keep the result paired with its rule and snapshot. Never save the previous choice while
    // another large library is being sorted in the background.
    val chosen = engine
    val result by key(chosen, rule) {
        produceState<PlaylistPreview<T>?>(null) {
            if (chosen != null && (rule.targetId != null || kind == RuleKind.DISCOVER)) {
                value = withContext(Dispatchers.Default) { chosen.generate(rule) }
            }
        }
    }
    val suggestedName = when (kind) {
        RuleKind.COMPOSER -> target?.name
        RuleKind.PERFORMER -> target?.let { if (unheard) stringResource(R.string.smart_pl_name_unheard, it.name) else it.name }
        RuleKind.COMPARE -> target?.let { stringResource(R.string.smart_pl_name_compare, it.name) }
        RuleKind.DISCOVER -> stringResource(R.string.smart_pl_discover)
    }
    var menu by remember { mutableStateOf(false) }
    val choosing = kind != RuleKind.DISCOVER && (editing || target == null)
    val visibleTopics = remember(topics, query) {
        if (query.isBlank()) topics else topics.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.smart_pl_title)) },
        text = {
            // One bounded lazy container: short landscape windows and long topic lists remain usable.
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Box {
                        TextButton(enabled = !saving, onClick = { menu = true }) {
                            Text(stringResource(kind.label))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            RuleKind.entries.forEach { k -> DropdownMenuItem(text = { Text(stringResource(k.label)) },
                                onClick = { kind = k; selected = null; query = ""; editing = false; unheard = false; menu = false; saveFailed = false }) }
                        }
                    }
                }
                if (failed) item {
                    Text(stringResource(R.string.smart_pl_load_error))
                    TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.smart_pl_retry)) }
                } else if (chosen == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else {
                    if (kind != RuleKind.DISCOVER && !choosing) item {
                        TextButton(enabled = !saving, onClick = { editing = true; query = "" }) {
                            Text(target?.name.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (kind == RuleKind.PERFORMER) item {
                        FilterChip(selected = unheard, enabled = !saving, onClick = { unheard = !unheard; saveFailed = false },
                            label = { Text(stringResource(R.string.smart_pl_unheard)) })
                    }
                    if (choosing && topics.isNotEmpty()) {
                        item { OutlinedTextField(value = query, onValueChange = { query = it }, enabled = !saving,
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.smart_pl_find_topic)) }) }
                        if (visibleTopics.isEmpty()) item { Text(stringResource(R.string.smart_pl_no_match)) }
                        items(visibleTopics, key = { it.id }) { topic ->
                            TextButton(enabled = !saving, onClick = { selected = topic.id; editing = false; saveFailed = false }) {
                                Text(topic.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else if (choosing || (result != null && result?.tracks.isNullOrEmpty())) item {
                        Text(stringResource(when (kind) {
                            RuleKind.COMPARE -> R.string.smart_pl_empty_compare
                            RuleKind.DISCOVER -> R.string.smart_pl_empty_discover
                            else -> R.string.smart_pl_empty
                        }))
                    } else if (result != null) {
                        item { Text(stringResource(R.string.smart_pl_preview, result!!.tracks.size)) }
                        items(result!!.tracks.take(5)) { song ->
                            Text(titleOf(song), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!offline && catalogConfigured && !requestCatalog) item {
                        TextButton(enabled = !saving, onClick = { requestCatalog = true; refresh++ }) {
                            Text(stringResource(R.string.smart_pl_fill))
                        }
                    }
                    if (saveFailed) item { Text(stringResource(R.string.smart_pl_save_error)) }
                }
            }
        },
        confirmButton = {
            val preview = result
            TextButton(enabled = !choosing && !saving && chosen != null && !suggestedName.isNullOrBlank() &&
                preview != null && preview.tracks.isNotEmpty(), onClick = {
                if (!saving && preview != null && suggestedName != null) {
                    saving = true; saveFailed = false
                    scope.launch {
                        try {
                            val name = save(suggestedName, preview)
                            if (name == null) saveFailed = true else onSaved(name)
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { saveFailed = true }
                        finally { saving = false }
                    }
                }
            }) { Text(stringResource(R.string.smart_pl_create)) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
