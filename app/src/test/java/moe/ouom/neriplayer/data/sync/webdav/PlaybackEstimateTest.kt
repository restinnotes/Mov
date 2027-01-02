package moe.ouom.neriplayer.data.sync.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackEstimateTest {
    @Test fun estimatesLivePlaybackOnly() {
        val live = estimatePlayback(true, 10000, 0, 1.5, 10000)
        assertEquals(25000L, live.positionMs)
        assertEquals(22000L, live.resumeMs)
        assertEquals(12000L, estimatePlayback(true, 10000, 12000, 1.5, 10000).positionMs)
        assertEquals(10000L, estimatePlayback(false, 10000, 0, 1.5, 2000).resumeMs)
        assertEquals(PlaybackEstimate(false, 10000), estimatePlayback(true, 10000, 0, 1.5, 90000))
        assertEquals(0L, estimatePlayback(true, 500, 0, 1.5, 0).resumeMs)
    }

    @Test fun sanitizesHandoffCoverUrl() {
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/demo.jpg",
            sanitizeHandoffCoverUrl("  https://i0.hdslb.com/bfs/archive/demo.jpg  ")
        )
        assertEquals(
            "http://p1.music.126.net/demo.jpg",
            sanitizeHandoffCoverUrl("http://p1.music.126.net/demo.jpg")
        )
        assertNull(sanitizeHandoffCoverUrl(""))
        assertNull(sanitizeHandoffCoverUrl("file:///storage/emulated/0/cover.jpg"))
        assertNull(sanitizeHandoffCoverUrl("content://media/external/audio/albumart/1"))
        assertNull(sanitizeHandoffCoverUrl("data:image/png;base64,AAAA"))
        assertNull(sanitizeHandoffCoverUrl("https://a.test/" + "x".repeat(HANDOFF_COVER_URL_MAX_LENGTH)))
    }
}
