package moe.ouom.neriplayer.ui.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import moe.ouom.neriplayer.core.classical.catalog.*
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicalListeningDimensionsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun onlyTapOnASourcePlaysItAndMissingCreditsNeverExposeTheUploader() {
        assumeComposeHostAvailable()
        val at = Instant.parse("2026-12-19T20:00:00Z").toEpochMilli()
        val c = Composer("b", "Brahms")
        val w = Work("83", "Concerto Op.83", "b")
        val f = Performer("cf", "Carl Friedberg", setOf("piano"))
        fun found(id: String) = RecordingRecognition(ContentKind.PERFORMANCE,
            PlayableSource(id, "BV1", "选集", "P $id", "UploaderOnly"), c, listOf(w),
            listOf(f), PerformanceCluster("live"))
        val observed = listOf("A", "B", "U").mapIndexed { n, id ->
            PlaybackStatBucket(at - 3_600_000, (n + 1).toLong(), "Original $id", "UploaderOnly", "test",
                coverUrl=null,durationMs=180_000,totalListenMs=60_000,playCount=1,lastPlayedAt=at,firstPlayedAt=at-60_000,
                mediaUri=null,localFilePath=null,localFileName=null,customName=null,customArtist=null,customCoverUrl=null,identityKey=id)
        }
        var played: List<Long> = emptyList()
        compose.setContent { MaterialTheme {
            PlaybackStatsContent(emptyList(), observed, at, {}, { tracks, index -> played = listOf(tracks[index].id) },
                false, {}, classicalEvidence = mapOf("A" to found("A"),"B" to found("B")))
        } }
        val list = compose.onNodeWithTag("stats-list")
        fun node(tag: String) = compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag("stats-list")))
        list.performScrollToKey("classical-history-tools")
        compose.waitUntil(timeoutMillis = 8_000) {
            compose.onAllNodes(hasTestTag("history-playlists-open") and isEnabled() and
                hasAnyAncestor(hasTestTag("stats-list"))).fetchSemanticsNodes().isNotEmpty()
        }
        node("history-playlists-open").performClick()
        compose.onNodeWithTag("history-pl-select-all").assertIsEnabled()
        compose.onNodeWithTag("history-pl-save-selection").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(emptyList<Long>(), played) }
        androidx.test.espresso.Espresso.pressBack()
        list.performScrollToKey("classical-dimension")
        node("classical-stats-PERFORMER").performClick()
        list.performScrollToKey("classical:PERFORMER:id:cf")
        node("classical-row:id:cf").performClick()
        compose.onAllNodesWithText("UploaderOnly").assertCountEquals(0)
        compose.runOnIdle { assertEquals(emptyList<Long>(), played) }
        list.performScrollToKey("detail:PERFORMER:5:id:cfA")
        compose.onNode(hasText("Original A") and hasAnyAncestor(hasTestTag("stats-list"))).performClick()
        compose.runOnIdle { assertEquals(listOf(1L), played) }
        list.performScrollToKey("classical-dimension")
        node("classical-stats-WORK").performClick()
        list.performScrollToKey("classical:WORK:id:83")
        node("classical-row:id:83").assertIsDisplayed()
        list.performScrollToKey("classical-dimension")
        node("classical-stats-RECORDING").performClick()
        list.performScrollToKey("classical:RECORDING:pair:4:live83")
        node("classical-row:pair:4:live83").assertIsDisplayed()
    }
}
