package moe.ouom.neriplayer.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

private val GuideTouchTarget = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)

private enum class ListeningTip { Find, Return, Offline }

@Composable
internal fun MovListeningGuideCard(
    onDismiss: () -> Unit,
    onOpenExplore: (() -> Unit)?,
    onOpenLibrary: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        MovListeningGuide(onDismiss, onOpenExplore = onOpenExplore, onOpenLibrary = onOpenLibrary)
    }
}

// The replay is read-only: closing it never resets the startup flag or changes tabs.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MovGuideSettingsEntry() {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.mov_guide_name)
    ListItem(
        modifier = Modifier.settingsItemClickable { open = true },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null) },
        headlineContent = { Text(title) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
    if (open) {
        DensityScaledModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            MovListeningGuide(
                onDismiss = { open = false },
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MovListeningGuide(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExplore: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val tips = ListeningTip.entries
    val tip = tips[page]
    val title = when (tip) {
        ListeningTip.Find -> R.string.mov_guide_find_title
        ListeningTip.Return -> R.string.mov_guide_return_title
        ListeningTip.Offline -> R.string.mov_guide_offline_title
    }
    val body = when (tip) {
        ListeningTip.Find -> stringResource(
            R.string.mov_guide_find_body,
            stringResource(R.string.nav_explore), stringResource(R.string.explore_classical_aggregate)
        )
        ListeningTip.Return -> stringResource(
            R.string.mov_guide_return_body,
            stringResource(R.string.library_recent_played), stringResource(R.string.mov_recent_browsing)
        )
        ListeningTip.Offline -> stringResource(
            R.string.mov_guide_offline_body,
            stringResource(R.string.nav_library), stringResource(R.string.library_offline)
        )
    }
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.mov_guide_step, stringResource(R.string.mov_guide_name), page + 1, tips.size),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            HapticIconButton(onClick = onDismiss, modifier = GuideTouchTarget) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.mov_guide_close))
            }
        }
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            body,
            Modifier.padding(top = 6.dp, bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val action = when (tip) {
                ListeningTip.Find -> onOpenExplore
                ListeningTip.Offline -> onOpenLibrary
                ListeningTip.Return -> null
            }
            if (action != null) {
                val label = if (tip == ListeningTip.Find) R.string.mov_guide_explore else R.string.mov_guide_library
                HapticButton(
                    onClick = {
                        onDismiss()
                        action()
                    },
                    modifier = GuideTouchTarget
                ) { Text(stringResource(label)) }
            }
            if (page > 0) {
                HapticTextButton(
                    onClick = { page = (page - 1).coerceAtLeast(0) },
                    modifier = GuideTouchTarget
                ) { Text(stringResource(R.string.mov_guide_previous)) }
            }
            HapticTextButton(onClick = { if (page < tips.lastIndex) page++ else onDismiss() }, modifier = GuideTouchTarget) {
                Text(stringResource(if (page < tips.lastIndex) R.string.mov_guide_next else R.string.action_done))
            }
        }
    }
}
