package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.MovRecordingSource

@Composable
internal fun MovSourceMark(source: MovRecordingSource) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    if (source == MovRecordingSource.LOCAL) {
        Icon(Icons.Outlined.FolderOpen, stringResource(R.string.local_files),
            modifier = Modifier.size(15.dp), tint = tint)
        return
    }
    val iconAndLabel = when (source) {
        MovRecordingSource.BILIBILI -> R.drawable.ic_bilibili to R.string.cd_bilibili
        MovRecordingSource.YOUTUBE -> R.drawable.ic_youtube to R.string.common_youtube
        MovRecordingSource.NETEASE -> R.drawable.ic_netease_cloud_music to R.string.cd_netease
        else -> null
    }
    iconAndLabel?.let { (icon, label) ->
        Icon(painterResource(icon), stringResource(label), modifier = Modifier.size(15.dp), tint = tint)
    }
}
