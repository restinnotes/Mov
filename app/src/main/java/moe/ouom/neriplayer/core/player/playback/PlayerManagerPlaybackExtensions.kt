@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package moe.ouom.neriplayer.core.player.playback

import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.sync.webdav.MovPlayback
import moe.ouom.neriplayer.data.sync.webdav.sanitizeHandoffCoverUrl
import org.json.JSONObject
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.classical.MovPerfDiagnostics
import moe.ouom.neriplayer.core.classical.queue.expandBiliVideoPartsAfterCurrent
import moe.ouom.neriplayer.core.classical.queue.shouldExpandBiliPartsOnPlayback
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.LocalPlaylistPlaybackSource
import moe.ouom.neriplayer.core.player.audio.focus.StartupAudioFocusController
import moe.ouom.neriplayer.core.player.debug.playbackStateName
import moe.ouom.neriplayer.core.player.lifecycle.clearUsbExclusiveInterruptedPlaybackIntent
import moe.ouom.neriplayer.core.player.lifecycle.prepareUsbExclusiveRouteForManualPlayback
import moe.ouom.neriplayer.core.player.lifecycle.syncCallAudioModeFromSystem
import moe.ouom.neriplayer.core.player.lifecycle.updateAudioOffloadPreferences
import moe.ouom.neriplayer.core.player.model.PlayerEvent
import moe.ouom.neriplayer.core.player.model.SongUrlResult
import moe.ouom.neriplayer.core.player.model.mergeSelectedPlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.resolvePlayerQueueRestoreOrder
import moe.ouom.neriplayer.core.player.model.resolvePlayerRepeatAllShuffleOrder
import moe.ouom.neriplayer.core.player.model.resolvePlayerSequentialShuffleOrder
import moe.ouom.neriplayer.core.player.persistence.persistStateNow
import moe.ouom.neriplayer.core.player.persistence.scheduleStatePersist
import moe.ouom.neriplayer.core.player.prefetch.prefetchNextGenericTrackUrl
import moe.ouom.neriplayer.core.player.policy.audio.shouldRePrepareStoppedMediaAfterCall
import moe.ouom.neriplayer.core.player.policy.audio.shouldRebuildAudioOutputOnPlayAfterCall
import moe.ouom.neriplayer.core.player.policy.command.PlaybackCommandSource
import moe.ouom.neriplayer.core.player.policy.command.PlaybackStartPlan
import moe.ouom.neriplayer.core.player.policy.command.USB_TRACK_TRANSITION_PROTECTION_FADE_DURATION_MS
import moe.ouom.neriplayer.core.player.policy.command.resolveEffectivePlaybackStartPlan
import moe.ouom.neriplayer.core.player.policy.command.resolveManagedPlaybackStartPlan
import moe.ouom.neriplayer.core.player.policy.command.TimelinePlaybackStart
import moe.ouom.neriplayer.core.player.policy.command.resolveManualResumePlaybackDecision
import moe.ouom.neriplayer.core.player.policy.command.resolveNoFadePlaybackStartPlan
import moe.ouom.neriplayer.core.player.policy.command.resolvePauseVolumePlan
import moe.ouom.neriplayer.core.player.policy.command.resolvePlaybackContinuationStartPlan
import moe.ouom.neriplayer.core.player.policy.command.shouldPausePlaybackWhenToggling
import moe.ouom.neriplayer.core.player.policy.failure.PlaybackFailureAdvanceAction
import moe.ouom.neriplayer.core.player.policy.failure.resolvePlaybackFailureAdvanceAction
import moe.ouom.neriplayer.core.player.policy.pending.resolvePendingMediaLoadEntryAction
import moe.ouom.neriplayer.core.player.policy.pending.resolvePendingPauseAction
import moe.ouom.neriplayer.core.player.policy.pending.resolvePendingPlayAction
import moe.ouom.neriplayer.core.player.policy.pending.resolvePendingSeekAction
import moe.ouom.neriplayer.core.player.policy.pending.resolveSeekExecutionAction
import moe.ouom.neriplayer.core.player.policy.pending.shouldApplyResolvedMedia
import moe.ouom.neriplayer.core.player.policy.pending.shouldApplyResolvedMediaSideEffects
import moe.ouom.neriplayer.core.player.policy.progress.LONG_FORM_PLAYBACK_MIN_DURATION_MS
import moe.ouom.neriplayer.core.player.policy.progress.PLAYBACK_PROGRESS_STATS_UPDATE_INTERVAL_MS
import moe.ouom.neriplayer.core.player.policy.progress.resolvePlaybackProgressUpdateIntervalMs
import moe.ouom.neriplayer.core.player.policy.progress.shouldRunPlaybackProgressUpdates
import moe.ouom.neriplayer.core.player.policy.progress.shouldSuspendBackgroundProgressPolling
import moe.ouom.neriplayer.core.player.policy.skip.BiliSkipSegmentSource
import moe.ouom.neriplayer.core.player.policy.skip.resolveBiliSkipSegmentPromptMessageRes
import moe.ouom.neriplayer.core.player.policy.wake.PlaybackTransitionWakeLock
import moe.ouom.neriplayer.core.player.prefetch.cancelGenericUrlPrefetchUnlessReusableForSong
import moe.ouom.neriplayer.core.player.prefetch.cancelYouTubePrefetchForPlaybackDemand
import moe.ouom.neriplayer.core.player.prefetch.clearPlaybackDemandCacheKey
import moe.ouom.neriplayer.core.player.prefetch.kickoffYouTubePlaybackIntentWarmup
import moe.ouom.neriplayer.core.player.prefetch.replacePlaybackDemandCacheKey
import moe.ouom.neriplayer.core.player.resolver.youtube.YouTubeSeekRefreshPolicy
import moe.ouom.neriplayer.core.player.service.AudioPlayerService
import moe.ouom.neriplayer.core.player.url.cancelUrlRefreshIfNotReusableForPendingLoad
import moe.ouom.neriplayer.core.player.url.allowsCustomCacheKey
import moe.ouom.neriplayer.core.player.url.listenTogetherFallbackResult
import moe.ouom.neriplayer.core.player.url.listenTogetherPreferredQualityKey
import moe.ouom.neriplayer.core.player.url.mergeListenTogetherFallbackResult
import moe.ouom.neriplayer.core.player.url.resolveSongUrl
import moe.ouom.neriplayer.core.player.url.resolvePlaybackAudioInfoForListenTogetherStreamCandidate
import moe.ouom.neriplayer.core.player.url.scheduleLocalAudioInfoHydrationIfNeeded
import moe.ouom.neriplayer.core.player.url.synchronizeCachedPlaybackDescriptor
import moe.ouom.neriplayer.core.player.url.youtubePlaybackRecoveryStrategyForSeek
import moe.ouom.neriplayer.core.player.usb.path.UsbExclusiveAudioPathState
import moe.ouom.neriplayer.core.player.usb.path.UsbExclusiveAudioPathTracker
import moe.ouom.neriplayer.core.player.watchdog.cancelPlaybackStartupWatchdog
import moe.ouom.neriplayer.core.player.watchdog.clearActivePlaybackCandidates
import moe.ouom.neriplayer.core.player.watchdog.configureActivePlaybackCandidates
import moe.ouom.neriplayer.core.player.watchdog.currentPlaybackCandidate
import moe.ouom.neriplayer.core.player.watchdog.isPlaybackActuallyAdvancing
import moe.ouom.neriplayer.core.player.watchdog.resetPlaybackProgressAdvanceBaseline
import moe.ouom.neriplayer.core.player.watchdog.resetPlaybackRuntimeWatchdog
import moe.ouom.neriplayer.core.player.watchdog.recordPlaybackRuntimeProgress
import moe.ouom.neriplayer.core.player.watchdog.schedulePlaybackStartupWatchdog
import moe.ouom.neriplayer.core.player.watchdog.schedulePlaybackRuntimeWatchdog
import moe.ouom.neriplayer.data.local.audioimport.LocalAudioImportManager
import moe.ouom.neriplayer.data.local.playlist.runLocalPlaylistMutationSafely
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.data.platform.youtube.youtubeMusicThumbnailUrl
import moe.ouom.neriplayer.listentogether.playback.shouldShowListenTogetherPreviewClipNotice
import moe.ouom.neriplayer.ui.feedback.AppFeedback

internal fun PlayerManager.cancelVolumeFadeImpl(resetToFull: Boolean = false) {
    val hadActiveFade = volumeFadeJob?.isActive == true
    if (hadActiveFade || resetToFull) {
        NPLogger.d(
            "NERI-PlayerManager",
            "cancelVolumeFade: hadActiveFade=$hadActiveFade, resetToFull=$resetToFull, currentSong=${_currentSongFlow.value?.name}"
        )
    }
    volumeFadeJob?.cancel()
    volumeFadeJob = null
    if (resetToFull && !isAudioRouteMuteSuppressed() && isPlayerInitialized()) {
        runPlayerActionOnMainThread {
            runCatching { player.volume = 1f }
        }
    }
}

internal fun PlayerManager.cancelPendingPauseRequestImpl(resetVolumeToFull: Boolean = false) {
    val hadPendingPause = pendingPauseJob?.isActive == true
    if (hadPendingPause || resetVolumeToFull) {
        NPLogger.d(
            "NERI-PlayerManager",
            "cancelPendingPauseRequest: hadPendingPause=$hadPendingPause, resetVolumeToFull=$resetVolumeToFull, currentSong=${_currentSongFlow.value?.name}"
        )
    }
    pendingPauseJob?.cancel()
    pendingPauseJob = null
    if (
        resetVolumeToFull &&
        hadPendingPause &&
        !isAudioRouteMuteSuppressed() &&
        isPlayerInitialized()
    ) {
        runPlayerActionOnMainThread {
            if (isPlayerInitialized()) {
                player.volume = 1f
            }
        }
    }
}

private fun PlayerManager.isAudioRouteMuteSuppressed(): Boolean {
    return audioRouteMuteRestoreVolume?.let { it > 0f } == true
}

private fun PlayerManager.volumeWhileAudioRouteMuted(volume: Float): Float {
    return if (isAudioRouteMuteSuppressed()) 0f else volume
}

internal fun PlayerManager.clearAudioRouteMuteSuppression(reason: String) {
    clearAudioRouteMuteSuppression(
        reason = reason,
        preserveExplicitRestore = shouldMuteListenTogetherListenerForAudioRouteLoss()
    )
}

internal fun PlayerManager.clearAudioRouteMuteSuppression(
    reason: String,
    preserveExplicitRestore: Boolean
) {
    if (
        preserveExplicitRestore &&
        shouldDeferAudioRouteMuteRestore(audioRouteMuteRequiresExplicitRestore)
    ) {
        NPLogger.d(
            "NERI-PlayerManager",
            "clearAudioRouteMuteSuppression(): keep explicit listener mute, reason=$reason, currentSong=${_currentSongFlow.value?.name}"
        )
        return
    }
    val suppressedVolume = audioRouteMuteRestoreVolume
    audioRouteMuteRestoreVolume = null
    audioRouteMuteRequiresExplicitRestore = false
    _audioRouteMuteSuppressedFlow.value = false
    if (suppressedVolume == null) return
    resetPlaybackRuntimeWatchdog(reason = "audio_route_mute_cleared")
    NPLogger.d(
        "NERI-PlayerManager",
        "clearAudioRouteMuteSuppression(): reason=$reason, suppressedVolume=$suppressedVolume, currentSong=${_currentSongFlow.value?.name}"
    )
}

internal fun shouldDeferAudioRouteMuteRestore(
    requiresExplicitRestore: Boolean
): Boolean = requiresExplicitRestore

internal fun resolveAudioRouteMuteRestoreVolume(
    currentVolume: Float,
    existingRestoreVolume: Float?
): Float? {
    return existingRestoreVolume?.takeIf { it > 0f }
        ?: currentVolume.coerceIn(0f, 1f).takeIf { it > 0f }
}

internal fun PlayerManager.suppressPlaybackForAudioRouteLoss(reason: String) {
    if (!isPlayerInitialized()) return
    val requiresExplicitRestore = shouldMuteListenTogetherListenerForAudioRouteLoss()
    cancelVolumeFade(resetToFull = false)
    runPlayerActionOnMainThread {
        if (!isPlayerInitialized()) return@runPlayerActionOnMainThread
        val currentVolume = runCatching { player.volume.coerceIn(0f, 1f) }.getOrDefault(1f)
        val restoreVolume = resolveAudioRouteMuteRestoreVolume(
            currentVolume = currentVolume,
            existingRestoreVolume = audioRouteMuteRestoreVolume
        )
        if (restoreVolume == null) {
            audioRouteMuteRestoreVolume = null
            audioRouteMuteRequiresExplicitRestore = false
            _audioRouteMuteSuppressedFlow.value = false
            resetPlaybackRuntimeWatchdog(reason = "audio_route_mute_noop")
            return@runPlayerActionOnMainThread
        }
        audioRouteMuteRestoreVolume = restoreVolume
        audioRouteMuteRequiresExplicitRestore =
            audioRouteMuteRequiresExplicitRestore || requiresExplicitRestore
        _audioRouteMuteSuppressedFlow.value = true
        resetPlaybackRuntimeWatchdog(reason = "audio_route_mute_entered")
        player.volume = 0f
        NPLogger.d(
            "NERI-PlayerManager",
            "suppressPlaybackForAudioRouteLoss(): reason=$reason, capturedVolume=$restoreVolume, explicitRestore=${audioRouteMuteRequiresExplicitRestore}, currentSong=${_currentSongFlow.value?.name}"
        )
    }
}

internal fun PlayerManager.restoreAudioRouteMuteImpl() {
    val restoreVolume = audioRouteMuteRestoreVolume ?: run {
        audioRouteMuteRequiresExplicitRestore = false
        _audioRouteMuteSuppressedFlow.value = false
        return
    }
    audioRouteMuteRestoreVolume = null
    audioRouteMuteRequiresExplicitRestore = false
    _audioRouteMuteSuppressedFlow.value = false
    resetPlaybackRuntimeWatchdog(reason = "audio_route_mute_restored")
    if (!isPlayerInitialized()) return
    runPlayerActionOnMainThread {
        if (!isPlayerInitialized()) return@runPlayerActionOnMainThread
        player.volume = restoreVolume.coerceIn(0f, 1f)
        schedulePlaybackRuntimeWatchdog(reason = "audio_route_mute_restored")
        NPLogger.d(
            "NERI-PlayerManager",
            "restoreAudioRouteMuteImpl(): restoredVolume=$restoreVolume, currentSong=${_currentSongFlow.value?.name}"
        )
    }
}

