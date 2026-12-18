package moe.ouom.neriplayer.core.player.download

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class BiliAudioDownloadRangeTest {
    private fun request(host: String = "upos-sz-mirrorcosov.bilivideo.com"): Request =
        Request.Builder().url("https://$host/audio.m4s").build()

    @Test
    fun `only trusted Bilibili download domains receive the initial range`() {
        for (host in listOf("upos-sz-mirrorcosov.bilivideo.com", "video.bilivideo.cn", "cdn.mountaintoys.cn")) {
            assertEquals("bytes=0-", request(host).withBiliDownloadInitialRange().header("Range"))
        }
        for (host in listOf("bilivideo.com.example.net", "fakebilivideo.com", "upos-example.net", "cdn.akamaized.net")) {
            assertNull(request(host).withBiliDownloadInitialRange().header("Range"))
        }
    }

    @Test
    fun `adding range preserves existing credentials and does not create any`() {
        val original = request()
        assertNull(original.withBiliDownloadInitialRange().header("Cookie"))
        val authenticated = original.newBuilder().header("Cookie", "test=only").build()
        val ranged = authenticated.withBiliDownloadInitialRange()
        assertEquals(original.url, ranged.url)
        assertEquals("test=only", ranged.header("Cookie"))
    }

    @Test
    fun `existing explicit range is not replaced`() {
        val original = request().newBuilder().header("Range", "bytes=100-").build()
        assertSame(original, original.withBiliDownloadInitialRange())
    }

    @Test
    fun `a complete initial 206 uses the total while an ignored range stays a 200`() {
        val original = request().withBiliDownloadInitialRange()
        response(original, 206, "bytes 0-149/150", 150).use {
            assertEquals(150L, original.biliDownloadRangeTotalOrNull(it, expectedStart = 0L))
        }
        response(original, 200, null, 150).use {
            assertNull(original.biliDownloadRangeTotalOrNull(it, expectedStart = 0L))
            assertNull(original.biliDownloadRangeTotalOrNull(it, expectedStart = 100L))
        }
    }

    @Test
    fun `a resumed 206 must begin at the saved offset not zero`() {
        val original = request().withBiliDownloadInitialRange()
        val resumed = original.newBuilder().header("Range", "bytes=100-").build()
        response(resumed, 206, "bytes 100-149/150", 50).use {
            assertEquals(150L, original.biliDownloadRangeTotalOrNull(it, expectedStart = 100L))
        }
        response(resumed, 206, "bytes 0-149/150", 150).use {
            assertThrows(IOException::class.java) {
                original.biliDownloadRangeTotalOrNull(it, expectedStart = 100L)
            }
        }
    }

    @Test
    fun `missing malformed short and contradictory 206 responses cannot finish a download`() {
        val original = request().withBiliDownloadInitialRange()
        for ((header, bytes) in listOf(
            null to 150,
            "bytes 1-149/150" to 149,
            "bytes 0-99/150" to 100,
            "bytes 0-149/*" to 150,
            "bytes 0-150/150" to 151,
            "bytes 0-149/150" to 149
        )) {
            response(original, 206, header, bytes).use {
                assertThrows(header, IOException::class.java) {
                    original.biliDownloadRangeTotalOrNull(it, expectedStart = 0L)
                }
            }
        }
    }

    @Test
    fun `the direct transfer validation is untouched for an unrelated host`() {
        val original = request("example.net")
        response(original, 206, null, 50).use {
            assertNull(original.biliDownloadRangeTotalOrNull(it, expectedStart = 100L))
        }
    }

    private fun response(request: Request, code: Int, range: String?, bodyBytes: Int): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .apply { if (range != null) header("Content-Range", range) }
            .body(ByteArray(bodyBytes).toResponseBody())
            .build()
}
