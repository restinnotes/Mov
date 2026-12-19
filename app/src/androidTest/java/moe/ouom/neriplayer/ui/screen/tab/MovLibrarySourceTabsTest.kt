package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MovLibrarySourceTabsTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val labels = listOf(R.string.mov_library_all, R.string.mov_library_local_playlists,
        R.string.mov_bili, R.string.library_tab_netease, R.string.library_tab_youtube_music, R.string.library_offline)

    @Before fun checkHost() = assumeComposeHostAvailable()

    @Test fun sixIconTargetsFitInOrderAt360And390WithLargeText() {
        var width by mutableStateOf(360.dp)
        showTabs(width = { width }, youtube = true)
        for (phoneWidth in listOf(360.dp, 390.dp)) {
            compose.runOnIdle { width = phoneWidth }
            compose.onAllNodes(tabRole).assertCountEquals(6)
            val strip = compose.onNodeWithTag("strip").fetchSemanticsNode().boundsInRoot
            var previousRight = strip.left
            for (id in labels) {
                val label = context.getString(id)
                compose.onNodeWithText(label).assertDoesNotExist()
                val tab = compose.onNode(tabRole and hasContentDescription(label))
                tab.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                val bounds = tab.fetchSemanticsNode().boundsInRoot
                assertTrue("Clipped or overlapping: $label at $phoneWidth", bounds.left >= previousRight && bounds.right <= strip.right)
                previousRight = bounds.right
                tab.performClick().assertIsSelected()
            }
        }
    }

    @Test fun narrowStripScrollsToOfflineWithoutReintroducingYouTube() {
        showTabs(width = { 224.dp }, youtube = false)
        compose.onAllNodes(tabRole).assertCountEquals(5)
        compose.onNode(tabRole and hasContentDescription(context.getString(R.string.library_tab_youtube_music))).assertDoesNotExist()
        val last = compose.onNode(tabRole and hasContentDescription(context.getString(R.string.library_offline)))
        last.performScrollTo().performClick().assertIsSelected().assertWidthIsAtLeast(48.dp)
    }

    @Test fun longPressNamesMovWithoutSwitchingTabs() {
        showTabs(width = { 360.dp }, youtube = true)
        val local = context.getString(R.string.mov_library_local_playlists)
        compose.onNode(tabRole and hasContentDescription(local)).performTouchInput { longClick() }
        compose.onNodeWithText(local).assertIsDisplayed()
        compose.onNode(tabRole and hasContentDescription(context.getString(R.string.mov_library_all))).assertIsSelected()
    }

    private fun showTabs(width: () -> Dp, youtube: Boolean) {
        compose.setContent {
            MaterialTheme {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Exercise both logical phone widths, even if CI's device is narrower than 390dp.
                    val density = minOf(LocalDensity.current.density, constraints.maxWidth / 390f)
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                        val tabs = remember { libraryTabDisplayOrder(false, youtubeEnabled = youtube, classical = true) }
                        var selected by remember { mutableIntStateOf(0) }
                        MovLibrarySourceTabs(tabs, selected, { selected = it }, Modifier.width(width()).testTag("strip"))
                    }
                }
            }
        }
    }
}
