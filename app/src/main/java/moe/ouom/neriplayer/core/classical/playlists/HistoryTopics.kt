package moe.ouom.neriplayer.core.classical.playlists

import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.*

/** The ranking and the statistics use the same measured rows, period and confirmed catalogue IDs. */
internal data class HistoryTopic(
    val dimension: ListeningDimension,
    val entityId: String,
    val name: String,
    val milliseconds: Long,
    val plays: Long,
    val sourceKeys: List<String>,
    val allHeardKeys: Set<String>,
    val composerName: String? = null,
) {
    val key = "${dimension.name}:$entityId"

    fun displayLabel(): String {
        val comp = shortComposerLabel() ?: return name
        return "$comp · $name"
    }

    fun playlistTitle(): String {
        val comp = shortComposerLabel() ?: return name
        return "$comp - $name"
    }

    fun searchQuery(): String {
        val comp = shortComposerLabel() ?: return name
        return "$comp $name"
    }

    private fun shortComposerLabel(): String? {
        if (dimension != ListeningDimension.WORK) return null
        val comp = composerName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val surname = comp.substringAfterLast(' ').trim().takeIf { it.length >= 3 } ?: comp
        return if (name.contains(surname, ignoreCase = true) || name.contains(comp, ignoreCase = true)) null
        else surname
    }
}

private val historyDimensions = listOf(ListeningDimension.COMPOSER, ListeningDimension.PERFORMER, ListeningDimension.WORK)

internal fun historyTopics(
    sources: List<SourceMeasure>,
    evidence: Map<String, RecordingRecognition>,
    byCount: Boolean,
): List<HistoryTopic> {
    if (sources.isEmpty() || evidence.isEmpty()) return emptyList()
    return historyDimensions.flatMap { dim ->
        classicalListeningRows(sources, evidence, dim, byCount).mapNotNull { r ->
            val name = r.label?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (r.unlabelled != Unlabelled.NONE || !r.key.startsWith("id:")) return@mapNotNull null
            val id = r.key.removePrefix("id:").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val composerName = if (dim == ListeningDimension.WORK) {
                r.sources.mapNotNull { s -> evidence[s.key]?.composer?.name?.takeIf { it.isNotBlank() } }
                    .distinct()
                    .singleOrNull()
            } else null
            HistoryTopic(dim, id, name, r.ms, r.plays, orderedHistorySources(r.sources, evidence, dim, byCount),
                r.sources.mapTo(hashSetOf()) { it.key }, composerName)
        }
    }.sortedWith(
        (if (byCount) compareByDescending<HistoryTopic> { it.plays }.thenByDescending { it.milliseconds }
        else compareByDescending<HistoryTopic> { it.milliseconds }.thenByDescending { it.plays })
            .thenBy { it.name }.thenBy { it.key }
    )
}

/** Rank topics and submissions by listening. Deduplicate proven mirrors only.
 * Within a submission the publisher's page number takes precedence over work IDs. */
private fun orderedHistorySources(
    sources: List<SourceMeasure>,
    evidence: Map<String, RecordingRecognition>,
    dimension: ListeningDimension,
    byCount: Boolean,
): List<String> {
    data class Identity(val recordingWork: Pair<String, String>?, val parent: String?)
    val groups = sources.groupBy {
        val r = evidence.getValue(it.key)
        val proven = r.recordingWork()
        Identity(proven, if (proven == null) r.source.groupId.ifBlank { it.key } else null)
    }
    val surviving = groups.values.flatMap { group ->
        val editions = group.groupBy { s -> evidence.getValue(s.key).source.groupId.ifBlank { s.key } }
        editions.entries.minWith(
            compareByDescending<Map.Entry<String, List<SourceMeasure>>> {
                it.value.distinctBy { s -> evidence.getValue(s.key).source.partIndex?.takeIf { n -> n > 0 }?.let { n -> "p:$n" } ?: "s:${s.key}" }.size
            }.thenByDescending { it.value.sumOf { s -> s.ms } }.thenBy { it.key }
        ).value
    }
    return orderPlaylistTracks(
        dimension, surviving, { evidence[it.key] }, { it.key }, { it.title },
        rank = { group ->
            val plays = group.sumOf { it.plays.coerceAtLeast(0).toLong() }
            val ms = group.sumOf { it.ms.coerceAtLeast(0L) }
            if (byCount) plays to ms else ms to plays
        },
    ).map { it.key }
}

