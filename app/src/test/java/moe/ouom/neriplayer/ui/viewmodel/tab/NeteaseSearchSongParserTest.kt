package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.api.netease.NeteaseApiException
import moe.ouom.neriplayer.core.api.netease.NeteaseRiskControlException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseSearchSongParserTest {

    @Test
    fun `search parser preserves album id and netease source metadata`() {
        val raw = """
            {
              "code": 200,
              "result": {
                "songs": [
                  {
                    "id": 7,
                    "name": "Demo Song",
                    "dt": 1234,
                    "ar": [{ "id": 8, "name": "Demo Artist" }],
                    "al": {
                      "id": 99,
                      "name": "Demo Album",
                      "picUrl": "http://example.test/cover.jpg"
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val song = parseNeteaseSearchSongs(raw).single()

        assertEquals(99L, song.albumId)
        assertEquals("Demo Album", song.album)
        assertEquals("https://example.test/cover.jpg", song.coverUrl)
        assertEquals("netease", song.channelId)
        assertEquals("7", song.audioId)
    }

    @Test
    fun `playlist search parser returns summaries and total count`() {
        val raw = """
            {
              "code": 200,
              "result": {
                "playlistCount": 31,
                "playlists": [
                  {
                    "id": 44,
                    "name": "Demo Playlist",
                    "coverImgUrl": "http://example.test/playlist.jpg",
                    "playCount": 12345,
                    "trackCount": 20
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = parseNeteaseSearchResults(raw, NeteaseExploreSearchType.PLAYLIST)
        val playlist = (parsed.items.single() as ExploreSearchResult.Playlist).playlist

        assertEquals(31, parsed.totalCount)
        assertEquals(44L, playlist.id)
        assertEquals("Demo Playlist", playlist.name)
        assertEquals("https://example.test/playlist.jpg", playlist.picUrl)
        assertEquals(12345L, playlist.playCount)
        assertEquals(20, playlist.trackCount)
    }

    @Test
    fun `artist search parser returns artist metadata and total count`() {
        val raw = """
            {
              "code": 200,
              "result": {
                "artistCount": 9,
                "artists": [
                  {
                    "id": 55,
                    "name": "Demo Artist",
                    "picUrl": "http://example.test/artist.jpg",
                    "musicSize": 18,
                    "albumSize": 4
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = parseNeteaseSearchResults(raw, NeteaseExploreSearchType.ARTIST)
        val artist = (parsed.items.single() as ExploreSearchResult.Artist).result

        assertEquals(9, parsed.totalCount)
        assertEquals(55L, artist.artist.id)
        assertEquals("Demo Artist", artist.artist.name)
        assertEquals("https://example.test/artist.jpg", artist.picUrl)
        assertEquals(18, artist.musicSize)
        assertEquals(4, artist.albumSize)
    }

    @Test
    fun `podcast and voice search parsers extract radio and playable episodes`() {
        val podcastRaw = """
            {
              "code": 200,
              "result": {
                "djRadiosCount": 5,
                "djRadios": [
                  {
                    "id": 9001,
                    "name": "Classical Talk",
                    "picUrl": "http://example.test/podcast.jpg",
                    "programCount": 42,
                    "subCount": 1200,
                    "desc": "Weekly symphony notes",
                    "dj": { "nickname": "Host A" }
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedPodcast = parseNeteaseSearchResults(podcastRaw, NeteaseExploreSearchType.PODCAST)
        val podcast = (parsedPodcast.items.single() as ExploreSearchResult.NeteasePodcast).podcast
        assertEquals(5, parsedPodcast.totalCount)
        assertEquals(9001L, podcast.id)
        assertEquals("Classical Talk", podcast.name)
        assertEquals("Host A", podcast.djName)
        assertEquals("https://example.test/podcast.jpg", podcast.picUrl)
        assertEquals(42, podcast.programCount)

        val programsRaw = """
            {
              "code": 200,
              "programs": [
                {
                  "id": 333,
                  "name": "Ep 1: Op.110",
                  "duration": 1800000,
                  "coverUrl": "http://example.test/ep1.jpg",
                  "dj": { "nickname": "Host A" },
                  "radio": { "id": 9001, "name": "Classical Talk" },
                  "mainSong": { "id": 777888, "name": "Ep 1: Op.110", "duration": 1800000 }
                }
              ]
            }
        """.trimIndent()
        val episodes = parseNeteaseDjRadioPrograms(programsRaw)
        val ep = episodes.single()
        assertEquals(777888L, ep.id)
        assertEquals("netease", ep.channelId)
        assertEquals("777888", ep.audioId)
        assertEquals("program:333", ep.subAudioId)
        assertEquals("Classical Talk", ep.album)
        assertEquals("Host A", ep.artist)
    }

    @Test
    fun `non success response throws NeteaseApiException`() {
        val apiError = assertThrows(NeteaseApiException::class.java) {
            parseNeteaseSearchResults(raw = """{"code":500}""", type = NeteaseExploreSearchType.SONG)
        }
        assertEquals(500, apiError.code)

        val riskError = assertThrows(NeteaseRiskControlException::class.java) {
            parseNeteaseSearchResults(
                raw = """{"code":-462,"data":{"blockText":"verify"}}""",
                type = NeteaseExploreSearchType.PLAYLIST
            )
        }
        assertEquals(-462, riskError.code)
        assertEquals("verify", riskError.serverMessage)
    }
}
