package moe.ouom.neriplayer.ui.screen.tab.settings.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.about.MovManualDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.sync.webdav.WebDavStorage
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsInlineMessage
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextField
import moe.ouom.neriplayer.ui.screen.tab.settings.state.collectAsStateWithLifecycleCompat
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncViewModel
import androidx.compose.ui.platform.LocalContext
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.ui.screen.tab.settings.component.RecoveryConfirmation
import androidx.compose.ui.res.stringResource

@Composable
internal fun SettingsWebDavDialogs(
    showWebDavConfigDialog: Boolean,
    onShowWebDavConfigDialogChange: (Boolean) -> Unit,
    showClearWebDavConfigDialog: Boolean,
    onShowClearWebDavConfigDialogChange: (Boolean) -> Unit,
    initialRegisterMode: Boolean = false,
    forceMovCloudMode: Boolean = false
) {
    val context = LocalContext.current
    val webDavVm: WebDavSyncViewModel = viewModel()

    LaunchedEffect(webDavVm, context) {
        webDavVm.initialize(context)
    }

    if (showWebDavConfigDialog) {
        val webDavState by webDavVm.uiState.collectAsStateWithLifecycleCompat()
        val storage = remember(context) { WebDavStorage(context) }
        var useCustomWebDav by remember(showWebDavConfigDialog, forceMovCloudMode) {
            mutableStateOf(
                !forceMovCloudMode &&
                    storage.isConfigured() &&
                    storage.getServerUrl() != MOV_CLOUD_SERVER_URL
            )
        }
        var isRegisterMode by remember(showWebDavConfigDialog, initialRegisterMode) {
            mutableStateOf(initialRegisterMode)
        }
        var handoff by remember { mutableStateOf(false) }
        var loginOnly by remember(isRegisterMode) { mutableStateOf(false) }
        var encrypt by remember { mutableStateOf(true) }
        val recovery = remember { MovEnvelope.generate() }
        var saved by remember { mutableStateOf(false) }
        var cloudUsername by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPassword by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPasswordConfirm by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var localFormError by remember(showWebDavConfigDialog) { mutableStateOf<String?>(null) }

        var serverUrl by remember(showWebDavConfigDialog) {
            mutableStateOf(storage.getServerUrl().orEmpty())
        }
        var username by remember(showWebDavConfigDialog) {
            mutableStateOf(storage.getUsername().orEmpty())
        }
        var password by remember(showWebDavConfigDialog) {
            mutableStateOf(if (useCustomWebDav) storage.getPassword().orEmpty() else "")
        }
        var basePath by remember(showWebDavConfigDialog) {
            mutableStateOf(storage.getBasePath())
        }

        val dismissConfigDialog = {
            webDavVm.clearMessages()
            localFormError = null
            onShowWebDavConfigDialogChange(false)
        }

        MiuixSettingsDialog(
            onDismissRequest = dismissConfigDialog,
            title = { Text(if (useCustomWebDav) stringResource(R.string.webdav_sync_title) else "Mov. 云同步账号") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !useCustomWebDav,
                            onClick = {
                                useCustomWebDav = false
                                localFormError = null
                                webDavVm.clearMessages()
                            },
                            label = { Text("Mov. 云账号") }
                        )
                        FilterChip(
                            selected = useCustomWebDav,
                            onClick = {
                                useCustomWebDav = true
                                localFormError = null
                                webDavVm.clearMessages()
                            },
                            label = { Text("自定义 WebDAV") }
                        )
                    }

                    (localFormError ?: webDavState.errorMessage)?.let { error ->
                        MiuixSettingsInlineMessage(
                            message = error,
                            isSuccess = false,
                            onClose = {
                                localFormError = null
                                webDavVm.clearMessages()
                            }
                        )
                    }
                    webDavState.successMessage?.let { message ->
                        MiuixSettingsInlineMessage(
                            message = message,
                            isSuccess = true,
                            onClose = webDavVm::clearMessages
                        )
                    }

                    if (!useCustomWebDav) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !isRegisterMode,
                                onClick = {
                                    isRegisterMode = false
                                    localFormError = null
                                    webDavVm.clearMessages()
                                },
                                label = { Text("登录已有账号") }
                            )
                            FilterChip(
                                selected = isRegisterMode,
                                onClick = {
                                    isRegisterMode = true
                                    localFormError = null
                                    webDavVm.clearMessages()
                                },
                                label = { Text("注册新账号") }
                            )
                        }
                        if (!isRegisterMode) {
                            FilterChip(
                                selected = loginOnly,
                                onClick = { loginOnly = !loginOnly },
                                enabled = !webDavState.isValidating,
                                label = { Text("仅登录，不同步曲库") }
                            )
                        }
                        Text(
                            text = if (loginOnly) "保留本机歌单、最近播放和统计。可在「备份与同步」中开启同步。"
                                else "登录后自动同步歌单、最近播放和统计，可在设置中关闭。已加密账号需输入恢复码。未开启加密时，服务器可读取同步内容。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(selected = handoff, onClick = { handoff = !handoff },
                            label = { Text(if (handoff) "已开启跨设备续听" else "开启跨设备续听") })
                        Text("续听会在播放时约每分钟同步曲目与进度。", style = MaterialTheme.typography.bodySmall)
                        var showPrivacy by remember { mutableStateOf(false) }
                        TextButton(onClick = { showPrivacy = true }) { Text("隐私与联网说明") }
                        if (showPrivacy) MovManualDialog("privacy") { showPrivacy = false }
                        MiuixSettingsTextField(
                            value = cloudUsername,
                            onValueChange = { cloudUsername = it },
                            label = { Text("用户名或邮箱") },
                            placeholder = { Text("3–48 位字母、数字或邮箱") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MiuixSettingsTextField(
                            value = cloudPassword,
                            onValueChange = { cloudPassword = it },
                            label = { Text("密码") },
                            placeholder = { Text("至少 6 位密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isRegisterMode) {
                            MiuixSettingsTextField(
                                value = cloudPasswordConfirm,
                                onValueChange = { cloudPasswordConfirm = it },
                                label = { Text("确认密码") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            FilterChip(selected = encrypt, onClick = { encrypt = !encrypt },
                                label = { Text(if (encrypt) "已选择端到端加密" else "开启端到端加密") })
                            if (encrypt) RecoveryConfirmation(recovery, saved) { saved = it }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.webdav_sync_desc),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        MiuixSettingsTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text(stringResource(R.string.webdav_server_url_label)) },
                            placeholder = { Text(stringResource(R.string.webdav_server_url_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MiuixSettingsTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text(stringResource(R.string.webdav_username_label)) },
                            placeholder = { Text(stringResource(R.string.webdav_username_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MiuixSettingsTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.webdav_password_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        MiuixSettingsTextField(
                            value = basePath,
                            onValueChange = { basePath = it },
                            label = { Text(stringResource(R.string.webdav_base_path_label)) },
                            placeholder = { Text(stringResource(R.string.webdav_base_path_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.webdav_remote_file_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                when {
                    webDavState.isConfigured -> {
                        MiuixSettingsButton(onClick = dismissConfigDialog) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                    !useCustomWebDav -> {
                        MiuixSettingsButton(
                            onClick = {
                                if (isRegisterMode && cloudPassword != cloudPasswordConfirm) {
                                    localFormError = "两次输入的密码不一致"
                                    return@MiuixSettingsButton
                                }
                                localFormError = null
                                webDavVm.authenticateMovCloud(
                                    context = context,
                                    isRegister = isRegisterMode,
                                    username = cloudUsername,
                                    handoff = handoff,
                                    autoSync = !loginOnly,
                                    newRecovery = if (isRegisterMode && encrypt) recovery else null,
                                    password = cloudPassword
                                )
                            },
                            enabled = !webDavState.isValidating && (useCustomWebDav || !isRegisterMode || !encrypt || saved)
                        ) {
                            if (webDavState.isValidating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                            Text(if (isRegisterMode) "注册并同步" else if (loginOnly) "登录" else "登录并同步")
                        }
                    }
                    else -> {
                        MiuixSettingsButton(
                            onClick = {
                                webDavVm.validateAndSaveConfiguration(
                                    context = context,
                                    serverUrl = serverUrl,
                                    username = username,
                                    password = password,
                                    basePath = basePath
                                )
                            },
                            enabled = !webDavState.isValidating && (useCustomWebDav || !isRegisterMode || !encrypt || saved)
                        ) {
                            if (webDavState.isValidating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                            Text(stringResource(R.string.webdav_validate_and_save))
                        }
                    }
                }
            },
            dismissButton = {
                MiuixSettingsTextButton(onClick = dismissConfigDialog) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showClearWebDavConfigDialog) {
        MiuixSettingsDialog(
            onDismissRequest = { onShowClearWebDavConfigDialogChange(false) },
            title = { Text(stringResource(R.string.sync_clear_config)) },
            text = { Text(stringResource(R.string.webdav_clear_config_desc)) },
            confirmButton = {
                MiuixSettingsTextButton(
                    onClick = {
                        webDavVm.clearConfiguration(context)
                        onShowClearWebDavConfigDialogChange(false)
                    }
                ) {
                    Text(
                        stringResource(R.string.action_confirm_clear),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                MiuixSettingsTextButton(onClick = { onShowClearWebDavConfigDialogChange(false) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
