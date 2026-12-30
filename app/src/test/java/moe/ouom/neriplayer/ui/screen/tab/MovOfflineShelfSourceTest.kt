package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MovOfflineShelfSourceTest {
    private fun song(
        id: Long,
        channelId: String?,
        album: String = LocalSongSupport.LOCAL_ALBUM_IDENTITY
    ) = SongItem(
        id = id,
        name = "Track $id",
        artist = "Artist",
        album = album,
        albumId = 0L,
        durationMs = 120_000L,
        coverUrl = null,
        channelId = channelId
    )

    private fun downloaded(
        id: Long,
        sourceChannelId: String?,
        album: String = "Album"
    ) = DownloadedSong(
        id = id,
        name = "Track $id",
        artist = "Artist",
        album = album,
        filePath = "/music/$id.m4a",
        fileSize = 1024L,
        downloadTime = 1_000L,
        sourceChannelId = sourceChannelId
    )

    @Test
    fun resolveOfflineSourceFilter_classifiesAllDownloadSourcesAndImports() {
        assertEquals(
            OfflineSourceFilter.BILIBILI,
            resolveOfflineSourceFilter(song(1, "bilibili"), isImported = false, downloaded(1, "bilibili"))
        )
        assertEquals(
            OfflineSourceFilter.NETEASE,
            resolveOfflineSourceFilter(song(2, "netease"), isImported = false, downloaded(2, "netease"))
        )
        assertEquals(
            OfflineSourceFilter.QQ,
            resolveOfflineSourceFilter(song(3, "qq"), isImported = false, downloaded(3, "qq"))
        )
        assertEquals(
            OfflineSourceFilter.YOUTUBE,
            resolveOfflineSourceFilter(song(4, "youtubeMusic"), isImported = false, downloaded(4, "youtubeMusic"))
        )
        assertEquals(
            OfflineSourceFilter.LOCAL,
            resolveOfflineSourceFilter(song(5, "local"), isImported = true, downloadedSong = null)
        )
        assertEquals(
            OfflineSourceFilter.BILIBILI,
            resolveOfflineSourceFilter(song(6, null, album = "Bilibili|123"), isImported = false, downloaded(6, null, album = "Bilibili|123"))
        )
        assertEquals(
            OfflineSourceFilter.OTHER,
            resolveOfflineSourceFilter(song(7, null), isImported = false, downloaded(7, null))
        )
    }
}
