package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties.IndexForKey
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.stats.PlaybackClockHour
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.PlaybackStatsContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackStatsInspectionTest {
    @get:Rule val compose = createComposeRule()

    // Same screen content reached from Home, real aggregation, intentionally opposing count/time ranks.
    @OptIn(ExperimentalTestApi::class)
    @Test fun pressingSlidingHoveringAndChangingMetricUseTheBarUnderThePointer() {
        assumeComposeHostAvailable()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val facts = listOf(
            bucket(0, "long", 125_345L, 1).copy(clockHours = listOf(
                PlaybackClockHour(7, 62_345L, 1), PlaybackClockHour(21, 63_000L, 0)
            )), bucket(1, "often", 90_000L, 3)
        )
        val now = today.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
        compose.setContent { MaterialTheme {
            PlaybackStatsContent(emptyList(), facts, now, {}, { _, _ -> }, offlineMode = true, onClear = {})
        } }
        val list = compose.onNodeWithTag("stats-list")
        val chart = compose.onNodeWithTag("stats-listening-trend")
        val readout = compose.onNodeWithTag("stats-trend-readout")
        val trailing = compose.onNodeWithTag("stats-value:long", useUnmergedTree = true)
        val count = ctx.resources.getQuantityString(R.plurals.stats_play_count_value, 1, 1)
        val duration = ctx.getString(R.string.stats_mov_minutes, 2)
        val defaultHeading = ctx.getString(R.string.stats_mov_trend_day)
        fun assertRankedAbove(first: String, second: String) {
            val top = compose.onNodeWithText(first).fetchSemanticsNode().boundsInRoot.top
            val next = compose.onNodeWithText(second).fetchSemanticsNode().boundsInRoot.top
            check(top < next) { "$first should rank above $second" }
        }
        fun assertTrailing(only: String) {
            list.performScrollToKey("track:long")
            // Check the actual text children, not an unrelated occurrence in the overview or toolbar.
            trailing.onChildren().assertCountEquals(1)
            trailing.onChildren()[0].assertTextEquals(only)
        }
        list.performScrollToKey("track:often")
        assertRankedAbove("long", "often")
        assertTrailing(duration)
        list.performScrollToKey("trend")
        chart.performTouchInput { down(Offset(width * 6.5f / 7, centerY)) }
        readout.assertTextContains(duration, substring = true) // minute precision while held
        chart.performTouchInput { moveTo(Offset(width * 0.5f / 7, centerY)) }
        readout.assertTextContains(ctx.getString(R.string.stats_trend_no_record), substring = true)
        chart.performTouchInput { up() }
        readout.assertTextEquals(defaultHeading) // cleared once finger lifts

        compose.onNodeWithTag("stats-sort").performClick()
        compose.onAllNodes(hasTestTag("stats-sort-LISTEN_TIME") or hasTestTag("stats-sort-PLAY_COUNT")).assertCountEquals(2)
        compose.onNodeWithTag("stats-sort-PLAY_COUNT").performClick()
        readout.assertTextEquals(defaultHeading)
        assertTrailing(count)
        assertRankedAbove("often", "long")
        list.performScrollToKey("trend")
        chart.performMouseInput { enter(Offset(width * 5.5f / 7, centerY)) }
        readout.assertTextContains(ctx.resources.getQuantityString(R.plurals.stats_play_count_value, 3, 3), substring = true)
        chart.performMouseInput { moveTo(Offset(width * 6.5f / 7, centerY)) }
        readout.assertTextContains(count, substring = true)
        chart.performMouseInput { moveTo(Offset(width + 8f, centerY)); exit(Offset(width + 9f, centerY)) }
        readout.assertTextEquals(defaultHeading)
        compose.onNodeWithTag("stats-period-DAY").performClick()
        list.performScrollToKey("trend")
        val hourlyHeading = ctx.getString(R.string.stats_trend_hour)
        val morning = ctx.getString(R.string.stats_trend_hour_range, 7, 8)
        readout.assertTextEquals(hourlyHeading)
        chart.performTouchInput { down(Offset(width * 7.5f / 24, centerY)) }
        readout.assertTextEquals(ctx.getString(R.string.stats_trend_readout, morning, count))
        chart.performTouchInput { moveTo(Offset(width * 21.5f / 24, centerY)) }
        readout.assertTextContains(ctx.resources.getQuantityString(R.plurals.stats_play_count_value, 0, 0), substring = true)
        chart.performTouchInput { moveTo(Offset(width * 12.5f / 24, centerY)) }
        readout.assertTextContains(ctx.getString(R.string.stats_trend_no_record), substring = true)
        chart.performTouchInput { up() }
        readout.assertTextEquals(hourlyHeading)

        compose.onNodeWithTag("stats-sort").performClick()
        compose.onNodeWithTag("stats-sort-LISTEN_TIME").performClick()
        chart.performTouchInput { down(Offset(width * 7.5f / 24, centerY)) }
        val fractionalSeconds = NumberFormat.getNumberInstance(ctx.resources.configuration.locales[0]).format(2.345)
        val exact = ctx.getString(R.string.stats_exact_minutes, 1, fractionalSeconds)
        readout.assertTextEquals(ctx.getString(R.string.stats_trend_readout, morning, exact))
        chart.performTouchInput { up() }
        compose.onNodeWithTag("stats-period-WEEK").performClick()
        list.performScrollToKey("trend")
        readout.assertTextEquals(defaultHeading)
    }

    @Test fun todayOnlyLabelsMissingHoursWhenThereIsNoChart() {
        assumeComposeHostAvailable()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val legacy = bucket(0, "legacy", 120_000L, 2)
        val measured = bucket(0, "measured", 60_000L, 1).copy(
            clockHours = listOf(PlaybackClockHour(7, 60_000L, 1))
        )
        var facts by mutableStateOf(listOf(legacy, measured))
        var clearRequests = 0
        val now = today.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
        compose.setContent {
            MaterialTheme {
                PlaybackStatsContent(emptyList(), facts, now, {}, { _, _ -> }, offlineMode = true,
                    onClear = { clearRequests++; facts = emptyList() })
            }
        }
        val list = compose.onNodeWithTag("stats-list")
        val chart = compose.onNode(hasTestTag("stats-listening-trend") and hasAnyAncestor(hasTestTag("stats-list")))
        val total = compose.onNode(hasTestTag("stats-listening-total") and hasAnyAncestor(hasTestTag("stats-list")))
        val clear = compose.onNodeWithContentDescription(ctx.getString(R.string.stats_clear_title))
        fun unavailableIndex() = list.fetchSemanticsNode().config[IndexForKey]("hour-detail-notice")

        compose.onNodeWithTag("stats-period-DAY").performClick()
        list.performScrollToKey("overview")
        total.assertTextEquals(ctx.getString(R.string.stats_mov_minutes, 3))
        assertEquals(-1, unavailableIndex())
        list.performScrollToKey("trend")
        chart.assertIsDisplayed()

        compose.runOnIdle { facts = listOf(legacy) }
        list.performScrollToKey("hour-detail-notice")
        compose.onNodeWithText(ctx.getString(R.string.stats_trend_hour_unavailable)).assertIsDisplayed()
        chart.assertDoesNotExist()
        list.performScrollToKey("overview")
        total.assertTextEquals(ctx.getString(R.string.stats_mov_minutes, 2))

        clear.assertIsEnabled().performClick()
        compose.onNodeWithText(ctx.getString(R.string.stats_clear_message)).assertIsDisplayed()
        compose.onNodeWithText(ctx.getString(R.string.action_cancel)).performClick()
        compose.runOnIdle { assertEquals(0, clearRequests) }
        clear.performClick()
        compose.onNodeWithText(ctx.getString(R.string.action_confirm)).performClick()
        compose.runOnIdle { assertEquals(1, clearRequests) }
        compose.onNode(hasText(ctx.getString(R.string.stats_empty)) and hasAnyAncestor(hasTestTag("stats-list"))).assertIsDisplayed()
        assertEquals(-1, unavailableIndex())
        clear.assertIsNotEnabled()
    }

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 18)
    private fun bucket(daysAgo: Long, key: String, ms: Long, plays: Int): PlaybackStatBucket {
        val start = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
        return PlaybackStatBucket(start, if (key == "long") 1L else 2L, key, "Piano", "Album",
            coverUrl = null, durationMs = 600_000L, totalListenMs = ms, playCount = plays,
            lastPlayedAt = start + ms, firstPlayedAt = start, mediaUri = null, localFilePath = null,
            localFileName = null, customName = null, customArtist = null, customCoverUrl = null, identityKey = key)
    }
}
