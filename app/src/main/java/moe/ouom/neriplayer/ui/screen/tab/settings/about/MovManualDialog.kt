package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.ui.screen.classical.CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val MANUAL_ASSET_JSON = "manual/manual.json"
private const val MANUAL_ASSET_JSON_EN = "manual/manual_en.json"
private const val MANUAL_SITE_URL = "https://mov.restinnotes.me/"
private const val MANUAL_SITE_URL_EN = "https://mov.restinnotes.me/en/"
private val manualJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class ManualDocument(
    val pages: List<ManualPage> = emptyList()
)

@Serializable
private data class ManualPage(
    val id: String,
    val title: String,
    val lead: String = "",
    val layout: String = "cards",
    val sections: List<ManualSection> = emptyList()
)

@Serializable
private data class ManualSection(
    val id: String,
    val index: String,
    val title: String,
    val intro: List<ManualBlock> = emptyList(),
    val topics: List<ManualTopic> = emptyList()
)

@Serializable
private data class ManualTopic(
    val id: String,
    val title: String,
    val blocks: List<ManualBlock> = emptyList()
)

@Serializable
private data class ManualBlock(
    val type: String,
    val spans: List<ManualSpan> = emptyList(),
    val items: List<List<ManualSpan>> = emptyList(),
    val blocks: List<ManualBlock> = emptyList(),
    val text: String = "",
    val headers: List<String> = emptyList(),
    val rows: List<List<List<ManualSpan>>> = emptyList(),
    val images: List<ManualImage> = emptyList()
)

@Serializable
private data class ManualSpan(
    val t: String,
    val v: String = "",
    val href: String? = null,
    val b: Boolean = false
)

@Serializable
private data class ManualImage(
    val file: String,
    val caption: String,
    val width: Int = 640,
    val height: Int = 1386
)

private data class ManualHistoryEntry(
    val pageId: String,
    val scrollIndex: Int
)

private sealed interface ManualListRow {
    val key: String

    data class Hero(override val key: String, val page: ManualPage) : ManualListRow
    data class SectionHeader(override val key: String, val section: ManualSection) : ManualListRow
    data class SectionIntro(override val key: String, val blocks: List<ManualBlock>) : ManualListRow
    data class TopicCard(
        override val key: String,
        val topic: ManualTopic,
        val accordion: Boolean
    ) : ManualListRow
    data class Footer(override val key: String, val nextPage: ManualPage?) : ManualListRow
}

private fun isChineseUi(context: Context): Boolean {
    val lang = context.resources.configuration.locales[0]?.language?.lowercase()
    return lang == null || lang == "zh"
}

private fun loadManualDocument(context: Context): ManualDocument {
    val candidates = if (isChineseUi(context)) {
        listOf(MANUAL_ASSET_JSON)
    } else {
        listOf(MANUAL_ASSET_JSON_EN, MANUAL_ASSET_JSON)
    }
    for (assetPath in candidates) {
        val loaded = runCatching {
            context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { reader ->
                manualJson.decodeFromString<ManualDocument>(reader.readText())
            }
        }.getOrNull()
        if (loaded != null && loaded.pages.isNotEmpty()) return loaded
    }
    return ManualDocument()
}

private fun openExternalUrl(context: Context, url: String) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

private fun spansPlainText(spans: List<ManualSpan>): String =
    spans.joinToString("") { it.v }

private fun blockMatchesQuery(block: ManualBlock, query: String): Boolean {
    return when (block.type) {
        "paragraph" -> spansPlainText(block.spans).contains(query, ignoreCase = true)
        "bullets", "ordered" -> block.items.any { spansPlainText(it).contains(query, ignoreCase = true) }
        "note" -> block.blocks.any { blockMatchesQuery(it, query) }
        "code" -> block.text.contains(query, ignoreCase = true)
        "table" -> block.headers.any { it.contains(query, ignoreCase = true) } ||
            block.rows.any { row -> row.any { cell -> spansPlainText(cell).contains(query, ignoreCase = true) } }
        "images" -> block.images.any { it.caption.contains(query, ignoreCase = true) }
        else -> false
    }
}

