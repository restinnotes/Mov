package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.MovRecordingSource

internal fun movSourceMarkTint(source: MovRecordingSource, fallback: Color): Color = when (source) {
    MovRecordingSource.BILIBILI, MovRecordingSource.YOUTUBE, MovRecordingSource.QQ -> Color.Unspecified
    MovRecordingSource.NETEASE -> Color(0xFFD43C33)
    MovRecordingSource.LOCAL, MovRecordingSource.UNKNOWN -> fallback
}

@Composable
internal fun MovSourceMark(
    source: MovRecordingSource,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (source == MovRecordingSource.LOCAL) {
        Icon(
            Icons.Outlined.FolderOpen,
            stringResource(R.string.local_files),
            modifier = modifier.size(size),
            tint = tint
        )
        return
    }
    val iconAndLabel = when (source) {
        MovRecordingSource.BILIBILI -> R.drawable.ic_bilibili to R.string.cd_bilibili
        MovRecordingSource.YOUTUBE -> R.drawable.ic_youtube to R.string.common_youtube
        MovRecordingSource.QQ -> R.drawable.ic_qq_music to R.string.qq_source
        MovRecordingSource.NETEASE -> R.drawable.ic_netease_cloud_music to R.string.cd_netease
        else -> null
    }
    iconAndLabel?.let { (icon, label) ->
        Icon(painterResource(icon), stringResource(label), modifier = modifier.size(size), tint = tint)
    }
}

@Composable
internal fun MovCoverSourceBadge(
    source: MovRecordingSource,
    modifier: Modifier = Modifier
) {
    if (source == MovRecordingSource.UNKNOWN) return
    Box(
        modifier = modifier
            .padding(3.dp)
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(Color.Black.copy(alpha = 0.62f)),
        contentAlignment = Alignment.Center
    ) {
        MovSourceMark(
            source = source,
            size = 12.dp,
            tint = Color.White.copy(alpha = 0.94f)
        )
    }
}
