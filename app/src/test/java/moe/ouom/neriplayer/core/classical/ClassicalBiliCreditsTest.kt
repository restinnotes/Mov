package moe.ouom.neriplayer.core.classical

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.classical.source.BiliSourceIntro
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalBiliCreditsTest {
    @Test
    fun onlyMatchingFirstPartyOwnerCanNameTheUploader() {
        val song = biliSong().copy(customArtist = "科尔托")
        val target = song.classicalBiliUploaderTarget()
        assertEquals(ClassicalBiliUploaderTarget.ByBvid(BVID), target)
        assertEquals("阿图尔_施纳贝尔", target.verifiedBiliUploaderName(intro()))
        assertNull(target.verifiedBiliUploaderName(null))
        assertNull(target.verifiedBiliUploaderName(intro().copy(bvid = "BVstale")))
        assertNull(target.verifiedBiliUploaderName(intro().copy(uploaderMid = 0L)))
        assertNull(target.verifiedBiliUploaderName(intro().copy(uploaderName = " ")))
        assertNull(song.copy(album = "Bilibili||BVnext").classicalBiliUploaderTarget()
            .verifiedBiliUploaderName(intro()))
    }

    @Test
    fun explicitlyStoredAidWorksButNotSyntheticLegacySongId() {
        val legacy = biliSong().copy(id = 4_200_001L, album = "Bilibili", audioId = null)
        assertTrue(legacy.isClassicalBiliCreditSource())
        assertNull(legacy.classicalBiliUploaderTarget())

        val target = legacy.copy(audioId = "42").classicalBiliUploaderTarget()
        assertEquals(ClassicalBiliUploaderTarget.ByAid(42L), target)
        assertEquals("阿图尔_施纳贝尔", target.verifiedBiliUploaderName(intro()))
        assertNull(target.verifiedBiliUploaderName(intro().copy(aid = 24L)))
    }

    @Test
    fun explicitUploaderTargetRejectsWrongVideoAndDoesNotInventAFallbackName() {
        val modern = ClassicalBiliUploaderTarget.ByBvid(BVID)
        val response = BiliClient.VideoBasicInfo(
            aid = 42L,
            bvid = BVID,
            title = "Chopin played by Cortot",
            coverUrl = "",
            desc = "",
            durationSec = 60,
            ownerMid = 123L,
            ownerName = "阿图尔_施纳贝尔",
            ownerFace = "",
            stats = BiliClient.VideoStats(0, 0, 0, 0, 0, 0, 0),
            pages = emptyList()
        )
        assertEquals(123L, modern.verifiedBiliUploader(response)?.mid)
        assertNull(modern.verifiedBiliUploader(response.copy(bvid = "BVother")))
        assertNull(modern.verifiedBiliUploader(response.copy(ownerName = "")))
        assertNull(ClassicalBiliUploaderTarget.ByAid(42L, cid = 99L).verifiedBiliUploader(response))
    }

    @Test
    fun aMusicOrLocalAlbumDoesNotBecomeAnUploaderLink() {
        val song = biliSong().copy(album = "Bilibili tribute album", channelId = "netease")
        assertFalse(song.isClassicalBiliCreditSource())
        assertNull(song.classicalBiliUploaderTarget())
        assertNull(song.copy(album = "Bilibili").classicalBiliUploaderTarget())
    }

    private fun biliSong() = SongItem(
        id = 42L,
        name = "Chopin played by Cortot - Allegro",
        artist = "Allegro",
        album = "Bilibili||$BVID",
        albumId = 0L,
        durationMs = 60_000L,
        coverUrl = null,
        channelId = "bilibili",
        audioId = "42"
    )

    private fun intro() = BiliSourceIntro(
        bvid = BVID,
        aid = 42L,
        title = "Chopin played by Cortot",
        coverUrl = null,
        uploaderName = " 阿图尔_施纳贝尔 ",
        uploaderMid = 123L,
        pubdateSec = 0L,
        desc = "",
        sourceUrl = ""
    )

    private companion object {
        const val BVID = "BVexample"
    }
}
