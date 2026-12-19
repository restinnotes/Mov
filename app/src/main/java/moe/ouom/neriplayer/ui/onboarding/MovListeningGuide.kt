package moe.ouom.neriplayer.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet
import moe.ouom.neriplayer.ui.haptic.HapticButton
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.component.settingsItemClickable

@Composable
internal fun MovGuideHomeEntry(
    offered: Boolean,
    onDismiss: () -> Unit,
    onOpenExplore: (() -> Unit)?,
    onOpenLibrary: () -> Unit
) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (offered) {
        HapticTextButton(onClick = { open = true }) { Text(stringResource(R.string.mov_guide_name)) }
    }
    if (open) {
        MovListeningGuide(
            onDismiss = {
                open = false
                onDismiss()
            },
            onOpenExplore = onOpenExplore,
            onOpenLibrary = onOpenLibrary
        )
    }
}

@Composable
internal fun MovGuideSettingsEntry(
    onOpenExplore: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.settingsItemClickable { open = true },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.mov_guide_name)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    if (open) {
        MovListeningGuide(
            onDismiss = { open = false },
            onOpenExplore = onOpenExplore,
            onOpenLibrary = onOpenLibrary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MovListeningGuide(
    onDismiss: () -> Unit,
    onOpenExplore: (() -> Unit)?,
    onOpenLibrary: (() -> Unit)?
) {
    DensityScaledModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.mov_guide_name),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge
                )
                HapticIconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.mov_guide_close))
                }
            }
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ListeningGuideStep(
                    title = stringResource(R.string.mov_guide_find_title),
                    detail = stringResource(
                        R.string.mov_guide_find_body,
                        stringResource(R.string.nav_explore),
                        stringResource(R.string.explore_classical_aggregate)
                    )
                )
                ListeningGuideStep(
                    title = stringResource(R.string.mov_guide_listen_title),
                    detail = stringResource(
                        R.string.mov_guide_listen_body,
                        stringResource(R.string.classical_page_queue),
                        stringResource(R.string.classical_page_source)
                    )
                )
                ListeningGuideStep(
                    title = stringResource(R.string.mov_guide_save_title),
                    detail = stringResource(
                        R.string.mov_guide_save_body,
                        stringResource(R.string.favorite_my_music),
                        stringResource(R.string.classical_collect_to),
                        stringResource(R.string.classical_create_collection)
                    )
                )
            }
            if (onOpenExplore != null || onOpenLibrary != null) {
                FlowRow(
                    modifier = Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onOpenExplore != null) {
                        HapticButton(onClick = { onDismiss(); onOpenExplore() }) {
                            Text(stringResource(R.string.mov_guide_explore))
                        }
                    }
                    if (onOpenLibrary != null) {
                        HapticTextButton(onClick = { onDismiss(); onOpenLibrary() }) {
                            Text(stringResource(R.string.mov_guide_library))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningGuideStep(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
