package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.classical.classicalRecentWorks
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.component.classical.ClassicalRecentShelf
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.data.playlist.usage.PlaylistUsageRepository
import moe.ouom.neriplayer.data.playlist.usage.UsageEntry
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.host.HomeHostScreen
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MovHomeHierarchyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun homeBrowseSwipesBothWaysAndOpensAnOlderManuscriptWithoutPlaying() {
        assumeComposeHostAvailable()
        assumeTrue(ClassicalLowPower.enabled)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val older = BiliClient.VideoBasicInfo(
            aid = 8700017L, bvid = "BV1Browse123", title = "Older manuscript", coverUrl = "", desc = "",
            durationSec = 60, ownerMid = 9L, ownerName = "Fixture", ownerFace = "",
            stats = BiliClient.VideoStats(0, 0, 0, 0, 0, 0, 0),
            pages = listOf(BiliClient.VideoPage(310L, 1, "Movement one", 60, 0, 0))
        )
        sharedBiliVideoInfoCache.put(older.bvid, older)
        val entries = (1..16).map { n ->
            UsageEntry(8700000L + n, "browse-$n", null, 2, "netease", (25 - n).toLong(), 1)
        } + UsageEntry(older.aid, "browse-17", null, 1, PlaylistUsageRepository.SOURCE_BILI_VIDEO,
            8L, 1, browseId = older.bvid)
        var stats = 0
        var plays = 0
        compose.setContent { MaterialTheme {
            HomeHostScreen(homeUsageEntries = entries, offlineMode = true, onOpenStats = { stats++ },
                onSongClick = { _, _ -> plays++ })
        } }
        val first = compose.onNodeWithText("browse-1")
        val last = compose.onNodeWithText("browse-17")
        val pager = compose.onNode(
            SemanticsMatcher.keyIsDefined(HorizontalScrollAxisRange) and
                hasAnyDescendant(hasText("browse-", substring = true))
        )
        compose.waitUntil(10_000) { first.isDisplayed() }
        compose.onNodeWithText(ctx.getString(R.string.action_expand)).assertDoesNotExist()
        compose.onNodeWithText(ctx.getString(R.string.action_collapse)).assertDoesNotExist()

        val rowTop = first.fetchSemanticsNode().boundsInRoot.top
        last.assertIsNotDisplayed()
        pager.performTouchInput { swipeLeft() }
        first.assertIsNotDisplayed()
        pager.performTouchInput { swipeRight() }
        first.assertIsDisplayed()
        // Regular phones show three per page; the older entries must stay reachable on any width.
        var swipes = 0
        while (!last.isDisplayed() && swipes++ < entries.size) {
            pager.performTouchInput { swipeLeft() }
        }
        last.assertIsDisplayed()
        assertEquals(rowTop, last.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithContentDescription(ctx.getString(R.string.stats_title)).performClick()
        last.performClick()
        compose.onNodeWithText(ctx.getString(R.string.classical_all_parts)).assertIsDisplayed()
        compose.onNodeWithText(older.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, stats); assertEquals(0, plays) }
    }
    @Test fun recentShelfShowsOneManuscriptCardAndOpensTheLastListenedPart() {
        assumeComposeHostAvailable()
        val newest = SongItem(4L, "Finale", "UP", buildBiliSongAlbum(40L, "BV1fixture", "Recital"),
            0L, 500_000L, null, channelId = "bilibili", audioId = "4", subAudioId = "40")
        val prior = newest.copy(name = "Opening", album = buildBiliSongAlbum(39L, "BV1fixture", "Recital"),
            subAudioId = "39")
        var played: SongItem? = null
        compose.setContent {
            MaterialTheme { ClassicalRecentShelf(classicalRecentWorks(listOf(newest, prior)), offlineMode = true) { played = it } }
        }
        compose.onNodeWithText("Opening", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Finale", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("recent-play:bili:bv:BV1fixture").performClick()
        compose.runOnIdle { assertEquals("40", played?.subAudioId) }
    }

    @Test fun recentPlaysDoNotFillMissingPartTitlesWithUploaderOrArtistNames() {
        assumeComposeHostAvailable()
        val local = SongItem(1L, "Local recording", "Local performer", "Album", 0L, 1_000L, null,
            localFilePath = "/music/test.flac")
        val online = SongItem(2L, "NetEase recording", "NetEase performer", "Album", 0L, 1_000L,
            null, channelId = "netease", audioId = "2")
        val songs = listOf(
            online.copy(id = 3L, name = "Bili recording", artist = "Bili uploader",
                album = buildBiliSongAlbum(99L, "BV1fixture"), channelId = "bilibili",
                audioId = "3", subAudioId = "99"),
            online.copy(id = 4L, name = "YouTube recording", artist = "YouTube channel",
                channelId = "youtubeMusic", audioId = "ytFixture"),
            online, local
        )
        compose.setContent {
            MaterialTheme {
                ClassicalRecentShelf(classicalRecentWorks(songs), offlineMode = true) {}
            }
        }
        songs.forEach { song ->
            compose.onNodeWithText(song.name, useUnmergedTree = true).assertExists()
            compose.onNodeWithText(song.artist, useUnmergedTree = true).assertDoesNotExist()
        }
    }
}
