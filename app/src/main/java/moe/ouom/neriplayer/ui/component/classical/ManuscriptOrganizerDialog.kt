package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.manuscript.*

internal fun parsePartRange(text: String): IntRange? {
    if (text.isBlank()) return null
    val m =
        Regex("""(?i)\s*p?(\d{1,4})(?:\s*[-–]\s*p?(\d{1,4}))?\s*""").matchEntire(text)
            ?: throw ManuscriptLimit()
    val from = m.groupValues[1].toInt()
    val to = m.groupValues[2].toIntOrNull() ?: from
    if (from < 1 || to < from) throw ManuscriptLimit()
    return from..to
}

@Composable
internal fun ManuscriptOrganizerDialog(bv: String, cid: Long?, onDismiss: () -> Unit) =
    key(bv) {
        val context = LocalContext.current.applicationContext
        val store = remember(context) { ManuscriptStorage(context) }
        val scope = rememberCoroutineScope()
        var ready by remember { mutableStateOf(false) }
        var config by remember { mutableStateOf<ProviderConfig?>(null) }
        var edit by remember { mutableStateOf(false) }
        var lang by remember { mutableStateOf(TitleLanguage.EN) }
        var saved by remember { mutableStateOf<Edition?>(null) }
        var viewSaved by remember { mutableStateOf(false) }
        var range by remember { mutableStateOf("") }
        var comments by remember { mutableStateOf(true) }
        var pasted by remember { mutableStateOf("") }
        var job by remember { mutableStateOf<Job?>(null) }
        var packet by remember { mutableStateOf<PublicPacket?>(null) }
        var preview by remember { mutableStateOf<Draft?>(null) }
        var failure by remember { mutableIntStateOf(0) }
        LaunchedEffect(bv) {
            try {
                withContext(Dispatchers.IO) {
                        Triple(store.settings(), store.applied(bv), store.language())
                    }
                    .let {
                        config = it.first
                        saved = it.second
                        lang = it.third
                    }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                failure = R.string.manuscript_store_error
            }
            ready = true
        }
        fun dismiss() {
            job?.cancel()
            onDismiss()
        }
        fun start() {
            if (job != null) return
            val conf = config ?: return
            failure = 0
            val include = comments
            val manual = pasted
            val interval =
                try {
                    parsePartRange(range)
                } catch (_: ManuscriptLimit) {
                    failure = R.string.manuscript_limit
                    return
                }
            job =
                scope.launch {
                    try {
                        val pair =
                            withContext(Dispatchers.IO) {
                                organizePublicManuscript(
                                    conf,
                                    bv,
                                    cid,
                                    interval,
                                    include,
                                    manual,
                                    store,
                                )
                            }
                        packet = pair.first
                        preview = pair.second
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: NotPublic) {
                        failure = R.string.manuscript_not_public
                    } catch (_: ManuscriptLimit) {
                        failure = R.string.manuscript_limit
                    } catch (_: ManuscriptInvalid) {
                        failure = R.string.manuscript_invalid
                    } catch (e: ProviderFailure) {
                        failure =
                            when (e.status) {
                                401,
                                403 -> R.string.manuscript_auth_error
                                429 -> R.string.manuscript_quota
                                else -> R.string.manuscript_provider_error
                            }
                    } catch (_: Exception) {
                        failure = R.string.manuscript_store_error
                    } finally {
                        job = null
                    }
                }
        }
        fun changeLanguage(target: TitleLanguage) {
            lang = target
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { store.setLanguage(target) }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    failure = R.string.manuscript_store_error
                }
            }
        }
        val draft = preview
        val evidence = packet?.evidence
        val savedView = saved
        if (edit) {
            ManuscriptKeyDialog(
                store,
                config,
                onClose = { edit = false },
                onSaved = {
                    config = it
                    edit = false
                    failure = 0
                },
            )
        } else
            AlertDialog(
                onDismissRequest = { dismiss() },
                title = { Text(stringResource(R.string.manuscript_action)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (failure != 0)
                            Text(stringResource(failure), color = MaterialTheme.colorScheme.error)
                        when {
                            !ready || job != null -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(stringResource(R.string.manuscript_working))
                            }
                            draft != null && evidence != null -> {
                                val ed =
                                    remember(draft, evidence) {
                                        mergeEdition(null, evidence, draft.result)
                                    }
                                Text(
                                    stringResource(
                                        if (draft.fromCache) R.string.manuscript_cached
                                        else R.string.manuscript_preview
                                    )
                                )
                                if (packet?.commentsAccessible == false)
                                    Text(stringResource(R.string.manuscript_no_comments))
                                ManuscriptReader(ed, lang) { changeLanguage(it) }
                            }
                            viewSaved && savedView != null ->
                                ManuscriptReader(savedView, lang) { changeLanguage(it) }
                            else ->
                                Column(
                                    Modifier.verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(stringResource(R.string.manuscript_privacy))
                                    val conf = config
                                    if (conf != null)
                                        Text(
                                            conf.base + " · " + conf.model,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    TextButton(onClick = { edit = true }) {
                                        Text(stringResource(R.string.manuscript_settings))
                                    }
                                    if (saved != null)
                                        Row {
                                            TextButton(onClick = { viewSaved = true }) {
                                                Text(stringResource(R.string.manuscript_saved))
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                store.removeEdition(bv)
                                                            }
                                                            saved = null
                                                        } catch (c: CancellationException) {
                                                            throw c
                                                        } catch (_: Exception) {
                                                            failure =
                                                                R.string.manuscript_store_error
                                                        }
                                                    }
                                                }
                                            ) {
                                                Text(stringResource(R.string.manuscript_forget))
                                            }
                                        }
                                    OutlinedTextField(
                                        range,
                                        { range = it.take(20) },
                                        singleLine = true,
                                        label = { Text(stringResource(R.string.manuscript_range)) },
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(comments, { comments = it })
                                        Text(stringResource(R.string.manuscript_comments))
                                    }
                                    OutlinedTextField(
                                        pasted,
                                        { pasted = it.take(12000) },
                                        maxLines = 3,
                                        label = { Text(stringResource(R.string.manuscript_paste)) },
                                    )
                                }
                        }
                    }
                },
                confirmButton = {
                    when {
                        !ready || job != null -> Unit
                        draft != null && evidence != null ->
                            TextButton(
                                enabled =
                                    draft.result.rows.isNotEmpty() ||
                                        draft.result.credits.isNotEmpty(),
                                onClick = {
                                    job =
                                        scope.launch {
                                            try {
                                                saved =
                                                    withContext(Dispatchers.IO) {
                                                        store.apply(evidence, draft.result)
                                                    }
                                                onDismiss()
                                            } catch (c: CancellationException) {
                                                throw c
                                            } catch (_: Exception) {
                                                failure = R.string.manuscript_store_error
                                            } finally {
                                                job = null
                                            }
                                        }
                                },
                            ) {
                                Text(stringResource(R.string.manuscript_apply))
                            }
                        viewSaved ->
                            TextButton(onClick = { viewSaved = false }) {
                                Text(stringResource(R.string.manuscript_back))
                            }
                        config == null ->
                            TextButton(onClick = { edit = true }) {
                                Text(stringResource(R.string.manuscript_set_key))
                            }
                        else ->
                            TextButton(onClick = { start() }) {
                                Text(stringResource(R.string.manuscript_send))
                            }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dismiss() }) {
                        Text(
                            stringResource(
                                if (job != null) R.string.manuscript_cancel
                                else R.string.action_close
                            )
                        )
                    }
                },
            )
    }

