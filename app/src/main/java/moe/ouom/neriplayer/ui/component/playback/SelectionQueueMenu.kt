package moe.ouom.neriplayer.ui.component.playback

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.haptic.HapticIconButton

@Composable
internal fun SelectionQueueMenu(
    songs: List<SongItem>,
    playList: (List<SongItem>) -> Unit,
    onDone: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        HapticIconButton(onClick = { open = true }, enabled = songs.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, stringResource(R.string.playlist_queue))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.player_play_all)) }, onClick = {
                open = false
                playList(songs)
                onDone()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.local_playlist_play_next)) }, onClick = {
                open = false
                if (!PlayerManager.hasItems()) playList(songs) else PlayerManager.enqueueSelection(songs, atEnd = false)
                onDone()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.search_result_add_to_current_queue)) }, onClick = {
                open = false
                if (!PlayerManager.hasItems()) playList(songs) else PlayerManager.enqueueSelection(songs, atEnd = true)
                onDone()
            })
        }
    }
}
