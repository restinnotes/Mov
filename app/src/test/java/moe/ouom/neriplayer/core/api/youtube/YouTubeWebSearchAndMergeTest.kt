package moe.ouom.neriplayer.core.api.youtube

import java.io.IOException
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.ui.screen.tab.exploreSearchScrollContextKey
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreUiState
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeExploreSearchType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class YouTubeWebSearchAndMergeTest {

    @Test
    fun parseWebSearchResults_parsesTopicAndRegularVideosAndSkipsLive() {
        val root = JSONObject(
            """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "mxx_WcjV5U8",
                                  "title": { "runs": [{ "text": "Chopin: Ballade No. 1 in G Minor, Op. 23" }] },
                                  "ownerText": { "runs": [{ "text": "Krystian Zimerman - Topic" }] },
                                  "lengthText": { "simpleText": "9:36" },
                                  "thumbnail": {
                                    "thumbnails": [
                                      { "url": "https://i.ytimg.com/vi/mxx_WcjV5U8/hqdefault.jpg", "width": 480, "height": 360 }
                                    ]
                                  }
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "live1234567",
                                  "title": { "runs": [{ "text": "24/7 Classical Radio" }] },
                                  "ownerText": { "runs": [{ "text": "Radio" }] },
                                  "badges": [{ "metadataBadgeRenderer": { "style": "BADGE_STYLE_TYPE_LIVE_NOW" } }]
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "cV_xvsH_EDk",
                                  "title": { "simpleText": "Zimerman Plays Chopin 4 Ballades" },
                                  "longBylineText": { "runs": [{ "text": "shahar31" }] },
                                  "lengthText": { "simpleText": "35:19" },
                                  "thumbnail": {
                                    "thumbnails": [
                                      { "url": "https://i.ytimg.com/vi/cV_xvsH_EDk/hqdefault.jpg", "width": 480, "height": 360 }
                                    ]
                                  }
                                }
                              }
                            ]
                          }
                        },
                        {
                          "continuationItemRenderer": {
                            "continuationEndpoint": {
                              "continuationCommand": { "token": "cont-page-2" }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )

        val results = YouTubeMusicParser.parseWebSearchResults(root, limit = 10)
        assertEquals(2, results.size)
        assertEquals("mxx_WcjV5U8", results[0].videoId)
        assertEquals("Krystian Zimerman - Topic", results[0].artist)
        assertEquals("9:36", results[0].durationText)
        assertEquals(576_000L, results[0].durationMs)
        assertEquals(YouTubeMusicSearchResultType.Video, results[0].type)
        assertEquals("cV_xvsH_EDk", results[1].videoId)
        assertEquals("shahar31", results[1].artist)
        assertEquals(2_119_000L, results[1].durationMs)
        assertEquals("cont-page-2", YouTubeMusicParser.extractWebSearchContinuation(root))
    }

    @Test
    fun parseWebSearchResults_parsesContinuationCommands() {
        val root = JSONObject(
            """
            {
              "onResponseReceivedCommands": [
                {
                  "appendContinuationItemsAction": {
                    "continuationItems": [
                      {
                        "itemSectionRenderer": {
                          "contents": [
                            {
                              "richItemRenderer": {
                                "content": {
                                  "videoRenderer": {
                                    "videoId": "taY5oHleS4I",
                                    "title": { "runs": [{ "text": "Seong-Jin Cho - Chopin Ballade No. 1" }] },
                                    "ownerText": { "runs": [{ "text": "Deutsche Grammophon - DG" }] },
                                    "lengthText": { "simpleText": "10:28" },
                                    "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/taY5oHleS4I/hqdefault.jpg" }] }
                                  }
                                }
                              }
                            }
                          ]
                        }
                      },
                      {
                        "continuationItemRenderer": {
                          "continuationEndpoint": {
                            "continuationCommand": { "token": "cont-page-3" }
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        )

        val results = YouTubeMusicParser.parseWebSearchResults(root, limit = 10)
        assertEquals(1, results.size)
        assertEquals("taY5oHleS4I", results[0].videoId)
        assertEquals("cont-page-3", YouTubeMusicParser.extractWebSearchContinuation(root))
    }

    @Test
    fun mergeYouTubeSearchResults_prefersMusicMetadataAndKeepsWebOnlyVideos() {
        val musicSong = YouTubeMusicSearchResult(
            videoId = "mxx_WcjV5U8",
            title = "Ballade No. 1 in G Minor, Op. 23",
            artist = "Krystian Zimerman",
            album = "Chopin: 4 Ballades",
            subtitle = "Krystian Zimerman • Chopin: 4 Ballades",
            coverUrl = "https://lh3.googleusercontent.com/cover=w1200-h1200",
            durationText = "9:36",
            durationMs = 576_000L,
            type = YouTubeMusicSearchResultType.Song
        )
        val duplicateWebTopic = musicSong.copy(
            artist = "Krystian Zimerman - Topic",
            album = "",
            coverUrl = "https://i.ytimg.com/vi/mxx_WcjV5U8/hqdefault.jpg",
            type = YouTubeMusicSearchResultType.Video
        )
        val webOnlyVideo = YouTubeMusicSearchResult(
            videoId = "cV_xvsH_EDk",
            title = "Zimerman Plays Chopin 4 Ballades",
            artist = "shahar31",
            album = "",
            subtitle = "shahar31",
            coverUrl = "https://i.ytimg.com/vi/cV_xvsH_EDk/hqdefault.jpg",
            durationText = "35:19",
            durationMs = 2_119_000L,
            type = YouTubeMusicSearchResultType.Video
        )

        val merged = mergeYouTubeSearchResults(
            musicResults = listOf(musicSong),
            webResults = listOf(duplicateWebTopic, webOnlyVideo)
        )
        assertEquals(2, merged.size)
        assertEquals("Chopin: 4 Ballades", merged[0].album)
        assertEquals(YouTubeMusicSearchResultType.Song, merged[0].type)
        assertEquals("cV_xvsH_EDk", merged[1].videoId)
    }

    @Test
    fun collectMergedYouTubeSearchResults_survivesSingleBranchFailureAndThrowsIfBothFail() = runTest {
        val webVideo = YouTubeMusicSearchResult(
            videoId = "onlyWeb1234",
            title = "Topic Upload",
            artist = "Performer - Topic",
            album = "",
            subtitle = "Performer - Topic",
            coverUrl = "",
            durationText = "5:00",
            durationMs = 300_000L,
            type = YouTubeMusicSearchResultType.Video
        )

        val survived = collectMergedYouTubeSearchResults(
            fetchMusic = { throw IOException("ytm down") },
            fetchWeb = { listOf(webVideo) }
        )
        assertEquals(listOf(webVideo), survived)

        try {
            collectMergedYouTubeSearchResults(
                fetchMusic = { throw IOException("ytm down") },
                fetchWeb = { throw IOException("web down") }
            )
            fail("Expected IOException when both branches fail")
        } catch (expected: IOException) {
            assertTrue(expected.message?.contains("ytm down") == true)
        }
    }

    @Test
    fun exploreDefaultsToAllYouTubeSearchType() {
        assertEquals(YouTubeExploreSearchType.ALL, ExploreUiState().selectedYouTubeMusicSearchType)
        assertNull(YouTubeExploreSearchType.ALL.filter)
        assertEquals(
            "YOUTUBE_MUSIC|ALL|chopin",
            exploreSearchScrollContextKey(
                keyword = "chopin",
                source = SearchSource.YOUTUBE_MUSIC,
                neteaseSearchType = NeteaseExploreSearchType.SONG
            )
        )
    }
}
