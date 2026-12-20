package moe.ouom.neriplayer.core.classical.recommendation

import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.Performer
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.YearKind
import moe.ouom.neriplayer.core.classical.listening.ClassicalListeningProfile

internal enum class ReasonKind { ALTERNATE, PERFORMER, STYLE }
internal data class ListeningReason(val kind: ReasonKind, val label: String)
internal data class HomeFact(
    val key: String, val local: Boolean, val recognition: RecordingRecognition
)
internal data class HomeUnit(val workId: String, val recordingId: String? = null, val family: String? = null,
                             val credits: List<String> = emptyList(), val recordedYears: List<Int> = emptyList())
internal data class Suggested(val fact: HomeFact, val reason: ListeningReason, val unit: HomeUnit,
                              val heard: Long, val strength: Double)

private fun positive(score: Double?) = score != null && score.isFinite() && score > 0

/** No popularity fallback. A record with no evidence in this listener's profile has no reason. */
internal fun rankForHome(facts: List<HomeFact>, profile: ClassicalListeningProfile): List<List<Suggested>> {
    val knownVersions = profile.listenedMsByRecording.entries.filter { it.value > 0 }
        .groupBy({ it.key.second }, { it.key.first })
    val eligible = facts.mapNotNull { fact ->
        val r = fact.recognition
        val w = r.works.distinctBy { it.id }.singleOrNull() ?: return@mapNotNull null
        if (fact.key.isBlank() || w.id.isBlank() || r.kind != ContentKind.PERFORMANCE) return@mapNotNull null
        val cluster = r.performanceCluster?.id?.takeIf(String::isNotBlank)
        val heard = maxOf(profile.listenedMsBySource[fact.key] ?: 0L,
            cluster?.let { profile.listenedMsByRecording[it to w.id] } ?: 0L)
        if (heard >= 30_000) return@mapNotNull null
        val workHeard = positive(profile.workScores[w.id]) || !knownVersions[w.id].isNullOrEmpty()
        val credited = r.performers.filter { positive(profile.performerScores[it.id]) && it.name.isNotBlank() }
            .sortedWith(compareByDescending<Performer> {
                profile.performerScores[it.id]
            }.thenBy { it.id }).firstOrNull()
        // Different named pianists of a single-piano work can be compared even without a
        // date/matrix. An incomplete orchestra credit list or two generic "performers" cannot.
        val credits = r.performers.singleOrNull()
        val workText = (w.name + " " + r.source.partTitle + " " + r.source.parentTitle).lowercase(java.util.Locale.ROOT)
        val soloPiano = (w.genre.equals("piano", true) || soloTitle.containsMatchIn(w.name)) &&
            !multiplePianos.containsMatchIn(workText)
        val otherSoloist = credits?.takeIf { soloPiano && it.name.isNotBlank() && "pianist" in it.roles &&
            "conductor" !in it.roles && heard == 0L &&
            profile.heardSoloRolesByWork[w.id]?.get("pianist")?.let { ids ->
                ids.isNotEmpty() && it.id !in ids
            } == true
        }
        val period = w.period ?: r.composer?.period
        val genre = w.genre
        val (reason, strength) = when {
            cluster != null && knownVersions[w.id].orEmpty().any { it != cluster } ->
                ListeningReason(ReasonKind.ALTERNATE, "听过这部作品，换一版听") to (profile.workScores[w.id] ?: 1.0)
            otherSoloist != null ->
                ListeningReason(ReasonKind.ALTERNATE, "同一部作品，这次听${otherSoloist.name}") to
                    (profile.workScores[w.id] ?: 1.0)
            !workHeard && heard == 0L && credited != null ->
                ListeningReason(ReasonKind.PERFORMER, "你听过${credited.name}，试试这部作品") to
                    profile.performerScores.getValue(credited.id)
            !workHeard && heard == 0L && !genre.isNullOrBlank() && positive(profile.genreScores[genre]) ->
                ListeningReason(ReasonKind.STYLE, "从听过的${displayTag(genre)}，发现新作品") to profile.genreScores.getValue(genre)
            !workHeard && heard == 0L && !period.isNullOrBlank() && positive(profile.periodScores[period]) ->
                ListeningReason(ReasonKind.STYLE, "同是${displayTag(period)}作品，这部还没听过") to profile.periodScores.getValue(period)
            else -> return@mapNotNull null
        }
        // A parent can be a comparison collection with two different artists playing the very
        // same work. It is never a performance id. Fold compatible movements for the shelf only;
        // different confirmed casts or recording years stay separate, even in the same upload.
        val unit = if (cluster != null) HomeUnit(w.id, recordingId = cluster) else {
            val cast = r.performers.map { it.id }.distinct().sorted()
            val years = r.years.filter { it.kind == YearKind.RECORDING }.map { it.year }.distinct().sorted()
            val family = if (cast.isNotEmpty() || years.isNotEmpty() ||
                movementTitle.containsMatchIn(r.source.partTitle)) r.source.groupId.ifBlank { fact.key }
                else fact.key
            HomeUnit(w.id, family = family, credits = cast, recordedYears = years)
        }
        Suggested(fact, reason, unit, heard, strength)
    }
    val order = compareBy<Suggested> { it.heard > 0 }.thenByDescending { it.strength }
        .thenByDescending { it.fact.local }.thenBy { it.fact.key }
    val grouped = eligible.groupBy { it.unit }.values.map { copies ->
        // A verified imported copy before a network reference for the very same performance.
        copies.sortedWith(compareByDescending<Suggested> { it.fact.local }.then(order))
    }.sortedWith { a,b -> order.compare(a.first(), b.first()) }
    val lanes = ReasonKind.entries.map { k -> grouped.filter { it.first().reason.kind == k }.iterator() }
    return buildList { while (lanes.any { it.hasNext() }) for (lane in lanes) if (lane.hasNext()) add(lane.next()) }
}

