package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentPrimary
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest

@Composable
internal fun MovRecordingArtwork(
    cover: String?,
    offlineMode: Boolean,
    source: MovRecordingSource = MovRecordingSource.UNKNOWN,
    shape: Shape = MovShapes.RowArtwork,
    fallback: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .size(40.dp)
            .testTag("mov-artwork")
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (cover.isNullOrBlank() && fallback != null) {
            Box(Modifier.testTag("search-collection-fallback")) { fallback() }
        } else if (cover.isNullOrBlank()) {
            Icon(
                Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).testTag("search-song-fallback"),
            )
        } else {
            val request = remember(context, cover, offlineMode) {
                fastScrollableImageRequest(context, cover, 128, offlineMode = offlineMode)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
internal fun MovRecordingLeadingColumn(
    cover: String?,
    offlineMode: Boolean,
    durationMs: Long = 0L,
    durationText: String? = null,
    indexText: String? = null,
    current: Boolean = false,
    showCover: Boolean = true,
    fallback: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val resolvedDuration = durationText ?: remember(durationMs) {
        durationMs.takeIf { it > 0L }?.let(::formatClassicalDuration)
    }
    val metaColor = if (current) nowPlayingAccentPrimary() else colors.onSurfaceVariant
    Column(
        modifier = Modifier.width(44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!indexText.isNullOrBlank()) {
            Text(
                text = indexText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                color = metaColor,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (showCover) {
            MovRecordingArtwork(
                cover = cover,
                offlineMode = offlineMode,
                fallback = fallback,
            )
        }
        if (!resolvedDuration.isNullOrBlank()) {
            Text(
                text = resolvedDuration,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = metaColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** The caller owns the row action and any independent trailing button. */
@Composable
internal fun RowScope.MovRecordingContent(
    title: String,
    subtitle: String,
    durationMs: Long = 0L,
    current: Boolean = false,
    downloaded: Boolean = false,
    titleLines: Int = Int.MAX_VALUE,
    subtitleLines: Int = 2,
) {
    val colors = MaterialTheme.colorScheme
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp, lineBreak = LineBreak.Heading),
            fontWeight = FontWeight.Medium,
            color = if (current) colors.primary else colors.onSurface,
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
                maxLines = subtitleLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (durationMs > 0L || downloaded) {
        Column(
            modifier = Modifier.padding(start = 8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (durationMs > 0L) {
                Text(
                    text = remember(durationMs) { formatClassicalDuration(durationMs) },
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = if (current) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (downloaded) {
                Icon(
                    Icons.Outlined.DownloadDone,
                    contentDescription = stringResource(R.string.cd_downloaded),
                    modifier = Modifier.size(16.dp),
                    tint = colors.primary,
                )
            }
        }
    }
}
