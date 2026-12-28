package moe.ouom.neriplayer.ui.component.classical

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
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
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.ReviewBatch
import moe.ouom.neriplayer.core.classical.catalog.ReviewChange

@Composable
internal fun ListeningBackupButton() {
    if (!ClassicalCatalog.enabled) return
    var showing by remember { mutableStateOf(false) }
    TextButton(onClick = { showing = true }) { Text("听歌分类数据") }
    if (showing) ReviewDialog { showing = false }
}

private fun RecordingRecognition.label(): String {
    if (kind.name != "PERFORMANCE") return kind.name
    return listOf(
        "演奏 " + performers.joinToString { it.name }.ifEmpty { "—" },
        "作曲 " + composers.joinToString { it.name }.ifEmpty { "—" },
        works.joinToString { it.name },
    ).filter(String::isNotEmpty).joinToString(" · ")
}

@Composable
private fun ReviewDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf<ReviewBatch?>(null) }
    var details by remember { mutableStateOf(false) }
    var canUndo by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(emptyList<ReviewChange>()) }
    var selected by remember { mutableStateOf(emptySet<Int>()) }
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
        rows = emptyList()
        details = false
    }
    LaunchedEffect(Unit) { runJob { load() } }
    suspend fun preview(text: String) {
        rows = ClassicalCatalog.preview(context,checkNotNull(batch),text)
        selected = rows.filter { it.errors.isEmpty() && it.localNames.isEmpty() }.map { it.index }.toSet()
        if (rows.isEmpty()) message = "本批没有修改"
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) runJob {
            val prompt = checkNotNull(batch).prompt
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(prompt) }
            }
            message = "已保存整理请求"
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
                            append(chunk,0,n)
                        }
                    }
                }
            }
            preview(text)
        }
    }
    fun submit(undo: Boolean) = runJob {
        ClassicalCatalog.submit(context,checkNotNull(batch),rows.filter { it.index in selected },undo)
        load()
        message = if (undo) "已撤销上次整理" else "已保存到本机，未修改原题"
    }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(18.dp)) {
                Text("听歌分类数据",style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message,style = MaterialTheme.typography.bodySmall)
                val b = batch
                if (b != null && rows.isEmpty()) {
                    Text("共 ${b.rows.size} 条听歌记录。可将标题、简介和署名交给外部 AI 校对。仅影响本机智能歌单和统计。",style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(enabled = !busy,onClick = {
                            runJob {
                                require(b.prompt.toByteArray().size < 400000) { "内容较多，请导出文件" }
                                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Mov",b.prompt))
                                message = "已复制整理请求"
                            }
                        }) { Text("复制请求") }
                        TextButton(enabled = !busy,onClick = { export.launch(b.id+".txt") }) { Text("导出文件") }
                    }
                    Row {
                        TextButton(enabled = !busy,onClick = { import.launch(arrayOf("application/json","text/*")) }) { Text("导入结果") }
                        TextButton(enabled = !busy,onClick = { runJob {
                            val text = context.getSystemService(ClipboardManager::class.java).primaryClip
                                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                            require(!text.isNullOrBlank()) { "剪贴板中没有文字" }
                            preview(text)
                        } }) { Text("粘贴结果") }
                    }
                }
                if (rows.isNotEmpty()) {
                    Text("可应用 ${selected.size} 条，原始曲目保持不变")
                    TextButton(onClick = { details = !details }) { Text(if (details) "收起明细" else "查看明细") }
                    val local = rows.filter { it.errors.isEmpty() && it.localNames.isNotEmpty() }
                    if (local.isNotEmpty()) Text("另有 ${local.size} 条包含库外署名，默认跳过",style = MaterialTheme.typography.bodySmall)
                    if (details) Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy,onClick = {
                            selected = if (selected.isNotEmpty()) emptySet() else rows.filter { it.errors.isEmpty() && it.localNames.isEmpty() }.map { it.index }.toSet()
                        }) { Text(if (selected.isNotEmpty()) "取消全选" else "全选库内") }
                        if (local.isNotEmpty()) TextButton(enabled = !busy,onClick = {
                            selected = selected + local.map { it.index }
                        }) { Text("选中库外 ${local.size} 条") }
                    }
                    if (rows.any { it.errors.isNotEmpty() }) Text("冲突 ${rows.count { it.errors.isNotEmpty() }} 条，暂不写入")
                    if (details) LazyColumn(Modifier.weight(1f,fill = false)) {
                        items(rows,key = { it.index }) { row ->
                            val on = row.index in selected
                            Row(Modifier.fillMaxWidth().toggleable(on,enabled = row.errors.isEmpty() && !busy) {
                                selected = if (it) selected + row.index else selected - row.index
                            }.padding(vertical = 6.dp)) {
                                Checkbox(on,null,enabled = row.errors.isEmpty())
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text("${row.index}  ${row.original.source.partTitle}",style = MaterialTheme.typography.titleSmall)
                                    Text(row.original.label(),style = MaterialTheme.typography.bodySmall)
                                    if (row.errors.isEmpty()) Text("→ "+row.updated.label(),color = MaterialTheme.colorScheme.primary)
                                    else Text(row.errors.joinToString(),color = MaterialTheme.colorScheme.error)
                                    if (row.localNames.isNotEmpty()) Text("仅按名字在本机归类，请核实 "+row.localNames.joinToString("、"),color = MaterialTheme.colorScheme.tertiary)
                                    Text(row.reasons.joinToString(),style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    if (rows.isNotEmpty()) {
                        TextButton(onClick = { rows = emptyList(); details = false },enabled = !busy) { Text("返回") }
                        Button(onClick = { submit(false) },enabled = !busy && selected.isNotEmpty()) { Text("保存 ${selected.size} 条") }
                    } else if (canUndo) TextButton(onClick = { submit(true) },enabled = !busy) { Text("撤销上次整理") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = close) { Text("关闭") }
                }
            }
        }
    }
}
