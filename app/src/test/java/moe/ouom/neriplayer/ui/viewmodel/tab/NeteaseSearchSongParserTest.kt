package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.api.netease.NeteaseApiException
import moe.ouom.neriplayer.core.api.netease.NeteaseRiskControlException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseSearchSongParserTest {

    @Test
    fun albumSearchKeepsDifferentEditionsAndCountsRawRowsForPaging() {
        val page = parseNeteaseSearchResults(
            """{"code":200,"result":{"albumCount":5,"albums":[
                {"id":7,"name":"Symphonies","size":12,"picUrl":"http://cover",
                 "artists":[{"name":"A"},{"name":"B"},{"name":"A"}],"publishTime":1609430400000},
                {"id":7,"name":"Symphonies"},{"id":0,"name":"Invalid"},
                {"id":8,"name":"Symphonies","artist":{"name":"C"}}
            ]}}""", NeteaseExploreSearchType.ALBUM
        )
        assertEquals(4, page.receivedCount)
        assertTrue(hasMoreNeteaseSearchResults(page, offset = 0, pageSize = 4))
        assertEquals(listOf(
            ExploreSearchResult.Album(AlbumSummary(7, "Symphonies", "https://cover", 12), "A / B", 2021),
            ExploreSearchResult.Album(AlbumSummary(8, "Symphonies", "", 0), "C", null)
        ), page.items)
        assertEquals(page.items, mergeExploreSearchResults(page.items, page.items))
        val empty = parseNeteaseSearchResults(
            """{"code":200,"result":{"albumCount":0}}""", NeteaseExploreSearchType.ALBUM
        )
        assertTrue(empty.items.isEmpty())
    }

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
    fun `podcast and voice search parsers extract radio and episode metadata without granting playback`() {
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
        assertEquals(333L, ep.id)
        assertEquals("https://music.163.com/#/program?id=333", ep.officialUrl)
        assertEquals("Classical Talk", ep.showName)
        assertEquals("Host A", ep.creator)
        assertEquals(777888L, ep.playableSong?.id)
        assertEquals("program:333", ep.playableSong?.subAudioId)
    }

    @Test
    fun `missing result and malformed records are not empty results`() {
        listOf(
            """{}""",
            """{"code":200,"result":[]}""",
            """{"code":200,"result":{"songs":{}}}""",
            """{"code":200,"result":{"songs":[{"name":"missing ID"}]}}"""
        ).forEach { raw ->
            assertThrows(NeteaseUnexpectedSearchResponse::class.java) {
                parseNeteaseSearchResults(raw, NeteaseExploreSearchType.SONG)
            }
        }
        assertTrue(parseNeteaseSearchResults(
            """{"code":200,"result":{"songs":[]}}""", NeteaseExploreSearchType.SONG
        ).items.isEmpty())
        assertTrue(parseNeteaseSearchResults(
            """{"code":200,"result":{"songCount":0}}""", NeteaseExploreSearchType.SONG
        ).items.isEmpty())
    }

    @Test
    fun `voice results page by received records and keep distinct episode ids`() {
        val page = parseNeteaseSearchResults(
            """{"code":200,"result":{"resources":[
                  {"baseInfo":{"id":5,"name":"Movement I","mainTrackId":9}},
                  {"baseInfo":{"id":6,"name":"Movement II","mainTrackId":9}},
                  {"baseInfo":{"id":5,"name":"Duplicate","mainTrackId":9}}
               ]}}""",
            NeteaseExploreSearchType.VOICE
        )
        assertEquals(listOf("netease|episode|5", "netease|episode|6"), page.items.map { it.stableKey })
        assertEquals(3, page.receivedCount)
        assertTrue(hasMoreNeteaseSearchResults(page, offset = 0, pageSize = 3))
        assertTrue(!hasMoreNeteaseSearchResults(page.copy(totalCount = 3), offset = 0, pageSize = 3))
        assertTrue(!hasMoreNeteaseSearchResults(page.copy(receivedCount = 0, totalCount = 100), offset = 3, pageSize = 3))
    }

    @Test
    fun `voice results also accept data envelope from search voice get endpoint`() {
        val page = parseNeteaseSearchResults(
            """{"code":200,"data":{"resources":[
                  {"baseInfo":{"id":101,"name":"Episode A","mainTrackId":201,"duration":12345,
                    "dj":{"nickname":"Host"},"radio":{"id":301,"name":"Show"}}}
               ],"totalCount":14,"hasMore":true}}""",
            NeteaseExploreSearchType.VOICE
        )
        assertEquals(listOf("netease|episode|101"), page.items.map { it.stableKey })
        assertEquals(14, page.totalCount)
        assertEquals(1, page.receivedCount)
        assertTrue(hasMoreNeteaseSearchResults(page, offset = 0, pageSize = 30))

        val empty = parseNeteaseSearchResults(
            """{"code":200,"data":{"resources":null,"totalCount":0,"hasMore":false}}""",
            NeteaseExploreSearchType.VOICE
        )
        assertTrue(empty.items.isEmpty())
        assertEquals(0, empty.totalCount)
        assertTrue(!hasMoreNeteaseSearchResults(empty, offset = 0, pageSize = 30))
    }

    @Test
    fun `episode metadata may be present without a song id but requires its own id`() {
        val raw = """{"code":200,"programs":[
            {"id":3,"name":"A talk"},
            {"id":3,"name":"Duplicate"},
            {"name":"No episode ID","mainTrackId":7}
        ]}"""
        val episodes = parseNeteaseDjRadioPrograms(raw)
        assertEquals(listOf(3L), episodes.map { it.id })
        assertEquals(null, episodes.single().playableSong)
        assertThrows(NeteaseUnexpectedSearchResponse::class.java) {
            parseNeteaseDjRadioPrograms("""{"code":200,"programs":{}}""")
        }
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
