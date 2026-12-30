package moe.ouom.neriplayer.core.classical.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceCommentsTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `parses netease comments and floor replies`() {
        val raw = """
            {
              "code": 200,
              "data": {
                "totalCount": 120,
                "hasMore": true,
                "cursor": "normalHot#2",
                "comments": [{
                  "commentId": 4956438,
                  "content": "01:23 好听",
                  "time": 1700000000123,
                  "likedCount": 88,
                  "liked": true,
                  "showFloorComment": { "replyCount": 14 },
                  "user": { "userId": 548, "nickname": "听众A", "avatarUrl": "http://p1.music.126.net/a.jpg" },
                  "beReplied": [{
                    "beRepliedCommentId": 99,
                    "content": "同感",
                    "user": { "userId": 12, "nickname": "听众B" }
                  }]
                }]
              }
            }
        """.trimIndent()
        val page = parseNeteaseCommentsPage(raw, page = 1)
        assertEquals(120L, page.total)
        assertTrue(page.hasMore)
        assertEquals("normalHot#2", page.nextCursor)
        assertEquals(1, page.items.size)
        val item = page.items.single()
        assertEquals("4956438", item.rpid)
        assertEquals(1700000000L, item.ctimeSec)
        assertEquals(14, item.replyCount)
        assertTrue(item.liked)
        assertEquals("https://p1.music.126.net/a.jpg", item.avatarUrl)
        assertEquals(1, item.repliesPreview.size)

        val floorRaw = """
            {
              "code": 200,
              "data": {
                "totalCount": 1,
                "hasMore": false,
                "time": 1700000005000,
                "comments": [{
                  "commentId": 99,
                  "parentCommentId": 4956438,
                  "content": "赞同",
                  "time": 1700000005000,
                  "likedCount": 3,
                  "user": { "userId": 12, "nickname": "听众B" }
                }]
              }
            }
        """.trimIndent()
        val floor = parseNeteaseFloorRepliesPage(floorRaw, rootCommentId = "4956438")
        assertFalse(floor.hasMore)
        assertEquals("4956438", floor.items.single().root)
    }

    @Test
    fun `parses qq h5 hot and new comments`() {
        val hotRaw = """
            {
              "code": 0,
              "hot_comment": {
                "commenttotal": 4000,
                "commentlist": [{
                  "commentid": "1!abc",
                  "rootcommentid": "1!abc",
                  "nick": "Cheer",
                  "avatarurl": "http://wx.qlogo.cn/head.jpg",
                  "rootcommentcontent": "虽然叫晴天",
                  "time": 1475808377,
                  "praisenum": 270331,
                  "middlecommentcontent": [{
                    "subcommentid": "1!sub",
                    "replynick": "Bob",
                    "subcommentcontent": "确实"
                  }]
                }]
              }
            }
        """.trimIndent()
        val hotPage = parseQqH5HotCommentsPage(hotRaw)
        assertEquals(4000L, hotPage.total)
        assertEquals("1!abc", hotPage.items.single().rpid)
        assertEquals("https://wx.qlogo.cn/head.jpg", hotPage.items.single().avatarUrl)
        assertEquals(1, hotPage.items.single().repliesPreview.size)
        assertFalse(hotPage.hasMore)

        val newData = org.json.JSONObject(
            """
            {
              "CommentList": {
                "Total": 500,
                "HasMore": 1,
                "Comments": [{
                  "CmId": "1!new1",
                  "Nick": "Alice",
                  "Avatar": "http://thirdqq.qlogo.cn/g",
                  "Content": "新评论 02:10",
                  "PubTime": 1798614568,
                  "PraiseNum": 5,
                  "ReplyCnt": 2,
                  "SubComments": []
                }]
              }
            }
            """.trimIndent()
        )
        val newPage = parseQqNewCommentsPage(newData, page = 1)
        assertTrue(newPage.hasMore)
        assertEquals("1!new1", newPage.nextCursor)
        assertEquals(2, newPage.items.single().replyCount)
    }

    @Test
    fun `maps netease and qq send error codes`() {
        assertTrue(mapNeteaseSendError(301, "").contains("sign in", ignoreCase = true))
        assertTrue(mapNeteaseSendError(-462, "").contains("verification", ignoreCase = true))
        assertTrue(mapQqSendError(1000, "").contains("sign in", ignoreCase = true))
    }

    @Test
    fun `viewmodel loads sorts pages and sends netease and qq comments`() = runTest {
        val fakeExternal = object : ExternalSourceCommentsApi {
            val sent = mutableListOf<Triple<SourceCommentProvider, String, String>>()
            override suspend fun getComments(
                provider: SourceCommentProvider,
                id: String,
                featured: Boolean,
                page: Int,
                pageSize: Int,
                cursor: String
            ): SourceCommentPage {
                val tag = if (featured) "hot" else "new"
                return SourceCommentPage(
                    items = listOf(
                        BiliClient.BiliRichComment(
                            rpid = "${provider.name}-$tag-p$page",
                            parent = "0",
                            root = "${provider.name}-$tag-p$page",
                            userMid = 1L,
                            userName = "听众",
                            avatarUrl = "",
                            message = "$tag 第 $page 页",
                            likeCount = 10L,
                            replyCount = 1,
                            ctimeSec = 1_700_000_000L,
                            repliesPreview = listOf(
                                BiliClient.BiliRichComment(
                                    rpid = "preview-1",
                                    parent = "${provider.name}-$tag-p$page",
                                    root = "${provider.name}-$tag-p$page",
                                    userMid = 2L,
                                    userName = "回复者",
                                    avatarUrl = "",
                                    message = "附议",
                                    likeCount = 0L,
                                    replyCount = 0,
                                    ctimeSec = 1_700_000_001L
                                )
                            )
                        )
                    ),
                    hasMore = page == 1,
                    nextPage = page + 1,
                    nextCursor = "cursor-$page"
                )
            }

            override suspend fun getReplies(
                provider: SourceCommentProvider,
                id: String,
                rootCommentId: String,
                pageSize: Int,
                cursor: String
            ): SourceCommentPage = SourceCommentPage(
                items = listOf(
                    BiliClient.BiliRichComment(
                        rpid = "floor-$rootCommentId",
                        parent = rootCommentId,
                        root = rootCommentId,
                        userMid = 3L,
                        userName = "楼中楼",
                        avatarUrl = "",
                        message = "楼中楼内容",
                        likeCount = 1L,
                        replyCount = 0,
                        ctimeSec = 1_700_000_010L
                    )
                ),
                hasMore = false,
                nextPage = 1
            )

            override suspend fun sendComment(
                provider: SourceCommentProvider,
                id: String,
                message: String,
                rootCommentId: String?,
                parentCommentId: String?
            ): BiliClient.BiliRichComment {
                sent += Triple(provider, id, message)
                return BiliClient.BiliRichComment(
                    rpid = "sent-${sent.size}",
                    parent = parentCommentId ?: "0",
                    root = rootCommentId ?: "sent-${sent.size}",
                    userMid = 9L,
                    userName = "我",
                    avatarUrl = "",
                    message = message,
                    likeCount = 0L,
                    replyCount = 0,
                    ctimeSec = 1_700_000_100L
                )
            }
        }

        val fakeBili = object : BiliSourceApi {
            override suspend fun getVideoBasicInfoByBvid(bvid: String): BiliClient.VideoBasicInfo = error("unused")
            override suspend fun getCommentPageByAvid(avid: Long, sort: Int, page: Int, pageSize: Int): BiliClient.BiliCommentPage = error("unused")
            override suspend fun getCommentRepliesByAvid(avid: Long, rootRpid: String, page: Int, pageSize: Int): BiliClient.BiliCommentPage = error("unused")
            override suspend fun sendComment(avid: Long, message: String, rootRpid: String?, parentRpid: String?): BiliClient.BiliRichComment = error("unused")
        }

        val vm = ClassicalSourceViewModel(
            repository = BiliSourceRepository(fakeBili),
            externalComments = ExternalSourceCommentsRepository(fakeExternal)
        )

        val neteaseSong = SongItem(
            id = 186016L,
            name = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            albumId = 1L,
            durationMs = 269_000L,
            coverUrl = null,
            channelId = "netease"
        )
        vm.onSongChanged(neteaseSong)
        assertEquals(SourceCommentProvider.NETEASE, vm.uiState.value.provider)
        assertEquals("NETEASE-hot-p1", vm.uiState.value.comments.items.first().rpid)
        vm.loadMore()
        assertEquals(2, vm.uiState.value.comments.items.size)
        vm.setCommentSort(ClassicalSourceViewModel.CommentSort.LATEST)
        assertEquals("NETEASE-new-p1", vm.uiState.value.comments.items.first().rpid)
        vm.toggleReplies("NETEASE-new-p1")
        assertEquals("floor-NETEASE-new-p1", vm.uiState.value.replies["NETEASE-new-p1"]?.items?.single()?.rpid)
        vm.sendComment("网易云测试评论")
        assertEquals("sent-1", vm.uiState.value.comments.items.first().rpid)

        val qqSong = SongItem(
            id = 999L,
            name = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            albumId = 1L,
            durationMs = 269_000L,
            coverUrl = null,
            channelId = "qq",
            audioId = "0039MnYb0qxYhV"
        )
        vm.onSongChanged(qqSong)
        assertEquals(SourceCommentProvider.QQ, vm.uiState.value.provider)
        assertEquals("QQ-hot-p1", vm.uiState.value.comments.items.first().rpid)
        vm.toggleReplies("QQ-hot-p1")
        assertEquals("preview-1", vm.uiState.value.replies["QQ-hot-p1"]?.items?.single()?.rpid)
        vm.sendComment("QQ 测试评论")
        assertEquals("sent-2", vm.uiState.value.comments.items.first().rpid)

        // Reply before expanding replies: preserves repliesPreview and increments replyCount
        vm.onSongChanged(qqSong.copy(audioId = "004TEST_REPLY_PREVIEW"))
        val targetRoot = vm.uiState.value.comments.items.first()
        val oldReplyCount = targetRoot.replyCount
        vm.setReplyTarget(
            ClassicalSourceViewModel.ReplyTarget(
                rootRpid = targetRoot.rpid,
                parentRpid = targetRoot.rpid,
                targetUserName = targetRoot.userName
            )
        )
        vm.sendComment("QQ 预展开回复")
        val updatedReplies = vm.uiState.value.replies[targetRoot.rpid]?.items.orEmpty()
        assertEquals(listOf("preview-1", "sent-3"), updatedReplies.map { it.rpid })
        assertEquals(oldReplyCount + 1, vm.uiState.value.comments.items.first().replyCount)
    }
}
