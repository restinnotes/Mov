package moe.ouom.neriplayer.util.platform

import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeExternalNavigatorTest {

    @Test
    fun `fromSong builds canonical watch url with optional playlist and timestamp`() {
        val song = SongItem(
            id = 42L,
            name = "Goldberg Variations",
            artist = "Glenn Gould",
            album = "Bach",
            albumId = 0L,
            durationMs = 240_000L,
            coverUrl = null,
            mediaUri = "ytmusic://video/dQw4w9WgXcQ?playlistId=PL123",
            channelId = "youtubeMusic",
            audioId = "dQw4w9WgXcQ"
        )

        val target = YouTubeExternalTarget.fromSong(song, progressMs = 65_400L)
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123&t=65s",
            target?.webUrl
        )
    }

    @Test
    fun `fromSong falls back to channelId and audioId when mediaUri is absent`() {
        val song = SongItem(
            id = 43L,
            name = "Symphony No. 9",
            artist = "Karajan",
            album = "Beethoven",
            albumId = 0L,
            durationMs = 300_000L,
            coverUrl = null,
            mediaUri = null,
            channelId = "youtubeMusic",
            audioId = "abcDEF12345"
        )

        val target = YouTubeExternalTarget.fromSong(song)
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", target?.webUrl)
    }

    @Test
    fun `fromSong returns null for non-youtube songs`() {
        val song = SongItem(
            id = 100L,
            name = "Netease Song",
            artist = "Artist",
            album = "Album",
            albumId = 1L,
            durationMs = 1000L,
            coverUrl = null,
            channelId = "netease",
            audioId = "100"
        )
        assertNull(YouTubeExternalTarget.fromSong(song))
    }

    @Test
    fun `fromPlaylist strips VL prefix and fromCreator builds channel url`() {
        val playlist = YouTubeMusicPlaylist(
            browseId = "VLPL999",
            playlistId = "",
            title = "Classical",
            subtitle = "",
            coverUrl = "",
            trackCount = 10
        )
        assertEquals(
            "https://www.youtube.com/playlist?list=PL999",
            YouTubeExternalTarget.fromPlaylist(playlist)?.webUrl
        )

        val creator = YouTubeMusicCreatorSummary(
            browseId = "UC12345",
            title = "Berlin Philharmonic",
            subtitle = "",
            coverUrl = ""
        )
        assertEquals(
            "https://www.youtube.com/channel/UC12345",
            YouTubeExternalTarget.fromCreator(creator)?.webUrl
        )
    }
}
