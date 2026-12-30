package moe.ouom.neriplayer.ui.screen.tab.settings.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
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

    val webDavState by webDavVm.uiState.collectAsStateWithLifecycleCompat()

    if (showWebDavConfigDialog) {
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
        var syncLibrary by remember(showWebDavConfigDialog) { mutableStateOf(true) }
        var syncPlatforms by remember(showWebDavConfigDialog) { mutableStateOf(true) }
        var encrypt by remember(showWebDavConfigDialog) { mutableStateOf(true) }
        val recovery = remember(showWebDavConfigDialog) { MovEnvelope.generate() }
        var saved by remember(showWebDavConfigDialog) { mutableStateOf(false) }
        var cloudUsername by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPassword by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPasswordConfirm by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var localFormError by remember(showWebDavConfigDialog) { mutableStateOf<String?>(null) }
        val wasConfiguredOnOpen = remember(showWebDavConfigDialog) { storage.isConfigured() }

        LaunchedEffect(webDavState.isConfigured, webDavState.requiresRecovery, showWebDavConfigDialog) {
            if (showWebDavConfigDialog && !wasConfiguredOnOpen && webDavState.isConfigured && !webDavState.requiresRecovery) {
                webDavVm.clearMessages()
                onShowWebDavConfigDialogChange(false)
            }
        }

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
                    if (!forceMovCloudMode) {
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
                        Text(
                            text = when {
                                isRegisterMode -> "可分别勾选要开启的同步项（开启端到端加密后均受总恢复码保护，后续也可在设置随时开关）。"
                                else -> "可分别勾选登录后要启用的同步项；已加密账号需输入恢复码解锁。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = syncLibrary,
                                enabled = !webDavState.isValidating,
                                onCheckedChange = { syncLibrary = it }
                            )
                            Text(
                                text = if (isRegisterMode && encrypt) {
                                    "同步歌单、听歌记录与跨设备续听（端到端加密）"
                                } else {
                                    "同步歌单、听歌记录与跨设备续听"
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val platformToggleEnabled = !webDavState.isValidating && (!isRegisterMode || encrypt)
                            Checkbox(
                                checked = syncPlatforms && (!isRegisterMode || encrypt),
                                enabled = platformToggleEnabled,
                                onCheckedChange = { syncPlatforms = it }
                            )
                            Text(
                                text = if (isRegisterMode && !encrypt) {
                                    "同步平台登录态（需先开启端到端加密）"
                                } else {
                                    "同步平台登录态（端到端加密）"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (platformToggleEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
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
                            FilterChip(
                                selected = encrypt,
                                onClick = {
                                    val next = !encrypt
                                    encrypt = next
                                    if (!next) syncPlatforms = false
                                },
                                label = { Text(if (encrypt) "端到端加密（推荐，同时加密歌单与登录态）" else "开启端到端加密") }
                            )
                            if (encrypt) RecoveryConfirmation(recovery, saved) { saved = it }
                        }
                        var showPrivacy by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "云同步走海外节点，直连失败请开代理",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { showPrivacy = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("隐私说明", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (showPrivacy) MovManualDialog("privacy") { showPrivacy = false }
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
                                    handoff = syncLibrary,
                                    autoSync = syncLibrary,
                                    newRecovery = if (isRegisterMode && encrypt) recovery else null,
                                    password = cloudPassword,
                                    syncPlatformCredentials = syncPlatforms && (!isRegisterMode || encrypt)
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
                            Text(
                                when {
                                    isRegisterMode && (syncLibrary || (syncPlatforms && encrypt)) -> "注册并同步"
                                    isRegisterMode -> "注册"
                                    syncLibrary || syncPlatforms -> "登录并同步"
                                    else -> "登录"
                                }
                            )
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
        val isMovCloud = webDavState.isMovCloud
        MiuixSettingsDialog(
            onDismissRequest = { onShowClearWebDavConfigDialogChange(false) },
            title = {
                Text(if (isMovCloud) "退出 Mov. 云账号" else stringResource(R.string.sync_clear_config))
            },
            text = {
                Text(
                    if (isMovCloud) {
                        "退出后将清除本机登录态并停止自动同步，不会删除云端数据。如已开启端到端加密，请确保已保存好恢复码。"
                    } else {
                        stringResource(R.string.webdav_clear_config_desc)
                    }
                )
            },
            confirmButton = {
                MiuixSettingsTextButton(
                    onClick = {
                        webDavVm.clearConfiguration(context)
                        onShowClearWebDavConfigDialogChange(false)
                    }
                ) {
                    Text(
                        if (isMovCloud) "退出登录" else stringResource(R.string.action_confirm_clear),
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
