package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchExpansion
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlan
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode

/**
 * Classical 搜索模式（Subagent 04 合约）。
 * Aggregate 不是伪 provider：各 provider 拥有独立分页与加载/错误状态。
 */
sealed interface ExploreSearchMode {
    data class Provider(val source: SearchSource) : ExploreSearchMode
    data object Aggregate : ExploreSearchMode
}

/** 单个 provider 在聚合结果中的独立状态。 */
data class AggregateProviderState(
    val items: List<ExploreSearchResult> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val expandedQueries: List<String> = emptyList()
)

data class AggregateSearchState(
    val providers: Map<ClassicalAggregateSource, AggregateProviderState> = emptyMap(),
    val keyword: String = "",
    val matchQuery: String = "",
    val unifiedMode: Boolean = true,
    val plan: ClassicalSearchPlan? = null,
    val entitlements: SearchEntitlements = SearchEntitlements(),
    val cooldownSources: Set<ClassicalAggregateSource> = emptySet(),
    val localPartHits: List<LocalPartHit> = emptyList(),
)

internal fun AggregateProviderState.acceptPage(
    page: Int,
    items: List<ExploreSearchResult>,
    hasMore: Boolean,
    expandedQueries: List<String> = emptyList()
): AggregateProviderState = AggregateProviderState(
    items = mergeAggregateProviderItems(if (page == 1) emptyList() else this.items, items),
    page = page,
    hasMore = hasMore,
    expandedQueries = if (page == 1) expandedQueries else this.expandedQueries
)

// Use completed requests, not the plan. A provider may reject a variant or stop early.
internal fun ExploreUiState.visibleSearchExpansions(input: String): List<String> {
    val display = if (aggregateEnabled) aggregate.matchQuery else searchDisplayQuery
    if (display.isBlank() || display != input.trim()) return emptyList()
    val keyword = if (aggregateEnabled) aggregate.keyword else searchKeyword
    val terms = if (aggregateEnabled) aggregate.providers.values.flatMap { it.expandedQueries }
        else expandedQueries
    return terms.filterNot { it.equals(keyword, true) || it.equals(display, true) }
        .distinctBy { it.lowercase() }
}

internal inline fun AggregateSearchState.updateProviderIfCurrent(
    source: ClassicalAggregateSource,
    requestVersion: Long,
    currentVersion: Long,
    transform: (AggregateProviderState) -> AggregateProviderState
): AggregateSearchState {
    if (requestVersion != currentVersion) return this
    val provider = providers[source] ?: return this
    return copy(providers = providers + (source to transform(provider)))
}

internal fun AggregateProviderState.nextRequestPage(): Int? =
    if (!loading && (hasMore || error != null)) page + 1 else null

/** Dispatch all pages through their public search adapters, independent of account state. */
internal suspend fun <T> dispatchClassicalAggregatePage(
    source: ClassicalAggregateSource,
    page: Int,
    fetchBilibili: suspend (Int) -> T,
    fetchYouTube: suspend (Int) -> T,
    fetchQq: suspend (Int) -> T,
    fetchNetease: suspend (Int) -> T
): T = when (source) {
    ClassicalAggregateSource.BILIBILI -> fetchBilibili(page)
    ClassicalAggregateSource.YOUTUBE -> fetchYouTube(page)
    ClassicalAggregateSource.QQ -> fetchQq(page)
    ClassicalAggregateSource.NETEASE -> fetchNetease(page)
}

/**
 * 同一 provider 内确定性去重：仅当 source 身份可证明同一条目时合并
 *（同 BVID / 同 videoId / 同规范 URL → 同 stableKey）。
 * 绝不用 AI 相似度跨平台合并不同录音。
 */
internal fun mergeAggregateProviderItems(
    current: List<ExploreSearchResult>,
    incoming: List<ExploreSearchResult>
): List<ExploreSearchResult> = mergeExploreSearchResults(current, incoming)

