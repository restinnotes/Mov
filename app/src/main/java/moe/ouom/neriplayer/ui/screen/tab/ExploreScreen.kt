package moe.ouom.neriplayer.ui.screen.tab

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.screen.tab/ExploreScreen
 * Created: 2025/8/8
 */

import moe.ouom.neriplayer.core.api.bili.pageTitle
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import android.app.Application
import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import moe.ouom.neriplayer.ui.util.shouldAllowCollapsingTopAppBar
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.data.platform.youtube.YouTubeFeatureGate
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.ExploreSearchHistoryRepository
import moe.ouom.neriplayer.data.search.classicalSearchModeOptions
import moe.ouom.neriplayer.data.search.exploreSearchHistoryRecordKeyword
import moe.ouom.neriplayer.data.search.exploreSearchHistoryForDisplay
import moe.ouom.neriplayer.data.search.resolveExploreSearchKeyword
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.source.toSongItem
import moe.ouom.neriplayer.ui.viewmodel.artist.toBiliVideoItem
import moe.ouom.neriplayer.data.local.playlist.system.FavoritesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playback.SelectionQueueMenu
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.component.sheet.bottomSheetScrollGuard
import moe.ouom.neriplayer.ui.feedback.NeriSnackbarHost
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator
import moe.ouom.neriplayer.util.platform.YouTubeExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreSearchResult
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreUiState
import moe.ouom.neriplayer.ui.viewmodel.tab.visibleSearchExpansions
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreViewModel
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.album.isNeteaseAlbumNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.album.neteaseAlbumDisplayName
import moe.ouom.neriplayer.ui.viewmodel.album.resolveNeteaseAlbum
import moe.ouom.neriplayer.ui.viewmodel.album.resolveNeteaseArtistsForNavigation
import moe.ouom.neriplayer.ui.screen.NeteaseArtistPickerSheet
import moe.ouom.neriplayer.ui.screen.isNeteaseArtistNavigationSource
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteasePodcastSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseEpisodeSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseSearchArtistResult
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.shouldLoadExploreSearchMore
import moe.ouom.neriplayer.ui.util.currentWindowWidthDp
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.ui.util.safePageIndex
import moe.ouom.neriplayer.ui.util.ClipboardCopyResult
import moe.ouom.neriplayer.ui.util.copyPlainTextSafely
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.format.formatPlayCount
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.theme.MovShapes

private const val SEARCH_INPUT_DEBOUNCE_MS = 300L
private val ExplorePrimaryTabShape = MovShapes.TabContainer
private val ExplorePillShape = MovShapes.Pill
private val ExploreSearchFieldShape = MovShapes.SearchField

internal fun exploreSearchSourceDisplayOrder(
    isInternational: Boolean,
    youtubeEnabled: Boolean,
    classical: Boolean = false,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSources()
): List<SearchSource> {
    // Classical：Bilibili 默认首位，支持网易云与 YouTube；聚合是独立模式，不占 provider 位。
    val base = if (classical) {
        if (youtubeEnabled) {
            listOf(
                SearchSource.BILIBILI,
                SearchSource.NETEASE, SearchSource.QQ,
                SearchSource.YOUTUBE_MUSIC,
                SearchSource.LINK_RECOGNITION
            )
        } else {
            listOf(
                SearchSource.BILIBILI,
                SearchSource.NETEASE, SearchSource.QQ,
                SearchSource.LINK_RECOGNITION
            )
        }
    } else if (!youtubeEnabled) {
        listOf(SearchSource.NETEASE, SearchSource.QQ, SearchSource.BILIBILI, SearchSource.LINK_RECOGNITION)
    } else if (isInternational) {
        listOf(
            SearchSource.YOUTUBE_MUSIC,
            SearchSource.NETEASE, SearchSource.QQ,
            SearchSource.BILIBILI,
            SearchSource.LINK_RECOGNITION
        )
    } else {
        listOf(
            SearchSource.NETEASE, SearchSource.QQ,
            SearchSource.BILIBILI,
            SearchSource.YOUTUBE_MUSIC,
            SearchSource.LINK_RECOGNITION
        )
    }
    return base.filter { source ->
        source == SearchSource.LINK_RECOGNITION || (
            enabledSources.isEnabled(source) &&
                (source != SearchSource.YOUTUBE_MUSIC || youtubeEnabled)
            )
    }
}

internal fun shouldClearExploreSearchQuery(
    previous: SearchSource,
    current: SearchSource
): Boolean {
    return previous != current && (
        previous == SearchSource.LINK_RECOGNITION ||
            current == SearchSource.LINK_RECOGNITION
        )
}

internal fun exploreSearchScrollContextKey(
    keyword: String,
    source: SearchSource,
    neteaseSearchType: NeteaseExploreSearchType,
    youtubeSearchType: YouTubeExploreSearchType = YouTubeExploreSearchType.ALL,
    aggregateSources: Set<ClassicalAggregateSource>? = null
): String? {
    val normalizedKeyword = keyword.trim()
    if (normalizedKeyword.isBlank()) return null
    if (aggregateSources != null) {
        val included = ClassicalAggregateSource.entries.filter { it in aggregateSources }
        return "AGGREGATE|${included.joinToString(",")}|$normalizedKeyword"
    }
    val sourceType = when (source) {
        SearchSource.NETEASE -> neteaseSearchType.name
        SearchSource.YOUTUBE_MUSIC -> youtubeSearchType.name
        else -> "-"
    }
    return "${source.name}|$sourceType|$normalizedKeyword"
}

internal fun shouldResetExploreSearchScroll(
    previousContextKey: String?,
    currentContextKey: String?
): Boolean {
    return currentContextKey != null && previousContextKey != currentContextKey
}

internal fun shouldRenderExploreSearchResults(
    page: Int,
    currentPage: Int
): Boolean = page == currentPage

internal fun exploreSearchResultsBottomPadding(miniPlayerHeight: Dp): Dp =
    16.dp + miniPlayerHeight

@Composable
private fun searchSourceLabel(source: SearchSource): String {
    return when (source) {
        SearchSource.YOUTUBE_MUSIC -> stringResource(R.string.explore_tab_youtube)
        SearchSource.QQ -> stringResource(R.string.qq_source)
        SearchSource.NETEASE -> stringResource(R.string.platform_netease_short)
        SearchSource.BILIBILI -> stringResource(R.string.platform_bilibili)
        SearchSource.LINK_RECOGNITION -> stringResource(R.string.explore_tab_links)
    }
}

@Composable
internal fun neteaseSearchTypeLabel(type: NeteaseExploreSearchType): String {
    return when (type) {
        NeteaseExploreSearchType.SONG -> stringResource(R.string.explore_search_type_song)
        NeteaseExploreSearchType.ALBUM -> stringResource(R.string.library_netease_tab_albums)
        NeteaseExploreSearchType.PLAYLIST -> stringResource(R.string.explore_search_type_playlist)
        NeteaseExploreSearchType.ARTIST -> stringResource(R.string.explore_search_type_artist)
        NeteaseExploreSearchType.PODCAST -> stringResource(R.string.explore_search_type_podcast)
        NeteaseExploreSearchType.VOICE -> stringResource(R.string.explore_search_type_voice)
    }
}

private fun neteaseSearchTypeIcon(type: NeteaseExploreSearchType): ImageVector {
    return when (type) {
        NeteaseExploreSearchType.SONG -> Icons.Outlined.MusicNote
        NeteaseExploreSearchType.ALBUM -> Icons.Filled.Album
        NeteaseExploreSearchType.PLAYLIST -> Icons.AutoMirrored.Outlined.QueueMusic
        NeteaseExploreSearchType.ARTIST -> Icons.Filled.AccountCircle
        NeteaseExploreSearchType.PODCAST -> Icons.AutoMirrored.Outlined.QueueMusic
        NeteaseExploreSearchType.VOICE -> Icons.Filled.PlayCircle
    }
}

@Composable
private fun youtubeSearchTypeLabel(type: YouTubeExploreSearchType): String {
    return when (type) {
        YouTubeExploreSearchType.ALL -> stringResource(R.string.explore_search_type_all)
        YouTubeExploreSearchType.SONG -> stringResource(R.string.explore_search_type_song)
        YouTubeExploreSearchType.VIDEO -> stringResource(R.string.explore_search_type_video)
        YouTubeExploreSearchType.CREATOR -> stringResource(R.string.explore_search_type_creator)
    }
}

