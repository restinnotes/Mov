package moe.ouom.neriplayer.ui.screen.tab.settings.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.sync.webdav.MovBoundProvider
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsInlineMessage
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSwitch
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionIntro
import moe.ouom.neriplayer.ui.screen.tab.settings.state.collectAsStateWithLifecycleCompat
import moe.ouom.neriplayer.ui.screen.tab.settings.state.formatSyncTime
import moe.ouom.neriplayer.ui.viewmodel.MovAccountBindingUiState
import moe.ouom.neriplayer.ui.viewmodel.MovAccountBindingViewModel

@Composable
internal fun MovAccountBindingOverviewCard(
    vm: MovAccountBindingViewModel,
    onOpenMovLogin: () -> Unit,
    onOpenDevicesDialog: () -> Unit
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycleCompat()

    LaunchedEffect(vm, context) {
        vm.refresh(context)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        MiuixSettingsSectionIntro(
            title = stringResource(R.string.mov_onboard_account_title),
            description = stringResource(R.string.mov_bind_section_desc)
        )

        state.errorMessage?.let { error ->
            MiuixSettingsInlineMessage(
                message = error,
                isSuccess = false,
                onClose = vm::clearMessages
            )
        }
        state.statusMessage?.let { msg ->
            MiuixSettingsInlineMessage(
                message = msg,
                isSuccess = true,
                onClose = vm::clearMessages
            )
        }

        if (!state.isMovLoggedIn) {
            ListItem(
                leadingContent = {
                    Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
                headlineContent = { Text(stringResource(R.string.mov_bind_login_or_register)) },
                supportingContent = { Text(stringResource(R.string.mov_bind_login_desc)) },
                trailingContent = {
                    MiuixSettingsTextButton(onClick = onOpenMovLogin) { Text(stringResource(R.string.mov_bind_login_btn)) }
                },
                modifier = Modifier.settingsItemClickable(onClick = onOpenMovLogin),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        } else {
            ListItem(
                leadingContent = {
                    Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
                headlineContent = { Text(stringResource(R.string.mov_onboard_signed_in_as, state.account)) },
                supportingContent = {
                    val syncedCount = state.cloudProviders.size
                    Text(
                        when {
                            state.needsUnlock -> stringResource(R.string.mov_bind_cloud_needs_unlock, syncedCount)
                            state.cloudKeyId != null -> stringResource(R.string.mov_bind_cloud_linked, syncedCount)
                            else -> stringResource(R.string.mov_bind_cloud_disabled)
                        }
                    )
                },
                trailingContent = {
                    if (state.isLoading || state.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        MiuixSettingsTextButton(onClick = { vm.refresh(context) }) { Text(stringResource(R.string.mov_bind_refresh)) }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )

            ListItem(
                leadingContent = {
                    Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                headlineContent = { Text(stringResource(R.string.mov_bind_devices_title)) },
                supportingContent = {
                    Text(stringResource(R.string.mov_bind_devices_count, state.deviceCount))
                },
                trailingContent = {
                    MiuixSettingsTextButton(onClick = onOpenDevicesDialog) {
                        Text(stringResource(R.string.mov_onboard_action_manage))
                    }
                },
                modifier = Modifier.settingsItemClickable(onClick = onOpenDevicesDialog),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }
    }
}

@Composable
internal fun providerSyncBadge(
    state: MovAccountBindingUiState,
    provider: MovBoundProvider,
    loggedInLocally: Boolean
): String? {
    if (!state.isMovLoggedIn) return null
    val inCloud = state.cloudProviders.containsKey(provider)
    val enabled = state.providerSyncEnabled[provider] != false
    return when {
        loggedInLocally && inCloud && enabled -> stringResource(R.string.mov_bind_badge_synced)
        loggedInLocally -> stringResource(R.string.mov_bind_badge_local_only)
        inCloud && state.needsUnlock -> stringResource(R.string.mov_bind_badge_cloud_locked)
        inCloud -> stringResource(R.string.mov_bind_badge_cloud_ready)
        else -> null
    }
}

@Composable
internal fun MovAccountBindingSyncAndSecurityCards(
    vm: MovAccountBindingViewModel,
    showDevicesDialog: Boolean,
    onShowDevicesDialogChange: (Boolean) -> Unit,
    encryptionTagRes: Int? = null,
    encryptionActionLabelRes: Int? = null,
    onRequestEnableEncryption: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycleCompat()
    if (!state.isMovLoggedIn) return

    var showSetupVaultDialog by remember { mutableStateOf(false) }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var showDeleteCloudDialog by remember { mutableStateOf(false) }
    val isSyncedAndActive = state.syncEnabled && state.hasLocalRecoveryCode && state.currentDeviceTrusted

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            headlineContent = { Text(stringResource(R.string.mov_bind_sync_toggle_title)) },
            supportingContent = {
                Text(
                    when {
                        state.legacyKeyMismatch -> stringResource(R.string.mov_bind_sync_desc_legacy)
                        !state.hasMasterRecoveryCode && !state.hasLocalRecoveryCode ->
                            stringResource(R.string.mov_bind_sync_desc_need_e2ee)
                        isSyncedAndActive -> {
                            val syncedCount = state.cloudProviders.size
                            if (syncedCount > 0) {
                                stringResource(R.string.mov_bind_cloud_linked, syncedCount)
                            } else {
                                stringResource(R.string.mov_bind_sync_desc_active)
                            }
                        }
                        else -> stringResource(R.string.mov_bind_sync_desc_off)
                    }
                )
            },
            trailingContent = {
                MiuixSettingsSwitch(
                    checked = isSyncedAndActive,
                    onCheckedChange = { checked ->
                        if (checked) {
                            when {
                                state.legacyKeyMismatch -> showRecoveryDialog = true
                                !state.hasMasterRecoveryCode && !state.hasLocalRecoveryCode && onRequestEnableEncryption != null ->
                                    onRequestEnableEncryption()
                                else -> vm.enableWithMasterKey(context)
                            }
                        } else {
                            vm.toggleSyncEnabled(context, false)
                        }
                    }
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )

        if (isSyncedAndActive) {
            val enabledSources by moe.ouom.neriplayer.core.di.AppContainer.settingsRepo.enabledSourcesFlow
                .collectAsStateWithLifecycle(initialValue = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get())
            MovBoundProvider.entries.filter { provider ->
                when (provider) {
                    MovBoundProvider.BILIBILI -> enabledSources.bilibili
                    MovBoundProvider.NETEASE -> enabledSources.netease
                    MovBoundProvider.QQ -> enabledSources.qq
                    MovBoundProvider.YOUTUBE -> enabledSources.youtube
                }
            }.forEach { provider ->
                val enabled = state.providerSyncEnabled[provider] != false
                val inCloud = state.cloudProviders.containsKey(provider)
                ListItem(
                    headlineContent = { Text(stringResource(R.string.mov_bind_sync_provider_title, provider.displayLabel(context))) },
                    supportingContent = {
                        Text(stringResource(if (inCloud) R.string.mov_bind_sync_provider_in_cloud else R.string.mov_bind_sync_provider_pending))
                    },
                    trailingContent = {
                        MiuixSettingsSwitch(
                            checked = enabled,
                            onCheckedChange = { vm.toggleProviderSync(context, provider, it) }
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiuixSettingsButton(
                    enabled = !state.isSyncing,
                    onClick = { vm.syncNow(context) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.mov_bind_sync_now))
                }
                OutlinedButton(
                    enabled = !state.isSyncing && state.cloudProviders.isNotEmpty(),
                    onClick = { vm.restoreAll(context, overwrite = true) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.mov_bind_restore_cloud))
                }
            }
            if (state.cloudProviders.isNotEmpty()) {
                TextButton(
                    enabled = !state.isSyncing,
                    onClick = { showDeleteCloudDialog = true },
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        stringResource(R.string.mov_bind_clear_cloud_short),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        } else if (state.legacyKeyMismatch || state.cloudProviders.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.legacyKeyMismatch) {
                    MiuixSettingsButton(
                        enabled = !state.isSyncing,
                        onClick = { showRecoveryDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.mov_bind_enter_legacy_code))
                    }
                }
                OutlinedButton(
                    enabled = !state.isSyncing,
                    onClick = { showDeleteCloudDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        stringResource(
                            if (state.legacyKeyMismatch) R.string.mov_bind_clear_use_master
                            else R.string.mov_bind_clear_cloud_short
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            headlineContent = { Text(stringResource(R.string.mov_bind_devices_title)) },
            supportingContent = {
                val baseText = if (state.deviceCount > 0) {
                    stringResource(R.string.mov_bind_devices_count_short, state.deviceCount)
                } else {
                    stringResource(R.string.mov_bind_manage_devices)
                }
                val suffix = encryptionTagRes?.let { " · ${stringResource(it)}" }.orEmpty()
                Text(baseText + suffix)
            },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (encryptionActionLabelRes != null && onRequestEnableEncryption != null) {
                        MiuixSettingsTextButton(onClick = onRequestEnableEncryption) {
                            Text(stringResource(encryptionActionLabelRes))
                        }
                    }
                    MiuixSettingsTextButton(onClick = { onShowDevicesDialogChange(true) }) {
                        Text(stringResource(R.string.mov_onboard_action_manage))
                    }
                }
            },
            modifier = Modifier.settingsItemClickable { onShowDevicesDialogChange(true) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }

    if (showSetupVaultDialog) {
        val generatedCode = remember { MovEnvelope.generate() }
        var confirmedSaved by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showSetupVaultDialog = false },
            title = { Text(stringResource(R.string.mov_bind_setup_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(stringResource(R.string.mov_bind_setup_dialog_desc))
                    SelectionContainer {
                        Text(
                            text = generatedCode.chunked(8).joinToString("-"),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    OutlinedButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Mov Credential Recovery Code", generatedCode.chunked(8).joinToString("-")))
                    }) {
                        Text(stringResource(R.string.mov_bind_copy_cred_code))
                    }
                    Row {
                        Checkbox(checked = confirmedSaved, onCheckedChange = { confirmedSaved = it })
                        TextButton(onClick = { confirmedSaved = !confirmedSaved }) { Text(stringResource(R.string.mov_bind_saved_cred_code)) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmedSaved && !state.isSyncing,
                    onClick = {
                        vm.initializeVaultAndUpload(context, generatedCode, requireApproval = true) {
                            showSetupVaultDialog = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.mov_e2ee_enable_and_sync))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSetupVaultDialog = false }) { Text(stringResource(R.string.mov_common_cancel)) }
            }
        )
    }

    if (showRecoveryDialog) {
        val existingCode = remember(state.hasLocalRecoveryCode, state.account) { vm.localRecoveryCode(context) }
        var codeInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text(stringResource(R.string.mov_bind_recovery_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (existingCode != null && state.currentDeviceTrusted) {
                        Text(stringResource(R.string.mov_bind_recovery_existing_hint))
                        SelectionContainer {
                            Text(
                                text = existingCode.chunked(8).joinToString("-"),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        OutlinedButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Mov Credential Recovery Code", existingCode.chunked(8).joinToString("-")))
                        }) {
                            Text(stringResource(R.string.mov_bind_copy_cred_code))
                        }
                    } else {
                        Text(stringResource(R.string.mov_bind_recovery_input_hint))
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it },
                            label = { Text(stringResource(R.string.mov_bind_recovery_input_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                if (existingCode == null || !state.currentDeviceTrusted) {
                    TextButton(
                        enabled = codeInput.isNotBlank() && !state.isSyncing,
                        onClick = {
                            vm.unlockWithCode(context, codeInput) { showRecoveryDialog = false }
                        }
                    ) { Text(stringResource(R.string.mov_bind_unlock_and_restore)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text(stringResource(R.string.mov_common_close)) }
            }
        )
    }

    if (showDevicesDialog) {
        LaunchedEffect(Unit) { vm.refresh(context) }
        AlertDialog(
            onDismissRequest = { onShowDevicesDialogChange(false) },
            title = { Text(stringResource(R.string.mov_bind_devices_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.devices.isEmpty()) {
                        Text(stringResource(R.string.mov_bind_no_devices))
                    } else {
                        state.devices.forEach { device ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = device.deviceName + if (device.isCurrent) stringResource(R.string.mov_bind_current_device_suffix) else "",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                val statusPrefix = stringResource(
                                    if (device.credTrusted) R.string.mov_bind_device_trusted else R.string.mov_bind_device_signed_in
                                )
                                val lastActive = if (device.lastUsedAt > 0L) {
                                    stringResource(R.string.mov_bind_device_last_active, formatSyncTime(device.lastUsedAt))
                                } else {
                                    ""
                                }
                                Text(
                                    text = statusPrefix + lastActive,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                device.pendingApproval?.let { pending ->
                                    Text(
                                        text = stringResource(R.string.mov_bind_device_pending_code, pending.verifyCode),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (state.currentDeviceTrusted && state.hasLocalRecoveryCode && !device.isCurrent) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            MiuixSettingsButton(
                                                enabled = !state.isSyncing,
                                                onClick = { vm.approveDevice(context, device) }
                                            ) { Text(stringResource(R.string.mov_bind_approve_btn)) }
                                            OutlinedButton(
                                                enabled = !state.isSyncing,
                                                onClick = { vm.rejectDevice(context, device) }
                                            ) { Text(stringResource(R.string.mov_bind_reject_btn)) }
                                        }
                                    }
                                }
                                if (!device.isCurrent) {
                                    TextButton(
                                        enabled = !state.isSyncing,
                                        onClick = { vm.revokeDevice(context, device) }
                                    ) {
                                        Text(stringResource(R.string.mov_bind_revoke_btn), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.refresh(context) }) { Text(stringResource(R.string.mov_bind_refresh)) }
            },
            dismissButton = {
                TextButton(onClick = { onShowDevicesDialogChange(false) }) { Text(stringResource(R.string.mov_common_close)) }
            }
        )
    }

    if (showDeleteCloudDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteCloudDialog = false },
            title = { Text(stringResource(R.string.mov_bind_delete_cloud)) },
            text = { Text(stringResource(R.string.mov_bind_delete_cloud_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteAllCloudCredentials(context)
                        showDeleteCloudDialog = false
                    }
                ) {
                    Text(stringResource(R.string.mov_bind_confirm_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCloudDialog = false }) { Text(stringResource(R.string.mov_common_cancel)) }
            }
        )
    }
}
