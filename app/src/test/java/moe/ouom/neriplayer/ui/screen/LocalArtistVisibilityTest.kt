package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.playlist.usage.UsageEntry
import moe.ouom.neriplayer.ui.screen.tab.matchesLocalLibrarySearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalArtistVisibilityTest {
    @Test
    fun savedLocalArtistCategoryAndDetailAreUnavailableOnlyInClassical() {
        assertEquals(LOCAL_CATEGORY_PLAYLIST, visibleLocalLibraryCategory(LOCAL_CATEGORY_ARTIST, false))
        assertEquals(LOCAL_CATEGORY_PLAYLIST, visibleLocalLibraryCategory(9, false))
        assertNull(restoredLocalArtistName("艺人旧条目", false))
        assertEquals(LOCAL_CATEGORY_ARTIST, visibleLocalLibraryCategory(LOCAL_CATEGORY_ARTIST, true))
        assertEquals("艺人旧条目", restoredLocalArtistName("艺人旧条目", true))
        assertNull(restoredLocalArtistName(9, true))
    }

    @Test
    fun filteringLegacyArtistRecentsLeavesOrdinaryEntriesAndStoredListUntouched() {
        val local = entry(1L, "local")
        val artist = entry(1L, "localArtist")
        val bili = entry(2L, "bili")
        val netease = entry(3L, "netease")
        val saved = listOf(artist, local, bili, entry(4L, "LOCALARTIST"), netease)
        assertEquals(listOf(local, bili, netease), visibleLibraryUsageEntries(saved, false))
        assertSame(saved, visibleLibraryUsageEntries(saved, true))
        assertSame(artist, saved.first())
        assertEquals(5, saved.size)
    }

    @Test
    fun libraryPlaylistsStillMatchNamesFromTheTrackTitleAndDisplayCredit() {
        val track = SongItem(
            id = 42L,
            name = "Chopin played by Cortot",
            artist = "阿图尔_施纳贝尔",
            album = "Bilibili",
            albumId = 0L,
            durationMs = 60_000L,
            coverUrl = null
        )
        assertTrue(track.matchesLocalLibrarySearch(" cortot "))
        assertTrue(track.matchesLocalLibrarySearch("施纳贝尔"))
        assertTrue(track.copy(customArtist = "科尔托").matchesLocalLibrarySearch("科尔托"))
        assertFalse(track.matchesLocalLibrarySearch("Gould"))
    }

    private fun entry(id: Long, source: String) = UsageEntry(
        id = id,
        name = source,
        picUrl = null,
        trackCount = 1,
        source = source,
        lastOpened = 100L,
        openCount = 1
    )
}
