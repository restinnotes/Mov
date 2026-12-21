package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.haptic.HapticButton
import moe.ouom.neriplayer.ui.haptic.HapticFilledIconButton

/** Same control order, sizes and playback mode behavior on all classical collection pages. */
@Composable
internal fun ClassicalPlaylistPlaybackActions(
    hasSongs: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    onPlay: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            HapticButton(
                onClick = onPlay,
                enabled = hasSongs,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.player_play_all))
            }
        }
        HapticFilledIconButton(
            onClick = onToggleShuffle,
            enabled = hasSongs,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (shuffleEnabled) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (shuffleEnabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ),
        ) {
            Icon(Icons.Outlined.Shuffle, stringResource(
                if (shuffleEnabled) R.string.playlist_mode_shuffle else R.string.playlist_mode_order
            ))
        }
        val repeatActive = repeatMode != Player.REPEAT_MODE_OFF
        HapticFilledIconButton(
            onClick = onCycleRepeatMode,
            enabled = hasSongs,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (repeatActive) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (repeatActive) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ),
        ) {
            Icon(
                if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Outlined.Repeat,
                stringResource(playlistRepeatModeLabelRes(repeatMode)),
            )
        }
    }
}