internal fun PlayerManager.restorePlaybackAfterTransientAudioRouteLoss(reason: String) {
    if (shouldDeferAudioRouteMuteRestore(audioRouteMuteRequiresExplicitRestore)) {
        NPLogger.d(
            "NERI-PlayerManager",
            "restorePlaybackAfterTransientAudioRouteLoss(): keep listener muted until explicit restore, reason=$reason, currentSong=${_currentSongFlow.value?.name}"
        )
        return
    }
    val restoreVolume = audioRouteMuteRestoreVolume ?: run {
        _audioRouteMuteSuppressedFlow.value = false
        return
    }
    audioRouteMuteRestoreVolume = null
    _audioRouteMuteSuppressedFlow.value = false
    resetPlaybackRuntimeWatchdog(reason = "audio_route_mute_transient_restored")
    if (!isPlayerInitialized()) return
    val shouldRestore = runCatching {
        player.playWhenReady || player.isPlaying
    }.getOrDefault(false) || _isPlayingFlow.value || playJob?.isActive == true
    if (!shouldRestore) {
        NPLogger.d(
            "NERI-PlayerManager",
            "restorePlaybackAfterTransientAudioRouteLoss(): skipped restore for inactive playback, reason=$reason, currentSong=${_currentSongFlow.value?.name}"
        )
        return
    }
    runPlayerActionOnMainThread {
        if (!isPlayerInitialized()) return@runPlayerActionOnMainThread
        player.volume = restoreVolume.coerceIn(0f, 1f)
        schedulePlaybackRuntimeWatchdog(reason = "audio_route_mute_transient_restored")
        NPLogger.d(
            "NERI-PlayerManager",
            "restorePlaybackAfterTransientAudioRouteLoss(): reason=$reason, restoredVolume=$restoreVolume, currentSong=${_currentSongFlow.value?.name}"
        )
    }
}

internal fun PlayerManager.pauseForAudioRouteLoss(reason: String) {
    if (shouldMuteListenTogetherListenerForAudioRouteLoss()) {
        NPLogger.d(
            "NERI-PlayerManager",
            "pauseForAudioRouteLoss(): keep Listen Together listener playing silently, reason=$reason, currentSong=${_currentSongFlow.value?.name}"
        )
        return
    }
    _playWhenReadyFlow.value = false
    _isPlayingFlow.value = false
    syncPlaybackControlPlayingState()
    pauseImpl(
        forcePersist = false,
        commandSource = PlaybackCommandSource.LOCAL,
        allowFadeOut = false,
        preserveMutedVolume = true,
        debugReason = "audio_route_loss:$reason",
        flushPlayerOutput = true,
    )
}

private fun PlayerManager.persistPausedPlaybackState(
    forcePersist: Boolean,
    positionMs: Long,
    shouldResumePlayback: Boolean,
    reason: String
) {
    if (!forcePersist) {
        scheduleStatePersist(
            positionMs = positionMs,
            shouldResumePlayback = shouldResumePlayback
        )
        return
    }
    ioScope.launch {
        try {
            runCatching { drainPlaybackStatsPersistJobBlocking(reason) }
                .onFailure { error ->
                    NPLogger.w(
                        "NERI-PlayerManager",
                        "pause persistence could not drain playback stats: reason=$reason",
                        error
                    )
                }
            persistStateNow(
                positionMs = positionMs,
                shouldResumePlayback = shouldResumePlayback,
                reason = reason
            )
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            NPLogger.w(
                "NERI-PlayerManager",
                "pause persistence failed: reason=$reason",
                error
            )
        }
    }
}

internal fun PlayerManager.preparePlayerForManagedStart(plan: PlaybackStartPlan) {
    if (!isPlayerInitialized()) return
    cancelVolumeFade()
    val effectivePlan = resolveEffectivePlaybackStartPlan(
        plan = plan,
        usbExclusivePlaybackEnabled = usbExclusivePlaybackEnabled
    )
    NPLogger.d(
        "NERI-PlayerManager",
        "preparePlayerForManagedStart: useFadeIn=${effectivePlan.useFadeIn}, fadeDurationMs=${effectivePlan.fadeDurationMs}, initialVolume=${effectivePlan.initialVolume}, currentSong=${_currentSongFlow.value?.name}"
    )
    player.playWhenReady = false
    player.volume = volumeWhileAudioRouteMuted(effectivePlan.initialVolume)
}

internal suspend fun PlayerManager.fadeOutCurrentPlaybackIfNeeded(
    enabled: Boolean,
    fadeOutDurationMs: Long = playbackCrossfadeOutDurationMs
) {
    if (!enabled || !isPlayerInitialized()) {
        return
    }

    val shouldFade = _isPlayingFlow.value
    if (!shouldFade) {
        return
    }

    val durationMs = fadeOutDurationMs.coerceAtLeast(0L)
    if (durationMs <= 0L) {
        return
    }

    cancelVolumeFade()
    val startVolume = withContext(Dispatchers.Main) { player.volume.coerceIn(0f, 1f) }
    if (startVolume <= 0f) {
        return
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "fadeOutCurrentPlaybackIfNeeded: durationMs=$durationMs, startVolume=$startVolume, currentSong=${_currentSongFlow.value?.name}"
    )

    val steps = fadeStepsFor(durationMs)
    if (steps <= 0) return
    val stepDelay = (durationMs / steps).coerceAtLeast(1L)
    repeat(steps) { step ->
        val fraction = (step + 1).toFloat() / steps
        withContext(Dispatchers.Main) {
            if (!isPlayerInitialized()) {
                return@withContext
            }
            player.volume = (startVolume * (1f - fraction)).coerceAtLeast(0f)
        }
        delay(stepDelay)
    }

    withContext(Dispatchers.Main) {
        if (isPlayerInitialized()) {
            player.volume = 0f
        }
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "fadeOutCurrentPlaybackIfNeeded completed: durationMs=$durationMs, currentSong=${_currentSongFlow.value?.name}"
    )
}

internal fun PlayerManager.startPlayerPlaybackWithFade(plan: PlaybackStartPlan) {
    cancelVolumeFade()
    StartupAudioFocusController.release("playback_start")
    val effectivePlan = resolveEffectivePlaybackStartPlan(
        plan = plan,
        usbExclusivePlaybackEnabled = usbExclusivePlaybackEnabled
    )
    NPLogger.d(
        "NERI-PlayerManager",
        "startPlayerPlaybackWithFade: useFadeIn=${effectivePlan.useFadeIn}, fadeDurationMs=${effectivePlan.fadeDurationMs}, initialVolume=${effectivePlan.initialVolume}, currentSong=${_currentSongFlow.value?.name}"
    )
    runPlayerActionOnMainThread {
        if (!isPlayerInitialized()) return@runPlayerActionOnMainThread
        if (usbExclusivePlaybackEnabled && !isUsbExclusiveNativePlaybackStable()) {
            markUsbExclusivePlaybackPreparing(true, "playback_start")
        }
        if (!prepareUsbExclusiveRouteForManualPlayback("playback_start")) {
            return@runPlayerActionOnMainThread
        }
        applyAudioFocusPolicyOnMainThread()
        player.volume = volumeWhileAudioRouteMuted(effectivePlan.initialVolume)
        player.playWhenReady = true
        player.play()
    }
    if (!effectivePlan.useFadeIn || isAudioRouteMuteSuppressed()) {
        return
    }

    val steps = fadeStepsFor(effectivePlan.fadeDurationMs)
    if (steps <= 0) return
    val stepDelay = (effectivePlan.fadeDurationMs / steps).coerceAtLeast(1L)
    volumeFadeJob = mainScope.launch {
        repeat(steps) { step ->
            delay(stepDelay)
            if (!isPlayerInitialized()) return@launch
            player.volume = volumeWhileAudioRouteMuted(
                ((step + 1).toFloat() / steps).coerceAtMost(1f)
            )
        }
        if (isPlayerInitialized()) {
            player.volume = volumeWhileAudioRouteMuted(1f)
        }
        volumeFadeJob = null
    }
}

internal fun PlayerManager.resolveCurrentPlaybackStartPlan(
    useTrackTransitionFade: Boolean = false,
    useUsbTransitionProtection: Boolean = false,
    forceStartupProtectionFade: Boolean = false
): PlaybackStartPlan {
    return resolveManagedPlaybackStartPlan(
        playbackFadeInEnabled = playbackFadeInEnabled,
        playbackFadeInDurationMs = playbackFadeInDurationMs,
        playbackCrossfadeInDurationMs = playbackCrossfadeInDurationMs,
        useTrackTransitionFade = useTrackTransitionFade,
        useUsbTransitionProtection = useUsbTransitionProtection,
        forceStartupProtectionFade = forceStartupProtectionFade
    )
}

private data class ListenTogetherTrackFinishPlan(
    val shouldAdvance: Boolean,
    val nextIndex: Int
)

private fun PlayerManager.handleListenTogetherTrackFinishedIfNeeded(): Boolean {
    if (!isListenTogetherActive()) return false
    if (currentPlaylist.isEmpty() || currentIndex !in currentPlaylist.indices) return false

    val finishPositionMs = resolvedTrackFinishPositionMs()
    val resolvedFinishPlan = resolveListenTogetherTrackFinishPlan()
    val finishPlan = if (
        resolvedFinishPlan.shouldAdvance &&
        isCurrentUserControllerInListenTogether() &&
        reshuffleCurrentQueueForRepeatAllCycle()
    ) {
        resolvedFinishPlan.copy(nextIndex = currentIndex)
    } else {
        resolvedFinishPlan
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "listen together track finished: currentIndex=$currentIndex, nextIndex=${finishPlan.nextIndex}, shouldAdvance=${finishPlan.shouldAdvance}, finishPositionMs=$finishPositionMs"
    )
    pause(commandSource = PlaybackCommandSource.REMOTE_SYNC)
    _playbackPositionMs.value = finishPositionMs
    emitPlaybackCommand(
        type = "TRACK_FINISHED",
        source = PlaybackCommandSource.LOCAL,
        currentIndex = finishPlan.nextIndex,
        positionMs = finishPositionMs,
        shouldPlay = finishPlan.shouldAdvance
    )
    return true
}

private fun PlayerManager.resolvedTrackFinishPositionMs(): Long {
    val songDurationMs = _currentSongFlow.value?.durationMs?.takeIf { it > 0L } ?: 0L
    val playerDurationMs = runCatching { player.duration.takeIf { it > 0L } ?: 0L }.getOrDefault(0L)
    val playerPositionMs = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
    return maxOf(songDurationMs, playerDurationMs, playerPositionMs)
}

private fun PlayerManager.resolveListenTogetherTrackFinishPlan(): ListenTogetherTrackFinishPlan {
    val fallbackIndex = currentIndex.coerceIn(0, currentPlaylist.lastIndex)
    return when (repeatModeSetting) {
        Player.REPEAT_MODE_ONE -> ListenTogetherTrackFinishPlan(
            shouldAdvance = true,
            nextIndex = fallbackIndex
        )

        Player.REPEAT_MODE_ALL -> ListenTogetherTrackFinishPlan(
            shouldAdvance = true,
            nextIndex = resolveListenTogetherNextIndex(allowWrap = true) ?: fallbackIndex
        )

        else -> {
            val nextIndex = resolveListenTogetherNextIndex(allowWrap = false)
            ListenTogetherTrackFinishPlan(
                shouldAdvance = nextIndex != null,
                nextIndex = nextIndex ?: fallbackIndex
            )
        }
    }
}

private fun PlayerManager.resolveListenTogetherNextIndex(allowWrap: Boolean): Int? {
    if (currentPlaylist.isEmpty() || currentIndex !in currentPlaylist.indices) return null
    if (currentIndex < currentPlaylist.lastIndex) return currentIndex + 1
    return if (allowWrap) 0 else null
}

internal fun PlayerManager.handleTrackEnded() {
    MovPlayback.finish(ended = true)
    clearPendingSeekPosition()
    val finishedSong = _currentSongFlow.value
    val finishedDurationMs = maxOf(
        finishedSong?.durationMs?.coerceAtLeast(0L) ?: 0L,
        _playbackDurationMs.value
    )
    persistLongFormPlaybackProgress(
        song = finishedSong,
        positionMs = finishedDurationMs,
        durationMs = finishedDurationMs
    )
    _playbackPositionMs.value = 0L
    val isLastInPlaylist = currentIndex >= currentPlaylist.lastIndex
    NPLogger.d(
        "NERI-PlayerManager",
        "handleTrackEnded: currentIndex=$currentIndex, queueSize=${currentPlaylist.size}, repeatMode=$repeatModeSetting, shuffle=${player.shuffleModeEnabled}, isLastInPlaylist=$isLastInPlaylist"
    )

    if (handleListenTogetherTrackFinishedIfNeeded()) {
        return
    }

    if (sleepTimerManager.shouldStopOnTrackEnd(isLastInPlaylist)) {
        pause()
        sleepTimerManager.cancel()
        return
    }

    when (repeatModeSetting) {
        Player.REPEAT_MODE_ONE -> {
            markAutoTrackAdvance()
            playAtIndex(
                index = currentIndex,
                commandSource = activePlaybackCommandSource,
                allowRememberedLongFormPosition = false,
                allowWholeVideoAutoExpand = false
            )
        }
        Player.REPEAT_MODE_ALL -> {
            markAutoTrackAdvance()
            nextImpl(
                force = true,
                commandSource = activePlaybackCommandSource,
                bypassLoudVolumeWarning = true
            )
        }
        else -> {
            if (currentIndex < currentPlaylist.lastIndex) {
                markAutoTrackAdvance()
                nextImpl(
                    force = false,
                    commandSource = activePlaybackCommandSource,
                    bypassLoudVolumeWarning = true
                )
            } else {
                stopPlaybackPreservingQueue()
            }
        }
    }
}

private val offlineResumeLock = Any()
@Volatile
private var pendingOfflineResumeSongKey: String? = null
private var offlineResumeCallback: ConnectivityManager.NetworkCallback? = null

