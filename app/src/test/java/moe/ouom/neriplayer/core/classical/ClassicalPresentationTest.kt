package moe.ouom.neriplayer.core.classical

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.api.bili.biliPageTitle
import moe.ouom.neriplayer.core.classical.catalog.singleBiliTitle
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ClassicalPresentationTest {
    @Test fun cachedSinglePageUsesPublicTitleRegardlessOfLengthAndOnlyForMatchingCid() {
        val raw = org.json.JSONObject("""{"title":"Bach","parts":{"123":"long_internal_filename_1080p.mp4"}}""")
        assertEquals("Bach", raw.singleBiliTitle("123"))
        assertEquals("Bach", raw.singleBiliTitle(null))
        assertEquals(null, raw.singleBiliTitle("456"))
        raw.getJSONObject("parts").put("456", "Adagio")
        assertEquals(null, raw.singleBiliTitle("123"))
        assertEquals("Adagio", biliPageTitle("Bach", "Adagio", 2))
        assertEquals("file", biliPageTitle("", "file", 1))
    }

    private fun song(id: Long, bvid: String? = null, cid: Long = id) = SongItem(
        id = id,
        name = "Work $id, part $cid",
        artist = "Artist",
        album = bvid?.let { buildBiliSongAlbum(cid = cid, bvid = it) } ?: "Album",
        albumId = 0L,
        durationMs = 60_000L,
        coverUrl = null,
        channelId = if (bvid != null) "bilibili" else null,
        audioId = if (bvid != null) id.toString() else null,
        subAudioId = if (bvid != null) cid.toString() else null
    )

    @Test
    fun `recent works keep exactly one card per manuscript and replay the last CID`() {
        val latest = song(1, "BV1first", 3).copy(
            album = buildBiliSongAlbum(3, "BV1first", "One manuscript"), name = "Finale"
        )
        val earlier = song(1, "BV1first", 1).copy(name = "First movement")
        val single = song(2, "BV1second", 4).copy(name = "One movement")
        val shown = classicalRecentWorks(listOf(latest, single, earlier, latest))
        assertEquals(listOf("One manuscript", "One movement"), shown.map { it.title })
        assertEquals("Finale", shown.first().lastPartTitle)
        assertNull(shown.last().lastPartTitle)
        assertSame(latest, shown.first().song)
        assertEquals("3", shown.first().song.subAudioId)
        assertSame(single, shown.last().song)
    }

    @Test
    fun `same title across uploads and sources never hides a recording`() {
        val b1 = song(1, "BV1one", 10).copy(name = "Sonata")
        val b2 = song(2, "BV1two", 10).copy(name = "Sonata")
        val y = song(1).copy(name = "Sonata", channelId = "youtubeMusic", audioId = "officialVideo")
        val n = song(1).copy(name = "Sonata", channelId = "netease", audioId = "1")
        assertEquals(listOf(b1, b2, y, n), classicalRecentWorks(listOf(b1, b2, y, n)).map { it.song })
        assertEquals(listOf(MovRecordingSource.BILIBILI, MovRecordingSource.BILIBILI,
            MovRecordingSource.YOUTUBE, MovRecordingSource.NETEASE),
            classicalRecentWorks(listOf(b1, b2, y, n)).map { it.source })
    }

    @Test
    fun `legacy AV uses official parent map without replacing the stored played object`() {
        val older = song(12, "BV1explicit", 7).copy(album = buildBiliSongAlbum(7, "BV1explicit", "Album"))
        val newest = older.copy(album = buildBiliSongAlbum(8), subAudioId = "8", name = "Latest movement")
        val shown = classicalRecentWorks(listOf(newest, older))
        assertEquals(1, shown.size)
        assertEquals("Album", shown.single().title)
        assertEquals("bili:bv:BV1explicit", shown.single().key)
        assertSame(newest, shown.single().song)
    }

    @Test
    fun `saved Bilibili part labels do not change the historical recording identity`() {
        val part = BiliClient.VideoPage(100L, 4, "Finale", 60, 1920, 1080)
        val fresh = buildBiliPartSong(part, 42L, "BV1meta", "Parent|Title", "UP", "", pageCount = 2)
        assertEquals(buildBiliSongAlbum(100L, "BV1meta", "Parent|Title"), fresh.album)
        assertEquals("Parent Title", fresh.biliVideoTitleOrNull())
        assertEquals(song(42L, "BV1meta", 100L).stableKey(), fresh.stableKey())
    }

    @Test
    fun `long queue durations keep hours without minute rollover`() {
        assertEquals("0:00", formatClassicalDuration(-1))
        assertEquals("59:59", formatClassicalDuration(3_599_999))
        assertEquals("1:00:00", formatClassicalDuration(3_600_000))
        assertEquals("1:57:43", formatClassicalDuration(7_063_000))
    }

    @Test
    fun `playing manuscript is hidden without changing the latest order of other recordings`() {
        val old = song(12, "BV1explicit", 7).copy(name = "Sonata")
        val latestLegacy = old.copy(album = buildBiliSongAlbum(8), subAudioId = "8")
        val otherBili = song(13, "BV1other", 9).copy(name = "Sonata")
        val netease = song(12).copy(name = "Sonata", channelId = "netease", audioId = "12")
        val history = listOf(latestLegacy, otherBili, netease, old)
        assertEquals(listOf(otherBili, netease), classicalRecentWorks(history, old).map { it.song })
        assertEquals(listOf(latestLegacy, otherBili, netease), classicalRecentWorks(history).map { it.song })
        assertSame(latestLegacy, history.first())
        assertSame(old, history.last())
    }

    @Test
    fun `current manuscript is hidden from browsing but not its containing collection`() {
        fun entry(id: Long, source: String, bvid: String? = null) =
            moe.ouom.neriplayer.data.playlist.usage.UsageEntry(
                id = id, name = "Same title", picUrl = null, trackCount = 2,
                source = source, lastOpened = 10, openCount = 1, browseId = bvid,
            )
        val current = song(12, "BV1explicit", 7)
        val group = entry(12, "biliVideo", "BV1explicit")
        val legacy = entry(12, "biliVideo")
        val collection = entry(12, "bili", "BV1explicit")
        val other = entry(12, "biliVideo", "BV1other")
        val entries = listOf(group, collection, other, legacy)
        assertEquals(listOf(collection, other), classicalRecentBrowsingEntries(entries, current))
        assertEquals(entries, classicalRecentBrowsingEntries(entries, null))
    }
}
