package moe.ouom.neriplayer.ui.screen.tab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScreenYouTubeGateTest {

    @Test
    fun `existing local and favorite destinations still resolve without renaming stored playlists`() {
        for (legacy in listOf(LibraryTab.LOCAL, LibraryTab.FAVORITE)) {
            assertEquals(LibraryTab.COLLECTION, legacy.asVisibleLibraryTab(classical = true))
            assertEquals(legacy, legacy.asVisibleLibraryTab(classical = false))
        }
        assertEquals(LibraryTab.OFFLINE, LibraryTab.OFFLINE.asVisibleLibraryTab(classical = true))
        assertEquals(LibraryTab.NETEASE, LibraryTab.NETEASEALBUM.asVisibleLibraryTab(classical = true))
        assertFalse(LibraryTab.OFFLINE in libraryTabDisplayOrder(isInternational = false))
    }

    @Test
    fun `classical shows collection and offline ahead of online sources in both regions`() {
        val expected = listOf(LibraryTab.COLLECTION, LibraryTab.OFFLINE, LibraryTab.BILI, LibraryTab.YTMUSIC)
        assertEquals(expected, libraryTabDisplayOrder(isInternational = false, classical = true))
        assertEquals(expected, libraryTabDisplayOrder(isInternational = true, classical = true))
    }

    @Test
    fun `classical respects YouTube switch`() {
        assertEquals(
            listOf(LibraryTab.COLLECTION, LibraryTab.OFFLINE, LibraryTab.BILI),
            libraryTabDisplayOrder(isInternational = true, youtubeEnabled = false, classical = true)
        )
    }

    @Test
    fun `classical shows Netease only with a signed in account`() {
        for (international in listOf(false, true)) {
            for (youtube in listOf(false, true)) {
                for (signedIn in listOf(false, true)) {
                    val tabs = libraryTabDisplayOrder(
                        isInternational = international,
                        youtubeEnabled = youtube,
                        classical = true,
                        neteaseLoggedIn = signedIn
                    )
                    val expected = listOf(LibraryTab.COLLECTION, LibraryTab.OFFLINE, LibraryTab.BILI) +
                        (if (youtube) listOf(LibraryTab.YTMUSIC) else emptyList()) +
                        (if (signedIn) listOf(LibraryTab.NETEASE) else emptyList())
                    assertEquals(expected, tabs)
                    assertFalse(tabs.contains(LibraryTab.QQMUSIC))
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