internal fun PlayerManager.isDeviceLikelyOnline(): Boolean {
    if (!isApplicationInitialized()) return true
    return runCatching {
        val cm = application.getSystemService(ConnectivityManager::class.java) ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
}

internal fun PlayerManager.clearPendingOfflineResume() {
    val callbackToUnregister = synchronized(offlineResumeLock) {
        pendingOfflineResumeSongKey = null
        val cb = offlineResumeCallback
        offlineResumeCallback = null
        cb
    }
    if (callbackToUnregister != null && isApplicationInitialized()) {
        runCatching {
            application.getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(callbackToUnregister)
        }
    }
}

private fun PlayerManager.scheduleOfflineResumeOnReconnect(songKey: String) {
    if (!isApplicationInitialized()) return
    val cm = runCatching { application.getSystemService(ConnectivityManager::class.java) }.getOrNull()
        ?: return
    clearPendingOfflineResume()
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val expectedKey = synchronized(offlineResumeLock) { pendingOfflineResumeSongKey }
                ?: return
            clearPendingOfflineResume()
            mainScope.launch {
                if (!initialized || !isPlayerInitialized()) return@launch
                val current = _currentSongFlow.value ?: return@launch
                if (current.stableKey() == expectedKey && !_isPlayingFlow.value) {
                    NPLogger.d("NERI-PlayerManager", "network restored; resuming paused track: ${current.name}")
                    play(PlaybackCommandSource.LOCAL_SAFETY)
                }
            }
        }
    }
    synchronized(offlineResumeLock) {
        pendingOfflineResumeSongKey = songKey
        offlineResumeCallback = callback
    }
    runCatching {
        cm.registerDefaultNetworkCallback(callback)
    }.onFailure {
        clearPendingOfflineResume()
    }
}

internal fun PlayerManager.advanceAfterPlaybackFailure(
    source: String,
    commandSource: PlaybackCommandSource = activePlaybackCommandSource
) {
    val failingSong = _currentSongFlow.value
    if (failingSong != null && !isLocalSong(failingSong) && !isDeviceLikelyOnline()) {
        NPLogger.w(
            "NERI-PlayerManager",
            "advanceAfterPlaybackFailure paused in place because device is offline: source=$source, song=${failingSong.name}"
        )
        persistCurrentLongFormPlaybackProgress()
        stopPlaybackPreservingQueue(clearMediaUrl = false)
        scheduleOfflineResumeOnReconnect(failingSong.stableKey())
        return
    }

    clearPendingSeekPosition()
    persistCurrentLongFormPlaybackProgress()
    _playbackPositionMs.value = 0L

    val action = resolvePlaybackFailureAdvanceAction(
        currentIndex = currentIndex,
        playlistSize = currentPlaylist.size,
        repeatMode = repeatModeSetting
    )
    NPLogger.d(
        "NERI-PlayerManager",
        "advanceAfterPlaybackFailure: source=$source, action=$action, currentIndex=$currentIndex, queueSize=${currentPlaylist.size}, repeatMode=$repeatModeSetting, shuffle=${player.shuffleModeEnabled}"
    )

    when (action) {
        PlaybackFailureAdvanceAction.NEXT -> {
            markAutoTrackAdvance()
            nextImpl(
                force = false,
                commandSource = commandSource,
                bypassLoudVolumeWarning = true
            )
        }
        PlaybackFailureAdvanceAction.WRAP -> {
            markAutoTrackAdvance()
            nextImpl(
                force = true,
                commandSource = commandSource,
                bypassLoudVolumeWarning = true
            )
        }
        PlaybackFailureAdvanceAction.STOP -> {
            stopPlaybackPreservingQueue(clearMediaUrl = true)
        }
    }
}

internal fun PlayerManager.playPlaylistImpl(
    songs: List<SongItem>,
    startIndex: Int,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    bypassLoudVolumeWarning: Boolean = false,
    localPlaylistId: Long? = null,
    sourceRoute: String? = null,
    restore: PlayerManager.QueueSnapshot? = null
) {
    ensureInitialized()
    check(initialized) { "Call PlayerManager.initialize(application) first." }
    if (songs.isEmpty()) {
        NPLogger.w("NERI-Player", "playPlaylist called with EMPTY list")
        return
    }
    val targetSong = songs.getOrNull(startIndex.coerceIn(0, songs.lastIndex)) ?: songs.first()
    if (shouldBlockLocalRoomControl(commandSource) ||
        shouldBlockLocalSongSwitch(targetSong, commandSource)
    ) {
        return
    }
    if (requestUsbExclusiveLoudPlaybackConfirmation(
            commandSource = commandSource,
            bypassWarning = bypassLoudVolumeWarning,
            continuePlayback = {
                playPlaylistImpl(
                    songs = songs,
                    startIndex = startIndex,
                    commandSource = commandSource,
                    bypassLoudVolumeWarning = true,
                    localPlaylistId = localPlaylistId,
                    sourceRoute = sourceRoute, restore = restore
                )
            }
        )
    ) {
        return
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "playPlaylist: size=${songs.size}, requestedStart=$startIndex, resolvedStart=${startIndex.coerceIn(0, songs.lastIndex)}, source=$commandSource, target=${targetSong.name}, stack=[${debugStackHint()}]"
    )
    suppressAutoResumeForCurrentSession = false
    consecutivePlayFailures = 0
    if (restore != null && (previousQueue.value !== restore || isListenTogetherActive())) return
    val local = commandSource == PlaybackCommandSource.LOCAL && !isListenTogetherActive()
    previousQueue.value = if (local && restore == null && currentIndex in currentPlaylist.indices &&
        (currentPlaylist != songs || queueSourceRoute.value != sourceRoute)
    ) PlayerManager.QueueSnapshot(
        currentPlaylist, currentIndex, _playbackPositionMs.value, queueSourceRoute.value,
        localPlaylistPlaybackSource, player.shuffleModeEnabled, shuffleRestorePlaylistReference,
        shuffleRestoreCurrentIndex, repeatModeSetting, queueSourceTracks
    ) else null
    notifiedSnapshot = null
    queueSourceRoute.value = restore?.route ?: sourceRoute
    localPlaylistPlaybackSource = restore?.localSource ?: localPlaylistId?.let { playlistId ->
        LocalPlaylistPlaybackSource(
            playlistId = playlistId,
            songKeys = songs.mapTo(LinkedHashSet(songs.size)) { song -> song.stableKey() }
        )
    }
    currentPlaylist = songs.toList()
    queueSourceTracks = restore?.sourceTracks ?: currentPlaylist
    _currentQueueFlow.value = currentPlaylist
    currentIndex = startIndex.coerceIn(0, songs.lastIndex)

    if (restore != null) {
        player.shuffleModeEnabled = restore.shuffle
        _shuffleModeFlow.value = restore.shuffle
        shuffleRestorePlaylistReference = restore.shuffleOrder
        shuffleRestoreCurrentIndex = restore.shuffleIndex
        repeatModeSetting = restore.repeat
        _repeatModeFlow.value = restore.repeat
        syncExoRepeatMode()
    } else if (player.shuffleModeEnabled && commandSource != PlaybackCommandSource.REMOTE_SYNC) {
        rememberShuffleRestoreQueueSnapshot()
        shuffleCurrentQueueForSequentialPlayback()
    } else {
        clearShuffleRestoreQueueSnapshot()
    }

    playAtIndex(
        currentIndex, resumePositionMs = restore?.position ?: 0L, commandSource = commandSource,
        allowRememberedLongFormPosition = restore == null && commandSource == PlaybackCommandSource.LOCAL,
        allowWholeVideoAutoExpand = restore == null
    )
    emitPlaybackCommand(
        type = "PLAY_PLAYLIST",
        source = commandSource,
        queue = currentPlaylist.toList(),
        currentIndex = currentIndex,
        positionMs = _playbackPositionMs.value
    )
    scheduleStatePersist()
}

private fun PlayerManager.rememberShuffleRestoreQueueSnapshot() {
    if (currentPlaylist.isEmpty()) {
        clearShuffleRestoreQueueSnapshot()
        return
    }
    shuffleRestorePlaylistReference = currentPlaylist.toList()
    shuffleRestoreCurrentIndex = currentIndex.coerceIn(currentPlaylist.indices)
}

private fun PlayerManager.clearShuffleRestoreQueueSnapshot() {
    shuffleRestorePlaylistReference = null
    shuffleRestoreCurrentIndex = -1
}

private fun PlayerManager.restoreShuffleRestoreQueueSnapshot(): Boolean {
    val currentSong = _currentSongFlow.value
    val restoreOrder = resolvePlayerQueueRestoreOrder(
        restorePlaylist = shuffleRestorePlaylistReference,
        currentSong = currentSong,
        fallbackIndex = shuffleRestoreCurrentIndex
    ) ?: run {
        clearShuffleRestoreQueueSnapshot()
        return false
    }

    val restoredPlaylist = restoreOrder.playlist.toMutableList()
    if (currentSong != null && restoreOrder.currentIndex in restoredPlaylist.indices) {
        restoredPlaylist[restoreOrder.currentIndex] = currentSong
    }
    currentPlaylist = restoredPlaylist
    currentIndex = restoreOrder.currentIndex
    _currentQueueFlow.value = currentPlaylist
    setCurrentSongForPlayback(currentPlaylist.getOrNull(currentIndex))
    bumpCurrentQueueDisplayRevision()
    clearShuffleRestoreQueueSnapshot()
    return true
}

internal fun PlayerManager.shuffleCurrentQueueForSequentialPlayback(): Boolean {
    val order = resolvePlayerSequentialShuffleOrder(
        queueSize = currentPlaylist.size,
        currentIndex = currentIndex
    )
    if (order.queueIndices.isEmpty()) {
        currentIndex = -1
        return false
    }

    val shuffledPlaylist = order.queueIndices.map { index -> currentPlaylist[index] }
    val changed = shuffledPlaylist != currentPlaylist || currentIndex != order.currentIndex
    currentPlaylist = shuffledPlaylist
    currentIndex = order.currentIndex
    if (changed) {
        _currentQueueFlow.value = currentPlaylist
        setCurrentSongForPlayback(currentPlaylist.getOrNull(currentIndex))
        bumpCurrentQueueDisplayRevision()
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "shuffleCurrentQueueForSequentialPlayback: queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, changed=$changed"
    )
    return changed
}

private fun PlayerManager.reshuffleCurrentQueueForRepeatAllCycle(): Boolean {
    if (
        !player.shuffleModeEnabled ||
        repeatModeSetting != Player.REPEAT_MODE_ALL ||
        currentPlaylist.size <= 1 ||
        currentIndex != currentPlaylist.lastIndex ||
        (isListenTogetherActive() && !isCurrentUserControllerInListenTogether())
    ) {
        return false
    }
    val order = resolvePlayerRepeatAllShuffleOrder(
        queueSize = currentPlaylist.size,
        completedIndex = currentIndex
    )
    currentPlaylist = order.queueIndices.map { index -> currentPlaylist[index] }
    currentIndex = order.currentIndex
    _currentQueueFlow.value = currentPlaylist
    bumpCurrentQueueDisplayRevision()
    NPLogger.d(
        "NERI-PlayerManager",
        "reshuffleCurrentQueueForRepeatAllCycle: queueSize=${currentPlaylist.size}, currentIndex=$currentIndex"
    )
    return true
}

