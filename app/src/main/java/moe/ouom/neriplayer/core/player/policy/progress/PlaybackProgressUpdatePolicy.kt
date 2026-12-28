package moe.ouom.neriplayer.core.player.policy.progress

internal const val PLAYBACK_PROGRESS_STARTUP_UPDATE_INTERVAL_MS = 80L
internal const val PLAYBACK_PROGRESS_INTERACTIVE_UPDATE_INTERVAL_MS = 250L
internal const val PLAYBACK_PROGRESS_BACKGROUND_UPDATE_INTERVAL_MS = 1_500L
internal const val PLAYBACK_PROGRESS_BACKGROUND_IDLE_UPDATE_INTERVAL_MS = 5_000L
internal const val PLAYBACK_PROGRESS_STATS_UPDATE_INTERVAL_MS = 1_000L

internal fun shouldRunPlaybackProgressUpdates(
    initialized: Boolean,
    pendingMediaLoad: Boolean,
    hasMediaItem: Boolean,
    isPlaying: Boolean,
    playWhenReady: Boolean
): Boolean {
    return initialized &&
        !pendingMediaLoad &&
        hasMediaItem &&
        (isPlaying || playWhenReady)
}

internal fun hasPlaybackProgressAdvancedSinceBaseline(
    currentPositionMs: Long,
    baselinePositionMs: Long,
    toleranceMs: Long
): Boolean {
    val current = currentPositionMs.coerceAtLeast(0L)
    val baseline = baselinePositionMs.coerceAtLeast(0L)
    return current - baseline > toleranceMs.coerceAtLeast(0L)
}

internal fun resolvePlaybackProgressUpdateIntervalMs(
    playbackProgressAdvanceReported: Boolean,
    interactiveNowPlayingVisible: Boolean,
    realtimeExternalLyricsActive: Boolean = false,
    allowLowPowerBackgroundCadence: Boolean = false
): Long {
    if (!playbackProgressAdvanceReported) {
        return PLAYBACK_PROGRESS_STARTUP_UPDATE_INTERVAL_MS
    }
    if (interactiveNowPlayingVisible || realtimeExternalLyricsActive) {
        return PLAYBACK_PROGRESS_INTERACTIVE_UPDATE_INTERVAL_MS
    }
    return if (allowLowPowerBackgroundCadence) {
        PLAYBACK_PROGRESS_BACKGROUND_IDLE_UPDATE_INTERVAL_MS
    } else {
        PLAYBACK_PROGRESS_BACKGROUND_UPDATE_INTERVAL_MS
    }
}

/**
 * 熄屏/无交互播放页且不需要周期性跳过检查或单曲循环回绕监听时，
 * 允许彻底停止进度轮询协程（0 唤醒、纯事件驱动）；返回播放页或状态切换时再恢复。
 */
internal fun shouldSuspendBackgroundProgressPolling(
    classicalLowPowerEnabled: Boolean,
    playbackProgressAdvanceReported: Boolean,
    interactiveNowPlayingVisible: Boolean,
    realtimeExternalLyricsActive: Boolean,
    hasActiveSkipChecks: Boolean,
    listenTogetherActive: Boolean,
    repeatOneEnabled: Boolean
): Boolean {
    return classicalLowPowerEnabled &&
        playbackProgressAdvanceReported &&
        !interactiveNowPlayingVisible &&
        !realtimeExternalLyricsActive &&
        !hasActiveSkipChecks &&
        !listenTogetherActive &&
        !repeatOneEnabled
}
