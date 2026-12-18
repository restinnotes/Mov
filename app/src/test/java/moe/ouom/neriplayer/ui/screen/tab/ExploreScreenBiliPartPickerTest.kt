package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreScreenBiliPartPickerTest {

    @Test
    fun `Bilibili root and selected part tags open the parts picker`() {
        assertTrue(shouldShowBiliPartsPicker(song(PlayerManager.BILI_SOURCE_TAG)))
        assertTrue(
            shouldShowBiliPartsPicker(
                song("${PlayerManager.BILI_SOURCE_TAG}|40519994983")
            )
        )
    }

    @Test
    fun `unrelated album tag does not open the parts picker`() {
        assertFalse(shouldShowBiliPartsPicker(song("BilibiliArchive")))
    }

    @Test fun classicalTapOnOrdinaryBvOrExplicitPPlaysCollectionButOfficialKeepsPicker() {
        listOf("Bilibili||BV1yimQzxE9e", "Bilibili|44512447102|BV1yimQzxE9e").forEach { album ->
            assertEquals(ExploreSongTapAction.PLAY_BILI_COLLECTION, exploreSongTapAction(song(album), true))
            assertEquals(ExploreSongTapAction.PICK_BILI_PART, exploreSongTapAction(song(album), false))
        }
        assertEquals(ExploreSongTapAction.PLAY_RESULTS, exploreSongTapAction(song("Netease"), true))
    }

    private fun song(album: String): SongItem {
        return SongItem(
            id = 1L,
            name = "part",
            artist = "uploader",
            album = album,
            albumId = 0L,
            durationMs = 0L,
            coverUrl = null
        )
    }
}