internal fun PlayerManager.playAtIndex(
    index: Int,
    resumePositionMs: Long = 0L,
    useTrackTransitionFade: Boolean = false,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    forceStartupProtectionFade: Boolean = false,
    startPlanOverride: PlaybackStartPlan? = null,
    allowRememberedLongFormPosition: Boolean =
        commandSource == PlaybackCommandSource.LOCAL,
    expandParts: Boolean = false,
    allowWholeVideoAutoExpand: Boolean = true
) {
    if (currentPlaylist.isEmpty() || index !in currentPlaylist.indices) {
        NPLogger.w("NERI-Player", "playAtIndex called with invalid index: $index")
        return
    }

    if (consecutivePlayFailures >= MAX_CONSECUTIVE_FAILURES) {
        NPLogger.e(
            "NERI-PlayerManager",
            "Too many consecutive playback failures: $consecutivePlayFailures"
        )
        mainScope.launch {
            AppFeedback.showToast(
                context = application,
                message = getLocalizedString(R.string.toast_playback_stopped)
            )
        }
        stopPlaybackPreservingQueue(clearMediaUrl = true)
        return
    }

    val song = currentPlaylist[index]
    clearCallInterruptedPlaybackState("play_at_index", clearOutputResetPending = true)
    val perfIntentElapsedMs = MovPerfDiagnostics.captureElapsedMsIfEnabled()
    var keepTransitionWakeLockUntilPlaybackProgress = false
    val resolvedResumePositionMs = resolveRememberedLongFormPlaybackStartPosition(
        song = song,
        requestedPositionMs = resumePositionMs,
        allowRememberedPosition = allowRememberedLongFormPosition
    )
    val useUsbTransitionProtection = usbExclusivePlaybackEnabled &&
        (player.isPlaying || player.playWhenReady)
    NPLogger.d(
        "NERI-PlayerManager",
            "playAtIndex: index=$index, song=${song.name}, resumePositionMs=$resolvedResumePositionMs, " +
            "transitionFade=$useTrackTransitionFade, usbTransitionProtection=" +
            "$useUsbTransitionProtection, source=$commandSource, " +
            "forceStartupProtectionFade=$forceStartupProtectionFade, " +
            "nextToken=${playbackRequestToken + 1}, stack=[${debugStackHint()}]"
    )
    replacePlaybackDemandCacheKey(
        cacheKey = song
            .takeUnless { isLocalSong(it) || isDirectStreamUrl(it.streamUrl) }
            ?.let(::computeCacheKey),
        reason = "play_at_index_request"
    )
    kickoffYouTubePlaybackIntentWarmup(song, source = "play_at_index")
    cancelPendingPauseRequest()
    val previousSong = _currentSongFlow.value
    val retainCurrentAudioInfo = commandSource == PlaybackCommandSource.REMOTE_SYNC &&
        previousSong?.sameIdentityAs(song) == true
    setCurrentSongForPlayback(song, syncLyricon = false)
    _currentMediaUrl.value = null
    if (!retainCurrentAudioInfo) {
        _currentPlaybackAudioInfo.value = null
    }
    currentMediaUrlResolvedAtMs = 0L
    updateResumePlaybackRequested(true)
    clearUsbExclusiveInterruptedPlaybackIntent("play_at_index")
    restoredShouldResumePlayback = false
    restoredResumePositionMs = 0L
    scheduleStatePersist(
        positionMs = resolvedResumePositionMs,
        shouldResumePlayback = true
    )
    bumpCurrentQueueDisplayRevision()

    playJob?.cancel()
    cancelYouTubePrefetchForPlaybackDemand(song, reason = "play_at_index")
    cancelGenericUrlPrefetchUnlessReusableForSong(song, reason = "play_at_index")
    playbackRequestToken += 1
    val requestToken = playbackRequestToken
    val perfSource = when {
        isLocalSong(song) -> "local"
        isBiliTrack(song) -> "bili"
        isYouTubeMusicTrack(song) -> "ytm"
        else -> "netease_or_other"
    }
    MovPerfDiagnostics.onPlaybackIntent(
        requestToken = requestToken,
        source = perfSource,
        resumePositionMs = resolvedResumePositionMs,
        commandSource = commandSource.name,
        intentElapsedMs = perfIntentElapsedMs
    )
    biliQueueExpansionJob?.cancel()
    biliQueueExpansionJob = if (shouldExpandBiliPartsOnPlayback(
            song = song,
            expandParts = expandParts,
            classicalEnabled = ClassicalLowPower.enabled,
            isLocalCommand = commandSource == PlaybackCommandSource.LOCAL,
            isListenTogetherActive = isListenTogetherActive(),
            previousQueueSong = currentPlaylist.getOrNull(index - 1),
            allowWholeVideoAutoExpand = allowWholeVideoAutoExpand
        )
    ) {
        val originalQueue = currentPlaylist
        ioScope.launch {
            expandBiliVideoPartsAfterCurrent(song.stableKey(), biliClient, expectedQueue = originalQueue)
        }
    } else null
    BiliVideoSkipPlaybackController.onPlaybackRequestStarted(song, requestToken)
    if (isBiliTrack(song) && !isListenTogetherActive()) {
        BiliVideoSkipPlaybackController.prepareActiveBiliTrackTarget(
            song = song,
            requestToken = requestToken,
            scope = ioScope
        )
    }
    PlaybackTransitionWakeLock.acquire(
        context = application,
        requestToken = requestToken,
        reason = "play_at_index"
    )
    maybeHydrateSongForPlayback(index, song, requestToken)
    cancelUrlRefreshIfNotReusableForPendingLoad(
        song = song,
        resumePositionMs = resolvedResumePositionMs,
        requestGeneration = requestToken,
        commandSource = commandSource
    )
    clearPendingSeekPosition()
    enterPendingMediaLoad(resolvedResumePositionMs)
    playJob = ioScope.launch {
        try {
        val localResult = resolveSongUrl(
            song = song,
            playbackRequestTokenOverride = requestToken,
            shouldApplyCacheMutation = {
                shouldApplyResolvedMedia(requestToken, playbackRequestToken) && isActive
            }
        )
        val result = mergeListenTogetherFallbackResult(
            localResult = localResult,
            listenTogetherFallback = listenTogetherFallbackResult(song),
            preferredQualityKey = listenTogetherPreferredQualityKey(song)
        )
        if (!shouldApplyResolvedMedia(requestToken, playbackRequestToken) || !isActive) {
            NPLogger.d(
                "NERI-PlayerManager",
                "播放请求已过期，跳过本次 URL 解析结果: song=${song.name}, requestToken=$requestToken, currentToken=$playbackRequestToken, active=$isActive"
            )
            return@launch
        }

        when (result) {
            is SongUrlResult.Success -> {
                MovPerfDiagnostics.onUrlResolved(
                    requestToken = requestToken,
                    source = perfSource,
                    resolutionPath = if (isLocalSong(song)) "local" else "network"
                )
                if (!shouldApplyResolvedMedia(requestToken, playbackRequestToken) || !isActive) {
                    NPLogger.d(
                        "NERI-PlayerManager",
                        "播放请求已过期，跳过媒体项装载: song=${song.name}, requestToken=$requestToken, currentToken=$playbackRequestToken, active=$isActive"
                    )
                    return@launch
                }

                fadeOutCurrentPlaybackIfNeeded(
                    enabled = useTrackTransitionFade || useUsbTransitionProtection,
                    fadeOutDurationMs = if (useUsbTransitionProtection) {
                        USB_TRACK_TRANSITION_PROTECTION_FADE_DURATION_MS
                    } else {
                        playbackCrossfadeOutDurationMs
                    }
                )
                if (!shouldApplyResolvedMedia(requestToken, playbackRequestToken) || !isActive) {
                    return@launch
                }

                var appliedResolvedMedia = false
                var switchedToAuthoritativeStreamWait = false
                var mountedMediaUrl: String? = null
                var mountedAudioInfo: moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo? = null
                val preResolvedCacheKey = result.cacheKeyOverride ?: computeCacheKey(song)
                val preSelectedCandidate = result.playbackCandidates().firstOrNull()
                val preSelectedAudioInfo = resolvePlaybackAudioInfoForListenTogetherStreamCandidate(
                    candidate = preSelectedCandidate,
                    resolvedAudioInfo = result.audioInfo,
                    existingAudioInfo = _currentPlaybackAudioInfo.value
                )
                val preSelectedExpectedContentLength =
                    preSelectedCandidate?.expectedContentLength ?: result.expectedContentLength
                val preSelectedRepresentationIdentity =
                    preSelectedCandidate?.representationIdentity ?: result.representationIdentity
                val shouldAwaitListenTogetherFallbackBeforeMount =
                    shouldAwaitListenTogetherSharedStreamFallback(
                        song = song,
                        localResolutionRequiresSharedStream = result.isPreviewClip
                    )
                // 在 IO 线程预先同步缓存描述符，避免进入 Dispatchers.Main 后再次 IO->Main 往返被 UI 帧阻塞 20-45ms
                val cacheSynchronization = if (shouldAwaitListenTogetherFallbackBeforeMount) {
                    moe.ouom.neriplayer.core.player.url.CachedPlaybackDescriptorSynchronizationResult.SKIPPED
                } else {
                    synchronizeCachedPlaybackDescriptor(
                        cacheKey = preResolvedCacheKey,
                        audioInfo = preSelectedAudioInfo,
                        expectedContentLength = preSelectedExpectedContentLength,
                        representationIdentity = preSelectedRepresentationIdentity,
                        shouldApplyMutation = {
                            shouldApplyResolvedMediaSideEffects(
                                requestGeneration = requestToken,
                                currentRequestGeneration = playbackRequestToken,
                                requestActive = isActive
                            )
                        }
                    )
                }
                if (!shouldApplyResolvedMedia(requestToken, playbackRequestToken) || !isActive) {
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    MovPerfDiagnostics.onMainThreadMountEntered(requestToken)
                    if (!shouldApplyResolvedMediaSideEffects(
                            requestGeneration = requestToken,
                            currentRequestGeneration = playbackRequestToken,
                            requestActive = true
                        )
                    ) {
                        return@withContext
                    }
                    if (
                        shouldAwaitListenTogetherSharedStreamFallback(
                            song = song,
                            localResolutionRequiresSharedStream = result.isPreviewClip
                        )
                    ) {
                        switchedToAuthoritativeStreamWait = true
                        stopCurrentPlaybackForListenTogetherAwaitingStream()
                        return@withContext
                    }
                    consecutivePlayFailures = 0
                    result.noticeMessage?.let { message ->
                        if (shouldShowListenTogetherPreviewClipNotice(
                                isPreviewClip = result.isPreviewClip,
                                listenerAudioLinkSharingActive =
                                    isListenTogetherAudioLinkFallbackEnabled(),
                                controllerLinkConfirmedUnavailable =
                                    isListenTogetherAuthoritativeStreamConfirmedUnavailable(song)
                            )
                        ) {
                            postPlayerEvent(PlayerEvent.ShowError(message))
                        }
                    }
                    maybeUpdateSongDuration(song, result.durationMs ?: 0L)
                    val cacheKey = preResolvedCacheKey
                    replacePlaybackDemandCacheKey(
                        cacheKey = cacheKey.takeUnless {
                            isLocalSong(song) || isDirectStreamUrl(song.streamUrl)
                        },
                        reason = "play_at_index_resolved"
                    )
                    configureActivePlaybackCandidates(
                        result,
                        resolvedResumePositionMs,
                        commandSource
                    )
                    val selectedCandidate = currentPlaybackCandidate()
                    val selectedUrl = selectedCandidate?.url ?: result.url
                    val selectedAudioInfo = resolvePlaybackAudioInfoForListenTogetherStreamCandidate(
                        candidate = selectedCandidate,
                        resolvedAudioInfo = result.audioInfo,
                        existingAudioInfo = _currentPlaybackAudioInfo.value
                    )
                    val selectedMimeType = selectedCandidate?.mimeType ?: result.mimeType
                    NPLogger.d(
                        "NERI-PlayerManager",
                        "Using custom cache key: $cacheKey for song: ${song.name}"
                    )
                    val mediaItem = buildMediaItem(
                        _currentSongFlow.value ?: song,
                        selectedUrl,
                        cacheKey,
                        selectedMimeType,
                        allowCustomCacheKey = cacheSynchronization.allowsCustomCacheKey()
                    )
                    _currentMediaUrl.value = selectedUrl
                    val existingAudioInfoForSameSong = _currentPlaybackAudioInfo.value
                        ?.takeIf { _currentSongFlow.value?.sameIdentityAs(song) == true }
                    val effectiveAudioInfo = mergeSelectedPlaybackAudioInfo(
                        selectedAudioInfo = selectedAudioInfo,
                        existingAudioInfo = existingAudioInfoForSameSong
                    )
                    _currentPlaybackAudioInfo.value = effectiveAudioInfo
                    mountedMediaUrl = selectedUrl
                    mountedAudioInfo = effectiveAudioInfo
                    updateAudioOffloadPreferences("resolved_stream_source")
                    currentMediaUrlResolvedAtMs = SystemClock.elapsedRealtime()
                    scheduleStatePersist(
                        positionMs = resolvedResumePositionMs,
                        shouldResumePlayback = true
                    )
                    val startPlan = startPlanOverride ?: resolveCurrentPlaybackStartPlan(
                        useTrackTransitionFade = useTrackTransitionFade,
                        useUsbTransitionProtection = useUsbTransitionProtection,
                        forceStartupProtectionFade = forceStartupProtectionFade &&
                            resolvedResumePositionMs > 0L
                    )
                    preparePlayerForManagedStart(startPlan)
                    resetTrackEndDeduplicationState()
                    applyWakeModeForPlaybackUrl(selectedUrl)
                    player.setMediaItem(mediaItem)
                    loadedMediaRequestToken = requestToken
                    pendingMediaLoadActive = false
                    syncExoRepeatMode()
                    val startPositionMs = pendingSeekPositionOrNull()
                        ?: resolvedResumePositionMs
                    if (startPositionMs > 0L) {
                        player.seekTo(startPositionMs)
                        _playbackPositionMs.value = startPositionMs
                    }
                    resetPlaybackProgressAdvanceBaseline(startPositionMs)
                    clearPendingSeekPosition()
                    MovPerfDiagnostics.onMediaPrepared(requestToken)
                    player.prepare()
                    if (resumePlaybackRequested) {
                        startPlayerPlaybackWithFade(startPlan)
                        startProgressUpdates()
                        schedulePlaybackStartupWatchdog(reason = "media_resolved")
                        keepTransitionWakeLockUntilPlaybackProgress = true
                    } else {
                        player.playWhenReady = false
                        player.pause()
                    }
                    appliedResolvedMedia = true
                }
                if (switchedToAuthoritativeStreamWait) {
                    scheduleStatePersist(
                        positionMs = resolvedResumePositionMs,
                        shouldResumePlayback = true
                    )
                    return@launch
                }
                if (!appliedResolvedMedia) {
                    return@launch
                }
                mountedMediaUrl?.let { mediaUrl ->
                    scheduleLocalAudioInfoHydrationIfNeeded(
                        requestToken = requestToken,
                        song = song,
                        mediaUrl = mediaUrl,
                        mountedAudioInfo = mountedAudioInfo
                    )
                }
                maybeWarmNextYouTubeMusicAfterCurrentResolved()
            }
            SongUrlResult.WaitingForAuthoritativeStream -> {
                withContext(Dispatchers.Main) {
                    stopCurrentPlaybackForListenTogetherAwaitingStream()
                }
                NPLogger.d(
                    "NERI-PlayerManager",
                    "Waiting for authoritative listen-together stream: song=${song.name}, stableKey=${song.listenTogetherStableKeyOrNull()}"
                )
                scheduleStatePersist(
                    positionMs = resolvedResumePositionMs,
                    shouldResumePlayback = true
                )
            }
            is SongUrlResult.RequiresLogin -> {
                if (
                    shouldAwaitListenTogetherSharedStreamFallback(
                        song = song,
                        localResolutionRequiresSharedStream = true
                    )
                ) {
                    withContext(Dispatchers.Main) {
                        stopCurrentPlaybackForListenTogetherAwaitingStream()
                    }
                    scheduleStatePersist(
                        positionMs = resolvedResumePositionMs,
                        shouldResumePlayback = true
                    )
                    return@launch
                }
                clearPlaybackDemandCacheKey(reason = "play_at_index_requires_login")
                NPLogger.w(
                    "NERI-PlayerManager",
                    "Requires login to play: id=${song.id}, source=${song.album}"
                )
                postPlayerEvent(
                    PlayerEvent.ShowLoginPrompt(
                        getLocalizedString(R.string.player_playback_login_required)
                    )
                )
                withContext(Dispatchers.Main) {
                    nextImpl(
                        commandSource = commandSource,
                        bypassLoudVolumeWarning = true
                    )
                }
            }
            is SongUrlResult.Failure -> {
                if (
                    shouldAwaitListenTogetherSharedStreamFallback(
                        song = song,
                        localResolutionRequiresSharedStream = true
                    )
                ) {
                    withContext(Dispatchers.Main) {
                        stopCurrentPlaybackForListenTogetherAwaitingStream()
                    }
                    scheduleStatePersist(
                        positionMs = resolvedResumePositionMs,
                        shouldResumePlayback = true
                    )
                    return@launch
                }
                clearPlaybackDemandCacheKey(reason = "play_at_index_failure")
                NPLogger.e(
                    "NERI-PlayerManager",
                    "获取播放地址失败，跳过当前歌曲: id=${song.id}, source=${song.album}"
                )
                consecutivePlayFailures++
                withContext(Dispatchers.Main) {
                    advanceAfterPlaybackFailure(
                        source = "resolve_song_url_failure",
                        commandSource = commandSource
                    )
                }
            }
        }
        } finally {
            if (
                !keepTransitionWakeLockUntilPlaybackProgress ||
                requestToken != playbackRequestToken ||
                !resumePlaybackRequested
            ) {
                PlaybackTransitionWakeLock.release(requestToken, "play_request_finished")
            } else {
                NPLogger.d(
                    "NERI-PlaybackWakeLock",
                    "keep transition wake lock until position advances: token=$requestToken"
                )
            }
        }
    }
}

