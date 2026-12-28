package moe.ouom.neriplayer.core.classical.playlists

/** Only confirmed performance metadata and playable library entries enter this boundary. */
internal data class Topic(val id: String, val name: String)

internal data class PlaylistWork(val topic: Topic, val genre: String?, val period: String?)

internal data class PlaylistTrack<T>(
    val track: T,
    val key: String,
    val group: String,
    val cluster: String?,
    val composer: Topic?,
    val performers: List<Topic>,
    val works: List<PlaylistWork>,
    val order: Int,
    val exclusiveSoloistId: String? = null,
    val officialPartIndex: Int? = null
)

internal data class ListeningEvidence(
    val sources: Map<String, Long> = emptyMap(),
    val recordings: Map<Pair<String, String>, Long> = emptyMap(),
    val composers: Map<String, Double> = emptyMap(),
    val performers: Map<String, Double> = emptyMap(),
    val works: Map<String, Double> = emptyMap(),
    val genres: Map<String, Double> = emptyMap(),
    val periods: Map<String, Double> = emptyMap()
)

internal enum class RuleKind { COMPOSER, PERFORMER, COMPARE, DISCOVER }

internal data class Rule(val kind: RuleKind, val targetId: String? = null, val unheard: Boolean = false)
internal data class PlaylistPreview<T>(val tracks: List<T>, val recordingCount: Int)

internal class SmartPlaylistRules<T>(tracks: List<PlaylistTrack<T>>, private val history: ListeningEvidence) {
    // Unknown performance is NOT proof of a match across uploads. A confirmed performance key also
    // includes the work set, since a recital/collection can contain many different works.
    private data class RecordingKey(val cluster: String?, val fallback: Pair<String, Int?>?, val works: List<String>)
    private val rows = tracks.filter { it.key.isNotBlank() }.distinctBy { it.key }
    private val groups = rows.groupBy {
        val cluster = it.cluster?.takeIf(String::isNotBlank)
        val page = it.officialPartIndex?.takeIf { n -> n > 0 && it.group.isNotBlank() }
        val fallback = if (page != null) it.group to page else it.key to null
        RecordingKey(cluster, if (cluster == null) fallback else null,
            it.works.map { w -> w.topic.id }.distinct().sorted())
    }
    private val topicOrder = compareBy<Topic>({ it.name.lowercase(java.util.Locale.ROOT) }, { it.id })
    private fun uniqueTopics(items: List<Topic>) =
        items.filter { it.id.isNotBlank() && it.name.isNotBlank() }.sortedWith(topicOrder).distinctBy { it.id }

    // A different positively credited solo pianist on a one-pianist work proves a different
    // interpretation without pretending to identify a recording date. For an unverified take,
    // show at most one example per soloist. This evidence is NOT used to merge recordings.
    private val comparisonGroups: Map<String, Set<RecordingKey>> by lazy {
        groups.entries.filter { it.key.works.size == 1 }.groupBy { it.key.works.single() }
            .mapValues { (_, choices) ->
                val proven = choices.filter { it.key.cluster != null }
                fun solo(e: Map.Entry<RecordingKey, List<PlaylistTrack<T>>>): String? =
                    e.value.map { it.exclusiveSoloistId }.distinct().singleOrNull()
                val labelled = proven.mapNotNull(::solo).toSet()
                val unproven = choices.filter { it.key.cluster == null && solo(it) != null && solo(it) !in labelled }
                    .groupBy { solo(it)!! }.values.map { list ->
                        list.minWith(compareBy({ it.value.first().group }, { it.value.first().order }, { it.value.first().key })).key
                    }
                val certainCasts = proven.filter { solo(it) != null }.map { it.key }
                val alternatives = when {
                    proven.all { solo(it) != null } -> proven.map { it.key } + unproven
                    proven.size >= 2 -> proven.map { it.key }
                    else -> certainCasts + unproven // an unnamed player could be either candidate
                }
                alternatives.toSet()
            }.filterValues { it.size >= 2 }
    }

    fun topics(kind: RuleKind): List<Topic> = when (kind) {
        RuleKind.COMPOSER -> uniqueTopics(rows.mapNotNull { it.composer })
        RuleKind.PERFORMER -> uniqueTopics(rows.flatMap { it.performers })
        RuleKind.COMPARE -> uniqueTopics(rows.flatMap { it.works }.map { it.topic }.filter { it.id in comparisonGroups })
        RuleKind.DISCOVER -> emptyList()
    }

    private fun heard(key: RecordingKey, members: List<PlaylistTrack<T>>) =
        members.any { (history.sources[it.key] ?: 0L) > 0L } || key.cluster?.let { c ->
            key.works.any { (history.recordings[c to it] ?: 0L) > 0L }
        } == true

