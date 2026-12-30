package moe.ouom.neriplayer.core.player

import moe.ouom.neriplayer.core.player.resolver.netease.NeteasePlaybackResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteasePlaybackResponseParserTest {

    @Test
    fun parsePlayback_marksNoPermissionWhenUrlIsJsonNull() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": null,
                "code": 404,
                "fee": 0,
                "freeTrialPrivilege": {
                  "cannotListenReason": 1
                }
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(raw, originalDurationMs = 180_000L)

        assertTrue(result is NeteasePlaybackResponseParser.PlaybackResult.Failure)
        assertEquals(
            NeteasePlaybackResponseParser.FailureReason.NO_PERMISSION,
            (result as NeteasePlaybackResponseParser.PlaybackResult.Failure).reason
        )
    }

    @Test
    fun parsePlayback_marksPreviewWhenOnlyClipIsPlayable() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": "http://m801.music.126.net/demo.mp3",
                "type": "mp3",
                "time": 30040,
                "freeTrialInfo": {
                  "fragmentType": 6
                }
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(raw, originalDurationMs = 171_111L)

        assertTrue(result is NeteasePlaybackResponseParser.PlaybackResult.Success)
        assertEquals(
            NeteasePlaybackResponseParser.Notice.PREVIEW_CLIP,
            (result as NeteasePlaybackResponseParser.PlaybackResult.Success).notice
        )
    }

    @Test
    fun parsePlayback_marksPreviewWhenFreeTrialInfoExistsEvenForShortSong() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": "http://m801.music.126.net/demo.mp3",
                "type": "mp3",
                "time": 30040,
                "freeTrialInfo": {
                  "fragmentType": 6
                }
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(raw, originalDurationMs = 30_000L)

        assertTrue(result is NeteasePlaybackResponseParser.PlaybackResult.Success)
        assertEquals(
            NeteasePlaybackResponseParser.Notice.PREVIEW_CLIP,
            (result as NeteasePlaybackResponseParser.PlaybackResult.Success).notice
        )
    }

    @Test
    fun parsePlayback_marksPreviewWhenPlayableClipIsTwentySomethingSeconds() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": "http://m702.music.126.net/demo.mp3",
                "type": "MP3",
                "time": 26984,
                "freeTrialInfo": {
                  "fragmentType": 1017,
                  "start": 1,
                  "end": 28
                }
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(raw, originalDurationMs = 180_000L)

        assertTrue(result is NeteasePlaybackResponseParser.PlaybackResult.Success)
        assertEquals(
            NeteasePlaybackResponseParser.Notice.PREVIEW_CLIP,
            (result as NeteasePlaybackResponseParser.PlaybackResult.Success).notice
        )
    }

    @Test
    fun parseDownloadInfo_rejectsLiteralNullUrl() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": "null",
                "type": "mp3"
              }]
            }
        """.trimIndent()

        assertNull(NeteasePlaybackResponseParser.parseDownloadInfo(raw))
    }

    @Test
    fun parseDownloadInfo_flagsPreviewClipFromFreeTrialInfo() {
        val previewRaw = """
            {
              "code": 200,
              "data": [{
                "url": "https://m701.music.126.net/trial.mp3",
                "type": "mp3",
                "freeTrialInfo": {"start": 0, "end": 30}
              }]
            }
        """.trimIndent()
        val fullRaw = """
            {
              "code": 200,
              "data": [{
                "url": "https://m701.music.126.net/full.mp3",
                "type": "mp3",
                "freeTrialInfo": null
              }]
            }
        """.trimIndent()

        val preview = NeteasePlaybackResponseParser.parseDownloadInfo(previewRaw)
        val full = NeteasePlaybackResponseParser.parseDownloadInfo(fullRaw)
        assertTrue(preview != null && preview.isPreview)
        assertTrue(full != null && !full.isPreview)
    }

    @Test
    fun parsePlayback_treatsCode404AsRestrictedResource() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": null,
                "code": 404,
                "fee": 0
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(raw, originalDurationMs = 240_000L)

        assertTrue(result is NeteasePlaybackResponseParser.PlaybackResult.Failure)
        assertEquals(
            NeteasePlaybackResponseParser.FailureReason.NO_PERMISSION,
            (result as NeteasePlaybackResponseParser.PlaybackResult.Failure).reason
        )
    }

    @Test
    fun parsePlaybackAndDownload_rejectNonMediaUrlValues() {
        for (value in listOf("{}", "123", "\"content://private/episode\"", "\"//example.test/audio\"", "\"https://name@example.test/audio\"")) {
            val raw = """{"code":200,"data":[{"url":$value}]}"""
            assertTrue(NeteasePlaybackResponseParser.parsePlayback(raw, 180_000L) is
                NeteasePlaybackResponseParser.PlaybackResult.Failure)
            assertNull(NeteasePlaybackResponseParser.parseDownloadInfo(raw))
        }
    }

    @Test
    fun parsePlayback_readsServerReportedLevelAndBitrate() {
        val raw = """
            {
              "code": 200,
              "data": [{
                "url": "https://m701.music.126.net/full.mp3",
                "type": "mp3",
                "level": "exhigh",
                "br": 320000,
                "size": 7200000
              }]
            }
        """.trimIndent()

        val result = NeteasePlaybackResponseParser.parsePlayback(
            raw,
            originalDurationMs = 180_000L
        ) as NeteasePlaybackResponseParser.PlaybackResult.Success

        assertEquals("exhigh", result.level)
        assertEquals(320, result.bitrateKbps)
        assertEquals(7_200_000L, result.contentLength)
    }
}
