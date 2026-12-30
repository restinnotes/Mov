package moe.ouom.neriplayer.ui.screen.tab

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import moe.ouom.neriplayer.R
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.ui.screen.classical.CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
import moe.ouom.neriplayer.core.api.bili.BiliClient.UploaderVideo
import moe.ouom.neriplayer.core.api.bili.BiliFollow
import moe.ouom.neriplayer.core.api.bili.BiliForwardedOrigin
import moe.ouom.neriplayer.core.api.bili.BiliPost
import moe.ouom.neriplayer.core.api.bili.buildBiliThumbnailUrl
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.player.source.toSongItem
import moe.ouom.neriplayer.data.model.SongItem
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.core.classical.playlists.HistoryTopic
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.component.classical.rememberClassicalTitleDisplay
import moe.ouom.neriplayer.ui.screen.ClassicalExploreDiscoveryPanelContent
import moe.ouom.neriplayer.ui.screen.ClassicalHomeSmartPlaylistsPreview
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowMetadata
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.classicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.rememberClassicalSmartPlaylistsData
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsBiliAuthDialogs
import moe.ouom.neriplayer.ui.viewmodel.artist.toBiliVideoItem
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.tab.MusicUpdates
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.viewmodel.tab.MusicUpdatesViewModel
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference
import moe.ouom.neriplayer.util.media.fastScrollableImageRequest
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest

@Composable
internal fun rememberMusicUpdates(offline: Boolean): MusicUpdatesViewModel {
    val vm: MusicUpdatesViewModel = viewModel()
    val cookies by AppContainer.biliCookieRepo.cookieFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val mid = if (MovDemoStub.enabled) {
        MovDemoStub.demoAccountMid(context)
    } else {
        cookies["DedeUserID"]?.toLongOrNull()
            ?.takeIf { !offline && it > 0 && !cookies["SESSDATA"].isNullOrBlank() } ?: 0L
    }
    LifecycleResumeEffect(mid, offline, cookies["SESSDATA"]) {
        vm.bind(mid, offline)
        onPauseOrDispose { }
    }
    // Keep the first grid item stable while credentials load and when signed out.
    return vm
}

@Composable
internal fun BiliQuickLoginHost(
    showSheet: Boolean,
    key: String,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    val auth: BiliAuthViewModel = viewModel(key = key)
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(auth) {
        auth.events.collect { event ->
            when (event) {
                is BiliAuthEvent.ShowSnack -> message = event.message
                BiliAuthEvent.LoginSuccess -> onSuccess()
            }
        }
    }
    SettingsBiliAuthDialogs(
        showSheet = showSheet,
        initialTab = 0,
        onDismissSheet = onDismiss,
        inlineMsg = message,
        onInlineMsgChange = { message = it },
        vm = auth,
    )
}

