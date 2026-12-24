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
import androidx.compose.ui.res.stringResource

@Composable
internal fun SettingsWebDavDialogs(
    showWebDavConfigDialog: Boolean,
    onShowWebDavConfigDialogChange: (Boolean) -> Unit,
    showClearWebDavConfigDialog: Boolean,
    onShowClearWebDavConfigDialogChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val webDavVm: WebDavSyncViewModel = viewModel()

    LaunchedEffect(webDavVm, context) {
        webDavVm.initialize(context)
    }

    if (showWebDavConfigDialog) {
        val webDavState by webDavVm.uiState.collectAsStateWithLifecycleCompat()
        val storage = remember(context) { WebDavStorage(context) }
        var useCustomWebDav by remember(showWebDavConfigDialog) {
            mutableStateOf(
                storage.isConfigured() &&
                    !(storage.getServerUrl().orEmpty().contains("sync.restinnotes.me", ignoreCase = true))
            )
        }
        var isRegisterMode by remember(showWebDavConfigDialog) { mutableStateOf(false) }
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
            mutableStateOf(storage.getPassword().orEmpty())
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
                        Text(
                            text = "在手机端与桌面端登录同一 Mov. 账号，即可跨网络自动同步歌单、最近播放与播放统计（sync.restinnotes.me），无需配置服务器地址。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                    password = cloudPassword
                                )
                            },
                            enabled = !webDavState.isValidating
                        ) {
                            if (webDavState.isValidating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                            Text(if (isRegisterMode) "注册并同步" else "登录并同步")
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
                            enabled = !webDavState.isValidating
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
