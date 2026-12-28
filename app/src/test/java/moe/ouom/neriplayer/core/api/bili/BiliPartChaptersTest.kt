package moe.ouom.neriplayer.core.api.bili

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BiliPartChaptersTest {
    @Test fun buschP2HasTenPublisherLabelsAndExactSeekAndShareTargets() {
        val fixture = javaClass.getResource("/bili/av1505384975-p2-chapters.json")!!.readText()
        val part = parseBiliPartChapters(JSONObject(fixture), 1505384975L, 1569848939L)
        assertEquals(listOf(0,415,928,1087,1425,1901,2094,2147,3054,3365).map { it * 1000L },
            part.chapters.map { it.startMs })
        assertEquals("No. 14 VI. & VII.", part.chapters.last().label)
        assertEquals("https://www.bilibili.com/video/av1505384975/?p=2&t=415", part.shareUrl(part.chapters[1]))
        assertEquals("https://www.bilibili.com/video/av1505384975/?p=2&t=0", part.shareUrl(part.chapters.first()))
    }

    @Test fun noFakeChaptersOrQueueDerivedPageNumbers() {
        val data = JSONObject("""{"aid":1,"cid":2,"view_points":[{"type":1,"from":9,"content":"peak"},
            {"type":2,"from":-2,"content":"invalid"},{"type":2,"from":2,"content":"  "},
            {"type":2,"content":"missing start"}],"high_energy":[{"from":0}]}""")
        assertTrue(parseBiliPartChapters(data, 1, 2).chapters.isEmpty())
        data.remove("view_points")
        val part = parseBiliPartChapters(data, 1, 2)
        assertTrue(part.chapters.isEmpty())
        assertNull(part.shareUrl(BiliChapter("A", 0)))
        assertEquals(3, parseBiliPartChapters(data, 1, 2, knownPage = 3).page)
    }

    @Test(expected = IOException::class) fun neverShowChaptersFromADifferentCid() {
        parseBiliPartChapters(JSONObject("""{"aid":1,"cid":2}"""), 1, 3)
    }
}
