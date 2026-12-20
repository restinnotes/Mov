package moe.ouom.neriplayer.core.classical.playlists

import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition

/** Project confirmed catalogue fields only. Never attempt a second parser or use song.artist as a fallback. */
internal fun <T> toPlaylistTrack(track: T, key: String, position: Int, r: RecordingRecognition): PlaylistTrack<T>? {
    if (r.kind != ContentKind.PERFORMANCE) return null
    val work = r.works.singleOrNull()
    val soloist = if (work?.genre?.lowercase(java.util.Locale.ROOT) in SOLO_KEYBOARD_GENRES &&
        r.candidates.isEmpty() && !sharedKeyboard.containsMatchIn(
            listOf(r.source.parentTitle, r.source.partTitle, work?.name.orEmpty()).joinToString(" ")
        )) r.performers.filter { p -> p.roles.any { it.equals("pianist", ignoreCase = true) } }
            .singleOrNull()?.id else null
    return PlaylistTrack(track, key, r.source.groupId, r.performanceCluster?.id,
        r.composer?.let { Topic(it.id, it.name) },
        r.performers.map { Topic(it.id, it.name) },
        r.works.map { PlaylistWork(Topic(it.id, it.name), it.genre, it.period ?: r.composer?.period) },
        position, soloist, r.source.partIndex?.takeIf { it > 0 })
}

private val SOLO_KEYBOARD_GENRES = setOf("piano", "solo piano", "piano solo", "keyboard solo", "piano sonata")
private val sharedKeyboard = Regex(
    """duet|duo|two pianos|2 pianos|four[ -]hands?|4[ -]hands?|vierh.ndig|quatre mains|四手|雙鋼琴|双钢琴|联弹|聯彈""",
    RegexOption.IGNORE_CASE
)
