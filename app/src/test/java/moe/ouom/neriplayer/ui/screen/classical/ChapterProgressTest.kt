package moe.ouom.neriplayer.ui.screen.classical

import moe.ouom.neriplayer.core.api.bili.BiliChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterProgressTest {
    private val chapters = listOf(
        BiliChapter("Intro", 2),
        BiliChapter("I", 100),
        BiliChapter("II", 103),
        BiliChapter("III", 800),
        BiliChapter("Credits", 999)
    )

    @Test fun exactBoundaryChangesTheLabelInBothDirections() {
        assertNull(chapters.chapterAt(1999))
        assertEquals("Intro", chapters.chapterAt(2000)?.label)
        assertEquals("II", chapters.chapterAt(103000)?.label)
        assertEquals("I", chapters.chapterAt(102999)?.label)
        assertEquals("Credits", chapters.chapterAt(999999)?.label)
        assertNull(emptyList<BiliChapter>().chapterAt(0))
    }

    @Test fun visualClusteringKeepsAllChapterDestinations() {
        assertEquals(listOf(0.1f, 0.8f), chapterTickFractions(chapters, 1_000_000, 0.02f))
        assertEquals(listOf(0.1f, 0.103f, 0.8f), chapterTickFractions(chapters, 1_000_000, 0.002f))
        assertEquals(103_000L, chapters.chapterAt(104000)?.startMs)
        assertEquals(emptyList<Float>(), chapterTickFractions(chapters, 0, 0.02f))
        assertEquals(listOf(0.02f), chapterTickFractions(chapters, 100_000, 0.02f))
    }
}