/** The same ordering drives history, expanded pages, playback and saved playlists.
 * A multi-composer recital may split by composer, but each slice keeps its published order. */
internal fun <T> orderPlaylistTracks(
    dimension: ListeningDimension,
    tracks: List<T>,
    recognition: (T) -> RecordingRecognition?,
    key: (T) -> String,
    title: (T) -> String,
    rank: ((List<T>) -> Pair<Long, Long>)? = null,
): List<T> {
    if (tracks.size < 2) return tracks
    fun work(item: T) = recognition(item)?.works?.singleOrNull()?.id?.takeIf(String::isNotBlank)
    fun partTitle(item: T) = recognition(item)?.source?.partTitle?.takeIf(String::isNotBlank) ?: title(item)
    // Score a block once. During expansion preserve the order of the ranked history,
    // so adding unheard parts never changes the listening score.
    fun <B> ranked(blocks: Collection<B>, items: (B) -> List<T>): List<B> {
        if (rank == null || blocks.size < 2) return blocks.toList()
        return blocks.map { it to rank(items(it)) }
            .sortedWith(compareByDescending<Pair<B, Pair<Long, Long>>> { it.second.first }.thenByDescending { it.second.second })
            .map { it.first }
    }
    val composers = if (dimension == ListeningDimension.PERFORMER) {
        val groups = tracks.groupBy { recognition(it)?.composer?.id?.takeIf(String::isNotBlank) }
        ranked(groups.filterKeys { it != null }.values) { it } + listOfNotNull(groups[null])
    } else listOf(tracks)
    return composers.flatMap { group ->
        val submissions = group.groupBy { recognition(it)?.source?.groupId?.takeIf(String::isNotBlank) ?: key(it) }
        // A multi-page submission owns its own block. Single uploads of separate movements
        // can still be reunited by a confirmed work ID, even across different BVs.
        val byWork = submissions.entries.groupBy { (id, items) ->
            val singleWork = items.singleOrNull()?.let(::work)
            if (singleWork != null) "work:$singleWork" else "submission:$id"
        }
        ranked(byWork.values) { blocks -> blocks.flatMap { it.value } }.flatMap { blocks ->
            if (blocks.size > 1) {
                orderSubmissionItems(ranked(blocks) { it.value }.map { it.value.single() }, { null }, ::partTitle)
            } else {
                orderSubmissionItems(blocks.single().value,
                    { recognition(it)?.source?.partIndex?.takeIf { n -> n > 0 } }, ::partTitle)
            }
        }
    }
}

internal fun <T> orderSubmissionItems(
    items: List<T>,
    partIndexOf: (T) -> Int?,
    titleOf: (T) -> String,
): List<T> {
    if (items.size <= 1) return items
    val seenPages = hashSetOf<Int>()
    val unique = items.filter { item -> partIndexOf(item)?.let(seenPages::add) != false }
    val withOrder = unique.mapIndexed { idx, item ->
        val official = partIndexOf(item)?.takeIf { it > 0 }
        val natural = if (official == null) inferNaturalPartOrder(titleOf(item)) else null
        Triple(item, official, natural to idx)
    }
    val hasAnyOfficial = withOrder.any { it.second != null }
    if (hasAnyOfficial) {
        // Keep unnumbered items in their relative slots while placing all numbered parts in strict
        // ascending official partIndex order (分P顺序).
        val numbered = withOrder.filter { it.second != null }.sortedBy { it.second!! }.iterator()
        return withOrder.map { entry -> if (entry.second != null) numbered.next().first else entry.first }
    }
    val numberedHints = withOrder.count { it.third.first != null }
    if (numberedHints >= 2) {
        val sortedHints = withOrder.filter { it.third.first != null }
            .sortedWith(compareBy<Triple<T, Int?, Pair<Int?, Int>>> { it.third.first!! }.thenBy { it.third.second })
            .iterator()
        return withOrder.map { entry -> if (entry.third.first != null) sortedHints.next().first else entry.first }
    }
    return unique
}

