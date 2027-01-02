package moe.ouom.neriplayer.ui.screen.source

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.ui.component.classical.biliChapterItems
import moe.ouom.neriplayer.ui.component.classical.sourceTimestampLinkStyle
import moe.ouom.neriplayer.core.classical.source.BiliSourceIntro
import moe.ouom.neriplayer.core.classical.source.SourceCommentProvider
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentOnPrimaryContainer
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentPrimary
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentPrimaryContainer
import moe.ouom.neriplayer.ui.theme.MovShapes
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel
import moe.ouom.neriplayer.util.platform.BiliExternalNavigator
import moe.ouom.neriplayer.util.platform.BiliExternalTarget
import moe.ouom.neriplayer.util.platform.biliOpenActionLabel
import moe.ouom.neriplayer.util.platform.rememberBiliExternalAppPreference

/**
 * 1:1 BBPlayer 风格评论区页面。
 *
 * 结构：
 * - 横屏独立页保留返回和标题；精选/最新与评论共用同一个滚动列表。
 * - 列表项 (1:1 BBPlayer CommentItem)：
 *   - 左侧 40dp 圆形头像
 *   - 右侧：
 *     - 用户名 (14sp 粗体 secondary) + 相对时间 (刚刚/x分钟前/x小时前/昨天/日期)
 *     - 正文 (15sp, 行高 22sp) + 行内表情 + 可点击时间戳
 *     - 图片九宫格 (100x100，点击弹窗大图预览)
 *     - 操作栏：点赞 (拇指图标 16dp + 点赞数) + 回复 (气泡图标 16dp + 回复数)
 *     - 回复预览气泡 (surfaceVariant 底色，12dp 圆角，8dp 内边距)：
 *       最多展示 3 条 "<粗体作者>: 内容"，超出展示 "查看全部 X 条回复" (primary 强调色)
 *     - 点击展开完整楼中楼回复
 *   - 评论项之间带浅色细分割线 (HorizontalDivider)
 */
private val LocalEmbeddedComments = compositionLocalOf { false }

