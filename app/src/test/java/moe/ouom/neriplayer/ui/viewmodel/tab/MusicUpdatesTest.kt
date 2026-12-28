package moe.ouom.neriplayer.ui.viewmodel.tab

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.api.bili.BiliClient.UploaderVideo
import moe.ouom.neriplayer.core.api.bili.BiliFeedVideo
import moe.ouom.neriplayer.core.api.bili.BiliFollow
import moe.ouom.neriplayer.core.api.bili.BiliForwardedOrigin
import moe.ouom.neriplayer.core.api.bili.BiliPost
import moe.ouom.neriplayer.core.api.bili.BiliVideoPartition
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.collectBiliFollowings
import moe.ouom.neriplayer.core.api.bili.isBiliMusicPartition
import moe.ouom.neriplayer.core.api.bili.parseBiliDynamicPostFeed
import moe.ouom.neriplayer.core.api.bili.parseBiliDynamicVideoFeed
import moe.ouom.neriplayer.core.player.source.toSongItem
import moe.ouom.neriplayer.ui.viewmodel.artist.toBiliVideoItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicUpdatesTest {
    @Test fun recognizesMusicPartitionByTidTidV2AndName() {
        assertTrue(isBiliMusicPartition(tid = 59)) // 演奏
        assertTrue(isBiliMusicPartition(tid = 130)) // 音乐综合
        assertTrue(isBiliMusicPartition(tid = 29)) // 音乐现场
        assertTrue(isBiliMusicPartition(tid = 0, tidV2 = 2021)) // 演奏 v2
        assertTrue(isBiliMusicPartition(tid = 0, tname = "演奏"))
        assertFalse(isBiliMusicPartition(tid = 21, tname = "日常"))
        assertFalse(isBiliMusicPartition(tid = 17, tname = "单机游戏"))
    }

    @Test fun parsesFollowingVideoFeedAcrossAllCreators() {
        val data = JSONObject(
            """{
            "has_more": true,
            "offset": "999888",
            "items": [
                {
                    "id_str": "101",
                    "type": "DYNAMIC_TYPE_AV",
                    "visible": true,
                    "modules": {
                        "module_author": {"mid": 88, "name": "八桥", "pub_ts": 1700000100},
                        "module_dynamic": {
                            "major": {
                                "type": "MAJOR_TYPE_ARCHIVE",
                                "archive": {
                                    "aid": "12345",
                                    "bvid": "BV1baqiao001",
                                    "title": "巴赫无伴奏小提琴奏鸣曲",
                                    "cover": "//i0.hdslb.com/cover.jpg",
                                    "duration_text": "12:34",
                                    "stat": {"play": "1.2万"}
                                }
                            }
                        }
                    }
                },
                {
                    "id_str": "102",
                    "type": "DYNAMIC_TYPE_AV",
                    "visible": false,
                    "modules": {
                        "module_author": {"mid": 88, "name": "八桥", "pub_ts": 1700000000},
                        "module_dynamic": {
                            "major": {
                                "archive": {"aid": "12346", "bvid": "BV1hidden", "title": "hidden", "duration_text": "01:00"}
                            }
                        }
                    }
                }
            ]
        }"""
        )
        val page = parseBiliDynamicVideoFeed(data)
        assertTrue(page.hasMore)
        assertEquals("999888", page.offset)
        assertEquals(1, page.items.size)
        val video = page.items.first()
        assertEquals("BV1baqiao001", video.bvid)
        assertEquals("八桥", video.uploaderName)
        assertEquals(754, video.durationSec)
        assertEquals(12_000L, video.play)
        assertEquals("https://i0.hdslb.com/cover.jpg", video.coverUrl)
        val song = video.toBiliVideoItem().toSongItem()
        assertEquals("BV1baqiao001", song.biliBvidOrNull())
        assertEquals("bilibili", song.channelId)
        assertEquals(754_000L, song.durationMs)
    }

    @Test fun filtersVideosStrictlyByMusicPartitionRegardlessOfCreatorName() = runBlocking {
        val baqiaoMusic = UploaderVideo(1, "BV1music", "肖邦叙事曲", "", 600, 88, "八桥", 0, 300)
        val baqiaoVlog = UploaderVideo(2, "BV1vlog", "八桥日常聊天", "", 400, 88, "八桥", 0, 400)
        val brokenLookup = UploaderVideo(4, "BV1err", "临时失败", "", 100, 77, "其他", 0, 200)

        val result = filterMusicPartitionVideos(
            candidates = listOf(baqiaoVlog, baqiaoMusic, brokenLookup),
        ) { bvid ->
            when (bvid) {
                "BV1music" -> BiliVideoPartition(tid = 59, tname = "演奏")
                "BV1vlog" -> BiliVideoPartition(tid = 21, tname = "日常")
                "BV1err" -> throw IOException("network glitch")
                else -> error("unexpected bvid")
            }
        }

        assertEquals(listOf("BV1music"), result.items.map { it.video.bvid })
        assertEquals(listOf("演奏"), result.items.map { it.partitionName })
        assertEquals(setOf(88L), result.musicMids)
        assertEquals(1, result.failedCount)
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagatesDuringPartitionFilter() {
        val v = UploaderVideo(1, "BV1", "Song", "", 10, 1, "UP", 0, 1)
        runBlocking {
            filterMusicPartitionVideos(listOf(v)) { throw CancellationException() }
        }
    }

    @Test fun parsesOpusDrawAndForwardPostsWithImagesAndForwardedVideo() {
        val data = JSONObject(
            """{
            "has_more": false,
            "offset": "555",
            "items": [
                {
                    "id_str": "110011001100110011",
                    "type": "DYNAMIC_TYPE_DRAW",
                    "modules": {
                        "module_author": {"mid": 88, "name": "八桥", "face": "//i0.hdslb.com/a.jpg", "pub_ts": 500},
                        "module_dynamic": {
                            "major": {
                                "type": "MAJOR_TYPE_OPUS",
                                "opus": {
                                    "title": "今晚音乐会",
                                    "summary": {"text": "节目单如下"},
                                    "pics": [{"url": "//i0.hdslb.com/p1.jpg"}, {"url": "http://i0.hdslb.com/p2.jpg"}]
                                }
                            }
                        }
                    }
                },
                {
                    "id_str": "220022002200220022",
                    "type": "DYNAMIC_TYPE_FORWARD",
                    "modules": {
                        "module_author": {"mid": 55, "name": "乐迷", "pub_ts": 400},
                        "module_dynamic": {"desc": {"text": "太好听了转发"}}
                    },
                    "orig": {
                        "type": "DYNAMIC_TYPE_AV",
                        "modules": {
                            "module_author": {"mid": 88, "name": "八桥", "pub_ts": 350},
                            "module_dynamic": {
                                "major": {
                                    "archive": {
                                        "aid": "777",
                                        "bvid": "BV1fwdMusic",
                                        "title": "马勒第九交响曲",
                                        "cover": "//i0.hdslb.com/m9.jpg",
                                        "duration_text": "1:20:00"
                                    }
                                }
                            }
                        }
                    }
                },
                {
                    "id_str": "330033003300330033",
                    "type": "DYNAMIC_TYPE_AV",
                    "modules": {
                        "module_author": {"mid": 88, "name": "八桥", "pub_ts": 600},
                        "module_dynamic": {"major": {"archive": {"aid": "1", "bvid": "BV1skip", "title": "video"}}}
                    }
                }
            ]
        }"""
        )
        val page = parseBiliDynamicPostFeed(data)
        assertEquals(2, page.items.size)

        val opus = page.items[0]
        assertEquals("110011001100110011", opus.id)
        assertEquals("今晚音乐会", opus.title)
        assertEquals("节目单如下", opus.text)
        assertEquals(listOf("https://i0.hdslb.com/p1.jpg", "https://i0.hdslb.com/p2.jpg"), opus.images)

        val forward = page.items[1]
        assertEquals("太好听了转发", forward.text)
        assertNotNull(forward.forwarded)
        assertEquals("八桥", forward.forwarded?.authorName)
        assertEquals("BV1fwdMusic", forward.forwarded?.video?.bvid)
        assertEquals(4800, forward.forwarded?.video?.durationSec)
    }

    @Test fun classifiesMusicRelatedPostsByCreatorOrForwardedMusicVideo() = runBlocking {
        val upMusic = BiliFollow(88, "八桥", "", "")
        val upGeneral = BiliFollow(99, "综合UP", "", "")
        val postByMusicUp = BiliPost(id = "1", up = upMusic, published = 300, text = "演出预告")
        val postFwdMusic = BiliPost(
            id = "2",
            up = upGeneral,
            published = 200,
            text = "分享一首曲子",
            forwarded = BiliForwardedOrigin(
                authorMid = 123,
                authorName = "乐团",
                authorAvatar = "",
                text = "",
                video = UploaderVideo(1, "BV1symphony", "贝多芬第五", "", 1800, 123, "乐团", 0, 150),
            ),
        )
        val postOther = BiliPost(id = "3", up = upGeneral, published = 100, text = "今天吃了面")

        val classified = classifyDynamicPosts(
            candidates = listOf(postByMusicUp, postFwdMusic, postOther),
            musicUploaderMids = setOf(88L),
        ) { bvid ->
            if (bvid == "BV1symphony") BiliVideoPartition(tid = 29, tname = "音乐现场")
            else BiliVideoPartition(tid = 21, tname = "日常")
        }

        assertEquals(listOf(true, true, false), classified.map { it.isMusicRelated })
    }

    @Test fun mergesFeedVideosAndKeepsNewestCopy() {
        fun entry(id: Long, ts: Long?) = BiliFeedVideo(
            UploaderVideo(id, "BV$id", "Song", "", 31, 11, "八桥", 0, ts),
            "演奏",
        )
        val merged = mergeFeedVideos(
            existing = listOf(entry(1, null), entry(2, 200)),
            incoming = listOf(entry(3, 300), entry(2, 400)),
        )
        assertEquals(listOf("BV2", "BV3", "BV1"), merged.map { it.video.bvid })
    }

    @Test fun readsAllFollowingPagesAndSkipsInvalidRows() = runBlocking {
        val rows = collectBiliFollowings { page ->
            when (page) {
                1 -> JSONObject("""{"total":4,"list":[{"mid":"11","uname":"八桥","face":"//i.test/face"},{}]}""")
                2 -> JSONObject("""{"total":4,"list":[{"mid":11,"uname":"八桥","face":"//i.test/face"},{"mid":22,"uname":"游戏"}]}""")
                else -> error("unnecessary request")
            }
        }
        assertEquals(listOf(11L, 22L), rows.map { it.mid })
        assertEquals("https://i.test/face", rows.first().avatar)
    }

    @Test(expected = IOException::class)
    fun rejectsRepeatedFollowingPages() {
        runBlocking { collectBiliFollowings { JSONObject("""{"total":12,"list":[{"mid":11,"uname":"A"}]}""") } }
    }
}
