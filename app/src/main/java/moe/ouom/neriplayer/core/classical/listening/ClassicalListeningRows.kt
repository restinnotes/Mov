package moe.ouom.neriplayer.core.classical.listening

import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition

internal enum class ListeningDimension { RECORDING, COMPOSER, PERFORMER, WORK }
internal enum class Unlabelled { NONE, UNKNOWN, MULTIPLE_WORKS, NON_PERFORMANCE }
internal data class ListeningRow(
    val key: String, val label: String?, val unlabelled: Unlabelled, val performers: List<String>,
    val sources: List<SourceMeasure>, val ms: Long, val plays: Long
)
private data class RowIdentity(val key: String, val label: String?, val unlabelled: Unlabelled = Unlabelled.NONE)

/**
 * Rows show measured time/play counters, not the preference score. Each credited collaborator was
 * heard for the whole performance; the performer view is participatory, not a pie chart.
 */
internal fun classicalListeningRows(
    sources: List<SourceMeasure>, evidence: Map<String, RecordingRecognition>, dimension: ListeningDimension,
    sortByCount: Boolean = false
): List<ListeningRow> {
    data class Group(val identity: RowIdentity, val sources: MutableList<SourceMeasure>, val credits: MutableSet<String>)
    val groups = linkedMapOf<String, Group>()
    // The store is normally keyed by source. A repeated sync snapshot is not a new play and
    // must not create duplicate LazyColumn keys when a group is expanded.
    val unique = linkedMapOf<String, SourceMeasure>()
    for (s in sources) {
        if (s.key.isBlank()) continue
        val prior = unique[s.key]
        unique[s.key] = if (prior == null) s else {
            val label = if (s.ms > prior.ms) s else prior
            label.copy(ms = maxOf(s.ms, prior.ms), plays = maxOf(s.plays, prior.plays))
        }
    }
    for (s in unique.values) {
        if (s.ms <= 0 && s.plays <= 0) continue
        val raw = evidence[s.key]
        val rec = raw?.takeIf { it.kind == ContentKind.PERFORMANCE }
        val other = raw?.kind == ContentKind.LECTURE || raw?.kind == ContentKind.NON_CLASSICAL
        val work = rec?.works?.distinctBy { it.id }?.singleOrNull()?.takeIf { rec.composers.size <= 1 }
        val missing = if (other) Unlabelled.NON_PERFORMANCE else Unlabelled.UNKNOWN
        val ids = when (dimension) {
            ListeningDimension.RECORDING -> {
                val proven = rec?.recordingWork()
                // Prefix the first arbitrary ID with its length; concatenation alone can collide.
                val key = proven?.let { "pair:${it.first.length}:${it.first}${it.second}" } ?: "source:${s.key}"
                listOf(RowIdentity(key, work?.name?.takeIf(String::isNotBlank) ?: s.title.takeIf(String::isNotBlank), if (other) missing else Unlabelled.NONE))
            }
            ListeningDimension.COMPOSER -> {
                val confirmed = rec?.composers.orEmpty().distinctBy { it.id }.sortedBy { it.id }
                when (confirmed.size) {
                    0 -> emptyList()
                    1 -> confirmed.map { RowIdentity("id:" + it.id, it.name) }
                    // No chapter-by-chapter timings: count this program once, not once PER composer.
                    else -> listOf(RowIdentity("program:" + confirmed.joinToString("") { it.id.length.toString() + ":" + it.id },
                        confirmed.joinToString(" / ") { it.name }))
                }
            }
            ListeningDimension.PERFORMER -> rec?.performers.orEmpty().distinctBy { it.id }.map { RowIdentity("id:${it.id}", it.name) }
            ListeningDimension.WORK -> when {
                work != null -> listOf(RowIdentity("id:${work.id}", work.name))
                rec != null && (rec.works.distinctBy { it.id }.size > 1 || rec.composers.size > 1) -> listOf(RowIdentity("multiple", null, Unlabelled.MULTIPLE_WORKS))
                else -> emptyList()
            }
        }.ifEmpty { listOf(RowIdentity("missing:$missing", null, missing)) }
        for (id in ids) {
            val group = groups.getOrPut(id.key) { Group(id, mutableListOf(), sortedSetOf()) }
            group.sources += s
            if (dimension == ListeningDimension.RECORDING) group.credits += rec?.performers.orEmpty().map { it.name }
        }
    }
    val rows = groups.values.map { (id, entries, credits) ->
        ListeningRow(id.key, id.label, id.unlabelled, credits.toList(), entries.sortedWith(
            compareByDescending<SourceMeasure> { it.ms }.thenBy { it.key }
        ), entries.sumOf { it.ms.coerceAtLeast(0L) }, entries.sumOf { it.plays.coerceAtLeast(0).toLong() })
    }
    val metric = if (sortByCount) compareByDescending<ListeningRow> { it.plays } else compareByDescending { it.ms }
    return rows.sortedWith(metric.thenBy { it.label.orEmpty() }.thenBy { it.key })
}