@Composable
internal fun ClassicalCommentsScreen(
    viewModel: ClassicalSourceViewModel,
    expectedBvid: String?,
    sourcePartKey: String?,
    sourcePartCid: Long?,
    unsupportedComments: Boolean,
    chapters: BiliPartChapters?,
    seekEnabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onBack: () -> Unit,
    embedded: Boolean = false,
    isActivePage: Boolean = true,
    isNearPage: Boolean = isActivePage,
    modifier: Modifier = Modifier,
    expectedSourceKey: String? = expectedBvid?.let { "bilibili:$it" }
) {
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val embeddedScrimColor = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.24f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.56f)
    }
    val embeddedComposerSurfaceColor = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.80f)
    }
    CompositionLocalProvider(LocalEmbeddedComments provides embedded) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (embedded) embeddedScrimColor
                else MaterialTheme.colorScheme.background
            )
            .then(if (embedded) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars))
    ) {
        if (embedded && !isNearPage) {
            // 用户停留在主播放页时，保持离屏评论页零订阅、零列表重建与零离屏绘制；
            // 手指左滑 1px 进入附近区域时立刻挂载已由 ViewModel 预热完毕的评论状态。
            return@Column
        }
        if (unsupportedComments) {
            if (!embedded) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.classical_comments_unsupported),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        // The VM preloads asynchronously. Don't present the last track's timestamp
        // as a link into a new song during the frame before onSongChanged takes effect.
        val loadedState by viewModel.uiState.collectAsStateWithLifecycle()
        val state = if (loadedState.sourceKey == expectedSourceKey.orEmpty()) loadedState else remember(expectedBvid, expectedSourceKey) {
            ClassicalSourceViewModel.SourceUiState(
                bvid = expectedBvid.orEmpty(),
                sourceKey = expectedSourceKey.orEmpty(),
                intro = if (expectedSourceKey == null) ClassicalSourceViewModel.IntroState.Empty
                    else ClassicalSourceViewModel.IntroState.Loading
            )
        }
        if (!embedded) Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                }
                Text(stringResource(R.string.classical_source_page_action),
                    style = MaterialTheme.typography.titleLarge)
            }
        }

        var commentInputText by remember { mutableStateOf("") }
        val context = LocalContext.current

        LaunchedEffect(state.sendResultEvent) {
            state.sendResultEvent?.let { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                viewModel.clearSendResultEvent()
            }
        }

        SourceCommentsContent(
            state = state,
            sourcePartKey = sourcePartKey,
            sourcePartCid = sourcePartCid,
            chapters = chapters,
            seekEnabled = seekEnabled,
            onSortChange = viewModel::setCommentSort,
            onLoadMore = viewModel::loadMore,
            onRetry = viewModel::retry,
            onToggleReplies = viewModel::toggleReplies,
            onLoadMoreReplies = viewModel::loadMoreReplies,
            onReplyTarget = viewModel::setReplyTarget,
            onToggleOriginalIntro = viewModel::toggleOriginalIntro,
            onToggleCommentOriginal = viewModel::toggleCommentOriginal,
            onSeekTo = onSeekTo,
            isActivePage = isActivePage,
            modifier = Modifier.weight(1f)
        )

        // 底部评论/回复发送栏
        if (embedded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        }
        Surface(
            color = if (embedded) embeddedComposerSurfaceColor else MaterialTheme.colorScheme.surface,
            tonalElevation = if (embedded) 0.dp else 4.dp,
            shadowElevation = if (embedded) 0.dp else 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                val target = state.replyTarget
                if (target != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.source_reply_to_user, target.targetUserName),
                            style = MaterialTheme.typography.bodySmall,
                            color = nowPlayingAccentPrimary(),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .clickable { viewModel.setReplyTarget(null) }
                                .padding(horizontal = 6.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = commentInputText,
                        onValueChange = { commentInputText = it },
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (embedded) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        singleLine = false,
                        maxLines = 4,
                        decorationBox = { innerTextField ->
                            if (commentInputText.isBlank()) {
                                Text(
                                    text = if (target != null) {
                                        stringResource(R.string.source_reply_to_user_hint, target.targetUserName)
                                    } else when (state.provider) {
                                        SourceCommentProvider.NETEASE -> stringResource(R.string.source_comment_hint_netease)
                                        SourceCommentProvider.QQ -> stringResource(R.string.source_comment_hint_qq)
                                        else -> stringResource(R.string.source_comment_hint_default)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            innerTextField()
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            viewModel.sendComment(commentInputText) {
                                commentInputText = ""
                            }
                        },
                        enabled = commentInputText.isNotBlank() && !state.sending
                    ) {
                        if (state.sending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.source_comment_send),
                                tint = if (commentInputText.isNotBlank()) {
                                    nowPlayingAccentPrimary()
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
internal fun SourceIntroContent(
    introState: ClassicalSourceViewModel.IntroState,
    modifier: Modifier = Modifier
) {
    when (introState) {
        ClassicalSourceViewModel.IntroState.Loading -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        ClassicalSourceViewModel.IntroState.Empty -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.source_comments_empty_for_song),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        is ClassicalSourceViewModel.IntroState.ExternalReady -> {
            val target = introState.target
            val providerLabel = when (target.provider) {
                SourceCommentProvider.NETEASE -> stringResource(R.string.platform_netease)
                SourceCommentProvider.QQ -> stringResource(R.string.qq_source)
                SourceCommentProvider.BILIBILI -> stringResource(R.string.platform_bilibili)
            }
            Column(modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(providerLabel, style = MaterialTheme.typography.labelMedium, color = nowPlayingAccentPrimary())
                if (target.title.isNotBlank()) Text(target.title, style = MaterialTheme.typography.titleMedium)
                if (target.subtitle.isNotBlank()) Text(target.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ClassicalSourceViewModel.IntroState.Error -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.source_intro_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        is ClassicalSourceViewModel.IntroState.Ready -> {
            val intro = introState.intro
            val context = LocalContext.current
            val biliExternalApp = rememberBiliExternalAppPreference()
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "intro-header") {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        if (!intro.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = intro.coverUrl,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(112.dp)
                                    .clip(MovShapes.CardArtwork)
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = intro.title,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = intro.uploaderName.ifBlank { stringResource(R.string.source_uploader_unknown) },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (intro.pubdateSec > 0L) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = formatCommentRelativeTime(
                                        intro.pubdateSec * 1000L,
                                        System.currentTimeMillis()
                                    ).ifBlank { "" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (intro.desc.isNotBlank()) {
                    item(key = "intro-desc") {
                        SelectionContainer {
                            Text(
                                text = intro.desc,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                item(key = "intro-link") {
                    Row(
                        modifier = Modifier.clickable {
                            BiliExternalNavigator.open(
                                context = context,
                                target = BiliExternalTarget.Video(
                                    bvid = intro.bvid,
                                    aid = intro.aid.takeIf { it > 0L }
                                ),
                                preference = biliExternalApp
                            )
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = nowPlayingAccentPrimary()
                        )
                        Text(
                            text = biliOpenActionLabel(biliExternalApp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = nowPlayingAccentPrimary()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceCommentsContent(
    state: ClassicalSourceViewModel.SourceUiState,
    sourcePartKey: String?,
    sourcePartCid: Long?,
    chapters: BiliPartChapters?,
    seekEnabled: Boolean,
    onSortChange: (ClassicalSourceViewModel.CommentSort) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onToggleReplies: (String) -> Unit,
    onLoadMoreReplies: (String) -> Unit,
    onReplyTarget: (ClassicalSourceViewModel.ReplyTarget) -> Unit,
    onToggleOriginalIntro: () -> Unit,
    onToggleCommentOriginal: (String) -> Unit,
    onSeekTo: (Long) -> Unit,
    isActivePage: Boolean = true,
    modifier: Modifier = Modifier
) {
    val comments = state.comments
    if (state.intro == ClassicalSourceViewModel.IntroState.Empty && chapters?.chapters.isNullOrEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.source_comments_empty_for_song),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    val nowMs = remember { System.currentTimeMillis() }
    var viewerUrl by remember(sourcePartKey) { mutableStateOf<String?>(null) }
    // A new P (including within the same BV) gets its own starting viewport.
    val listState = remember(sourcePartKey) { LazyListState() }
    LaunchedEffect(listState, isActivePage) {
        if (!isActivePage &&
            (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)
        ) {
            listState.requestScrollToItem(0)
        }
    }
    LaunchedEffect(isActivePage, listState, comments.items.size, comments.hasMore) {
        if (!isActivePage || !comments.hasMore || comments.items.isEmpty()) {
            return@LaunchedEffect
        }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        }
            .map { it ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (lastVisible >= 0 && lastVisible >= listState.layoutInfo.totalItemsCount - 4) {
                    onLoadMore()
                }
            }
    }
    if (viewerUrl != null) {
        Dialog(
            onDismissRequest = { viewerUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { viewerUrl = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = viewerUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    // 简介、评论排序和评论共用一个滚动列表。
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Keep a real, stable first item in place rather than top padding. At the top,
        // late chapters appear below it. After a scroll, the list keeps the reader's
        // own visible item's key instead, so new chapters don't pull them back up.
        val introObj = (state.intro as? ClassicalSourceViewModel.IntroState.Ready)?.intro
        val externalObj = (state.intro as? ClassicalSourceViewModel.IntroState.ExternalReady)?.target
        item(key = "source-start") {
            if (externalObj != null) {
                val providerLabel = when (externalObj.provider) {
                    SourceCommentProvider.NETEASE -> stringResource(R.string.platform_netease)
                    SourceCommentProvider.QQ -> stringResource(R.string.qq_source)
                    SourceCommentProvider.BILIBILI -> stringResource(R.string.platform_bilibili)
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = providerLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = nowPlayingAccentPrimary()
                    )
                    if (externalObj.title.isNotBlank()) {
                        Text(externalObj.title, style = MaterialTheme.typography.titleMedium)
                    }
                    if (externalObj.subtitle.isNotBlank()) {
                        Text(
                            text = externalObj.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (introObj == null) {
                Spacer(Modifier.height(4.dp))
            } else {
                val context = LocalContext.current
                val biliExternalApp = rememberBiliExternalAppPreference()
                val part = sourcePartCid?.let { introObj.partsByCid[it] }?.takeIf { introObj.partsByCid.size > 1 }
                val originalPartTitle = part?.originalTitle
                    ?: sourcePartCid?.let { state.originalIntro?.partsByCid?.get(it)?.title }
                val displayTitle = if (state.showOriginalIntro && state.originalIntro != null) {
                    state.originalIntro.title.ifBlank { introObj.title }
                } else {
                    introObj.title
                }
                val displayPartTitle = if (state.showOriginalIntro && !originalPartTitle.isNullOrBlank()) {
                    originalPartTitle
                } else {
                    part?.title
                }
                val canToggleOriginal = introObj.isTranslated || !part?.originalTitle.isNullOrBlank()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (displayTitle.isNotBlank()) {
                                Text(displayTitle, style = MaterialTheme.typography.titleMedium)
                            }
                            if (part != null && !displayPartTitle.isNullOrBlank() && displayPartTitle != displayTitle) {
                                Text(
                                    text = "P${part.page} · $displayPartTitle",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.clickable {
                                val progressMs = if (seekEnabled) {
                                    PlayerManager.playbackPositionFlow.value
                                } else {
                                    null
                                }
                                BiliExternalNavigator.open(
                                    context = context,
                                    target = BiliExternalTarget.Video(
                                        bvid = introObj.bvid,
                                        aid = introObj.aid.takeIf { it > 0L },
                                        cid = sourcePartCid,
                                        page = part?.page,
                                        progressMs = progressMs
                                    ),
                                    preference = biliExternalApp
                                )
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = nowPlayingAccentPrimary()
                            )
                            Text(
                                text = biliOpenActionLabel(biliExternalApp),
                                style = MaterialTheme.typography.labelLarge,
                                color = nowPlayingAccentPrimary()
                            )
                        }
                        if (canToggleOriginal) {
                            Row(
                                modifier = Modifier.clickable(enabled = !state.loadingOriginalIntro) {
                                    onToggleOriginalIntro()
                                },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (state.loadingOriginalIntro) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Translate,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = nowPlayingAccentPrimary()
                                    )
                                }
                                Text(
                                    text = when {
                                        state.loadingOriginalIntro -> stringResource(R.string.bili_loading_original)
                                        state.showOriginalIntro -> stringResource(R.string.bili_show_translation)
                                        else -> stringResource(R.string.bili_view_original)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = nowPlayingAccentPrimary()
                                )
                            }
                        }
                    }
                    if (state.originalIntroError) {
                        Text(
                            text = stringResource(R.string.bili_load_original_failed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        biliChapterItems(chapters, seekEnabled, onSeekTo)
        // Some legacy Bilibili items have a known aid/CID (and chapters) but no BV for comments.
        if (state.intro == ClassicalSourceViewModel.IntroState.Empty) {
            item(key = "comments-unavailable") {
                Text(stringResource(R.string.source_comments_empty_for_song), modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@LazyColumn
        }
        if (state.intro == ClassicalSourceViewModel.IntroState.Loading) {
            item(key = "intro-loading") {
                Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.intro == ClassicalSourceViewModel.IntroState.Error) {
            item(key = "intro-error") {
                Text(stringResource(R.string.source_intro_load_failed), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        if (introObj != null) {
            item(key = "intro-as-comment") {
                val displayDesc = if (state.showOriginalIntro && state.originalIntro != null) {
                    state.originalIntro.desc
                } else {
                    introObj.desc
                }
                Column {
                    IntroCommentRow(
                        intro = introObj,
                        displayDesc = displayDesc,
                        nowMs = nowMs,
                        onSeekTo = onSeekTo.takeIf { seekEnabled }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                }
            }
        }

        item(key = "comment-sort") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.source_comments_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { onSortChange(ClassicalSourceViewModel.CommentSort.FEATURED) }) {
                    Text(stringResource(R.string.source_comments_sort_featured), color = if (state.commentSort == ClassicalSourceViewModel.CommentSort.FEATURED)
                        nowPlayingAccentPrimary() else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onSortChange(ClassicalSourceViewModel.CommentSort.LATEST) }) {
                    Text(stringResource(R.string.source_comments_sort_latest), color = if (state.commentSort == ClassicalSourceViewModel.CommentSort.LATEST)
                        nowPlayingAccentPrimary() else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(
            items = comments.items,
            key = { it.rpid }
        ) { comment ->
            Column {
                CommentRow(
                    comment = comment,
                    nowMs = nowMs,
                    thread = state.replies[comment.rpid],
                    showingOriginalIds = state.showingOriginalCommentIds,
                    onToggleCommentOriginal = onToggleCommentOriginal,
                    onToggleReplies = { onToggleReplies(comment.rpid) },
                    onLoadMoreReplies = { onLoadMoreReplies(comment.rpid) },
                    onReplyTarget = onReplyTarget,
                    onSeekTo = onSeekTo.takeIf { seekEnabled },
                    onPictureClick = { viewerUrl = it }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            }
        }
        item(key = "comments-footer") {
                when (comments.loadState) {
                    ClassicalSourceViewModel.CommentsLoadState.INITIAL_LOADING,
                    ClassicalSourceViewModel.CommentsLoadState.LOADING_MORE -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                    }
                    ClassicalSourceViewModel.CommentsLoadState.END -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (comments.items.isEmpty()) stringResource(R.string.source_comments_none) else stringResource(R.string.source_comments_end),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ClassicalSourceViewModel.CommentsLoadState.ERROR -> {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = comments.pageError ?: stringResource(R.string.source_load_failed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

@Composable
private fun IntroCommentRow(
    intro: BiliSourceIntro,
    displayDesc: String,
    nowMs: Long,
    onSeekTo: ((Long) -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            if (!intro.uploaderFace.isNullOrBlank()) {
                AsyncImage(
                    model = intro.uploaderFace,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                Spacer(Modifier.width(12.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(nowPlayingAccentPrimaryContainer()),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = nowPlayingAccentOnPrimaryContainer(),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = intro.uploaderName.ifBlank { stringResource(R.string.source_uploader_label) },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = nowPlayingAccentPrimary(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = MovShapes.Badge,
                        color = nowPlayingAccentPrimaryContainer()
                    ) {
                        Text(
                            text = stringResource(R.string.source_uploader_intro_badge),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = nowPlayingAccentOnPrimaryContainer(),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (intro.pubdateSec > 0L) {
                        Text(
                            text = formatCommentRelativeTime(intro.pubdateSec * 1000L, nowMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                RichCommentText(
                    message = displayDesc,
                    emotes = emptyMap(),
                    onSeekTo = onSeekTo
                )
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: BiliClient.BiliRichComment,
    nowMs: Long,
    thread: ClassicalSourceViewModel.ReplyThreadState?,
    showingOriginalIds: Set<String>,
    onToggleCommentOriginal: (String) -> Unit,
    onToggleReplies: () -> Unit,
    onLoadMoreReplies: () -> Unit,
    onReplyTarget: (ClassicalSourceViewModel.ReplyTarget) -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    onPictureClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val anonymousName = stringResource(R.string.source_user_anonymous)
    val originalMsg = comment.originalMessage?.takeIf { it.isNotBlank() && it != comment.message }
    val showOriginal = originalMsg != null && comment.rpid in showingOriginalIds
    val displayedMessage = if (showOriginal) originalMsg!! else comment.message
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            if (comment.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = comment.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = comment.userName.ifBlank { anonymousName },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatCommentRelativeTime(comment.ctimeSec * 1000L, nowMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Spacer(Modifier.height(4.dp))
                RichCommentText(
                    message = displayedMessage,
                    emotes = comment.emotes,
                    onSeekTo = onSeekTo
                )
                if (comment.pictures.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    CommentPictureGrid(
                        pictures = comment.pictures,
                        onPictureClick = onPictureClick
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val liked = comment.liked
                    Icon(
                        imageVector = if (liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                        contentDescription = null,
                        tint = if (liked) {
                            nowPlayingAccentPrimary()
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (comment.likeCount > 0L) {
                            comment.likeCount.toString()
                        } else {
                            stringResource(R.string.source_comment_like)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    if (comment.replyCount > 0) {
                        Spacer(Modifier.width(16.dp))
                        TextButton(onClick = onToggleReplies) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = comment.replyCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.source_comment_reply),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .clickable {
                                onReplyTarget(
                                    ClassicalSourceViewModel.ReplyTarget(
                                        rootRpid = comment.rpid,
                                        parentRpid = comment.rpid,
                                        targetUserName = comment.userName.ifBlank { anonymousName }
                                    )
                                )
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    if (originalMsg != null) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(
                                if (showOriginal) R.string.bili_show_translation else R.string.bili_view_original
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = nowPlayingAccentPrimary(),
                            modifier = Modifier
                                .clickable { onToggleCommentOriginal(comment.rpid) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        // 内嵌前排回复预览（列表 payload 自带，无需额外请求）。
        if (comment.repliesPreview.isNotEmpty() && thread == null) {
            val isEmbedded = LocalEmbeddedComments.current
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isEmbedded) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    comment.repliesPreview.forEach { preview ->
                        val previewOriginal = preview.originalMessage?.takeIf { it.isNotBlank() && it != preview.message }
                        val previewShowOriginal = previewOriginal != null && preview.rpid in showingOriginalIds
                        RichCommentText(
                            message = if (previewShowOriginal) previewOriginal!! else preview.message,
                            emotes = preview.emotes,
                            onSeekTo = onSeekTo,
                            author = preview.userName.ifBlank { anonymousName },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            linkBackground = MaterialTheme.colorScheme.surfaceVariant,
                            maxLines = 3
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    // Expansion has its own target so timestamp taps don't toggle the thread.
                    TextButton(onClick = onToggleReplies) {
                        Text(stringResource(R.string.source_comment_view_replies, maxOf(comment.replyCount, comment.repliesPreview.size)))
                    }
                }
            }
        }
        if (thread != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                thread.items.forEach { reply ->
                    ReplyRow(
                        reply = reply,
                        nowMs = nowMs,
                        showingOriginalIds = showingOriginalIds,
                        onToggleCommentOriginal = onToggleCommentOriginal,
                        onReplyTarget = onReplyTarget,
                        onSeekTo = onSeekTo,
                        onPictureClick = onPictureClick
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                }
                when {
                    thread.loading -> {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator(modifier = Modifier.size(20.dp)) }
                    }
                    thread.error != null -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = thread.error!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = onToggleReplies) { Text(stringResource(R.string.action_retry)) }
                        }
                    }
                    thread.hasMore -> {
                        TextButton(onClick = onLoadMoreReplies) { Text(stringResource(R.string.source_comment_more_replies)) }
                    }
                    else -> {
                        TextButton(onClick = onToggleReplies) { Text(stringResource(R.string.source_comment_collapse_replies)) }
                    }
                }
            }
        } else if (comment.replyCount > 0 && comment.repliesPreview.isEmpty()) {
            TextButton(
                onClick = onToggleReplies,
                modifier = Modifier.padding(start = 44.dp)
            ) { Text(stringResource(R.string.source_comment_view_replies, comment.replyCount)) }
        }
    }
}

@Composable
private fun ReplyRow(
    reply: BiliClient.BiliRichComment,
    nowMs: Long,
    showingOriginalIds: Set<String>,
    onToggleCommentOriginal: (String) -> Unit,
    onReplyTarget: (ClassicalSourceViewModel.ReplyTarget) -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    onPictureClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val anonymousName = stringResource(R.string.source_user_anonymous)
    val originalMsg = reply.originalMessage?.takeIf { it.isNotBlank() && it != reply.message }
    val showOriginal = originalMsg != null && reply.rpid in showingOriginalIds
    val displayedMessage = if (showOriginal) originalMsg!! else reply.message
    Row(modifier = modifier.fillMaxWidth()) {
        if (reply.avatarUrl.isNotBlank()) {
            AsyncImage(
                model = reply.avatarUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
            )
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = reply.userName.ifBlank { anonymousName },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    ),
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatCommentRelativeTime(reply.ctimeSec * 1000L, nowMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Spacer(Modifier.height(2.dp))
            RichCommentText(
                message = displayedMessage,
                emotes = reply.emotes,
                onSeekTo = onSeekTo
            )
            if (reply.pictures.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                CommentPictureGrid(
                    pictures = reply.pictures,
                    onPictureClick = onPictureClick
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.source_comment_reply),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .clickable {
                            onReplyTarget(
                                ClassicalSourceViewModel.ReplyTarget(
                                    rootRpid = reply.root,
                                    parentRpid = reply.rpid,
                                    targetUserName = reply.userName.ifBlank { anonymousName }
                                )
                            )
                        }
                        .padding(vertical = 2.dp)
                )
                if (originalMsg != null) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(
                            if (showOriginal) R.string.bili_show_translation else R.string.bili_view_original
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = nowPlayingAccentPrimary(),
                        modifier = Modifier
                            .clickable { onToggleCommentOriginal(reply.rpid) }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentPictureGrid(
    pictures: List<String>,
    onPictureClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        pictures.take(9).forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(100.dp)
                    .clip(MovShapes.RowArtwork)
                    .clickable { onPictureClick(url) }
            )
        }
    }
}

/** 富文本评论：纯文本 + 行内表情 + 可点击时间戳 seek。 */
@Composable
private fun RichCommentText(
    message: String,
    emotes: Map<String, BiliClient.BiliCommentEmote>,
    onSeekTo: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
    author: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    linkBackground: Color = MaterialTheme.colorScheme.background,
    maxLines: Int = Int.MAX_VALUE
) {
    val segments = remember(message, emotes) {
        parseRichCommentSegments(message, emotes)
    }
    if (author == null && segments.all { it is RichCommentSegment.Text }) {
        Text(text = message, style = textStyle, modifier = modifier)
        return
    }
    val inlineContent = remember(segments) {
        segments.filterIsInstance<RichCommentSegment.Emote>().mapIndexed { i, emote ->
            val size = if (emote.large) 40.sp else 22.sp
            "emote_$i" to InlineTextContent(
                placeholder = Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)
            ) {
                AsyncImage(
                    model = emote.url,
                    contentDescription = emote.key,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }.toMap()
    }
    val onJump by rememberUpdatedState(onSeekTo)
    val linkStyle = sourceTimestampLinkStyle(linkBackground)
    val canJump = onSeekTo != null
    val emotePlaceholder = stringResource(R.string.source_comment_emote_placeholder)
    val annotated = remember(segments, linkStyle, canJump, author, emotePlaceholder) {
        buildAnnotatedString {
            if (author != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$author: ") }
            }
            var emoteIndex = 0
            val styles = TextLinkStyles(style = linkStyle)
            for (segment in segments) {
                when (segment) {
                    is RichCommentSegment.Text -> append(segment.text)
                    is RichCommentSegment.Emote -> {
                        appendInlineContent("emote_${emoteIndex++}", emotePlaceholder)
                    }
                    is RichCommentSegment.TimeLink -> if (!canJump) append(segment.text) else withLink(
                        LinkAnnotation.Clickable(tag = segment.positionMs.toString(), styles = styles) {
                            onJump?.invoke(segment.positionMs)
                        }
                    ) { append(segment.text) }
                }
            }
        }
    }
    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = textStyle,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = modifier
    )
}
