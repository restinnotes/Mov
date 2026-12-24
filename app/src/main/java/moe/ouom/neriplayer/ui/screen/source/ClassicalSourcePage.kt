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
import androidx.compose.runtime.LaunchedEffect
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
import moe.ouom.neriplayer.core.player.PlayerManager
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (embedded) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars))
    ) {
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
        // The VM preloads by BV asynchronously. Don't present the last video's timestamp
        // as a link into a new song during the frame before onSongChanged takes effect.
        val loadedState by viewModel.uiState.collectAsStateWithLifecycle()
        val state = if (loadedState.bvid == expectedBvid.orEmpty()) loadedState else remember(expectedBvid) {
            ClassicalSourceViewModel.SourceUiState(
                bvid = expectedBvid.orEmpty(),
                intro = if (expectedBvid == null) ClassicalSourceViewModel.IntroState.Empty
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
            onSeekTo = onSeekTo,
            isActivePage = isActivePage,
            modifier = Modifier.weight(1f)
        )

        // 底部评论/回复发送栏
        Surface(
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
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
                            text = "回复 @${target.targetUserName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "取消",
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
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        singleLine = false,
                        maxLines = 4,
                        decorationBox = { innerTextField ->
                            if (commentInputText.isBlank()) {
                                Text(
                                    text = if (target != null) "回复 @${target.targetUserName}..." else "发条友善的评论...",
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
                                contentDescription = "发送",
                                tint = if (commentInputText.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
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
                    text = "当前歌曲暂无 Bilibili 来源信息",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        ClassicalSourceViewModel.IntroState.Error -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "简介加载失败",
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
                                    .clip(RoundedCornerShape(12.dp))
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
                                text = intro.uploaderName.ifBlank { "UP 主未知" },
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
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = biliOpenActionLabel(biliExternalApp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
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
    onSeekTo: (Long) -> Unit,
    isActivePage: Boolean = true,
    modifier: Modifier = Modifier
) {
    val comments = state.comments
    if (state.intro == ClassicalSourceViewModel.IntroState.Empty && chapters?.chapters.isNullOrEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "当前歌曲暂无 Bilibili 评论",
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
        item(key = "source-start") {
            if (introObj == null) {
                Spacer(Modifier.height(4.dp))
            } else {
                val context = LocalContext.current
                val biliExternalApp = rememberBiliExternalAppPreference()
                val part = sourcePartCid?.let { introObj.partsByCid[it] }?.takeIf { introObj.partsByCid.size > 1 }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (introObj.title.isNotBlank()) {
                                Text(introObj.title, style = MaterialTheme.typography.titleMedium)
                            }
                            if (part != null && part.title != introObj.title) {
                                Text(
                                    text = "P${part.page} · ${part.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable {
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
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = biliOpenActionLabel(biliExternalApp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        biliChapterItems(chapters, seekEnabled, onSeekTo)
        // Some legacy Bilibili items have a known aid/CID (and chapters) but no BV for comments.
        if (state.intro == ClassicalSourceViewModel.IntroState.Empty) {
            item(key = "comments-unavailable") {
                Text("当前歌曲暂无 Bilibili 评论", modifier = Modifier.padding(16.dp),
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
                Text("简介加载失败", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        if (introObj != null) {
            item(key = "intro-as-comment") {
                Column {
                    IntroCommentRow(
                        intro = introObj,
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
                Text("评论", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { onSortChange(ClassicalSourceViewModel.CommentSort.FEATURED) }) {
                    Text("精选", color = if (state.commentSort == ClassicalSourceViewModel.CommentSort.FEATURED)
                        MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onSortChange(ClassicalSourceViewModel.CommentSort.LATEST) }) {
                    Text("最新", color = if (state.commentSort == ClassicalSourceViewModel.CommentSort.LATEST)
                        MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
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
                                text = if (comments.items.isEmpty()) "暂无评论" else "到底了",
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
                                text = comments.pageError ?: "加载失败",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = onRetry) { Text("重试") }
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
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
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
                        text = intro.uploaderName.ifBlank { "UP主" },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "UP主 · 简介",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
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
                    message = intro.desc,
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
    onToggleReplies: () -> Unit,
    onLoadMoreReplies: () -> Unit,
    onReplyTarget: (ClassicalSourceViewModel.ReplyTarget) -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    onPictureClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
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
                        text = comment.userName.ifBlank { "匿名" },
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
                    message = comment.message,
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
                            MaterialTheme.colorScheme.primary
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
                            "点赞"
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
                        text = "回复",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .clickable {
                                onReplyTarget(
                                    ClassicalSourceViewModel.ReplyTarget(
                                        rootRpid = comment.rpid,
                                        parentRpid = comment.rpid,
                                        targetUserName = comment.userName.ifBlank { "匿名" }
                                    )
                                )
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
        // 内嵌前排回复预览（列表 payload 自带，无需额外请求）。
        if (comment.repliesPreview.isNotEmpty() && thread == null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    comment.repliesPreview.forEach { preview ->
                        RichCommentText(
                            message = preview.message,
                            emotes = preview.emotes,
                            onSeekTo = onSeekTo,
                            author = preview.userName.ifBlank { "匿名" },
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
                        Text("查看回复(${maxOf(comment.replyCount, comment.repliesPreview.size)})")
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
                            TextButton(onClick = onToggleReplies) { Text("重试") }
                        }
                    }
                    thread.hasMore -> {
                        TextButton(onClick = onLoadMoreReplies) { Text("更多回复") }
                    }
                    else -> {
                        TextButton(onClick = onToggleReplies) { Text("收起回复") }
                    }
                }
            }
        } else if (comment.replyCount > 0 && comment.repliesPreview.isEmpty()) {
            TextButton(
                onClick = onToggleReplies,
                modifier = Modifier.padding(start = 44.dp)
            ) { Text("查看回复(${comment.replyCount})") }
        }
    }
}

@Composable
private fun ReplyRow(
    reply: BiliClient.BiliRichComment,
    nowMs: Long,
    onReplyTarget: (ClassicalSourceViewModel.ReplyTarget) -> Unit,
    onSeekTo: ((Long) -> Unit)?,
    onPictureClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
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
                    text = reply.userName.ifBlank { "匿名" },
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
                message = reply.message,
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
                    text = "回复",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .clickable {
                            onReplyTarget(
                                ClassicalSourceViewModel.ReplyTarget(
                                    rootRpid = reply.root,
                                    parentRpid = reply.rpid,
                                    targetUserName = reply.userName.ifBlank { "匿名" }
                                )
                            )
                        }
                        .padding(vertical = 2.dp)
                )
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
                    .clip(RoundedCornerShape(8.dp))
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
    val annotated = remember(segments, linkStyle, canJump, author) {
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
                        appendInlineContent("emote_${emoteIndex++}", "[表情]")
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
