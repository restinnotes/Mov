package moe.ouom.neriplayer.data.platform.netease

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.parseNeteaseSearchSongs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeteaseVipSupportTest {

    @Test
    fun `fromFee classifies vip and paid album only`() {
        assertEquals(NeteaseAccessTag.VIP, NeteaseAccessTag.fromFee(1))
        assertEquals(NeteaseAccessTag.PAID_ALBUM, NeteaseAccessTag.fromFee(4))
        assertNull(NeteaseAccessTag.fromFee(0))
        assertNull(NeteaseAccessTag.fromFee(8))
        assertNull(NeteaseAccessTag.fromFee(null))
    }

    @Test
    fun `parseNeteaseSongFee prefers restricted fee from song or privilege`() {
        val songJson = JSONObject("""{"id":1001,"fee":0,"privilege":{"fee":1}}""")
        assertEquals(1, parseNeteaseSongFee(songJson))

        val paidFromTopPrivilege = JSONObject("""{"id":1002,"fee":0}""")
        assertEquals(4, parseNeteaseSongFee(paidFromTopPrivilege, privilegeFee = 4))

        val freeSong = JSONObject("""{"id":1003,"fee":8}""")
        assertEquals(8, parseNeteaseSongFee(freeSong))
    }

    @Test
    fun `parseNeteaseSearchSongs populates neteaseFee and access tag`() {
        val raw = """
            {
              "code": 200,
              "result": {
                "songs": [
                  {
                    "id": 101,
                    "name": "VIP Song",
                    "fee": 1,
                    "dt": 210000,
                    "ar": [{"id": 1, "name": "Artist A"}],
                    "al": {"id": 10, "name": "Album A", "picUrl": "http://p1.music.126.net/a.jpg"}
                  },
                  {
                    "id": 102,
                    "name": "Free Song",
                    "fee": 8,
                    "dt": 180000,
                    "ar": [{"id": 2, "name": "Artist B"}],
                    "al": {"id": 20, "name": "Album B", "picUrl": "https://p1.music.126.net/b.jpg"}
                  }
                ]
              }
            }
        """.trimIndent()

        val songs = parseNeteaseSearchSongs(raw)
        assertEquals(2, songs.size)
        assertEquals(1, songs[0].neteaseFee)
        assertEquals(NeteaseAccessTag.VIP, songs[0].neteaseAccessTag())
        assertEquals(8, songs[1].neteaseFee)
        assertNull(songs[1].neteaseAccessTag())
    }

    @Test
    fun `songItem neteaseAccessTag ignores non-netease songs without fee`() {
        val bili = SongItem(
            id = 1L,
            name = "Bili Track",
            artist = "UP",
            album = "Bilibili",
            albumId = 0L,
            durationMs = 1000L,
            coverUrl = null,
            channelId = "bilibili"
        )
        assertNull(bili.neteaseAccessTag())
    }
}
