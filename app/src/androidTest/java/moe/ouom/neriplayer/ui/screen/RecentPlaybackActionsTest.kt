package moe.ouom.neriplayer.ui.screen

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentPlaybackActionsTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun checkHost() = assumeComposeHostAvailable()

    @Test fun labelsAtNarrowWidthWithLargeTextRunTheRightActions() {
        var shuffle = 0
        var clear = 0
        showActions(canShuffle = true, onShuffle = { shuffle++ }, onClear = { clear++ })

        compose.onNodeWithText(context.getString(R.string.player_shuffle_play))
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle {
            assertEquals(1, shuffle)
            assertEquals(0, clear)
        }

        compose.onNodeWithText(context.getString(R.string.action_clear))
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle {
            assertEquals(1, shuffle)
            assertEquals(1, clear)
        }
    }

    @Test fun emptySearchResultsDisableShuffleWithoutDisablingClearHistory() {
        showActions(canShuffle = false, onShuffle = {}, onClear = {})
        compose.onNodeWithText(context.getString(R.string.player_shuffle_play)).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.action_clear)).assertHasClickAction()
    }

    private fun showActions(canShuffle: Boolean, onShuffle: () -> Unit, onClear: () -> Unit) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)
                ) {
                    Box(Modifier.width(280.dp)) {
                        RecentPlaybackActions(canShuffle, onShuffle, onClear)
                    }
                }
            }
        }
    }
}
