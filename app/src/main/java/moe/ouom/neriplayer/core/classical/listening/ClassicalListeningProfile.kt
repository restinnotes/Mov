package moe.ouom.neriplayer.core.classical.listening

import java.time.Instant
import java.time.ZoneId
import kotlin.math.ln1p
import kotlin.math.pow
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition

/** Raw heard amounts and preference scores have different units. Source keys are SongItem.stableKey(). */
data class ClassicalListeningProfile(
    val listenedMsBySource: Map<String, Long> = emptyMap(),
    val listenedMsByRecording: Map<Pair<String, String>, Long> = emptyMap(),
    val workScores: Map<String, Double> = emptyMap(),
    val composerScores: Map<String, Double> = emptyMap(),
    val performerScores: Map<String, Double> = emptyMap(),
    val periodScores: Map<String, Double> = emptyMap(),
    val genreScores: Map<String, Double> = emptyMap(),
    /** Sole *identified* holder of a catalogue role on one heard credit; it is not a complete cast list. */
    val heardSoloRolesByWork: Map<String, Map<String, Set<String>>> = emptyMap()
)

internal data class SourceMeasure(val key: String, val title: String, val ms: Long, val plays: Int = 0, val coverUrl: String? = null)
internal data class DayMeasure(val key: String, val dayStartAt: Long, val ms: Long)

internal fun RecordingRecognition.recordingWork(): Pair<String, String>? {
    if (kind != ContentKind.PERFORMANCE || composers.size > 1) return null
    val cluster = performanceCluster?.id?.takeIf { it.isNotBlank() } ?: return null
    val work = works.distinctBy { it.id }.singleOrNull()?.id?.takeIf { it.isNotBlank() } ?: return null
    return cluster to work
}

private data class PreferenceUnit(val proven: Boolean, val family: String, val workId: String?, val credits: List<String>)
private data class HeardUnit(
    val byDay: MutableMap<Long, Double> = sortedMapOf(),
    var undatedMs: Double = 0.0,
    val works: MutableSet<String> = sortedSetOf(),
    val composers: MutableSet<String> = sortedSetOf(),
    val performers: MutableSet<String> = sortedSetOf(),
    val genres: MutableSet<String> = sortedSetOf(),
    val periods: MutableSet<String> = sortedSetOf()
)

private fun MutableMap<String, Double>.credit(ids: Set<String>, amount: Double) {
    // Collaborators share the preference signal; a quartet doesn't get four times a soloist's vote.
    if (ids.isEmpty()) return
    val part = amount / ids.size
    for (id in ids) this[id] = getOrDefault(id, 0.0) + part
}

