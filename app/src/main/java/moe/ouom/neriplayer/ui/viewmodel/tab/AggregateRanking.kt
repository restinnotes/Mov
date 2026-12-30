package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.classical.catalog.CatalogKeys
import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlan
import moe.ouom.neriplayer.data.model.SongItem

data class LocalPartHit(
    val song: SongItem,
    val bvid: String,
    val cid: Long,
    val page: Int,
    val parentTitle: String,
    val reviewText: String = "",
)

data class RankedAggregateItem(
    val result: ExploreSearchResult,
    val score: Double,
    val platformRank: Int,
    val localPart: LocalPartHit? = null,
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
    isLocalPart: Boolean = false,
): Double {
    val orig = query.trim()
    val origKey = CatalogKeys.normalize(orig)
    val hayRaw = listOf(title, artist, album, extraText).filter { it.isNotBlank() }.joinToString(" ")
    val hay = CatalogKeys.normalize(hayRaw)
    var score = 0.0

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
    if (isLocalPart) score += 10.0
    return score
}

internal fun buildUnifiedAggregateResults(
    providers: Map<moe.ouom.neriplayer.data.search.ClassicalAggregateSource, AggregateProviderState>,
    localParts: List<LocalPartHit>,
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
            val score = scoreAggregateItem(title, artist, album, "", query, plan, idx, isLocalPart = false)
            val entry = RankedAggregateItem(item, score, idx, localPart = null, playability = playability)
            val prev = deduped[item.stableKey]
            if (prev == null || score > prev.score) deduped[item.stableKey] = entry
        }
    }

    localParts.forEachIndexed { idx, hit ->
        val result = ExploreSearchResult.Song(hit.song)
        val key = "${result.stableKey}|local:${hit.cid}"
        val extra = "${hit.parentTitle} ${hit.reviewText}"
        val score = scoreAggregateItem(hit.song.name, hit.song.artist, hit.song.album, extra, query, plan, idx, isLocalPart = true)
        deduped[key] = RankedAggregateItem(result, score, idx, localPart = hit, playability = TrackPlayability.PLAYABLE)
    }

    val sorted = deduped.values.sortedWith(
        compareByDescending<RankedAggregateItem> { it.score }.thenBy { it.platformRank },
    )
    val main = ArrayList<RankedAggregateItem>()
    val restricted = ArrayList<RankedAggregateItem>()
    for (entry in sorted) {
        if (entry.playability == TrackPlayability.RESTRICTED) restricted += entry else main += entry
    }
    return UnifiedAggregateResults(items = main, restricted = restricted)
}
