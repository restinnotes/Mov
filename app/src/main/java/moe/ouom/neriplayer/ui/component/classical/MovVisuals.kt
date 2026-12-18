package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun MovPageTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun MovSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MovSectionTitle(title, Modifier.weight(1f))
        actions()
    }
}

@Composable
internal fun MovSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun MovItemTitle(title: String, maxLines: Int, modifier: Modifier = Modifier) {
    Text(title, modifier = modifier, style = MaterialTheme.typography.titleSmall,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Missing, failed or uncached artwork leaves a neutral surface, not a decorative music note. */
@Composable
internal fun MovSquareCover(coverUrl: String?, offlineMode: Boolean, modifier: Modifier, sizePx: Int = 384) {
    val context = LocalContext.current
    Box(modifier.testTag("mov-artwork").clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (!coverUrl.isNullOrBlank()) {
            val request = remember(context, coverUrl, sizePx, offlineMode) {
                fastScrollableImageRequest(context, coverUrl, sizePx = sizePx, offlineMode = offlineMode)
            }
            AsyncImage(request, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize())
        }
    }
}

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