    private fun preference(members: List<PlaylistTrack<T>>): Double {
        // Take maxima within a facet: another upload, ten movements or a long credits list
        // must not give the same performance ten votes.
        fun positive(value: Double?) = value?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        return members.maxOf { r ->
            positive(r.composer?.id?.let(history.composers::get)) +
                (r.performers.maxOfOrNull { positive(history.performers[it.id]) } ?: 0.0) +
                (r.works.maxOfOrNull { w -> positive(history.works[w.topic.id]) +
                    positive(w.genre?.let(history.genres::get)) + positive(w.period?.let(history.periods::get)) } ?: 0.0)
        }
    }

    /** CID ordering is not page ordering. Keep unknown positions in their library slots; reorder
     * only numbered entries, using page positions actually observed by the source. */
    private fun orderedEdition(rows: List<PlaylistTrack<T>>): List<PlaylistTrack<T>> {
        val seenPages = hashSetOf<Int>()
        val unique = rows.sortedWith(compareBy({ it.order }, { it.key })).filter {
            val p = it.officialPartIndex
            p == null || p <= 0 || seenPages.add(p)
        }
        val numbers = unique.filter { (it.officialPartIndex ?: 0) > 0 }.sortedBy { it.officialPartIndex }.iterator()
        return unique.map { if ((it.officialPartIndex ?: 0) > 0) numbers.next() else it }
    }

    fun generate(rule: Rule): PlaylistPreview<T> {
        data class Choice<T>(val rows: List<PlaylistTrack<T>>, val score: Double)
        val chosen = groups.mapNotNull { (key, all) ->
            val isHeard = heard(key, all)
            val candidates = when (rule.kind) {
                RuleKind.COMPOSER -> all.filter { rule.targetId != null && it.composer?.id == rule.targetId }
                RuleKind.PERFORMER -> if (rule.unheard && isHeard) emptyList() else
                    all.filter { r -> r.performers.any { it.id == rule.targetId } }
                RuleKind.COMPARE -> if (key in comparisonGroups[rule.targetId].orEmpty()) all else emptyList()
                RuleKind.DISCOVER -> if (isHeard) emptyList() else all
            }
            if (candidates.isEmpty()) return@mapNotNull null
            val score = if (rule.kind == RuleKind.DISCOVER) preference(candidates) else 0.0
            if (rule.kind == RuleKind.DISCOVER && score <= 0.0) return@mapNotNull null
            // Keep ONE upload/edition, with all its available parts in library order; don't mix
            // movements from competing transfers or discard P2/P3 as duplicate performances.
            val edition = candidates.groupBy { it.group.ifBlank { it.key } }
                .mapValues { (_, rows) -> orderedEdition(rows) }.entries.minWith(compareByDescending<Map.Entry<String, List<PlaylistTrack<T>>>> { it.value.size }
                    .thenBy { it.key })
            Choice(edition.value, score)
        }
        val recordingCount = chosen.size
        // Keep all parts of the same submission (group) together in published partIndex (分P) order,
        // even when different parts had different work matches or scores.
        val groupedChoices = chosen
            .groupBy { c -> c.rows.first().group.ifBlank { c.rows.first().key } }
            .values
            .map { sameGroup ->
                val mergedRows = orderedEdition(sameGroup.flatMap { it.rows })
                val bestScore = sameGroup.maxOf { it.score }
                Choice(mergedRows, bestScore)
            }
            .sortedWith(compareByDescending<Choice<T>> { it.score }
                .thenBy { it.rows.first().works.minOfOrNull { w -> w.topic.name } ?: "" }
                .thenBy { it.rows.first().performers.minOfOrNull { p -> p.name } ?: "" }
                .thenBy { it.rows.first().group.ifBlank { it.rows.first().key } }
                .thenBy { it.rows.first().officialPartIndex?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
                .thenBy { it.rows.first().order }
                .thenBy { it.rows.first().key })
        return PlaylistPreview(groupedChoices.flatMap { c -> c.rows.map { it.track } }, recordingCount)
    }
}

/** The only save path for either entry point. Empty recommendations never create an empty list. */
internal suspend fun <T, R> saveSmartPlaylist(
    name: String, preview: PlaylistPreview<T>, create: suspend (String, List<T>) -> R
): R? = if (name.isBlank() || preview.tracks.isEmpty()) null else create(name.trim(), preview.tracks)


private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

/** Only provider-qualified saved SongItems. An arbitrary positive song id is not a NetEase track. */
internal fun savedProviderTrack(channel: String?, audioId: String?, youtubeEnabled: Boolean): Boolean {
    val id = audioId ?: return false
    return when {
        channel.equals("netease", ignoreCase = true) -> id.isNotEmpty() && id.all { it in '0'..'9' } &&
            (id.toLongOrNull() ?: 0L) > 0L
        channel.equals("youtubeMusic", ignoreCase = true) -> youtubeEnabled && videoIdPattern.matches(id)
        else -> false
    }
}
