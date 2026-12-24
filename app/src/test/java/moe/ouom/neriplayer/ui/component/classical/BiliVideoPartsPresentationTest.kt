package moe.ouom.neriplayer.ui.component.classical

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliVideoPartsPresentationTest {
    @Test fun findsNormalizedTitlePerformerAndOriginalTitle() {
        val raw = "纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)"
        val part = BiliVideoPartPresentation(16, raw, ClassicalDisplayFields(
            headline = "Piano Sonata No. 31 in A-flat major",
            catalogue = "Op. 110",
            performer = "Edwin Fischer",
            note = "纸带",
            recordingDate = "1923(1909?)",
            rawTitle = raw,
        ))
        assertEquals("Piano Sonata No. 31 in A-flat major, Op. 110", part.title)
        assertTrue(part.hasDistinctRawTitle)
        assertEquals("1923(1909?) · 纸带", part.details)
        assertEquals(raw, part.rawTitle)
        assertTrue(part.matches("  Piano sonata  "))
        assertTrue(part.matches("PIANO Fischer"))
        assertTrue(part.matches("Sonate Nr. 31"))
        assertTrue(part.matches("纸带"))
        assertFalse(part.matches("Tureck"))
    }

    @Test fun findsRealPageNumberWithoutTreatingItAsPrefix() {
        val raw = "BWV965 Sonata (Sokolov)"
        val part = BiliVideoPartPresentation(3, raw, ClassicalDisplayFields(
            headline = "Sonata", catalogue = "BWV 965",
            performer = "Sokolov", rawTitle = raw,
        ))
        assertTrue(part.matches("P 3"))
        assertTrue(part.matches("p3"))
        assertTrue(part.matches("Ｐ３"))
        assertTrue(part.matches("3"))
        assertTrue(part.matches("BWV965"))
        assertTrue(part.matches("BWV 965"))
        assertFalse(part.matches("P30"))
        assertEquals("", part.details)
    }

    @Test fun hasDistinctRawTitleIsFalseWhenUnchanged() {
        val raw = "Prelude in C major"
        val part = BiliVideoPartPresentation(
            pageNumber = 1,
            rawTitle = raw,
            display = ClassicalDisplayFields(headline = raw, rawTitle = raw),
        )
        assertFalse(part.hasDistinctRawTitle)
    }

    @Test fun togglePartSelectionAddsAndRemovesIndices() {
        val added = togglePartSelection(setOf(1), 3)
        assertEquals(setOf(1, 3), added)
        assertEquals(setOf(1), togglePartSelection(added, 3))
    }

    @Test fun toggleVisiblePartSelectionTargetsFilteredSubsetWithoutDroppingHiddenSelection() {
        val selected = setOf(0, 2)
        val afterSelectVisible = toggleVisiblePartSelection(selected, listOf(2, 4))
        assertEquals(setOf(0, 2, 4), afterSelectVisible)

        val afterDeselectVisible = toggleVisiblePartSelection(afterSelectVisible, listOf(2, 4))
        assertEquals(setOf(0), afterDeselectVisible)

        assertEquals(selected, toggleVisiblePartSelection(selected, emptyList()))
    }

    @Test fun selectedPartsInOrderPreservesPageOrderAndIgnoresOutOfBoundsIndices() {
        val parts = (1..4).map { index ->
            SongItem(
                id = 100L,
                name = "Part $index",
                artist = "Uploader",
                album = "Bilibili|${1000L + index}|BV1test",
                albumId = 0L,
                durationMs = index * 1000L,
                coverUrl = null
            )
        }

        val result = selectedPartsInOrder(parts, setOf(3, -1, 0, 99, 2))
        assertEquals(listOf("Part 1", "Part 3", "Part 4"), result.map { it.name })
    }
}
