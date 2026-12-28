package moe.ouom.neriplayer.ui.component.classical

import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentRecordingTextTest {
    private val song = SongItem(
        1L, "Concerto No.6", "Uploader", "Bilibili", 0L, 408000L, null, channelId = "bilibili",
    )
    private val recording = ClassicalRecentPlayback(
        "work", "Keyboard concertos", song.name, MovRecordingSource.BILIBILI, song,
    )
    private val fields = ClassicalDisplayFields(
        headline = song.name, catalogue = "BWV 977", composer = "Johann Sebastian Bach",
        performer = "Katsaris", rawTitle = song.name,
    )
    private val language = ClassicalMetadataLanguage.ENGLISH

    @Test fun bothRecentListsLeadWithTheResumedPartAndKeepCreditsCompact() {
        assertEquals(
            RecentRecordingText("Concerto No.6, BWV 977", "Johann Sebastian Bach · Katsaris"),
            recentRecordingText(recording, fields, language),
        )
    }

    @Test fun placeholderFallsBackToTheManuscriptWithoutPromotingTheUploader() {
        val placeholder = ClassicalDisplayFields(headline = "视频", rawTitle = "视频")
        assertEquals(
            RecentRecordingText(recording.title, ""),
            recentRecordingText(recording.copy(lastPartTitle = "视频"), placeholder, language),
        )
    }

    @Test fun localEditsAndRecordingDateStayVisibleWithoutRepeatingTheWork() {
        val edited = recording.copy(song = song.copy(customName = "My concerto", customArtist = "My pianist"))
        assertEquals(
            RecentRecordingText("My concerto", "1954.7.28 · Johann Sebastian Bach · My pianist · Live"),
            recentRecordingText(edited, fields.copy(recordingDate = "1954.7.28", note = "Live"), language),
        )
    }

    @Test fun genericLabelsKeepThePartNumberUnderTheReadableManuscriptTitle() {
        listOf("Part1" to "Part1", "B1_x264" to "B1", "No.15,16,1,2" to "No.15,16,1,2").forEach { (raw, part) ->
            val text = recentRecordingText(
                recording.copy(lastPartTitle = raw),
                ClassicalDisplayFields(headline = raw, rawTitle = raw),
                language,
            )
            assertEquals(RecentRecordingText(recording.title, part), text)
        }
    }

    @Test fun escapedQuotationMarksAreDecodedWithoutParsingMarkup() {
        assertEquals("A & B \"Live\" <1954>", "A &amp; B &quot;Live&quot; <1954>".unescapeRecordingText())
    }
}
