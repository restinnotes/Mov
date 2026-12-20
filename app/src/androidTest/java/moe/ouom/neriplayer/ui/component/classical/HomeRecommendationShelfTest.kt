package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeRecommendationShelfTest {
    @get:Rule val ui = createComposeRule()
    @Test fun tapAndLongPressAreDifferentAndNextBatchIsVisible() {
        var played = 0; var saved = 0
        ui.setContent {
            var batch by remember { mutableIntStateOf(1) }
            MaterialTheme { ClassicalHomeRecommendationShelf(HomeShelf(
                listOf(HomeShelfRow("录音 $batch","同是浪漫主义作品，这部还没听过",{ played++ },{ saved++ })),
                refresh={ batch++ },canRefresh=true)) }
        }
        ui.onNodeWithText("录音 1").performClick()
        ui.onNodeWithText("录音 1").performTouchInput { longClick() }
        ui.runOnIdle { assertEquals(1, played); assertEquals(1, saved) }
        ui.onNodeWithText("换一批").performClick()
        ui.onNodeWithText("录音 2").assertIsDisplayed()
        ui.onNodeWithText("录音 1").assertDoesNotExist()
    }
}
