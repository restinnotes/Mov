package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicalRecordingRowPresentationTest {
    @Test
    fun recentRowsKeepFischersDistinctRecordingsAndSeparateCreditLines() {
        val may = ClassicalDisplayFields(
            headline = "Piano Sonata No. 32 in C minor",
            composer = "Beethoven",
            catalogue = "Op. 111",
            performer = "Edwin Fischer",
            recordingDate = "1954.5.18-20",
            rawTitle = "Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20",
        )
        val july = may.copy(
            recordingDate = "1954.7.28",
            rawTitle = "Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28",
        )

        val first = classicalRecordingRowText(may, uploader = " tANcL-4 ")
        val second = classicalRecordingRowText(july, uploader = "tANcL-4")
        assertEquals(
            ClassicalRecordingRowText(
                title = "Piano Sonata No. 32 in C minor, Op. 111",
                composer = "Beethoven",
                performer = "Edwin Fischer",
                recordingInfo = "1954.5.18-20",
                uploader = "tANcL-4",
            ),
            first,
        )
        assertEquals(first.title, second.title)
        assertEquals("1954.7.28", second.recordingInfo)
        assertNotEquals(first, second)
    }

    @Test
    fun noDuplicatedNumberOrEmptyRecordingLineAndUploaderIsNotAnArtist() {
        val display = ClassicalDisplayFields(
            headline = "Keyboard Concerto in A major, BWV 1055",
            composer = "Bach",
            catalogue = "BWV 1055",
            rawTitle = "Keyboard Concerto in A major, BWV 1055",
        )
        val visible = classicalRecordingRowText(display, uploader = "tANcL-4")
        assertEquals("Keyboard Concerto in A major, BWV 1055", visible.title)
        assertEquals("Bach", visible.composer)
        assertNull(visible.recordingInfo)
        assertNull(visible.performer)
        assertEquals("tANcL-4", visible.uploader)
        assertNull(classicalRecordingRowText(display, includeComposer = false).composer)
    }

    @Test
    fun localEditsStillWinAndUncertainArchivalNotesRemainOnTheLeft() {
        val display = ClassicalDisplayFields(
            headline = "Sonate Nr. 31 As-Dur",
            rawTitle = "纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)",
            catalogue = "Op. 110",
            recordingDate = "1923(1909?)",
            note = "纸带",
            performer = "Edwin Fischer",
        )
        assertEquals(
            ClassicalRecordingRowText(
                title = "自订曲名",
                composer = null,
                performer = "自订演奏者",
                recordingInfo = "1923(1909?) · 纸带",
                uploader = null,
            ),
            classicalRecordingRowText(display, customTitle = "自订曲名", customPerformer = "自订演奏者"),
        )
    }
}
