package moe.ouom.neriplayer.ui.screen.playlist

import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.classical.playlists.SmartPlaylistTrackEntry
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPlaylistDetailRowMetadataTest {
    @Test fun placeholderUsesTheHumanReadableParentAndRespectsEdits() {
        assertEquals("Fischer plays Bach", smartPlaylistTrackTitle("视频", "Fischer plays Bach", null))
        assertEquals("视频", smartPlaylistTrackTitle("视频", "Fischer plays Bach", "视频"))
        assertEquals("II. Arietta", smartPlaylistTrackTitle("II. Arietta", "Fischer plays Beethoven", null))
    }

    @Test fun hidesExactTitleAndHeaderRepeatsWithoutHidingPerformers() {
        assertEquals(
            listOf("Edwin Fischer"),
            smartPlaylistDetailRowMetadata(
                "  Arietta ", listOf("Arietta", "Edwin Fischer", "EDWIN  FISCHER"),
                "Piano Sonata No. 32", listOf("Piano Sonata No. 32"),
            ),
        )
    }

    @Test fun hidesParentWhenItIsAlreadyAnExplicitTitleField() {
        assertEquals(
            listOf("Edwin Fischer"),
            smartPlaylistDetailRowMetadata(
                "Beethoven: Sonata No. 32 · II. Arietta", listOf("Edwin Fischer"),
                "beethoven: sonata no. 32", emptyList(),
            ),
        )
    }

    @Test fun preservesASeparateRecordingEditionAndDoesNotUseSubstringMatching() {
        assertEquals(
            listOf("Edwin Fischer", "Piano Sonata No. 3"),
            smartPlaylistDetailRowMetadata(
                "Piano Sonata No. 32", listOf("Edwin Fischer", null),
                "Piano Sonata No. 3", listOf("Beethoven"),
            ),
        )
        assertEquals(
            listOf("Carl Friedberg", "Visions from the Golden Age"),
            smartPlaylistDetailRowMetadata(
                "Hungarian Dance No. 2, in D Minor", listOf("Carl Friedberg"),
                "Visions from the Golden Age", listOf("Carl Friedberg"),
            ),
        )
    }

    @Test fun separatesDatesAndFileExtensionsWithoutChangingTheSourceTitle() {
        assertEquals(
            SmartTrackDisplay("纸带 Sonate Nr. 31 As-Dur op. 110", "1923(1909?)", 16),
            smartTrackDisplay("P16 纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?).wav"),
        )
        assertEquals(
            SmartTrackDisplay("Historical recordings", "1931-1939"),
            smartTrackDisplay("Historical recordings (1931-1939).m4a"),
        )
        assertEquals(
            SmartTrackDisplay("Piano Sonata Op. 111", "1954.5.18-20"),
            smartTrackDisplay("Piano Sonata Op. 111 | 1954.5.18-20.FLAC"),
        )
        assertEquals(SmartTrackDisplay("Piano Sonata Op. 111"), smartTrackDisplay("Piano Sonata Op. 111.wav"))
        assertEquals(SmartTrackDisplay("Keyboard Concerto BWV 1954"), smartTrackDisplay("Keyboard Concerto BWV 1954"))
        assertEquals(SmartTrackDisplay("Sonata Op. 111 (1821-1822)"), smartTrackDisplay("Sonata Op. 111 (1821-1822)"))
        assertEquals(SmartTrackDisplay("Anthology remastered 2016"), smartTrackDisplay("Anthology remastered 2016"))
    }

    @Test fun comparesOp111MayAndJulyWithoutTouchingPositionsOrCrossingSections() {
        val may = SmartVersionCandidate(
            smartTrackDisplay("Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20"),
            submission = "BV1w7421f7Vo",
        )
        val july = may.copy(display = smartTrackDisplay("Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28"))
        val normal = SmartVersionRow.NORMAL
        assertEquals(
            listOf(SmartVersionRow.FIRST, SmartVersionRow.CONTINUATION, normal, normal, normal),
            smartVersionRows(listOf(may, july, null, may, july.copy(section = 1))),
        )
        assertEquals(listOf(normal, normal), smartVersionRows(listOf(may, july.copy(workScope = "Other composer"))))
        assertEquals(listOf(normal, normal), smartVersionRows(listOf(may.copy(submission = null), july)))
    }

    @Test fun differentTitleMovementPartsOrDurationAloneCannotCauseGrouping() {
        val namesAndDurations = listOf("Carl Friedberg 演奏选集.wav" to "48:57", "Carl Friedberg 演奏选集.flac" to "449:11")
        val rows = smartVersionRows(namesAndDurations.map { (name, _) ->
            SmartVersionCandidate(smartTrackDisplay(name), submission = "same-source")
        })
        assertEquals(listOf(SmartVersionRow.NORMAL, SmartVersionRow.NORMAL), rows)
        assertEquals(listOf("48:57", "449:11"), namesAndDurations.zip(rows).map { it.first.second })
        val p1 = SmartVersionCandidate(smartTrackDisplay("P1 Sonata Op. 111 I. Maestoso"), submission = "same-source")
        val p2 = p1.copy(display = smartTrackDisplay("P2 Sonata Op. 111 II. Arietta"))
        assertEquals(listOf(SmartVersionRow.NORMAL, SmartVersionRow.NORMAL), smartVersionRows(listOf(p1, p2)))
        val cSharp = p1.copy(display = smartTrackDisplay("Sonata in C# minor, Op. 111 1954"))
        val c = p1.copy(display = smartTrackDisplay("Sonata in C minor, Op. 111 1955"))
        assertEquals(listOf(SmartVersionRow.NORMAL, SmartVersionRow.NORMAL), smartVersionRows(listOf(cSharp, c)))
        val piece = p1.copy(display = smartTrackDisplay("Prelude Op.10-1 1954"))
        val otherPiece = p1.copy(display = smartTrackDisplay("Prelude Op.101 1955"))
        assertEquals(listOf(SmartVersionRow.NORMAL, SmartVersionRow.NORMAL), smartVersionRows(listOf(piece, otherPiece)))
        val sharedName = p1.copy(display = smartTrackDisplay("P18 Sonata Op. 111"))
        val sharedName2 = sharedName.copy(display = smartTrackDisplay("P19 Sonata Op. 111"))
        assertEquals(
            listOf(SmartVersionRow.FIRST, SmartVersionRow.CONTINUATION),
            smartVersionRows(listOf(sharedName, sharedName2)),
        )
    }
    @Test fun composerPageKeepsMixedWorksUnderOneSubmissionHeader() {
        val works = listOf(null, null, "Op. 78", "Op. 108", "Op. 8", "Op. 8")
        val parts = works.mapIndexed { index, work ->
            val page = 18L + index
            SmartPlaylistTrackEntry(
                song = SongItem(
                    id = 1L, name = "P$page", artist = "UP", albumId = 0L, durationMs = 1L, coverUrl = null,
                    album = buildBiliSongAlbum(page, "BVFischer", "Edwin Fischer plays Brahms"),
                ),
                groupLabel = work,
            )
        }
        val other = parts.last().copy(song = parts.last().song.copy(album = buildBiliSongAlbum(1L, "BVOther")))
        val entries = parts + other + parts.takeLast(2)
        val headers = smartComposerHeaderEntries(entries)
        assertEquals(List<String?>(6) { null } + List(3) { "Op. 8" }, headers.map { it.groupLabel })
        assertEquals(entries.map { it.song }, headers.map { it.song })
        assertEquals(works, parts.map { it.groupLabel })
    }

    @Test fun submissionHeaderBoundariesDoNotCrossComposerOrUpload() {
        assertEquals(true, smartSameSubmissionGroup("Beethoven", "bili:A", "Beethoven", "bili:A"))
        assertEquals(false, smartSameSubmissionGroup("Bach", "bili:A", "Beethoven", "bili:A"))
        assertEquals(false, smartSameSubmissionGroup("Beethoven", "bili:B", "Beethoven", "bili:A"))
        assertEquals(false, smartSameSubmissionGroup("Beethoven", null, "Beethoven", null))
    }

    @Test fun compactVersionKeepsUncertainDateAndAUsefulFallback() {
        assertEquals("纸带 · 1923(1909?)", smartVersionDetail("1923(1909?)", "纸带", "Op. 110"))
        assertEquals("Op. 110", smartVersionDetail(null, null, "Op. 110"))
        assertEquals("Sonata", smartDetailDisplayTitle("Sonata 1954", "Sonata 1954", "Sonata"))
        assertEquals("Beethoven · Sonata", smartDetailDisplayTitle("Beethoven · Sonata", "Sonata 1954", "Sonata"))
    }
}
