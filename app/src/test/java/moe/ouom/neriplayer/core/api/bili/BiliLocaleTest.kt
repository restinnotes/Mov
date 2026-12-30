package moe.ouom.neriplayer.core.api.bili

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliLocaleTest {

    @Test
    fun resolvesOnlySupportedNonChineseLanguagesWhenEnabled() {
        assertEquals("en", BiliLocale.resolveTargetLanguage("en", enabled = true))
        assertEquals("en", BiliLocale.resolveTargetLanguage("en-US", enabled = true))
        assertEquals("ja", BiliLocale.resolveTargetLanguage("ja_JP", enabled = true))
        assertEquals("es", BiliLocale.resolveTargetLanguage("es-ES", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("zh", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("zh-CN", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("zh-TW", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("fr", enabled = true))
        assertNull(BiliLocale.resolveTargetLanguage("en", enabled = false))
    }

    @Test
    fun buildsExpectedLocaleJsonAndLocalizesWwwRefererOnly() {
        val json = JSONObject(BiliLocale.buildLocaleJson("en"))
        assertEquals("en", json.getJSONObject("c_locale").getString("language"))
        assertTrue(json.getBoolean("always_translate"))

        assertEquals(
            "https://www.bilibili.com/en/",
            BiliLocale.localizeReferer("https://www.bilibili.com", "en")
        )
        assertEquals(
            "https://www.bilibili.com/ja/",
            BiliLocale.localizeReferer("https://www.bilibili.com/", "ja")
        )
        assertEquals(
            "https://space.bilibili.com/123/dynamic",
            BiliLocale.localizeReferer("https://space.bilibili.com/123/dynamic", "en")
        )
        assertEquals(
            "https://www.bilibili.com",
            BiliLocale.localizeReferer("https://www.bilibili.com", null)
        )
    }

    @Test
    fun preferTranslatedReturnsOriginalOnlyWhenDifferent() {
        val (display, orig) = BiliLocale.preferTranslated("Yundi Li", "李云迪")
        assertEquals("Yundi Li", display)
        assertEquals("李云迪", orig)

        val (sameDisplay, sameOrig) = BiliLocale.preferTranslated("Same", "Same")
        assertEquals("Same", sameDisplay)
        assertNull(sameOrig)

        val (blankDisplay, blankOrig) = BiliLocale.preferTranslated("   ", "原文")
        assertEquals("原文", blankDisplay)
        assertNull(blankOrig)
    }

    @Test
    fun videoPageParserPrefersTranslatedPartAndPreservesOriginal() {
        val pages = parseBiliVideoPages(
            JSONArray().put(
                JSONObject()
                    .put("cid", 101L)
                    .put("page", 1)
                    .put("part", "Nocturne-李云迪")
                    .put("translated_part", "Nocturne-Yundi Li")
                    .put("duration", 240)
            )
        )
        assertEquals(1, pages.size)
        assertEquals("Nocturne-Yundi Li", pages[0].part)
        assertEquals("Nocturne-李云迪", pages[0].originalPart)
    }

    @Test
    fun radarParserMatchesAndPrefersTranslatedTitle() {
        val items = JSONArray().put(
            JSONObject()
                .put("goto", "av")
                .put("id", 42L)
                .put("bvid", "BV1234567890")
                .put("title", "某位演奏家现场")
                .put("translated_title", "Beethoven Symphony No. 9 Live")
                .put("duration", 3600)
                .put("pic", "//i0.hdslb.com/cover.jpg")
                .put("owner", JSONObject().put("mid", 7L).put("name", "Archive"))
        )
        val parsed = parseRadarVideos(items, radarPattern("beethoven\nsymphony"))
        assertEquals(1, parsed.size)
        assertEquals("Beethoven Symphony No. 9 Live", parsed[0].title)
        assertEquals("某位演奏家现场", parsed[0].originalTitle)
    }
}
