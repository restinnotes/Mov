package moe.ouom.neriplayer.ui.component.classical

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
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
}
