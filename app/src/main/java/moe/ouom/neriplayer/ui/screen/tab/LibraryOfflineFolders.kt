package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R

/** View destinations, not extra playlists or copies of the tracks. */
enum class LibraryOfflineFolder(val titleRes: Int, val hintRes: Int) {
    MY_FILES(R.string.library_my_files, R.string.library_my_files_hint),
    DOWNLOADS(R.string.local_files_downloaded, R.string.library_downloads_hint)
}

@Composable
internal fun LibraryOfflineFolders(onOpen: (LibraryOfflineFolder) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        LibraryOfflineFolder.entries.forEach { folder ->
            ListItem(
                headlineContent = { Text(stringResource(folder.titleRes)) },
                supportingContent = { Text(stringResource(folder.hintRes)) },
                leadingContent = {
                    Icon(
                        if (folder == LibraryOfflineFolder.MY_FILES) Icons.Outlined.Folder else Icons.Outlined.Download,
                        contentDescription = null
                    )
                },
                modifier = Modifier.clickable { onOpen(folder) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }
    }
}