private const val HYDRATED_LOCAL_SONG_SESSION_CACHE_MAX = 256
private val hydratedLocalSongKeysLock = Any()
private val hydratedLocalSongKeys = object : LinkedHashMap<String, Boolean>(
    HYDRATED_LOCAL_SONG_SESSION_CACHE_MAX,
    0.75f,
    true
) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, Boolean>?
    ): Boolean = size > HYDRATED_LOCAL_SONG_SESSION_CACHE_MAX
}

private fun PlayerManager.maybeHydrateSongForPlayback(
    index: Int,
    song: SongItem,
    requestToken: Long
) {
    if (!isLocalSong(song)) {
        if (song.coverUrl.isNullOrBlank() && song.customCoverUrl.isNullOrBlank()) {
            maybeHydrateRemoteCoverForPlayback(song, requestToken)
        }
        return
    }
    val hydrationCacheKey = "${song.stableKey()}|${song.localFilePath.orEmpty()}|${song.mediaUri.orEmpty()}"
    val alreadyHydrated = synchronized(hydratedLocalSongKeysLock) {
        hydratedLocalSongKeys[hydrationCacheKey] == true
    }
    if (alreadyHydrated) {
        return
    }

    ioScope.launch {
        // 延后至首帧起播完成后再执行完整 TagLib/MediaExtractor 补全，避免与 ExoPlayer.prepare() 和切歌首帧抢 IO/CPU
        delay(400L)
        if (requestToken != playbackRequestToken) {
            return@launch
        }
        val hydratedSong = LocalAudioImportManager.hydrateLocalSongMetadata(application, song)
        synchronized(hydratedLocalSongKeysLock) {
            hydratedLocalSongKeys[hydrationCacheKey] = true
        }
        if (hydratedSong == song) {
            return@launch
        }

        var applied = false
        withContext(Dispatchers.Main) {
            if (requestToken != playbackRequestToken) {
                return@withContext
            }
            if (index !in currentPlaylist.indices || !currentPlaylist[index].sameIdentityAs(song)) {
                return@withContext
            }

            val updatedPlaylist = currentPlaylist.toMutableList()
            updatedPlaylist[index] = hydratedSong
            currentPlaylist = updatedPlaylist
            _currentQueueFlow.value = updatedPlaylist
            if (_currentSongFlow.value?.sameIdentityAs(song) == true) {
                setCurrentSongForPlayback(hydratedSong, syncLyricon = false)
            }
            applied = true
        }

        if (!applied) {
            return@launch
        }

        runLocalPlaylistMutationSafely("hydratePlaybackSongMetadata") {
            withContext(Dispatchers.IO) {
                localRepo.updateSongMetadata(song, hydratedSong)
            }
        }
        scheduleStatePersist()
    }
}

private fun PlayerManager.maybeHydrateRemoteCoverForPlayback(
    song: SongItem,
    requestToken: Long
) {
    if (isYouTubeMusicTrack(song)) {
        val videoId = extractYouTubeMusicVideoId(song.mediaUri)
            ?: song.audioId?.takeIf { it.isNotBlank() }
        if (!videoId.isNullOrBlank()) {
            val thumbnailUrl = youtubeMusicThumbnailUrl(videoId)
            hydrateSongMetadata(
                originalSong = song,
                updatedSong = song.copy(
                    coverUrl = thumbnailUrl,
                    originalCoverUrl = song.originalCoverUrl ?: thumbnailUrl
                )
            )
        }
        return
    }

    val cacheKey = "remote_cover|${song.stableKey()}"
    val alreadyHydrated = synchronized(hydratedLocalSongKeysLock) {
        hydratedLocalSongKeys[cacheKey] == true
    }
    if (alreadyHydrated) return

    ioScope.launch {
        delay(250L)
        if (requestToken != playbackRequestToken) return@launch
        val resolvedCover = runCatching {
            when {
                isBiliTrack(song) -> {
                    val bvid = song.biliBvidOrNull()
                    val avid = song.audioId?.toLongOrNull()?.takeIf { it > 0L }
                        ?: song.id.takeIf { it > 0L }
                    val raw = when {
                        !bvid.isNullOrBlank() -> AppContainer.biliClient.getVideoBasicInfoByBvid(bvid).coverUrl
                        avid != null -> AppContainer.biliClient.getVideoBasicInfoByAvid(avid).coverUrl
                        else -> null
                    }
                    sanitizeHandoffCoverUrl(raw)
                }
                !song.channelId.equals("qq", ignoreCase = true) && song.id > 0L -> {
                    val raw = AppContainer.neteaseClient.getSongDetailCancellable(listOf(song.id))
                    val pic = JSONObject(raw)
                        .optJSONArray("songs")
                        ?.optJSONObject(0)
                        ?.optJSONObject("al")
                        ?.optString("picUrl")
                    sanitizeHandoffCoverUrl(pic?.replaceFirst("http://", "https://"))
                }
                else -> null
            }
        }.getOrNull() ?: return@launch

        synchronized(hydratedLocalSongKeysLock) {
            hydratedLocalSongKeys[cacheKey] = true
        }
        if (requestToken != playbackRequestToken) return@launch
        hydrateSongMetadata(
            originalSong = song,
            updatedSong = song.copy(
                coverUrl = resolvedCover,
                originalCoverUrl = song.originalCoverUrl ?: resolvedCover
            )
        )
    }
}

internal fun PlayerManager.enterPendingMediaLoad(requestedPositionMs: Long) {
    val action = resolvePendingMediaLoadEntryAction(requestedPositionMs)
    cancelPlaybackStartupWatchdog(reason = "pending_media_load")
    resetPlaybackRuntimeWatchdog(reason = "pending_media_load")
    clearActivePlaybackCandidates()
    pendingMediaLoadActive = true
    pendingMediaLoadPositionMs = action.positionMs
    if (action.stopProgressUpdates) stopProgressUpdates()
    cancelVolumeFade(resetToFull = true)
    if (action.stopPlayer) runCatching { player.stop() }
    if (action.clearMediaItems) runCatching { player.clearMediaItems() }
    _isPlayingFlow.value = action.isPlaying
    _playWhenReadyFlow.value = action.playWhenReady
    _playerPlaybackStateFlow.value = action.playbackState
    _playbackPositionMs.value = action.positionMs
}

private fun PlayerManager.maybeWarmNextYouTubeMusicAfterCurrentResolved() {
    val currentSong = _currentSongFlow.value ?: return
    if (!isYouTubeMusicTrack(currentSong) || currentMediaUrlResolvedAtMs <= 0) {
        return
    }
    val nextStartIndex = currentIndex + 1
    if (nextStartIndex !in currentPlaylist.indices) {
        return
    }
    prefetchYouTubeQueueWindow(
        playlist = currentPlaylist,
        startIndex = nextStartIndex,
        source = "after_current_resolved"
    )
}

internal fun PlayerManager.playBiliVideoPartsImpl(
    videoInfo: BiliClient.VideoBasicInfo,
    startIndex: Int,
    coverUrl: String
) {
    ensureInitialized()
    check(initialized) { "Call PlayerManager.initialize(application) first." }
    val songs = videoInfo.pages.map { page -> buildBiliPartSong(page, videoInfo, coverUrl) }
    NPLogger.d(
        "NERI-PlayerManager",
        "playBiliVideoParts: bvid=${videoInfo.bvid}, pages=${songs.size}, requestedStart=$startIndex, title=${videoInfo.title}"
    )
    playPlaylist(songs, startIndex)
}

internal fun PlayerManager.playImpl(
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    bypassLoudVolumeWarning: Boolean = false,
    allowFadeIn: Boolean = true,
    timelineStart: TimelinePlaybackStart? = null
) {
    ensureInitialized()
    if (!initialized) return
    // Revalidate after a possible USB loudness-confirmation delay.
    if (timelineStart != null &&
        !timelineStart.matches(_currentSongFlow.value?.stableKey(), playbackRequestToken)
    ) return
    if (commandSource == PlaybackCommandSource.LOCAL && requestListenTogetherSafetyPauseResume()) {
        return
    }
    if (commandSource == PlaybackCommandSource.LOCAL && shouldBlockLocalRoomControl(commandSource)) return
    if (requestUsbExclusiveLoudPlaybackConfirmation(
            commandSource = commandSource,
            bypassWarning = bypassLoudVolumeWarning,
            continuePlayback = {
                playImpl(
                    commandSource = commandSource,
                    bypassLoudVolumeWarning = true,
                    allowFadeIn = allowFadeIn,
                    timelineStart = timelineStart
                )
            }
        )
    ) {
        return
    }
    val pendingLoad = isPendingMediaLoadActive() && playJob?.isActive == true
    // A seek itself can enter BUFFERING; don't re-resolve a usable media item because of it.
    val canContinueAfterTimelineSeek = timelineStart != null && !pendingLoad &&
        (isPreparedInPlayer() ||
            (player.currentMediaItem != null && player.playbackState == Player.STATE_BUFFERING))
    if (timelineStart != null && (pendingLoad || canContinueAfterTimelineSeek)) {
        val leaveAlreadyPlaying = canContinueAfterTimelineSeek &&
            player.playWhenReady && pendingPauseJob?.isActive != true
        seekToImpl(timelineStart.positionMs, commandSource)
        if (leaveAlreadyPlaying) return
    }
    if (pendingLoad) {
        val action = resolvePendingPlayAction(pendingLoadActive = true)
        cancelPendingPauseRequest(resetVolumeToFull = true)
        suppressAutoResumeForCurrentSession = false
        updateResumePlaybackRequested(action.resumePlaybackRequested)
        scheduleStatePersist(
            positionMs = _playbackPositionMs.value,
            shouldResumePlayback = true
        )
        emitPlaybackCommand(
            type = "PLAY",
            source = commandSource,
            positionMs = _playbackPositionMs.value,
            currentIndex = currentIndex
        )
        return
    }
    val resumeVolumeFromPendingPause = if (
        pendingPauseJob?.isActive == true &&
        isPlayerInitialized()
    ) {
        runCatching { player.volume.coerceIn(0f, 1f) }.getOrNull()
    } else {
        null
    }
    cancelPendingPauseRequest(resetVolumeToFull = resumeVolumeFromPendingPause == null)
    syncCallAudioModeFromSystem("play_requested")
    callPostEndResumeJob?.cancel()
    callPostEndResumeJob = null
    suppressAutoResumeForCurrentSession = false
    updateResumePlaybackRequested(true)
    if (!usbExclusivePlaybackEnabled) {
        clearUsbExclusiveInterruptedPlaybackIntent("manual_play")
    }
    val song = _currentSongFlow.value
    val preparedInPlayer = canContinueAfterTimelineSeek || isPreparedInPlayer()
    val callInterruptedState = callInterruptedPlaybackState
    val songIdentityMatchesCallState =
        callInterruptedState != null && song?.stableKey() == callInterruptedState.songKey
    val canRePrepareStoppedMediaAfterCall = shouldRePrepareStoppedMediaAfterCall(
        hasCallInterruptedState = callInterruptedState != null,
        songIdentityMatches = songIdentityMatchesCallState,
        hasCurrentMediaItem = player.currentMediaItem != null,
        isPreparedInPlayer = preparedInPlayer
    )
    NPLogger.d(
        "NERI-PlayerManager",
        "play requested: source=$commandSource, prepared=$preparedInPlayer, " +
            "reprepareAfterCall=$canRePrepareStoppedMediaAfterCall, " +
            "callResetPending=$callAudioOutputResetPending, " +
            "queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, song=${song?.name}, stack=[${debugStackHint()}]"
    )
    if ((preparedInPlayer || canRePrepareStoppedMediaAfterCall) && song != null && !isLocalSong(song)) {
        val url = _currentMediaUrl.value
        if (!url.isNullOrBlank()) {
            val ageMs = if (currentMediaUrlResolvedAtMs > 0L) {
                SystemClock.elapsedRealtime() - currentMediaUrlResolvedAtMs
            } else {
                Long.MAX_VALUE
            }
            if (
                ageMs >= MEDIA_URL_STALE_MS ||
                YouTubeSeekRefreshPolicy.shouldRefreshUrlBeforeResume(song, url)
            ) {
                val refreshPosMs = timelineStart?.positionMs ?: if (canRePrepareStoppedMediaAfterCall) {
                    maxOf(_playbackPositionMs.value, callInterruptedState?.positionMs ?: 0L).coerceAtLeast(0L)
                } else {
                    player.currentPosition
                }
                clearCallInterruptedPlaybackState("stale_resume_after_call", clearOutputResetPending = true)
                refreshCurrentSongUrl(
                    resumePositionMs = refreshPosMs,
                    allowFallback = false,
                    reason = "stale_resume",
                    bypassCooldown = true,
                    resumedPlaybackCommandSource = commandSource
                )
                return
            }
        }
    }
    when {
        preparedInPlayer || canRePrepareStoppedMediaAfterCall -> {
            val needsFreshAudioOutput = canRePrepareStoppedMediaAfterCall ||
                shouldRebuildAudioOutputOnPlayAfterCall(
                    callAudioOutputResetPending = callAudioOutputResetPending,
                    isPreparedInPlayer = preparedInPlayer,
                    hasCurrentMediaItem = player.currentMediaItem != null
                )
            val resumePositionMs = timelineStart?.positionMs ?: if (canRePrepareStoppedMediaAfterCall) {
                maxOf(_playbackPositionMs.value, callInterruptedState?.positionMs ?: 0L).coerceAtLeast(0L)
            } else {
                player.currentPosition.coerceAtLeast(0L)
            }
            clearCallInterruptedPlaybackState(
                reason = if (needsFreshAudioOutput) "play_fresh_audio_output" else "play_prepared",
                clearOutputResetPending = !callAudioModeActive
            )
            if (needsFreshAudioOutput) {
                val mediaItemCount = player.mediaItemCount
                if (mediaItemCount > 0 && player.currentMediaItem != null) {
                    val targetIndex = (callInterruptedState?.mediaItemIndex ?: player.currentMediaItemIndex)
                        .coerceIn(0, mediaItemCount - 1)
                    NPLogger.i(
                        "NERI-PlayerManager",
                        "playImpl(): rebuilding audio output after call index=$targetIndex pos=$resumePositionMs"
                    )
                    runCatching {
                        if (player.playbackState != Player.STATE_IDLE) {
                            player.playWhenReady = false
                            player.stop()
                        }
                        player.seekTo(targetIndex, resumePositionMs)
                        player.prepare()
                    }.onFailure { error ->
                        NPLogger.w("NERI-PlayerManager", "playImpl(): post-call audio rebuild failed", error)
                    }
                }
            }
            syncExoRepeatMode()
            startPlayerPlaybackWithFade(
                if (allowFadeIn) {
                    resolvePlaybackContinuationStartPlan(
                        plan = resolveCurrentPlaybackStartPlan(),
                        currentVolume = resumeVolumeFromPendingPause
                    )
                } else {
                    resolveNoFadePlaybackStartPlan()
                }
            )
            _playbackPositionMs.value = resumePositionMs
            resetPlaybackProgressAdvanceBaseline(resumePositionMs)
            startProgressUpdates()
            schedulePlaybackStartupWatchdog(reason = "manual_resume_prepared")
            scheduleStatePersist(
                positionMs = resumePositionMs,
                shouldResumePlayback = true
            )
            emitPlaybackCommand(
                type = "PLAY",
                source = commandSource,
                positionMs = resumePositionMs,
                currentIndex = currentIndex
            )
        }
        currentPlaylist.isNotEmpty() && currentIndex != -1 &&
            (timelineStart == null || currentPlaylist.getOrNull(currentIndex)?.stableKey() == timelineStart.songKey) -> {
            val manualResumeDecision = resolveManualResumePlaybackDecision(
                keepLastPlaybackProgressEnabled = keepLastPlaybackProgressEnabled,
                restoredResumePositionMs = restoredResumePositionMs,
                persistedPlaybackPositionMs = _playbackPositionMs.value,
                isPlayerPrepared = preparedInPlayer,
                currentMediaUrlResolvedAtMs = currentMediaUrlResolvedAtMs,
                explicitPositionMs = timelineStart?.positionMs
            )
            playAtIndex(
                currentIndex,
                resumePositionMs = manualResumeDecision.resumePositionMs,
                commandSource = commandSource,
                forceStartupProtectionFade = manualResumeDecision.forceStartupProtectionFade,
                allowRememberedLongFormPosition = timelineStart == null && commandSource == PlaybackCommandSource.LOCAL,
                startPlanOverride = if (allowFadeIn) null else resolveNoFadePlaybackStartPlan()
            )
            emitPlaybackCommand(
                type = "PLAY",
                source = commandSource,
                positionMs = manualResumeDecision.resumePositionMs,
                currentIndex = currentIndex
            )
        }
        currentPlaylist.isNotEmpty() && timelineStart == null -> {
            playAtIndex(
                index = 0,
                commandSource = commandSource,
                startPlanOverride = if (allowFadeIn) null else resolveNoFadePlaybackStartPlan()
            )
            emitPlaybackCommand(
                type = "PLAY",
                source = commandSource,
                positionMs = 0L,
                currentIndex = 0
            )
        }
        else -> {}
    }
}

