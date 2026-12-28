package moe.ouom.neriplayer.ui.screen.classical

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicalPlayerTitleTest {
    private fun sleeve(raw: String) = classicalPlayerTitle(ClassicalDisplayNormalizer.normalize(raw))

    @Test fun separatesComposerAndPerformerWithoutChangingHeadline() {
        val fields = ClassicalDisplayFields(
            headline = "Piano Sonata No. 32 in C minor",
            rawTitle = "original title",
            composer = "Ludwig van Beethoven",
            performer = "Edwin Fischer",
        )
        val title = classicalPlayerTitle(fields)
        assertEquals("LUDWIG VAN BEETHOVEN", title.composer)
        assertEquals("Piano Sonata No. 32 in C minor", title.headline)
        assertEquals("Edwin Fischer", title.performer)
        assertEquals("巴赫", classicalPlayerTitle(fields.copy(composer = "巴赫")).composer)
        assertNull(title.details)
    }

    @Test fun retainsDistinctFischerRecordingsAndUncertainDate() {
        val may = sleeve("Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20.m4a")
        assertEquals("Piano Sonata No. 32 in C minor, Op. 111", may.headline)
        assertEquals("1954.5.18-20", may.details)
        assertEquals("1954.7.28", sleeve(
            "Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28"
        ).details)
        val paper = sleeve("纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?).wav")
        assertEquals("Sonate Nr. 31 As-Dur, Op. 110", paper.headline)
        assertEquals("1923(1909?) · 纸带", paper.details)
    }

    @Test fun keepsDatesAndNotesInPrintedOrderInMetadata() {
        val title = classicalPlayerTitle(ClassicalDisplayFields(
            headline = "Chamber Works", rawTitle = "original title",
            catalogue = "Op. 25, 26, 34, 115, 40, 51-1, 67, 78, 100",
            recordingDate = "1931–1939", note = "CD 自抓",
        ))
        assertEquals("Chamber Works, Op. 25, 26, 34, 115, 40, 51-1, 67, 78, 100", title.headline)
        assertEquals("1931–1939 · CD 自抓", title.details)
    }

    @Test fun noDuplicateCatalogueAndNoEmptyMetadataRow() {
        val title = classicalPlayerTitle(ClassicalDisplayFields(
            headline = "Symphony No. 9 in D minor “Choral”, Op.125",
            rawTitle = "B站投稿原题",
            catalogue = "op. 125",
        ))
        assertEquals("Symphony No. 9 in D minor “Choral”, Op.125", title.headline)
        assertNull(title.details)
    }

    @Test fun keepsExactDateAndPluralYearTextOutsideHeadline() {
        val bach = classicalPlayerTitle(ClassicalDisplayFields(
            headline = "Keyboard Concerto in A major", rawTitle = "Bach BWV1055 1948.10.25",
            catalogue = "BWV 1055", recordingDate = "1948.10.25",
        ))
        assertEquals("Keyboard Concerto in A major, BWV 1055", bach.headline)
        assertEquals("1948.10.25", bach.details)
        val ferrier = classicalPlayerTitle(ClassicalDisplayFields(
            headline = "Brahms & Mahler", rawTitle = "Brahms & Mahler 1949, 1952",
            recordingDate = "1949, 1952",
        ))
        assertEquals("1949, 1952", ferrier.details)
    }

    @Test fun fallbackTitleCanWrapWithoutSyntheticCredits() {
        val raw = "4th mvt. - Adagio - Allegro non troppo, ma con brio.wav"
        val title = sleeve(raw)
        assertEquals(raw.removeSuffix(".wav"), title.headline)
        assertNull(title.details)
        assertNull(title.composer)
        assertNull(title.performer)
        val unparsed = "教学 即兴演奏 勃二钢协片段"
        assertEquals(unparsed, sleeve(unparsed).headline)
        assertEquals(unparsed, classicalPlayerTitle(ClassicalDisplayFields(
            headline = "", rawTitle = unparsed, catalogue = " ", performer = " ", composer = "",
        )).headline)
    }
}
