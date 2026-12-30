package moe.ouom.neriplayer.core.classical.catalog

import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R

@Composable
internal fun CatalogNetworkSetting() {
    if (!ClassicalCatalog.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(ClassicalCatalog.baseUrl(context)) }
    var draft by remember { mutableStateOf<String?>(null) }
    var invalid by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.mov_catalog_title)) },
        supportingContent = { Text(status ?: if (current.isBlank()) stringResource(R.string.mov_catalog_builtin_offline) else current) },
        modifier =
            Modifier.clickable {
                draft = current
                invalid = false
            },
    )
    if (draft != null)
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text(stringResource(R.string.mov_catalog_title)) },
            text = {
                OutlinedTextField(
                    value = draft.orEmpty(),
                    onValueChange = {
                        draft = it
                        invalid = false
                    },
                    label = { Text(stringResource(R.string.mov_catalog_url_label)) },
                    singleLine = true,
                    isError = invalid,
                    supportingText = {
                        Text(stringResource(if (invalid) R.string.mov_catalog_url_invalid else R.string.mov_catalog_url_hint))
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = draft.orEmpty()
                        if (ClassicalCatalog.configureBaseUrl(context, text)) {
                            current = ClassicalCatalog.baseUrl(context)
                            draft = null
                            status = null
                            if (current.isNotEmpty()) {
                                val target = current
                                scope.launch {
                                    val ok = ClassicalCatalog.refreshDirectory(context)
                                    if (target == current)
                                        status = context.getString(if (ok) R.string.mov_catalog_ready else R.string.mov_catalog_offline_fallback)
                                }
                            }
                        } else invalid = true
                    }
                ) {
                    Text(stringResource(R.string.mov_common_save))
                }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text(stringResource(R.string.mov_common_cancel)) } },
        )
}