internal fun PlayerManager.handleTrackEndedIfNeededImpl(source: String) {
    val currentKey = trackEndDeduplicationKey(
        mediaId = player.currentMediaItem?.mediaId,
        fallbackSongKey = _currentSongFlow.value?.stableKey()
    )
    val isRepeatOne = repeatModeSetting == Player.REPEAT_MODE_ONE
    if (
        !isRepeatOne &&
        !shouldHandleTrackEnd(lastHandledKey = lastHandledTrackEndKey, currentKey = currentKey)
    ) {
        NPLogger.d(
            "NERI-PlayerManager",
            "忽略重复的曲目结束事件: source=$source, key=$currentKey"
        )
        return
    }
    val now = SystemClock.elapsedRealtime()
    if (now - lastTrackEndHandledAtMs < 500L) {
        NPLogger.d(
            "NERI-PlayerManager",
            "忽略过近的曲目结束事件: source=$source, key=$currentKey, delta=${now - lastTrackEndHandledAtMs}ms"
        )
        return
    }
    lastHandledTrackEndKey = currentKey
    lastTrackEndHandledAtMs = now
    NPLogger.d(
        "NERI-PlayerManager",
        "开始处理曲目结束事件: source=$source, key=$currentKey, index=$currentIndex, queueSize=${currentPlaylist.size}"
    )
    persistPlaybackStatsSnapshotAsync(
        synchronized(playbackStatsTracker) {
            playbackStatsTracker.onTrackEnded()
        }
    )
    handleTrackEnded()
}

internal fun PlayerManager.pauseImpl(
    forcePersist: Boolean = false,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    allowFadeOut: Boolean = true,
    preserveMutedVolume: Boolean = false,
    debugReason: String = "pause_internal",
    flushPlayerOutput: Boolean = false,
) {
    ensureInitialized()
    if (!initialized) return
    val internalUsbTransition = debugReason.startsWith("usb_toggle_")
    if (!internalUsbTransition && shouldBlockLocalRoomControl(commandSource)) return
    restoredShouldResumePlayback = false
    restoredResumePositionMs = 0L
    if (isPendingMediaLoadActive()) {
        val action = resolvePendingPauseAction(
            pendingLoadActive = true,
            exposedPositionMs = _playbackPositionMs.value
        )
        cancelPlaybackStartupWatchdog(reason = debugReason)
        cancelPendingPauseRequest(resetVolumeToFull = true)
        updateResumePlaybackRequested(action.resumePlaybackRequested)
        if (!action.resumePlaybackRequested) {
            PlaybackTransitionWakeLock.release(
                playbackRequestToken,
                "pending_pause:$debugReason"
            )
        }
        if (!internalUsbTransition) {
            clearUsbExclusiveInterruptedPlaybackIntent("pending_pause:$debugReason")
        }
        playbackRequestToken += 1
        playJob?.cancel()
        playJob = null
        pendingMediaLoadActive = false
        pendingMediaLoadPositionMs = action.persistPositionMs
        _playWhenReadyFlow.value = action.resumePlaybackAfterLoad
        _isPlayingFlow.value = false
        if (flushPlayerOutput) {
            runCatching {
                player.playWhenReady = false
                player.stop()
            }
            _playerPlaybackStateFlow.value = Player.STATE_IDLE
        }
        clearAudioRouteMuteSuppression(
            reason = debugReason,
            preserveExplicitRestore = shouldDeferAudioRouteMuteRestore(
                audioRouteMuteRequiresExplicitRestore
            )
        )
        persistPausedPlaybackState(
            forcePersist = forcePersist,
            positionMs = action.persistPositionMs,
            shouldResumePlayback = action.persistShouldResumePlayback,
            reason = debugReason
        )
        emitPlaybackCommand(
            type = "PAUSE",
            source = commandSource,
            positionMs = action.persistPositionMs,
            currentIndex = currentIndex
        )
        return
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "pause requested: forcePersist=$forcePersist, source=$commandSource, allowFadeOut=$allowFadeOut, preserveMutedVolume=$preserveMutedVolume, reason=$debugReason, currentSong=${_currentSongFlow.value?.name}, isPlaying=${player.isPlaying}, playWhenReady=${player.playWhenReady}, stack=[${debugStackHint()}]"
    )
    cancelPendingPauseRequest()
    callPostEndResumeJob?.cancel()
    callPostEndResumeJob = null
    callInterruptedPlaybackState = callInterruptedPlaybackState?.copy(shouldAutoResume = false)
    cancelPlaybackStartupWatchdog(reason = debugReason)
    updateResumePlaybackRequested(false)
    PlaybackTransitionWakeLock.release(playbackRequestToken, "pause:$debugReason")
    if (!internalUsbTransition) {
        clearUsbExclusiveInterruptedPlaybackIntent("pause:$debugReason")
    }
    playbackRequestToken += 1
    playJob?.cancel()
    playJob = null
    val effectiveAllowFadeOut = allowFadeOut && !shouldBypassUsbExclusivePauseFade(debugReason)
    val pauseVolumePlan = resolvePauseVolumePlan(
        allowFadeOut = effectiveAllowFadeOut,
        preserveMutedVolume = preserveMutedVolume,
        playbackFadeInEnabled = playbackFadeInEnabled,
        playbackFadeOutDurationMs = playbackFadeOutDurationMs,
        isPlayerInitialized = isPlayerInitialized()
    )
    if (pauseVolumePlan.shouldFadeOut) {
        val scheduledPauseToken = playbackRequestToken
        lateinit var scheduledPauseJob: Job
        scheduledPauseJob = mainScope.launch {
            try {
                fadeOutCurrentPlaybackIfNeeded(
                    enabled = true,
                    fadeOutDurationMs = playbackFadeOutDurationMs
                )
                if (scheduledPauseToken != playbackRequestToken) {
                    NPLogger.d(
                        "NERI-PlayerManager",
                        "暂停请求已过期，跳过淡出后的暂停: requestToken=$scheduledPauseToken, currentToken=$playbackRequestToken"
                    )
                    return@launch
                }
                pauseInternal(
                    forcePersist = forcePersist,
                    resetVolumeBeforePause = pauseVolumePlan.resetVolumeBeforePause,
                    restoreVolumeAfterPause = pauseVolumePlan.restoreVolumeAfterPause,
                    debugReason = debugReason,
                    flushPlayerOutput = flushPlayerOutput,
                )
            } finally {
                if (pendingPauseJob === scheduledPauseJob) {
                    pendingPauseJob = null
                }
            }
        }
        pendingPauseJob = scheduledPauseJob
    } else {
        pauseInternal(
            forcePersist = forcePersist,
            resetVolumeBeforePause = pauseVolumePlan.resetVolumeBeforePause,
            restoreVolumeAfterPause = pauseVolumePlan.restoreVolumeAfterPause,
            debugReason = debugReason,
            flushPlayerOutput = flushPlayerOutput,
        )
    }
    emitPlaybackCommand(
        type = "PAUSE",
        source = commandSource,
        positionMs = _playbackPositionMs.value,
        currentIndex = currentIndex
    )
}

private fun PlayerManager.shouldBypassUsbExclusivePauseFade(debugReason: String): Boolean {
    if (!usbExclusivePlaybackEnabled && !debugReason.contains("usb", ignoreCase = true)) {
        return false
    }
    val pathState = UsbExclusiveAudioPathTracker.state.value
    return pathState.effectivePath == UsbExclusiveAudioPathState.EFFECTIVE_NATIVE_USB ||
        pathState.fallbackReason?.contains("native", ignoreCase = true) == true ||
        pathState.fallbackReason?.contains("usb", ignoreCase = true) == true ||
        debugReason.contains("usb", ignoreCase = true)
}

private fun PlayerManager.pauseInternal(
    forcePersist: Boolean,
    resetVolumeBeforePause: Boolean,
    restoreVolumeAfterPause: Boolean,
    debugReason: String,
    flushPlayerOutput: Boolean,
) {
    pendingPauseJob = null
    clearPendingOfflineResume()
    updateResumePlaybackRequested(false)
    val currentSong = _currentSongFlow.value
    val currentPosition = player.currentPosition.coerceAtLeast(0L)
    val expectedDuration = currentSong?.durationMs?.takeIf { it > 0L } ?: player.duration
    val shouldForceFlushShortLocalSong =
        currentSong?.let(::isLocalSong) == true && expectedDuration in 1L..5_000L
    playbackRequestToken += 1
    playJob?.cancel()
    playJob = null
    cancelVolumeFade(resetToFull = resetVolumeBeforePause)
    val stackHint = Throwable().stackTrace.take(6).joinToString(" <- ") {
        "${it.fileName}:${it.lineNumber}"
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "pauseInternal: reason=$debugReason, song=${currentSong?.name}, positionMs=$currentPosition, state=${playbackStateName(player.playbackState)}, playWhenReady=${player.playWhenReady}, forcePersist=$forcePersist, resetVolumeBeforePause=$resetVolumeBeforePause, restoreVolumeAfterPause=$restoreVolumeAfterPause, stack=[$stackHint]"
    )
    player.playWhenReady = false
    if (flushPlayerOutput) {
        player.stop()
        _playerPlaybackStateFlow.value = Player.STATE_IDLE
        stopProgressUpdates()
    } else {
        player.pause()
    }
    syncPlaybackStatsPlayingState(
        playing = false,
        reason = debugReason
    )
    if (shouldForceFlushShortLocalSong) {
        runCatching {
            player.seekTo(currentPosition.coerceAtMost(expectedDuration.coerceAtLeast(0L)))
        }
    }
    if (currentSong != null || player.currentMediaItem != null) {
        MovPerfDiagnostics.onPausePositionSync(
            previousUiPositionMs = _playbackPositionMs.value,
            actualPlayerPositionMs = currentPosition,
            reason = debugReason
        )
        _playbackPositionMs.value = currentPosition
    }
    if (restoreVolumeAfterPause && !isAudioRouteMuteSuppressed()) {
        runPlayerActionOnMainThread {
            if (isPlayerInitialized()) {
                player.volume = 1f
            }
        }
    }
    clearAudioRouteMuteSuppression(
        reason = debugReason,
        preserveExplicitRestore = shouldDeferAudioRouteMuteRestore(
            audioRouteMuteRequiresExplicitRestore
        )
    )
    persistLongFormPlaybackProgress(
        song = currentSong,
        positionMs = currentPosition,
        durationMs = maxOf(
            expectedDuration.coerceAtLeast(0L),
            _playbackDurationMs.value
        )
    )
    persistPausedPlaybackState(
        forcePersist = forcePersist,
        positionMs = currentPosition,
        shouldResumePlayback = false,
        reason = debugReason
    )
}

