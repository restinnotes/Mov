package moe.ouom.neriplayer.ui.component.classical

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ReviewBatch

@Composable
internal fun ListeningReviewButton() {
    if (!ClassicalCatalog.enabled) return
    var showing by remember { mutableStateOf(false) }
    TextButton(onClick = { showing = true }) { Text(stringResource(R.string.mov_review_btn)) }
    if (showing) ReviewDialog { showing = false }
}

@Composable
private fun ReviewDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf<ReviewBatch?>(null) }
    var files by remember { mutableStateOf(false) }
    var canUndo by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun runJob(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message?.take(140) ?: context.getString(R.string.mov_review_err_generic) }
            finally { busy = false }
        }
    }
    suspend fun load() {
        val data = ClassicalCatalog.review(context.applicationContext)
        batch = data.first
        canUndo = data.second
        files = false
    }
    LaunchedEffect(Unit) { runJob { load() } }
    suspend fun applyReply(text: String) {
        val current = checkNotNull(batch)
        if (text.trim() == current.prompt.trim()) {
            message = context.getString(R.string.mov_review_err_pasted_prompt)
            return
        }
        val parsed = try {
            ClassicalCatalog.preview(context, current, text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = if (e.message?.contains("批次") == true || e.message?.contains("batch", ignoreCase = true) == true) {
                context.getString(R.string.mov_review_err_batch_mismatch)
            } else {
                context.getString(R.string.mov_review_err_parse_failed)
            }
            return
        }
        val valid = parsed.filter { it.errors.isEmpty() }
        if (valid.isEmpty()) {
            message = context.getString(R.string.mov_review_no_updates)
            return
        }
        ClassicalCatalog.submit(context, current, valid, undo = false)
        load()
        message = context.getString(R.string.mov_review_updated_count, valid.size)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) runJob {
            val prompt = checkNotNull(batch).prompt
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(prompt) }
            }
            message = context.getString(R.string.mov_review_exported_file)
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runJob {
            val text = withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                    val chunk = CharArray(8192)
                    buildString {
                        while (true) {
                            val n = reader.read(chunk)
                            if (n < 0) break
                            require(length + n <= 4_000_000) { context.getString(R.string.mov_review_file_too_large) }
                            append(chunk, 0, n)
                        }
                    }
                }
            }
            applyReply(text)
        }
    }
    fun undoLast() = runJob {
        ClassicalCatalog.submit(context, checkNotNull(batch), rows = null, undo = true)
        load()
        message = context.getString(R.string.mov_review_undone)
    }
    Dialog(onDismissRequest = { if (!busy) close() }) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 660.dp).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val b = batch
                Text(stringResource(R.string.mov_review_btn), style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
                if (b != null) {
                    val large = remember(b.id) { b.prompt.toByteArray().size >= 400_000 }
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text(stringResource(R.string.mov_review_summary_line, b.rows.size))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.mov_review_privacy_note),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        item {
                            Button(
                                onClick = {
                                    if (large) export.launch(b.id + ".txt")
                                    else runJob {
                                        context.getSystemService(ClipboardManager::class.java)
                                            .setPrimaryClip(ClipData.newPlainText("Mov", b.prompt))
                                        message = context.getString(R.string.mov_review_copied_msg)
                                    }
                                },
                                enabled = !busy, modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(if (large) R.string.mov_review_export_file_btn else R.string.mov_review_copy_list_btn)) }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    runJob {
                                        val text = context.getSystemService(ClipboardManager::class.java).primaryClip
                                            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                                        require(!text.isNullOrBlank()) { context.getString(R.string.mov_review_clipboard_empty) }
                                        applyReply(text)
                                    }
                                },
                                enabled = !busy, modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.mov_review_paste_reply_btn)) }
                        }
                        item {
                            if (large || files) {
                                Row {
                                    if (!large) TextButton(enabled = !busy, onClick = { export.launch(b.id + ".txt") }) {
                                        Text(stringResource(R.string.mov_review_export_short_btn))
                                    }
                                    TextButton(enabled = !busy, onClick = { import.launch(arrayOf("application/json", "text/*")) }) {
                                        Text(stringResource(R.string.mov_review_import_file_btn))
                                    }
                                }
                            } else TextButton(onClick = { files = true }) { Text(stringResource(R.string.mov_review_use_files_btn)) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (canUndo) TextButton(onClick = { undoLast() }, enabled = !busy) { Text(stringResource(R.string.mov_review_undo_btn)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.mov_common_close)) }
                }
            }
        }
    }
}
