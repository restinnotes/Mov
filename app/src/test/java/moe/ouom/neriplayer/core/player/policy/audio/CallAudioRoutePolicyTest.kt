package moe.ouom.neriplayer.core.player.policy.audio

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAudioRoutePolicyTest {

    @Test
    fun `call audio mode detects cellular and voip call modes`() {
        assertFalse(isCallAudioMode(AudioManager.MODE_NORMAL))
        assertTrue(isCallAudioMode(AudioManager.MODE_RINGTONE))
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_CALL))
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(isCallAudioMode(4)) // MODE_CALL_SCREENING
        assertTrue(isCallAudioMode(5)) // MODE_CALL_REDIRECT
        assertTrue(isCallAudioMode(6)) // MODE_COMMUNICATION_REDIRECT
    }

    @Test
    fun `entering call mode releases even paused open audio output or native usb handle`() {
        // Paused compressed offload / AudioTrack still open (not IDLE) must be released
        assertTrue(
            shouldReleaseAudioOutputForCallMode(
                hasCurrentMediaItem = true,
                playerPlaybackStateIdle = false,
                usbExclusiveNativeOpen = false
            )
        )
        // Open native USB session must be released even if player is IDLE
        assertTrue(
            shouldReleaseAudioOutputForCallMode(
                hasCurrentMediaItem = false,
                playerPlaybackStateIdle = true,
                usbExclusiveNativeOpen = true
            )
        )
        // Already idle with no native USB handle needs nothing
        assertFalse(
            shouldReleaseAudioOutputForCallMode(
                hasCurrentMediaItem = true,
                playerPlaybackStateIdle = true,
                usbExclusiveNativeOpen = false
            )
        )
        assertFalse(
            shouldReleaseAudioOutputForCallMode(
                hasCurrentMediaItem = false,
                playerPlaybackStateIdle = false,
                usbExclusiveNativeOpen = false
            )
        )
    }

    @Test
    fun `post call auto resume respects prior play state and wired headset safety`() {
        // Playing on wired headset before call and headset still connected after call -> resume
        assertTrue(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = false,
                songIdentityMatches = true,
                callAudioModeStillActive = false
            )
        )
        // Playing on speaker before call and still on speaker -> resume
        assertTrue(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = false,
                currentRouteIsBuiltinSpeaker = true,
                songIdentityMatches = true,
                callAudioModeStillActive = false
            )
        )
        // Headset unplugged during call -> never auto-resume on speaker
        assertFalse(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = true,
                songIdentityMatches = true,
                callAudioModeStillActive = false
            )
        )
        // Already paused before call -> stay paused after call
        assertFalse(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = false,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = false,
                songIdentityMatches = true,
                callAudioModeStillActive = false
            )
        )
        // Still in call or switched songs or mixed playback -> do not auto-resume
        assertFalse(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = false,
                songIdentityMatches = true,
                callAudioModeStillActive = true
            )
        )
        assertFalse(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = false,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = false,
                songIdentityMatches = false,
                callAudioModeStillActive = false
            )
        )
        assertFalse(
            shouldAutoResumePlaybackAfterCall(
                wasActivelyPlayingBeforeCall = true,
                allowMixedPlaybackEnabled = true,
                interruptedRouteWasHeadsetLike = true,
                currentRouteIsBuiltinSpeaker = false,
                songIdentityMatches = true,
                callAudioModeStillActive = false
            )
        )
    }

    @Test
    fun `play after call re-prepares stopped media or rebuilds stale prepared output`() {
        assertTrue(
            shouldRePrepareStoppedMediaAfterCall(
                hasCallInterruptedState = true,
                songIdentityMatches = true,
                hasCurrentMediaItem = true,
                isPreparedInPlayer = false
            )
        )
        assertFalse(
            shouldRePrepareStoppedMediaAfterCall(
                hasCallInterruptedState = true,
                songIdentityMatches = false,
                hasCurrentMediaItem = true,
                isPreparedInPlayer = false
            )
        )
        assertTrue(
            shouldRebuildAudioOutputOnPlayAfterCall(
                callAudioOutputResetPending = true,
                isPreparedInPlayer = true,
                hasCurrentMediaItem = true
            )
        )
        assertFalse(
            shouldRebuildAudioOutputOnPlayAfterCall(
                callAudioOutputResetPending = false,
                isPreparedInPlayer = true,
                hasCurrentMediaItem = true
            )
        )
    }
}
