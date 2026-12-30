package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton

@Composable
internal fun NowPlayingQueueHeader(
    summary: String,
    classical: Boolean,
    queueSize: Int,
    hasCurrentItem: Boolean,
    allowQueueReorder: Boolean,
    onLocateCurrent: () -> Unit,
    onEnterSelection: () -> Unit,
    onRequestClear: () -> Unit,
    onRestore: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.playlist_queue),
                style = if (classical) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                    else MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary,
                style = if (classical) MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp)
                    else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        NowPlayingQueueAction(
            icon = Icons.Outlined.MyLocation,
            label = stringResource(R.string.nowplaying_queue_locate_current),
            enabled = queueSize > 0 && hasCurrentItem,
            onClick = onLocateCurrent
        )
        if (classical) {
            var showMenu by remember(queueSize > 0) { mutableStateOf(false) }
            val selectionLabel = stringResource(
                if (allowQueueReorder) R.string.nowplaying_queue_select_reorder
                else R.string.action_enter_multi_select
            )
            Box {
                NowPlayingQueueAction(
                    icon = Icons.Filled.MoreVert,
                    label = stringResource(R.string.action_more),
                    enabled = queueSize > 0,
                    onClick = { showMenu = true }
                )
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(selectionLabel) },
                        leadingIcon = { Icon(Icons.Outlined.Checklist, null) },
                        onClick = {
                            showMenu = false
                            onEnterSelection()
                        }
                    )
                    if (onRestore != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.queue_restore_previous)) },
                        onClick = { showMenu = false; onRestore() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.nowplaying_queue_clear),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            showMenu = false
                            onRequestClear()
                        }
                    )
                }
            }
        } else {
            NowPlayingQueueAction(
                icon = Icons.Outlined.Checklist,
                label = stringResource(
                    if (allowQueueReorder) R.string.nowplaying_queue_select_reorder
                    else R.string.action_enter_multi_select
                ),
                enabled = queueSize > 0,
                onClick = onEnterSelection
            )
            NowPlayingQueueAction(
                icon = Icons.Outlined.DeleteOutline,
                label = stringResource(R.string.nowplaying_queue_clear),
                enabled = queueSize > 0,
                tint = MaterialTheme.colorScheme.error,
                onClick = onRequestClear
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingQueueAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        HapticIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) tint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
internal fun NowPlayingQueueClearDialog(
    canClear: Boolean,
    sharedQueue: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    DensityScaledAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nowplaying_queue_clear_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nowplaying_queue_clear_message))
                if (sharedQueue) Text(stringResource(R.string.nowplaying_queue_clear_shared))
            }
        },
        dismissButton = {
            HapticTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            HapticTextButton(onClick = onConfirm, enabled = canClear) {
                Text(
                    stringResource(R.string.nowplaying_queue_clear_confirm),
                    color = if (canClear) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
            }
        }
    )
}
