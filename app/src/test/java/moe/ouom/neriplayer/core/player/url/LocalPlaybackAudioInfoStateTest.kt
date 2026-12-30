package moe.ouom.neriplayer.core.player.url

import moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.PlaybackAudioSource
import moe.ouom.neriplayer.core.player.model.mergeHydratedLocalPlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.mergeLocalPlaybackAudioInfoWithRemoteQuality
import moe.ouom.neriplayer.core.player.model.mergeSelectedPlaybackAudioInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalPlaybackAudioInfoStateTest {

    @Before
    fun setUp() {
        clearLocalPlaybackAudioInfoCache()
    }

    @After
    fun tearDown() {
        clearLocalPlaybackAudioInfoCache()
    }

    @Test
    fun mergePreservesBothRemoteQualityAndLocalCodecRegardlessOfOrdering() {
        val remotePrevious = PlaybackAudioInfo(
            source = PlaybackAudioSource.NETEASE,
            qualityKey = "lossless",
            qualityLabel = "Lossless"
        )
        val placeholderWithRemoteQuality = mergeLocalPlaybackAudioInfoWithRemoteQuality(
            localAudioInfo = placeholderLocalPlaybackAudioInfo(),
            previousAudioInfo = remotePrevious
        )!!
        val hydratedFlac = PlaybackAudioInfo(
            source = PlaybackAudioSource.LOCAL,
            codecLabel = "FLAC",
            mimeType = "audio/flac",
            bitrateKbps = 980,
            sampleRateHz = 44_100,
            bitDepth = 16,
            channelCount = 2
        )

        assertFalse(placeholderWithRemoteQuality.hasResolvedTrackDetails())
        assertTrue(hydratedFlac.hasResolvedTrackDetails())

        // Case 1: Late hydration after player mounted placeholder with remote quality
        val lateMerged = mergeHydratedLocalPlaybackAudioInfo(
            currentAudioInfo = placeholderWithRemoteQuality,
            hydratedLocalAudioInfo = hydratedFlac
        )
        assertEquals(PlaybackAudioSource.LOCAL, lateMerged.source)
        assertEquals("Lossless", lateMerged.qualityLabel)
        assertEquals("lossless", lateMerged.qualityKey)
        assertEquals("FLAC", lateMerged.codecLabel)
        assertEquals(44_100, lateMerged.sampleRateHz)
        assertEquals(16, lateMerged.bitDepth)

        // Case 2: Early hydration already present before player writes placeholder selectedAudioInfo
        val earlyMerged = mergeSelectedPlaybackAudioInfo(
            selectedAudioInfo = placeholderWithRemoteQuality,
            existingAudioInfo = hydratedFlac
        )!!
        assertEquals(PlaybackAudioSource.LOCAL, earlyMerged.source)
        assertEquals("Lossless", earlyMerged.qualityLabel)
        assertEquals("lossless", earlyMerged.qualityKey)
        assertEquals("FLAC", earlyMerged.codecLabel)
        assertEquals(44_100, earlyMerged.sampleRateHz)
        assertEquals(16, earlyMerged.bitDepth)
    }

    @Test
    fun mergePreservesNeteaseLocalFallbackFlag() {
        val mountedPlaceholder = placeholderLocalPlaybackAudioInfo().copy(
            isNeteaseLocalFallback = true,
            qualityKey = "hires",
            qualityLabel = "Hi-Res"
        )
        val hydrated = PlaybackAudioInfo(
            source = PlaybackAudioSource.LOCAL,
            codecLabel = "FLAC",
            sampleRateHz = 96_000,
            bitDepth = 24
        )
        val merged = mergeHydratedLocalPlaybackAudioInfo(mountedPlaceholder, hydrated)
        assertTrue(merged.isNeteaseLocalFallback)
        assertEquals("Hi-Res", merged.qualityLabel)
        assertEquals("FLAC", merged.codecLabel)
        assertEquals(96_000, merged.sampleRateHz)
        assertEquals(24, merged.bitDepth)
    }

    @Test
    fun localAudioInfoCacheInvalidatesWhenFileFingerprintChangesOrDisappears() {
        val fileUri = "file:///storage/emulated/0/Music/beethoven_op111.flac"
        var currentFingerprint: LocalAudioInfoFileFingerprint? =
            LocalAudioInfoFileFingerprint(sizeBytes = 10_000_000L, lastModifiedMs = 1_700_000_000L)
        val aacInfo = PlaybackAudioInfo(
            source = PlaybackAudioSource.LOCAL,
            codecLabel = "AAC",
            bitrateKbps = 256
        )

        putCachedLocalPlaybackAudioInfo(fileUri, aacInfo) { currentFingerprint }
        assertEquals(aacInfo, peekCachedLocalPlaybackAudioInfo(fileUri) { currentFingerprint })

        // File replaced at same path with FLAC (size changed) -> must miss and evict
        currentFingerprint = LocalAudioInfoFileFingerprint(sizeBytes = 38_000_000L, lastModifiedMs = 1_700_000_000L)
        assertNull(peekCachedLocalPlaybackAudioInfo(fileUri) { currentFingerprint })

        val flacInfo = PlaybackAudioInfo(
            source = PlaybackAudioSource.LOCAL,
            codecLabel = "FLAC",
            sampleRateHz = 96_000,
            bitDepth = 24
        )
        putCachedLocalPlaybackAudioInfo(fileUri, flacInfo) { currentFingerprint }
        assertEquals(flacInfo, peekCachedLocalPlaybackAudioInfo(fileUri) { currentFingerprint })

        // File rewritten with same size but newer mtime -> must miss
        currentFingerprint = LocalAudioInfoFileFingerprint(sizeBytes = 38_000_000L, lastModifiedMs = 1_700_005_000L)
        assertNull(peekCachedLocalPlaybackAudioInfo(fileUri) { currentFingerprint })

        // File deleted -> must miss
        putCachedLocalPlaybackAudioInfo(fileUri, flacInfo) { currentFingerprint }
        currentFingerprint = null
        assertNull(peekCachedLocalPlaybackAudioInfo(fileUri) { currentFingerprint })
    }

    @Test
    fun explicitInvalidationMatchesBothRawPathAndFileUriAndContentUri() {
        val rawPath = "/storage/emulated/0/Music/chopin_ballade.flac"
        val fileUri = "file://$rawPath"
        val fp = LocalAudioInfoFileFingerprint(sizeBytes = 20_000_000L, lastModifiedMs = 1_700_000_000L)
        val info = PlaybackAudioInfo(source = PlaybackAudioSource.LOCAL, codecLabel = "FLAC")

        putCachedLocalPlaybackAudioInfo(fileUri, info) { fp }
        assertEquals(info, peekCachedLocalPlaybackAudioInfo(rawPath) { fp })
        invalidateLocalPlaybackAudioInfoCache(rawPath)
        assertNull(peekCachedLocalPlaybackAudioInfo(fileUri) { fp })

        val contentUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2F1.flac"
        putCachedLocalPlaybackAudioInfo(contentUri, info)
        assertEquals(info, peekCachedLocalPlaybackAudioInfo(contentUri))
        invalidateLocalPlaybackAudioInfoCache(contentUri)
        assertNull(peekCachedLocalPlaybackAudioInfo(contentUri))
    }

    @Test
    fun lruCacheEvictsEldestEntryBeyond64Items() {
        for (i in 1..65) {
            putCachedLocalPlaybackAudioInfo(
                referenceOrUri = "content://media/audio/$i",
                audioInfo = PlaybackAudioInfo(
                    source = PlaybackAudioSource.LOCAL,
                    codecLabel = "FLAC",
                    bitrateKbps = i
                )
            )
        }
        assertNull(peekCachedLocalPlaybackAudioInfo("content://media/audio/1"))
        assertEquals(65, peekCachedLocalPlaybackAudioInfo("content://media/audio/65")?.bitrateKbps)
    }
}
