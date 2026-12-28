package moe.ouom.neriplayer.core.classical.catalog

import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@Composable
internal fun CatalogNetworkSetting() {
    if (!ClassicalCatalog.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(ClassicalCatalog.baseUrl(context)) }
    var draft by remember { mutableStateOf<String?>(null) }
    var invalid by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text("古典录音目录") },
        supportingContent = { Text(status ?: if (current.isBlank()) "内置词典 · 离线" else current) },
        modifier =
            Modifier.clickable {
                draft = current
                invalid = false
            },
    )
    if (draft != null)
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text("古典录音目录") },
            text = {
                OutlinedTextField(
                    value = draft.orEmpty(),
                    onValueChange = {
                        draft = it
                        invalid = false
                    },
                    label = { Text("静态目录网址") },
                    singleLine = true,
                    isError = invalid,
                    supportingText = {
                        Text(if (invalid) "请输入 HTTPS 网址，或留空使用离线词典。" else "留空只用内置词典。填入后，听歌时才按需缓存资料。")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = draft.orEmpty()
                        if (ClassicalCatalog.configureBaseUrl(context, text)) {
                            current = ClassicalCatalog.baseUrl(context)
                            draft = null
                            status = null
                            if (current.isNotEmpty()) {
                                val target = current
                                scope.launch {
                                    val ok = ClassicalCatalog.refreshDirectory(context)
                                    if (target == current)
                                        status = if (ok) "目录已就绪" else "暂时连不上，仍可使用离线资料"
                                }
                            }
                        } else invalid = true
                    }
                ) {
                    Text("保存")
                }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text("取消") } },
        )
}
