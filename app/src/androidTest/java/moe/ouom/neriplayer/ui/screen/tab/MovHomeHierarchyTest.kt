package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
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

    @Test fun homeExpandsRealBrowseCardsDownwardAndStatsIsNotAPlaybackAction() {
        assumeComposeHostAvailable()
        assumeTrue(ClassicalLowPower.enabled)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val entries = (1..17).map { n ->
            UsageEntry(n.toLong(), "browse-$n", null, 2, "netease", (25 - n).toLong(), 1)
        }
        var stats = 0
        var plays = 0
        compose.setContent { MaterialTheme {
            HomeHostScreen(homeUsageEntries = entries, offlineMode = true, onOpenStats = { stats++ },
                onSongClick = { _, _ -> plays++ })
        } }
        fun visible(n: Int) = compose.onAllNodes(hasText("browse-$n")).fetchSemanticsNodes().isNotEmpty()
        fun clickLabel(id: Int) = compose.onNode(hasText(ctx.getString(id)) and hasClickAction()).performClick()
        compose.waitUntil(10_000) { visible(3) }
        check(!visible(4))
        clickLabel(R.string.action_expand)
        compose.waitUntil(5_000) { visible(9) }
        check(!visible(10))
        clickLabel(R.string.action_expand)
        compose.waitUntil(5_000) { visible(15) }
        check(!visible(16))
        clickLabel(R.string.action_collapse)
        compose.waitUntil(5_000) { !visible(4) && visible(3) }
        compose.onNodeWithContentDescription(ctx.getString(R.string.stats_title)).performClick()
        compose.runOnIdle { assertEquals(1, stats); assertEquals(0, plays) }
    }
}
