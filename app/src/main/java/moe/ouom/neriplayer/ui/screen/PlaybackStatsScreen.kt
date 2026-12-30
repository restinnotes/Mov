package moe.ouom.neriplayer.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.LocalListeningEvidence
import moe.ouom.neriplayer.core.classical.listening.classicalListeningRows
import moe.ouom.neriplayer.core.classical.listening.listeningMeasure
import moe.ouom.neriplayer.core.classical.listening.listeningSources
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.playbackStatsPanel
import moe.ouom.neriplayer.data.stats.resolvePlaybackStatsTimeRange
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton

internal enum class StatsSortMode(val label: Int) {
    LISTEN_TIME(R.string.stats_sort_listen_time),
    PLAY_COUNT(R.string.stats_sort_play_count)
}

private val PlaybackStatsPeriods = listOf(
    PlaybackStatsPeriod.DAY,
    PlaybackStatsPeriod.WEEK,
    PlaybackStatsPeriod.MONTH,
    PlaybackStatsPeriod.YEAR,
    PlaybackStatsPeriod.ALL
)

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
    if (MovDemoStub.enabled) {
        val demoContext = LocalContext.current.applicationContext
        val demoBundle = remember(demoContext, now) { MovDemoStub.statsBundle(demoContext, now) }
        if (demoBundle != null) {
            val demoSources = remember(demoBundle) { listeningSources(demoBundle.tracks, demoBundle.daily) }
            val demoResolver = remember { LocalListeningEvidence() }
            val resolvedEvidence by produceState<Map<String, RecordingRecognition>?>(demoBundle.evidence, demoBundle) {
                value = demoBundle.evidence ?: demoResolver.resolve(demoContext, demoSources)
            }
            PlaybackStatsContent(
                stats = demoBundle.tracks,
                dailyStats = demoBundle.daily,
                nowMillis = now,
                onBack = onBack,
                onSongClick = onSongClick,
                offlineMode = false,
                onClear = {},
                classicalEvidence = resolvedEvidence.orEmpty(),
                classicalEvidenceLoading = resolvedEvidence == null,
                missingBiliEvidenceCount = 0,
            )
            return
        }
    }
    // Counters change while music plays; only new/changed source metadata warrants recognition.
    val useClassicalStats = ClassicalCatalog.enabled
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var backfillingBili by remember { mutableStateOf(false) }
    var backfillProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val context = LocalContext.current.applicationContext
    val sources = remember(stats, dailyStats) {
        if (useClassicalStats) listeningSources(stats, dailyStats) else emptyMap()
    }
    val classicalEvidence = if (useClassicalStats) {
        val resolver = remember { LocalListeningEvidence() }
        key(context, sources, evidenceGen) {
            val records by produceState<Map<String, RecordingRecognition>?>(null) {
                value = resolver.resolve(context, sources)
            }
            records
        }
    } else null
    val missingBiliCount by produceState(0, useClassicalStats, offlineMode, context, sources, evidenceGen) {
        value = if (useClassicalStats && !offlineMode && sources.isNotEmpty()) {
            ClassicalCatalog.countMissingBiliEvidence(context, sources.values)
        } else 0
    }
    PlaybackStatsContent(
        stats,
        dailyStats,
        now,
        onBack,
        onSongClick,
        offlineMode,
        onClear = { AppContainer.playbackStatsRepo.clearAll() },
        classicalEvidence = if (useClassicalStats) classicalEvidence.orEmpty() else null,
        classicalEvidenceLoading = useClassicalStats && classicalEvidence == null,
        missingBiliEvidenceCount = missingBiliCount,
        backfillingBili = backfillingBili,
        backfillProgress = backfillProgress,
        onBackfillBili = if (useClassicalStats && !offlineMode) {
            {
                if (!backfillingBili) {
                    backfillingBili = true
                    backfillProgress = 0 to missingBiliCount
                    scope.launch {
                        try {
                            ClassicalCatalog.backfillBiliEvidence(
                                context = context,
                                songs = sources.values,
                                client = AppContainer.biliClient,
                                limit = 300,
                                onProgress = { done, total -> backfillProgress = done to total }
                            )
                        } finally {
                            backfillingBili = false
                            backfillProgress = null
                        }
                    }
                }
            }
        } else null
    )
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
    onClear: () -> Unit,
    classicalEvidence: Map<String, RecordingRecognition>? = null,
    classicalEvidenceLoading: Boolean = false,
    missingBiliEvidenceCount: Int = 0,
    backfillingBili: Boolean = false,
    backfillProgress: Pair<Int, Int>? = null,
    onBackfillBili: (() -> Unit)? = null
) {
    val initialPage = remember { PlaybackStatsPeriods.indexOf(PlaybackStatsPeriod.WEEK).coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { PlaybackStatsPeriods.size })
    val scope = rememberCoroutineScope()
    val period = PlaybackStatsPeriods[pagerState.currentPage]
    var sortMode by rememberSaveable { mutableStateOf(StatsSortMode.LISTEN_TIME) }
    var dimension by rememberSaveable {
        mutableStateOf(
            if (MovDemoStub.enabled && MovDemoStub.pendingScreen.value == "stats") {
                ListeningDimension.COMPOSER
            } else {
                ListeningDimension.RECORDING
            }
        )
    }
    var showInfo by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    val activePanel = remember(stats, dailyStats, period, nowMillis) {
        playbackStatsPanel(stats, dailyStats, period, nowMillis)
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(R.string.stats_about_title)) },
            text = {
                Column {
                    val start = activePanel.displayStart
                    val end = activePanel.displayEnd
                    if (start != null && end != null) {
                        val locale = LocalConfiguration.current.locales[0]
                        val dates = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
                        Text(
                            if (start == end) dates.format(start)
                            else stringResource(R.string.stats_mov_date_range, dates.format(start), dates.format(end))
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(stringResource(R.string.stats_about_body))
                    if (classicalEvidence != null && dimension == ListeningDimension.PERFORMER) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.classical_stat_shared_credit))
                    }
                    if (period == PlaybackStatsPeriod.DAY) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.stats_hour_about))
                    }
                }
            },
            confirmButton = {
                HapticTextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.action_done)) }
            }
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
                title = { Text(stringResource(R.string.stats_title)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    HapticIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    moe.ouom.neriplayer.ui.component.classical.ListeningReviewButton()
                    HapticIconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Outlined.Info, stringResource(R.string.stats_about_title))
                    }
                    Box {
                        HapticIconButton(onClick = { showSort = true }, modifier = Modifier.testTag("stats-sort")) {
                            Icon(Icons.AutoMirrored.Filled.Sort, stringResource(sortMode.label))
                        }
                        DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                            StatsSortMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.label)) },
                                    onClick = { sortMode = option; showSort = false },
                                    modifier = Modifier.testTag("stats-sort-${option.name}")
                                )
                            }
                        }
                    }
                    HapticIconButton(onClick = { showClear = true }, enabled = activePanel.hasAnyStats) {
                        Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.stats_clear_title))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                StatsPeriodSelector(
                    selectedPeriod = period,
                    onPeriodSelected = { selected ->
                        val targetPage = PlaybackStatsPeriods.indexOf(selected)
                        if (targetPage >= 0 && targetPage != pagerState.currentPage) {
                            scope.launch { pagerState.animateScrollToPage(targetPage) }
                        }
                    },
                    playbackLabels = true
                )
            }
            if (ClassicalCatalog.enabled && activePanel.hasAnyStats) {
                moe.ouom.neriplayer.ui.component.classical.MovCoachHintBanner(
                    hintKey = "stats_listening_v1",
                    text = stringResource(R.string.mov_stats_listen_rule_hint),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                val pagePeriod = PlaybackStatsPeriods[page]
                val panel = remember(stats, dailyStats, pagePeriod, nowMillis) {
                    playbackStatsPanel(stats, dailyStats, pagePeriod, nowMillis)
                }
                val sorted = remember(panel.tracks, sortMode, classicalEvidence == null) {
                    if (classicalEvidence != null) panel.tracks else when (sortMode) {
                        StatsSortMode.LISTEN_TIME -> panel.tracks.sortedByDescending { it.totalListenMs }
                        StatsSortMode.PLAY_COUNT -> panel.tracks.sortedByDescending { it.playCount }
                    }
                }
                val rows = remember(panel.tracks, classicalEvidence, classicalEvidenceLoading, dimension, sortMode) {
                    classicalEvidence?.takeUnless { classicalEvidenceLoading }?.let { classicalListeningRows(panel.tracks.map { it.listeningMeasure() }, it,
                        dimension, sortByCount = sortMode == StatsSortMode.PLAY_COUNT) }
                }
                val tracksByKey = remember(panel.tracks, classicalEvidence == null) {
                    if (classicalEvidence == null) emptyMap() else panel.tracks.associateBy { it.identityKey }
                }
                var expandedKey by rememberSaveable(dimension, pagePeriod) { mutableStateOf<String?>(null) }
                val isCurrentPage = page == pagerState.currentPage
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isCurrentPage) Modifier.testTag("stats-list") else Modifier),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = mini + 8.dp)
                ) {
                    if (sorted.isEmpty()) {
                        item("empty") {
                            Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                                StatsEmptyContent(
                                    stringResource(
                                        when {
                                            !panel.hasAnyStats -> R.string.stats_empty
                                            panel.missingPeriodBreakdown -> R.string.stats_period_missing_breakdown
                                            else -> R.string.stats_period_empty
                                        }
                                    )
                                )
                            }
                        }
                    } else {
                        item("overview") {
                            StatsOverviewCard(
                                totalPlayCount = remember(panel.tracks) {
                                    panel.tracks.sumOf { it.playCount.coerceAtLeast(0).toLong() }
                                },
                                totalListenMs = remember(panel.tracks) {
                                    panel.tracks.sumOf { it.totalListenMs.coerceAtLeast(0L) }
                                },
                                trackCount = panel.tracks.size
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                        if (panel.trend.isNotEmpty()) {
                            item("trend") {
                                ListeningTrend(panel.trend, panel.trendByMonth, pagePeriod, sortMode)
                                Spacer(Modifier.height(16.dp))
                            }
                        } else if (panel.missingClockHours) {
                            item("hour-detail-notice") {
                                Text(
                                    stringResource(R.string.stats_trend_hour_unavailable),
                                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (classicalEvidence != null) {
                            item("classical-dimension") {
                                ClassicalStatsDimensionSelector(dimension) { dimension = it }
                            }
                            if (!offlineMode && onBackfillBili != null && (missingBiliEvidenceCount > 0 || backfillingBili)) {
                                item("classical-backfill") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AssistChip(
                                            onClick = { if (!backfillingBili) onBackfillBili() },
                                            enabled = !backfillingBili,
                                            modifier = Modifier.testTag("classical-stats-backfill"),
                                            leadingIcon = {
                                                if (backfillingBili) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                } else {
                                                    Icon(
                                                        Icons.Outlined.Sync,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            },
                                            label = {
                                                Text(
                                                    if (backfillingBili) {
                                                        val (done, total) = backfillProgress ?: (0 to missingBiliEvidenceCount)
                                                        stringResource(R.string.classical_stat_backfill_running, done, total.coerceAtLeast(1))
                                                    } else {
                                                        stringResource(R.string.classical_stat_backfill_action, missingBiliEvidenceCount)
                                                    }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                            if (rows != null) classicalStatRows(rows, dimension, sortMode, expandedKey, offlineMode, { expandedKey = it }) { key ->
                                tracksByKey[key]?.let { onSongClick(listOf(it.toPlaybackStatsSongItem()), 0) }
                            }
                        } else {
                            item("list-heading") {
                                Text(
                                    stringResource(R.string.stats_top_tracks),
                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            itemsIndexed(sorted, key = { _, track -> "track:${track.identityKey}" }) { index, track ->
                                StatTrackRow(
                                    rank = index + 1,
                                    stat = track,
                                    metric = sortMode,
                                    offlineMode = offlineMode,
                                    onClick = { onSongClick(listOf(track.toPlaybackStatsSongItem()), 0) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