/** No play-count, track length, playback cursor, queue position, or favourite flag enters this model. */
internal fun buildClassicalListeningProfile(
    measures: List<SourceMeasure>,
    dayMeasures: List<DayMeasure>,
    evidence: Map<String, RecordingRecognition>,
    nowMillis: Long,
    zone: ZoneId
): ClassicalListeningProfile {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().toEpochDay()
    val snapshots = mutableMapOf<String, MutableMap<Long, Long>>()
    for (sample in dayMeasures) {
        if (sample.key.isBlank() || sample.ms <= 0 || sample.dayStartAt <= 0 || sample.dayStartAt > nowMillis) continue
        val starts = snapshots.getOrPut(sample.key) { mutableMapOf() }
        // A repeated snapshot isn't a second listen. Travelling can produce two distinct
        // recorded midnights that fall on one date in the current zone: both durations still count.
        starts.merge(sample.dayStartAt, sample.ms, ::maxOf)
    }
    val datesBySource = snapshots.mapValues { (_, starts) ->
        val dates = mutableMapOf<Long, Long>()
        starts.forEach { (start, duration) ->
            val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().toEpochDay()
            dates.merge(day, duration, Long::plus)
        }
        dates
    }
    val totals = sortedMapOf<String, Long>()
    measures.filter { it.key.isNotBlank() }.forEach { totals[it.key] = maxOf(it.ms, totals[it.key] ?: 0L) }
    // If a legacy import has only day facts, those are legitimate duration. Never add them to a lifetime total.
    datesBySource.forEach { (id, days) -> totals.putIfAbsent(id, days.values.sum()) }
    val heard = linkedMapOf<Pair<String, String>, Long>()
    val units = linkedMapOf<PreferenceUnit, HeardUnit>()
    val soloRoles = sortedMapOf<String, MutableMap<String, MutableSet<String>>>()
    for ((sourceKey, total) in totals) {
        if (total <= 0) continue
        val rec = evidence[sourceKey]?.takeIf { it.kind == ContentKind.PERFORMANCE } ?: continue
        val singleWork = rec.works.distinctBy { it.id }.singleOrNull()?.takeIf { rec.composers.size <= 1 }
        val workId = singleWork?.id
        if (workId != null) {
            val castByRole = rec.performers.flatMap { p -> p.roles.map { role -> role.lowercase() to p.id } }
                .groupBy({ it.first }, { it.second })
            for ((role, credits) in castByRole) {
                val only = credits.distinct().singleOrNull() ?: continue
                if (role.isNotBlank()) soloRoles.getOrPut(workId) { sortedMapOf() }.getOrPut(role) { sortedSetOf() } += only
            }
        }
        val knownKey = rec.recordingWork()
        if (knownKey != null) heard[knownKey] = (heard[knownKey] ?: 0L) + total
        // Unproven versions are NOT merged in recording statistics. For scoring only, neighbouring
        // parts of the same parent/work with the same credits share a unit rather than buying extra votes.
        val unitKey = knownKey?.let { PreferenceUnit(true, it.first, it.second, emptyList()) } ?: PreferenceUnit(
            false, rec.source.groupId.ifBlank { sourceKey }, workId,
            rec.composers.map { it.id }.distinct().sorted() + rec.performers.map { it.id }.distinct().sorted()
        )
        val unit = units.getOrPut(unitKey) { HeardUnit() }
        val days = datesBySource[sourceKey].orEmpty()
        val datedMs = days.values.sumOf { it.toDouble() }
        // During sync or between two StateFlow emissions the daily sum may temporarily exceed lifetime.
        val scale = if (datedMs > total.toDouble()) total / datedMs else 1.0
        unit.undatedMs += (total - datedMs).coerceAtLeast(0.0)
        days.forEach { (day, ms) -> unit.byDay[day] = unit.byDay.getOrDefault(day, 0.0) + ms * scale }
        workId?.let(unit.works::add)
        unit.composers += rec.composers.map { it.id }
        unit.performers += rec.performers.map { it.id }
        singleWork?.genre?.takeIf(String::isNotBlank)?.let(unit.genres::add)
        (singleWork?.period ?: rec.composer?.period)?.takeIf(String::isNotBlank)?.let(unit.periods::add)
    }

    val works = sortedMapOf<String, Double>()
    val composers = sortedMapOf<String, Double>()
    val performers = sortedMapOf<String, Double>()
    val genres = sortedMapOf<String, Double>()
    val periods = sortedMapOf<String, Double>()
    for (unit in units.values) {
        // Retention can discard dated facts. Undated lifetime gets a small baseline, never assigned to today.
        var effectiveMs = 0.05 * unit.undatedMs
        var datedWeight = 0.0
        var strongest = 0.0
        for ((day, ms) in unit.byDay) {
            val weight = 0.5.pow((today - day).coerceAtLeast(0L) / 45.0)
            // Timed and undated old history share the same floor; retention never makes an old play "new".
            effectiveMs += ms * (0.05 + 0.95 * weight)
            if (ms >= 30_000L) {
                datedWeight += weight
                strongest = maxOf(strongest, weight)
            }
        }
        // One long session can matter, but ten same-day parts purchase no ten-play/relisten bonus.
        val score = ln1p(effectiveMs / 60_000.0) + 0.7 * ln1p((datedWeight - strongest).coerceAtLeast(0.0))
        works.credit(unit.works, score)
        composers.credit(unit.composers, score)
        performers.credit(unit.performers, score)
        genres.credit(unit.genres, score)
        periods.credit(unit.periods, score)
    }
    return ClassicalListeningProfile(totals.filterValues { it > 0 }, heard, works, composers, performers, periods, genres, soloRoles)
}
