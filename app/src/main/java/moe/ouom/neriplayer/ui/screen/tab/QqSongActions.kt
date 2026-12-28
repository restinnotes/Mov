package moe.ouom.neriplayer.ui.screen.tab

import android.content.Intent
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.util.media.buildRemoteSongShareUrl

@Composable
internal fun QqSongActions(
    song: SongItem,
    onDownload: (() -> Unit)? = null,
    dismiss: () -> Unit
) {
    val context = LocalContext.current
    val url = buildRemoteSongShareUrl(song, emptyList())
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_share)) },
        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
        enabled = url != null,
        onClick = {
            dismiss()
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, context.getString(R.string.nowplaying_share_song, song.name, song.artist, url))
            }
            context.startActivity(Intent.createChooser(send, null))
        }
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.download_to_local)) },
        leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null) },
        onClick = {
            dismiss()
            if (onDownload != null) {
                onDownload()
            } else {
                GlobalDownloadManager.startDownload(context, song)
                Toast.makeText(
                    context,
                    context.getString(R.string.download_starting, song.displayName()),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    )
}