internal fun PlayerManager.togglePlayPauseImpl(allowFade: Boolean = true) {
    ensureInitialized()
    if (!initialized) return
    if (isAudioRouteMuteSuppressed()) {
        restoreAudioRouteMuteImpl()
        return
    }
    if (shouldPausePlaybackWhenToggling(
            resumePlaybackRequested = resumePlaybackRequested,
            pendingPauseJobActive = pendingPauseJob?.isActive == true,
            playerIsPlaying = player.isPlaying,
            playerPlayWhenReady = player.playWhenReady,
            playJobActive = playJob?.isActive == true
        )
    ) {
        pauseImpl(
            allowFadeOut = allowFade,
            debugReason = if (allowFade) "toggle_play_pause" else "skip_interval_editor"
        )
    } else {
        playImpl(allowFadeIn = allowFade)
    }
}

internal fun PlayerManager.seekToImpl(
    positionMs: Long,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL
) {
    ensureInitialized()
    if (!initialized) return
    if (commandSource == PlaybackCommandSource.LOCAL && shouldBlockLocalRoomControl(commandSource)) return
    val resolvedPositionMs = positionMs.coerceAtLeast(0L)
    playbackPositionGeneration += 1L
    NPLogger.d(
        "NERI-PlayerManager",
        "seekTo requested: positionMs=$resolvedPositionMs, source=$commandSource, currentSong=${_currentSongFlow.value?.name}, currentUrl=${_currentMediaUrl.value}, stack=[${debugStackHint()}]"
    )
    val currentSong = _currentSongFlow.value
    val currentUrl = _currentMediaUrl.value
    val currentPositionMs = player.currentPosition.coerceAtLeast(0L)
    val knownDurationMs = maxOf(
        player.duration.coerceAtLeast(0L),
        currentSong?.durationMs?.coerceAtLeast(0L) ?: 0L
    )
    val shouldExpediteYouTubeSeekRecovery =
        YouTubeSeekRefreshPolicy.shouldUseExpeditedRecoveryAfterSeek(
            song = currentSong,
            currentUrl = currentUrl,
            previousPositionMs = currentPositionMs,
            targetPositionMs = resolvedPositionMs,
            durationMs = knownDurationMs
        )
    val shouldRefreshYouTubeUrlBeforeSeek =
        YouTubeSeekRefreshPolicy.shouldRefreshUrlBeforeSeek(currentSong, currentUrl) ||
            shouldExpediteYouTubeSeekRecovery
    val pendingLoadActive = isPendingMediaLoadActive()
    // 正在装载新媒体时交给现有 pending-load 流程，避免替旧媒体启动一条并行刷新
    val seekExecutionAction = resolveSeekExecutionAction(
        pendingLoadActive = pendingLoadActive,
        urlRefreshRequested = shouldRefreshYouTubeUrlBeforeSeek
    )
    if (shouldRefreshYouTubeUrlBeforeSeek) {
        rememberPendingSeekPosition(resolvedPositionMs)
        expeditedYouTubeSeekRecoveryPending = shouldExpediteYouTubeSeekRecovery
    } else {
        clearPendingSeekPosition()
    }
    val pendingSeekAction = resolvePendingSeekAction(
        pendingLoadActive = pendingLoadActive,
        requestedPositionMs = resolvedPositionMs
    )
    pendingSeekAction.pendingSeekPositionMs?.let(::rememberPendingSeekPosition)
    pendingMediaLoadPositionMs = pendingSeekAction.exposedPositionMs
    if (seekExecutionAction.seekPlayerNow) {
        val seekSource = when {
            currentSong == null -> "unknown"
            isLocalSong(currentSong) -> "local"
            isBiliTrack(currentSong) -> "bili"
            isYouTubeMusicTrack(currentSong) -> "ytm"
            currentSong.channelId == "qq" -> "qq"
            else -> "netease"
        }
        MovPerfDiagnostics.onSeekStarted(
            loadedRequestToken = loadedMediaRequestToken,
            source = seekSource,
            fromMs = currentPositionMs,
            targetMs = resolvedPositionMs,
            urlRefresh = seekExecutionAction.refreshUrlInBackground
        )
        player.seekTo(resolvedPositionMs)
    }
    synchronized(playbackStatsTracker) {
        playbackStatsTracker.onManualSeek(resolvedPositionMs)
    }
    _playbackPositionMs.value = resolvedPositionMs
    callInterruptedPlaybackState = callInterruptedPlaybackState?.copy(positionMs = resolvedPositionMs)
    MovPlayback.seek()
    persistLongFormPlaybackProgress(
        song = currentSong,
        positionMs = resolvedPositionMs,
        durationMs = knownDurationMs
    )
    scheduleStatePersist(
        positionMs = pendingSeekAction.persistPositionMs,
        shouldResumePlayback = shouldResumePlaybackSnapshot()
    )
    emitPlaybackCommand(
        type = "SEEK",
        source = commandSource,
        positionMs = resolvedPositionMs,
        currentIndex = currentIndex
    )
    if (seekExecutionAction.refreshUrlInBackground) {
        refreshCurrentSongUrl(
            resumePositionMs = resolvedPositionMs,
            allowFallback = false,
            reason = if (shouldExpediteYouTubeSeekRecovery) {
                "youtube_seek_expedited_url_refresh"
            } else {
                "youtube_seek_url_refresh"
            },
            bypassCooldown = true,
            resumePlaybackAfterRefresh = shouldResumePlaybackSnapshot(),
            resumedPlaybackCommandSource = commandSource,
            youtubeRecoveryStrategy = youtubePlaybackRecoveryStrategyForSeek()
        )
    }
}

internal fun PlayerManager.nextImpl(
    force: Boolean = false,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    bypassLoudVolumeWarning: Boolean = false,
    allowRememberedLongFormPosition: Boolean = false
) {
    ensureInitialized()
    if (!initialized) return
    if (shouldBlockLocalRoomControl(commandSource)) return
    if (currentPlaylist.isEmpty()) return
    val isShuffle = player.shuffleModeEnabled
    val useTransitionFade =
        playbackCrossfadeNextEnabled && (player.isPlaying || player.playWhenReady)
    NPLogger.d(
        "NERI-PlayerManager",
        "next requested: force=$force, source=$commandSource, isShuffle=$isShuffle, currentIndex=$currentIndex, queueSize=${currentPlaylist.size}, transitionFade=$useTransitionFade, stack=[${debugStackHint()}]"
    )
    val hasNextTrack = currentIndex < currentPlaylist.lastIndex ||
        force ||
        repeatModeSetting == Player.REPEAT_MODE_ALL
    if (!hasNextTrack) {
        NPLogger.d("NERI-Player", "Already at the end of the playlist.")
        return
    }
    if (requestUsbExclusiveLoudPlaybackConfirmation(
            commandSource = commandSource,
            bypassWarning = bypassLoudVolumeWarning,
            continuePlayback = {
                nextImpl(
                    force = force,
                    commandSource = commandSource,
                    bypassLoudVolumeWarning = true,
                    allowRememberedLongFormPosition = allowRememberedLongFormPosition
                )
            }
        )
    ) {
        return
    }

    if (currentIndex < currentPlaylist.lastIndex) {
        currentIndex++
    } else {
        if (force || repeatModeSetting == Player.REPEAT_MODE_ALL) {
            if (!reshuffleCurrentQueueForRepeatAllCycle()) {
                currentIndex = 0
            }
        } else {
            NPLogger.d("NERI-Player", "Already at the end of the playlist.")
            return
        }
    }
    playAtIndex(
        currentIndex,
        useTrackTransitionFade = useTransitionFade,
        commandSource = commandSource,
        allowRememberedLongFormPosition = allowRememberedLongFormPosition
    )
    emitPlaybackCommand(
        type = "NEXT",
        source = commandSource,
        queue = currentPlaylist.toList(),
        currentIndex = currentIndex,
        positionMs = _playbackPositionMs.value,
        force = force
    )
}

internal fun PlayerManager.previousImpl(
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL,
    bypassLoudVolumeWarning: Boolean = false
) {
    ensureInitialized()
    if (!initialized) return
    if (shouldBlockLocalRoomControl(commandSource)) return
    if (currentPlaylist.isEmpty()) return
    val isShuffle = player.shuffleModeEnabled
    val useTransitionFade =
        playbackCrossfadeNextEnabled && (player.isPlaying || player.playWhenReady)
    NPLogger.d(
        "NERI-PlayerManager",
        "previous requested: source=$commandSource, isShuffle=$isShuffle, currentIndex=$currentIndex, queueSize=${currentPlaylist.size}, transitionFade=$useTransitionFade, stack=[${debugStackHint()}]"
    )
    val hasPreviousTrack = currentIndex > 0 || repeatModeSetting == Player.REPEAT_MODE_ALL
    if (!hasPreviousTrack) {
        NPLogger.d("NERI-Player", "Already at the start of the playlist.")
        return
    }
    if (requestUsbExclusiveLoudPlaybackConfirmation(
            commandSource = commandSource,
            bypassWarning = bypassLoudVolumeWarning,
            continuePlayback = {
                previousImpl(
                    commandSource = commandSource,
                    bypassLoudVolumeWarning = true
                )
            }
        )
    ) {
        return
    }

    if (currentIndex > 0) {
        currentIndex--
        playAtIndex(
            currentIndex,
            useTrackTransitionFade = useTransitionFade,
            commandSource = commandSource
        )
        emitPlaybackCommand(
            type = "PREVIOUS",
            source = commandSource,
            queue = currentPlaylist.toList(),
            currentIndex = currentIndex,
            positionMs = _playbackPositionMs.value
        )
    } else {
        if (repeatModeSetting == Player.REPEAT_MODE_ALL && currentPlaylist.isNotEmpty()) {
            currentIndex = currentPlaylist.lastIndex
            playAtIndex(
                currentIndex,
                useTrackTransitionFade = useTransitionFade,
                commandSource = commandSource
            )
            emitPlaybackCommand(
                type = "PREVIOUS",
                source = commandSource,
                queue = currentPlaylist.toList(),
                currentIndex = currentIndex,
                positionMs = _playbackPositionMs.value
            )
        } else {
            NPLogger.d("NERI-Player", "Already at the start of the playlist.")
        }
    }
}

internal fun PlayerManager.cyclePlaybackModeImpl() {
    ensureInitialized()
    if (!initialized || shouldBlockLocalRoomControl(PlaybackCommandSource.LOCAL)) return
    val next = PlaybackOrderMode.from(repeatModeSetting, player.shuffleModeEnabled).next()
    applyPlaybackMode(next.repeatMode, next.shuffleEnabled, PlaybackCommandSource.LOCAL)
}

internal fun PlayerManager.cycleRepeatModeImpl(
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL
) {
    ensureInitialized()
    if (!initialized) return
    if (shouldBlockLocalRoomControl(commandSource)) return
    val newMode = when (repeatModeSetting) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
        else -> Player.REPEAT_MODE_OFF
    }
    applyPlaybackMode(newMode, player.shuffleModeEnabled, commandSource)
}

private fun PlayerManager.applyPlaybackMode(
    newMode: Int,
    shuffleEnabled: Boolean,
    commandSource: PlaybackCommandSource
) {
    val previousMode = repeatModeSetting
    if (previousMode != newMode) {
        repeatModeSetting = newMode
        syncExoRepeatMode()
        _repeatModeFlow.value = newMode
    }
    // 随机切换会连同队列一起发送最终状态，避免向一起听发送中间模式。
    if (player.shuffleModeEnabled != shuffleEnabled) {
        applyShuffleChange(shuffleEnabled, commandSource)
        return
    }
    NPLogger.d(
        "NERI-PlayerManager",
        "applyPlaybackMode: previousMode=$previousMode, newMode=$newMode, exoRepeatMode=${player.repeatMode}"
    )
    scheduleStatePersist()
    emitPlaybackCommand(
        type = "PLAYBACK_MODE",
        source = commandSource,
        repeatMode = newMode,
        shuffleEnabled = player.shuffleModeEnabled
    )
}

internal fun PlayerManager.setShuffleImpl(
    enabled: Boolean,
    commandSource: PlaybackCommandSource = PlaybackCommandSource.LOCAL
) {
    ensureInitialized()
    if (!initialized) return
    if (shouldBlockLocalRoomControl(commandSource)) return
    if (enabled && commandSource != PlaybackCommandSource.REMOTE_SYNC &&
        repeatModeSetting == Player.REPEAT_MODE_ONE
    ) {
        repeatModeSetting = Player.REPEAT_MODE_OFF
        syncExoRepeatMode()
        _repeatModeFlow.value = Player.REPEAT_MODE_OFF
    }
    if (player.shuffleModeEnabled == enabled) {
        if (!enabled) {
            val hadRestoreSnapshot = shuffleRestorePlaylistReference != null
            clearShuffleRestoreQueueSnapshot()
            if (hadRestoreSnapshot) {
                lastPersistedPlaylistReference = null
                scheduleStatePersist()
            }
        } else if (commandSource != PlaybackCommandSource.REMOTE_SYNC) {
            scheduleStatePersist()
            emitPlaybackCommand(
                type = "PLAYBACK_MODE",
                source = commandSource,
                repeatMode = repeatModeSetting,
                shuffleEnabled = true
            )
        }
        return
    }
    applyShuffleChange(enabled, commandSource)
}