private enum class HomeFeedTab {
    UPDATES,
    SMART_PLAYLISTS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicUpdatesShelf(
    vm: MusicUpdatesViewModel,
    offline: Boolean,
    onPlayBatch: (List<SongItem>) -> Unit,
    onPlay: (SongItem) -> Unit,
    showingParts: Boolean,
    onBrowse: (UploaderVideo, () -> Unit) -> Unit,
    onOpenTopic: ((HistoryTopic) -> Unit)? = null,
    onSearchTopic: ((String) -> Unit)? = null,
    onMessage: (String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val needsLogin = state.account == 0L || state.loginRequired
    val smartPlaylistsEnabled = ClassicalCatalog.enabled
    var activeTab by rememberSaveable { mutableStateOf(HomeFeedTab.UPDATES) }
    var smartPlaylistsActivated by rememberSaveable { mutableStateOf(false) }
    var loginOpen by rememberSaveable(offline) { mutableStateOf(false) }
    var smartPlaylistsOpen by remember { mutableStateOf(false) }
    var all by remember(state.account) { mutableStateOf(false) }
    var choosing by remember(state.account) { mutableStateOf(false) }
    val play: (UploaderVideo) -> Unit = {
        all = false
        onPlay(it.toBiliVideoItem().toSongItem())
    }
    val inspect: (UploaderVideo) -> Unit = { video -> onBrowse(video) { all = false } }
    val openPicker: () -> Unit = {
        vm.ensureFollowsLoaded()
        choosing = true
    }
    if (MovDemoStub.enabled) {
        val demoScreen by MovDemoStub.pendingScreen.collectAsStateWithLifecycle()
        val demoSeq by MovDemoStub.pendingScreenSeq.collectAsStateWithLifecycle()
        LaunchedEffect(demoScreen, demoSeq) {
            if (demoScreen == "feed") {
                activeTab = HomeFeedTab.UPDATES
                val firstUp = state.follows.firstOrNull()
                if (firstUp != null) vm.focusUploader(firstUp)
            }
        }
    }

    LaunchedEffect(activeTab, smartPlaylistsEnabled) {
        if (activeTab == HomeFeedTab.SMART_PLAYLISTS) {
            if (smartPlaylistsEnabled) {
                smartPlaylistsActivated = true
            } else {
                activeTab = HomeFeedTab.UPDATES
            }
        }
    }

    val smartPlaylistsData = if (smartPlaylistsEnabled && (smartPlaylistsActivated || smartPlaylistsOpen)) {
        rememberClassicalSmartPlaylistsData(offline)
    } else {
        null
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                HomeFeedTabHeader(
                    icon = Icons.Outlined.Subscriptions,
                    label = stringResource(R.string.mov_updates_title),
                    selected = activeTab == HomeFeedTab.UPDATES,
                    onClick = { activeTab = HomeFeedTab.UPDATES },
                )
                if (smartPlaylistsEnabled) {
                    HomeFeedTabHeader(
                        icon = Icons.Outlined.AutoAwesome,
                        label = stringResource(R.string.smart_pl_title),
                        selected = activeTab == HomeFeedTab.SMART_PLAYLISTS,
                        onClick = {
                            smartPlaylistsActivated = true
                            activeTab = HomeFeedTab.SMART_PLAYLISTS
                        },
                    )
                }
            }
            when (activeTab) {
                HomeFeedTab.UPDATES -> if (!offline) {
                    if (needsLogin) {
                        TextButton(
                            onClick = { loginOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.login_title))
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.loading) {
                                CircularProgressIndicator(Modifier.padding(8.dp).size(18.dp), strokeWidth = 2.dp)
                            } else {
                                IconButton(
                                    onClick = { vm.refresh() },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.action_refresh),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = openPicker,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Tune,
                                    contentDescription = stringResource(R.string.mov_updates_manage),
                                    modifier = Modifier.size(20.dp),
                                    tint = if (state.focusedUps.isNotEmpty()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                            TextButton(
                                onClick = { all = true },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text(stringResource(R.string.common_all))
                            }
                        }
                    }
                }
                HomeFeedTab.SMART_PLAYLISTS -> {
                    TextButton(
                        onClick = {
                            smartPlaylistsActivated = true
                            smartPlaylistsOpen = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(stringResource(R.string.common_all))
                    }
                }
            }
        }

        when (activeTab) {
            HomeFeedTab.UPDATES -> {
                if (state.focusedUps.isNotEmpty()) {
                    val chipText = if (state.focusedUps.size == 1) {
                        state.focusedUps.first().name
                    } else {
                        stringResource(R.string.mov_updates_selected_ups, state.focusedUps.size)
                    }
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        InputChip(
                            selected = true,
                            onClick = { vm.focusUploaders(emptyList()) },
                            label = { Text(chipText, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            shape = MovShapes.Pill,
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.mov_updates_all_ups),
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }
                val message = when {
                    offline -> R.string.offline_mode_bottom_hint
                    state.account == 0L -> R.string.mov_updates_signed_out
                    state.loginRequired -> R.string.mov_updates_expired
                    state.failed && state.videos.isEmpty() -> R.string.mov_updates_failed
                    state.loading -> null
                    state.videos.isEmpty() -> R.string.mov_updates_empty
                    else -> null
                }
                if (message != null) {
                    Text(
                        stringResource(message),
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!offline && !needsLogin) state.videos.take(3).forEach { entry ->
                    UpdateRow(entry.video, entry.partitionName, inspect, play)
                }
            }
            HomeFeedTab.SMART_PLAYLISTS -> {
                if (smartPlaylistsData != null) {
                    ClassicalHomeSmartPlaylistsPreview(
                        data = smartPlaylistsData,
                        maxItems = 4,
                        onOpenTopic = { topic ->
                            if (onOpenTopic != null) {
                                onOpenTopic(topic)
                            } else {
                                smartPlaylistsOpen = true
                            }
                        },
                    )
                }
            }
        }
    }
    BiliQuickLoginHost(
        showSheet = loginOpen,
        key = "home-bili-login",
        onDismiss = { loginOpen = false },
        onSuccess = {
            loginOpen = false
            if (vm.state.value.loginRequired) vm.refresh()
        },
    )
    when {
        smartPlaylistsOpen && smartPlaylistsData != null -> ModalBottomSheet(
            onDismissRequest = { smartPlaylistsOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            ClassicalExploreDiscoveryPanelContent(
                data = smartPlaylistsData,
                offline = offline,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                onSongClick = { songs, index ->
                    smartPlaylistsOpen = false
                    onPlayBatch(if (index in songs.indices) songs.drop(index) else songs)
                },
                onSearchQuery = onSearchTopic?.let { search ->
                    { query ->
                        smartPlaylistsOpen = false
                        search(query)
                    }
                },
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f),
                onOpenTopic = onOpenTopic?.let { open ->
                    { topic ->
                        smartPlaylistsOpen = false
                        open(topic)
                    }
                },
                onMessage = onMessage,
            )
        }
        choosing -> ModalBottomSheet(
            onDismissRequest = { choosing = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            UpFilterSheet(state) { picked ->
                choosing = false
                vm.focusUploaders(picked)
            }
        }
        all && !showingParts -> ModalBottomSheet(
            onDismissRequest = { all = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            MusicUpdatesList(
                state = state,
                onPickUp = openPicker,
                onClearUp = { vm.focusUploaders(emptyList()) },
                onLoadMoreVideos = vm::loadMoreVideos,
                onLoadPosts = vm::loadPosts,
                inspect = inspect,
                play = play,
            )
        }
    }
}

@Composable
private fun HomeFeedTabHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(if (selected) 19.dp else 16.dp),
                tint = color,
            )
            Text(
                text = label,
                style = if (selected) {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
                } else {
                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                },
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .size(width = 22.dp, height = 2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) color else Color.Transparent),
        )
    }
}

@Composable
private fun UpdateRow(
    video: UploaderVideo,
    partitionName: String,
    inspect: (UploaderVideo) -> Unit,
    play: (UploaderVideo) -> Unit,
) {
    val extraMeta = byline("", partitionName, video.pubdate)
    val rowText = remember(video.title, video.uploaderName, extraMeta) {
        ClassicalRecordingRowText(
            title = video.title,
            composer = null,
            performer = null,
            recordingInfo = extraMeta.takeIf(String::isNotBlank),
            uploader = video.uploaderName.trim().takeIf(String::isNotEmpty),
        )
    }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.mov_updates_parts)) {
                inspect(video)
            }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MovRecordingLeadingColumn(
            cover = video.coverUrl,
            offlineMode = false,
            durationMs = video.durationSec * 1000L,
        )
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = rowText.title.ifBlank { video.title },
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp),
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ClassicalRecordingRowMetadata(
                line = rowText,
                color = colors.onSurfaceVariant,
                source = MovRecordingSource.BILIBILI,
            )
        }
    }
}

