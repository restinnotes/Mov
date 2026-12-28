package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.haptic.HapticIconButton

@Composable
internal fun BiliCollectionOverflow(
    canSave: Boolean,
    isSaved: Boolean,
    canCopy: Boolean,
    hasMore: Boolean,
    onSaveToggle: () -> Unit,
    onCopy: () -> Unit,
    onRefresh: () -> Unit,
    openExternalLabel: String? = null,
    onOpenExternal: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        HapticIconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (canSave) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (isSaved) R.string.mov_bili_unsave_collection
                            else R.string.mov_bili_save_collection))
                    },
                    onClick = {
                        expanded = false
                        onSaveToggle()
                    }
                )
            }
            if (onOpenExternal != null && !openExternalLabel.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text(openExternalLabel) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        expanded = false
                        onOpenExternal()
                    }
                )
            }
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (hasMore) R.string.mov_bili_copy_loaded_playlist
                        else R.string.mov_bili_copy_playlist))
                },
                enabled = canCopy,
                onClick = {
                    expanded = false
                    onCopy()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_refresh)) },
                onClick = {
                    expanded = false
                    onRefresh()
                }
            )
        }
    }
}
