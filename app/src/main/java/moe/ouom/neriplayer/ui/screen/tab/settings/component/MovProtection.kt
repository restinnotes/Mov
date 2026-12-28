package moe.ouom.neriplayer.ui.screen.tab.settings.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncUiState
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncViewModel

@Composable
private fun RecoveryText(code: String) {
    SelectionContainer {
        Text(code.chunked(8).joinToString(" "), fontFamily = FontFamily.Monospace)
    }
}

@Composable
internal fun RecoveryConfirmation(code: String, saved: Boolean, confirm: (Boolean) -> Unit) {
    Text("请长按复制并妥善保存恢复码。其他设备登录时需要它。若丢失且所有设备都已退出，将无法解密。启用后不能退回明文同步，旧客户端需升级。")
    RecoveryText(code)
    Row {
        Checkbox(saved, confirm)
        TextButton(onClick = { confirm(!saved) }) { Text("我已保存恢复码") }
    }
}

@Composable
internal fun MovProtection(vm: WebDavSyncViewModel, state: WebDavSyncUiState) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("跨设备续听") },
        supportingContent = { Text("单独同步曲目与进度，播放时约每分钟一次。") },
        trailingContent = { Switch(state.handoff, vm::toggleHandoff) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    ListItem(
        headlineContent = { Text("加密与恢复") },
        supportingContent = { Text(when {
            state.requiresRecovery -> "请先输入恢复码"
            state.hasRecovery && state.locked -> "等待加密同步完成，续听已暂停"
            state.hasRecovery -> "已开启端到端加密"
            else -> "未加密，服务器可读取同步内容"
        }) },
        trailingContent = { TextButton(onClick = { open = true }, enabled = !state.isSyncing) { Text("管理") } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    if (!open) return
    val code = remember { vm.recoveryCode() ?: MovEnvelope.generate() }
    var saved by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(state.requiresRecovery) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("加密与恢复") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (restore) {
                    Text("粘贴另一设备保存的 64 位恢复码。恢复码只在本机解密，不会发送给服务器。")
                    OutlinedTextField(input, { input = it; error = false }, label = { Text("恢复码") },
                        visualTransformation = PasswordVisualTransformation(), isError = error)
                } else if (state.hasRecovery) {
                    Text("这是你的恢复码。请长按复制并妥善保存，不要发给其他人。")
                    RecoveryText(code)
                } else {
                    Text("同步前会先在本机合并并加密已有云端数据。开启后只有持有恢复码的设备可解密。")
                    RecoveryConfirmation(code, saved) { saved = it }
                }
                if (state.locked && !state.requiresRecovery) {
                    TextButton(onClick = { restore = !restore }) { Text(if (restore) "返回" else "使用已有恢复码") }
                }
                if (error) Text("恢复码与账号不匹配，请检查后重试。", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (!state.hasRecovery || restore) {
                TextButton(enabled = if (restore) input.isNotBlank() else saved, onClick = {
                    if (vm.setRecovery(context, if (restore) input else code)) open = false else error = true
                }) { Text(if (restore) "解锁并同步" else "开启并同步") }
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("关闭") } }
    )
}