private val movementTitle = Regex("(?i)第.{1,4}[乐樂]章|\\b(?:movement|allegro|adagio|andante|scherzo|finale)\\b")
private val soloTitle = Regex("(?i)\\b(piano (?:sonata|concerto)|solo piano)\\b|钢琴(?:奏鸣曲|协奏曲|独奏)")
private val multiplePianos = Regex("(?i)duet|duo|four[- ]hand|two pianos|2 pianos|four hands|四手|双钢琴|雙鋼琴|双人|双重协奏|double concerto")
private fun displayTag(tag: String): String = when (tag.lowercase(java.util.Locale.ROOT)) {
    "romantic", "late romantic", "early romantic" -> "浪漫主义"
    "classical" -> "古典时期"; "baroque" -> "巴洛克"; "renaissance" -> "文艺复兴"
    "modern", "20th century" -> "近现代"; "symphony" -> "交响曲"; "concerto" -> "协奏曲"
    "sonata" -> "奏鸣曲"; "chamber" -> "室内乐"; "keyboard" -> "键盘作品"
    "orchestral" -> "管弦乐"; "stage" -> "舞台作品"; "vocal" -> "声乐作品"
    "piano" -> "钢琴作品"; "post-romantic", "post romantic" -> "后浪漫主义"; "contemporary" -> "当代"
    "quartet", "string quartet" -> "四重奏"; else -> tag
}

/** Deterministic pages, no RNG or I/O in ranking. Failed and ambiguous recordings leave holes;
 * no padding with archive-only metadata. Non-playable duplicates cannot hide a second valid source. */
internal suspend fun <T> chooseVerifiedHomePage(
    ranked: List<List<Suggested>>, batch: Int, verify: suspend (Suggested) -> T?,
    onAccept: (List<Pair<Suggested, T>>) -> Unit = {}, maxCards: Int = 5, maxRemote: Int = 6
): List<Pair<Suggested, T>> {
    if (ranked.isEmpty() || maxCards <= 0) return emptyList()
    var checks = 0
    val offset = Math.floorMod(batch.toLong() * maxCards, ranked.size.toLong()).toInt()
    val accepted = mutableListOf<Pair<Suggested,T>>()
    for (i in ranked.indices) {
        for (row in ranked[(offset+i) % ranked.size]) {
            if (!row.fact.local && checks >= maxRemote) continue
            if (!row.fact.local) checks++
            val playable = verify(row) ?: continue
            accepted += row to playable
            onAccept(accepted.toList())
            break
        }
        if (accepted.size == maxCards) break
    }
    return accepted
}
