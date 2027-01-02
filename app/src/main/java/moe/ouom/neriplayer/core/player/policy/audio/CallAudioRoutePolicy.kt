package moe.ouom.neriplayer.core.player.policy.audio

import android.media.AudioManager

internal const val CALL_AUDIO_POST_END_SETTLE_DELAY_MS = 450L

private const val AUDIO_MODE_CALL_SCREENING = 4
private const val AUDIO_MODE_CALL_REDIRECT = 5
private const val AUDIO_MODE_COMMUNICATION_REDIRECT = 6

internal data class CallInterruptedPlaybackState(
    val songKey: String?,
    val mediaItemIndex: Int,
    val positionMs: Long,
    val shouldAutoResume: Boolean,
    val interruptedRouteWasHeadsetLike: Boolean
)

internal fun isCallAudioMode(audioMode: Int): Boolean {
    return when (audioMode) {
        AudioManager.MODE_RINGTONE,
        AudioManager.MODE_IN_CALL,
        AudioManager.MODE_IN_COMMUNICATION,
        AUDIO_MODE_CALL_SCREENING,
        AUDIO_MODE_CALL_REDIRECT,
        AUDIO_MODE_COMMUNICATION_REDIRECT -> true
        else -> false
    }
}

internal fun shouldReleaseAudioOutputForCallMode(
    hasCurrentMediaItem: Boolean,
    playerPlaybackStateIdle: Boolean,
    usbExclusiveNativeOpen: Boolean
): Boolean {
    return (hasCurrentMediaItem && !playerPlaybackStateIdle) || usbExclusiveNativeOpen
}

internal fun shouldAutoResumePlaybackAfterCall(
    wasActivelyPlayingBeforeCall: Boolean,
    allowMixedPlaybackEnabled: Boolean,
    interruptedRouteWasHeadsetLike: Boolean,
    currentRouteIsBuiltinSpeaker: Boolean,
    songIdentityMatches: Boolean,
    callAudioModeStillActive: Boolean
): Boolean {
    if (callAudioModeStillActive) return false
    if (!wasActivelyPlayingBeforeCall) return false
    if (allowMixedPlaybackEnabled) return false
    if (!songIdentityMatches) return false
    if (interruptedRouteWasHeadsetLike && currentRouteIsBuiltinSpeaker) return false
    return true
}

internal fun shouldRebuildAudioOutputOnPlayAfterCall(
    callAudioOutputResetPending: Boolean,
    isPreparedInPlayer: Boolean,
    hasCurrentMediaItem: Boolean
): Boolean {
    return callAudioOutputResetPending && hasCurrentMediaItem && isPreparedInPlayer
}

internal fun shouldRePrepareStoppedMediaAfterCall(
    hasCallInterruptedState: Boolean,
    songIdentityMatches: Boolean,
    hasCurrentMediaItem: Boolean,
    isPreparedInPlayer: Boolean
): Boolean {
    return hasCallInterruptedState &&
        songIdentityMatches &&
        hasCurrentMediaItem &&
        !isPreparedInPlayer
}
