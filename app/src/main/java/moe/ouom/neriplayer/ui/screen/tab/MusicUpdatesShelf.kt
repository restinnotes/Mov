package moe.ouom.neriplayer.ui.screen.tab

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.component.classical.rememberClassicalTitleDisplay
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowMetadata
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.classicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsBiliAuthDialogs
import moe.ouom.neriplayer.ui.viewmodel.artist.toBiliVideoItem
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.tab.MusicUpdates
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
    val mid = cookies["DedeUserID"]?.toLongOrNull()
        ?.takeIf { !offline && it > 0 && !cookies["SESSDATA"].isNullOrBlank() } ?: 0L
    LifecycleResumeEffect(mid, offline, cookies["SESSDATA"]) {
        vm.bind(mid, offline)
        onPauseOrDispose { }
    }
    // Keep the first grid item stable while credentials load and when signed out.
    return vm
}

@Composable
private fun HomeBiliLogin(onDismiss: () -> Unit, onSuccess: () -> Unit) {
    val auth: BiliAuthViewModel = viewModel(key = "home-bili-login")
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
        showSheet = true,
        initialTab = 0,
        onDismissSheet = onDismiss,
        inlineMsg = message,
        onInlineMsgChange = { message = it },
        vm = auth,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MusicUpdatesShelf(
    vm: MusicUpdatesViewModel,
    offline: Boolean,
    onPlayBatch: (List<SongItem>) -> Unit,
    onPlay: (SongItem) -> Unit,
    showingParts: Boolean,
    onBrowse: (UploaderVideo, () -> Unit) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val radar by vm.radar.collectAsStateWithLifecycle()
    val needsLogin = state.account == 0L || state.loginRequired
    var loginOpen by remember(offline) { mutableStateOf(false) }
    var radarOpen by remember(state.account, offline) { mutableStateOf(false) }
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

    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Subscriptions,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.mov_updates_title),
                    Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!offline && needsLogin) {
                TextButton(onClick = { loginOpen = true }) { Text(stringResource(R.string.login_title)) }
            } else if (!offline) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.loading) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { vm.refresh() }) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.action_refresh))
                        }
                    }
                    IconButton(onClick = openPicker) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.mov_updates_manage),
                            tint = if (state.focusedUp != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    TextButton(onClick = { all = true }) { Text(stringResource(R.string.common_all)) }
                }
            }
        }
        state.focusedUp?.let { up ->
            Row(Modifier.padding(horizontal = 8.dp)) {
                InputChip(
                    selected = true,
                    onClick = { vm.focusUploader(null) },
                    label = { Text(up.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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

        val openRadar = {
            radarOpen = true
            if (radar.videos.isEmpty()) vm.refreshRadar()
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Explore,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(R.string.mov_radar_title),
                Modifier.padding(start = 8.dp).weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (!offline) {
                TextButton(onClick = openRadar) {
                    Text(stringResource(if (radar.videos.isEmpty()) R.string.mov_radar_browse else R.string.common_all))
                }
            }
        }
        if (!offline && radar.videos.isNotEmpty()) {
            radar.videos.take(2).forEach { UpdateRow(it, "", inspect, play) }
        } else {
            Text(
                stringResource(if (offline) R.string.offline_mode_bottom_hint else R.string.mov_radar_source),
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    when {
        loginOpen -> HomeBiliLogin(
            onDismiss = { loginOpen = false },
            onSuccess = {
                loginOpen = false
                if (vm.state.value.loginRequired) vm.refresh()
            },
        )
        radarOpen && !showingParts -> ModalBottomSheet(
            onDismissRequest = { radarOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.mov_radar_title),
                        Modifier.weight(1f).padding(start = 8.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (radar.videos.isNotEmpty()) {
                        TextButton(onClick = {
                            radarOpen = false
                            onPlayBatch(radar.videos.map { it.toBiliVideoItem().toSongItem() })
                        }) { Text(stringResource(R.string.player_play_all)) }
                    }
                    if (radar.expired) {
                        TextButton(onClick = {
                            radarOpen = false
                            loginOpen = true
                        }) { Text(stringResource(R.string.login_title)) }
                    } else if (radar.loading) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = vm::refreshRadar) {
                            Text(stringResource(if (radar.failed) R.string.action_retry else R.string.mov_radar_next))
                        }
                    }
                }
                Text(
                    stringResource(when {
                        radar.expired -> R.string.mov_updates_expired
                        radar.failed -> R.string.mov_radar_failed
                        radar.emptyBatch -> R.string.mov_radar_empty
                        else -> R.string.mov_radar_source
                    }),
                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                androidx.compose.runtime.key(radar.videos.firstOrNull()?.bvid) {
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(radar.videos, key = { it.bvid }) { video ->
                            UpdateRow(video, "", { onBrowse(it) { radarOpen = false } }, play)
                        }
                    }
                }
            }
        }
        choosing -> ModalBottomSheet(
            onDismissRequest = { choosing = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            SingleUpPickerSheet(state) { picked ->
                choosing = false
                vm.focusUploader(picked)
            }
        }
        all && !showingParts -> ModalBottomSheet(
            onDismissRequest = { all = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            MusicUpdatesList(
                state = state,
                onPickUp = openPicker,
                onClearUp = { vm.focusUploader(null) },
                onLoadMoreVideos = vm::loadMoreVideos,
                onLoadPosts = vm::loadPosts,
                inspect = inspect,
                play = play,
            )
        }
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
private fun SingleUpPickerSheet(state: MusicUpdates, onSelect: (BiliFollow?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val candidates = remember(state.follows, state.videos, state.musicUploaderMids, state.focusedUp) {
        val byMid = linkedMapOf<Long, BiliFollow>()
        state.focusedUp?.let { byMid[it.mid] = it }
        for (entry in state.videos) {
            val v = entry.video
            if (v.uploaderMid > 0L && v.uploaderName.isNotBlank()) {
                byMid.putIfAbsent(v.uploaderMid, BiliFollow(v.uploaderMid, v.uploaderName, "", ""))
            }
        }
        for (follow in state.follows) {
            byMid[follow.mid] = follow
        }
        byMid.values.sortedWith(
            compareByDescending<BiliFollow> { it.mid == state.focusedUp?.mid }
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
        Text(
            stringResource(R.string.mov_updates_manage),
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.mov_updates_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                    val selected = state.focusedUp == null
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onSelect(null) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp)
                                .clip(RoundedCornerShape(5.dp))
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
                            subtitle = stringResource(R.string.mov_updates_all_ups_desc),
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
                    val selected = state.focusedUp?.mid == up.mid
                    val subtitle = buildString {
                        if (up.mid in state.musicUploaderMids) {
                            append(stringResource(R.string.mov_updates_music_badge))
                            if (up.sign.isNotBlank()) append(" · ")
                        }
                        append(up.sign)
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onSelect(up) }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MovRecordingArtwork(up.avatar, false)
                        MovRecordingContent(
                            title = up.name,
                            subtitle = subtitle,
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
    var postsTab by remember { mutableStateOf(false) }
    var musicOnlyPosts by remember { mutableStateOf(true) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val biliExternalApp = rememberBiliExternalAppPreference()

    LaunchedEffect(postsTab, state.focusedUp?.mid) {
        if (postsTab && state.posts == null) onLoadPosts(true)
    }

    val displayedPosts = remember(state.posts, musicOnlyPosts, state.focusedUp?.mid) {
        val list = state.posts.orEmpty()
        if (state.focusedUp != null || !musicOnlyPosts) list else list.filter { it.isMusicRelated }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(!postsTab, { postsTab = false }, { Text(stringResource(R.string.mov_updates_videos)) })
            FilterChip(postsTab, { postsTab = true }, { Text(stringResource(R.string.mov_updates_posts)) })
            Spacer(Modifier.weight(1f))
            val focused = state.focusedUp
            if (focused != null) {
                InputChip(
                    selected = true,
                    onClick = onClearUp,
                    label = { Text(focused.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.mov_updates_all_ups),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            } else {
                IconButton(onClick = onPickUp) {
                    Icon(Icons.Outlined.Tune, stringResource(R.string.mov_updates_manage))
                }
            }
        }
        if (postsTab && state.focusedUp == null) {
            Row(
                Modifier.padding(top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = musicOnlyPosts,
                    onClick = { musicOnlyPosts = true },
                    label = { Text(stringResource(R.string.mov_updates_posts_music_only)) },
                )
                FilterChip(
                    selected = !musicOnlyPosts,
                    onClick = { musicOnlyPosts = false },
                    label = { Text(stringResource(R.string.mov_updates_posts_all_follows)) },
                )
            }
        }
        if (postsTab && state.postsFailed) {
            TextButton(onClick = { onLoadPosts(state.posts.isNullOrEmpty()) }) {
                Text(stringResource(R.string.mov_updates_failed) + " · " + stringResource(R.string.action_retry))
            }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            if (!postsTab) {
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
            } else {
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
                                    if (state.focusedUp == null && musicOnlyPosts && !state.posts.isNullOrEmpty()) {
                                        R.string.mov_updates_no_music_posts
                                    } else {
                                        R.string.mov_updates_no_posts
                                    }
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.focusedUp == null && musicOnlyPosts && !state.posts.isNullOrEmpty()) {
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
                    .clip(RoundedCornerShape(8.dp))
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
