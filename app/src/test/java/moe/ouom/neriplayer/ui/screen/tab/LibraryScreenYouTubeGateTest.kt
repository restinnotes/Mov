package moe.ouom.neriplayer.ui.screen.tab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScreenYouTubeGateTest {

    @Test
    fun `existing local and favorite destinations still resolve without renaming stored playlists`() {
        assertEquals(LibraryTab.LOCAL, LibraryTab.LOCAL.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.COLLECTION, LibraryTab.FAVORITE.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.FAVORITE, LibraryTab.FAVORITE.asVisibleLibraryTab(classical = false))
        assertEquals(LibraryTab.OFFLINE, LibraryTab.OFFLINE.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.NETEASE, LibraryTab.NETEASEALBUM.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.COLLECTION, LibraryTab.YTMUSIC.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.YTMUSIC, LibraryTab.YTMUSIC.asVisibleLibraryTab(classical = false))
        assertFalse(LibraryTab.OFFLINE in libraryTabDisplayOrder(isInternational = false))
    }

    @Test
    fun `classical excludes youtube and shows local and offline as peer filters in both regions`() {
        val expected = listOf(LibraryTab.COLLECTION, LibraryTab.LOCAL, LibraryTab.BILI, LibraryTab.NETEASE, LibraryTab.QQMUSIC, LibraryTab.OFFLINE)
        assertEquals(expected, libraryTabDisplayOrder(isInternational = false, classical = true))
        assertEquals(expected, libraryTabDisplayOrder(isInternational = true, classical = true))
    }

    @Test
    fun `classical omits YouTube even when YouTube is enabled`() {
        assertEquals(
            listOf(LibraryTab.COLLECTION, LibraryTab.LOCAL, LibraryTab.BILI, LibraryTab.NETEASE, LibraryTab.QQMUSIC, LibraryTab.OFFLINE),
            libraryTabDisplayOrder(isInternational = true, youtubeEnabled = true, classical = true)
        )
    }

    @Test
    fun `classical retains scope order across login and locale`() {
        for (international in listOf(false, true)) {
            for (youtube in listOf(false, true)) {
                for (signedIn in listOf(false, true)) {
                    val tabs = libraryTabDisplayOrder(
                        isInternational = international,
                        youtubeEnabled = youtube,
                        classical = true,
                        neteaseLoggedIn = signedIn
                    )
                    val expected = listOf(
                        LibraryTab.COLLECTION,
                        LibraryTab.LOCAL,
                        LibraryTab.BILI,
                        LibraryTab.NETEASE,
                        LibraryTab.QQMUSIC,
                        LibraryTab.OFFLINE
                    )
                    assertEquals(expected, tabs)
                    assertFalse(tabs.contains(LibraryTab.YTMUSIC))
                    assertEquals(LibraryTab.QQMUSIC, LibraryTab.QQMUSIC.asVisibleLibraryTab(classical = true))
                }
            }
        }
    }

    @Test
    fun `library tabs exclude YouTube when disabled`() {
        val tabs = libraryTabDisplayOrder(
            isInternational = true,
            youtubeEnabled = false
        )

        assertFalse(tabs.contains(LibraryTab.YTMUSIC))
        assertTrue(tabs.contains(LibraryTab.NETEASE))
        assertTrue(tabs.contains(LibraryTab.BILI))
    }
}
