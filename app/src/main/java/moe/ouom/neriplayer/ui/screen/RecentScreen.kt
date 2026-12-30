package moe.ouom.neriplayer.ui.screen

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
 * File: moe.ouom.neriplayer.ui.screen/RecentScreen
 * Updated: 2026/3/23
 */


import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlin.random.Random
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.core.classical.classicalRecentWorks
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.history.toSongItem
import moe.ouom.neriplayer.data.local.media.displayAlbum
import moe.ouom.neriplayer.data.local.media.isLocalSong
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.system.FavoritesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.netease.neteaseAccessTag
import moe.ouom.neriplayer.ui.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.component.NeteaseVipBadge
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.YouTubeExternalNavigator
import moe.ouom.neriplayer.util.platform.YouTubeExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference
import moe.ouom.neriplayer.ui.component.classical.MovRecordingArtwork
import moe.ouom.neriplayer.ui.component.classical.MovRecordingContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.ui.component.classical.MovRecordingLeadingColumn
import moe.ouom.neriplayer.ui.component.classical.rememberRecentRecordingRowText
import moe.ouom.neriplayer.ui.component.classical.rememberRecentRecordingText
import moe.ouom.neriplayer.ui.component.classical.rememberSingleBiliTitle
import moe.ouom.neriplayer.ui.component.classical.unescapeRecordingText
import moe.ouom.neriplayer.ui.component.download.SongDownloadSubtitle
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import moe.ouom.neriplayer.ui.feedback.NeriSnackbarHost
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.playlist.ClassicalPlaylistPlaybackActions
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.format.formatDuration
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import moe.ouom.neriplayer.util.search.SearchTextMatcher

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("AssignedValueIsNeverRead")
fun RecentScreen(
    onBack: () -> Unit = {},
    onSongClick: (List<SongItem>, Int) -> Unit,
    offlineMode: Boolean = false,
    onSongPlayPreservingQueue: (SongItem) -> Unit = { onSongClick(listOf(it), 0) }
) {
    val classical = ClassicalLowPower.enabled
    val language = if (classical) {
        AppContainer.settingsRepo.classicalMetadataLanguageFlow
            .collectAsStateWithLifecycle(initialValue = ClassicalMetadataLanguage.ENGLISH).value
    } else ClassicalMetadataLanguage.ENGLISH
    val repo = AppContainer.playHistoryRepo
    val history by repo.historyFlow.collectAsStateWithLifecycle()

    // 可播放的 SongItem 列表；古典模式下按 B 站稿件聚合，点击直接跳转该稿件最新播放的历史记录
    val rawSongs: List<SongItem> = remember(history) {
        history.map { it.toSongItem() }
    }
    val classicalGroups: List<ClassicalRecentPlayback> = remember(rawSongs, classical) {
        if (classical) classicalRecentWorks(rawSongs, currentSong = null) else emptyList()
    }
    val groupByLatestKey: Map<String, ClassicalRecentPlayback> = remember(classicalGroups) {
        classicalGroups.associateBy { it.song.stableKey() }
    }
    val baseSongs: List<SongItem> = remember(rawSongs, classicalGroups, classical) {
        if (classical) classicalGroups.map { it.song } else rawSongs
    }

    val context = LocalContext.current
    val mini = LocalMiniPlayerHeight.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val localPlaylistRepo = remember(context) {
        LocalPlaylistRepository.getInstance(context)
    }
    val allLocalPlaylists by localPlaylistRepo.playlists.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )
    val favoriteSongs = remember(allLocalPlaylists, context) {
        FavoritesPlaylist.firstOrNull(allLocalPlaylists, context)?.songs.orEmpty()
    }
    val favoriteAddedText = stringResource(R.string.favorite_added)
    val favoriteRemovedText = stringResource(R.string.favorite_removed)
    fun toggleSongFavorite(song: SongItem, isFavoriteSong: Boolean) {
        val message = if (isFavoriteSong) favoriteRemovedText else favoriteAddedText
        scope.launchLocalPlaylistMutation(
            operation = "toggleRecentSongFavorite",
            onResult = { result ->
                if (result.isSuccess) {
                    scope.launch {
                        snackbarHostState.showNeriSnackbar(message)
                    }
                }
            }
        ) {
            if (isFavoriteSong) {
                localPlaylistRepo.removeFromFavorites(song)
            } else {
                localPlaylistRepo.addToFavorites(song)
            }
        }
    }

    // 搜索
    var showSearch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val displayedSongs = remember(baseSongs, query, context, groupByLatestKey) {
        SearchTextMatcher.filterAndRank(query, baseSongs) { song ->
            val group = groupByLatestKey[song.stableKey()]
            listOfNotNull(
                song.name,
                song.artist,
                song.customName,
                song.customArtist,
                song.displayAlbum(context),
                song.localFileName,
                song.localFilePath,
                song.originalName,
                song.originalArtist,
                group?.title,
                group?.lastPartTitle,
            )
        }
    }

    // 多选
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun exitSelection() {
        selectionMode = false
        selectedKeys = emptySet()
    }
    fun toggleSelect(key: String) {
        val updated = if (selectedKeys.contains(key)) {
            selectedKeys - key
        } else {
            selectedKeys + key
        }
        if (selectionMode && updated.isEmpty()) {
            exitSelection()
        } else {
            selectedKeys = updated
        }
    }

    // 当前播放态
    val currentSong by PlayerManager.currentSongFlow.collectAsStateWithLifecycle()
    val isPlaying by PlayerManager.isPlayingFlow.collectAsStateWithLifecycle()
    val downloadPresenceVersion by GlobalDownloadManager.downloadPresenceVersion.collectAsStateWithLifecycle()

    // 清空确认
    var details by remember { mutableStateOf<ClassicalRecentPlayback?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var pendingDeleteSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                NeriSnackbarHost(
                    hostState = snackbarHostState,
                    bottomPadding = mini
                )
            },
            topBar = {
                if (!selectionMode) {
                    TopAppBar(
                        title = {
                            Text(
                                stringResource(R.string.recent_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            HapticIconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back)
                                )
                            }
                        },
                        actions = {
                            HapticIconButton(onClick = {
                                showSearch = !showSearch
                                if (!showSearch) query = ""
                            }) {
                                Icon(
                                    Icons.Filled.Search,
                                    contentDescription = stringResource(R.string.cd_search)
                                )
                            }

                            if (classical) {
                                RecentPlaybackAction(
                                    icon = Icons.Outlined.DeleteOutline,
                                    label = stringResource(R.string.recent_clear),
                                    enabled = history.isNotEmpty(),
                                    onClick = { showClearConfirm = true },
                                )
                            } else {
                                // 全部播放
                                HapticIconButton(
                                    onClick = {
                                        if (displayedSongs.isNotEmpty()) onSongClick(displayedSongs, 0)
                                    },
                                    enabled = displayedSongs.isNotEmpty()
                                ) {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription = stringResource(R.string.cd_play_all)
                                    )
                                }

                                RecentPlaybackActions(
                                    canShuffle = displayedSongs.isNotEmpty(),
                                    canClear = history.isNotEmpty(),
                                    onShuffle = {
                                        if (displayedSongs.isNotEmpty()) {
                                            val idx = Random.nextInt(displayedSongs.size)
                                            onSongClick(displayedSongs, idx)
                                        }
                                    },
                                    onClear = { if (history.isNotEmpty()) showClearConfirm = true }
                                )
                            }
                        },
                        windowInsets = WindowInsets.statusBars,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                } else {
                    val allSelected =
                        selectedKeys.size == displayedSongs.size && displayedSongs.isNotEmpty()
                    TopAppBar(
                        title = {
                            Text(
                                pluralStringResource(
                                    R.plurals.common_selected_count,
                                    selectedKeys.size,
                                    selectedKeys.size
                                )
                            )
                        },
                        navigationIcon = {
                            HapticIconButton(onClick = { exitSelection() }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_exit_select)
                                )
                            }
                        },
                        actions = {
                            // 全选/取消全选
                            HapticTextButton(onClick = {
                                selectedKeys = if (allSelected) {
                                    emptySet()
                                } else {
                                    displayedSongs.map { it.stableKey() }.toSet()
                                }
                            }) {
                                Text(
                                    if (allSelected) {
                                        stringResource(R.string.action_deselect_all)
                                    } else {
                                        stringResource(R.string.action_select_all)
                                    }
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            HapticIconButton(
                                enabled = selectedKeys.isNotEmpty(),
                                onClick = {
                                    val selectedSongs = displayedSongs
                                        .filter { it.stableKey() in selectedKeys }
                                        .flatMap { song ->
                                            groupByLatestKey[song.stableKey()]?.groupSongs ?: listOf(song)
                                        }
                                    if (selectedSongs.isNotEmpty()) {
                                        pendingDeleteSongs = selectedSongs
                                        showDeleteConfirm = true
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteForever,
                                    contentDescription = stringResource(R.string.action_delete)
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            // 播放所选
                            HapticTextButton(
                                enabled = selectedKeys.isNotEmpty(),
                                onClick = {
                                    val list =
                                        displayedSongs.filter { it.stableKey() in selectedKeys }
                                    if (list.isNotEmpty()) {
                                        onSongClick(list, 0)
                                        exitSelection()
                                    }
                                }
                            ) { Text(stringResource(R.string.player_play_selected)) }
                        },
                        windowInsets = WindowInsets.statusBars,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            }
        ) { padding ->
            if (history.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) { Text(stringResource(R.string.recent_no_history)) }
                return@Scaffold
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                AnimatedVisibility(showSearch && !selectionMode) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text(stringResource(R.string.search_recent)) },
                        singleLine = true
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp + mini)
                ) {
                    if (classical && displayedSongs.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.search_no_match),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (classical && !selectionMode) {
                        item(key = "classical_recent_actions") {
                            val shuffleEnabled by PlayerManager.shuffleModeFlow.collectAsStateWithLifecycle()
                            val repeatMode by PlayerManager.repeatModeFlow.collectAsStateWithLifecycle()
                            ClassicalPlaylistPlaybackActions(
                                hasSongs = displayedSongs.isNotEmpty(),
                                shuffleEnabled = shuffleEnabled,
                                repeatMode = repeatMode,
                                onPlay = {
                                    if (displayedSongs.isNotEmpty()) {
                                        val index = if (shuffleEnabled) Random.nextInt(displayedSongs.size) else 0
                                        onSongClick(displayedSongs, index)
                                    }
                                },
                                onToggleShuffle = { PlayerManager.setShuffle(!shuffleEnabled) },
                                onCycleRepeatMode = { PlayerManager.cycleRepeatMode() },
                            )
                        }
                    }
                    itemsIndexed(
                        items = displayedSongs,
                        key = { index, s -> s.id to index }
                    ) { index, song ->
                        val isFavoriteSong = favoriteSongs.any { it.sameIdentityAs(song) }
                        val group = groupByLatestKey[song.stableKey()]
                        RecentRowRich(
                            index = index + 1,
                            song = song,
                            recentGroup = group,
                            language = language,
                            downloadPresenceVersion = downloadPresenceVersion,
                            selectionMode = selectionMode,
                            selected = song.stableKey() in selectedKeys,
                            isCurrentSong = currentSong?.sameIdentityAs(song) == true,
                            isPlaying = currentSong?.sameIdentityAs(song) == true && isPlaying,
                            onToggleSelect = { toggleSelect(song.stableKey()) },
                            onLongPress = {
                                if (!selectionMode) {
                                    selectionMode = true
                                    selectedKeys = setOf(song.stableKey())
                                } else {
                                    toggleSelect(song.stableKey())
                                }
                            },
                            onClick = {
                                context.performHapticFeedback()
                                if (selectionMode) {
                                    toggleSelect(song.stableKey())
                                } else {
                                    val pos =
                                        displayedSongs.indexOfFirst { it.sameIdentityAs(song) }
                                    if (pos >= 0) {
                                        if (moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled) {
                                            onSongPlayPreservingQueue(song)
                                        } else onSongClick(displayedSongs, pos)
                                    }
                                }
                            },
                            moreMenu = {
                                var showMenu by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { showMenu = true }) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            contentDescription = stringResource(R.string.cd_more)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showMenu,
                                        onDismissRequest = { showMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(stringResource(R.string.local_playlist_play_next))
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                PlayerManager.addToQueueNext(song)
                                                showMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(stringResource(R.string.playlist_add_to_end))
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                PlayerManager.addToQueueEnd(song)
                                                showMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(
                                                        if (isFavoriteSong) {
                                                            R.string.favorite_remove
                                                        } else {
                                                            R.string.favorite_add
                                                        }
                                                    )
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isFavoriteSong) {
                                                        Icons.Filled.Favorite
                                                    } else {
                                                        Icons.Outlined.FavoriteBorder
                                                    },
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                toggleSongFavorite(song, isFavoriteSong)
                                                showMenu = false
                                            }
                                        )
                                        val biliTarget = remember(song) { BiliExternalTarget.fromSong(song) }
                                        if (biliTarget != null) {
                                            val biliExternalApp = rememberBiliExternalAppPreference()
                                            DropdownMenuItem(
                                                text = { Text(biliOpenActionLabel(biliExternalApp)) },
                                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                                onClick = {
                                                    showMenu = false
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
                                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                                                onClick = {
                                                    showMenu = false
                                                    YouTubeExternalNavigator.open(
                                                        context = context,
                                                        target = youtubeTarget
                                                    )
                                                }
                                            )
                                        }
                                        if (group != null) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.classical_song_details)) },
                                                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                                onClick = {
                                                    showMenu = false
                                                    details = group
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            offlineMode = offlineMode
                        )
                    }
                }
            }
        }
    }

    details?.let { group ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(stringResource(R.string.classical_song_details)) },
            text = {
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        val song = group.song
                        val text = rememberRecentRecordingText(group, language)
                        Text(text.title, style = MaterialTheme.typography.titleMedium)
                        if (text.subtitle.isNotBlank()) {
                            Text(text.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val bili = group.source == MovRecordingSource.BILIBILI
                        val singleTitle = rememberSingleBiliTitle(song)
                        val originals = (if (singleTitle != null) listOf(singleTitle)
                            else listOfNotNull(group.title, group.lastPartTitle, song.originalName))
                            .map { it.unescapeRecordingText() }
                            .filter { it.isNotBlank() && it != text.title }
                            .distinct()
                        originals.forEach { original ->
                            val label = when {
                                !bili -> R.string.mov_smart_playlist_original_title
                                original == group.title.unescapeRecordingText() -> R.string.bili_playlist_original_title
                                else -> R.string.classical_parts_original_title
                            }
                            Text(
                                stringResource(label),
                                modifier = Modifier.padding(top = 14.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(original, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (bili) {
                            classicalRecordingCredit(song).uploader?.let {
                                Text(
                                    stringResource(R.string.bili_playlist_row_uploader, it),
                                    modifier = Modifier.padding(top = 12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (song.artist.isNotBlank() && !text.subtitle.contains(song.artist, ignoreCase = true)) {
                            Text(song.artist, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                HapticTextButton(onClick = { details = null }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    // 清空确认弹窗
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.recent_clear)) },
            text = { Text(stringResource(R.string.recent_clear_confirm)) },
            confirmButton = {
                HapticTextButton(
                    onClick = {
                        repo.clear()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = {
                HapticTextButton(onClick = { showClearConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // 删除确认弹窗 (单条/多选共用)
    if (showDeleteConfirm) {
        val deleteCount = pendingDeleteSongs.size
        val deleteMessage = if (deleteCount <= 1) {
            val songName = pendingDeleteSongs.firstOrNull()?.displayName().orEmpty()
            stringResource(R.string.download_delete_confirm, songName)
        } else {
            pluralStringResource(
                R.plurals.download_delete_selected_confirm,
                deleteCount,
                deleteCount
            )
        }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.dialog_confirm_delete)) },
            text = { Text(deleteMessage) },
            confirmButton = {
                HapticTextButton(onClick = {
                    if (pendingDeleteSongs.isNotEmpty()) {
                        repo.removeSongs(pendingDeleteSongs)
                        if (selectionMode) {
                            exitSelection()
                        }
                    }
                    pendingDeleteSongs = emptyList()
                    showDeleteConfirm = false
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                HapticTextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // 多选优先返回退出
    BackHandler(enabled = selectionMode) { exitSelection() }
}

@Composable
internal fun RecentPlaybackActions(
    canShuffle: Boolean,
    canClear: Boolean,
    onShuffle: () -> Unit,
    onClear: () -> Unit
) {
    RecentPlaybackAction(
        icon = Icons.Outlined.Shuffle,
        label = stringResource(R.string.player_shuffle_play),
        enabled = canShuffle,
        onClick = onShuffle
    )
    RecentPlaybackAction(
        icon = Icons.Outlined.DeleteOutline,
        label = stringResource(R.string.recent_clear),
        enabled = canClear,
        onClick = onClear
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecentPlaybackAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        HapticIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(icon, contentDescription = label)
        }
    }
}

@Composable
private fun RecentRowRich(
    index: Int,
    song: SongItem,
    recentGroup: ClassicalRecentPlayback?,
    language: ClassicalMetadataLanguage,
    downloadPresenceVersion: Int,
    selectionMode: Boolean,
    selected: Boolean,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onToggleSelect: () -> Unit,
    onLongPress: () -> Unit,
    onClick: () -> Unit,
    moreMenu: @Composable () -> Unit,
    offlineMode: Boolean
) {
    val coverUrl = rememberSongDisplayCoverUrl(song)
    val downloaded = remember(downloadPresenceVersion, song) {
        GlobalDownloadManager.hasDownloadedSongCached(song)
    }
    if (recentGroup != null) {
        val rowText = rememberRecentRecordingRowText(recentGroup, language)
        val colors = MaterialTheme.colorScheme
        val current = isCurrentSong && !selectionMode
        val currentLabel = stringResource(R.string.nowplaying_queue_current_item)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .clip(MovShapes.Row)
                .background(when {
                    selected -> colors.secondaryContainer.copy(alpha = 0.64f)
                    current -> colors.primaryContainer.copy(alpha = 0.55f)
                    else -> Color.Transparent
                })
                .semantics {
                    if (selectionMode) {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(selected)
                    } else if (current) stateDescription = currentLabel
                }
                .combinedClickable(
                    onClick = if (selectionMode) onToggleSelect else onClick,
                    onLongClick = onLongPress,
                )
                .padding(start = 8.dp, end = if (selectionMode) 8.dp else 0.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                    Checkbox(checked = selected, onCheckedChange = null)
                }
            } else {
                MovRecordingLeadingColumn(
                    cover = coverUrl,
                    offlineMode = offlineMode,
                    durationMs = song.durationMs,
                    current = current,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = rowText.title,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 21.sp),
                    fontWeight = FontWeight.Medium,
                    color = if (current) colors.primary else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val neteaseAccessTag = song.neteaseAccessTag()
                ClassicalRecordingRowMetadata(
                    line = rowText,
                    color = colors.onSurfaceVariant,
                    source = recentGroup.source,
                    endContent = if (downloaded || neteaseAccessTag != null) {
                        {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                neteaseAccessTag?.let { tag ->
                                    NeteaseVipBadge(tag = tag)
                                }
                                if (downloaded) {
                                    Icon(
                                        Icons.Outlined.DownloadDone,
                                        contentDescription = stringResource(R.string.cd_downloaded),
                                        modifier = Modifier.size(14.dp),
                                        tint = colors.primary,
                                    )
                                }
                            }
                        }
                    } else null,
                )
            }
            if (!selectionMode) moreMenu()
        }
        return
    }

    val ctx = LocalContext.current
    val coverSize = 52.dp
    val primaryTitle = remember(song) {
        if (song.isLocalSong()) {
            song.localFileName?.takeIf { it.isNotBlank() } ?: song.displayName()
        } else {
            song.displayName()
        }
    }
    val secondaryText = remember(song) {
        buildList {
            if (song.isLocalSong()) {
                song.displayName()
                    .takeIf { it.isNotBlank() && it != primaryTitle }
                    ?.let(::add)
            }
            song.displayArtist().takeIf { it.isNotBlank() }?.let(::add)
            add(formatDuration(song.durationMs))
        }.joinToString(" · ")
    }
    val rowScale by animateFloatAsState(
        targetValue = if (isCurrentSong) 1.01f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "recent-row-scale"
    )
    val rowShape = MovShapes.Row
    val rowContainerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowContainerColor)
            .combinedClickable(
                onClick = {
                    if (selectionMode) {
                        onToggleSelect()
                    } else {
                        onClick()
                    }
                },
                onLongClick = onLongPress
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 序号 / 播放指示
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() }
                )
            } else if (isCurrentSong) {
                PlayingIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    animate = isPlaying
                )
            } else {
                Text(
                    text = index.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 封面
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = offlineCachedImageRequest(
                    context = ctx,
                    data = coverUrl,
                    sizePx = 192,
                    allowHardware = false,
                    offlineMode = offlineMode
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(coverSize)
                    .clip(MovShapes.RowArtwork)
            )
        } else {
            Spacer(Modifier.size(coverSize))
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    primaryTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f, fill = false)
                )
                song.neteaseAccessTag()?.let { tag ->
                    NeteaseVipBadge(tag = tag)
                }
            }
            SongDownloadSubtitle(
                text = secondaryText,
                downloaded = downloaded,
                contentDescription = stringResource(R.string.cd_downloaded),
            )
        }

        // 右侧更多
        moreMenu()
    }
}


/** 播放中指示 */
@Composable
private fun PlayingIndicator(color: Color, animate: Boolean) {
    // 三条不同节奏/相位的无限动画
    val t = rememberInfiniteTransition(label = "playing")
    val flatHeight = 8f
    val transitionSpec: FiniteAnimationSpec<Float> =
        if (animate) snap() else tween(durationMillis = 180, easing = FastOutSlowInEasing)
    val animatedH1 by t.animateFloat(
        initialValue = 6f, targetValue = 18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar1"
    )
    val animatedH2 by t.animateFloat(
        initialValue = 10f, targetValue = 22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 680, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar2"
    )
    val animatedH3 by t.animateFloat(
        initialValue = 8f, targetValue = 16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing, delayMillis = 90),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar3"
    )
    val h1 by animateFloatAsState(
        targetValue = if (animate) animatedH1 else flatHeight,
        animationSpec = transitionSpec,
        label = "bar1Hold"
    )
    val h2 by animateFloatAsState(
        targetValue = if (animate) animatedH2 else flatHeight,
        animationSpec = transitionSpec,
        label = "bar2Hold"
    )
    val h3 by animateFloatAsState(
        targetValue = if (animate) animatedH3 else flatHeight,
        animationSpec = transitionSpec,
        label = "bar3Hold"
    )

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(24.dp)) {
        Box(
            Modifier
                .width(3.dp)
                .height(h1.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
        Spacer(Modifier.width(3.dp))
        Box(
            Modifier
                .width(3.dp)
                .height(h2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
        Spacer(Modifier.width(3.dp))
        Box(
            Modifier
                .width(3.dp)
                .height(h3.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
    }
}