@Composable
private fun ManuscriptReader(ed: Edition, lang: TitleLanguage, change: (TitleLanguage) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(
                TitleLanguage.EN to "English",
                TitleLanguage.ZH to "中文",
                TitleLanguage.ORIGINAL to stringResource(R.string.manuscript_original),
            )
            .forEach { (k, v) ->
                FilterChip(selected = k == lang, onClick = { change(k) }, label = { Text(v) })
            }
    }
    if (ed.rows.isEmpty() && ed.credits.isEmpty())
        Text(stringResource(R.string.manuscript_no_evidence))
    else
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ed.rows) { r ->
                val label =
                    when (r.kind) {
                        ItemKind.ALBUM -> R.string.manuscript_album
                        ItemKind.COLLECTION -> R.string.manuscript_collection
                        ItemKind.WORK -> R.string.manuscript_work
                        ItemKind.MOVEMENT -> R.string.manuscript_movement
                        ItemKind.TRACK -> R.string.manuscript_track
                    }
                Column {
                    Text(
                        listOfNotNull(
                                r.page?.let { "P" + it },
                                stringResource(label),
                                r.second?.let { "%d:%02d".format(it / 60, it % 60) },
                            )
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(r.title(lang))
                    Text("「" + r.quote + "」 · " + r.id, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(ed.credits) { c ->
                Column {
                    Text(
                        listOfNotNull(c.page?.let { "P" + it }, c.name, c.role).joinToString(" · ")
                    )
                    Text(
                        "「" + c.evidence + "」 · " + c.sourceId,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
}

@Composable
private fun ManuscriptKeyDialog(
    store: ManuscriptStorage,
    current: ProviderConfig?,
    onClose: () -> Unit,
    onSaved: (ProviderConfig?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf(current?.base ?: DEFAULT_BASE) }
    var model by remember { mutableStateOf(current?.model ?: DEFAULT_MODEL) }
    // Intentionally not rememberSaveable. Do not pre-fill the secret into the UI.
    var secret by remember { mutableStateOf("") }
    var err by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.manuscript_settings)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.manuscript_key_help))
                OutlinedTextField(
                    base,
                    { base = it },
                    singleLine = true,
                    label = { Text("HTTPS Base URL") },
                )
                OutlinedTextField(
                    model,
                    { model = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.manuscript_model)) },
                )
                OutlinedTextField(
                    secret,
                    { secret = it },
                    singleLine = true,
                    label = {
                        Text(
                            if (current != null) stringResource(R.string.manuscript_existing_key)
                            else "API Key"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (err != 0) Text(stringResource(err), color = MaterialTheme.colorScheme.error)
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { store.clearKey() }
                                secret = ""
                                onSaved(null)
                            } catch (c: CancellationException) {
                                throw c
                            } catch (_: Exception) {
                                err = R.string.manuscript_store_error
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.manuscript_clear_key))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    // Changing recipient requires a freshly entered key; never forward an old
                    // credential.
                    val retained =
                        current
                            ?.takeIf { base.trim().trimEnd('/') == it.base.trimEnd('/') }
                            ?.key
                            .orEmpty()
                    val cfg =
                        ProviderConfig(
                            base.trim().trimEnd('/'),
                            model.trim(),
                            secret.trim().ifBlank { retained },
                        )
                    if (cfg.endpoint() == null) {
                        err = R.string.manuscript_bad_config
                    } else {
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { store.save(cfg) }
                                secret = ""
                                onSaved(cfg)
                            } catch (c: CancellationException) {
                                throw c
                            } catch (_: Exception) {
                                err = R.string.manuscript_store_error
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            ) {
                Text(stringResource(R.string.manuscript_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
        },
    )
}
