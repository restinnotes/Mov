package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.classicalNeteaseSearchTypes
import moe.ouom.neriplayer.ui.viewmodel.tab.forClassical
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalRecordingCreditTest {
    @Test
    fun biliUploaderIsNotAnArtistEvenIfTheNameSoundsLikeOne() {
        val result = song("bilibili", "Schnabel")
        assertEquals(ClassicalRecordingCredit(uploader = "Schnabel"), classicalRecordingCredit(result))
        assertEquals(
            ClassicalRecordingCredit(performer = "Confirmed pianist", uploader = "Schnabel"),
            classicalRecordingCredit(result.copy(customArtist = "Confirmed pianist"))
        )
    }

    @Test
    fun youtubeMetadataIsNeutralButNeteaseTrackCreditIsKept() {
        assertEquals(
            ClassicalRecordingCredit(platform = "A channel"),
            classicalRecordingCredit(song("youtubeMusic", "A channel"))
        )
        assertEquals(ClassicalRecordingCredit(), classicalRecordingCredit(song("youtubeMusic", "YouTube")))
        assertEquals(
            ClassicalRecordingCredit(performer = "Artist as credited"),
            classicalRecordingCredit(song("netease", "Artist as credited"))
        )
    }

    @Test
    fun hidingArtistSearchDoesNotRemoveArtistTypeFromOfficialOrLinks() {
        assertEquals(100, NeteaseExploreSearchType.ARTIST.apiType)
        assertEquals(NeteaseExploreSearchType.SONG, NeteaseExploreSearchType.ARTIST.forClassical())
        assertEquals(10, NeteaseExploreSearchType.ALBUM.apiType)
        assertTrue(NeteaseExploreSearchType.ALBUM in classicalNeteaseSearchTypes)
        assertTrue(classicalNeteaseSearchTypes.all { it.forClassical() == it })
    }

    private fun song(source: String, artist: String) = SongItem(
        id = 1L, name = "D. 899", artist = artist, album = "", albumId = 0L,
        durationMs = 0L, coverUrl = null, channelId = source
    )
}