@Composable
private fun byline(name: String, partitionName: String = "", timestamp: Long?, fallbackLabel: String = ""): String {
    val timeText = when {
        timestamp != null && timestamp > 0L -> DateUtils.formatDateTime(
            LocalContext.current,
            timestamp * 1000L,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
        )
        fallbackLabel.isNotBlank() -> fallbackLabel
        else -> ""
    }
    return listOf(name, partitionName, timeText)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

@Composable
private fun UpFilterSheet(state: MusicUpdates, onApply: (List<BiliFollow>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selectedMids by remember(state.focusedUps) {
        mutableStateOf(state.focusedUps.map { it.mid }.toSet())
    }
    val candidates = remember(state.follows, state.videos, state.musicUploaderMids, state.focusedUps) {
        val byMid = linkedMapOf<Long, BiliFollow>()
        state.focusedUps.forEach { byMid[it.mid] = it }
        for (entry in state.videos) {
            val v = entry.video
            if (v.uploaderMid > 0L && v.uploaderName.isNotBlank()) {
                byMid.putIfAbsent(v.uploaderMid, BiliFollow(v.uploaderMid, v.uploaderName, "", ""))
            }
        }
        for (follow in state.follows) {
            byMid[follow.mid] = follow
        }
        val initialSelected = state.focusedUps.map { it.mid }.toSet()
        byMid.values.sortedWith(
            compareByDescending<BiliFollow> { it.mid in initialSelected }
                .thenByDescending { it.mid in state.musicUploaderMids }
        )
    }
    val trimmed = query.trim()
    val filtered = remember(candidates, trimmed) {
        if (trimmed.isEmpty()) candidates
        else candidates.filter {
            it.name.contains(trimmed, ignoreCase = true) || it.mid.toString() == trimmed
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (selectedMids.isEmpty()) {
                    stringResource(R.string.mov_updates_manage)
                } else {
                    stringResource(R.string.mov_updates_selected_short, selectedMids.size)
                },
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (selectedMids.isNotEmpty()) {
                TextButton(onClick = { selectedMids = emptySet() }) {
                    Text(stringResource(R.string.mov_common_clear))
                }
            }
            TextButton(onClick = {
                val picked = candidates.filter { it.mid in selectedMids }
                onApply(picked)
            }) {
                Text(stringResource(R.string.mov_common_done))
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            label = { Text(stringResource(R.string.action_search)) },
            singleLine = true,
        )
        LazyColumn {
            if (trimmed.isEmpty()) {
                item(key = "all_ups") {
                    val selected = selectedMids.isEmpty()
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onApply(emptyList()) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Groups,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        MovRecordingContent(
                            title = stringResource(R.string.mov_updates_all_ups),
                            subtitle = "",
                            current = selected,
                            titleLines = 1,
                            subtitleLines = 1,
                        )
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp).size(20.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
            if (state.loadingFollows && filtered.isEmpty()) {
                item(key = "loading_follows") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            } else {
                items(filtered, key = { it.mid }) { up ->
                    val selected = up.mid in selectedMids
                    val toggle = {
                        selectedMids = if (selected) selectedMids - up.mid else selectedMids + up.mid
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(onClick = toggle)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MovRecordingArtwork(up.avatar, false, shape = CircleShape)
                        MovRecordingContent(
                            title = up.name,
                            subtitle = up.sign,
                            current = selected,
                            titleLines = 1,
                            subtitleLines = 1,
                        )
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { toggle() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicUpdatesList(
    state: MusicUpdates,
    onPickUp: () -> Unit,
    onClearUp: () -> Unit,
    onLoadMoreVideos: () -> Unit,
    onLoadPosts: (Boolean) -> Unit,
    inspect: (UploaderVideo) -> Unit,
    play: (UploaderVideo) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val pagerFlingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapPositionalThreshold = CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
    )
    val scope = rememberCoroutineScope()
    val postsTab = pagerState.currentPage == 1
    var musicOnlyPosts by remember { mutableStateOf(true) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val biliExternalApp = rememberBiliExternalAppPreference()

    LaunchedEffect(postsTab, state.focusedUps) {
        if (postsTab && state.posts == null) onLoadPosts(true)
    }

    val displayedPosts = remember(state.posts, musicOnlyPosts, state.focusedUps) {
        val list = state.posts.orEmpty()
        if (state.focusedUps.isNotEmpty() || !musicOnlyPosts) list else list.filter { it.isMusicRelated }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                !postsTab,
                { if (pagerState.currentPage != 0) scope.launch { pagerState.animateScrollToPage(0) } },
                { Text(stringResource(R.string.mov_updates_videos)) },
                shape = MovShapes.Pill
            )
            FilterChip(
                postsTab,
                { if (pagerState.currentPage != 1) scope.launch { pagerState.animateScrollToPage(1) } },
                { Text(stringResource(R.string.mov_updates_posts)) },
                shape = MovShapes.Pill
            )
            Spacer(Modifier.weight(1f))
            if (state.focusedUps.isNotEmpty()) {
                val chipLabel = if (state.focusedUps.size == 1) {
                    state.focusedUps.first().name
                } else {
                    stringResource(R.string.mov_updates_selected_short, state.focusedUps.size)
                }
                InputChip(
                    selected = true,
                    onClick = onClearUp,
                    label = { Text(chipLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    shape = MovShapes.Pill,
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.mov_updates_all_ups),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
            IconButton(onClick = onPickUp) {
                Icon(Icons.Outlined.Tune, stringResource(R.string.mov_updates_manage))
            }
        }
        HorizontalPager(
            state = pagerState,
            flingBehavior = pagerFlingBehavior,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            if (page == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    if (state.videos.isNotEmpty()) {
                        items(state.videos, key = { it.video.bvid }) { entry ->
                            UpdateRow(entry.video, entry.partitionName, inspect, play)
                        }
                        if (state.hasMoreVideos || state.loadingMoreVideos) {
                            item(key = "videos:loadMore") {
                                LoadMoreRow(
                                    loading = state.loadingMoreVideos,
                                    onClick = onLoadMoreVideos,
                                )
                            }
                        }
                    } else if (state.loading) {
                        item(key = "videos:loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    } else {
                        item(key = "videos:empty") {
                            Text(
                                stringResource(if (state.failed) R.string.mov_updates_failed else R.string.mov_updates_empty),
                                Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    if (state.focusedUps.isEmpty()) {
                        Row(
                            Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = musicOnlyPosts,
                                onClick = { musicOnlyPosts = true },
                                label = { Text(stringResource(R.string.mov_updates_posts_music_only)) },
                                shape = MovShapes.Pill,
                            )
                            FilterChip(
                                selected = !musicOnlyPosts,
                                onClick = { musicOnlyPosts = false },
                                label = { Text(stringResource(R.string.mov_updates_posts_all_follows)) },
                                shape = MovShapes.Pill,
                            )
                        }
                    }
                    if (state.postsFailed) {
                        TextButton(
                            onClick = { onLoadPosts(state.posts.isNullOrEmpty()) },
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(stringResource(R.string.mov_updates_failed) + " · " + stringResource(R.string.action_retry))
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        when {
                            state.posts == null -> item(key = "posts:loading") {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            }
                            displayedPosts.isEmpty() -> item(key = "posts:empty") {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text(
                                        stringResource(
                                            if (state.focusedUps.isEmpty() && musicOnlyPosts && !state.posts.isNullOrEmpty()) {
                                                R.string.mov_updates_no_music_posts
                                            } else {
                                                R.string.mov_updates_no_posts
                                            }
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (state.focusedUps.isEmpty() && musicOnlyPosts && !state.posts.isNullOrEmpty()) {
                                            TextButton(onClick = { musicOnlyPosts = false }) {
                                                Text(stringResource(R.string.mov_updates_posts_all_follows))
                                            }
                                        }
                                        if (state.hasMorePosts) {
                                            TextButton(onClick = { onLoadPosts(false) }) {
                                                Text(stringResource(R.string.mov_updates_load_more))
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
                                items(displayedPosts, key = { it.id }) { post ->
                                    DynamicPostCard(
                                        post = post,
                                        openActionLabel = biliOpenActionLabel(biliExternalApp),
                                        onOpenPost = {
                                            BiliExternalNavigator.open(
                                                context = context,
                                                target = BiliExternalTarget.DynamicPost(post.id),
                                                preference = biliExternalApp
                                            )
                                        },
                                        onPreviewImage = { previewImageUrl = it },
                                        onInspectVideo = inspect,
                                        onPlayVideo = play,
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                }
                                if (state.hasMorePosts || state.loadingMorePosts) {
                                    item(key = "posts:loadMore") {
                                        LoadMoreRow(
                                            loading = state.loadingMorePosts,
                                            onClick = { onLoadPosts(false) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewImageUrl?.let { url ->
        ImagePreviewDialog(url = url, onDismiss = { previewImageUrl = null })
    }
}

@Composable
private fun LoadMoreRow(loading: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        } else {
            TextButton(onClick = onClick) {
                Text(stringResource(R.string.mov_updates_load_more))
            }
        }
    }
}

@Composable
private fun DynamicPostCard(
    post: BiliPost,
    openActionLabel: String,
    onOpenPost: () -> Unit,
    onPreviewImage: (String) -> Unit,
    onInspectVideo: (UploaderVideo) -> Unit,
    onPlayVideo: (UploaderVideo) -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = openActionLabel, onClick = onOpenPost)
            .padding(horizontal = 6.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (post.up.avatar.isNotBlank()) {
                val avatarReq = remember(context, post.up.avatar) {
                    fastScrollableImageRequest(context, buildBiliThumbnailUrl(post.up.avatar, 96, 96), 96)
                }
                AsyncImage(
                    model = avatarReq,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(30.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = byline(post.up.name, timestamp = post.published, fallbackLabel = post.publishedLabel),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (post.title.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = post.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (post.text.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = post.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (post.images.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            PostImageGrid(images = post.images, onPreviewImage = onPreviewImage)
        }
        post.forwarded?.let { forwarded ->
            Spacer(Modifier.height(8.dp))
            ForwardedPostCard(
                forwarded = forwarded,
                onPreviewImage = onPreviewImage,
                onInspectVideo = onInspectVideo,
                onPlayVideo = onPlayVideo,
            )
        }
    }
}

@Composable
private fun ForwardedPostCard(
    forwarded: BiliForwardedOrigin,
    onPreviewImage: (String) -> Unit,
    onInspectVideo: (UploaderVideo) -> Unit,
    onPlayVideo: (UploaderVideo) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            if (forwarded.authorName.isNotBlank()) {
                Text(
                    text = stringResource(R.string.mov_updates_forwarded_from, forwarded.authorName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (forwarded.video != null) {
                Spacer(Modifier.height(4.dp))
                UpdateRow(forwarded.video, "", onInspectVideo, onPlayVideo)
            } else {
                if (forwarded.text.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = forwarded.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (forwarded.images.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PostImageGrid(images = forwarded.images, onPreviewImage = onPreviewImage)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostImageGrid(
    images: List<String>,
    onPreviewImage: (String) -> Unit,
) {
    val context = LocalContext.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        images.take(9).forEach { rawUrl ->
            val thumbUrl = remember(rawUrl) { buildBiliThumbnailUrl(rawUrl, 320, 320) }
            val request = remember(context, thumbUrl) {
                fastScrollableImageRequest(context, thumbUrl, sizePx = 320)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(MovShapes.RowArtwork)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { onPreviewImage(rawUrl) },
            )
        }
    }
}

@Composable
private fun ImagePreviewDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val request = remember(context, url) {
        offlineCachedImageRequest(context, url, crossfade = false)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.9f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(16.dp),
            )
        }
    }
}
