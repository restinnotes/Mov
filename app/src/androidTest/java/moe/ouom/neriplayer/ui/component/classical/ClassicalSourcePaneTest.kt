package moe.ouom.neriplayer.ui.component.classical

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.core.classical.source.BiliSourceApi
import moe.ouom.neriplayer.core.classical.source.BiliSourceRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.classical.ClassicalSourcePane
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicalSourcePaneTest {
    @get:Rule val compose = createComposeRule()
    @Before fun requireHost() = assumeComposeHostAvailable()
    private val first = SongItem(1, "First", "UP", "Bilibili|10|BV1", 0, 0, null,
        channelId = "bilibili", audioId = "1", subAudioId = "10")
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private class Api(
        private val extraComments: Int = 0,
        private val withReplies: Boolean = false
    ) : BiliSourceApi {
        var reads = 0
        var replyReads = 0
        override suspend fun getVideoBasicInfoByBvid(bvid: String): BiliClient.VideoBasicInfo {
            reads++
            return BiliClient.VideoBasicInfo(1, bvid, "Title", "", "Intro 00:00", 600,
                2, "UP", "", BiliClient.VideoStats(0, 0, 0, 0, 0, 0, 0),
                if (withReplies) listOf(
                    BiliClient.VideoPage(10, 1, "Part title | 1923(1909?).wav", 900, 0, 0)
                ) else emptyList())
        }
        override suspend fun getCommentPageByAvid(avid: Long, sort: Int, page: Int, pageSize: Int): BiliClient.BiliCommentPage {
            reads++
            val comment = BiliClient.BiliRichComment("123", "0", "0", 1, "Listener", "", "At 01:12 [wave]", 0,
                if (withReplies) 1 else 0, 0,
                emotes = mapOf("[wave]" to BiliClient.BiliCommentEmote("[wave]", "")),
                repliesPreview = if (withReplies) listOf(reply("Preview 211:40")) else emptyList())
            val filler = List(extraComments) { index ->
                comment.copy(rpid = "filler-$index", message = "Fixture comment $index", emotes = emptyMap())
            }
            return BiliClient.BiliCommentPage(listOf(comment) + filler, false, 2)
        }
        override suspend fun getCommentRepliesByAvid(avid: Long, rootRpid: String, page: Int, pageSize: Int): BiliClient.BiliCommentPage {
            check(withReplies)
            replyReads++
            return BiliClient.BiliCommentPage(listOf(reply("Expanded 120:05")), false, 2)
        }

        private fun reply(message: String) =
            BiliClient.BiliRichComment("124", "123", "123", 2, "Reply author", "", message, 0, 0, 0)

        override suspend fun sendComment(avid: Long, message: String, rootRpid: String?, parentRpid: String?): BiliClient.BiliRichComment =
            error("No comment submitted")
    }

    @Test fun actualSourcePageOnlyShowsPublishedChaptersForTheActivePart() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api()))
        val song = mutableStateOf(first)
        val active = mutableStateOf(false)
        val offline = mutableStateOf(false)
        val requested = mutableListOf<String?>()
        val seeks = mutableListOf<Long>()
        val heading = context.getString(R.string.classical_chapters)
        compose.setContent {
            LaunchedEffect(song.value) { vm.onSongChanged(song.value) }
            MaterialTheme {
                ClassicalSourcePane(vm, song.value, offline.value, true, { seeks.add(it) }, {}, active.value,
                    loadChapters = { item ->
                        requested.add(item.subAudioId)
                        if (item.subAudioId == "10") BiliPartChapters(1, 10, 1,
                            listOf(BiliChapter("Opening", 0), BiliChapter("Allegro", 415)))
                        else BiliPartChapters(1, 11, 2, emptyList())
                    })
            }
        }
        compose.onNodeWithText(heading).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String?>(), requested); active.value = true }
        compose.onNodeWithText("Opening").performClick()
        compose.onNodeWithText("Allegro").assertHasClickAction().performClick()
        compose.onAllNodes(
            hasContentDescription("分享", substring = true) or
                hasContentDescription("share", substring = true, ignoreCase = true),
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.runOnIdle {
            assertEquals(listOf(0L, 415_000L), seeks)
            song.value = first.copy(album = "Bilibili|11|BV1", subAudioId = "11")
        }
        compose.onNodeWithText("Allegro").assertDoesNotExist()
        compose.onNodeWithText(heading).assertDoesNotExist()
        compose.runOnIdle { active.value = false }
        compose.runOnIdle { active.value = true }
        compose.runOnIdle {
            assertEquals(listOf("10", "11"), requested)
            offline.value = true
            song.value = first
        }
        compose.onNodeWithText(heading).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("10", "11"), requested) }
    }

    @Test fun portraitPagerSharesOneRequestEvenWhileTheResultIsPending() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api()))
        val result = CompletableDeferred<BiliPartChapters>()
        var reads = 0
        compose.setContent {
            LaunchedEffect(first) { vm.onSongChanged(first) }
            MaterialTheme {
                val chapters = rememberPlayingChapters(first, active = true, offlineMode = false) {
                    reads++
                    result.await()
                }
                ClassicalSourcePane(vm, first, false, true, {}, {},
                    loadChapters = { reads++; result.await() }, chapters = chapters)
            }
        }
        compose.runOnIdle {
            assertEquals(1, reads)
            result.complete(publishedChapters())
        }
        compose.onNodeWithText(context.getString(R.string.classical_chapters)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, reads) }
    }

    @Test fun delayedChaptersAreVisibleAtTheTopWithoutScrollingPastTheIntro() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api(extraComments = 24)))
        val result = CompletableDeferred<BiliPartChapters>()
        val heading = context.getString(R.string.classical_chapters)
        val jumps = mutableListOf<Long>()
        compose.setContent {
            LaunchedEffect(first) { vm.onSongChanged(first) }
            MaterialTheme {
                Box(Modifier.size(340.dp, 460.dp)) {
                    ClassicalSourcePane(vm, first, false, true, { jumps.add(it) }, {},
                        loadChapters = { result.await() })
                }
            }
        }

        compose.onNodeWithText("Intro 00:00").assertIsDisplayed()
        compose.onNodeWithText(heading).assertDoesNotExist()
        compose.runOnIdle { result.complete(publishedChapters()) }
        compose.onNodeWithText(heading).assertIsDisplayed()
        compose.onNodeWithText("6:55").assertIsDisplayed().performClick()
        compose.onNodeWithText("0:00").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(415_000L, 0L), jumps) }
    }

    @Test fun lateChaptersDoNotPullAnActiveReaderBackButReenteringStartsAtChapters() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api(extraComments = 24)))
        val result = CompletableDeferred<BiliPartChapters>()
        val active = mutableStateOf(true)
        val heading = context.getString(R.string.classical_chapters)
        compose.setContent {
            LaunchedEffect(first) { vm.onSongChanged(first) }
            MaterialTheme {
                Box(Modifier.size(340.dp, 460.dp)) {
                    ClassicalSourcePane(vm, first, false, true, {}, {}, active.value,
                        loadChapters = { result.await() })
                }
            }
        }

        val readerRow = "Fixture comment 15"
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(readerRow))
        compose.onNodeWithText(readerRow).assertIsDisplayed()
        compose.runOnIdle { result.complete(publishedChapters()) }
        compose.onNodeWithText(readerRow).assertIsDisplayed()
        compose.onNodeWithText(heading).assertIsNotDisplayed()
        compose.runOnIdle { active.value = false }
        compose.runOnIdle { active.value = true }
        compose.onNodeWithText(heading).assertIsDisplayed()
    }

    @Test fun changingPartOfSameVideoStartsAtIntroIfThatPartHasNoChapters() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api(extraComments = 24)))
        val song = mutableStateOf(first)
        val heading = context.getString(R.string.classical_chapters)
        compose.setContent {
            LaunchedEffect(song.value) { vm.onSongChanged(song.value) }
            MaterialTheme {
                Box(Modifier.size(340.dp, 460.dp)) {
                    ClassicalSourcePane(vm, song.value, false, true, {}, {}, loadChapters = { part ->
                        if (part.subAudioId == "10") publishedChapters()
                        else BiliPartChapters(1, 11, 2, emptyList())
                    })
                }
            }
        }

        compose.onNodeWithText(heading).assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Fixture comment 15"))
        compose.onNodeWithText("Intro 00:00").assertIsNotDisplayed()
        compose.runOnIdle { song.value = first.copy(album = "Bilibili|11|BV1", subAudioId = "11") }
        compose.onNodeWithText("Intro 00:00").assertIsDisplayed()
        compose.onNodeWithText(heading).assertDoesNotExist()
    }

    private fun publishedChapters() = BiliPartChapters(
        1, 10, 1, listOf(BiliChapter("Opening", 0), BiliChapter("Allegro", 415))
    )

    @Test fun neteaseCommentsOnlyShowsUnsupportedWithNoBackendOrComposer() {
        val api = Api()
        var chapterReads = 0
        val vm = ClassicalSourceViewModel(BiliSourceRepository(api))
        val song = first.copy(channelId = "netease", album = "Album", subAudioId = null)
        compose.setContent {
            LaunchedEffect(song) { vm.onSongChanged(song) }
            MaterialTheme {
                ClassicalSourcePane(vm, song, false, true, {}, {},
                    loadChapters = { chapterReads++; error("NetEase should never load Bilibili chapters") })
            }
        }
        compose.onNodeWithText(context.getString(R.string.classical_comments_unsupported)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.classical_chapters)).assertDoesNotExist()
        compose.onNodeWithText("精选").assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(0, api.reads); assertEquals(0, chapterReads) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun introAndCommentTimeLinksUseTheSameJumpEvenAlongsideEmotes() {
        val vm = ClassicalSourceViewModel(BiliSourceRepository(Api()))
        val seeks = mutableListOf<Long>()
        compose.setContent {
            LaunchedEffect(first) { vm.onSongChanged(first) }
            MaterialTheme {
                ClassicalSourcePane(vm, first, false, true, { seeks.add(it) }, {},
                    loadChapters = { BiliPartChapters(1, 10, 1, emptyList()) })
            }
        }
        compose.onNodeWithText("Intro 00:00").performFirstLinkClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("At 01:12", substring = true))
        compose.onNodeWithText("At 01:12", substring = true).performFirstLinkClick()
        compose.runOnIdle { assertEquals(listOf(0L, 72_000L), seeks) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun rawCurrentPartAndBothFormsOfReplyStayIndependentlyClickable() {
        val api = Api(withReplies = true)
        val vm = ClassicalSourceViewModel(BiliSourceRepository(api))
        val seeks = mutableListOf<Long>()
        compose.setContent {
            LaunchedEffect(first) { vm.onSongChanged(first) }
            MaterialTheme {
                ClassicalSourcePane(vm, first, false, true, { seeks.add(it) }, {},
                    loadChapters = { BiliPartChapters(1, 10, 1, emptyList()) })
            }
        }

        compose.onNodeWithText("Title").assertIsDisplayed()
        compose.onNodeWithText("P1 · Part title | 1923(1909?).wav").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Preview 211:40", substring = true))
        compose.onNodeWithText("Preview 211:40", substring = true).performFirstLinkClick()
        compose.runOnIdle { assertEquals(0, api.replyReads) }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("查看回复(1)"))
        compose.onNodeWithText("查看回复(1)").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Expanded 120:05"))
        compose.onNodeWithText("Expanded 120:05").performFirstLinkClick()
        compose.runOnIdle {
            assertEquals(1, api.replyReads)
            assertEquals(listOf(12_700_000L, 7_205_000L), seeks)
        }
    }
}