private fun youtubeSearchTypeIcon(type: YouTubeExploreSearchType): ImageVector {
    return when (type) {
        YouTubeExploreSearchType.ALL -> Icons.Default.Search
        YouTubeExploreSearchType.SONG -> Icons.Outlined.MusicNote
        YouTubeExploreSearchType.VIDEO -> Icons.Filled.PlayCircle
        YouTubeExploreSearchType.CREATOR -> Icons.Filled.AccountCircle
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
@Suppress("AssignedValueIsNeverRead")
internal fun ExploreScreen(
    gridState: LazyGridState,
    topAppBarState: TopAppBarState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchListState: LazyListState,
    searchScrollContextKey: String?,
    onSearchScrollContextKeyChange: (String?) -> Unit,
    offlineMode: Boolean = false,
    onOpenTopic: ((moe.ouom.neriplayer.core.classical.playlists.HistoryTopic) -> Unit)? = null,
    onPlay: (PlaylistSummary) -> Unit,
    onBiliPlaylistClick: (BiliPlaylist) -> Unit = {},
    onYouTubeMusicPlaylistClick: (YouTubeMusicPlaylist) -> Unit = {},
    onYouTubeCreatorClick: (YouTubeMusicCreatorSummary) -> Unit = {},
    onNeteaseAlbumClick: (AlbumSummary) -> Unit = {},
    onNeteaseArtistClick: (NeteaseArtistSummary) -> Unit = {},
    onSongClick: (List<SongItem>, Int) -> Unit = { _, _ -> },
    onSongPlayPreservingQueue: (SongItem) -> Unit = {},
    onSongPlayNext: (SongItem) -> Unit = {},
    onSongAddToQueueEnd: (SongItem) -> Unit = {},
    onPlayParts: (BiliClient.VideoBasicInfo, Int, String) -> Unit = { _, _, _ -> },
    externalQqSinger: moe.ouom.neriplayer.core.api.qq.QqSingerRef? = null,
    onExternalQqSingerConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val composeResources = LocalResources.current
    if (offlineMode) {
        ExploreOfflineContent(topAppBarState)
        return
    }

    val vm: ExploreViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ExploreViewModel(context.applicationContext as Application) }
        }
    )
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val classical = ClassicalLowPower.enabled
    val enabledSources by AppContainer.settingsRepo.enabledSourcesFlow
        .collectAsStateWithLifecycle(initialValue = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get())
    val updatesVm = if (classical && enabledSources.bilibili) rememberMusicUpdates(offlineMode) else null
    val updatesState by updatesVm?.state?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(moe.ouom.neriplayer.ui.viewmodel.tab.MusicUpdates()) }
    val radarState by updatesVm?.radar?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(moe.ouom.neriplayer.ui.viewmodel.tab.ClassicalRadar()) }
    val radarGridState = rememberLazyGridState()
    var exploreBiliLoginOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(classical, offlineMode, updatesState.account, radarState.videos.isEmpty(), radarState.loading, radarState.expired, radarState.failed) {
        if (classical &&
            !offlineMode &&
            updatesVm != null &&
            updatesState.account > 0L &&
            radarState.videos.isEmpty() &&
            !radarState.loading &&
            !radarState.expired &&
            !radarState.failed
        ) {
            updatesVm.refreshRadar()
        }
    }
    val classicalLinkMode = classical && ui.selectedSearchSource == SearchSource.LINK_RECOGNITION
    var linkQuery by rememberSaveable { mutableStateOf("") }
    var showClassicalScope by rememberSaveable { mutableStateOf(false) }
    var exploreArtistPickerCandidates by remember { mutableStateOf<List<NeteaseArtistSummary>>(emptyList()) }
    var pendingQqSinger by remember { mutableStateOf<moe.ouom.neriplayer.core.api.qq.QqSingerRef?>(null) }
    LaunchedEffect(externalQqSinger) {
        if (externalQqSinger != null) {
            pendingQqSinger = externalQqSinger
            vm.setClassicalSearchScope(
                mode = ClassicalDefaultSearchMode.QQ,
                neteaseType = ui.selectedNeteaseSearchType,
                aggregateSources = ui.aggregatePreferredSources
            )
            onExternalQqSingerConsumed()
        }
    }
    val activeQuery = if (classicalLinkMode) linkQuery else searchQuery
    fun changeActiveQuery(query: String) {
        if (classicalLinkMode) linkQuery = query else onSearchQueryChange(query)
    }
    val linkFocusRequester = remember { FocusRequester() }
    val uriHandler = LocalUriHandler.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val searchHistoryRepository = remember(context) {
        ExploreSearchHistoryRepository(context)
    }
    val searchHistory by searchHistoryRepository.historyFlow.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )
    val searchHistoryEnabled by AppContainer.settingsRepo.exploreSearchHistoryEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val availableSearchHistory = remember(searchHistoryEnabled, searchHistory) {
        exploreSearchHistoryForDisplay(searchHistoryEnabled, searchHistory)
    }
    val effectiveSearchKeyword = remember(activeQuery, availableSearchHistory, ui.selectedSearchSource) {
        if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
            activeQuery.trim()
        } else {
            resolveExploreSearchKeyword(activeQuery, availableSearchHistory)
        }
    }
    val visibleSearchHistory = remember(availableSearchHistory, ui.selectedSearchSource) {
        if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
            emptyList()
        } else {
            filteredExploreSearchHistory(availableSearchHistory)
        }
    }
    val backgroundImageUri by AppContainer.settingsRepo.backgroundImageUriFlow.collectAsStateWithLifecycle(
        initialValue = null
    )

    val repo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    val allLocalPlaylists by repo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val localPlaylistsReady by repo.initializationReadyFlow.collectAsStateWithLifecycle(
        initialValue = false
    )
    val favoriteSongKeys = remember(allLocalPlaylists, context) {
        FavoritesPlaylist.firstOrNull(allLocalPlaylists, context)
            ?.songs
            .orEmpty()
            .mapTo(mutableSetOf()) { it.stableKey() }
    }
    val favoriteRepo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val favorites by favoriteRepo.favorites.collectAsStateWithLifecycle()
    val favoriteKeys = remember(favorites) {
        favorites.mapTo(mutableSetOf()) { "${it.source}:${it.id}" }
    }

    var classicalPartLookup by remember { mutableStateOf<Job?>(null) }
    var showPartsSheet by remember { mutableStateOf(false) }
    var partsInfo by remember { mutableStateOf<BiliClient.VideoBasicInfo?>(null) }
    var aggregatePartsSong by remember { mutableStateOf<SongItem?>(null) }
    var aggregatePartsQuery by remember { mutableStateOf("") }
    var collectSongTarget by remember { mutableStateOf<SongItem?>(null) }
    var clickedSongCoverUrl by remember { mutableStateOf("") }
    val partsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var partsSelectionMode by remember { mutableStateOf(false) }
    var selectedParts by remember { mutableStateOf<Set<Int>>(emptySet()) }

    var showExportSheet by remember { mutableStateOf(false) }

    var searchSelectionMode by remember { mutableStateOf(false) }
    var selectedSearchSongKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSearchExportSheet by remember { mutableStateOf(false) }
    var qqSearchKind by rememberSaveable { mutableStateOf(moe.ouom.neriplayer.core.api.qq.QqKind.SONG) }
    var qqSelectableSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }

    val aggregate = ui.aggregate
    val unified = remember(aggregate.providers, aggregate.keyword,
        aggregate.plan, aggregate.entitlements, ui.aggregateEnabled, aggregate.unifiedMode) {
        if (ui.aggregateEnabled && aggregate.unifiedMode) {
            moe.ouom.neriplayer.ui.viewmodel.tab.buildUnifiedAggregateResults(
                providers = aggregate.providers, query = aggregate.keyword,
                plan = aggregate.plan, entitlements = aggregate.entitlements
            )
        } else moe.ouom.neriplayer.ui.viewmodel.tab.UnifiedAggregateResults()
    }
    val selectableSearchSongs = remember(classical, activeQuery, classicalLinkMode, ui.aggregateEnabled, ui.selectedSearchSource, ui.aggregate, ui.searchItems, qqSelectableSongs) {
        if (!classical || classicalLinkMode) {
            emptyList()
        } else if (ui.selectedSearchSource == SearchSource.QQ && !ui.aggregateEnabled) {
            qqSelectableSongs.distinctBy { it.stableKey() }
        } else if (activeQuery.isBlank()) {
            emptyList()
        } else if (ui.aggregateEnabled && ui.aggregate.unifiedMode) {
            unified.items.mapNotNull { (it.result as? ExploreSearchResult.Song)?.song }
                .distinctBy { it.stableKey() }
        } else if (ui.aggregateEnabled) {
            ClassicalAggregateSource.entries.flatMap { source ->
                ui.aggregate.providers[source]?.items.orEmpty()
                    .mapNotNull { (it as? ExploreSearchResult.Song)?.song }
            }.distinctBy { it.stableKey() }
        } else {
            ui.searchItems.mapNotNull { item ->
                when (item) {
                    is ExploreSearchResult.Song -> item.song
                    is ExploreSearchResult.NeteaseEpisode -> item.episode.playableSong
                    else -> null
                }
            }.distinctBy { it.stableKey() }
        }
    }
    val selectedSearchSongs = remember(selectableSearchSongs, selectedSearchSongKeys) {
        selectableSearchSongs.filter { it.stableKey() in selectedSearchSongKeys }
    }
    fun exitSearchSelection() {
        searchSelectionMode = false
        selectedSearchSongKeys = emptySet()
    }
    fun toggleSearchSong(song: SongItem) {
        val key = song.stableKey()
        selectedSearchSongKeys = if (key in selectedSearchSongKeys) {
            selectedSearchSongKeys - key
        } else {
            selectedSearchSongKeys + key
        }
    }
    fun startSearchSelection(song: SongItem) {
        if (!searchSelectionMode) {
            searchSelectionMode = true
            selectedSearchSongKeys = setOf(song.stableKey())
        } else {
            toggleSearchSong(song)
        }
    }

    val isInternational by AppContainer.settingsRepo.internationalizationEnabledFlow
        .collectAsStateWithLifecycle(initialValue = false)
    val youtubeEnabled by AppContainer.settingsRepo.youtubeEnabledFlow
        .collectAsStateWithLifecycle(initialValue = YouTubeFeatureGate.isEnabled())
    val orderedSearchSources = remember(isInternational, youtubeEnabled, enabledSources) {
        exploreSearchSourceDisplayOrder(
            isInternational,
            youtubeEnabled,
            classical = ClassicalLowPower.enabled,
            enabledSources = enabledSources
        )
    }
    val initialSearchPage = remember(orderedSearchSources, ui.selectedSearchSource) {
        orderedSearchSources.indexOf(ui.selectedSearchSource).takeIf { it >= 0 } ?: 0
    }
    val pagerState = rememberPagerState(
        initialPage = initialSearchPage,
        pageCount = { orderedSearchSources.size }
    )
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val snackbarHostState = remember { SnackbarHostState() }
    val windowWidthDp = currentWindowWidthDp()
    val isTabletLayout = windowWidthDp >= 720.dp
    val searchPanelHorizontalPadding = if (isTabletLayout) 28.dp else 16.dp
    val searchResultHorizontalPadding = if (isTabletLayout) 88.dp else 0.dp
    val youtubeGridState = rememberLazyGridState()
    val tagChipSelectedAlpha = if (backgroundImageUri == null) 1f else 0.86f
    val tagChipUnselectedAlpha = if (backgroundImageUri == null) 1f else 0.74f
    val tagChipBorderAlpha = if (backgroundImageUri == null) 1f else 0.58f
    var previousSearchSource by remember { mutableStateOf(ui.selectedSearchSource) }
    val isExploreContentScrolled by remember(
        activeQuery,
        ui.selectedSearchSource,
        searchListState,
        gridState,
        youtubeGridState,
        topAppBarState
    ) {
        derivedStateOf {
            when {
                topAppBarState.collapsedFraction > 0f -> true
                activeQuery.isNotBlank() -> searchListState.canScrollBackward
                ui.selectedSearchSource == SearchSource.NETEASE -> gridState.canScrollBackward
                ui.selectedSearchSource == SearchSource.YOUTUBE_MUSIC -> {
                    youtubeGridState.canScrollBackward
                }
                else -> false
            }
        }
    }
    val shouldShowSearchHistory = (!classical || activeQuery.isBlank()) && shouldShowExploreSearchHistory(
        history = visibleSearchHistory,
        contentScrolled = isExploreContentScrolled
    )
    val searchTypeBarSource = if (classical) null else exploreSearchTypeBarSource(
        selectedSearchSource = ui.selectedSearchSource,
        contentScrolled = isExploreContentScrolled
    )

    val shouldLoadMoreSearch by remember(
        searchListState,
        ui.searchItems.size,
        ui.searchHasMore,
        ui.searching,
        ui.searchLoadingMore,
        ui.searchLoadMoreError
    ) {
        derivedStateOf {
            shouldLoadExploreSearchMore(
                resultCount = ui.searchItems.size,
                lastVisibleItemIndex = searchListState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index,
                hasMore = ui.searchHasMore,
                searching = ui.searching,
                loadingMore = ui.searchLoadingMore,
                loadMoreFailed = ui.searchLoadMoreError != null
            )
        }
    }

    fun exitPartsSelection() {
        partsSelectionMode = false
        selectedParts = emptySet()
    }

    LaunchedEffect(Unit) {
        // Classical 默认不展示网易推荐：不预拉网易精品歌单（省后台流量与启动开销）。
        if (!ClassicalLowPower.enabled && ui.playlists.isEmpty()) vm.loadHighQuality()
    }

    LaunchedEffect(ui.selectedSearchSource, orderedSearchSources) {
        val targetPage = orderedSearchSources.indexOf(ui.selectedSearchSource)
            .takeIf { it >= 0 }
            ?: return@LaunchedEffect
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    LaunchedEffect(orderedSearchSources.size) {
        val count = orderedSearchSources.size
        if (count > 0 && pagerState.currentPage >= count) {
            pagerState.scrollToPage(safePageIndex(pagerState.currentPage, count))
        }
    }

    LaunchedEffect(pagerState.currentPage, orderedSearchSources, ui.selectedSearchSource) {
        if (ClassicalLowPower.enabled) return@LaunchedEffect
        val currentSource = orderedSearchSources.getOrNull(pagerState.currentPage)
            ?: return@LaunchedEffect
        if (ui.selectedSearchSource != currentSource) {
            vm.setSearchSource(currentSource)
        }
        if (currentSource == SearchSource.YOUTUBE_MUSIC && ui.ytMusicPlaylists.isEmpty()) {
            vm.loadYtMusicPlaylists()
        }
    }

    // 国际化模式默认跳到 YouTube Music 标签（Classical 走默认搜索偏好，不抢）。
    LaunchedEffect(isInternational, youtubeEnabled) {
        if (isInternational && youtubeEnabled && !ClassicalLowPower.enabled) {
            if (ui.selectedSearchSource != SearchSource.YOUTUBE_MUSIC) {
                vm.setSearchSource(SearchSource.YOUTUBE_MUSIC)
            }
            if (ui.ytMusicPlaylists.isEmpty()) {
                vm.loadYtMusicPlaylists()
            }
        }
    }

    // Tag keys for API calls
    val tagKeys = listOf(
        "tag_all", "tag_pop", "tag_soundtrack", "tag_chinese", "tag_nostalgia", "tag_rock", "tag_acg", "tag_western", "tag_fresh", "tag_night", "tag_children", "tag_folk", "tag_japanese", "tag_romantic",
        "tag_study", "tag_korean", "tag_work", "tag_electronic", "tag_cantonese", "tag_dance", "tag_sad", "tag_game", "tag_afternoon_tea", "tag_healing", "tag_rap", "tag_light_music"
    )

    // Translated tag labels for display
    val tagLabels = listOf(
        stringResource(R.string.tag_all), stringResource(R.string.tag_pop), stringResource(R.string.tag_soundtrack), stringResource(R.string.tag_chinese), stringResource(R.string.tag_nostalgia), stringResource(R.string.tag_rock), stringResource(R.string.tag_acg), stringResource(R.string.tag_western), stringResource(R.string.tag_fresh), stringResource(R.string.tag_night), stringResource(R.string.tag_children), stringResource(R.string.tag_folk), stringResource(R.string.tag_japanese), stringResource(R.string.tag_romantic),
        stringResource(R.string.tag_study), stringResource(R.string.tag_korean), stringResource(R.string.tag_work), stringResource(R.string.tag_electronic), stringResource(R.string.tag_cantonese), stringResource(R.string.tag_dance), stringResource(R.string.tag_sad), stringResource(R.string.tag_game), stringResource(R.string.tag_afternoon_tea), stringResource(R.string.tag_healing), stringResource(R.string.tag_rap), stringResource(R.string.tag_light_music)
    )

    // Initialize with default tag
    LaunchedEffect(Unit) {
        if (!ClassicalLowPower.enabled && ui.selectedTag == "tag_all" && ui.playlists.isEmpty()) {
            vm.loadHighQuality("tag_all")
        }
    }

    var lastRecordedSearchKeyword by remember { mutableStateOf<String?>(null) }
    var pendingSearchHistoryRecord by remember { mutableStateOf<String?>(null) }

    fun queueExploreSearchRecord(query: String) {
        if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
            return
        }
        val keyword = exploreSearchHistoryRecordKeyword(
            query = query,
            enabled = searchHistoryEnabled,
            history = searchHistory
        ) ?: return
        if (keyword.equals(lastRecordedSearchKeyword, ignoreCase = true)) {
            return
        }
        lastRecordedSearchKeyword = keyword
        pendingSearchHistoryRecord = keyword
    }

    LaunchedEffect(pendingSearchHistoryRecord) {
        val keyword = pendingSearchHistoryRecord ?: return@LaunchedEffect
        searchHistoryRepository.record(keyword)
        if (pendingSearchHistoryRecord == keyword) {
            pendingSearchHistoryRecord = null
        }
    }

    val aggregateSources = ui.aggregateSources.takeIf { ui.aggregateEnabled }
    LaunchedEffect(
        activeQuery,
        effectiveSearchKeyword,
        searchHistoryEnabled,
        aggregateSources,
        ui.selectedSearchSource,
        ui.selectedNeteaseSearchType.takeIf { ui.selectedSearchSource == SearchSource.NETEASE },
        ui.selectedYouTubeMusicSearchType.takeIf { ui.selectedSearchSource == SearchSource.YOUTUBE_MUSIC }
    ) {
        if (activeQuery.isBlank()) {
            lastRecordedSearchKeyword = null
            pendingSearchHistoryRecord = null
            vm.search("")
            return@LaunchedEffect
        }
        delay(SEARCH_INPUT_DEBOUNCE_MS)
        val displayQuery = activeQuery.trim()
        val current = vm.uiState.value
        val searchedTerm = if (current.aggregateEnabled) current.aggregate.keyword else current.searchKeyword
        val searchedDisplay = if (current.aggregateEnabled) current.aggregate.matchQuery else current.searchDisplayQuery
        if (searchedTerm != effectiveSearchKeyword || searchedDisplay != displayQuery) {
            vm.search(effectiveSearchKeyword, displayQuery = displayQuery)
        }
    }

    LaunchedEffect(ui.selectedSearchSource) {
        if (!classical && shouldClearExploreSearchQuery(previousSearchSource, ui.selectedSearchSource)) {
            onSearchQueryChange("")
        }
        previousSearchSource = ui.selectedSearchSource
    }

    LaunchedEffect(classicalLinkMode) {
        if (classicalLinkMode) linkFocusRequester.requestFocus()
    }

    val currentSearchScrollContextKey = remember(
        effectiveSearchKeyword,
        ui.selectedSearchSource,
        ui.selectedNeteaseSearchType,
        ui.selectedYouTubeMusicSearchType,
        aggregateSources
    ) {
        exploreSearchScrollContextKey(
            keyword = effectiveSearchKeyword,
            source = ui.selectedSearchSource,
            neteaseSearchType = ui.selectedNeteaseSearchType,
            youtubeSearchType = ui.selectedYouTubeMusicSearchType,
            aggregateSources = aggregateSources
        )
    }

    LaunchedEffect(activeQuery, currentSearchScrollContextKey, classicalLinkMode) {
        if (classical) {
            classicalPartLookup?.cancel()
            exitSearchSelection()
        }
    }

    fun playSearchResultNow(song: SongItem) {
        classicalPartLookup?.cancel()
        onSongPlayPreservingQueue(song)
    }

    fun playSearchList(songs: List<SongItem>) {
        if (songs.isEmpty()) return
        classicalPartLookup?.cancel()
        onSongClick(songs, 0)
    }

    LaunchedEffect(
        currentSearchScrollContextKey,
        searchScrollContextKey
    ) {
        if (
            shouldResetExploreSearchScroll(
                previousContextKey = searchScrollContextKey,
                currentContextKey = currentSearchScrollContextKey
            )
        ) {
            searchListState.scrollToItem(0)
        }
        if (searchScrollContextKey != currentSearchScrollContextKey) {
            onSearchScrollContextKeyChange(currentSearchScrollContextKey)
        }
    }

    LaunchedEffect(
        shouldLoadMoreSearch,
        ui.searchItems.size,
        ui.selectedSearchSource,
        ui.selectedNeteaseSearchType,
        ui.selectedYouTubeMusicSearchType
    ) {
        if (shouldLoadMoreSearch && !ui.aggregateEnabled) {
            vm.loadMoreSearchResults()
        }
    }

    fun submitExploreSearch(query: String = activeQuery) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return
        val keyword = if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
            normalizedQuery
        } else {
            resolveExploreSearchKeyword(normalizedQuery, availableSearchHistory)
        }
        changeActiveQuery(normalizedQuery)
        focusManager.clearFocus()
        vm.search(keyword, displayQuery = normalizedQuery)
        queueExploreSearchRecord(normalizedQuery)
    }

    fun selectClassicalSearchMode(mode: ClassicalDefaultSearchMode): Boolean {
        // Read the VM's current scope, not a potentially stale captured UI snapshot.
        val current = vm.uiState.value
        if (current.selectedSearchSource == SearchSource.LINK_RECOGNITION ||
            current.defaultSearchMode == mode ||
            mode !in classicalSearchModeOptions(youtubeEnabled, enabledSources)
        ) return false
        // The existing debounced effect is the sole requester for source changes.
        vm.setClassicalSearchScope(
            mode = mode,
            neteaseType = current.selectedNeteaseSearchType,
            aggregateSources = current.aggregatePreferredSources
        )
        return true
    }

    val onClassicalSwipe by rememberUpdatedState<(Float, Float) -> Unit>({ dragPx, thresholdPx ->
        val mode = classicalSearchSwipeTarget(
            currentMode = vm.uiState.value.defaultSearchMode,
            youtubeAvailable = youtubeEnabled,
            dragPx = dragPx,
            thresholdPx = thresholdPx,
            enabledSources = enabledSources
        )
        if (mode != null && selectClassicalSearchMode(mode)) {
            context.performHapticFeedback()
        }
    })

    val classicalSwipeModifier = if (classical && !classicalLinkMode && !showClassicalScope) {
        Modifier.pointerInput(ui.defaultSearchMode, youtubeEnabled) {
            val thresholdPx = 40.dp.toPx()
            var distance = 0f
            // Axis-specific touch slop lets vertical lists scroll normally. Commit once on release.
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onDragCancel = { distance = 0f },
                onDragEnd = { onClassicalSwipe(distance, thresholdPx) }
            ) { _, dragAmount -> distance += dragAmount }
        }
    } else {
        Modifier
    }

    fun leaveClassicalLink() {
        focusManager.clearFocus()
        vm.exitClassicalLinkRecognition()
        linkQuery = ""
    }

    BackHandler(enabled = classical && searchSelectionMode && !showPartsSheet && !showExportSheet && !showSearchExportSheet) {
        exitSearchSelection()
    }

    BackHandler(enabled = classicalLinkMode && !showPartsSheet && !showExportSheet) {
        leaveClassicalLink()
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        canScroll = {
            when {
                activeQuery.isNotEmpty() -> shouldAllowCollapsingTopAppBar(
                    canScrollForward = searchListState.canScrollForward,
                    canScrollBackward = searchListState.canScrollBackward,
                    collapsedFraction = topAppBarState.collapsedFraction
                )
                ui.selectedSearchSource == SearchSource.NETEASE ->
                    shouldAllowCollapsingTopAppBar(
                        canScrollForward = gridState.canScrollForward,
                        canScrollBackward = gridState.canScrollBackward,
                        collapsedFraction = topAppBarState.collapsedFraction
                    )
                ui.selectedSearchSource == SearchSource.YOUTUBE_MUSIC ->
                    shouldAllowCollapsingTopAppBar(
                        canScrollForward = youtubeGridState.canScrollForward,
                        canScrollBackward = youtubeGridState.canScrollBackward,
                        collapsedFraction = topAppBarState.collapsedFraction
                    )
                else -> shouldAllowCollapsingTopAppBar(
                    canScrollForward = false,
                    canScrollBackward = false,
                    collapsedFraction = topAppBarState.collapsedFraction
                )
            }
        }
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .then(if (classical) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)),
        containerColor = Color.Transparent,
        snackbarHost = {
            NeriSnackbarHost(
                hostState = snackbarHostState,
                bottomPadding = miniPlayerHeight
            )
        },
        topBar = {
            if (classical) {
                if (searchSelectionMode) {
                    val allSelected = selectableSearchSongs.isNotEmpty() &&
                        selectedSearchSongKeys.size == selectableSearchSongs.size
                    TopAppBar(
                        title = {
                            Text(
                                pluralStringResource(
                                    R.plurals.common_selected_count,
                                    selectedSearchSongKeys.size,
                                    selectedSearchSongKeys.size
                                )
                            )
                        },
                        navigationIcon = {
                            HapticIconButton(onClick = ::exitSearchSelection) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_exit_multi_select)
                                )
                            }
                        },
                        actions = {
                            HapticIconButton(
                                onClick = {
                                    selectedSearchSongKeys = if (allSelected) {
                                        emptySet()
                                    } else {
                                        selectableSearchSongs.mapTo(linkedSetOf()) { it.stableKey() }
                                    }
                                },
                                enabled = selectableSearchSongs.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = if (allSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                    contentDescription = stringResource(
                                        if (allSelected) R.string.action_deselect_all else R.string.action_select_all
                                    )
                                )
                            }
                            SelectionQueueMenu(
                                selectedSearchSongs, ::playSearchList,
                                onDone = ::exitSearchSelection
                            )
                            HapticIconButton(
                                onClick = {
                                    if (selectedSearchSongs.isNotEmpty()) showSearchExportSheet = true
                                },
                                enabled = selectedSearchSongs.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = stringResource(R.string.explore_export_to_playlist)
                                )
                            }
                            HapticIconButton(
                                onClick = {
                                    if (selectedSearchSongs.isNotEmpty()) {
                                        GlobalDownloadManager.startBatchDownload(context, selectedSearchSongs)
                                        exitSearchSelection()
                                    }
                                },
                                enabled = selectedSearchSongs.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = stringResource(R.string.download_to_local)
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent
                        )
                    )
                } else {
                    TopAppBar(
                        title = {
                            Text(
                                stringResource(
                                    if (classicalLinkMode) R.string.explore_tag_link_recognition
                                    else R.string.nav_explore
                                )
                            )
                        },
                        navigationIcon = {
                            if (classicalLinkMode) {
                                HapticIconButton(onClick = ::leaveClassicalLink) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = stringResource(R.string.action_back)
                                    )
                                }
                            }
                        },
                        actions = {
                            if (!classicalLinkMode) {
                                if (activeQuery.isNotBlank() && selectableSearchSongs.isNotEmpty()) {
                                    HapticIconButton(onClick = { playSearchList(selectableSearchSongs) }) {
                                        Icon(Icons.Filled.PlayCircle, stringResource(R.string.player_play_all))
                                    }
                                    HapticIconButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            searchSelectionMode = true
                                            selectedSearchSongKeys = emptySet()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Checklist,
                                            contentDescription = stringResource(R.string.action_multi_select)
                                        )
                                    }
                                }
                                HapticIconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        linkQuery = ""
                                        vm.selectClassicalLinkRecognition()
                                    },
                                    modifier = Modifier.testTag(CLASSICAL_SCOPE_LINK)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Link,
                                        contentDescription = stringResource(R.string.explore_classical_open_link)
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent
                        )
                    )
                }
            } else {
                LargeTopAppBar(
                    title = { Text(stringResource(R.string.nav_explore)) },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            }
        }
    ) { innerPadding ->
        val isQqSearchContent = classical &&
            ui.selectedSearchSource == SearchSource.QQ &&
            !ui.aggregateEnabled &&
            activeQuery.isNotBlank()
        CollapsibleExploreSearchContainer(
            collapseEnabled = classical && !classicalLinkMode && !searchSelectionMode,
            canScrollContent = {
                when {
                    isQqSearchContent -> false
                    activeQuery.isBlank() -> radarGridState.canScrollForward || radarGridState.canScrollBackward
                    else -> searchListState.canScrollForward || searchListState.canScrollBackward
                }
            },
            isAtTop = {
                when {
                    isQqSearchContent -> false
                    activeQuery.isBlank() -> !radarGridState.canScrollBackward
                    else -> !searchListState.canScrollBackward
                }
            },
            allowPostScrollCollapse = isQqSearchContent,
            resetKey = Triple(
                classicalLinkMode || searchSelectionMode,
                activeQuery,
                ui.defaultSearchMode
            ),
            onCollapseStart = { focusManager.clearFocus() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            header = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        Modifier
                            .widthIn(max = 1040.dp)
                            .fillMaxWidth()
                            .padding(horizontal = searchPanelHorizontalPadding, vertical = 8.dp)
                    ) {
                if (classical) {
                    moe.ouom.neriplayer.ui.component.classical.MovCoachHintBanner(
                        hintKey = "explore_aggregate_v1",
                        text = stringResource(R.string.mov_explore_search_tip),
                        active = !classicalLinkMode,
                        durationMs = 6_500L,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    ClassicalSearchField(
                        query = activeQuery,
                        linkMode = classicalLinkMode,
                        onValueChange = ::changeActiveQuery,
                        onClear = {
                            changeActiveQuery("")
                            vm.search("")
                        },
                        onSubmit = { submitExploreSearch() },
                        modifier = if (classicalLinkMode) Modifier.focusRequester(linkFocusRequester) else Modifier
                    )
                    if (classicalLinkMode) {
                        Text(
                            text = stringResource(R.string.explore_link_input_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    } else {
                        ClassicalSearchSourceBar(
                            mode = ui.defaultSearchMode,
                            neteaseType = ui.selectedNeteaseSearchType,
                            youtubeAvailable = youtubeEnabled,
                            enabledSources = enabledSources,
                            onSelectMode = { selectClassicalSearchMode(it) },
                            onSelectNeteaseType = { type ->
                                vm.setClassicalSearchScope(
                                    mode = ui.defaultSearchMode,
                                    neteaseType = type,
                                    aggregateSources = ui.aggregatePreferredSources
                                )
                            },
                            onOpenAggregateFilter = {
                                focusManager.clearFocus()
                                showClassicalScope = true
                            },
                            qqKind = qqSearchKind,
                            onSelectQqKind = { nextKind ->
                                if (qqSearchKind != nextKind) {
                                    qqSearchKind = nextKind
                                    exitSearchSelection()
                                }
                            }
                        )
                        val expansions = ui.visibleSearchExpansions(activeQuery)
                        if (expansions.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.classical_search_expanded),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                androidx.compose.runtime.key(ui.searchKeyword, ui.aggregate.keyword) {
                                    Text(
                                        expansions.joinToString("  ·  "),
                                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            onSearchQueryChange(it)
                        },
                        label = {
                            Text(
                                stringResource(
                                    if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
                                        R.string.explore_link_input_label
                                    } else {
                                        R.string.search_keyword
                                    }
                                )
                            )
                        },
                        placeholder = {
                            if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION && !ui.aggregateEnabled) {
                                Text(stringResource(R.string.explore_link_input_placeholder))
                            }
                        },
                        leadingIcon = { Icon(Icons.Default.Search, "Search") },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                HapticIconButton(onClick = {
                                    onSearchQueryChange("")
                                    vm.search("")
                                }) { Icon(Icons.Default.Clear, "Clear") }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            submitExploreSearch()
                        }),
                        singleLine = true,
                        shape = ExploreSearchFieldShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ExploreSearchHistoryRow(
                    history = visibleSearchHistory,
                    visible = shouldShowSearchHistory,
                    query = activeQuery,
                    onHistoryClick = { item -> submitExploreSearch(item) },
                    onClearHistory = {
                        lastRecordedSearchKeyword = null
                        pendingSearchHistoryRecord = null
                        scope.launch { searchHistoryRepository.clear() }
                    }
                )
                if (!classical) {
                    if (ui.selectedSearchSource == SearchSource.LINK_RECOGNITION) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.explore_link_input_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Official retains the upstream source tabs and content type bar.
                    if (!ui.aggregateEnabled && orderedSearchSources.size > 1) {
                        AdvancedGlassSurface(
                            role = AdvancedGlassRole.ScreenTopTab,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ExplorePrimaryTabShape),
                            shape = ExplorePrimaryTabShape
                        ) {
                            PrimaryScrollableTabRow(
                                selectedTabIndex = safePageIndex(
                                    pagerState.currentPage,
                                    orderedSearchSources.size
                                ),
                                edgePadding = 0.dp,
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.primary
                            ) {
                                orderedSearchSources.forEachIndexed { index, source ->
                                    Tab(
                                        selected = safePageIndex(
                                            pagerState.currentPage,
                                            orderedSearchSources.size
                                        ) == index,
                                        onClick = {
                                            scope.launch {
                                                pagerState.animateScrollToPage(index)
                                            }
                                        },
                                        text = {
                                            Text(
                                                text = searchSourceLabel(source),
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (!ui.aggregateEnabled) {
                        ExploreSearchTypeBar(
                            source = searchTypeBarSource,
                            selectedNeteaseSearchType = ui.selectedNeteaseSearchType,
                            selectedYouTubeSearchType = ui.selectedYouTubeMusicSearchType,
                            onNeteaseSearchTypeClick = vm::setNeteaseSearchType,
                            onYouTubeSearchTypeClick = vm::setYouTubeMusicSearchType,
                            selectedAlpha = tagChipSelectedAlpha,
                            unselectedAlpha = tagChipUnselectedAlpha,
                            borderAlpha = tagChipBorderAlpha
                        )
                    }
                }
            }
                }
            },
            content = {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

            // Single-source and aggregate use one row action. The play icon bypasses it.
            val handleSearchSongClick: (SongItem, List<SongItem>, Int) -> Unit =
                { song, results, songListIndex ->
                    moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.markPlaybackClickStart()
                    if (classical) classicalPartLookup?.cancel()
                    val action = exploreSongTapAction(song, classical)
                    if (action == ExploreSongTapAction.PLAY_PRESERVING_QUEUE) {
                        onSongPlayPreservingQueue(song)
                    } else if (action == ExploreSongTapAction.PLAY_RESULTS) {
                        onSongClick(results, songListIndex)
                    } else {
                        val request = PlayerManager.playbackRequestToken
                        val lookupSource = ui.selectedSearchSource
                        val lookupAggregate = ui.aggregateEnabled
                        val lookup = scope.launch {
                            try {
                                val bvid = if (classical) song.biliBvidOrNull() else null
                                val cached = bvid?.let(sharedBiliVideoInfoCache::get)
                                    ?.takeIf { it.aid == song.id && it.pages.isNotEmpty() }
                                val info = cached ?: vm.getVideoInfoByAvid(song.id)
                                ensureActive()
                                val live = vm.uiState.value
                                if (request != PlayerManager.playbackRequestToken) return@launch
                                if (classical && (live.selectedSearchSource != lookupSource ||
                                    live.aggregateEnabled != lookupAggregate)
                                ) return@launch
                                if (classical && cached == null && info.aid == song.id &&
                                    (bvid == null || bvid == info.bvid) &&
                                    info.bvid.isNotBlank() && info.pages.isNotEmpty() &&
                                    sharedBiliVideoInfoCache.get(info.bvid) == null
                                ) {
                                    sharedBiliVideoInfoCache.put(info.bvid, info)
                                }
                                val pageCount = if (classical && (info.aid != song.id ||
                                    (bvid != null && bvid != info.bvid))
                                ) 0 else info.pages.size
                                when (exploreSongTapAction(song, classical, pageCount)) {
                                    ExploreSongTapAction.PLAY_RESULTS -> onSongClick(results, songListIndex)
                                    ExploreSongTapAction.PLAY_PRESERVING_QUEUE ->
                                        onSongPlayPreservingQueue(song)
                                    ExploreSongTapAction.PICK_BILI_PART -> {
                                        partsInfo = info
                                        clickedSongCoverUrl = song.coverUrl ?: ""
                                        showPartsSheet = true
                                    }
                                    ExploreSongTapAction.BILI_PARTS_UNAVAILABLE ->
                                        snackbarHostState.showNeriSnackbar(
                                            composeResources.getString(R.string.bili_get_parts_failed)
                                        )
                                    ExploreSongTapAction.RESOLVE_BILI_PARTS -> Unit
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (e: Exception) {
                                NPLogger.e("ExploreScreen", composeResources.getString(R.string.search_error), e)
                                if (classical) snackbarHostState.showNeriSnackbar(
                                    composeResources.getString(R.string.bili_get_parts_failed)
                                )
                            }
                        }
                        if (classical) classicalPartLookup = lookup
                    }
                }

            if (ui.selectedSearchSource == SearchSource.QQ && !ui.aggregateEnabled) {
                QqBrowser(
                    query = ui.searchKeyword, bottom = exploreSearchResultsBottomPadding(miniPlayerHeight),
                    modifier = Modifier.weight(1f).fillMaxWidth().then(classicalSwipeModifier),
                    onPlay = onSongClick, onSearchPlay = ::playSearchResultNow, onNext = onSongPlayNext, onQueue = onSongAddToQueueEnd,
                    favoriteKeys = favoriteSongKeys, ready = localPlaylistsReady,
                    onFavorite = { song ->
                        scope.launchLocalPlaylistMutation("toggleFavoriteFromQQ") {
                            if (FavoritesPlaylist.firstOrNull(repo.playlists.value, context)?.songs?.any { it.sameIdentityAs(song) } == true)
                                repo.removeFromFavorites(song)
                            else repo.addToFavorites(song)
                        }
                    },
                    initialSinger = pendingQqSinger,
                    onConsumeInitialSinger = { pendingQqSinger = null },
                    selectedKind = if (classical) qqSearchKind else null,
                    onKindChange = if (classical) ({ nextKind ->
                        if (qqSearchKind != nextKind) {
                            qqSearchKind = nextKind
                            exitSearchSelection()
                        }
                    }) else null,
                    showInlineKindBar = !classical,
                    selectionMode = classical && searchSelectionMode,
                    selectedKeys = selectedSearchSongKeys,
                    onToggleSelect = ::toggleSearchSong,
                    onLongPressSong = if (classical) (::startSearchSelection) else null,
                    onCollectToPlaylist = { song -> collectSongTarget = song },
                    onSelectableSongsChanged = { qqSelectableSongs = it },
                    emptyQueryContent = if (classical && !classicalLinkMode && enabledSources.bilibili) {
                        {
                            ClassicalExploreForYouSection(
                                accountMid = updatesState.account,
                                radar = radarState,
                                gridState = radarGridState,
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = exploreSearchResultsBottomPadding(miniPlayerHeight)
                                ),
                                onRefreshRadar = { updatesVm?.refreshRadar() },
                                onLoginBili = { exploreBiliLoginOpen = true },
                                onPlayAll = {
                                    if (radarState.videos.isNotEmpty()) {
                                        onSongClick(
                                            radarState.videos.map { it.toBiliVideoItem().toSongItem() },
                                            0
                                        )
                                    }
                                },
                                onVideoClick = { video ->
                                    val songs = radarState.videos.map { it.toBiliVideoItem().toSongItem() }
                                    val index = radarState.videos.indexOfFirst { it.bvid == video.bvid }.coerceAtLeast(0)
                                    val clickedSong = songs.getOrNull(index) ?: video.toBiliVideoItem().toSongItem()
                                    handleSearchSongClick(clickedSong, songs, index)
                                },
                                onSearchQuery = { q -> submitExploreSearch(q) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        null
                    }
                )
            } else if (classical && activeQuery.isBlank() && !classicalLinkMode) {
                if (enabledSources.bilibili) {
                val listModifier = Modifier.weight(1f).fillMaxWidth().then(classicalSwipeModifier)
                ClassicalExploreForYouSection(
                    accountMid = updatesState.account,
                    radar = radarState,
                    gridState = radarGridState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = exploreSearchResultsBottomPadding(miniPlayerHeight)
                    ),
                    onRefreshRadar = { updatesVm?.refreshRadar() },
                    onLoginBili = { exploreBiliLoginOpen = true },
                    onPlayAll = {
                        if (radarState.videos.isNotEmpty()) {
                            onSongClick(
                                radarState.videos.map { it.toBiliVideoItem().toSongItem() },
                                0
                            )
                        }
                    },
                    onVideoClick = { video ->
                        val songs = radarState.videos.map { it.toBiliVideoItem().toSongItem() }
                        val index = radarState.videos.indexOfFirst { it.bvid == video.bvid }.coerceAtLeast(0)
                        val clickedSong = songs.getOrNull(index) ?: video.toBiliVideoItem().toSongItem()
                        handleSearchSongClick(clickedSong, songs, index)
                    },
                    onSearchQuery = { q -> submitExploreSearch(q) },
                    modifier = listModifier
                )
                } else {
                    Spacer(Modifier.weight(1f).fillMaxWidth())
                }
            } else if (classical && ui.aggregateEnabled) {
                val listModifier = Modifier.weight(1f).fillMaxWidth().then(classicalSwipeModifier)
                ClassicalAggregateSearchResults(
                    aggregate = ui.aggregate,
                    unified = unified,
                    state = searchListState,
                    onRequestPage = vm::requestNextAggregatePage,
                    onSongTap = handleSearchSongClick,
                    onPlaySong = ::playSearchResultNow,
                    onNext = onSongPlayNext,
                    onQueueEnd = onSongAddToQueueEnd,
                    onYouTubeCreatorClick = onYouTubeCreatorClick,
                    onViewNeteaseAlbum = { song ->
                        scope.launch {
                            val album = try {
                                resolveNeteaseAlbum(song)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                NPLogger.e("ExploreScreen", "解析网易云专辑失败", e)
                                null
                            }
                            if (album != null) {
                                onNeteaseAlbumClick(album)
                            } else {
                                snackbarHostState.showNeriSnackbar(
                                    composeResources.getString(R.string.music_get_detail_failed)
                                )
                            }
                        }
                    },
                    onViewNeteaseArtist = { song ->
                        scope.launch {
                            val artists = try {
                                resolveNeteaseArtistsForNavigation(song)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                NPLogger.e("ExploreScreen", "解析网易云歌手失败", e)
                                emptyList()
                            }
                            when (artists.size) {
                                0 -> snackbarHostState.showNeriSnackbar(
                                    composeResources.getString(R.string.artist_not_available)
                                )
                                1 -> onNeteaseArtistClick(artists.first())
                                else -> exploreArtistPickerCandidates = artists
                            }
                        }
                    },
                    onViewQqArtist = if (enabledSources.qq) {
                        { song ->
                            scope.launch {
                                val singers = try {
                                    val mid = song.audioId.orEmpty()
                                    if (mid.isNotBlank()) moe.ouom.neriplayer.core.api.qq.QqMusic.resolveSingers(mid)
                                    else emptyList()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    NPLogger.e("ExploreScreen", "解析 QQ 音乐歌手失败", e)
                                    emptyList()
                                }
                                val first = singers.firstOrNull()
                                if (first != null) {
                                    pendingQqSinger = first
                                    vm.setClassicalSearchScope(
                                        mode = ClassicalDefaultSearchMode.QQ,
                                        neteaseType = ui.selectedNeteaseSearchType,
                                        aggregateSources = ui.aggregatePreferredSources
                                    )
                                } else {
                                    snackbarHostState.showNeriSnackbar(
                                        composeResources.getString(R.string.artist_not_available)
                                    )
                                }
                            }
                        }
                    } else null,
                    onToggleUnifiedMode = vm::toggleAggregateUnifiedMode,
                    onRetryCooldownSource = vm::retryCooldownAggregateSource,
                    onOpenBiliParts = { song, query ->
                        aggregatePartsSong = song
                        aggregatePartsQuery = query
                    },
                    onCollectToPlaylist = { song ->
                        collectSongTarget = song
                    },
                    modifier = listModifier,
                    selectionMode = searchSelectionMode,
                    selectedKeys = selectedSearchSongKeys,
                    onToggleSelect = ::toggleSearchSong,
                    onLongPressSong = ::startSearchSelection,
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !ClassicalLowPower.enabled,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(classicalSwipeModifier)
                ) { page ->
                    val currentSource = orderedSearchSources.getOrNull(page)
                        ?: return@HorizontalPager
                if (if (classical) activeQuery.isNotBlank() else activeQuery.isNotEmpty()) {
                    if (shouldRenderExploreSearchResults(page, pagerState.currentPage) &&
                        currentSource == ui.selectedSearchSource
                    ) {
                        when {
                            ui.searching -> {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(bottom = miniPlayerHeight),
                                    Alignment.Center
                                ) { CircularProgressIndicator() }
                            }
                            ui.searchError != null -> {
                                val error = requireNotNull(ui.searchError)
                                if (classical) {
                                    ClassicalSearchFeedback(
                                        message = error,
                                        onRetry = { submitExploreSearch() }
                                    )
                                } else {
                                    Box(
                                        Modifier.fillMaxSize().padding(bottom = miniPlayerHeight),
                                        Alignment.Center
                                    ) { Text(error, color = MaterialTheme.colorScheme.error) }
                                }
                            }
                            ui.searchKeyword.isBlank() -> Box(Modifier.fillMaxSize())
                            ui.searchItems.isEmpty() -> {
                                val message = stringResource(R.string.search_no_result)
                                if (classical) {
                                    ClassicalSearchFeedback(message)
                                } else {
                                    Box(
                                        Modifier.fillMaxSize().padding(bottom = miniPlayerHeight),
                                        Alignment.Center
                                    ) { Text(message) }
                                }
                            }
                            else -> {
                                LazyColumn(
                                    state = searchListState,
                                    contentPadding = PaddingValues(
                                        start = searchResultHorizontalPadding,
                                        end = searchResultHorizontalPadding,
                                        top = 8.dp,
                                        bottom = exploreSearchResultsBottomPadding(miniPlayerHeight)
                                    ),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                itemsIndexed(
                                    items = ui.searchItems,
                                    key = { _, item -> item.stableKey }
                                ) { index, item ->
                                    when (item) {
                                        is ExploreSearchResult.Song -> {
                                            val song = item.song
                                            val songListIndex = ui.searchResults.indexOfFirst {
                                                it.stableKey() == song.stableKey()
                                            }.takeIf { it >= 0 } ?: index
                                            val isFavoriteSong = favoriteSongKeys.contains(song.stableKey())
                                            SongRow(
                                                index = index + 1,
                                                song = song,
                                                isFavorite = isFavoriteSong,
                                                favoriteActionEnabled = localPlaylistsReady,
                                                offlineMode = offlineMode,
                                                classicalResult = classical,
                                                selectionMode = classical && searchSelectionMode,
                                                selected = classical && searchSelectionMode && song.stableKey() in selectedSearchSongKeys,
                                                onLongPress = if (classical) ({ startSearchSelection(song) }) else null,
                                                snackbarHostState = snackbarHostState,
                                                onClick = {
                                                    if (classical && searchSelectionMode) {
                                                        toggleSearchSong(song)
                                                    } else {
                                                        handleSearchSongClick(song, ui.searchResults, songListIndex)
                                                    }
                                                },
                                                onPlayNow = { playSearchResultNow(song) },
                                                onPlayNext = { onSongPlayNext(song) },
                                                onAddToQueueEnd = { onSongAddToQueueEnd(song) },
                                                onViewNeteaseAlbum = if (isNeteaseAlbumNavigationSource(song)) {
                                                    {
                                                        scope.launch {
                                                            val album = try {
                                                                resolveNeteaseAlbum(song)
                                                            } catch (e: CancellationException) {
                                                                throw e
                                                            } catch (e: Exception) {
                                                                NPLogger.e("ExploreScreen", "解析网易云专辑失败", e)
                                                                null
                                                            }
                                                            if (album != null) {
                                                                onNeteaseAlbumClick(album)
                                                            } else {
                                                                snackbarHostState.showNeriSnackbar(
                                                                    composeResources.getString(R.string.music_get_detail_failed)
                                                                )
                                                            }
                                                        }
                                                    }
                                                } else null,
                                                onViewNeteaseArtist = if (isNeteaseArtistNavigationSource(song)) {
                                                    {
                                                        scope.launch {
                                                            val artists = try {
                                                                resolveNeteaseArtistsForNavigation(song)
                                                            } catch (e: CancellationException) {
                                                                throw e
                                                            } catch (e: Exception) {
                                                                NPLogger.e("ExploreScreen", "解析网易云歌手失败", e)
                                                                emptyList()
                                                            }
                                                            when (artists.size) {
                                                                0 -> snackbarHostState.showNeriSnackbar(
                                                                    composeResources.getString(R.string.artist_not_available)
                                                                )
                                                                1 -> onNeteaseArtistClick(artists.first())
                                                                else -> exploreArtistPickerCandidates = artists
                                                            }
                                                        }
                                                    }
                                                } else null,
                                                onDownload = {
                                                    GlobalDownloadManager.startDownload(context, song)
                                                    scope.launch {
                                                        snackbarHostState.showNeriSnackbar(
                                                            composeResources.getString(
                                                                R.string.download_starting,
                                                                song.displayName()
                                                            )
                                                        )
                                                    }
                                                },
                                                onToggleFavorite = {
                                                    if (localPlaylistsReady) {
                                                        scope.launchLocalPlaylistMutation(
                                                            "toggleFavoriteFromExplore"
                                                        ) {
                                                            val isFavoriteAtAction = FavoritesPlaylist
                                                                .firstOrNull(repo.playlists.value, context)
                                                                ?.songs
                                                                ?.any { it.sameIdentityAs(song) } == true
                                                            if (isFavoriteAtAction) {
                                                                repo.removeFromFavorites(song)
                                                            } else {
                                                                repo.addToFavorites(song)
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        is ExploreSearchResult.Album -> {
                                            NeteaseAlbumSearchRow(item, offlineMode) {
                                                onNeteaseAlbumClick(item.album)
                                            }
                                        }
                                        is ExploreSearchResult.Playlist -> {
                                            NeteasePlaylistSearchRow(
                                                playlist = item.playlist,
                                                offlineMode = offlineMode,
                                                onClick = { onPlay(item.playlist) }
                                            )
                                        }
                                        is ExploreSearchResult.YouTubePlaylist -> {
                                            YouTubePlaylistSearchRow(
                                                playlist = item.playlist,
                                                offlineMode = offlineMode,
                                                onClick = { onYouTubeMusicPlaylistClick(item.playlist) }
                                            )
                                        }
                                        is ExploreSearchResult.BilibiliPlaylist -> {
                                            BiliPlaylistSearchRow(
                                                playlist = item.playlist,
                                                offlineMode = offlineMode,
                                                onClick = { onBiliPlaylistClick(item.playlist) }
                                            )
                                        }
                                        is ExploreSearchResult.Artist -> {
                                            NeteaseArtistSearchRow(
                                                result = item.result,
                                                offlineMode = offlineMode,
                                                onClick = { onNeteaseArtistClick(item.result.artist) }
                                            )
                                        }
                                        is ExploreSearchResult.NeteasePodcast -> {
                                            NeteasePodcastSearchRow(
                                                podcast = item.podcast,
                                                offlineMode = offlineMode,
                                                onClick = { vm.openNeteasePodcast(item.podcast) }
                                            )
                                        }
                                        is ExploreSearchResult.NeteaseEpisode -> {
                                            val playable = item.episode.playableSong
                                            if (playable != null) {
                                                val songListIndex = ui.searchResults.indexOfFirst {
                                                    it.stableKey() == playable.stableKey()
                                                }.takeIf { it >= 0 } ?: 0
                                                val isFavoriteSong = favoriteSongKeys.contains(playable.stableKey())
                                                SongRow(
                                                    index = index + 1,
                                                    song = playable,
                                                    isFavorite = isFavoriteSong,
                                                    favoriteActionEnabled = localPlaylistsReady,
                                                    offlineMode = offlineMode,
                                                    classicalResult = classical,
                                                    selectionMode = classical && searchSelectionMode,
                                                    selected = classical && searchSelectionMode && playable.stableKey() in selectedSearchSongKeys,
                                                    onLongPress = if (classical) ({ startSearchSelection(playable) }) else null,
                                                    snackbarHostState = snackbarHostState,
                                                    onClick = {
                                                        if (classical && searchSelectionMode) {
                                                            toggleSearchSong(playable)
                                                        } else {
                                                            handleSearchSongClick(playable, ui.searchResults, songListIndex)
                                                        }
                                                    },
                                                    onPlayNow = { onSongPlayPreservingQueue(playable) },
                                                    onPlayNext = { onSongPlayNext(playable) },
                                                    onAddToQueueEnd = { onSongAddToQueueEnd(playable) },
                                                    onDownload = {
                                                        GlobalDownloadManager.startDownload(context, playable)
                                                        scope.launch {
                                                            snackbarHostState.showNeriSnackbar(
                                                                composeResources.getString(
                                                                    R.string.download_starting,
                                                                    playable.displayName()
                                                                )
                                                            )
                                                        }
                                                    },
                                                    onToggleFavorite = {
                                                        if (localPlaylistsReady) {
                                                            scope.launchLocalPlaylistMutation(
                                                                "toggleFavoriteEpisodeFromExplore"
                                                            ) {
                                                                val isFavoriteAtAction = FavoritesPlaylist
                                                                    .firstOrNull(repo.playlists.value, context)
                                                                    ?.songs
                                                                    ?.any { it.sameIdentityAs(playable) } == true
                                                                if (isFavoriteAtAction) {
                                                                    repo.removeFromFavorites(playable)
                                                                } else {
                                                                    repo.addToFavorites(playable)
                                                                }
                                                            }
                                                        }
                                                    }
                                                )
                                            } else {
                                                NeteaseEpisodeRow(item.episode, offlineMode) {
                                                    runCatching { uriHandler.openUri(item.episode.officialUrl) }
                                                        .onFailure {
                                                            scope.launch {
                                                                snackbarHostState.showSnackbar(composeResources.getString(R.string.explore_episode_link_failed))
                                                            }
                                                        }
                                                }
                                            }
                                        }
                                        is ExploreSearchResult.YouTubeCreator -> {
                                            YouTubeCreatorSearchRow(
                                                creator = item.creator,
                                                offlineMode = offlineMode,
                                                onClick = { onYouTubeCreatorClick(item.creator) }
                                            )
                                        }
                                        is ExploreSearchResult.Notice -> {
                                            ExploreSearchNoticeRow(item)
                                        }
                                    }
                                }
                                if (ui.searchLoadingMore) {
                                    item(key = "search-loading-more") {
                                        SearchLoadingMoreRow()
                                    }
                                } else if (ui.searchLoadMoreError != null) {
                                    item(key = "search-load-more-error") {
                                        SearchLoadMoreErrorRow(
                                            error = ui.searchLoadMoreError!!,
                                            onRetry = vm::loadMoreSearchResults
                                        )
                                    }
                                }
                                }
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                } else {
                    when (currentSource) {
                        SearchSource.NETEASE -> {
                            if (classical) {
                                Box(Modifier.fillMaxSize())
                            } else {
                                NeteaseDefaultContent(
                                    gridState = gridState,
                                    ui = ui,
                                    tagKeys = tagKeys,
                                    tagLabels = tagLabels,
                                    favoriteKeys = favoriteKeys,
                                    vm = vm,
                                    onPlay = onPlay,
                                    tagChipSelectedAlpha = tagChipSelectedAlpha,
                                    tagChipUnselectedAlpha = tagChipUnselectedAlpha,
                                    tagChipBorderAlpha = tagChipBorderAlpha,
                                    isTabletLayout = isTabletLayout
                                )
                            }
                        }
                        SearchSource.BILIBILI -> {
                            if (classical) {
                                Box(Modifier.fillMaxSize())
                            } else {
                                Box(Modifier.fillMaxSize(), Alignment.Center) {
                                    Text(stringResource(R.string.explore_bili_desc), style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                        SearchSource.YOUTUBE_MUSIC -> {
                            YouTubeMusicExploreContent(
                                ui = ui,
                                vm = vm,
                                onClick = onYouTubeMusicPlaylistClick,
                                offlineMode = offlineMode,
                                isTabletLayout = isTabletLayout,
                                gridState = youtubeGridState
                            )
                        }
                        SearchSource.QQ -> Unit
                        SearchSource.LINK_RECOGNITION -> {
                            if (classical) {
                                ClassicalSearchFeedback(stringResource(R.string.explore_link_recognition_placeholder))
                            } else Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.explore_link_recognition_placeholder),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
            }
                }
            }
        )
    }

    if (classical && showClassicalScope && !classicalLinkMode) {
        ClassicalSearchScopeSheet(
            mode = ui.defaultSearchMode,
            neteaseType = ui.selectedNeteaseSearchType,
            preferredSources = ui.aggregatePreferredSources,
            youtubeAvailable = youtubeEnabled,
            enabledSources = enabledSources,
            onDismiss = { showClassicalScope = false },
            onApply = { mode, type, sources ->
                showClassicalScope = false
                vm.setClassicalSearchScope(mode, type, sources)
            },
            onOpenLink = {
                showClassicalScope = false
                linkQuery = ""
                vm.selectClassicalLinkRecognition()
            }
        )
    }

    aggregatePartsSong?.let { targetSong ->
        moe.ouom.neriplayer.ui.component.classical.BiliVideoPartsSheet(
            song = targetSong,
            initialQuery = aggregatePartsQuery,
            onPlaySelection = ::playSearchList,
            onDismiss = { aggregatePartsSong = null },
            onPlay = { part ->
                aggregatePartsSong = null
                playSearchResultNow(part)
            },
            snackbarHostState = snackbarHostState,
            feedbackScope = scope,
        )
    }

    collectSongTarget?.let { targetSong ->
        moe.ouom.neriplayer.ui.component.classical.BiliCollectToPlaylistSheet(
            song = targetSong,
            playlists = allLocalPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            repository = repo,
            snackbarHostState = snackbarHostState,
            feedbackScope = scope,
            onDismissRequest = { collectSongTarget = null },
        )
    }

    if (showPartsSheet && partsInfo != null) {
        val currentPartsInfo = partsInfo!!
        BackHandler(enabled = partsSelectionMode) { exitPartsSelection() }
        ModalBottomSheet(
            onDismissRequest = {
                showPartsSheet = false
                exitPartsSelection()
            },
            sheetState = partsSheetState,
            sheetGesturesEnabled = false
        ) {
            Column(
                Modifier
                    .bottomSheetScrollGuard()
                    .padding(bottom = 12.dp)
            ) {
                AnimatedVisibility(visible = partsSelectionMode) {
                    val allSelected = selectedParts.size == currentPartsInfo.pages.size
                    TopAppBar(
                    title = {
                        Text(
                            pluralStringResource(
                                R.plurals.common_selected_count,
                                selectedParts.size,
                                selectedParts.size
                            )
                        )
                    },
                        navigationIcon = {
                            HapticIconButton(onClick = { exitPartsSelection() }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.explore_exit_selection))
                            }
                        },
                        actions = {
                            HapticIconButton(onClick = {
                                selectedParts = if (allSelected) {
                                    emptySet()
                                } else {
                                    currentPartsInfo.pages.map { it.page }.toSet()
                                }
                            }) {
                                Icon(
                                    imageVector = if (allSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                    contentDescription = if (allSelected) stringResource(R.string.explore_deselect_all) else stringResource(R.string.explore_select_all)
                                )
                            }
                            val selectedSongs = remember(currentPartsInfo, selectedParts, clickedSongCoverUrl) {
                                moe.ouom.neriplayer.core.classical.queue.buildBiliVideoPartSongs(
                                    currentPartsInfo, clickedSongCoverUrl
                                ).filterIndexed { i, _ -> currentPartsInfo.pages[i].page in selectedParts }
                            }
                            SelectionQueueMenu(selectedSongs, ::playSearchList) {
                                exitPartsSelection()
                                showPartsSheet = false
                            }
                            HapticIconButton(
                                onClick = {
                                    if (selectedParts.isNotEmpty()) {
                                        scope.launch { partsSheetState.hide() }.invokeOnCompletion {
                                            if (!partsSheetState.isVisible) {
                                                showPartsSheet = false
                                                showExportSheet = true
                                            }
                                        }
                                    }
                                },
                                enabled = selectedParts.isNotEmpty()
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = stringResource(R.string.explore_export_to_playlist))
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                    )
                }

                AnimatedVisibility(visible = !partsSelectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (classical) stringResource(R.string.classical_all_parts) else currentPartsInfo.title,
                            style = if (classical) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp),
                            maxLines = if (classical) 1 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        HapticIconButton(
                            onClick = {
                                partsSelectionMode = true
                                selectedParts = emptySet()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                contentDescription = stringResource(R.string.explore_export_to_playlist)
                            )
                        }
                    }
                }
                HorizontalDivider()

                LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                    if (classical && !partsSelectionMode) item(key = "parts-upload-title") {
                        Text(
                            text = currentPartsInfo.title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                    itemsIndexed(currentPartsInfo.pages, key = { _, page -> page.page }) { index, page ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (partsSelectionMode) {
                                            selectedParts = if (selectedParts.contains(page.page)) {
                                                selectedParts - page.page
                                            } else {
                                                selectedParts + page.page
                                            }
                                        } else {
                                            onPlayParts(currentPartsInfo, index, clickedSongCoverUrl)
                                            scope.launch { partsSheetState.hide() }.invokeOnCompletion {
                                                if (!partsSheetState.isVisible) showPartsSheet = false
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        if (!partsSelectionMode) {
                                            partsSelectionMode = true
                                            selectedParts = setOf(page.page)
                                        }
                                    }
                                )
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (partsSelectionMode) {
                                Checkbox(
                                    checked = selectedParts.contains(page.page),
                                    onCheckedChange = {
                                        selectedParts = if (selectedParts.contains(page.page)) {
                                            selectedParts - page.page
                                        } else {
                                            selectedParts + page.page
                                        }
                                    }
                                )
                                Spacer(Modifier.width(16.dp))
                            }
                            Text(
                                text = "P${page.page}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(48.dp)
                            )
                            Text(
                                text = currentPartsInfo.pageTitle(page),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (!partsSelectionMode && currentPartsInfo.pages.size > 1) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                selectedParts = currentPartsInfo.pages.map { it.page }.toSet()
                                scope.launch { partsSheetState.hide() }.invokeOnCompletion {
                                    if (!partsSheetState.isVisible) {
                                        showPartsSheet = false
                                        showExportSheet = true
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.mov_collect_all))
                        }
                    }
                }
            }
        }
    }

    val selectedPodcast = ui.selectedPodcast
    if (selectedPodcast != null) {
        val podcastSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = vm::dismissNeteasePodcast,
            sheetState = podcastSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .bottomSheetScrollGuard()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = selectedPodcast.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (selectedPodcast.djName.isNotBlank()) {
                    Text(
                        text = selectedPodcast.djName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                when {
                    ui.podcastProgramsLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    ui.podcastProgramsError != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = ui.podcastProgramsError!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            TextButton(onClick = vm::retryNeteasePodcast) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                    ui.podcastPrograms.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(stringResource(R.string.explore_podcast_empty))
                        }
                    }
                    else -> {
                        val playablePrograms = remember(ui.podcastPrograms) {
                            ui.podcastPrograms.mapNotNull { it.playableSong }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(
                                items = ui.podcastPrograms,
                                key = { _, episode -> episode.id }
                            ) { idx, episode ->
                                val playable = episode.playableSong
                                if (playable != null) {
                                    val isFavoriteEpisode = favoriteSongKeys.contains(playable.stableKey())
                                    val playableIndex = playablePrograms.indexOfFirst {
                                        it.stableKey() == playable.stableKey()
                                    }.takeIf { it >= 0 } ?: 0
                                    SongRow(
                                        index = idx + 1,
                                        song = playable,
                                        isFavorite = isFavoriteEpisode,
                                        favoriteActionEnabled = localPlaylistsReady,
                                        offlineMode = offlineMode,
                                        snackbarHostState = snackbarHostState,
                                        onClick = {
                                            if (classical) playSearchResultNow(playable) else onSongClick(playablePrograms, playableIndex)
                                            vm.dismissNeteasePodcast()
                                        },
                                        onPlayNow = {
                                            onSongPlayPreservingQueue(playable)
                                            vm.dismissNeteasePodcast()
                                        },
                                        onPlayNext = { onSongPlayNext(playable) },
                                        onAddToQueueEnd = { onSongAddToQueueEnd(playable) },
                                        onDownload = {
                                            GlobalDownloadManager.startDownload(context, playable)
                                        },
                                        onToggleFavorite = {
                                            if (localPlaylistsReady) {
                                                scope.launchLocalPlaylistMutation(
                                                    "togglePodcastFavoriteFromExplore"
                                                ) {
                                                    val isFav = FavoritesPlaylist
                                                        .firstOrNull(repo.playlists.value, context)
                                                        ?.songs
                                                        ?.any { it.sameIdentityAs(playable) } == true
                                                    if (isFav) {
                                                        repo.removeFromFavorites(playable)
                                                    } else {
                                                        repo.addToFavorites(playable)
                                                    }
                                                }
                                            }
                                        }
                                    )
                                } else {
                                    NeteaseEpisodeRow(episode, offlineMode) {
                                        runCatching { uriHandler.openUri(episode.officialUrl) }
                                            .onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(composeResources.getString(R.string.explore_episode_link_failed))
                                                }
                                            }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (exploreArtistPickerCandidates.isNotEmpty()) {
        NeteaseArtistPickerSheet(
            artists = exploreArtistPickerCandidates,
            onDismiss = { exploreArtistPickerCandidates = emptyList() },
            onSelect = { artist ->
                exploreArtistPickerCandidates = emptyList()
                onNeteaseArtistClick(artist)
            }
        )
    }

    if (showSearchExportSheet) {
        val songsToExport = selectedSearchSongs
        PlaylistExportSheet(
            title = stringResource(R.string.playlist_export_to_local),
            playlists = allLocalPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            selectedCount = songsToExport.size,
            onDismissRequest = {
                showSearchExportSheet = false
            },
            onCreateAndExport = { name ->
                if (songsToExport.isEmpty()) return@PlaylistExportSheet
                scope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromExploreSearch",
                    onResult = { result ->
                        scope.showPlaylistBatchExportCreatedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            result = result
                        )
                    }
                ) {
                    repo.createPlaylistWithSongs(name, songsToExport)
                }
                showSearchExportSheet = false
                exitSearchSelection()
            },
            onExportToPlaylist = { playlist ->
                if (songsToExport.isEmpty()) return@PlaylistExportSheet
                scope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromExploreSearch",
                    onResult = { result ->
                        scope.showPlaylistBatchExportAddedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            targetPlaylistId = playlist.id,
                            targetPlaylistName = playlist.name,
                            result = result
                        )
                    }
                ) {
                    repo.addSongsToPlaylistWithResult(playlist.id, songsToExport)
                }
                showSearchExportSheet = false
                exitSearchSelection()
            }
        )
    }

    if (showExportSheet) {
        PlaylistExportSheet(
            title = stringResource(R.string.playlist_export_to_local),
            playlists = allLocalPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            selectedCount = selectedParts.size,
            skipConfirmation = true,
            onDismissRequest = {
                showExportSheet = false
                exitPartsSelection()
            },
            onCreateAndExport = { name ->
                val songs = partsInfo!!.pages
                    .filter { selectedParts.contains(it.page) }
                    .map { page -> vm.toSongItem(page, partsInfo!!, clickedSongCoverUrl) }
                scope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromExplore",
                    onResult = { result ->
                        scope.showPlaylistBatchExportCreatedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            result = result
                        )
                    }
                ) {
                    repo.createPlaylistWithSongs(name, songs)
                }
                exitPartsSelection()
            },
            onExportToPlaylist = { playlist ->
                val songs = partsInfo!!.pages
                    .filter { selectedParts.contains(it.page) }
                    .map { page -> vm.toSongItem(page, partsInfo!!, clickedSongCoverUrl) }
                scope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromExplore",
                    onResult = { result ->
                        scope.showPlaylistBatchExportAddedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            targetPlaylistId = playlist.id,
                            targetPlaylistName = playlist.name,
                            result = result,
                            requestedCount = songs.size
                        )
                    }
                ) {
                    repo.addSongsToPlaylistWithResult(playlist.id, songs)
                }
                exitPartsSelection()
            }
        )
    }
    if (classical) {
        BiliQuickLoginHost(
            showSheet = exploreBiliLoginOpen,
            key = "explore-bili-login",
            onDismiss = { exploreBiliLoginOpen = false },
            onSuccess = {
                exploreBiliLoginOpen = false
                updatesVm?.refreshRadar()
            }
        )
    }
}

@Composable
internal fun ClassicalSearchField(
    query: String,
    linkMode: Boolean,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(if (linkMode) R.string.explore_link_input_label else R.string.search_keyword)
    OutlinedTextField(
        value = query,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .testTag("classical_query"),
        placeholder = {
            Text(
                stringResource(if (linkMode) R.string.explore_link_input_placeholder else R.string.mov_search_prompt),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        shape = ExploreSearchFieldShape,
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                HapticIconButton(onClick = onClear) {
                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear))
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        singleLine = true
    )
}

@Composable
internal fun ClassicalSearchFeedback(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Box(
        modifier = modifier.fillMaxSize().padding(bottom = LocalMiniPlayerHeight.current),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (onRetry == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            if (onRetry != null) {
                HapticTextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExploreOfflineContent(topAppBarState: TopAppBarState) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        canScroll = {
            shouldAllowCollapsingTopAppBar(
                canScrollForward = false,
                canScrollBackward = false,
                collapsedFraction = topAppBarState.collapsedFraction
            )
        }
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.nav_explore)) },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(start = 32.dp, end = 32.dp, bottom = miniPlayerHeight),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.offline_mode_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.explore_offline_disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreSearchHistoryRow(
    history: List<String>,
    visible: Boolean,
    query: String,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    AnimatedVisibility(visible = visible && history.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.search_history),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (query.isBlank()) {
                    HapticTextButton(onClick = onClearHistory) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
            }
            val historyListState = rememberLazyListState()
            val showStartFade by remember(historyListState) {
                derivedStateOf { historyListState.canScrollBackward }
            }
            val showEndFade by remember(historyListState) {
                derivedStateOf { historyListState.canScrollForward }
            }
            LazyRow(
                state = historyListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .exploreHorizontalEdgeFade(
                        showStartFade = showStartFade,
                        showEndFade = showEndFade
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(history) { _, item ->
                    ExploreSearchHistoryChip(
                        text = item,
                        onClick = { onHistoryClick(item) }
                    )
                }
            }
        }
    }
}

internal fun Modifier.exploreHorizontalEdgeFade(
    showStartFade: Boolean,
    showEndFade: Boolean,
    fadeWidth: Dp = 28.dp
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val resolvedFadeWidth = fadeWidth.toPx().coerceAtMost(size.width / 2f)
        if (resolvedFadeWidth <= 0f) return@drawWithContent
        if (showStartFade) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startX = 0f,
                    endX = resolvedFadeWidth
                ),
                topLeft = Offset.Zero,
                size = Size(resolvedFadeWidth, size.height),
                blendMode = BlendMode.DstIn
            )
        }
        if (showEndFade) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startX = size.width - resolvedFadeWidth,
                    endX = size.width
                ),
                topLeft = Offset(size.width - resolvedFadeWidth, 0f),
                size = Size(resolvedFadeWidth, size.height),
                blendMode = BlendMode.DstIn
            )
        }
    }

@Composable
private fun ExploreSearchHistoryChip(
    text: String,
    onClick: () -> Unit
) {
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
    ExploreGlassPillSurface(
        fallbackColor = containerColor,
        tintColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = onClick
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun filteredExploreSearchHistory(history: List<String>): List<String> {
    return history.take(EXPLORE_HISTORY_DISPLAY_LIMIT)
}

internal fun shouldShowExploreSearchHistory(
    history: List<String>,
    contentScrolled: Boolean
): Boolean {
    return history.isNotEmpty() && !contentScrolled
}

internal fun shouldShowExploreNeteaseSearchTypeBar(
    selectedSearchSource: SearchSource,
    contentScrolled: Boolean
): Boolean {
    return exploreSearchTypeBarSource(selectedSearchSource, contentScrolled) ==
        SearchSource.NETEASE
}

internal fun shouldShowExploreYouTubeSearchTypeBar(
    selectedSearchSource: SearchSource,
    contentScrolled: Boolean
): Boolean {
    return exploreSearchTypeBarSource(selectedSearchSource, contentScrolled) ==
        SearchSource.YOUTUBE_MUSIC
}

internal fun exploreSearchTypeBarSource(
    selectedSearchSource: SearchSource,
    contentScrolled: Boolean
): SearchSource? {
    if (contentScrolled) return null
    return selectedSearchSource.takeIf {
        it == SearchSource.NETEASE || it == SearchSource.YOUTUBE_MUSIC
    }
}

internal fun isExploreSearchTypeBarSourceSwap(
    initialSource: SearchSource?,
    targetSource: SearchSource?
): Boolean {
    return initialSource != targetSource &&
        initialSource in EXPLORE_SEARCH_TYPE_BAR_SOURCES &&
        targetSource in EXPLORE_SEARCH_TYPE_BAR_SOURCES
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExploreSearchTypeBar(
    source: SearchSource?,
    selectedNeteaseSearchType: NeteaseExploreSearchType,
    selectedYouTubeSearchType: YouTubeExploreSearchType,
    onNeteaseSearchTypeClick: (NeteaseExploreSearchType) -> Unit,
    onYouTubeSearchTypeClick: (YouTubeExploreSearchType) -> Unit,
    selectedAlpha: Float,
    unselectedAlpha: Float,
    borderAlpha: Float
) {
    AnimatedContent(
        targetState = source,
        modifier = Modifier.testTag(EXPLORE_SEARCH_TYPE_BAR_CONTAINER_TAG),
        transitionSpec = {
            val sourceSwap = isExploreSearchTypeBarSourceSwap(initialState, targetState)
            val enter = if (sourceSwap) {
                fadeIn(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                ) + slideInVertically(
                    initialOffsetY = { height ->
                        if (targetState == SearchSource.YOUTUBE_MUSIC) {
                            height / EXPLORE_SEARCH_TYPE_BAR_SLIDE_DIVISOR
                        } else {
                            -height / EXPLORE_SEARCH_TYPE_BAR_SLIDE_DIVISOR
                        }
                    },
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } else {
                fadeIn(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                ) + expandVertically(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_SIZE_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            }
            val exit = if (sourceSwap) {
                fadeOut(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                ) + slideOutVertically(
                    targetOffsetY = { height ->
                        if (targetState == SearchSource.YOUTUBE_MUSIC) {
                            -height / EXPLORE_SEARCH_TYPE_BAR_SLIDE_DIVISOR
                        } else {
                            height / EXPLORE_SEARCH_TYPE_BAR_SLIDE_DIVISOR
                        }
                    },
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } else {
                fadeOut(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                ) + shrinkVertically(
                    animationSpec = tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_SIZE_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            }
            enter togetherWith exit using SizeTransform(
                clip = true,
                sizeAnimationSpec = { _, _ ->
                    tween(
                        durationMillis = EXPLORE_SEARCH_TYPE_BAR_SIZE_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                }
            )
        },
        label = "explore_search_type_bar"
    ) { displayedSource ->
        when (displayedSource) {
            SearchSource.NETEASE -> {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag(EXPLORE_NETEASE_SEARCH_TYPE_BAR_TAG),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(NeteaseExploreSearchType.entries) { _, type ->
                        ExploreTagChip(
                            label = neteaseSearchTypeLabel(type),
                            icon = neteaseSearchTypeIcon(type),
                            selected = selectedNeteaseSearchType == type,
                            onClick = {
                                if (source == displayedSource) {
                                    onNeteaseSearchTypeClick(type)
                                }
                            },
                            selectedAlpha = selectedAlpha,
                            unselectedAlpha = unselectedAlpha,
                            borderAlpha = borderAlpha
                        )
                    }
                }
            }

            SearchSource.YOUTUBE_MUSIC -> {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag(EXPLORE_YOUTUBE_SEARCH_TYPE_BAR_TAG),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(YouTubeExploreSearchType.entries) { _, type ->
                        ExploreTagChip(
                            label = youtubeSearchTypeLabel(type),
                            icon = youtubeSearchTypeIcon(type),
                            selected = selectedYouTubeSearchType == type,
                            onClick = {
                                if (source == displayedSource) {
                                    onYouTubeSearchTypeClick(type)
                                }
                            },
                            selectedAlpha = selectedAlpha,
                            unselectedAlpha = unselectedAlpha,
                            borderAlpha = borderAlpha
                        )
                    }
                }
            }

            else -> Unit
        }
    }
}

private const val EXPLORE_HISTORY_DISPLAY_LIMIT = 15
private val EXPLORE_SEARCH_TYPE_BAR_SOURCES = setOf(
    SearchSource.NETEASE,
    SearchSource.YOUTUBE_MUSIC
)
private const val EXPLORE_SEARCH_TYPE_BAR_ENTER_DURATION_MS = 180
private const val EXPLORE_SEARCH_TYPE_BAR_EXIT_DURATION_MS = 140
private const val EXPLORE_SEARCH_TYPE_BAR_SIZE_DURATION_MS = 220
private const val EXPLORE_SEARCH_TYPE_BAR_SLIDE_DIVISOR = 5
internal const val EXPLORE_SEARCH_TYPE_BAR_CONTAINER_TAG = "explore_search_type_bar"
internal const val EXPLORE_NETEASE_SEARCH_TYPE_BAR_TAG = "explore_netease_search_type_bar"
internal const val EXPLORE_YOUTUBE_SEARCH_TYPE_BAR_TAG = "explore_youtube_search_type_bar"

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun NeteaseDefaultContent(
    gridState: LazyGridState,
    ui: ExploreUiState,
    tagKeys: List<String>,
    tagLabels: List<String>,
    favoriteKeys: Set<String>,
    vm: ExploreViewModel,
    onPlay: (PlaylistSummary) -> Unit,
    tagChipSelectedAlpha: Float,
    tagChipUnselectedAlpha: Float,
    tagChipBorderAlpha: Float,
    isTabletLayout: Boolean = false
) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val gridHorizontalPadding = if (isTabletLayout) 56.dp else 16.dp
    val gridMinCellSize = if (isTabletLayout) 170.dp else 150.dp
    val gridSpacing = if (isTabletLayout) 16.dp else 12.dp
    val tagListState = rememberLazyListState()
    val showTagStartFade by remember(tagListState) {
        derivedStateOf { tagListState.canScrollBackward }
    }
    val showTagEndFade by remember(tagListState) {
        derivedStateOf { tagListState.canScrollForward }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(gridMinCellSize),
        verticalArrangement = Arrangement.spacedBy(gridSpacing),
        horizontalArrangement = Arrangement.spacedBy(gridSpacing),
        contentPadding = PaddingValues(
            start = gridHorizontalPadding,
            end = gridHorizontalPadding,
            top = 16.dp,
            bottom = 16.dp + miniPlayerHeight
        ),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth()) {
                val displayKeys = tagKeys
                val displayLabels = tagLabels
                LazyRow(
                    state = tagListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .exploreHorizontalEdgeFade(
                            showStartFade = showTagStartFade,
                            showEndFade = showTagEndFade
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(displayKeys) { index, tagKey ->
                        val selected = (ui.selectedTag == tagKey)
                        ExploreTagChip(
                            label = displayLabels[index],
                            selected = selected,
                            onClick = { if (!selected) vm.loadHighQuality(tagKey) },
                            selectedAlpha = tagChipSelectedAlpha,
                            unselectedAlpha = tagChipUnselectedAlpha,
                            borderAlpha = tagChipBorderAlpha
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (ui.loading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (ui.playlists.isNotEmpty()) {
            items(items = ui.playlists, key = { it.id }) { playlist ->
                PlaylistCard(
                    playlist = playlist,
                    isFavorite = favoriteKeys.contains("netease:${playlist.id}"),
                    onClick = { onPlay(playlist) }
                )
            }
        } else if (ui.loading) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (ui.error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(ui.error, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ExploreTagChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    selectedAlpha: Float,
    unselectedAlpha: Float,
    borderAlpha: Float,
    icon: ImageVector? = null
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = selectedAlpha)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = unselectedAlpha)
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.secondary.copy(alpha = borderAlpha)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = borderAlpha)
    }

    ExploreGlassPillSurface(
        fallbackColor = containerColor,
        tintColor = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ExploreGlassPillSurface(
    fallbackColor: Color,
    tintColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    border: BorderStroke? = null,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        AdvancedGlassSurface(
            role = AdvancedGlassRole.ExploreTag,
            shape = ExplorePillShape,
            fallbackColor = fallbackColor,
            tintColor = tintColor
        ) {
            Surface(
                modifier = Modifier
                    .clip(ExplorePillShape)
                    .indication(interactionSource, ripple()),
                shape = ExplorePillShape,
                color = Color.Transparent,
                contentColor = contentColor,
                border = border,
                content = content
            )
        }
    }
}

@Composable
private fun NeteasePlaylistSearchRow(
    playlist: PlaylistSummary,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    LinkedCollectionRow(
        title = playlist.name,
        subtitle = stringResource(
            R.string.playlist_play_count_format,
            formatPlayCount(context, playlist.playCount),
            playlist.trackCount
        ),
        coverUrl = playlist.picUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.NETEASE,
        fallbackIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun BiliPlaylistSearchRow(
    playlist: BiliPlaylist,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    LinkedCollectionRow(
        title = playlist.title,
        subtitle = listOfNotNull(
            playlist.subtitle.takeIf { it.isNotBlank() },
            pluralStringResource(
                R.plurals.bili_content_count,
                playlist.count,
                playlist.count
            )
        ).joinToString(" · "),
        coverUrl = playlist.coverUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.BILIBILI,
        fallbackIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun YouTubePlaylistSearchRow(
    playlist: YouTubeMusicPlaylist,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    LinkedCollectionRow(
        title = playlist.title,
        subtitle = listOfNotNull(
            playlist.subtitle.takeIf { it.isNotBlank() },
            pluralStringResource(
                R.plurals.count_songs_format,
                playlist.trackCount,
                playlist.trackCount
            ).takeIf { playlist.trackCount > 0 }
        ).joinToString(" · "),
        coverUrl = playlist.coverUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.YOUTUBE,
        fallbackIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun NeteaseAlbumSearchRow(
    item: ExploreSearchResult.Album,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    val album = item.album
    LinkedCollectionRow(
        title = album.name,
        subtitle = listOfNotNull(
            item.year?.toString(),
            pluralStringResource(R.plurals.count_songs_format, album.size, album.size).takeIf { album.size > 0 },
            item.artists.takeIf { it.isNotBlank() }
        ).joinToString(" · "),
        coverUrl = album.picUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.NETEASE,
        fallbackIcon = { Icon(Icons.Filled.Album, contentDescription = null) },
        onClick = onClick
    )
}

@Composable
private fun NeteaseArtistSearchRow(
    result: NeteaseSearchArtistResult,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    LinkedCollectionRow(
        title = result.artist.name,
        subtitle = listOf(
            pluralStringResource(
                R.plurals.artist_song_count,
                result.musicSize,
                result.musicSize
            ),
            pluralStringResource(
                R.plurals.artist_album_count,
                result.albumSize,
                result.albumSize
            )
        ).joinToString(" · "),
        coverUrl = result.picUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.NETEASE,
        artworkShape = CircleShape,
        fallbackIcon = {
            Icon(
                imageVector = Icons.Filled.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(34.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun NeteasePodcastSearchRow(
    podcast: NeteasePodcastSummary,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    val episodeCountText = stringResource(R.string.explore_podcast_episodes_count, podcast.programCount)
    val subtitle = listOfNotNull(
        podcast.djName.takeIf { it.isNotBlank() },
        episodeCountText.takeIf { podcast.programCount > 0 }
    ).joinToString(" · ")
    LinkedCollectionRow(
        title = podcast.name,
        subtitle = subtitle,
        coverUrl = podcast.picUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.NETEASE,
        fallbackIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun NeteaseEpisodeRow(
    episode: NeteaseEpisodeSummary,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    LinkedCollectionRow(
        title = episode.name,
        subtitle = listOf(episode.showName, episode.creator, stringResource(R.string.explore_episode_open_netease))
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · "),
        coverUrl = episode.coverUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.NETEASE,
        clickLabel = if (ClassicalLowPower.enabled) stringResource(R.string.explore_episode_open_netease) else null,
        fallbackIcon = {
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
        },
        onClick = onClick
    )
}

@Composable
internal fun YouTubeCreatorSearchRow(
    creator: YouTubeMusicCreatorSummary,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    LinkedCollectionRow(
        title = creator.title,
        subtitle = creator.subtitle.ifBlank {
            stringResource(R.string.explore_search_type_creator)
        },
        coverUrl = creator.coverUrl,
        offlineMode = offlineMode,
        source = MovRecordingSource.YOUTUBE,
        artworkShape = CircleShape,
        fallbackIcon = {
            Icon(
                imageVector = Icons.Filled.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(34.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
internal fun LinkedCollectionRow(
    title: String,
    subtitle: String,
    coverUrl: String?,
    offlineMode: Boolean,
    source: MovRecordingSource,
    clickLabel: String? = null,
    artworkShape: Shape = MovShapes.RowArtwork,
    fallbackIcon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val classical = ClassicalLowPower.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = clickLabel) {
                context.performHapticFeedback()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = if (classical) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (classical) {
            MovRecordingArtwork(coverUrl, offlineMode, source, shape = artworkShape, fallback = fallbackIcon)
            MovRecordingContent(title, subtitle)
            return@Row
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .testTag("mov-artwork")
                .clip(artworkShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = fastScrollableImageRequest(
                        context = context,
                        data = coverUrl,
                        sizePx = 144,
                        offlineMode = offlineMode
                    ),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.testTag("search-collection-fallback")) { fallbackIcon() }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SearchResultTitle(text = title)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExploreSearchNoticeRow(item: ExploreSearchResult.Notice) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = item.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SearchLoadingMoreRow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun SearchLoadMoreErrorRow(
    error: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        HapticTextButton(onClick = onRetry) {
            Text(stringResource(R.string.action_retry))
        }
    }
}

@Composable
internal fun SearchResultTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(
            fontSize = 15.sp,
            lineHeight = 20.sp
        ),
        softWrap = true,
        maxLines = Int.MAX_VALUE
    )
}

@Composable
internal fun SongRow(
    index: Int,
    song: SongItem,
    isFavorite: Boolean,
    favoriteActionEnabled: Boolean,
    offlineMode: Boolean,
    snackbarHostState: SnackbarHostState,
    onClick: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueueEnd: () -> Unit,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onViewNeteaseAlbum: (() -> Unit)? = null,
    onViewNeteaseArtist: (() -> Unit)? = null,
    classicalResult: Boolean = false,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val composeResources = LocalResources.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showMoreMenu by remember { mutableStateOf(false) }
    val hasDirectPlay = classicalResult && isClassicalBiliSearchResult(song)
    val moreActions: @Composable () -> Unit = {
        Box {
            HapticIconButton(onClick = { showMoreMenu = true }) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.cd_more_actions),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false }
            ) {
                if (!hasDirectPlay) DropdownMenuItem(
                    text = { Text(stringResource(R.string.search_result_play_keep_queue)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.PlayCircle,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        context.performHapticFeedback()
                        onPlayNow()
                        showMoreMenu = false
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.local_playlist_play_next)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        context.performHapticFeedback()
                        onPlayNext()
                        showMoreMenu = false
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.search_result_add_to_current_queue)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        context.performHapticFeedback()
                        onAddToQueueEnd()
                        showMoreMenu = false
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            if (isFavorite) {
                                stringResource(R.string.favorite_remove)
                            } else {
                                stringResource(R.string.favorite_add)
                            }
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isFavorite) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = null
                        )
                    },
                    enabled = favoriteActionEnabled,
                    onClick = {
                        context.performHapticFeedback()
                        onToggleFavorite()
                        showMoreMenu = false
                    }
                )
                if (song.channelId.equals("qq", true)) {
                    QqSongActions(
                        song = song,
                        onDownload = {
                            context.performHapticFeedback()
                            onDownload()
                        }
                    ) { showMoreMenu = false }
                } else DropdownMenuItem(
                    text = { Text(stringResource(R.string.download_to_local)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        context.performHapticFeedback()
                        onDownload()
                        showMoreMenu = false
                    }
                )
                if (onViewNeteaseAlbum != null) {
                    val albumName = neteaseAlbumDisplayName(song)
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (albumName.isNotBlank()) {
                                    stringResource(R.string.music_view_album, albumName)
                                } else {
                                    stringResource(R.string.music_view_album_generic)
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.LibraryMusic,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            context.performHapticFeedback()
                            showMoreMenu = false
                            onViewNeteaseAlbum()
                        }
                    )
                }
                if (onViewNeteaseArtist != null) {
                    val artistName = song.displayArtist().trim()
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (artistName.isNotBlank()) {
                                    stringResource(R.string.music_view_artist, artistName)
                                } else {
                                    stringResource(R.string.music_view_artist_generic)
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            context.performHapticFeedback()
                            showMoreMenu = false
                            onViewNeteaseArtist()
                        }
                    )
                }
                val biliTarget = remember(song) { BiliExternalTarget.fromSong(song) }
                if (biliTarget != null) {
                    val biliExternalApp = rememberBiliExternalAppPreference()
                    DropdownMenuItem(
                        text = { Text(biliOpenActionLabel(biliExternalApp)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            context.performHapticFeedback()
                            showMoreMenu = false
                            BiliExternalNavigator.open(
                                context = context,
                                target = biliTarget,
                                preference = biliExternalApp
                            )
                        }
                    )
                }
                val youtubeTarget = remember(song) { YouTubeExternalTarget.fromSong(song) }
                if (youtubeTarget != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.youtube_open_in_youtube)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            context.performHapticFeedback()
                            showMoreMenu = false
                            YouTubeExternalNavigator.open(
                                context = context,
                                target = youtubeTarget
                            )
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_copy_song_info)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        scope.launch {
                            val messageRes = when (
                                val result = clipboard.copyPlainTextSafely(
                                    label = "text",
                                    text = buildExploreSongInfo(song)
                                )
                            ) {
                                is ClipboardCopyResult.Copied -> if (result.wasTruncated) {
                                    R.string.toast_copy_truncated
                                } else {
                                    R.string.toast_copied
                                }
                                ClipboardCopyResult.TransactionTooLarge -> R.string.toast_copy_failed
                            }
                            snackbarHostState.showNeriSnackbar(
                                composeResources.getString(messageRes)
                            )
                        }
                        showMoreMenu = false
                    }
                )
            }
        }
    }

    if (classicalResult) {
        ClassicalSearchSongRow(
            song = song,
            offlineMode = offlineMode,
            onClick = onClick,
            selectionMode = selectionMode,
            selected = selected,
            onLongClick = onLongPress,
        )
        return
    }

    val coverUrl = rememberSongDisplayCoverUrl(song)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                context.performHapticFeedback()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(48.dp), contentAlignment = Alignment.Center) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center
            )
        }

        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = fastScrollableImageRequest(
                    context = context,
                    data = coverUrl,
                    sizePx = 128,
                    offlineMode = offlineMode
                ),
                contentDescription = song.displayName(),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(MovShapes.RowArtwork)
            )
            Spacer(Modifier.width(12.dp))
        } else {
            Spacer(Modifier.width(12.dp))
        }

        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.weight(1f, fill = false)) {
                    SearchResultTitle(text = song.displayName())
                }
                song.neteaseAccessTag()?.let { tag ->
                    NeteaseVipBadge(tag = tag)
                }
            }
            Text(
                text = listOfNotNull(
                    song.displayArtist().takeIf { it.isNotBlank() },
                    song.displayAlbum(context).takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (song.durationMs > 0L) {
            Text(
                text = formatDuration(song.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(8.dp))
        moreActions()
    }
}

internal fun buildExploreSongInfo(song: SongItem): String {
    return "${song.displayName()}-${song.displayArtist()}"
}

@Composable
private fun YouTubeMusicExploreContent(
    ui: ExploreUiState,
    vm: ExploreViewModel,
    onClick: (YouTubeMusicPlaylist) -> Unit,
    offlineMode: Boolean,
    gridState: LazyGridState,
    isTabletLayout: Boolean = false
) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val gridHorizontalPadding = if (isTabletLayout) 56.dp else 16.dp
    val gridMinCellSize = if (isTabletLayout) 156.dp else 120.dp
    val gridSpacing = if (isTabletLayout) 14.dp else 10.dp
    when {
        ui.ytMusicPlaylistsLoading -> {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = miniPlayerHeight),
                Alignment.Center
            ) { CircularProgressIndicator() }
        }
        ui.ytMusicPlaylistsError != null -> {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = miniPlayerHeight),
                Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        ui.ytMusicPlaylistsError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    HapticTextButton(onClick = { vm.loadYtMusicPlaylists() }) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
            }
        }
        ui.ytMusicPlaylists.isEmpty() -> {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = miniPlayerHeight),
                Alignment.Center
            ) {
                Text(
                    stringResource(R.string.explore_tag_youtube_music),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
        else -> {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(gridMinCellSize),
                contentPadding = PaddingValues(
                    start = gridHorizontalPadding, end = gridHorizontalPadding,
                    top = 8.dp,
                    bottom = 16.dp + miniPlayerHeight
                ),
                verticalArrangement = Arrangement.spacedBy(gridSpacing),
                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = ui.ytMusicPlaylists,
                    key = { it.browseId }
                ) { playlist ->
                    YtMusicExploreCard(
                        playlist = playlist,
                        onClick = { onClick(playlist) },
                        offlineMode = offlineMode
                    )
                }
            }
        }
    }
}

@Composable
private fun YtMusicExploreCard(
    playlist: YouTubeMusicPlaylist,
    onClick: () -> Unit,
    offlineMode: Boolean
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .clip(MovShapes.ArtworkTile)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = fastScrollableImageRequest(
                context = context,
                data = playlist.coverUrl,
                sizePx = 384,
                offlineMode = offlineMode
            ),
            contentDescription = playlist.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MovShapes.CardArtwork)
        )
        Column(modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp, bottom = 4.dp)) {
            Text(
                text = playlist.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall
            )
            if (playlist.subtitle.isNotBlank()) {
                Text(
                    text = playlist.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassicalExploreForYouSection(
    accountMid: Long,
    radar: moe.ouom.neriplayer.ui.viewmodel.tab.ClassicalRadar,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    onRefreshRadar: () -> Unit,
    onLoginBili: () -> Unit,
    onPlayAll: () -> Unit,
    onVideoClick: (BiliClient.UploaderVideo) -> Unit,
    onSearchQuery: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val colors = MaterialTheme.colorScheme
    val startPad = contentPadding.calculateStartPadding(layoutDirection)
    val endPad = contentPadding.calculateEndPadding(layoutDirection)
    val topPad = contentPadding.calculateTopPadding()
    val bottomPad = contentPadding.calculateBottomPadding()
    val isScrolled by remember(gridState) {
        derivedStateOf { gridState.canScrollBackward }
    }
    val batchSignature = remember(radar.videos) {
        if (radar.videos.isEmpty()) ""
        else "${radar.videos.size}:${radar.videos.map { it.bvid }.hashCode()}"
    }
    var lastBatchSignature by rememberSaveable { mutableStateOf(batchSignature) }
    LaunchedEffect(batchSignature) {
        if (batchSignature.isNotEmpty() && lastBatchSignature.isNotEmpty() && batchSignature != lastBatchSignature) {
            if (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0) {
                gridState.animateScrollToItem(0)
            }
        }
        lastBatchSignature = batchSignature
    }
    val suggestions = listOf(
        stringResource(R.string.mov_explore_suggestion_1),
        stringResource(R.string.mov_explore_suggestion_2),
        stringResource(R.string.mov_explore_suggestion_3),
        stringResource(R.string.mov_explore_suggestion_4),
        stringResource(R.string.mov_explore_suggestion_5)
    )
    Column(modifier = modifier) {
        // Keep the header pinned outside the scrolling grid so refresh is always reachable.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = startPad, end = endPad, top = (topPad - 2.dp).coerceAtLeast(0.dp), bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.mov_explore_for_you),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (accountMid > 0L && !radar.expired) {
                if (radar.videos.isNotEmpty()) {
                    TextButton(
                        onClick = onPlayAll,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(stringResource(R.string.player_play_all))
                    }
                }
                TextButton(
                    onClick = onRefreshRadar,
                    enabled = !radar.loading,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    if (radar.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (radar.failed) R.string.action_retry else R.string.mov_radar_next))
                }
            }
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = colors.outlineVariant.copy(alpha = if (isScrolled) 0.45f else 0f)
        )
        if (accountMid > 0L && !radar.expired && radar.videos.isNotEmpty() && (radar.failed || radar.emptyBatch)) {
            Text(
                text = stringResource(if (radar.failed) R.string.mov_radar_failed else R.string.mov_radar_empty),
                style = MaterialTheme.typography.bodySmall,
                color = if (radar.failed) colors.error else colors.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 6.dp, bottom = 2.dp)
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 158.dp),
            state = gridState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = startPad,
                end = endPad,
                top = 8.dp,
                bottom = bottomPad
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
            accountMid <= 0L || radar.expired -> {
                item(key = "for_you_login", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = MovShapes.Card,
                        color = colors.surfaceContainerLow,
                        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (radar.expired) stringResource(R.string.mov_updates_expired)
                                else stringResource(R.string.mov_explore_login_bili_radar),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.Button(onClick = onLoginBili) {
                                    Text(stringResource(R.string.login_title))
                                }
                            }
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                suggestions.forEach { term ->
                                    Surface(
                                        onClick = { onSearchQuery(term) },
                                        shape = MovShapes.Pill,
                                        color = colors.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = term,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            radar.videos.isEmpty() && radar.loading -> {
                item(key = "for_you_loading", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.mov_radar_source),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }

            radar.videos.isEmpty() -> {
                item(key = "for_you_empty", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = MovShapes.Card,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    when {
                                        radar.failed -> R.string.mov_radar_failed
                                        radar.emptyBatch -> R.string.mov_radar_empty
                                        else -> R.string.mov_radar_source
                                    }
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRefreshRadar) {
                                Text(stringResource(if (radar.failed) R.string.action_retry else R.string.mov_radar_next))
                            }
                        }
                    }
                }
            }

            else -> {
                items(radar.videos, key = { it.bvid }) { video ->
                    val thumbUrl = remember(video.coverUrl) {
                        moe.ouom.neriplayer.core.api.bili.buildBiliThumbnailUrl(video.coverUrl, 480, 300)
                    }
                    val durationLabel = remember(video.durationSec) {
                        if (video.durationSec > 0) {
                            moe.ouom.neriplayer.core.classical.formatClassicalDuration(video.durationSec * 1000L)
                        } else ""
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MovShapes.ArtworkTile)
                            .clickable { onVideoClick(video) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 10f)
                                .clip(MovShapes.CardArtwork)
                                .background(colors.surfaceContainerHigh)
                        ) {
                            if (thumbUrl.isNotBlank()) {
                                AsyncImage(
                                    model = fastScrollableImageRequest(context, thumbUrl, sizePx = 480),
                                    contentDescription = video.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            if (durationLabel.isNotBlank()) {
                                Surface(
                                    shape = MovShapes.Badge,
                                    color = Color.Black.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = durationLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.padding(
                                top = 6.dp,
                                start = 2.dp,
                                end = 2.dp,
                                bottom = 4.dp
                            )
                        ) {
                            Text(
                                text = video.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (video.uploaderName.isNotBlank()) {
                                Text(
                                    text = video.uploaderName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
                if (accountMid > 0L && !radar.expired) {
                    item(key = "for_you_footer", span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                onClick = onRefreshRadar,
                                enabled = !radar.loading,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                if (radar.loading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (radar.failed) R.string.action_retry else R.string.mov_radar_next))
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

internal fun computeExploreSearchHeaderOffset(
    currentOffsetPx: Float,
    deltaY: Float,
    maxHeightPx: Int
): Pair<Float, Float> {
    if (maxHeightPx <= 0 || deltaY == 0f) return currentOffsetPx to 0f
    val minOffset = -maxHeightPx.toFloat()
    val clampedCurrent = currentOffsetPx.coerceIn(minOffset, 0f)
    val nextOffset = (clampedCurrent + deltaY).coerceIn(minOffset, 0f)
    return nextOffset to (nextOffset - clampedCurrent)
}

internal fun resolveExploreSearchHeaderSnapTarget(
    offsetPx: Float,
    maxHeightPx: Int,
    velocityY: Float,
    forceExpand: Boolean
): Float {
    if (maxHeightPx <= 0 || forceExpand) return 0f
    val minOffset = -maxHeightPx.toFloat()
    val clamped = offsetPx.coerceIn(minOffset, 0f)
    if (clamped >= 0f) return 0f
    if (clamped <= minOffset) return minOffset
    if (velocityY > 300f) return 0f
    if (velocityY < -300f) return minOffset
    return if (clamped > minOffset * 0.5f) 0f else minOffset
}

@Composable
private fun CollapsibleExploreSearchContainer(
    collapseEnabled: Boolean,
    canScrollContent: () -> Boolean,
    isAtTop: () -> Boolean,
    allowPostScrollCollapse: Boolean,
    resetKey: Any?,
    onCollapseStart: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val headerHeightHolder = remember { IntArray(1) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }
    var snapJob by remember { mutableStateOf<Job?>(null) }

    val latestCollapseEnabled by rememberUpdatedState(collapseEnabled)
    val latestCanScrollContent by rememberUpdatedState(canScrollContent)
    val latestIsAtTop by rememberUpdatedState(isAtTop)
    val latestAllowPostScrollCollapse by rememberUpdatedState(allowPostScrollCollapse)
    val latestOnCollapseStart by rememberUpdatedState(onCollapseStart)

    fun cancelSnap() {
        snapJob?.cancel()
        snapJob = null
    }

    fun consumeHeaderDelta(deltaY: Float): Float {
        val maxScroll = headerHeightHolder[0]
        if (maxScroll <= 0 || deltaY == 0f) return 0f
        val wasExpanded = headerOffsetPx >= -1f
        val (nextOffset, consumed) = computeExploreSearchHeaderOffset(
            currentOffsetPx = headerOffsetPx,
            deltaY = deltaY,
            maxHeightPx = maxScroll
        )
        headerOffsetPx = nextOffset
        if (wasExpanded && consumed < 0f) {
            latestOnCollapseStart()
        }
        return consumed
    }

    fun animateHeaderTo(targetPx: Float) {
        val maxScroll = headerHeightHolder[0]
        val clampedTarget = if (maxScroll > 0) targetPx.coerceIn(-maxScroll.toFloat(), 0f) else 0f
        if (abs(headerOffsetPx - clampedTarget) < 0.5f) {
            headerOffsetPx = clampedTarget
            return
        }
        cancelSnap()
        snapJob = scope.launch {
            animate(
                initialValue = headerOffsetPx,
                targetValue = clampedTarget,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { value, _ ->
                headerOffsetPx = value
            }
        }
    }

    LaunchedEffect(collapseEnabled, resetKey) {
        if (!collapseEnabled || headerOffsetPx < 0f) {
            animateHeaderTo(0f)
        }
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val maxScroll = headerHeightHolder[0]
                if (!latestCollapseEnabled || maxScroll <= 0 || available.y == 0f) {
                    return Offset.Zero
                }
                if (available.y < 0f) {
                    if (!latestCanScrollContent() && headerOffsetPx >= 0f) {
                        return Offset.Zero
                    }
                    cancelSnap()
                    val consumed = consumeHeaderDelta(available.y)
                    return if (consumed != 0f) Offset(0f, consumed) else Offset.Zero
                }
                if (headerOffsetPx < 0f) {
                    cancelSnap()
                    val consumed = consumeHeaderDelta(available.y)
                    return if (consumed != 0f) Offset(0f, consumed) else Offset.Zero
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val maxScroll = headerHeightHolder[0]
                if (!latestCollapseEnabled || maxScroll <= 0) return Offset.Zero
                if (latestAllowPostScrollCollapse && consumed.y < 0f && headerOffsetPx > -maxScroll) {
                    cancelSnap()
                    consumeHeaderDelta(consumed.y)
                    return Offset.Zero
                }
                if (available.y > 0f && headerOffsetPx < 0f) {
                    cancelSnap()
                    val used = consumeHeaderDelta(available.y)
                    return if (used != 0f) Offset(0f, used) else Offset.Zero
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val maxScroll = headerHeightHolder[0]
                if (!latestCollapseEnabled || maxScroll <= 0) {
                    if (headerOffsetPx != 0f) animateHeaderTo(0f)
                    return Velocity.Zero
                }
                val flingVelocityY = if (abs(available.y) > abs(consumed.y)) available.y else consumed.y
                val target = resolveExploreSearchHeaderSnapTarget(
                    offsetPx = headerOffsetPx,
                    maxHeightPx = maxScroll,
                    velocityY = flingVelocityY,
                    forceExpand = latestIsAtTop()
                )
                animateHeaderTo(target)
                return Velocity.Zero
            }
        }
    }

    val headerScrollableState = rememberScrollableState { delta ->
        if (!latestCollapseEnabled) return@rememberScrollableState 0f
        if (delta < 0f && !latestCanScrollContent() && headerOffsetPx >= 0f) {
            return@rememberScrollableState 0f
        }
        cancelSnap()
        consumeHeaderDelta(delta)
    }

    Layout(
        modifier = modifier
            .clipToBounds()
            .nestedScroll(nestedScrollConnection),
        content = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollable(
                        state = headerScrollableState,
                        orientation = Orientation.Vertical,
                        enabled = collapseEnabled
                    )
            ) {
                header()
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val headerPlaceable = measurables[0].measure(
            looseConstraints.copy(maxHeight = Constraints.Infinity)
        )
        val measuredHeaderHeight = headerPlaceable.height
        headerHeightHolder[0] = measuredHeaderHeight

        val clampedOffset = if (collapseEnabled && measuredHeaderHeight > 0) {
            headerOffsetPx.roundToInt().coerceIn(-measuredHeaderHeight, 0)
        } else {
            0
        }
        val visibleHeaderHeight = (measuredHeaderHeight + clampedOffset).coerceAtLeast(0)
        val contentHeight = if (constraints.hasBoundedHeight) {
            (constraints.maxHeight - visibleHeaderHeight).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val contentPlaceable = measurables[1].measure(
            if (contentHeight == Constraints.Infinity) {
                looseConstraints
            } else {
                constraints.copy(minHeight = contentHeight, maxHeight = contentHeight)
            }
        )

        val layoutWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            maxOf(headerPlaceable.width, contentPlaceable.width)
        }
        val layoutHeight = if (constraints.hasBoundedHeight) {
            constraints.maxHeight
        } else {
            visibleHeaderHeight + contentPlaceable.height
        }

        val collapseFraction = if (measuredHeaderHeight > 0) {
            (-clampedOffset.toFloat() / measuredHeaderHeight).coerceIn(0f, 1f)
        } else {
            0f
        }

        layout(layoutWidth, layoutHeight) {
            headerPlaceable.placeRelativeWithLayer(0, clampedOffset) {
                alpha = 1f - collapseFraction * 0.35f
            }
            contentPlaceable.placeRelative(0, visibleHeaderHeight)
        }
    }
}
