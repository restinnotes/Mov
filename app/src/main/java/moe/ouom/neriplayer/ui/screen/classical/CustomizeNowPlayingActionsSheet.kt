package moe.ouom.neriplayer.ui.screen.classical

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.settings.MAX_NOW_PLAYING_QUICK_ACTIONS
import moe.ouom.neriplayer.data.settings.NowPlayingQuickAction
import moe.ouom.neriplayer.data.settings.NowPlayingQuickActionSlotKind
import moe.ouom.neriplayer.data.settings.resolveNowPlayingQuickActionSlotKind
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetScrollGuard
import moe.ouom.neriplayer.ui.haptic.HapticOutlinedButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.theme.MovShapes

internal fun NowPlayingQuickAction.labelRes(): Int = when (this) {
    NowPlayingQuickAction.FAVORITE -> R.string.mov_player_action_favorite
    NowPlayingQuickAction.SOUND -> R.string.mov_player_action_sound
    NowPlayingQuickAction.NORMALIZE -> R.string.mov_player_action_normalize
    NowPlayingQuickAction.DOWNLOAD -> R.string.mov_player_action_download
    NowPlayingQuickAction.SLEEP_TIMER -> R.string.mov_player_action_sleep_timer
    NowPlayingQuickAction.PLAYBACK_MODE -> R.string.mov_player_action_playback_mode
    NowPlayingQuickAction.SHARE -> R.string.mov_player_action_share
    NowPlayingQuickAction.OPEN_SOURCE -> R.string.mov_player_action_open_source
    NowPlayingQuickAction.QUALITY -> R.string.mov_player_action_quality
    NowPlayingQuickAction.PLAYLIST -> R.string.mov_player_action_playlist
}

internal fun NowPlayingQuickAction.previewIcon(): ImageVector = when (this) {
    NowPlayingQuickAction.FAVORITE -> Icons.Outlined.FavoriteBorder
    NowPlayingQuickAction.SOUND -> Icons.Outlined.Tune
    NowPlayingQuickAction.NORMALIZE -> Icons.Outlined.GraphicEq
    NowPlayingQuickAction.DOWNLOAD -> Icons.Outlined.Download
    NowPlayingQuickAction.SLEEP_TIMER -> Icons.Outlined.Timer
    NowPlayingQuickAction.PLAYBACK_MODE -> Icons.Outlined.Repeat
    NowPlayingQuickAction.SHARE -> Icons.Outlined.Share
    NowPlayingQuickAction.OPEN_SOURCE -> Icons.AutoMirrored.Outlined.OpenInNew
    NowPlayingQuickAction.QUALITY -> Icons.Outlined.MusicNote
    NowPlayingQuickAction.PLAYLIST -> Icons.AutoMirrored.Outlined.PlaylistAdd
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomizeNowPlayingActionsSheet(
    selectedActions: List<NowPlayingQuickAction>,
    onUpdateActions: (List<NowPlayingQuickAction>) -> Unit,
    onDismiss: () -> Unit
) {
    val scrollState = rememberScrollState()
    val full = selectedActions.size >= MAX_NOW_PLAYING_QUICK_ACTIONS

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bottomSheetScrollGuard { scrollState.value == 0 }
            .verticalScroll(scrollState)
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .windowInsetsPadding(WindowInsets.navigationBars),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.mov_player_customize_actions_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(
                    R.string.mov_player_customize_actions_count,
                    selectedActions.size,
                    MAX_NOW_PLAYING_QUICK_ACTIONS
                ),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            text = stringResource(R.string.mov_player_customize_actions_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.mov_player_customize_actions_rule),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )

        // Quick presets
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedActions.isEmpty(),
                onClick = { onUpdateActions(NowPlayingQuickAction.MINIMAL_ACTIONS) },
                label = { Text(stringResource(R.string.mov_player_customize_preset_minimal)) },
                shape = MovShapes.Pill
            )
            FilterChip(
                selected = selectedActions == NowPlayingQuickAction.HEART_ONLY_ACTIONS,
                onClick = { onUpdateActions(NowPlayingQuickAction.HEART_ONLY_ACTIONS) },
                label = { Text(stringResource(R.string.mov_player_customize_preset_heart_only)) },
                shape = MovShapes.Pill
            )
            FilterChip(
                selected = selectedActions == NowPlayingQuickAction.DEFAULT_ACTIONS,
                onClick = { onUpdateActions(NowPlayingQuickAction.DEFAULT_ACTIONS) },
                label = { Text(stringResource(R.string.mov_player_customize_preset_default)) },
                shape = MovShapes.Pill
            )
        }

        // Candidate action chips
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            )
        ) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NowPlayingQuickAction.entries.forEach { action ->
                    val isSelected = action in selectedActions
                    FilterChip(
                        selected = isSelected,
                        enabled = isSelected || !full,
                        onClick = {
                            val next = if (isSelected) {
                                selectedActions.filterNot { it == action }
                            } else if (selectedActions.size < MAX_NOW_PLAYING_QUICK_ACTIONS) {
                                selectedActions + action
                            } else {
                                selectedActions
                            }
                            onUpdateActions(next)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = action.previewIcon(),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(action.labelRes())) },
                        shape = MovShapes.Pill
                    )
                }
            }
        }

        // Reorder selected items
        if (selectedActions.size > 1) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    selectedActions.forEachIndexed { index, action ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = action.previewIcon(),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(action.labelRes()),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                val slotLabelRes = when (
                                    resolveNowPlayingQuickActionSlotKind(
                                        index = index,
                                        totalCount = selectedActions.size
                                    )
                                ) {
                                    NowPlayingQuickActionSlotKind.TITLE_RIGHT ->
                                        R.string.mov_player_slot_title_right
                                    NowPlayingQuickActionSlotKind.BOTTOM_LEFT ->
                                        R.string.mov_player_slot_bottom_left
                                    NowPlayingQuickActionSlotKind.BOTTOM_RIGHT ->
                                        R.string.mov_player_slot_bottom_right
                                    NowPlayingQuickActionSlotKind.MIDDLE_ROW ->
                                        R.string.mov_player_slot_middle_row
                                }
                                Surface(
                                    shape = MovShapes.Pill,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = stringResource(slotLabelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val mutable = selectedActions.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index - 1, item)
                                            onUpdateActions(mutable)
                                        }
                                    },
                                    enabled = index > 0
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowUpward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (index < selectedActions.lastIndex) {
                                            val mutable = selectedActions.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index + 1, item)
                                            onUpdateActions(mutable)
                                        }
                                    },
                                    enabled = index < selectedActions.lastIndex
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowDownward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onUpdateActions(selectedActions.filterNot { it == action })
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HapticOutlinedButton(
                onClick = { onUpdateActions(NowPlayingQuickAction.DEFAULT_ACTIONS) }
            ) {
                Text(stringResource(R.string.mov_player_customize_reset))
            }
            HapticTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}
