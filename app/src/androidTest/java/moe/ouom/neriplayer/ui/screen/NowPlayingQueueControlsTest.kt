package moe.ouom.neriplayer.ui.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NowPlayingQueueControlsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun assumeDeviceUnlocked() = assumeComposeHostAvailable()

    @Test
    fun headerKeepsThree48DpActionsButHidesClearUnderMore() {
        val clicks = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    NowPlayingQueueHeader(
                        summary = "2 works · 37 items",
                        classical = true,
                        queueSize = 37,
                        hasCurrentItem = true,
                        allowQueueReorder = true,
                        onLocateCurrent = { clicks += "locate" },
                        onEnterSelection = { clicks += "select" },
                        onRequestClear = { clicks += "ask" }
                    )
                }
            }
        }
        composeRule.onNodeWithText(text(R.string.playlist_queue)).assertExists()
        composeRule.onAllNodes(hasClickAction()).assertCountEquals(3)
        val moreLabel = text(R.string.action_more)
        composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear)).assertDoesNotExist()
        for (label in actionLabels(moreLabel)) {
            composeRule.onNodeWithContentDescription(label)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performClick()
        }
        composeRule.runOnIdle { assertEquals(listOf("locate", "select"), clicks) }
        composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear)).performClick()
        composeRule.runOnIdle { assertEquals(listOf("locate", "select", "ask"), clicks) }
    }

    @Test
    fun emptyQueueDisablesAllThreeActions() {
        composeRule.setContent {
            MaterialTheme {
                NowPlayingQueueHeader(
                    summary = "0",
                    classical = false,
                    queueSize = 0,
                    hasCurrentItem = false,
                    allowQueueReorder = true,
                    onLocateCurrent = { error("No current queue item") },
                    onEnterSelection = { error("Nothing to select") },
                    onRequestClear = { error("Nothing to clear") }
                )
            }
        }
        actionLabels().forEach { label ->
            composeRule.onNodeWithContentDescription(label).assertIsNotEnabled()
        }
    }

    @Test
    fun overflowClearOpensConfirmationAndOnlyExplicitConfirmClears() {
        val showConfirmation = mutableStateOf(false)
        var confirms = 0
        composeRule.setContent {
            MaterialTheme {
                NowPlayingQueueHeader(
                    summary = "2",
                    classical = true,
                    queueSize = 2,
                    hasCurrentItem = true,
                    allowQueueReorder = true,
                    onLocateCurrent = {},
                    onEnterSelection = {},
                    onRequestClear = { showConfirmation.value = true }
                )
                if (showConfirmation.value) {
                    NowPlayingQueueClearDialog(
                        canClear = true,
                        sharedQueue = true,
                        onDismiss = { showConfirmation.value = false },
                        onConfirm = {
                            confirms++
                            showConfirmation.value = false
                        }
                    )
                }
            }
        }
        fun requestClear() {
            composeRule.onNodeWithContentDescription(text(R.string.action_more)).performClick()
            composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear)).performClick()
        }
        requestClear()
        composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear_message)).assertExists()
        composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear_shared)).assertExists()
        composeRule.runOnIdle { assertEquals(0, confirms) }
        composeRule.onNodeWithText(text(R.string.action_cancel)).performClick()
        composeRule.runOnIdle {
            assertTrue(!showConfirmation.value)
            assertEquals(0, confirms)
        }
        requestClear()
        composeRule.onNodeWithText(text(R.string.nowplaying_queue_clear_confirm)).performClick()
        composeRule.runOnIdle { assertEquals(1, confirms) }
    }

    private fun actionLabels(clearOrMore: String = text(R.string.nowplaying_queue_clear)) = listOf(
        text(R.string.nowplaying_queue_locate_current),
        text(R.string.nowplaying_queue_select_reorder),
        clearOrMore
    )

    private fun text(id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)
}