private fun topicMatchesQuery(topic: ManualTopic, query: String): Boolean {
    if (query.isBlank()) return true
    return topic.title.contains(query, ignoreCase = true) ||
        topic.blocks.any { blockMatchesQuery(it, query) }
}

private fun buildPageRows(
    page: ManualPage,
    allPages: List<ManualPage>,
    query: String
): List<ManualListRow> {
    val rows = mutableListOf<ManualListRow>()
    val trimmed = query.trim()
    if (trimmed.isEmpty()) {
        rows += ManualListRow.Hero("hero:${page.id}", page)
    }
    val accordion = page.layout == "accordion"
    for (section in page.sections) {
        val sectionTitleMatches = trimmed.isNotEmpty() && section.title.contains(trimmed, ignoreCase = true)
        val introMatches = trimmed.isNotEmpty() && section.intro.any { blockMatchesQuery(it, trimmed) }
        val filteredTopics = if (trimmed.isEmpty() || sectionTitleMatches) {
            section.topics
        } else {
            section.topics.filter { topicMatchesQuery(it, trimmed) }
        }
        val showIntro = section.intro.isNotEmpty() && (trimmed.isEmpty() || sectionTitleMatches || introMatches)
        if (!showIntro && filteredTopics.isEmpty()) continue
        rows += ManualListRow.SectionHeader("sec:${page.id}:${section.id}", section)
        if (showIntro) {
            rows += ManualListRow.SectionIntro("intro:${page.id}:${section.id}", section.intro)
        }
        for (topic in filteredTopics) {
            rows += ManualListRow.TopicCard("topic:${page.id}:${topic.id}", topic, accordion)
        }
    }
    if (trimmed.isEmpty()) {
        val idx = allPages.indexOfFirst { it.id == page.id }
        val next = if (idx >= 0 && idx + 1 < allPages.size) allPages[idx + 1] else allPages.firstOrNull()
        rows += ManualListRow.Footer("footer:${page.id}", next?.takeIf { it.id != page.id })
    }
    return rows
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MovManualDialog(start: String = "guide", close: () -> Unit) {
    val context = LocalContext.current
    val useChinese = isChineseUi(context)
    val document = remember(context, useChinese) { loadManualDocument(context) }
    val pages = document.pages
    val initialPageId = remember(pages, start) {
        pages.firstOrNull { it.id == start }?.id ?: pages.firstOrNull()?.id ?: "guide"
    }

    var currentPageId by remember { mutableStateOf(initialPageId) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var previewImage by remember { mutableStateOf<ManualImage?>(null) }
    var pendingAnchor by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<ManualHistoryEntry>() }
    val expandedTopics = remember { mutableStateMapOf<String, Boolean>() }
    val pageListStates = remember { mutableStateMapOf<String, LazyListState>() }
    val pagerState = rememberPagerState(
        initialPage = pages.indexOfFirst { it.id == initialPageId }.coerceAtLeast(0),
        pageCount = { pages.size.coerceAtLeast(1) }
    )
    val pagerFlingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapPositionalThreshold = CLASSICAL_PAGER_SNAP_POSITIONAL_THRESHOLD
    )
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }

    val currentPageIndex = pages.indexOfFirst { it.id == currentPageId }.coerceAtLeast(0)
    val activeTabIndex = if (pages.isNotEmpty()) {
        pagerState.currentPage.coerceIn(0, pages.lastIndex)
    } else {
        0
    }
    val currentPage = pages.getOrNull(currentPageIndex)
    val currentListState = pageListStates.getOrPut(currentPageId) { LazyListState() }
    val rows = remember(currentPage, pages, searchQuery) {
        if (currentPage == null) emptyList() else buildPageRows(currentPage, pages, searchQuery)
    }

    LaunchedEffect(pagerState.settledPage, pages) {
        val settled = pages.getOrNull(pagerState.settledPage) ?: return@LaunchedEffect
        if (settled.id != currentPageId) {
            currentPageId = settled.id
            pendingAnchor = null
        }
    }

    LaunchedEffect(currentPageIndex, pages.size) {
        if (pages.isNotEmpty() && !pagerState.isScrollInProgress && pagerState.targetPage != currentPageIndex) {
            pagerState.scrollToPage(currentPageIndex)
        }
    }

    val navigateToLink: (String) -> Unit = { href ->
        if (href.startsWith("https://") || href.startsWith("http://")) {
            openExternalUrl(context, href)
        } else {
            val filePart = href.substringBefore("#")
            val anchorPart = href.substringAfter("#", "").takeIf { it.isNotEmpty() }
            if (filePart.isEmpty() && anchorPart != null) {
                pendingAnchor = anchorPart
            } else {
                val targetId = filePart.removeSuffix(".html")
                val targetIndex = pages.indexOfFirst { it.id == targetId }
                if (targetIndex >= 0) {
                    val targetListState = pageListStates.getOrPut(targetId) { LazyListState() }
                    if (targetId != currentPageId) {
                        history.add(ManualHistoryEntry(currentPageId, currentListState.firstVisibleItemIndex))
                        currentPageId = targetId
                        scope.launch { pagerState.animateScrollToPage(targetIndex) }
                    }
                    searchActive = false
                    searchQuery = ""
                    pendingAnchor = anchorPart
                    if (anchorPart == null) {
                        scope.launch { targetListState.scrollToItem(0) }
                    }
                }
            }
        }
    }

    val handleBack: () -> Unit = {
        when {
            previewImage != null -> previewImage = null
            searchActive -> {
                searchActive = false
                searchQuery = ""
            }
            history.isNotEmpty() -> {
                val prev = history.removeAt(history.lastIndex)
                val prevIndex = pages.indexOfFirst { it.id == prev.pageId }.coerceAtLeast(0)
                val prevListState = pageListStates.getOrPut(prev.pageId) { LazyListState() }
                currentPageId = prev.pageId
                pendingAnchor = null
                scope.launch {
                    pagerState.animateScrollToPage(prevIndex)
                    prevListState.scrollToItem(prev.scrollIndex)
                }
            }
            else -> close()
        }
    }

    LaunchedEffect(searchActive) {
        if (searchActive) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(currentPageId, pendingAnchor, rows) {
        val anchor = pendingAnchor ?: return@LaunchedEffect
        val targetIndex = rows.indexOfFirst { row ->
            when (row) {
                is ManualListRow.SectionHeader -> row.section.id == anchor
                is ManualListRow.TopicCard -> row.topic.id == anchor
                else -> false
            }
        }
        if (targetIndex >= 0) {
            val matchedRow = rows[targetIndex]
            if (matchedRow is ManualListRow.TopicCard && matchedRow.accordion) {
                expandedTopics["$currentPageId:${matchedRow.topic.id}"] = true
            }
            pendingAnchor = null
            currentListState.animateScrollToItem(targetIndex)
        } else if (rows.isNotEmpty()) {
            pendingAnchor = null
        }
    }

    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        val useLightSystemBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            val window = view.findManualDialogWindowProvider()?.window ?: return@SideEffect
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = useLightSystemBars
                isAppearanceLightNavigationBars = useLightSystemBars
            }
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        navigationIcon = {
                            IconButton(onClick = handleBack) {
                                Icon(
                                    imageVector = if (history.isNotEmpty() || searchActive) {
                                        Icons.AutoMirrored.Outlined.ArrowBack
                                    } else {
                                        Icons.Outlined.Close
                                    },
                                    contentDescription = stringResource(
                                        if (history.isNotEmpty() || searchActive) R.string.mov_manual_back else R.string.mov_manual_close
                                    )
                                )
                            }
                        },
                        title = {
                            if (searchActive) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.mov_manual_search_placeholder),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(searchFocusRequester)
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.mov_manual_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            if (searchActive) {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.mov_manual_clear_search))
                                    }
                                }
                            } else {
                                IconButton(onClick = { searchActive = true }) {
                                    Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.mov_manual_search))
                                }
                                if (history.isNotEmpty()) {
                                    IconButton(onClick = close) {
                                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.mov_manual_close))
                                    }
                                }
                            }
                        }
                    )
                    if (pages.size > 1) {
                        PrimaryScrollableTabRow(
                            selectedTabIndex = activeTabIndex,
                            edgePadding = 12.dp,
                            containerColor = MaterialTheme.colorScheme.surface,
                            divider = {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        ) {
                            pages.forEachIndexed { index, page ->
                                Tab(
                                    selected = index == activeTabIndex,
                                    onClick = {
                                        if (page.id != currentPageId) {
                                            currentPageId = page.id
                                            pendingAnchor = null
                                            scope.launch { pagerState.animateScrollToPage(index) }
                                        }
                                    },
                                    text = {
                                        Text(
                                            text = page.title,
                                            fontSize = 13.sp,
                                            fontWeight = if (index == activeTabIndex) FontWeight.SemiBold else FontWeight.Normal,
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
            }
        ) { innerPadding ->
            if (pages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.mov_manual_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    flingBehavior = pagerFlingBehavior,
                    userScrollEnabled = pages.size > 1,
                    key = { pages[it].id },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { pageIndex ->
                    val page = pages[pageIndex]
                    val pageListState = pageListStates.getOrPut(page.id) { LazyListState() }
                    val pageRows = remember(page, pages, searchQuery) {
                        buildPageRows(page, pages, searchQuery)
                    }
                    LazyColumn(
                        state = pageListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (pageRows.isEmpty() && searchQuery.isNotBlank()) {
                            item(key = "empty_search") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.mov_manual_no_match, searchQuery.trim()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        items(
                            items = pageRows,
                            key = { it.key }
                        ) { row ->
                            when (row) {
                                is ManualListRow.Hero -> {
                                    ManualPageHero(
                                        page = row.page,
                                        onJumpSection = { sectionId ->
                                            val idx = pageRows.indexOfFirst {
                                                it is ManualListRow.SectionHeader && it.section.id == sectionId
                                            }
                                            if (idx >= 0) {
                                                scope.launch { pageListState.animateScrollToItem(idx) }
                                            }
                                        }
                                    )
                                }

                                is ManualListRow.SectionHeader -> {
                                    ManualSectionHeader(
                                        index = row.section.index,
                                        title = row.section.title
                                    )
                                }

                                is ManualListRow.SectionIntro -> {
                                    ManualTopicCard(
                                        title = null,
                                        blocks = row.blocks,
                                        onLinkClick = navigateToLink,
                                        onImageClick = { previewImage = it }
                                    )
                                }

                                is ManualListRow.TopicCard -> {
                                    val expandKey = "${page.id}:${row.topic.id}"
                                    val isExpanded = searchQuery.isNotBlank() || (expandedTopics[expandKey] == true)
                                    if (row.accordion) {
                                        ManualAccordionCard(
                                            topic = row.topic,
                                            expanded = isExpanded,
                                            onToggle = { expandedTopics[expandKey] = !(expandedTopics[expandKey] == true) },
                                            onLinkClick = navigateToLink,
                                            onImageClick = { previewImage = it }
                                        )
                                    } else {
                                        ManualTopicCard(
                                            title = row.topic.title,
                                            blocks = row.topic.blocks,
                                            onLinkClick = navigateToLink,
                                            onImageClick = { previewImage = it }
                                        )
                                    }
                                }

                                is ManualListRow.Footer -> {
                                    ManualFooterBar(
                                        nextPage = row.nextPage,
                                        onBackTop = {
                                            scope.launch { pageListState.animateScrollToItem(0) }
                                        },
                                        onNextPage = { next ->
                                            val nextIdx = pages.indexOfFirst { it.id == next.id }
                                            val nextListState = pageListStates.getOrPut(next.id) { LazyListState() }
                                            history.add(ManualHistoryEntry(page.id, pageListState.firstVisibleItemIndex))
                                            currentPageId = next.id
                                            pendingAnchor = null
                                            scope.launch {
                                                if (nextIdx >= 0) pagerState.animateScrollToPage(nextIdx)
                                                nextListState.scrollToItem(0)
                                            }
                                        },
                                        onOpenSite = {
                                            openExternalUrl(context, if (useChinese) MANUAL_SITE_URL else MANUAL_SITE_URL_EN)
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

    previewImage?.let { image ->
        ManualImagePreviewDialog(
            image = image,
            onDismiss = { previewImage = null }
        )
    }
}

@Composable
private fun ManualPageHero(
    page: ManualPage,
    onJumpSection: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (page.lead.isNotBlank()) {
            Text(
                text = page.lead,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (page.sections.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                page.sections.forEach { section ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            0.5.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onJumpSection(section.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = section.index,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualSectionHeader(
    index: String,
    title: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 2.dp, start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        ) {
            Text(
                text = index,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ManualTopicCard(
    title: String?,
    blocks: List<ManualBlock>,
    onLinkClick: (String) -> Unit,
    onImageClick: (ManualImage) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.5.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            ManualBlocksColumn(
                blocks = blocks,
                onLinkClick = onLinkClick,
                onImageClick = onImageClick
            )
        }
    }
}

@Composable
private fun ManualAccordionCard(
    topic: ManualTopic,
    expanded: Boolean,
    onToggle: () -> Unit,
    onLinkClick: (String) -> Unit,
    onImageClick: (ManualImage) -> Unit
) {
    val rotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f, label = "chevron")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (expanded) 1.dp else 0.5.dp,
            color = if (expanded) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = topic.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(if (expanded) R.string.mov_manual_collapse else R.string.mov_manual_expand),
                    tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(rotation)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ManualBlocksColumn(
                            blocks = topic.blocks,
                            onLinkClick = onLinkClick,
                            onImageClick = onImageClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualBlocksColumn(
    blocks: List<ManualBlock>,
    onLinkClick: (String) -> Unit,
    onImageClick: (ManualImage) -> Unit
) {
    blocks.forEach { block ->
        when (block.type) {
            "paragraph" -> {
                ManualRichText(
                    spans = block.spans,
                    onLinkClick = onLinkClick
                )
            }

            "bullets" -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEach { itemSpans ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "•",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 22.sp
                            )
                            ManualRichText(
                                spans = itemSpans,
                                onLinkClick = onLinkClick,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            "ordered" -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEachIndexed { idx, itemSpans ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 22.sp
                            )
                            ManualRichText(
                                spans = itemSpans,
                                onLinkClick = onLinkClick,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            "note" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(2.dp)
                                )
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ManualBlocksColumn(
                                blocks = block.blocks,
                                onLinkClick = onLinkClick,
                                onImageClick = onImageClick
                            )
                        }
                    }
                }
            }

            "code" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = block.text,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            "table" -> {
                ManualMobileTable(
                    headers = block.headers,
                    rows = block.rows,
                    onLinkClick = onLinkClick
                )
            }

            "images" -> {
                ManualImageGallery(
                    images = block.images,
                    onImageClick = onImageClick
                )
            }
        }
    }
}

@Composable
private fun ManualRichText(
    spans: List<ManualSpan>,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)

    val annotated: AnnotatedString = remember(spans, primary, onSurface, bodyColor, codeBg) {
        buildAnnotatedString {
            spans.forEach { span ->
                when (span.t) {
                    "bold" -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = onSurface))
                        append(span.v)
                        pop()
                    }

                    "code" -> {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                color = onSurface,
                                background = codeBg
                            )
                        )
                        append(" ${span.v} ")
                        pop()
                    }

                    "link" -> {
                        val href = span.href
                        if (!href.isNullOrBlank()) {
                            pushLink(
                                LinkAnnotation.Clickable(
                                    tag = "manual_link",
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = primary,
                                            fontWeight = if (span.b) FontWeight.SemiBold else FontWeight.Medium,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    ),
                                    linkInteractionListener = { onLinkClick(href) }
                                )
                            )
                            append(span.v)
                            pop()
                        } else {
                            append(span.v)
                        }
                    }

                    else -> append(span.v)
                }
            }
        }
    }

    Text(
        text = annotated,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        fontSize = 14.sp,
        lineHeight = 22.5.sp,
        color = bodyColor
    )
}

@Composable
private fun ManualMobileTable(
    headers: List<String>,
    rows: List<List<List<ManualSpan>>>,
    onLinkClick: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEachIndexed { idx, row ->
            if (idx > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                row.forEachIndexed { colIdx, cellSpans ->
                    if (colIdx == 0) {
                        ManualRichText(
                            spans = listOf(ManualSpan(t = "bold", v = spansPlainText(cellSpans))),
                            onLinkClick = onLinkClick
                        )
                    } else {
                        val label = headers.getOrNull(colIdx)
                        if (!label.isNullOrBlank()) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                        ManualRichText(
                            spans = cellSpans,
                            onLinkClick = onLinkClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualImageGallery(
    images: List<ManualImage>,
    onImageClick: (ManualImage) -> Unit
) {
    if (images.isEmpty()) return
    if (images.size == 1) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            ManualImageCard(
                image = images.first(),
                modifier = Modifier.widthIn(max = 210.dp),
                onClick = { onImageClick(images.first()) }
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            images.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { img ->
                        ManualImageCard(
                            image = img,
                            modifier = Modifier.weight(1f),
                            onClick = { onImageClick(img) }
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualImageCard(
    image: ManualImage,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isPortrait = image.height > image.width
    val ratio = if (isPortrait) 9f / 14.5f else 16f / 10f
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            border = BorderStroke(
                0.5.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = "file:///android_asset/manual/${image.file}",
                    contentDescription = image.caption,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomIn,
                        contentDescription = stringResource(R.string.mov_manual_zoom_in),
                        tint = Color.White,
                        modifier = Modifier
                            .padding(5.dp)
                            .size(16.dp)
                    )
                }
            }
        }
        Text(
            text = image.caption,
            style = MaterialTheme.typography.labelSmall,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ManualFooterBar(
    nextPage: ManualPage?,
    onBackTop: () -> Unit,
    onNextPage: (ManualPage) -> Unit,
    onOpenSite: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBackTop) {
                Text(stringResource(R.string.mov_manual_back_to_top))
            }
            if (nextPage != null) {
                TextButton(onClick = { onNextPage(nextPage) }) {
                    Text(stringResource(R.string.mov_manual_next_page, nextPage.title))
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        TextButton(
            onClick = onOpenSite,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text(stringResource(R.string.mov_manual_website), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

private fun View.findManualDialogWindowProvider(): DialogWindowProvider? {
    var current: View? = this
    while (current != null) {
        if (current is DialogWindowProvider) return current
        current = current.parent as? View
    }
    return null
}

@Composable
private fun ManualImagePreviewDialog(
    image: ManualImage,
    onDismiss: () -> Unit
) {
    var scale by remember(image.file) { mutableFloatStateOf(1f) }
    var offset by remember(image.file) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        offset = if (nextScale <= 1.01f) {
            Offset.Zero
        } else {
            offset + panChange
        }
        scale = nextScale
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            val window = view.findManualDialogWindowProvider()?.window ?: return@SideEffect
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF2101010))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            AsyncImage(
                model = "file:///android_asset/manual/${image.file}",
                contentDescription = image.caption,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 56.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .transformable(state = transformState)
                    .pointerInput(image.file) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.2f
                                }
                            },
                            onTap = {
                                if (scale <= 1.05f) onDismiss()
                            }
                        )
                    }
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .background(Color.White.copy(alpha = 0.14f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.mov_manual_close_preview),
                    tint = Color.White
                )
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f)
            ) {
                Text(
                    text = image.caption,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }
    }
}
