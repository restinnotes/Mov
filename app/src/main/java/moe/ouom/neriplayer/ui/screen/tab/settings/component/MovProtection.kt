package moe.ouom.neriplayer.ui.screen.tab.settings.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncUiState
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncViewModel

@Composable
private fun RecoveryText(code: String) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    val formatted = remember(code) { code.chunked(8).joinToString(" ") }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Mov Recovery Code", code))
                    copied = true
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (copied) "已复制" else "复制", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun RecoveryConfirmation(code: String, saved: Boolean, confirm: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "换设备或退出重登需输入此恢复码；恢复码和已解锁设备同时丢失时，云端数据无法找回。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        RecoveryText(code)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(saved, confirm)
            TextButton(onClick = { confirm(!saved) }) { Text("我已保存恢复码") }
        }
    }
}

@Composable
internal fun MovProtection(
    vm: WebDavSyncViewModel,
    state: WebDavSyncUiState,
    showEncryption: Boolean = true
) {
    ListItem(
        headlineContent = { Text("跨设备续听") },
        supportingContent = { Text("单独同步曲目与进度，播放时约每分钟一次。") },
        trailingContent = { Switch(state.handoff, vm::toggleHandoff) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    if (showEncryption) {
        MovEncryptionSetting(vm, state)
    }
}

@Composable
internal fun MovEncryptionSetting(vm: WebDavSyncViewModel, state: WebDavSyncUiState) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("加密与恢复") },
        supportingContent = { Text(when {
            state.requiresRecovery -> "云端已加密，输入 64 位恢复码解锁后才能继续同步和续听"
            state.hasRecovery && state.locked -> "等待首次加密同步完成，期间暂不同步续听进度"
            state.hasRecovery -> "已开启：歌单、听歌记录与续听在本机加密后上传，服务器无法解密"
            else -> "当前未加密：歌单、听歌记录和续听进度在服务器可读（不含平台登录态）；开启后不可退回未加密，换设备需输入 64 位恢复码"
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
                    Text("同步前会先在本机合并并加密已有云端数据。开启后不可退回未加密状态，账号密码不能解密，只有持有 64 位恢复码的设备可读取。")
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
