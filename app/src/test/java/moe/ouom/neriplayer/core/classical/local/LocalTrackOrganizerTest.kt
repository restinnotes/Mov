package moe.ouom.neriplayer.core.classical.local

import moe.ouom.neriplayer.core.classical.catalog.Composer
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.Performer
import moe.ouom.neriplayer.core.classical.catalog.PlayableSource
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.Work
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTrackOrganizerTest {
    private fun localSong(
        id: Long,
        name: String,
        artist: String = "Artur Rubinstein",
        album: String = "",
        durationMs: Long = 300_000L,
        fileName: String? = null,
        filePath: String? = null
    ) = SongItem(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = 0L,
        durationMs = durationMs,
        coverUrl = null,
        mediaUri = filePath ?: "/music/$id.flac",
        localFileName = fileName,
        localFilePath = filePath ?: "/music/$id.flac",
        channelId = "local",
        audioId = id.toString()
    )

    @Test
    fun sortByAlbumAndTrack_keepsRubinsteinConcertoAndBachContiguousInMovementOrder() {
        val rubinstein1 = localSong(
            id = 1,
            name = "01. Piano Concerto No. 2 - I. Maestoso",
            album = "Chopin: Piano Concertos (Rubinstein)",
            durationMs = 860_000L,
            fileName = "01 Piano Concerto No. 2 - I. Maestoso.flac"
        )
        val rubinstein2 = localSong(
            id = 2,
            name = "02. Piano Concerto No. 2 - II. Larghetto",
            album = "Chopin: Piano Concertos (Rubinstein)",
            durationMs = 540_000L,
            fileName = "02 Piano Concerto No. 2 - II. Larghetto.flac"
        )
        val rubinstein3 = localSong(
            id = 3,
            name = "03. Piano Concerto No. 2 - III. Allegro vivace",
            album = "Chopin: Piano Concertos (Rubinstein)",
            durationMs = 510_000L,
            fileName = "03 Piano Concerto No. 2 - III. Allegro vivace.flac"
        )
        val bach1 = localSong(
            id = 4,
            name = "01. Goldberg Variations - Aria",
            artist = "Glenn Gould",
            album = "Bach: Goldberg Variations",
            durationMs = 190_000L,
            fileName = "01 Aria.flac"
        )
        val bach2 = localSong(
            id = 5,
            name = "02. Goldberg Variations - Var. 1",
            artist = "Glenn Gould",
            album = "Bach: Goldberg Variations",
            durationMs = 110_000L,
            fileName = "02 Var. 1.flac"
        )
        val bach10 = localSong(
            id = 6,
            name = "10. Goldberg Variations - Var. 9",
            artist = "Glenn Gould",
            album = "Bach: Goldberg Variations",
            durationMs = 95_000L,
            fileName = "10 Var. 9.flac"
        )

        // Scrambled input order (e.g. mixed by duration / download time)
        val scrambled = listOf(rubinstein1, bach10, rubinstein3, bach1, rubinstein2, bach2)
        val sorted = LocalTrackOrganizer.sortByAlbumAndTrack(scrambled)

        assertEquals(
            listOf(bach1, bach2, bach10, rubinstein1, rubinstein2, rubinstein3),
            sorted
        )
    }

    @Test
    fun decodeMediaStoreTrackNumber_handlesDiscAndTrackEncoding() {
        val disc2Track3 = LocalTrackOrganizer.decodeMediaStoreTrackNumber(2003)
        assertEquals(2, disc2Track3.discNumber)
        assertEquals(3, disc2Track3.trackNumber)

        val discNoneTrack7 = LocalTrackOrganizer.decodeMediaStoreTrackNumber(7)
        assertEquals(null, discNoneTrack7.discNumber)
        assertEquals(7, discNoneTrack7.trackNumber)
    }

    @Test
    fun sortByAlbumAndTrack_respectsTagDiscAndTrackHintsOverAlphabeticalTitle() {
        val mvt1 = localSong(id = 1, name = "Maestoso", album = "Concerto", fileName = "Maestoso.flac")
        val mvt2 = localSong(id = 2, name = "Adagio", album = "Concerto", fileName = "Adagio.flac")
        val mvt3 = localSong(id = 3, name = "Presto", album = "Concerto", fileName = "Presto.flac")
        val hints = mapOf(
            mvt1.stableKey() to LocalTrackSortHint(discNumber = 1, trackNumber = 1),
            mvt2.stableKey() to LocalTrackSortHint(discNumber = 1, trackNumber = 2),
            mvt3.stableKey() to LocalTrackSortHint(discNumber = 1, trackNumber = 3)
        )

        val sorted = LocalTrackOrganizer.sortByAlbumAndTrack(listOf(mvt2, mvt3, mvt1), hints)
        assertEquals(listOf(mvt1, mvt2, mvt3), sorted)
    }

    @Test
    fun groupByClassical_groupsByComposerAndWorkInMovementOrder() {
        val chopin1 = localSong(id = 10, name = "I. Maestoso", album = "Recital A", fileName = "1.flac")
        val chopin2 = localSong(id = 11, name = "II. Larghetto", album = "Recital A", fileName = "2.flac")
        val bach1 = localSong(id = 12, name = "Aria", album = "Bach Disc", fileName = "01.flac")
        val other = localSong(id = 13, name = "Podcast Note", artist = "Host", album = "Talks", fileName = "note.mp3")

        val recognitions = mapOf(
            chopin1.stableKey() to RecordingRecognition(
                kind = ContentKind.PERFORMANCE,
                source = PlayableSource("local:10", "local:10", "Recital A", "I. Maestoso"),
                composer = Composer("chopin", "Frédéric Chopin"),
                performers = listOf(Performer("rubinstein", "Artur Rubinstein", setOf("pianist"))),
                works = listOf(Work("op21", "Piano Concerto No. 2", "chopin"))
            ),
            chopin2.stableKey() to RecordingRecognition(
                kind = ContentKind.PERFORMANCE,
                source = PlayableSource("local:11", "local:11", "Recital A", "II. Larghetto"),
                composer = Composer("chopin", "Frédéric Chopin"),
                performers = listOf(Performer("rubinstein", "Artur Rubinstein", setOf("pianist"))),
                works = listOf(Work("op21", "Piano Concerto No. 2", "chopin"))
            ),
            bach1.stableKey() to RecordingRecognition(
                kind = ContentKind.PERFORMANCE,
                source = PlayableSource("local:12", "local:12", "Bach Disc", "Aria"),
                composer = Composer("bach", "Johann Sebastian Bach"),
                performers = listOf(Performer("gould", "Glenn Gould", setOf("pianist"))),
                works = listOf(Work("bwv988", "Goldberg Variations", "bach"))
            ),
            other.stableKey() to RecordingRecognition(
                kind = ContentKind.NON_CLASSICAL,
                source = PlayableSource("local:13", "local:13", "Talks", "Podcast Note")
            )
        )

        val groups = LocalTrackOrganizer.groupByClassical(
            songs = listOf(other, chopin2, bach1, chopin1),
            recognitions = recognitions,
            ungroupedTitle = "其他曲目"
        )

        assertEquals(3, groups.size)
        assertEquals("Frédéric Chopin · Piano Concerto No. 2", groups[0].title)
        assertEquals(listOf(chopin1, chopin2), groups[0].songs)
        assertEquals("Johann Sebastian Bach · Goldberg Variations", groups[1].title)
        assertEquals(listOf(bach1), groups[1].songs)
        assertEquals("Talks", groups[2].title)
        assertEquals(listOf(other), groups[2].songs)
    }

    @Test
    fun naturalCompare_ordersNumbersNumerically() {
        assertTrue(LocalTrackOrganizer.naturalCompare("Track 2", "Track 10") < 0)
        assertTrue(LocalTrackOrganizer.naturalCompare("CD 1 - 09", "CD 1 - 10") < 0)
    }

    @Test
    fun albumOrFolderGroupLabel_hidesManagedDownloadRootAndLegacyNeriPlayerFolder() {
        val biliDownload = SongItem(
            id = 101L,
            name = "Brahms Symphony No.2",
            artist = "天霁通明",
            album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
            albumId = 0L,
            durationMs = 2_500_000L,
            coverUrl = null,
            mediaUri = "/storage/emulated/0/Android/data/moe.ouom.neriplayer/files/Music/NeriPlayer/brahms.m4a",
            localFileName = "brahms.m4a",
            localFilePath = "/storage/emulated/0/Android/data/moe.ouom.neriplayer/files/Music/NeriPlayer/brahms.m4a",
            channelId = "bilibili",
            audioId = "BV123"
        )
        val customDirDownload = biliDownload.copy(
            id = 102L,
            channelId = "netease",
            localFilePath = "/storage/emulated/0/Download/op131.flac"
        )
        val legacyLocalInNeriDir = localSong(
            id = 103L,
            name = "No. 1",
            album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
            filePath = "/storage/emulated/0/Music/NeriPlayer/01.flac"
        )
        val localAlbumFolder = localSong(
            id = 104L,
            name = "No. 2 in A Minor",
            artist = "Alfred Cortot",
            album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
            filePath = "/storage/emulated/0/Music/Alfred Cortot plays Chopin/02.flac"
        )

        assertNull(LocalTrackOrganizer.folderDisplayName(biliDownload))
        assertNull(LocalTrackOrganizer.albumOrFolderGroupLabel(biliDownload))
        assertNull(LocalTrackOrganizer.folderDisplayName(customDirDownload))
        assertNull(LocalTrackOrganizer.albumOrFolderGroupLabel(customDirDownload))
        assertNull(LocalTrackOrganizer.folderDisplayName(legacyLocalInNeriDir))
        assertNull(LocalTrackOrganizer.albumOrFolderGroupLabel(legacyLocalInNeriDir))
        assertEquals("Alfred Cortot plays Chopin", LocalTrackOrganizer.albumOrFolderGroupLabel(localAlbumFolder))

        val groups = LocalTrackOrganizer.groupByAlbumOrFolder(
            songs = listOf(biliDownload, localAlbumFolder),
            ungroupedTitle = "其他曲目"
        )
        assertEquals(listOf("Alfred Cortot plays Chopin", "其他曲目"), groups.map { it.title })
    }
}
