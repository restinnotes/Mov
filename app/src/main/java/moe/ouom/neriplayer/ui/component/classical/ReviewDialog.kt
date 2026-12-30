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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ReviewBatch

@Composable
internal fun ListeningReviewButton() {
    if (!ClassicalCatalog.enabled) return
    var showing by remember { mutableStateOf(false) }
    TextButton(onClick = { showing = true }) { Text("AI 整理") }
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
            catch (e: Exception) { message = e.message?.take(140) ?: "操作失败，请检查文件和格式" }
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
            message = "这是发给 AI 的清单，请复制 AI 的完整回复。"
            return
        }
        val parsed = try {
            ClassicalCatalog.preview(context, current, text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = if (e.message?.contains("批次") == true) "回复与清单不匹配，请用当前清单重新整理。"
                else "无法读取结果，请复制 AI 的完整回复，或换一个结果文件。"
            return
        }
        val valid = parsed.filter { it.errors.isEmpty() }
        if (valid.isEmpty()) {
            message = "本批没有需要更新的分类。"
            return
        }
        ClassicalCatalog.submit(context, current, valid, undo = false)
        load()
        message = "已更新 ${valid.size} 条分类，智能歌单与统计已同步。"
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) runJob {
            val prompt = checkNotNull(batch).prompt
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(prompt) }
            }
            message = "已导出清单文件"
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
                            require(length + n <= 4_000_000) { "文件过大，请分批整理" }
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
        message = "已撤销上次整理，智能歌单与统计已恢复。"
    }
    Dialog(onDismissRequest = { if (!busy) close() }) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 660.dp).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val b = batch
                Text("AI 整理", style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
                if (b != null) {
                    val large = remember(b.id) { b.prompt.toByteArray().size >= 400_000 }
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("共 ${b.rows.size} 条。把清单发给你常用的 AI，再把回复带回来。")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "导入后直接更新本机智能歌单和统计，原标题和歌单顺序不变。Mov. 不会自动发送。",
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
                                        message = "已复制，粘贴到 AI 对话里即可。"
                                    }
                                },
                                enabled = !busy, modifier = Modifier.fillMaxWidth()
                            ) { Text(if (large) "导出清单文件" else "复制清单") }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    runJob {
                                        val text = context.getSystemService(ClipboardManager::class.java).primaryClip
                                            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                                        require(!text.isNullOrBlank()) { "剪贴板里没有文字" }
                                        applyReply(text)
                                    }
                                },
                                enabled = !busy, modifier = Modifier.fillMaxWidth()
                            ) { Text("粘贴 AI 回复") }
                        }
                        item {
                            if (large || files) {
                                Row {
                                    if (!large) TextButton(enabled = !busy, onClick = { export.launch(b.id + ".txt") }) {
                                        Text("导出清单")
                                    }
                                    TextButton(enabled = !busy, onClick = { import.launch(arrayOf("application/json", "text/*")) }) {
                                        Text("导入结果文件")
                                    }
                                }
                            } else TextButton(onClick = { files = true }) { Text("用文件整理") }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (canUndo) TextButton(onClick = { undoLast() }, enabled = !busy) { Text("撤销上次整理") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = close, enabled = !busy) { Text("关闭") }
                }
            }
        }
    }
}
