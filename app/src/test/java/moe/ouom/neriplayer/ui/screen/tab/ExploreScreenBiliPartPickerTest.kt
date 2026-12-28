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

    @Test
    fun `classical row resolves before opening parts or preserving the queue for a single part`() {
        listOf(
            song("Bilibili||BV1yimQzxE9e"),
            song("Bilibili|44512447102|BV1yimQzxE9e"),
            song("").copy(channelId = "bilibili"),
        ).forEach { song ->
            assertEquals(ExploreSongTapAction.RESOLVE_BILI_PARTS, exploreSongTapAction(song, true))
            assertEquals(ExploreSongTapAction.PICK_BILI_PART, exploreSongTapAction(song, true, 2))
            assertEquals(ExploreSongTapAction.PLAY_BILI_PRESERVING_QUEUE, exploreSongTapAction(song, true, 1))
            assertEquals(ExploreSongTapAction.BILI_PARTS_UNAVAILABLE, exploreSongTapAction(song, true, 0))
        }
    }

    @Test
    fun `official picker behavior and non Bilibili row playback do not change`() {
        val bili = song("Bilibili||BV1yimQzxE9e")
        assertEquals(ExploreSongTapAction.RESOLVE_BILI_PARTS, exploreSongTapAction(bili, false))
        assertEquals(ExploreSongTapAction.PICK_BILI_PART, exploreSongTapAction(bili, false, 2))
        assertEquals(ExploreSongTapAction.PLAY_RESULTS, exploreSongTapAction(bili, false, 1))
        assertEquals(ExploreSongTapAction.PLAY_RESULTS, exploreSongTapAction(bili, false, 0))
        assertEquals(ExploreSongTapAction.PLAY_RESULTS, exploreSongTapAction(song("Netease"), true))
        assertEquals(
            ExploreSongTapAction.PLAY_RESULTS,
            exploreSongTapAction(song("").copy(channelId = "bilibili"), false)
        )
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
