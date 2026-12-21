package moe.ouom.neriplayer.ui.screen.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTimestampParserTest {

    @Test
    fun `parses mm colon ss`() {
        val links = parseTimestampLinks("前奏很棒 12:34 进入主题")
        assertEquals(1, links.size)
        assertEquals((12 * 60 + 34) * 1000L, links[0].positionMs)
    }

    @Test
    fun `parses h mm ss`() {
        val links = parseTimestampLinks("1:02:15 是高潮")
        assertEquals(1, links.size)
        assertEquals((3600 + 2 * 60 + 15) * 1000L, links[0].positionMs)
    }

    @Test
    fun `plain comments have no links but still render`() {
        assertTrue(parseTimestampLinks("太好听了，反复循环").isEmpty())
        assertTrue(parseTimestampLinks("").isEmpty())
    }

    @Test
    fun `multiple timestamps in one message`() {
        val links = parseTimestampLinks("00:10 开头 03:20 中段 1:00:00 终曲")
        assertEquals(3, links.size)
        assertEquals(10_000L, links[0].positionMs)
        assertEquals(200_000L, links[1].positionMs)
        assertEquals(3_600_000L, links[2].positionMs)
    }

    @Test
    fun `offsets cover the matched text`() {
        val message = "听 12:34 吧"
        val link = parseTimestampLinks(message).single()
        assertEquals("12:34", message.substring(link.start, link.endExclusive))
    }

    @Test
    fun `unreasonable hours are plain text`() {
        assertTrue(parseTimestampLinks("99:00:00 不是时间戳").isEmpty())
    }

    @Test
    fun `short and long minutes keep whole offsets`() {
        val message = "39:11 / 211:40 / 120:05 / 1:02:15"
        val links = parseTimestampLinks(message)
        assertEquals(listOf("39:11", "211:40", "120:05", "1:02:15"),
            links.map { message.substring(it.start, it.endExclusive) })
        assertEquals(listOf(2_351_000L, 12_700_000L, 7_205_000L, 3_735_000L),
            links.map { it.positionMs })
    }

    @Test
    fun `limit is exactly twenty four hours in both formats`() {
        assertEquals(listOf(86_400_000L, 86_400_000L),
            parseTimestampLinks("1440:00，24:00:00").map { it.positionMs })
        assertTrue(parseTimestampLinks("1440:01 24:00:01").isEmpty())
    }

    @Test
    fun `invalid tokens never produce a partial timestamp`() {
        val message = "9999:00 12345:00 123:45:06 1:60:15 211:99 1:02:150 1:02:15:03 0:99:11 39:111"
        assertTrue(parseTimestampLinks(message).isEmpty())
        assertEquals(2_351_000L, parseTimestampLinks("听这里:39:11").single().positionMs)
    }
}
