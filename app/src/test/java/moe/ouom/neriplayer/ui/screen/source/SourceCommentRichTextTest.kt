package moe.ouom.neriplayer.ui.screen.source

import moe.ouom.neriplayer.core.api.bili.BiliClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceCommentRichTextTest {

    private fun emote(key: String): BiliClient.BiliCommentEmote {
        return BiliClient.BiliCommentEmote(text = key, url = "https://x/$key.png", size = 1)
    }

    @Test
    fun `plain text keeps timestamps clickable`() {
        val segments = parseRichCommentSegments("前奏 12:34 好听", emptyMap())
        assertEquals(3, segments.size)
        val link = segments[1] as RichCommentSegment.TimeLink
        assertEquals("12:34", link.text)
        assertEquals((12 * 60 + 34) * 1000L, link.positionMs)
    }

    @Test
    fun `emote placeholders become image segments`() {
        val segments = parseRichCommentSegments(
            "哈哈[doge]好听",
            mapOf("[doge]" to emote("[doge]"))
        )
        assertEquals(3, segments.size)
        assertTrue(segments[0] is RichCommentSegment.Text)
        val image = segments[1] as RichCommentSegment.Emote
        assertEquals("https://x/[doge].png", image.url)
    }

    @Test
    fun `longer emote keys win over prefixes`() {
        val segments = parseRichCommentSegments(
            "[dogeflower]",
            mapOf("[doge]" to emote("[doge]"), "[dogeflower]" to emote("[dogeflower]"))
        )
        assertEquals(1, segments.size)
        assertEquals("[dogeflower]", (segments[0] as RichCommentSegment.Emote).key)
    }

    @Test
    fun `unknown placeholders stay text`() {
        val segments = parseRichCommentSegments("[unknown]hi", emptyMap())
        assertEquals(1, segments.size)
        assertTrue(segments[0] is RichCommentSegment.Text)
    }

    @Test
    fun `relative time buckets`() {
        val now = 1_700_000_000_000L
        assertEquals("Just now", formatCommentRelativeTime(now - 30_000L, now))
        assertEquals("5m ago", formatCommentRelativeTime(now - 5 * 60_000L, now))
        assertEquals("3h ago", formatCommentRelativeTime(now - 3 * 3_600_000L, now))
        assertEquals("Yesterday", formatCommentRelativeTime(now - 30 * 3_600_000L, now))
        // Far past: absolute date (timezone-dependent day, assert shape only).
        assertTrue(
            Regex("\\d{4}-\\d{2}-\\d{2}").matches(
                formatCommentRelativeTime(now - 5 * 86_400_000L, now)
            )
        )
    }

    @Test
    fun `reply rich text keeps mentions emotes and every timestamp`() {
        val message = "回复 @某位：39:11[doge] 211:40、1:02:15，不是 9999:00"
        val segments = parseRichCommentSegments(message, mapOf("[doge]" to emote("[doge]")))
        val links = segments.filterIsInstance<RichCommentSegment.TimeLink>()
        assertEquals(listOf("39:11", "211:40", "1:02:15"), links.map { it.text })
        assertEquals(listOf(2_351_000L, 12_700_000L, 3_735_000L), links.map { it.positionMs })
        assertEquals(message, segments.joinToString("") {
            when (it) {
                is RichCommentSegment.Text -> it.text
                is RichCommentSegment.Emote -> it.key
                is RichCommentSegment.TimeLink -> it.text
            }
        })
    }
}
