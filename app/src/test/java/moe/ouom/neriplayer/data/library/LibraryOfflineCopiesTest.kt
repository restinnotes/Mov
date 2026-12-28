package moe.ouom.neriplayer.data.library

import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.core.download.catalog.upsertDownloadedSongCatalog
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.ui.screen.playlist.librarySongRowKey
import org.junit.Assert.*
import org.junit.Test

class LibraryOfflineCopiesTest {
    private fun recording(platform: String = "bilibili", part: String = "101") =
        SongItem(42, "Adagio", "Piano", platform, 1, 81000, null, channelId = platform, audioId = "42", subAudioId = part)
    private fun download(row: SongItem, file: String) =
        DownloadedSong(row.id, row.name, row.artist, row.album, file, 5, 10, stableKey = row.stableKey(),
            sourceChannelId = row.channelId, sourceAudioId = row.audioId, sourceSubAudioId = row.subAudioId)

    @Test fun `legacy shared folder needs provenance but private legacy downloads stay accessible`() {
        assertFalse(confirmedLibraryDownload(false, { false }, { false }))
        assertTrue(confirmedLibraryDownload(false, { true }, { false }))
        assertTrue(confirmedLibraryDownload(false, { false }, { true }))
        assertTrue(confirmedLibraryDownload(true, { error("unnecessary IO") }, { false }))
    }

    @Test fun `favorite gets an accessible copy and keeps its source identity and single membership`() {
        val row = recording()
        val favorites = listOf(row)
        val downloads = listOf(download(row, "/d/a.flac"))
        val copies = LibraryOfflineCopies(emptyList(), downloads)
        val playback = favorites.map { copies.playableCopy(it, false) { 5L } ?: it }
        assertEquals(1, playback.size)
        assertEquals(row.stableKey(), playback.single().stableKey())
        assertEquals("/d/a.flac", playback.single().mediaUri)
        assertNull(favorites.single().mediaUri)
        assertNull(LibraryOfflineCopies(emptyList(), emptyList()).playableCopy(row, false) { 99L })
    }

    @Test fun `different Bili CID or provider does not inherit a badge by title artist or numeric id`() {
        val first = recording()
        val second = recording(part = "102")
        val netease = recording("netease")
        val copies = LibraryOfflineCopies(emptyList(), listOf(download(first, "/d/first.m4a")))
        assertNull(copies.playableCopy(second, false) { 10L })
        assertNull(copies.playableCopy(netease, false) { 10L })
        assertEquals(3, listOf(first, second, netease).map { it.stableKey() }.distinct().size)
        // Publishing the optimistic catalogue for the second part must not drop the first.
        assertEquals(2, upsertDownloadedSongCatalog(listOf(download(first, "/d/1")), download(second, "/d/2")).size)
    }

    @Test fun `missing or truncated catalog entries and inaccessible SAF grants are not offline`() {
        val row = recording()
        val saved = download(row, "/d/a.flac")
        for (size in listOf(null, 0L, 4L)) {
            val copies = LibraryOfflineCopies(emptyList(), listOf(saved))
            assertNull(copies.playableCopy(row, false) { size })
            assertNull(copies.playableCopy(saved.toPlaybackSongItem(), true) { size })
        }
        val local = row.copy(mediaUri = "content://media/external/audio/8", sourceStableKey = row.stableKey())
        val copies = LibraryOfflineCopies(listOf(local), emptyList())
        assertNull(copies.playableCopy(row, false) { null })
        assertNotNull(copies.playableCopy(row, false) { 2048L })
    }

    @Test fun `in a storage folder assess the listed file itself not another copy of its recording`() {
        val row = recording()
        val imported = row.copy(mediaUri = "content://media/7", sourceStableKey = row.stableKey())
        val saved = download(row, "/d/a.flac")
        val verifiedSize: (String) -> Long? = { if (it == imported.mediaUri) 11L else null }
        val copies = LibraryOfflineCopies(listOf(imported), listOf(saved))
        assertNull(copies.playableCopy(saved.toPlaybackSongItem(), true, verifiedSize))
        assertEquals(imported.mediaUri, copies.playableCopy(row, false, verifiedSize)?.mediaUri)
    }

    @Test fun `legacy unidentified download remains visible in its own folder but cannot guess remote favorite`() {
        val row = recording()
        val legacy = DownloadedSong(row.id, row.name, row.artist, row.album, "/legacy.flac", 5, 10)
        val copies = LibraryOfflineCopies(emptyList(), listOf(legacy))
        assertNull(copies.playableCopy(row, false) { 5 })
        assertNotNull(copies.playableCopy(legacy.toPlaybackSongItem(), true) { 5 })
    }

    @Test fun `two downloaded files for one recording do not share a selection or deletion key`() {
        val row = recording()
        val one = download(row, "/one.flac").toPlaybackSongItem()
        val two = download(row, "/two.flac").toPlaybackSongItem()
        assertEquals(librarySongRowKey(one, false), librarySongRowKey(two, false))
        assertNotEquals(librarySongRowKey(one, true), librarySongRowKey(two, true))
    }

    @Test fun `no streaming url metadata match or cache presence makes a favorite offline`() {
        val remote = recording().copy(streamUrl = "https://example.invalid/stream")
        val other = recording().copy(channelId = "local", mediaUri = "content://media/audio/51")
        val copies = LibraryOfflineCopies(listOf(other), emptyList())
        var probes = 0
        assertNull(copies.playableCopy(remote, false) { probes++; 99L })
        assertEquals(0, probes)
    }
}
