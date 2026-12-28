package moe.ouom.neriplayer.core.player.playback

import android.os.SystemClock
import java.time.ZoneId
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.model.SongItem

internal const val PLAYBACK_STATS_PERIODIC_FLUSH_MS = 15_000L
private const val PLAYBACK_STATS_MIN_LISTEN_MS_FOR_PLAY_COUNT = 30_000L
// Allow the two clock reads to straddle a scheduling tick, but not a clock adjustment.
private const val CLOCK_SKEW_TOLERANCE_MS = 1_000L
private const val PLAYBACK_POSITION_WRAP_TOLERANCE_MS = 3_000L

internal data class PlaybackStatsSnapshot(
    val song: SongItem,
    val listenedMs: Long,
    val playCountIncrement: Int,
    val scheduleSync: Boolean,
    val localPlaylistId: Long? = null,
    val measuredAt: Long,
    val zone: ZoneId,
    val clockContinuous: Boolean
)

internal class PlaybackStatsTracker(
    private val periodicFlushMs: Long = PLAYBACK_STATS_PERIODIC_FLUSH_MS,
    private val nowElapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val nowWallMs: () -> Long = System::currentTimeMillis,
    private val nowZone: () -> ZoneId = ZoneId::systemDefault
) {
    private data class ClockAnchor(val elapsed: Long, val wall: Long, val zone: ZoneId)
    private fun captureClock() = ClockAnchor(nowElapsedMs(), nowWallMs(), nowZone())

    private var trackingSong: SongItem? = null
    private var trackingSongKey: String? = null
    private var trackingLocalPlaylistId: Long? = null
    private var segmentStart: ClockAnchor? = null
    private var measuredEnd: ClockAnchor? = null
    private var clockContinuous = true
    private var accumulatedMs = 0L
    private var currentPlayListenedMs = 0L
    private var isPlaying = false
    private var hasCountedCurrentPlay = false
    private var lastPlaybackPositionMs: Long? = null
    private var suppressNextPositionWrap = false

    fun onSongChanged(
        song: SongItem?,
        localPlaylistId: Long? = null
    ): PlaybackStatsSnapshot? {
        val newKey = song?.stableKey()
        if (newKey == trackingSongKey && localPlaylistId == trackingLocalPlaylistId) {
            if (song != null) {
                trackingSong = song
            }
            return null
        }

        collectActiveSegmentLocked()
        val snapshot = flushLocked(countPlay = shouldCountCurrentPlay(), scheduleSync = true)
        trackingSong = song
        trackingSongKey = newKey
        trackingLocalPlaylistId = localPlaylistId
        accumulatedMs = 0L
        currentPlayListenedMs = 0L
        hasCountedCurrentPlay = false
        lastPlaybackPositionMs = null
        suppressNextPositionWrap = false
        segmentStart = null
        return snapshot
    }

    fun onPlayingChanged(playing: Boolean): PlaybackStatsSnapshot? {
        if (playing == isPlaying) {
            if (playing) {
                startActiveSegmentIfNeeded()
            }
            return null
        }

        if (playing) {
            isPlaying = true
            startActiveSegmentIfNeeded()
            return null
        }

        collectActiveSegmentLocked()
        isPlaying = false
        segmentStart = null
        return flushLocked(countPlay = shouldCountCurrentPlay(), scheduleSync = true)
    }

    fun flushPeriodic(): PlaybackStatsSnapshot? {
        collectActiveSegmentLocked()
        return flushLocked(countPlay = shouldCountCurrentPlay(), scheduleSync = false)
    }

    fun onPlaybackProgress(positionMs: Long): PlaybackStatsSnapshot? {
        val song = trackingSong ?: return null
        val resolvedPositionMs = positionMs.coerceAtLeast(0L)
        val previousPositionMs = lastPlaybackPositionMs
        lastPlaybackPositionMs = resolvedPositionMs
        if (suppressNextPositionWrap) {
            suppressNextPositionWrap = false
            return null
        }
        val durationMs = song.durationMs.takeIf { it > 0L } ?: return null
        if (previousPositionMs == null || previousPositionMs <= resolvedPositionMs) {
            return null
        }

        val nearEnd = previousPositionMs >=
            (durationMs - PLAYBACK_POSITION_WRAP_TOLERANCE_MS).coerceAtLeast(0L)
        val nearStart = resolvedPositionMs <= PLAYBACK_POSITION_WRAP_TOLERANCE_MS
        return if (nearEnd && nearStart) {
            onTrackEnded()
        } else {
            null
        }
    }

    fun onTrackEnded(): PlaybackStatsSnapshot? {
        collectActiveSegmentLocked()
        val snapshot = flushLocked(countPlay = true, scheduleSync = true)
        hasCountedCurrentPlay = false
        currentPlayListenedMs = 0L
        lastPlaybackPositionMs = null
        if (trackingSong != null && isPlaying) {
            segmentStart = captureClock()
        }
        return snapshot
    }

    fun onManualSeek(positionMs: Long) {
        lastPlaybackPositionMs = positionMs.coerceAtLeast(0L)
        suppressNextPositionWrap = true
    }

    fun flushFinal(): PlaybackStatsSnapshot? {
        collectActiveSegmentLocked()
        return flushLocked(countPlay = shouldCountCurrentPlay(), scheduleSync = true)
    }

    fun shouldFlushPeriodically(): Boolean {
        if (!isPlaying || trackingSong == null || periodicFlushMs <= 0L) return false
        val activeSegmentMs = activeSegmentElapsedMs()
        return accumulatedMs + activeSegmentMs >= periodicFlushMs
    }

    private fun collectActiveSegmentLocked() {
        val end = captureClock()
        measuredEnd = end
        val start = segmentStart ?: return
        if (!isPlaying) return
        val delta = end.elapsed - start.elapsed
        if (delta > 0L) {
            accumulatedMs += delta
            currentPlayListenedMs += delta
            val skew = (end.wall - start.wall) - delta
            clockContinuous = start.zone == end.zone && skew in -CLOCK_SKEW_TOLERANCE_MS..CLOCK_SKEW_TOLERANCE_MS
        }
        segmentStart = if (trackingSong != null) end else null
    }

    private fun startActiveSegmentIfNeeded() {
        if (trackingSong != null && segmentStart == null) segmentStart = captureClock()
    }

    private fun flushLocked(
        countPlay: Boolean,
        scheduleSync: Boolean
    ): PlaybackStatsSnapshot? {
        val song = trackingSong ?: return null
        val listenedMs = accumulatedMs.coerceAtLeast(0L)
        val playCountIncrement = if (countPlay && !hasCountedCurrentPlay) 1 else 0
        val end = measuredEnd ?: captureClock()
        val continuous = clockContinuous
        measuredEnd = null
        clockContinuous = true
        if (listenedMs <= 0L && playCountIncrement <= 0) return null

        accumulatedMs = 0L
        if (playCountIncrement > 0) {
            hasCountedCurrentPlay = true
        }
        return PlaybackStatsSnapshot(
            song = song,
            listenedMs = listenedMs,
            playCountIncrement = playCountIncrement,
            scheduleSync = scheduleSync,
            localPlaylistId = trackingLocalPlaylistId,
            measuredAt = end.wall,
            zone = end.zone,
            clockContinuous = continuous
        )
    }

    private fun activeSegmentElapsedMs(): Long {
        val start = segmentStart ?: return 0L
        return (nowElapsedMs() - start.elapsed).coerceAtLeast(0L)
    }

    private fun shouldCountCurrentPlay(): Boolean {
        return !hasCountedCurrentPlay &&
            currentPlayListenedMs >= PLAYBACK_STATS_MIN_LISTEN_MS_FOR_PLAY_COUNT
    }
}
