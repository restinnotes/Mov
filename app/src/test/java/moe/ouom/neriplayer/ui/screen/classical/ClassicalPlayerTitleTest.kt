package moe.ouom.neriplayer.ui.screen.classical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicalPlayerTitleTest {
    @Test fun splitsCatalogueAndFullRecordingDateRange() {
        val a = classicalPlayerTitle("Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20.m4a")
        assertEquals("Piano Sonata No. 32 in C minor", a.headline)
        assertEquals("Op. 111 · 1954.5.18-20", a.details)
        assertEquals("Op. 111 · 1954.7.28", classicalPlayerTitle(
            "Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28"
        ).details)
    }

    @Test fun preservesDateUncertaintyAndOtherTitleQualifiers() {
        val result = classicalPlayerTitle("纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?).wav")
        assertEquals("纸带 Sonate Nr. 31 As-Dur", result.headline)
        assertEquals("op. 110 · 1923(1909?)", result.details)
        val parenthesized = classicalPlayerTitle("Piano Sonata (live) D. 960 (1957).flac")
        assertEquals("Piano Sonata (live)", parenthesized.headline)
        assertEquals("D. 960 · (1957)", parenthesized.details)
    }

    @Test fun preservesYearRangesAsPrinted() {
        assertEquals("1931–1939", classicalPlayerTitle("Early Recordings 1931–1939").details)
    }

    @Test fun displaysUnknownTitlesInFullWithoutSyntheticFields() {
        for (raw in listOf("4th mvt. Un poco sostenuto", "Unknown session (Radio broadcast)", "CD35", "作品不详（仅有片段）")) {
            val result = classicalPlayerTitle("$raw.WAV")
            assertEquals(raw, result.headline)
            assertNull(result.details)
        }
    }

    @Test fun doesNotMakeMetadataOnlyTitlesBlankOrStripANameInTheMiddle() {
        for (raw in listOf("Op. 111", "1923(1909?)", "broadcast.wav archival copy", "1954.7.28")) {
            assertEquals(ClassicalPlayerTitle(raw), classicalPlayerTitle(raw))
        }
    }
}
