package moe.ouom.neriplayer.ui.screen.playlist

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliPlaylistDetailRowPresentationTest {
    @Test
    fun compactTitleOnlyAppearsAfterMovHeaderHasScrolledOut() {
        assertFalse(showBiliPlaylistCompactTitle(redesignedFavorites = true, firstVisibleItemIndex = 0))
        assertTrue(showBiliPlaylistCompactTitle(redesignedFavorites = true, firstVisibleItemIndex = 1))
        assertTrue(showBiliPlaylistCompactTitle(redesignedFavorites = true, firstVisibleItemIndex = 18))
        assertTrue(showBiliPlaylistCompactTitle(redesignedFavorites = false, firstVisibleItemIndex = 0))
    }

    @Test
    fun explicitConductorCreditMovesWithoutChangingItsMeaning() {
        val title = "Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)"
        assertEquals(
            BiliPlaylistDisplayTitle("莫扎特 · 安魂曲", "Ferdinand Grossmann 指挥", "1957"),
            splitBiliPlaylistDisplayTitle(title)
        )
        assertEquals(
            BiliPlaylistDisplayTitle("莫扎特 · 安魂曲", "Ferdinand Grossmann 指挥"),
            splitBiliPlaylistDisplayTitle("Ferdinand Grossmann指挥莫扎特《安魂曲》")
        )
    }

    @Test
    fun delimitedBachWorkKeepsUnclassifiedArchiveNoteAndCredit() {
        assertEquals(
            BiliPlaylistDisplayTitle("巴赫：B小调弥撒", "汉斯·施密特-伊塞尔施泰特/NDR", "1950 tahra"),
            splitBiliPlaylistDisplayTitle("【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra")
        )
    }

    @Test
    fun collectionsKeepLiteralLabelsAndDoNotInventMissingWorks() {
        assertEquals(
            BiliPlaylistDisplayTitle("舒伯特-李斯特 10首艺术歌曲 合集", "Vladimir Sofronitsky"),
            splitBiliPlaylistDisplayTitle("【Vladimir Sofronitsky】舒伯特-李斯特  10首艺术歌曲  合集")
        )
        assertEquals(
            BiliPlaylistDisplayTitle("勃拉姆斯四部交响曲历史录音选集", recordingNote = "1920s-40s历史录音"),
            splitBiliPlaylistDisplayTitle("【1920s-40s历史录音】勃拉姆斯四部交响曲历史录音选集")
        )
    }

    @Test
    fun longPerformerAndOrchestraBylineStaysSeparateFromTheArchivalAnnotation() {
        val byline = "Hans Schmidt-Isserstedt / Norddeutscher Rundfunk Sinfonieorchester / Chor"
        val original = "【$byline】巴赫：B小调弥撒 | 1950 tahra"
        assertEquals(
            BiliPlaylistDisplayTitle(
                title = "巴赫：B小调弥撒",
                credit = byline,
                recordingNote = "1950 tahra"
            ),
            splitBiliPlaylistDisplayTitle(original)
        )
    }

    @Test
    fun unfamiliarOrAmbiguousTitleIsPreservedExactly() {
        for (title in listOf(
            "Jeanne Bovet - musicienne",
            "【不知道是谁】练习室随手听",
            "乐团现场 1950",
            "  标题与原始空格  ",
            "甲指挥乙《曲》 (重发)"
        )) {
            assertEquals(BiliPlaylistDisplayTitle(title), splitBiliPlaylistDisplayTitle(title))
        }
    }
    @Test
    fun normalizerKeepsRecordingLineSeparateFromUploader() {
        val title = "Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)"
        val fields = ClassicalDisplayNormalizer.normalize(title)
        val visible = biliNormalizedPlaylistRow(fields, " 电影不朽 ")
        assertEquals(
            ClassicalRecordingRowText(
                title = "安魂曲",
                composer = "莫扎特",
                performer = "Ferdinand Grossmann 指挥",
                recordingInfo = "1957",
                uploader = "电影不朽",
            ),
            visible,
        )
        assertEquals(title, fields.rawTitle)
        assertEquals(null, biliNormalizedPlaylistRow(fields, " ").uploader)
    }

    @Test
    fun normalizedBachPreservesTheArchiveNoteWithoutRepeatingTheTitle() {
        val raw = "【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra"
        val visible = biliNormalizedPlaylistRow(ClassicalDisplayNormalizer.normalize(raw), "档案")
        assertEquals("B小调弥撒", visible.title)
        assertEquals("巴赫", visible.composer)
        assertEquals("汉斯·施密特-伊塞尔施泰特/NDR", visible.performer)
        assertEquals("1950 · tahra", visible.recordingInfo)
        assertEquals("档案", visible.uploader)
    }
}