private val actSceneOrder = Regex("""(?i)\bact\s*(\d{1,2})\s*[,.:;\-/\s]*scene\s*(\d{1,2})\b""")
private val explicitPartOrder = Regex("""(?i)(?:(?:^|[\s\[\(【（\-_/])(?:分\s*P|P|Part|CD|Disc|Track|Mvt\.?|Mov\.?|Movement)\s*#?\s*(\d{1,4})(?!\d)|第\s*([0-9一二两三四五六七八九十百]{1,4})\s*(?:乐章|樂章|首|部|幕|集|P)|(?<!\d)([1-9])(?:st|nd|rd|th)\s*(?:mvt|mov|movement)\b)""")
private val romanMovementOrder = Regex("""(?:^|[\s\-–—_:/|,，\(（])([IVX]{1,4})(?=\s*[\.\-–—:：)）\s]\s*(?:[A-Za-z\p{IsHan}]|$))""")
private val sepMovementOrder = Regex("""(?:_|–|—|:|：|,|，|\s-\s)\s*(\d{1,2})\.\s*[A-Za-z\p{IsHan}]""")
private val parenPartOrder = Regex("""[\(（]\s*(\d{1,2})\s*[\)）]\s*(?:[A-Za-z\p{IsHan}]|$)""")
private val leadingTrackOrder = Regex("""^\s*(?:No\.?\s*)?(\d{1,3})\s*(?:[.\-–—_、\)）]|(?=\s+in\s+[A-G]))""", RegexOption.IGNORE_CASE)

internal fun inferNaturalPartOrder(title: String): Int? {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return null
    actSceneOrder.find(trimmed)?.let { m ->
        val act = m.groupValues[1].toIntOrNull()
        val scene = m.groupValues[2].toIntOrNull()
        if (act != null && scene != null) return act * 100 + scene
    }
    explicitPartOrder.find(trimmed)?.let { m ->
        val raw = m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] }
        parsePartOrdinal(raw)?.let { return it }
    }
    romanMovementOrder.find(trimmed)?.let { m ->
        parseRomanNumeral(m.groupValues[1])?.let { return it }
    }
    sepMovementOrder.find(trimmed)?.let { m ->
        m.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
    }
    parenPartOrder.find(trimmed)?.let { m ->
        m.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
    }
    leadingTrackOrder.find(trimmed)?.let { m ->
        m.groupValues[1].toIntOrNull()?.takeIf { it in 1..999 }?.let { return it }
    }
    return null
}

private fun parsePartOrdinal(raw: String): Int? {
    raw.toIntOrNull()?.let { return it.takeIf { n -> n in 1..9999 } }
    var acc = 0
    var pending = 0
    for (ch in raw) when (ch) {
        '百' -> { acc += (if (pending == 0) 1 else pending) * 100; pending = 0 }
        '十' -> { acc += (if (pending == 0) 1 else pending) * 10; pending = 0 }
        '两' -> pending = 2
        '一', '二', '三', '四', '五', '六', '七', '八', '九' -> pending = "一二三四五六七八九".indexOf(ch) + 1
        else -> return null
    }
    return (acc + pending).takeIf { it in 1..9999 }
}

private fun parseRomanNumeral(raw: String): Int? = when (raw) {
    "I" -> 1; "II" -> 2; "III" -> 3; "IV" -> 4; "V" -> 5
    "VI" -> 6; "VII" -> 7; "VIII" -> 8; "IX" -> 9; "X" -> 10
    "XI" -> 11; "XII" -> 12
    else -> null
}

internal fun historyDiscoveryTags(topics: List<HistoryTopic>, perDimension: Int = 2): List<HistoryTopic> =
    historyDimensions.flatMap { dim -> topics.asSequence().filter { it.dimension == dim }.take(perDimension).toList() }
