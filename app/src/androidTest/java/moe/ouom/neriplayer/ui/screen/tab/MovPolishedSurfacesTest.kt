package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.ZoneId
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.PlaybackStatsContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MovPolishedSurfacesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun songAndCollectionUseEqualSquareArtworkAndTheirOwnActions() {
        assumeComposeHostAvailable()
        val song = SongItem(41L, "Fixture recording", "Pianist", "Netease", 0L, 120_000L,
            null, channelId = "netease", audioId = "41")
        var opened = 0
        var played = 0
        compose.setContent {
            MaterialTheme {
                Column {
                    ClassicalSearchSongRow(song, offlineMode = true, onClick = { played++ }) { Text("More actions") }
                    YouTubeCreatorSearchRow(
                        YouTubeMusicCreatorSummary("fixture", "Fixture broadcast", "Three episodes", ""),
                        offlineMode = true, onClick = { opened++ }
                    )
                }
            }
        }
        compose.onNodeWithTag("search-song-play-badge", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("search-song-fallback", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("search-collection-fallback", useUnmergedTree = true).assertExists()
        val art = compose.onAllNodesWithTag("mov-artwork", useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(2, art.size)
        assertEquals(art[0].boundsInRoot.size, art[1].boundsInRoot.size)
        assertEquals(art[0].boundsInRoot.width, art[0].boundsInRoot.height)
        compose.onNodeWithText("Fixture recording").performClick()
        compose.onNodeWithText("Fixture broadcast").performClick()
        compose.runOnIdle { assertEquals(1, opened); assertEquals(1, played) }
    }

    @Test
    fun realStatsSurfaceSwitchesFromWeekToAnEmptyDayWithoutShowingFalseTotals() {
        assumeComposeHostAvailable()
        val zone = ZoneId.systemDefault()
        val date = LocalDate.of(2026, 12, 18)
        val now = date.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000L
        val yesterday = date.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val bucket = PlaybackStatBucket(
            dayStartAt = yesterday, id = 42L, name = "Fixture adagio", artist = "Pianist",
            album = "Album", coverUrl = null, durationMs = 600_000L, totalListenMs = 120_000L,
            playCount = 1, lastPlayedAt = yesterday + 2_400_000L, firstPlayedAt = yesterday + 600_000L,
            mediaUri = null, localFilePath = null, localFileName = null, customName = null,
            customArtist = null, customCoverUrl = null, identityKey = "sample-42"
        )
        compose.setContent {
            MaterialTheme {
                PlaybackStatsContent(emptyList(), listOf(bucket), now, {}, { _, _ -> }, offlineMode = true, onClear = {})
            }
        }
        compose.onNodeWithTag("stats-period-WEEK").assertIsSelected()
        compose.onNodeWithTag("stats-listening-total").assertExists()
        compose.onNodeWithTag("stats-listening-trend").assertExists()
        compose.onNodeWithTag("stats-period-DAY").performClick().assertIsSelected()
        compose.onNodeWithTag("stats-listening-total").assertDoesNotExist()
        compose.onNodeWithTag("stats-listening-trend").assertDoesNotExist()
        val app = ApplicationProvider.getApplicationContext<Context>()
        compose.onNodeWithText(app.getString(R.string.stats_period_empty)).assertExists()
    }
}
