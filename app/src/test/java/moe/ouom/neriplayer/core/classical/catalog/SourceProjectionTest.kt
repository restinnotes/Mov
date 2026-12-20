package moe.ouom.neriplayer.core.classical.catalog

import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.*
import org.junit.Test

class SourceProjectionTest {
    @Test
    fun actualAudioAlbumSuppliesAParentButAStreamingPlaylistIsNotAComposer() {
        val file = SongItem(42,"Symphony No. 3","","Brahms Symphonies",0,400_000,null,channelId = "local")
        val engine = RecognitionEngine(bootstrapFixture())
        assertEquals("local:brahms-op90", engine.recognize(basicSource(file)).works.single().id)
        assertTrue(engine.recognize(basicSource(file.copy(album = ""))).works.isEmpty())
        assertTrue(engine.recognize(basicSource(file.copy(channelId = "youtube"))).works.isEmpty())
    }

    @Test
    fun biliPartUsesTheRawIdentityInsteadOfTheUpOrAnEditedName() {
        val s =
            SongItem(
                42,
                "edited",
                "Schnabel",
                "Bilibili|1234|BV1234567890|贝多芬奏鸣曲全集",
                0,
                400_000,
                null,
                originalName = "钢琴奏鸣曲 Op.111",
                channelId = "bilibili",
                audioId = "42",
                subAudioId = "1234",
            )
        val source = basicSource(s)
        assertEquals("bilibili:BV1234567890:1234", source.id)
        assertEquals("bilibili:BV1234567890", source.groupId)
        assertEquals("贝多芬奏鸣曲全集", source.parentTitle)
        assertEquals("钢琴奏鸣曲 Op.111", source.partTitle)
        // A legacy split part put an uploader OR a performer in SongItem.artist. Do not invent
        // either.
        assertEquals("", source.artistCredit)
        assertEquals("", source.uploader)
    }

    @Test
    fun rootUploaderAndNeteaseTrackArtistAreNotInterchangeable() {
        val root =
            SongItem(
                42,
                "贝多芬 Op.111",
                "Artur Schnabel",
                "Bilibili||BV1234567890|贝多芬 Op.111",
                0,
                420_000,
                null,
                channelId = "bilibili",
            )
        val p = basicSource(root)
        assertEquals("Artur Schnabel", p.uploader)
        assertTrue(RecognitionEngine(bootstrapFixture()).recognize(p).performers.isEmpty())
        val official = root.copy(album = "", channelId = "netease", artist = "Artur Schnabel")
        assertEquals(
            setOf("local:schnabel"),
            RecognitionEngine(bootstrapFixture())
                .recognize(basicSource(official))
                .performers
                .map { it.id }
                .toSet(),
        )
    }
}
