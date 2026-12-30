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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.R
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
                Text(
                    stringResource(if (copied) R.string.mov_common_copied else R.string.mov_common_copy),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
internal fun RecoveryConfirmation(code: String, saved: Boolean, confirm: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.mov_recovery_confirm_warn),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        RecoveryText(code)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(saved, confirm)
            TextButton(onClick = { confirm(!saved) }) { Text(stringResource(R.string.mov_recovery_confirm_check)) }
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
        headlineContent = { Text(stringResource(R.string.mov_handoff_title)) },
        supportingContent = { Text(stringResource(R.string.mov_handoff_desc)) },
        trailingContent = { Switch(state.handoff, vm::toggleHandoff) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    if (showEncryption) {
        MovEncryptionSetting(vm, state)
    }
}

internal fun movEncryptionStatusTagRes(state: WebDavSyncUiState): Int = when {
    state.requiresRecovery -> R.string.mov_e2ee_tag_locked
    state.authMode == "e2ee-v2" -> R.string.mov_e2ee_tag_on
    state.hasRecovery -> R.string.mov_e2ee_tag_v1
    else -> R.string.mov_e2ee_tag_off
}

internal fun movEncryptionActionLabelRes(state: WebDavSyncUiState): Int = when {
    state.requiresRecovery -> R.string.mov_e2ee_action_unlock
    state.authMode == "e2ee-v2" -> R.string.mov_e2ee_action_backup_code
    state.hasRecovery -> R.string.mov_e2ee_action_bind
    else -> R.string.mov_e2ee_action_enable
}

@Composable
internal fun MovEncryptionSetting(
    vm: WebDavSyncViewModel,
    state: WebDavSyncUiState,
    externalOpen: Boolean? = null,
    onExternalOpenChange: ((Boolean) -> Unit)? = null
) {
    var internalOpen by remember { mutableStateOf(false) }
    val open = externalOpen ?: internalOpen
    val setOpen: (Boolean) -> Unit = { value ->
        if (onExternalOpenChange != null) onExternalOpenChange(value) else internalOpen = value
    }
    val isPasswordE2ee = state.authMode == "e2ee-v2"
    ListItem(
        headlineContent = { Text(stringResource(R.string.mov_e2ee_title)) },
        supportingContent = { Text(stringResource(when {
            state.requiresRecovery -> R.string.mov_e2ee_desc_requires_recovery
            isPasswordE2ee && state.locked -> R.string.mov_e2ee_desc_v2_pending
            isPasswordE2ee -> R.string.mov_e2ee_desc_v2_active
            state.hasRecovery && state.locked -> R.string.mov_e2ee_desc_v1_pending
            state.hasRecovery -> R.string.mov_e2ee_desc_v1_active
            else -> R.string.mov_e2ee_desc_off
        })) },
        trailingContent = {
            TextButton(
                onClick = { setOpen(true) },
                enabled = !state.isSyncing && !state.isValidating
            ) {
                Text(stringResource(movEncryptionActionLabelRes(state)))
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    MovEncryptionDialog(vm = vm, state = state, open = open, onDismiss = { setOpen(false) })
}

@Composable
internal fun MovEncryptionDialog(
    vm: WebDavSyncViewModel,
    state: WebDavSyncUiState,
    open: Boolean,
    onDismiss: () -> Unit
) {
    if (!open) return
    val context = LocalContext.current
    val isPasswordE2ee = state.authMode == "e2ee-v2"
    val existingCode = remember(state.hasRecovery) { vm.recoveryCode() }
    var upgradePassword by remember { mutableStateOf("") }
    var upgradeError by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val showRestore = state.requiresRecovery
    val showUpgrade = !showRestore && !isPasswordE2ee
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(when {
                showRestore -> R.string.mov_e2ee_dialog_restore
                isPasswordE2ee -> R.string.mov_e2ee_dialog_v2
                state.hasRecovery -> R.string.mov_e2ee_dialog_bind
                else -> R.string.mov_e2ee_dialog_enable
            }))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showRestore) {
                    Text(stringResource(R.string.mov_e2ee_restore_hint))
                    OutlinedTextField(input, { input = it; error = false }, label = { Text(stringResource(R.string.mov_e2ee_recovery_label)) },
                        visualTransformation = PasswordVisualTransformation(), isError = error)
                    if (error) Text(stringResource(R.string.mov_e2ee_recovery_mismatch), color = MaterialTheme.colorScheme.error)
                } else if (isPasswordE2ee) {
                    Text(stringResource(R.string.mov_e2ee_v2_info))
                    if (existingCode != null) {
                        Text(stringResource(R.string.mov_e2ee_backup_code_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        RecoveryText(existingCode)
                    }
                } else if (showUpgrade) {
                    Text(
                        stringResource(
                            if (state.hasRecovery) R.string.mov_e2ee_bind_hint else R.string.mov_e2ee_enable_hint
                        )
                    )
                    OutlinedTextField(
                        value = upgradePassword,
                        onValueChange = { upgradePassword = it; upgradeError = null },
                        label = { Text(stringResource(R.string.mov_e2ee_current_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = upgradeError != null
                    )
                    upgradeError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (existingCode != null) {
                        Text(stringResource(R.string.mov_e2ee_current_backup_code), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        RecoveryText(existingCode)
                    }
                }
            }
        },
        confirmButton = {
            if (showRestore) {
                TextButton(enabled = input.isNotBlank() && !state.isSyncing, onClick = {
                    if (vm.setRecovery(context, input)) onDismiss() else error = true
                }) { Text(stringResource(R.string.mov_e2ee_unlock_and_sync)) }
            } else if (showUpgrade) {
                TextButton(enabled = upgradePassword.length >= 8 && !state.isValidating, onClick = {
                    vm.upgradeToPasswordE2ee(context, upgradePassword) { ok, err ->
                        if (ok) onDismiss() else upgradeError = err
                    }
                }) { Text(stringResource(if (state.hasRecovery) R.string.mov_e2ee_bind_and_sync else R.string.mov_e2ee_enable_and_sync)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.mov_common_close)) } }
    )
}
