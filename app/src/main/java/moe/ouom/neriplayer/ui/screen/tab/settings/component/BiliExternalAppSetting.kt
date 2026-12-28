package moe.ouom.neriplayer.ui.screen.tab.settings.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.settings.AutoSettingsSchema
import moe.ouom.neriplayer.data.settings.BiliExternalAppPreference
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsChoiceRow
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.displayNameRes

@Composable
internal fun BiliExternalAppSetting(
    repository: SettingsRepository,
    highlightTargetId: String? = null,
    highlightPulse: Int = 0,
    onHighlightFinished: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected by repository.biliExternalAppFlow.collectAsState(
        initial = BiliExternalAppPreference.BILIBILI
    )
    var showDialog by remember { mutableStateOf(false) }

    AutoSettingSpecListItem(
        setting = AutoSettingsSchema.general.biliExternalApp,
        supportingContent = { Text(stringResource(selected.displayNameRes())) },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        highlightTargetId = highlightTargetId,
        highlightPulse = highlightPulse,
        onHighlightFinished = onHighlightFinished,
        onClick = { showDialog = true }
    )

    if (!showDialog) return

    val installedByOption = remember(context, showDialog) {
        mapOf(
            BiliExternalAppPreference.BILIBILI to
                BiliExternalNavigator.isInstalled(context, BiliExternalAppPreference.BILIBILI),
            BiliExternalAppPreference.PILIPLUS to
                BiliExternalNavigator.isInstalled(context, BiliExternalAppPreference.PILIPLUS)
        )
    }

    MiuixSettingsDialog(
        onDismissRequest = { showDialog = false },
        title = { Text(stringResource(R.string.settings_bili_external_app)) },
        text = {
            Column {
                BiliExternalAppPreference.entries.forEach { option ->
                    MiuixSettingsChoiceRow(
                        title = stringResource(option.displayNameRes()),
                        subtitle = biliExternalAppOptionDescription(
                            option = option,
                            installed = installedByOption[option]
                        ),
                        selected = option == selected,
                        onClick = {
                            scope.launch { repository.setBiliExternalApp(option) }
                            showDialog = false
                        }
                    )
                }
            }
        },
        confirmButton = {
            MiuixSettingsTextButton(
                onClick = { showDialog = false },
                text = { Text(stringResource(R.string.action_close)) }
            )
        }
    )
}

@Composable
private fun biliExternalAppOptionDescription(
    option: BiliExternalAppPreference,
    installed: Boolean?
): String {
    val baseDesc = stringResource(
        when (option) {
            BiliExternalAppPreference.BILIBILI -> R.string.settings_bili_external_app_bilibili_desc
            BiliExternalAppPreference.PILIPLUS -> R.string.settings_bili_external_app_piliplus_desc
            BiliExternalAppPreference.BROWSER -> R.string.settings_bili_external_app_browser_desc
        }
    )
    if (installed == null) return baseDesc
    val status = stringResource(
        if (installed) {
            R.string.settings_bili_external_app_installed
        } else {
            R.string.settings_bili_external_app_not_installed
        }
    )
    return "$status · $baseDesc"
}
