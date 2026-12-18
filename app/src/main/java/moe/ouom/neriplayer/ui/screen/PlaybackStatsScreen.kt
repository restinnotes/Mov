package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.resolvePlaybackStatsTimeRange
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.classical.MovPageTitle
import moe.ouom.neriplayer.ui.component.classical.MovSectionHeader
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton

internal enum class StatsSortMode(val label: Int) {
    LISTEN_TIME(R.string.stats_sort_listen_time),
    PLAY_COUNT(R.string.stats_sort_play_count),
    RECENT(R.string.stats_sort_recent),
    FIRST_PLAYED(R.string.stats_sort_first_played)
}

@Composable
fun PlaybackStatsScreen(
    onBack: () -> Unit = {},
    onSongClick: (List<SongItem>, Int) -> Unit = { _, _ -> },
    offlineMode: Boolean = false
) {
    val stats by AppContainer.playbackStatsRepo.statsFlow.collectAsStateWithLifecycle()
    val dailyStats by AppContainer.playbackStatsRepo.dailyStatsFlow.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay((PlaybackStatsPeriod.DAY.resolvePlaybackStatsTimeRange(now).endExclusive - now).coerceAtLeast(1L))
        }
    }
    PlaybackStatsContent(stats, dailyStats, now, onBack, onSongClick, offlineMode,
        onClear = { AppContainer.playbackStatsRepo.clearAll() })
}

/** The actual screen with its data source separated so periods and empty states are testable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackStatsContent(
    stats: List<TrackStat>,
    dailyStats: List<PlaybackStatBucket>,
    nowMillis: Long,
    onBack: () -> Unit,
    onSongClick: (List<SongItem>, Int) -> Unit,
    offlineMode: Boolean,
    onClear: () -> Unit
) {
    var period by rememberSaveable { mutableStateOf(PlaybackStatsPeriod.WEEK) }
    var sortMode by rememberSaveable { mutableStateOf(StatsSortMode.LISTEN_TIME) }
    var showInfo by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    val panel = remember(stats, dailyStats, period, nowMillis) {
        playbackStatsPanel(stats, dailyStats, period, nowMillis)
    }
    val sorted = remember(panel.tracks, sortMode) {
        when (sortMode) {
            StatsSortMode.LISTEN_TIME -> panel.tracks.sortedByDescending { it.totalListenMs }
            StatsSortMode.PLAY_COUNT -> panel.tracks.sortedByDescending { it.playCount }
            StatsSortMode.RECENT -> panel.tracks.sortedByDescending { it.lastPlayedAt }
            StatsSortMode.FIRST_PLAYED -> panel.tracks.sortedBy { it.firstPlayedAt }
        }
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(R.string.stats_about_title)) },
            text = { Text(stringResource(R.string.stats_about_body)) },
            confirmButton = {
                HapticTextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.action_done)) }
            },
            dismissButton = if (panel.hasAnyStats) {
                { HapticTextButton(onClick = { showInfo = false; showClear = true }) {
                    Text(stringResource(R.string.stats_clear_title))
                } }
            } else null
        )
    }
    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text(stringResource(R.string.stats_clear_title)) },
            text = { Text(stringResource(R.string.stats_clear_message)) },
            confirmButton = {
                HapticTextButton(onClick = { onClear(); showClear = false }) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                HapticTextButton(onClick = { showClear = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    val mini = LocalMiniPlayerHeight.current
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = { MovPageTitle(stringResource(R.string.stats_title)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    HapticIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    HapticIconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Outlined.Info, stringResource(R.string.stats_about_title))
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = mini + 12.dp)
            ) {
                item("period") { MovStatsPeriodTabs(period, onSelect = { period = it }) }
                if (sorted.isEmpty()) {
                    item("empty") {
                        Text(
                            stringResource(when {
                                !panel.hasAnyStats -> R.string.stats_empty
                                panel.missingPeriodBreakdown -> R.string.stats_period_missing_breakdown
                                else -> R.string.stats_period_empty
                            }),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                } else {
                    item("overview") { MovStatsOverview(panel) }
                    if (panel.trend.isNotEmpty()) {
                        item("trend") { MovListeningTrend(panel.trend, panel.trendByMonth, period) }
                    }
                    item("list-heading") {
                        MovSectionHeader(stringResource(R.string.stats_top_tracks), Modifier.padding(top = 8.dp)) {
                            Box {
                                HapticTextButton(onClick = { showSort = true }) {
                                    Text(stringResource(sortMode.label), style = MaterialTheme.typography.labelLarge)
                                    Icon(Icons.Default.KeyboardArrowDown, null)
                                }
                                DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                                    StatsSortMode.entries.forEach { option ->
                                        DropdownMenuItem(text = { Text(stringResource(option.label)) },
                                            onClick = { sortMode = option; showSort = false })
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                    items(sorted, key = { track -> "track:${track.identityKey}" }) { track ->
                        StatTrackRow(stat = track, offlineMode = offlineMode,
                            onClick = { onSongClick(listOf(track.toPlaybackStatsSongItem()), 0) })
                    }
                }
            }
        }
    }
}
