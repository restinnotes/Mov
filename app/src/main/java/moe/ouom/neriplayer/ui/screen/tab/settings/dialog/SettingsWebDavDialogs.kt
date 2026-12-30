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
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.viewmodel.WebDavSyncViewModel
import androidx.compose.ui.platform.LocalContext
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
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
        var cloudUsername by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPassword by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var cloudPasswordConfirm by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var legacyUnlockCode by remember(showWebDavConfigDialog) { mutableStateOf("") }
        var legacyUnlockError by remember(showWebDavConfigDialog) { mutableStateOf(false) }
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
            title = { Text(stringResource(if (useCustomWebDav) R.string.webdav_sync_title else R.string.mov_cloud_title)) },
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
                                label = { Text(stringResource(R.string.mov_cloud_chip_mov)) },
                                shape = MovShapes.Pill
                            )
                            FilterChip(
                                selected = useCustomWebDav,
                                onClick = {
                                    useCustomWebDav = true
                                    localFormError = null
                                    webDavVm.clearMessages()
                                },
                                label = { Text(stringResource(R.string.mov_cloud_chip_custom_webdav)) },
                                shape = MovShapes.Pill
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

                    if (!useCustomWebDav && !wasConfiguredOnOpen && webDavState.isConfigured && webDavState.requiresRecovery) {
                        Text(
                            text = stringResource(R.string.mov_cloud_legacy_unlock_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        MiuixSettingsTextField(
                            value = legacyUnlockCode,
                            onValueChange = {
                                legacyUnlockCode = it
                                legacyUnlockError = false
                            },
                            label = { Text(stringResource(R.string.mov_cloud_recovery_64_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (legacyUnlockError) {
                            Text(
                                text = stringResource(R.string.mov_e2ee_recovery_mismatch),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (!useCustomWebDav) {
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
                                label = { Text(stringResource(R.string.mov_onboard_login)) },
                                shape = MovShapes.Pill
                            )
                            FilterChip(
                                selected = isRegisterMode,
                                onClick = {
                                    isRegisterMode = true
                                    localFormError = null
                                    webDavVm.clearMessages()
                                },
                                label = { Text(stringResource(R.string.mov_cloud_register_new)) },
                                shape = MovShapes.Pill
                            )
                        }
                        Text(
                            text = stringResource(if (isRegisterMode) R.string.mov_cloud_register_hint else R.string.mov_cloud_login_hint),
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
                                text = stringResource(R.string.mov_cloud_sync_library_e2ee),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = syncPlatforms,
                                enabled = !webDavState.isValidating,
                                onCheckedChange = { syncPlatforms = it }
                            )
                            Text(
                                text = stringResource(R.string.mov_cloud_sync_platforms_e2ee),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        MiuixSettingsTextField(
                            value = cloudUsername,
                            onValueChange = { cloudUsername = it },
                            label = { Text(stringResource(R.string.mov_cloud_username_label)) },
                            placeholder = { Text(stringResource(R.string.mov_cloud_username_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MiuixSettingsTextField(
                            value = cloudPassword,
                            onValueChange = { cloudPassword = it },
                            label = { Text(stringResource(R.string.mov_cloud_password_label)) },
                            placeholder = {
                                Text(
                                    stringResource(
                                        if (isRegisterMode) R.string.mov_cloud_password_placeholder_register
                                        else R.string.mov_cloud_password_placeholder_login
                                    )
                                )
                            },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isRegisterMode) {
                            MiuixSettingsTextField(
                                value = cloudPasswordConfirm,
                                onValueChange = { cloudPasswordConfirm = it },
                                label = { Text(stringResource(R.string.mov_cloud_confirm_password_label)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(R.string.mov_cloud_remember_password_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        var showPrivacy by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.mov_cloud_proxy_short),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { showPrivacy = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(stringResource(R.string.mov_cloud_privacy_link), style = MaterialTheme.typography.labelSmall)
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
                    !useCustomWebDav && !wasConfiguredOnOpen && webDavState.isConfigured && webDavState.requiresRecovery -> {
                        MiuixSettingsButton(
                            onClick = {
                                if (webDavVm.setRecovery(context, legacyUnlockCode)) {
                                    legacyUnlockCode = ""
                                    dismissConfigDialog()
                                } else {
                                    legacyUnlockError = true
                                }
                            },
                            enabled = legacyUnlockCode.isNotBlank() && !webDavState.isSyncing
                        ) {
                            Text(stringResource(R.string.mov_e2ee_unlock_and_sync))
                        }
                    }
                    webDavState.isConfigured -> {
                        MiuixSettingsButton(onClick = dismissConfigDialog) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                    !useCustomWebDav -> {
                        MiuixSettingsButton(
                            onClick = {
                                if (isRegisterMode && cloudPassword != cloudPasswordConfirm) {
                                    localFormError = context.getString(R.string.mov_cloud_password_mismatch)
                                    return@MiuixSettingsButton
                                }
                                localFormError = null
                                webDavVm.authenticateMovCloud(
                                    context = context,
                                    isRegister = isRegisterMode,
                                    username = cloudUsername,
                                    handoff = syncLibrary,
                                    autoSync = syncLibrary,
                                    newRecovery = null,
                                    password = cloudPassword,
                                    syncPlatformCredentials = syncPlatforms,
                                    encrypt = true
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
                            Text(
                                stringResource(
                                    when {
                                        isRegisterMode && (syncLibrary || syncPlatforms) -> R.string.mov_cloud_register_and_sync
                                        isRegisterMode -> R.string.mov_cloud_register_btn
                                        syncLibrary || syncPlatforms -> R.string.mov_cloud_login_and_sync
                                        else -> R.string.mov_bind_login_btn
                                    }
                                )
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
        val isMovCloud = webDavState.isMovCloud
        MiuixSettingsDialog(
            onDismissRequest = { onShowClearWebDavConfigDialogChange(false) },
            title = {
                Text(stringResource(if (isMovCloud) R.string.mov_cloud_logout_title else R.string.sync_clear_config))
            },
            text = {
                Text(
                    stringResource(
                        if (isMovCloud) {
                            if (webDavState.authMode == "e2ee-v2") R.string.mov_cloud_logout_desc_v2
                            else R.string.mov_cloud_logout_desc_legacy
                        } else {
                            R.string.webdav_clear_config_desc
                        }
                    )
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
                        stringResource(if (isMovCloud) R.string.mov_cloud_logout_btn else R.string.action_confirm_clear),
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
