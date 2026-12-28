package moe.ouom.neriplayer.ui.screen.tab

import android.text.format.DateUtils
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.sync.webdav.MovPlayback
import moe.ouom.neriplayer.data.sync.webdav.RemotePlayback

@Composable
internal fun PlaybackHandoffCard(item: RemotePlayback) {
    val owner = LocalLifecycleOwner.current
    val estimate by produceState(item.estimate(), item, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var seconds = 0
            var wasLive = false
            do {
                value = item.estimate()
                if (!value.live) {
                    // An older first sample can expire during the normal 15 s read throttle.
                    if (wasLive && seconds % 60 != 0) MovPlayback.refresh(force = seconds < 15)
                    break
                }
                wasLive = true
                delay(1000)
                if (++seconds % 60 == 0) MovPlayback.refresh()
            } while (true)
        }
    }
    val device = stringResource(if (item.desktop) R.string.handoff_desktop else R.string.handoff_mobile)
    Surface(
        onClick = { MovPlayback.takeOver(item) },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Filled.PlayArrow, null) },
            headlineContent = { Text(item.song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(stringResource(
                    if (estimate.live) R.string.handoff_live else R.string.handoff_last,
                    device, DateUtils.formatElapsedTime(estimate.positionMs / 1000)
                ))
            }
        )
    }
}
