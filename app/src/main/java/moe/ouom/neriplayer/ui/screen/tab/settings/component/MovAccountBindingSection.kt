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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            title = "Mov. 账号",
            description = "使用 Mov. 总恢复码端到端加密同步 4 平台登录态，换设备输入总恢复码即可自动恢复"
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
                headlineContent = { Text("登录或注册 Mov. 账号") },
                supportingContent = { Text("登录后可将已连接的平台授权加密同步到其他设备") },
                trailingContent = {
                    MiuixSettingsTextButton(onClick = onOpenMovLogin) { Text("登录") }
                },
                modifier = Modifier.settingsItemClickable(onClick = onOpenMovLogin),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        } else {
            ListItem(
                leadingContent = {
                    Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
                headlineContent = { Text("已登录 · ${state.account}") },
                supportingContent = {
                    val syncedCount = state.cloudProviders.size
                    Text(
                        when {
                            state.needsUnlock -> "云端已保存 $syncedCount 个平台授权，等待此设备解锁"
                            state.cloudKeyId != null -> "已加密关联 $syncedCount 个平台授权"
                            else -> "尚未开启平台授权加密同步"
                        }
                    )
                },
                trailingContent = {
                    if (state.isLoading || state.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        MiuixSettingsTextButton(onClick = { vm.refresh(context) }) { Text("刷新") }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )

            ListItem(
                leadingContent = {
                    Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                headlineContent = { Text("已登录设备") },
                supportingContent = {
                    Text("共 ${state.deviceCount} 台设备登录了此 Mov. 账号，可随时撤销旧设备")
                },
                trailingContent = {
                    MiuixSettingsTextButton(onClick = onOpenDevicesDialog) {
                        Text("管理")
                    }
                },
                modifier = Modifier.settingsItemClickable(onClick = onOpenDevicesDialog),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }
    }
}

internal fun providerSyncBadge(
    state: MovAccountBindingUiState,
    provider: MovBoundProvider,
    loggedInLocally: Boolean
): String? {
    if (!state.isMovLoggedIn) return null
    val inCloud = state.cloudProviders.containsKey(provider)
    val enabled = state.providerSyncEnabled[provider] != false
    return when {
        loggedInLocally && inCloud && enabled -> "已登录 · 已加密同步"
        loggedInLocally -> "已登录 · 仅此设备"
        inCloud && state.needsUnlock -> "云端已同步 · 需解锁恢复"
        inCloud -> "云端已同步 · 可恢复"
        else -> null
    }
}

@Composable
internal fun MovAccountBindingSyncAndSecurityCards(
    vm: MovAccountBindingViewModel,
    showDevicesDialog: Boolean,
    onShowDevicesDialogChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycleCompat()
    if (!state.isMovLoggedIn) return

    var showSetupVaultDialog by remember { mutableStateOf(false) }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var showDeleteCloudDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        MiuixSettingsSectionIntro(
            title = "账号同步",
            description = "共用 Mov. 总恢复码在本机端到端加密后上传，换设备输一次总恢复码自动同步全部"
        )

        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            headlineContent = { Text("加密同步平台授权") },
            supportingContent = {
                Text(
                    when {
                        state.legacyKeyMismatch -> "云端检测到旧版独立凭据库，可输入旧凭据恢复码解锁，或清空后改用总恢复码"
                        !state.hasMasterRecoveryCode && !state.hasLocalRecoveryCode -> "平台登录态不支持未加密上传。请先在「云同步 → 加密与恢复」开启端到端加密并保存 64 位恢复码"
                        state.syncEnabled && state.hasLocalRecoveryCode && state.currentDeviceTrusted -> "已开启 · 与总恢复码共用端到端加密"
                        else -> "开启后将已登录平台加密保存到 Mov. 账号，换设备自动恢复"
                    }
                )
            },
            trailingContent = {
                MiuixSettingsSwitch(
                    checked = state.syncEnabled && state.hasLocalRecoveryCode && state.currentDeviceTrusted,
                    onCheckedChange = { checked ->
                        if (checked) {
                            if (state.legacyKeyMismatch) {
                                showRecoveryDialog = true
                            } else {
                                vm.enableWithMasterKey(context)
                            }
                        } else {
                            vm.toggleSyncEnabled(context, false)
                        }
                    }
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )

        if (state.hasLocalRecoveryCode && state.currentDeviceTrusted && state.syncEnabled) {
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
                    headlineContent = { Text("同步 ${provider.label}") },
                    supportingContent = {
                        Text(if (inCloud) "云端已保存加密授权" else "开启后随同步加密上传")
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
        }

        if (state.hasLocalRecoveryCode && state.currentDeviceTrusted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiuixSettingsButton(
                    enabled = !state.isSyncing,
                    onClick = { vm.syncNow(context) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("立即加密同步")
                }
                OutlinedButton(
                    enabled = !state.isSyncing && state.cloudProviders.isNotEmpty(),
                    onClick = { vm.restoreAll(context, overwrite = true) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("从云端恢复")
                }
            }
        } else if (state.legacyKeyMismatch) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiuixSettingsButton(
                    enabled = !state.isSyncing,
                    onClick = { showRecoveryDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("输入旧凭据恢复码")
                }
                OutlinedButton(
                    enabled = !state.isSyncing,
                    onClick = { showDeleteCloudDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("清空改用总恢复码")
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        MiuixSettingsSectionIntro(
            title = "安全",
            description = "管理已登录设备与云端平台授权"
        )

        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            headlineContent = { Text("管理已登录设备") },
            supportingContent = { Text("查看所有登录此 Mov. 账号的设备，或随时撤销旧设备") },
            modifier = Modifier.settingsItemClickable { onShowDevicesDialogChange(true) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )

        ListItem(
            leadingContent = {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            headlineContent = { Text("删除云端平台授权", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("清空云端加密凭据库，不会退出当前设备上的平台登录") },
            modifier = Modifier.settingsItemClickable { showDeleteCloudDialog = true },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }

    if (showSetupVaultDialog) {
        val generatedCode = remember { MovEnvelope.generate() }
        var confirmedSaved by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showSetupVaultDialog = false },
            title = { Text("开启平台授权加密同步") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("将生成一组专用于平台凭据的 64 位独立恢复码（与音乐库恢复码隔离）。请复制并妥善保存，服务器无法解密你的平台凭据。")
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
                        Text("复制凭据恢复码")
                    }
                    Row {
                        Checkbox(checked = confirmedSaved, onCheckedChange = { confirmedSaved = it })
                        TextButton(onClick = { confirmedSaved = !confirmedSaved }) { Text("我已妥善保存凭据恢复码") }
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
                    Text("开启并同步")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSetupVaultDialog = false }) { Text("取消") }
            }
        )
    }

    if (showRecoveryDialog) {
        val existingCode = remember(state.hasLocalRecoveryCode, state.account) { vm.localRecoveryCode(context) }
        var codeInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("凭据恢复码与加密") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (existingCode != null && state.currentDeviceTrusted) {
                        Text("这是你的独立平台凭据恢复码。其他设备登录同一 Mov. 账号后，可输入此码或由本设备确认完成解锁。")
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
                            Text("复制凭据恢复码")
                        }
                    } else {
                        Text("输入在其他设备上保存的 64 位独立凭据恢复码，或点击「原设备确认解锁」通过端到端加密授权此设备。")
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it },
                            label = { Text("64 位凭据恢复码") },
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
                    ) { Text("解锁并恢复") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showDevicesDialog) {
        LaunchedEffect(Unit) { vm.refresh(context) }
        AlertDialog(
            onDismissRequest = { onShowDevicesDialogChange(false) },
            title = { Text("已登录设备") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.devices.isEmpty()) {
                        Text("暂无设备记录")
                    } else {
                        state.devices.forEach { device ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = device.deviceName + if (device.isCurrent) "（当前设备）" else "",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = buildString {
                                        append(if (device.credTrusted) "已同步加密凭据" else "已登录 Mov. 账号")
                                        if (device.lastUsedAt > 0L) {
                                            append(" · 最近活跃 ")
                                            append(formatSyncTime(device.lastUsedAt))
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                device.pendingApproval?.let { pending ->
                                    Text(
                                        text = "请求解锁凭据库 · 验证码 ${pending.verifyCode}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (state.currentDeviceTrusted && state.hasLocalRecoveryCode && !device.isCurrent) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            MiuixSettingsButton(
                                                enabled = !state.isSyncing,
                                                onClick = { vm.approveDevice(context, device) }
                                            ) { Text("确认授权") }
                                            OutlinedButton(
                                                enabled = !state.isSyncing,
                                                onClick = { vm.rejectDevice(context, device) }
                                            ) { Text("拒绝") }
                                        }
                                    }
                                }
                                if (!device.isCurrent) {
                                    TextButton(
                                        enabled = !state.isSyncing,
                                        onClick = { vm.revokeDevice(context, device) }
                                    ) {
                                        Text("撤销该设备登录", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.refresh(context) }) { Text("刷新") }
            },
            dismissButton = {
                TextButton(onClick = { onShowDevicesDialogChange(false) }) { Text("关闭") }
            }
        )
    }

    if (showDeleteCloudDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteCloudDialog = false },
            title = { Text("删除云端平台授权") },
            text = { Text("确定删除保存在 Mov. 云端的所有加密平台凭据吗？其他设备将无法恢复，但当前设备本机的登录状态不会被清除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteAllCloudCredentials(context)
                        showDeleteCloudDialog = false
                    }
                ) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCloudDialog = false }) { Text("取消") }
            }
        )
    }
}
