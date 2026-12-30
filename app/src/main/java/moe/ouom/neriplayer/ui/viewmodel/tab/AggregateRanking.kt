package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.classical.catalog.CatalogKeys
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlan

data class RankedAggregateItem(
    val result: ExploreSearchResult,
    val score: Double,
    val platformRank: Int,
    val playability: TrackPlayability = TrackPlayability.PLAYABLE,
)

data class UnifiedAggregateResults(
    val items: List<RankedAggregateItem> = emptyList(),
    val restricted: List<RankedAggregateItem> = emptyList(),
)

private val aggCatalogueRegex = Regex("""(?i)\b(?:op|bwv|kv|k|d|hob|rv|woo|wab|s|hwv|twv|l)\.?\s*(\d+[a-z]?)(?:\s*(?:no|nr)\.?\s*(\d+))?\b""")
private val aggYearRegex = Regex("""\b(18\d{2}|19\d{2}|20\d{2})\b""")
private val aggTokenSplitRegex = Regex("""[\s,，、；;：:·•/\\|()（）\[\]【】《》「」]+""")

internal fun scoreAggregateItem(
    title: String,
    artist: String,
    album: String,
    extraText: String,
    query: String,
    plan: ClassicalSearchPlan?,
    platformRank: Int,
    demoteUnknownPaywall: Boolean = false,
    fromOriginalQuery: Boolean = false,
): Double {
    val orig = query.trim()
    val origKey = CatalogKeys.normalize(orig)
    val hayRaw = listOf(title, artist, album, extraText).filter { it.isNotBlank() }.joinToString(" ")
    val hay = CatalogKeys.normalize(hayRaw)
    var score = 0.0

    if (fromOriginalQuery) score += 40.0
    if (origKey.length >= 2 && hay.contains(origKey)) score += 52.0
    val origTokens = orig.split(aggTokenSplitRegex).map(CatalogKeys::normalize).filter { it.length >= 2 }
    if (origTokens.isNotEmpty()) {
        val matched = origTokens.count { hay.contains(it) }
        score += (matched * 18.0).coerceAtMost(54.0)
        if (origTokens.size > 1 && matched == origTokens.size) score += 18.0
    }

    val catMatches = aggCatalogueRegex.findAll(orig).map { CatalogKeys.normalize(it.value) }.filter { it.isNotEmpty() }.distinct().toList()
    if (catMatches.isNotEmpty()) {
        val catMatched = catMatches.count { hay.contains(it) }
        score += (catMatched * 40.0).coerceAtMost(60.0)
    }

    val years = aggYearRegex.findAll(orig).map { it.value }.distinct().toList()
    for (y in years) {
        if (hayRaw.contains(y)) score += 24.0
    }

    if (plan != null) {
        if (plan.composerKeys.isNotEmpty() && plan.composerKeys.any { hay.contains(it) }) score += 20.0
        if (plan.workKeys.isNotEmpty() && plan.workKeys.any { hay.contains(it) }) score += 28.0
        if (plan.performerKeys.isNotEmpty() && plan.performerKeys.any { hay.contains(it) }) score += 26.0
    }

    val rank = platformRank.coerceAtLeast(0)
    score += (18.0 - rank * 0.6).coerceAtLeast(0.0)
    if (demoteUnknownPaywall) score -= 35.0
    return score
}

internal fun buildUnifiedAggregateResults(
    providers: Map<moe.ouom.neriplayer.data.search.ClassicalAggregateSource, AggregateProviderState>,
    query: String,
    plan: ClassicalSearchPlan?,
    entitlements: SearchEntitlements,
): UnifiedAggregateResults {
    val deduped = LinkedHashMap<String, RankedAggregateItem>()

    for ((_, provider) in providers) {
        provider.items.forEachIndexed { idx, item ->
            val song = (item as? ExploreSearchResult.Song)?.song
            val title = song?.name ?: (item as? ExploreSearchResult.YouTubeCreator)?.creator?.title.orEmpty()
            val artist = song?.artist.orEmpty()
            val album = song?.album.orEmpty()
            val playability = if (song != null) classifySongPlayability(song, entitlements) else TrackPlayability.PLAYABLE
            val demoteUnknownPaywall = playability == TrackPlayability.UNKNOWN && song != null && hasSongPaywallFlag(song)
            val score = scoreAggregateItem(
                title = title,
                artist = artist,
                album = album,
                extraText = "",
                query = query,
                plan = plan,
                platformRank = idx,
                demoteUnknownPaywall = demoteUnknownPaywall,
                fromOriginalQuery = item.stableKey in provider.originalQueryKeys,
            )
            val entry = RankedAggregateItem(item, score, idx, playability = playability)
            val prev = deduped[item.stableKey]
            if (prev == null || score > prev.score) deduped[item.stableKey] = entry
        }
    }

    val sorted = deduped.values.sortedWith(
        compareBy<RankedAggregateItem> {
            playabilitySortTier((it.result as? ExploreSearchResult.Song)?.song, it.playability)
        }
            .thenByDescending { it.score }
            .thenBy { it.platformRank },
    )
    val main = ArrayList<RankedAggregateItem>()
    val restricted = ArrayList<RankedAggregateItem>()
    for (entry in sorted) {
        if (entry.playability == TrackPlayability.RESTRICTED) restricted += entry else main += entry
    }
    return UnifiedAggregateResults(items = main, restricted = restricted)
}
