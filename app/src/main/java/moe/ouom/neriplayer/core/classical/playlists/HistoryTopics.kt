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
            HistoryTopic(dim, id, name, r.ms, r.plays, orderedHistorySources(r.sources, evidence),
                r.sources.mapTo(hashSetOf()) { it.key }, composerName)
        }
    }.sortedWith(
        (if (byCount) compareByDescending<HistoryTopic> { it.plays }.thenByDescending { it.milliseconds }
        else compareByDescending<HistoryTopic> { it.milliseconds }.thenByDescending { it.plays })
            .thenBy { it.name }.thenBy { it.key }
    )
}

/** Rank the *topics* by actual listening including repeat listens. When building a playlist, keep
 * one edition of a proven recording and its distinct movements in published (not CID) order.
 * Without proven recording + work, never merge two uploads. */
private fun orderedHistorySources(sources: List<SourceMeasure>, evidence: Map<String, RecordingRecognition>): List<String> {
    data class Identity(val recordingWork: Pair<String, String>?, val parent: String?)
    val groups = sources.groupBy {
        val r = evidence.getValue(it.key)
        val proven = r.recordingWork()
        Identity(proven, if (proven == null) r.source.groupId.ifBlank { it.key } else null)
    }
    return groups.values.flatMap { group ->
        val editions = group.groupBy { s -> evidence.getValue(s.key).source.groupId.ifBlank { s.key } }
        val edition = editions.entries.minWith(
            compareByDescending<Map.Entry<String, List<SourceMeasure>>> {
                it.value.distinctBy { s -> evidence.getValue(s.key).source.partIndex?.takeIf { n -> n > 0 }?.let { n -> "p:$n" } ?: "s:${s.key}" }.size
            }.thenByDescending { it.value.sumOf { s -> s.ms } }.thenBy { it.key }
        ).value
        fun page(s: SourceMeasure) = evidence.getValue(s.key).source.partIndex?.takeIf { it > 0 }
        val seen = hashSetOf<Int>()
        val unique = edition.filter { s -> page(s)?.let(seen::add) != false }
        val numbered = unique.filter { page(it) != null }.sortedBy(::page).iterator()
        unique.map { if (page(it) != null) numbered.next().key else it.key }
    }
}

internal fun historyDiscoveryTags(topics: List<HistoryTopic>, perDimension: Int = 2): List<HistoryTopic> =
    historyDimensions.flatMap { dim -> topics.asSequence().filter { it.dimension == dim }.take(perDimension).toList() }