/**
 * 合并同一平台下多个古典多语言扩展词的结果：
 * - 按 stableKey 去重（同 BVID / 同 videoId / 同网易云 ID）
 * - 多组扩展词同时命中的版本获得跨语言共识加分（+45）
 * - 结合古典实体相关性加分/降噪，压低无关扩展结果
 */
internal fun mergeClassicalVariantResults(
    variantLists: List<List<ExploreSearchResult>>,
    plan: ClassicalSearchPlan,
): List<ExploreSearchResult> {
    if (variantLists.isEmpty()) return emptyList()
    if (variantLists.size == 1) return variantLists.first()
    data class Entry(
        val item: ExploreSearchResult,
        var score: Int,
        var bestRank: Int,
    )
    val merged = LinkedHashMap<String, Entry>()
    variantLists.forEachIndexed { variantIdx, list ->
        val baseBonus = if (variantIdx == 0) 120 else 88
        list.forEachIndexed { rank, item ->
            val song = (item as? ExploreSearchResult.Song)?.song
            val relAdj = if (song != null) {
                ClassicalSearchExpansion.relevanceAdjustment(
                    title = song.name,
                    artist = song.artist,
                    album = song.album,
                    plan = plan,
                    variantIndex = variantIdx,
                )
            } else 0
            val rankScore = (baseBonus - rank * 3).coerceAtLeast(1) + relAdj
            val existing = merged[item.stableKey]
            if (existing != null) {
                if (relAdj >= 0) {
                    existing.score += rankScore.coerceAtLeast(10) + 45
                } else {
                    existing.score = maxOf(existing.score, rankScore)
                }
                if (rank < existing.bestRank) existing.bestRank = rank
            } else {
                merged[item.stableKey] = Entry(item = item, score = rankScore, bestRank = rank)
            }
        }
    }
    return merged.values
        .sortedWith(compareByDescending<Entry> { it.score }.thenBy { it.bestRank })
        .map { it.item }
}

/**
 * 初始搜索模式：Classical 干净安装默认 Bilibili；
 * stale YOUTUBE 偏好安全回退 Bilibili；Official 沿用 NETEASE。
 */
internal fun resolveInitialSearchMode(
    classical: Boolean,
    defaultMode: ClassicalDefaultSearchMode,
    youtubeAvailable: Boolean,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get()
): ExploreSearchMode {
    if (!classical) {
        val source = if (enabledSources.netease) SearchSource.NETEASE else enabledSources.firstEnabledSearchSource()
        return ExploreSearchMode.Provider(source)
    }
    if (defaultMode == ClassicalDefaultSearchMode.AGGREGATE) return ExploreSearchMode.Aggregate
    val allowed = when (defaultMode) {
        ClassicalDefaultSearchMode.BILIBILI -> enabledSources.bilibili
        ClassicalDefaultSearchMode.NETEASE -> enabledSources.netease
        ClassicalDefaultSearchMode.QQ -> enabledSources.qq
        ClassicalDefaultSearchMode.YOUTUBE -> youtubeAvailable && enabledSources.youtube
        ClassicalDefaultSearchMode.AGGREGATE -> true
    }
    if (!allowed) {
        return ExploreSearchMode.Provider(enabledSources.firstEnabledSearchSource())
    }
    return when (defaultMode) {
        ClassicalDefaultSearchMode.BILIBILI -> ExploreSearchMode.Provider(SearchSource.BILIBILI)
        ClassicalDefaultSearchMode.AGGREGATE -> ExploreSearchMode.Aggregate
        ClassicalDefaultSearchMode.YOUTUBE -> ExploreSearchMode.Provider(SearchSource.YOUTUBE_MUSIC)
        ClassicalDefaultSearchMode.QQ -> ExploreSearchMode.Provider(SearchSource.QQ)
        ClassicalDefaultSearchMode.NETEASE -> ExploreSearchMode.Provider(SearchSource.NETEASE)
    }
}
