package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest

private val StatsPeriodOptions = listOf(
    PlaybackStatsPeriod.DAY,
    PlaybackStatsPeriod.WEEK,
    PlaybackStatsPeriod.MONTH,
    PlaybackStatsPeriod.YEAR,
    PlaybackStatsPeriod.ALL
)

@Composable
internal fun StatsPeriodSelector(
    selectedPeriod: PlaybackStatsPeriod,
    onPeriodSelected: (PlaybackStatsPeriod) -> Unit,
    playbackLabels: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatsPeriodOptions.forEach { period ->
            FilterChip(
                modifier = if (playbackLabels) Modifier.testTag("stats-period-${period.name}") else Modifier,
                selected = selectedPeriod == period,
                onClick = { onPeriodSelected(period) },
                label = { Text(stringResource(if (playbackLabels) period.playbackLabelResId() else period.labelResId())) }
            )
        }
    }
}

@Composable
internal fun StatsEmptyContent(message: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Filled.BarChart,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun StatsOverviewCard(
    totalPlayCount: Long,
    totalListenMs: Long,
    trackCount: Int
) {
    val shape = RoundedCornerShape(16.dp)
    val baseColor = MaterialTheme.colorScheme.secondaryContainer
    AdvancedGlassSurface(
        role = AdvancedGlassRole.SemanticCard,
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        fallbackColor = baseColor.copy(alpha = 0.25f),
        tintColor = baseColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StatMetric(
                icon = Icons.Outlined.Headphones,
                value = totalPlayCount.toString(),
                label = stringResource(R.string.stats_total_plays)
            )
            StatMetric(
                icon = Icons.Outlined.AccessTime,
                value = statsListenDuration(totalListenMs),
                valueModifier = Modifier.testTag("stats-listening-total"),
                label = stringResource(R.string.stats_total_time)
            )
            StatMetric(
                icon = Icons.Outlined.LibraryMusic,
                value = trackCount.toString(),
                label = stringResource(R.string.stats_track_count)
            )
        }
    }
}

@Composable
private fun StatMetric(
    icon: ImageVector,
    value: String,
    label: String,
    valueModifier: Modifier = Modifier
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            value,
            modifier = valueModifier,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun StatTrackRow(
    rank: Int,
    stat: TrackStat,
    offlineMode: Boolean = false,
    metric: StatsSortMode? = null,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$rank",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Normal,
                        color = if (rank <= 3) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(32.dp)
                    )
                    val coverUrl = stat.customCoverUrl ?: stat.coverUrl
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        if (!coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = offlineCachedImageRequest(context = context, data = coverUrl, offlineMode = offlineMode),
                                contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            headlineContent = {
                Text(
                    stat.displayName(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall
                )
            },
            supportingContent = {
                Text(
                    stat.displayArtist(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingContent = {
                Column(Modifier.testTag("stats-value:${stat.identityKey}"), horizontalAlignment = Alignment.End) {
                    // A fixed hot playlist has no selected metric and retains its original two lines.
                    if (metric != StatsSortMode.LISTEN_TIME) {
                        Text(pluralStringResource(R.plurals.stats_play_count_value, stat.playCount, stat.playCount),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (metric != StatsSortMode.PLAY_COUNT) {
                        Text(statsListenDuration(stat.totalListenMs), style = MaterialTheme.typography.labelSmall,
                            color = if (metric == null) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary)
                    }
                }
            }
        )
    }
}

private fun TrackStat.displayName(): String = customName ?: name
private fun TrackStat.displayArtist(): String = customArtist ?: artist

private fun PlaybackStatsPeriod.labelResId(): Int = when (this) {
    PlaybackStatsPeriod.DAY -> R.string.stats_period_day
    PlaybackStatsPeriod.WEEK -> R.string.stats_period_week
    PlaybackStatsPeriod.MONTH -> R.string.stats_period_month
    PlaybackStatsPeriod.YEAR -> R.string.stats_period_year
    PlaybackStatsPeriod.ALL -> R.string.stats_period_all
}

private fun PlaybackStatsPeriod.playbackLabelResId(): Int = when (this) {
    PlaybackStatsPeriod.DAY -> R.string.stats_mov_today
    PlaybackStatsPeriod.WEEK -> R.string.stats_mov_recent_week
    PlaybackStatsPeriod.MONTH -> R.string.stats_mov_recent_month
    PlaybackStatsPeriod.YEAR -> R.string.stats_mov_recent_year
    PlaybackStatsPeriod.ALL -> R.string.stats_mov_all
}

@Composable
internal fun statsListenDuration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    val hours = seconds / 3600L
    val mins = seconds / 60L % 60L
    return when {
        hours > 0L -> stringResource(R.string.stats_mov_hours_minutes, hours, mins)
        mins > 0L -> stringResource(R.string.stats_mov_minutes, mins)
        else -> stringResource(R.string.stats_mov_seconds, seconds)
    }
}
