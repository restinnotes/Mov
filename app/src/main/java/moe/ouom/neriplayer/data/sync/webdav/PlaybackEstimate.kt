package moe.ouom.neriplayer.data.sync.webdav

import kotlin.math.roundToLong

internal data class PlaybackEstimate(val live: Boolean, val positionMs: Long) {
    val resumeMs: Long get() = (positionMs - if (live) 3000L else 0L).coerceAtLeast(0)
}

internal fun estimatePlayback(
    playing: Boolean, positionMs: Long, durationMs: Long, speed: Double, ageMs: Long
): PlaybackEstimate {
    val age = ageMs.coerceAtLeast(0)
    val live = playing && age < 90_000
    val position = positionMs + if (live) (age * speed).roundToLong() else 0L
    return PlaybackEstimate(live, position.coerceIn(0, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE))
}
