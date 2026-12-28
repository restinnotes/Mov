package moe.ouom.neriplayer.ui.screen.classical

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChapterProgressUiTest {
    @get:Rule val compose = createComposeRule()
    @Before fun requireHost() = assumeComposeHostAvailable()

    private val part = mutableStateOf<BiliPartChapters?>(BiliPartChapters(1, 10, 1, listOf(
        BiliChapter("Allegro", 0), BiliChapter("Andante", 40), BiliChapter("Finale", 80)
    )))
    private val enabled = mutableStateOf(true)
    private val jumps = mutableListOf<Long>()
    private val seeks = mutableListOf<Long>()
    private val slider get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun showPlayer() {
        compose.setContent {
            MaterialTheme {
                ChapterProgress(10_000L, 100_000L, part.value, enabled.value, { seeks.add(it) }, { jumps.add(it) })
            }
        }
    }

    @Test fun chapterLinesAppearAtTheirTimesAndDisappearWithoutChapters() {
        showPlayer()
        val marked = slider.captureToImage().toPixelMap()
        compose.runOnIdle { part.value = null }
        val plain = slider.captureToImage().toPixelMap()
        val middle = plain.height / 2
        val changed = (0 until plain.width).filter { marked[it, middle] != plain[it, middle] }
        for (fraction in listOf(0.4f, 0.8f)) {
            assertTrue(changed.any { kotlin.math.abs(it.toFloat() / plain.width - fraction) < 0.02f })
        }
        assertTrue(changed.none { it in plain.width / 2..plain.width * 7 / 10 })
    }

    @Test fun labelOpensChapterPickerAndJumpsToExactStart() {
        showPlayer()
        compose.onNodeWithText("Allegro").performClick()
        compose.onNodeWithText("Finale").assertIsDisplayed().performClick()
        compose.onNodeWithText("Finale").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(80_000L), jumps) }
    }

    @Test fun dragPreviewsUntilRelease() {
        showPlayer()
        slider.performTouchInput {
            down(Offset(width * 0.1f, centerY))
            moveTo(Offset(width * 0.6f, centerY))
        }
        compose.onNodeWithText("Andante").assertIsDisplayed()
        compose.runOnIdle { assertTrue(seeks.isEmpty()) }
        slider.performTouchInput { up() }
        compose.runOnIdle { assertTrue(seeks.single() in 40_000L until 80_000L) }
    }

    @Test fun respectsPlaybackPermissionsAndClearsSheetWhenPartChanges() {
        showPlayer()
        compose.runOnIdle { enabled.value = false }
        compose.onNodeWithText("Allegro").assertIsNotEnabled()
        slider.assertIsNotEnabled()
        compose.runOnIdle { enabled.value = true }
        compose.onNodeWithText("Allegro").performClick()
        compose.onNodeWithText("Finale").assertIsDisplayed()
        compose.runOnIdle { part.value = null }
        compose.onNodeWithText("Finale").assertDoesNotExist()
        compose.onNodeWithText("Allegro").assertDoesNotExist()
        compose.onNodeWithText("0:10").assertIsDisplayed()
        compose.onNodeWithText("1:40").assertIsDisplayed()
    }
}
