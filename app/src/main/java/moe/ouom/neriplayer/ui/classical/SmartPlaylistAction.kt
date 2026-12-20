package moe.ouom.neriplayer.ui.classical

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.playlists.loadSmartPlaylistRules
import moe.ouom.neriplayer.core.classical.playlists.saveToMov
import moe.ouom.neriplayer.ui.haptic.HapticIconButton

@Composable
internal fun SmartPlaylistAction(offline: Boolean) {
    if (!ClassicalCatalog.enabled) return
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    HapticIconButton(onClick = { open = true }, modifier = Modifier.testTag("classical-smart-playlist")) {
        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, stringResource(R.string.smart_pl_title))
    }
    if (!open) return
    val catalogConfigured by produceState(false, offline) {
        if (!offline) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ClassicalCatalog.baseUrl(context.applicationContext).isNotBlank()
        }
    }
    SmartPlaylistPicker(
        offline = offline,
        catalogConfigured = catalogConfigured,
        titleOf = { it.customName?.takeIf(String::isNotBlank) ?: it.name },
        load = { online -> loadSmartPlaylistRules(context.applicationContext, offline, online) },
        save = { name, preview -> saveToMov(context, name, preview) },
        onDismiss = { open = false },
        onSaved = { name ->
            open = false
            Toast.makeText(context, context.getString(R.string.smart_pl_saved, name), Toast.LENGTH_SHORT).show()
        }
    )
}
