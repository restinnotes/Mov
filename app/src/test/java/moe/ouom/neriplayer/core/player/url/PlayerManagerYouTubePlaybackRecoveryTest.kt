@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package moe.ouom.neriplayer.core.player.url

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.watchdog.resolveYouTubeStartupStallRecoveryStrategy
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerManagerYouTubePlaybackRecoveryTest {

    @Test
    fun `repeated format failures refresh once per playback request`() {
        val error = playbackError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
        assertTrue(shouldAllowMediaFormatRefresh(error, 5L, null))
        assertFalse(shouldAllowMediaFormatRefresh(error, 5L, 5L))
        assertTrue(shouldAllowMediaFormatRefresh(error, 6L, 5L))
        assertTrue(shouldAllowMediaFormatRefresh(
            playbackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT), 5L, 5L
        ))
    }

    @Test
    fun `youtube playback keeps opus primary cache key separate from m4a recovery`() {
        assertEquals(
            "ytmusic-fbvvS8e1KgI-very_high",
            PlayerManager.computeYouTubeCacheKey(
                videoId = "fbvvS8e1KgI",
                preferredQuality = "very_high",
                preferM4a = false
            )
        )
    }

    @Test
    fun `remote decoder failure uses high quality m4a recovery`() {
        val strategy = resolveYouTubePlaybackRecoveryStrategy(
            error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED),
            isOfflineCache = false
        )

        assertEquals("high", strategy?.preferredQualityOverride)
        assertTrue(strategy?.requireDirect == true)
        assertTrue(strategy?.preferM4a == true)
    }

    @Test
    fun `offline youtube cache error always attempts recovery`() {
        val shouldRecover = shouldAttemptYouTubePlaybackRecovery(
            error = playbackError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED),
            isOfflineCache = true
        )

        assertTrue(shouldRecover)
    }

    @Test
    fun `remote audio track error does not force youtube stream recovery`() {
        val strategy = resolveYouTubePlaybackRecoveryStrategy(
            error = playbackError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED),
            isOfflineCache = false
        )

        assertNull(strategy)
    }

    @Test
    fun `non youtube song does not receive youtube recovery strategy`() {
        val strategy = PlayerManager.youtubePlaybackRecoveryStrategyForError(
            error = playbackError(PlaybackException.ERROR_CODE_DECODING_FAILED),
            song = song(mediaUri = null),
            isOfflineCache = false
        )

        assertNull(strategy)
    }

    @Test
    fun `offline cache key is extracted from synthetic cache url`() {
        assertEquals(
            "ytmusic-fbvvS8e1KgI-very_high-m4a",
            offlineCacheKeyFromUrl("http://offline.cache/ytmusic-fbvvS8e1KgI-very_high-m4a")
        )
        assertNull(offlineCacheKeyFromUrl("https://example.com/audio.m4a"))
    }

    @Test
    fun `youtube recovery cache key uses stable m4a namespace`() {
        assertEquals(
            "ytmusic-fbvvS8e1KgI-very_high-stable-m4a",
            PlayerManager.computeYouTubeCacheKey(
                videoId = "fbvvS8e1KgI",
                preferredQuality = "very_high",
                preferM4a = true
            )
        )
    }

    private fun playbackError(errorCode: Int): PlaybackException {
        return PlaybackException("test", null, errorCode)
    }

    private fun song(mediaUri: String?): SongItem {
        return SongItem(
            id = 1L,
            name = "song",
            artist = "artist",
            album = "album",
            albumId = 1L,
            durationMs = 223_041L,
            coverUrl = null,
            mediaUri = mediaUri
        )
    }

    @Test
    fun `bad http status recovery stops forcing a direct stream`() {
        // 机房出口上 googlevideo 常年拒直链，继续强制直链只会拿回同一条 403
        val firstStrategy = resolveYouTubePlaybackRecoveryStrategy(
            error = playbackError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
            isOfflineCache = false,
            priorErrorRecoveryAttempts = 0
        )
        assertFalse(firstStrategy!!.requireDirect)
        assertFalse(firstStrategy.allowUnverifiedDirectFallback)
        assertFalse(firstStrategy.avoidDirect)

        val secondStrategy = resolveYouTubePlaybackRecoveryStrategy(
            error = playbackError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
            isOfflineCache = false,
            priorErrorRecoveryAttempts = 1
        )
        assertFalse(secondStrategy!!.requireDirect)
        assertFalse(secondStrategy.allowUnverifiedDirectFallback)
        assertTrue(secondStrategy.avoidDirect)
    }

    @Test
    fun `player error url refresh stops after bounded attempts per playback request`() {
        assertTrue(shouldAllowPlayerErrorUrlRefresh(0))
        assertTrue(shouldAllowPlayerErrorUrlRefresh(1))
        assertFalse(shouldAllowPlayerErrorUrlRefresh(PlayerManager.MAX_PLAYER_ERROR_REFRESH_ATTEMPTS))
        assertFalse(shouldAllowPlayerErrorUrlRefresh(PlayerManager.MAX_PLAYER_ERROR_REFRESH_ATTEMPTS + 1))
    }

    @Test
    fun `startup stall recovery escalates from strict fallback to avoiding direct streams`() {
        assertNull(resolveYouTubeStartupStallRecoveryStrategy(0))

        val firstStall = resolveYouTubeStartupStallRecoveryStrategy(1)!!
        assertFalse(firstStall.requireDirect)
        assertFalse(firstStall.allowUnverifiedDirectFallback)
        assertFalse(firstStall.avoidDirect)

        val secondStall = resolveYouTubeStartupStallRecoveryStrategy(2)!!
        assertFalse(secondStall.requireDirect)
        assertFalse(secondStall.allowUnverifiedDirectFallback)
        assertTrue(secondStall.avoidDirect)
    }

    @Test
    fun `container failure still recovers through a direct stream`() {
        val strategy = resolveYouTubePlaybackRecoveryStrategy(
            error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED),
            isOfflineCache = false
        )
        assertTrue(strategy!!.requireDirect)
    }

    @Test
    fun `offline audio failure refreshes without deleting the cache`() {
        val error = playbackError(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)
        assertTrue(
            shouldAttemptCachedPlaybackRepair(
                error = error,
                isOfflineCache = true,
                isYouTubeTrack = false,
                isLocalSong = false
            )
        )
        assertFalse(
            shouldInvalidateCachedResourceForPlaybackRecovery(
                error = error
            )
        )
    }

    @Test
    fun `transient cross-ocean network errors keep already-downloaded cache`() {
        val transientCodes = listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT
        )
        for (code in transientCodes) {
            val error = playbackError(code)
            assertTrue(
                "code=$code should still attempt repair",
                shouldAttemptCachedPlaybackRepair(
                    error = error,
                    isOfflineCache = false,
                    isYouTubeTrack = false,
                    isLocalSong = false
                )
            )
            assertFalse(
                "code=$code must not delete downloaded cache",
                shouldInvalidateCachedResourceForPlaybackRecovery(error)
            )
            assertTrue(
                "code=$code is transient",
                shouldPreserveCacheOnTransientNetworkError(error)
            )
        }
    }

    @Test
    fun `http status and content errors still invalidate a bad cache entry`() {
        val invalidatingCodes = listOf(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
        )
        for (code in invalidatingCodes) {
            val error = playbackError(code)
            assertTrue(
                "code=$code should invalidate",
                shouldInvalidateCachedResourceForPlaybackRecovery(error)
            )
            assertFalse(
                "code=$code is not transient",
                shouldPreserveCacheOnTransientNetworkError(error)
            )
        }
    }

    @Test
    fun `proven-bad remote bytes attempt repair and invalidate the poisoned key`() {
        val badBytesCodes = listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED
        )
        for (code in badBytesCodes) {
            val error = playbackError(code)
            assertTrue(
                "code=$code is proven-bad bytes",
                isProvenBadRemoteMediaBytes(error)
            )
            assertTrue(
                "code=$code should attempt repair on remote tracks",
                shouldAttemptCachedPlaybackRepair(
                    error = error,
                    isOfflineCache = false,
                    isYouTubeTrack = false,
                    isLocalSong = false
                )
            )
            assertTrue(
                "code=$code must invalidate the poisoned cache key",
                shouldInvalidateCachedResourceForPlaybackRecovery(error)
            )
            assertFalse(
                "code=$code is not transient network jitter",
                shouldPreserveCacheOnTransientNetworkError(error)
            )
        }
    }

    @Test
    fun `transient timeout retries the same cache entry instead of discarding it`() {
        val error = playbackError(PlaybackException.ERROR_CODE_TIMEOUT)
        assertTrue(
            shouldAttemptCachedPlaybackRepair(
                error = error,
                isOfflineCache = false,
                isYouTubeTrack = false,
                isLocalSong = false
            )
        )
        assertFalse(
            shouldInvalidateCachedResourceForPlaybackRecovery(
                error = error
            )
        )
    }

    @Test
    fun `local media does not trigger remote cache repair`() {
        assertFalse(
            shouldAttemptCachedPlaybackRepair(
                error = playbackError(PlaybackException.ERROR_CODE_TIMEOUT),
                isOfflineCache = false,
                isYouTubeTrack = false,
                isLocalSong = true
            )
        )
    }

    @Test
    fun `remote decoder failure retries with a fresh cache key after proven-bad bytes`() {
        val error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)

        assertTrue(
            shouldAttemptCachedPlaybackRepair(
                error = error,
                isOfflineCache = false,
                isYouTubeTrack = false,
                isLocalSong = false
            )
        )
        assertTrue(
            shouldInvalidateCachedResourceForPlaybackRecovery(
                error = error
            )
        )
    }

    @Test
    fun `remote parsing failure retries with a fresh cache key after proven-bad bytes`() {
        val error = playbackError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)

        assertTrue(
            shouldAttemptCachedPlaybackRepair(
                error = error,
                isOfflineCache = false,
                isYouTubeTrack = false,
                isLocalSong = false
            )
        )
        assertTrue(
            shouldInvalidateCachedResourceForPlaybackRecovery(
                error = error
            )
        )
    }

    @Test
    fun `youtube format recovery also drops the poisoned cache key`() {
        val error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)

        assertTrue(
            shouldAttemptCachedPlaybackRepair(
                error = error,
                isOfflineCache = false,
                isYouTubeTrack = true,
                isLocalSong = false
            )
        )
        assertTrue(
            shouldInvalidateCachedResourceForPlaybackRecovery(
                error = error
            )
        )
        assertTrue(
            shouldInvalidateCacheAfterPlaybackFailure(
                shouldInvalidateCache = shouldInvalidateCachedResourceForPlaybackRecovery(error),
                isOfflineCache = false
            )
        )
    }

    @Test
    fun `transient remote network failure retries without invalidating cache`() {
        val error = playbackError(PlaybackException.ERROR_CODE_TIMEOUT)

        assertFalse(
            shouldInvalidateCachedResourceForPlaybackRecovery(error)
        )
        assertFalse(
            shouldInvalidateCacheAfterPlaybackFailure(
                shouldInvalidateCache = shouldInvalidateCachedResourceForPlaybackRecovery(error),
                isOfflineCache = false
            )
        )
    }

    @Test
    fun `offline cache failure never invalidates cache in final failure path`() {
        assertFalse(
            shouldInvalidateCacheAfterPlaybackFailure(
                shouldInvalidateCache = true,
                isOfflineCache = true
            )
        )
    }

    @Test
    fun `offline decoder error discards cache so recovery does not loop on damaged media`() {
        val error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)

        assertTrue(
            shouldInvalidateCacheForPlaybackRecovery(
                error = error,
                isOfflineCache = true
            )
        )
    }

    @Test
    fun `remote decoder error invalidates cache because bytes are proven bad`() {
        val error = playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)

        assertTrue(
            shouldInvalidateCacheForPlaybackRecovery(
                error = error,
                isOfflineCache = false
            )
        )
    }

    @Test
    fun `media3 stuck timeout does not discard cache`() {
        val error = PlaybackException(
            "test",
            StuckPlayerException(
                StuckPlayerException.STUCK_PLAYING_NOT_ENDING,
                60_000
            ),
            PlaybackException.ERROR_CODE_TIMEOUT
        )

        assertFalse(shouldInvalidateCachedResourceForPlaybackRecovery(error))
        assertFalse(shouldAttemptYouTubePlaybackRecovery(error, isOfflineCache = false))
        assertNull(resolveYouTubePlaybackRecoveryStrategy(error, isOfflineCache = false))
        assertTrue(shouldTreatPlaybackFailureAsTrackEnd(error))
        assertTrue(shouldAdvanceAfterStuckTrackEnd(error, playbackRequested = true))
        assertFalse(shouldAdvanceAfterStuckTrackEnd(error, playbackRequested = false))
    }

    @Test
    fun `buffering stall timeout also retries without discarding downloaded bytes`() {
        val error = PlaybackException(
            "test",
            StuckPlayerException(
                StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS,
                60_000
            ),
            PlaybackException.ERROR_CODE_TIMEOUT
        )

        assertFalse(shouldInvalidateCachedResourceForPlaybackRecovery(error))
        assertTrue(shouldAttemptYouTubePlaybackRecovery(error, isOfflineCache = false))
        assertFalse(shouldTreatPlaybackFailureAsTrackEnd(error))
    }
}