private fun PlayerManager.applyShuffleChange(enabled: Boolean, commandSource: PlaybackCommandSource) {
    NPLogger.d(
        "NERI-PlayerManager",
        "setShuffle: enabled=$enabled, currentIndex=$currentIndex, queueSize=${currentPlaylist.size}"
    )
    if (enabled) {
        if (commandSource != PlaybackCommandSource.REMOTE_SYNC) {
            rememberShuffleRestoreQueueSnapshot()
            player.shuffleModeEnabled = true
            shuffleCurrentQueueForSequentialPlayback()
        } else {
            clearShuffleRestoreQueueSnapshot()
            player.shuffleModeEnabled = true
        }
    } else {
        if (commandSource != PlaybackCommandSource.REMOTE_SYNC) {
            restoreShuffleRestoreQueueSnapshot()
        } else {
            clearShuffleRestoreQueueSnapshot()
        }
        player.shuffleModeEnabled = false
    }
    scheduleStatePersist()
    _shuffleModeFlow.value = enabled
    emitPlaybackCommand(
        type = "PLAYBACK_MODE",
        source = commandSource,
        queue = currentPlaylist.toList(),
        currentIndex = currentIndex,
        repeatMode = repeatModeSetting,
        shuffleEnabled = enabled
    )
}

internal fun PlayerManager.applyListenTogetherPlaybackModeImpl(
    repeatMode: Int?,
    shuffleEnabled: Boolean?
) {
    val normalizedRepeatMode = repeatMode?.let { mode ->
        when (mode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ALL,
            Player.REPEAT_MODE_ONE -> mode
            else -> Player.REPEAT_MODE_OFF
        }
    }
    val repeatChanged = normalizedRepeatMode != null && repeatModeSetting != normalizedRepeatMode
    val shuffleChanged = shuffleEnabled != null && _shuffleModeFlow.value != shuffleEnabled
    if (!repeatChanged && !shuffleChanged) return
    if (repeatChanged) {
        repeatModeSetting = normalizedRepeatMode
        if (isPlayerInitialized()) {
            syncExoRepeatMode()
        }
        _repeatModeFlow.value = repeatModeSetting
    }
    if (shuffleChanged) {
        val nextShuffleEnabled = shuffleEnabled == true
        if (isPlayerInitialized()) {
            player.shuffleModeEnabled = nextShuffleEnabled
        }
        _shuffleModeFlow.value = nextShuffleEnabled
    }
    scheduleStatePersist()
}

internal fun PlayerManager.startProgressUpdates() {
    if (!shouldRunPlaybackProgressUpdates(
            initialized = initialized,
            pendingMediaLoad = isPendingMediaLoadActive(),
            hasMediaItem = player.currentMediaItem != null,
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady
        )
    ) {
        return
    }
    if (progressJob?.isActive == true) return
    NPLogger.d(
        "NERI-PlayerManager",
        "startProgressUpdates: currentSong=${_currentSongFlow.value?.name}, playbackState=${playbackStateName(player.playbackState)}"
    )
    progressJob = mainScope.launch {
        var lastStatsUpdateAtMs = 0L
        while (isActive) {
            val activeSong = _currentSongFlow.value
            val listenTogetherActive = isListenTogetherActive()
            val customIntervals = if (activeSong != null && !listenTogetherActive) {
                BiliVideoSkipPlaybackController.intervalsFor(activeSong)
            } else emptyList()
            val hasCustomSkipIntervals = customIntervals.isNotEmpty()
            val externalLyricsActive = false
            val updateIntervalMs = resolvePlaybackProgressUpdateIntervalMs(
                playbackProgressAdvanceReported = playbackProgressAdvanceReported,
                interactiveNowPlayingVisible = interactiveNowPlayingVisible,
                realtimeExternalLyricsActive = externalLyricsActive,
                allowLowPowerBackgroundCadence = !hasCustomSkipIntervals &&
                    repeatModeSetting != Player.REPEAT_MODE_ONE
            )
            val positionMs = runCatching {
                resolveDisplayedPlaybackPosition(player.currentPosition.coerceAtLeast(0L))
            }.onFailure { error ->
                NPLogger.w(
                    "NERI-PlayerManager",
                    "progress update read failed for ${_currentSongFlow.value?.name}",
                    error
                )
            }.getOrNull()
            if (positionMs == null) {
                delay(updateIntervalMs)
                continue
            }
            _playbackPositionMs.value = positionMs
            if (!playbackProgressAdvanceReported && isPlaybackActuallyAdvancing()) {
                playbackProgressAdvanceReported = true
                MovPerfDiagnostics.onFirstAudioProgressAdvanced(loadedMediaRequestToken)
                // 只有实际播放推进后才允许下一次格式修复，避免失败音轨无限刷新。
                lastMediaFormatRefreshRequestToken = null
                startupStallRecoveryAttempts = 0
                cancelPlaybackStartupWatchdog(reason = "position_advanced")
                PlaybackTransitionWakeLock.release(
                    playbackRequestToken,
                    "position_advanced"
                )
                recordPlaybackRuntimeProgress(player.currentPosition)
                schedulePlaybackRuntimeWatchdog(reason = "position_advanced")
                syncPlaybackStatsPlayingState(
                    playing = true,
                    reason = "progress_position_advanced"
                )
            }
            if (playbackProgressAdvanceReported) {
                recordPlaybackRuntimeProgress(player.currentPosition)
                schedulePlaybackRuntimeWatchdog(reason = "progress_tick")
            }
            val durationMs = runCatching { player.duration.coerceAtLeast(0L) }
                .getOrDefault(_playbackDurationMs.value)
            if (durationMs > 0L) {
                _playbackDurationMs.value = durationMs
            }
            val currentSong = _currentSongFlow.value
            if (currentSong != null && !isListenTogetherActive()) {
                val userSkipPositionMs = BiliVideoSkipPlaybackController.nextSkipPosition(
                    intervals = if (currentSong === activeSong) customIntervals else BiliVideoSkipPlaybackController.intervalsFor(currentSong),
                    song = currentSong,
                    currentPositionMs = positionMs,
                    durationMs = durationMs
                )
                if (userSkipPositionMs != null) {
                    NPLogger.d(
                        "BiliVideoSkip",
                        "auto skipping interval: from=${positionMs}ms, to=${userSkipPositionMs}ms"
                    )
                    resolveBiliSkipSegmentPromptMessageRes(
                        promptsEnabled = biliSkipSegmentPromptEnabled,
                        source = BiliSkipSegmentSource.CUSTOM_INTERVAL
                    )?.let { messageRes ->
                        AppFeedback.showToast(
                            context = application,
                            message = getLocalizedString(messageRes)
                        )
                    }
                    seekTo(
                        positionMs = userSkipPositionMs,
                        commandSource = PlaybackCommandSource.LOCAL_SAFETY
                    )
                    AudioPlayerService.refreshPlaybackWidgetAfterSeekFromActiveService(
                        reason = "bili_video_auto_skip"
                    )
                    delay(updateIntervalMs)
                    continue
                }
            }
            // 长录音（如超过 10 分钟的古典乐章）起播时预热的下一首链接可能已过期，在临近尾声时刷新预取
            if (durationMs > 90_000L && durationMs - positionMs in 1L..45_000L) {
                prefetchNextGenericTrackUrl()
            }
            maybePersistPlaybackProgress(positionMs)
            maybePersistLongFormPlaybackProgress(positionMs)
            val nowElapsedRealtimeMs = SystemClock.elapsedRealtime()
            if (
                lastStatsUpdateAtMs == 0L ||
                nowElapsedRealtimeMs - lastStatsUpdateAtMs >= PLAYBACK_PROGRESS_STATS_UPDATE_INTERVAL_MS
            ) {
                lastStatsUpdateAtMs = nowElapsedRealtimeMs
                val progressStatsSnapshot = consumePlaybackStatsProgress(positionMs)
                if (progressStatsSnapshot != null) {
                    markTrackEndHandledForStatsFallback()
                }
                persistPlaybackStatsSnapshotAsync(progressStatsSnapshot)
                maybePersistPlaybackStatsProgress()
            }
            if (
                shouldSuspendBackgroundProgressPolling(
                    classicalLowPowerEnabled = moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled,
                    playbackProgressAdvanceReported = playbackProgressAdvanceReported,
                    interactiveNowPlayingVisible = interactiveNowPlayingVisible,
                    realtimeExternalLyricsActive = externalLyricsActive,
                    hasActiveSkipChecks = hasCustomSkipIntervals,
                    listenTogetherActive = listenTogetherActive,
                    repeatOneEnabled = repeatModeSetting == Player.REPEAT_MODE_ONE
                )
            ) {
                NPLogger.d(
                    "NERI-PlayerManager",
                    "suspend background progress polling (event-driven idle): song=${activeSong?.name}"
                )
                break
            }
            delay(updateIntervalMs)
        }
    }
}

internal fun PlayerManager.restartProgressUpdatesForCadenceChange() {
    progressJob?.cancel()
    progressJob = null
    startProgressUpdates()
}

internal fun PlayerManager.stopProgressUpdatesImpl() {
    if (progressJob?.isActive == true) {
        NPLogger.d(
            "NERI-PlayerManager",
            "stopProgressUpdates: currentSong=${_currentSongFlow.value?.name}, currentPosition=${_playbackPositionMs.value}"
        )
    }
    progressJob?.cancel()
    progressJob = null
    resetPlaybackRuntimeWatchdog(reason = "progress_updates_stopped")
}

private fun PlayerManager.maybePersistPlaybackProgress(positionMs: Long) {
    if (currentPlaylist.isEmpty()) return
    if (!shouldResumePlaybackSnapshot()) return
    val now = SystemClock.elapsedRealtime()
    if (now - lastStatePersistAtMs < STATE_PERSIST_INTERVAL_MS) return
    lastStatePersistAtMs = now
    NPLogger.d(
        "NERI-PlayerManager",
        "maybePersistPlaybackProgress(): positionMs=$positionMs, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, song=${_currentSongFlow.value?.name}"
    )
    scheduleStatePersist(positionMs = positionMs, shouldResumePlayback = true)
}

private fun PlayerManager.maybePersistLongFormPlaybackProgress(positionMs: Long) {
    val song = _currentSongFlow.value ?: return
    val durationMs = maxOf(song.durationMs, _playbackDurationMs.value)
    if (!rememberLongFormPlaybackProgressEnabled) return
    if (durationMs < LONG_FORM_PLAYBACK_MIN_DURATION_MS) return
    val now = SystemClock.elapsedRealtime()
    if (now - lastLongFormPlaybackProgressPersistAtMs < STATE_PERSIST_INTERVAL_MS) return
    lastLongFormPlaybackProgressPersistAtMs = now
    persistLongFormPlaybackProgress(
        song = song,
        positionMs = positionMs,
        durationMs = durationMs,
        periodic = true
    )
}

private fun PlayerManager.consumePlaybackStatsProgress(positionMs: Long): PlaybackStatsSnapshot? {
    return synchronized(playbackStatsTracker) {
        playbackStatsTracker.onPlaybackProgress(positionMs)
    }
}

private fun PlayerManager.maybePersistPlaybackStatsProgress() {
    val snapshot = synchronized(playbackStatsTracker) {
        if (playbackStatsTracker.shouldFlushPeriodically()) {
            playbackStatsTracker.flushPeriodic()
        } else {
            null
        }
    }
    persistPlaybackStatsSnapshotAsync(snapshot)
}

internal fun PlayerManager.stopPlaybackPreservingQueueImpl(clearMediaUrl: Boolean = false) {
    NPLogger.d(
        "NERI-PlayerManager",
        "stopPlaybackPreservingQueue(): clearMediaUrl=$clearMediaUrl, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, currentSong=${_currentSongFlow.value?.name}, mediaUrlPresent=${!_currentMediaUrl.value.isNullOrBlank()}, stack=[${debugStackHint()}]"
    )
    cancelPendingPauseRequest(resetVolumeToFull = true)
    clearCallInterruptedPlaybackState("stop_playback_preserving_queue", clearOutputResetPending = true)
    clearPlaybackDemandCacheKey(reason = "stop_playback_preserving_queue")
    playbackRequestToken += 1
    playJob?.cancel()
    playJob = null
    pendingMediaLoadActive = false
    cancelPlaybackStartupWatchdog(reason = "stop_playback_preserving_queue")
    clearActivePlaybackCandidates()
    currentYouTubePrefetchJob?.cancel()
    currentYouTubePrefetchJob = null
    currentYouTubePrefetchVideoIds = emptySet()
    lastHandledTrackEndKey = null
    updateResumePlaybackRequested(false)
    PlaybackTransitionWakeLock.release(
        playbackRequestToken,
        "stop_playback_preserving_queue"
    )
    lastAutoTrackAdvanceAtMs = 0L
    stopProgressUpdates()
    cancelVolumeFade(resetToFull = true)
    clearAudioRouteMuteSuppression(reason = "stop_playback_preserving_queue")
    persistCurrentLongFormPlaybackProgress()
    syncPlaybackStatsPlayingState(
        playing = false,
        reason = "stop_playback_preserving_queue"
    )
    runCatching { player.stop() }
    runCatching { player.clearMediaItems() }
    _isPlayingFlow.value = false
    _playWhenReadyFlow.value = false
    _playerPlaybackStateFlow.value = Player.STATE_IDLE
    clearPendingSeekPosition()
    _playbackPositionMs.value = 0L
    if (currentPlaylist.isEmpty()) {
        currentIndex = -1
        setCurrentSongForPlayback(null)
        _currentMediaUrl.value = null
        _currentPlaybackAudioInfo.value = null
        currentMediaUrlResolvedAtMs = 0L
    } else {
        currentIndex = currentIndex.coerceIn(0, currentPlaylist.lastIndex)
        setCurrentSongForPlayback(currentPlaylist.getOrNull(currentIndex))
        if (clearMediaUrl) {
            _currentMediaUrl.value = null
            _currentPlaybackAudioInfo.value = null
            currentMediaUrlResolvedAtMs = 0L
        }
    }
    consecutivePlayFailures = 0
    NPLogger.d(
        "NERI-PlayerManager",
        "stopPlaybackPreservingQueue(): completed, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, retainedSong=${_currentSongFlow.value?.name}, mediaUrlPresent=${!_currentMediaUrl.value.isNullOrBlank()}"
    )
    scheduleStatePersist(debounceMs = if (currentPlaylist.isEmpty()) 0L else PlayerManager.STATE_PERSIST_DEBOUNCE_MS)
}

internal fun PlayerManager.stopPlaybackImmediatelyImpl(
    reason: String,
    forcePersist: Boolean = true
) {
    pauseImpl(
        forcePersist = forcePersist,
        commandSource = PlaybackCommandSource.LOCAL_SAFETY,
        allowFadeOut = false,
        debugReason = reason,
        flushPlayerOutput = true,
    )
}
