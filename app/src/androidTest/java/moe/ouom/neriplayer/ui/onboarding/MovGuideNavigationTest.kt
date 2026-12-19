package moe.ouom.neriplayer.ui.onboarding

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.activity.MainActivity
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.util.platform.LanguageManager
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MovGuideNavigationTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun homeCanSkipAndSettingsCanReplayAfterACleanActivityLaunch() {
        assumeComposeHostAvailable()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        val oldFlag = runBlocking { repo.startupOnboardingCompletedFlow.filterNotNull().first() }
        val oldStart = runBlocking { repo.defaultStartDestinationFlow.first() }
        val strings = LanguageManager.localizedContext(context, LanguageManager.getCurrentLanguage(context))
        fun text(id: Int) = strings.getString(id)
        fun waitFor(id: Int) = rule.waitUntil(timeoutMillis = 15_000) {
            rule.onAllNodes(hasText(text(id))).fetchSemanticsNodes().isNotEmpty()
        }
        val settings = (hasText(text(R.string.nav_settings)) or hasContentDescription(text(R.string.nav_settings))) and hasClickAction()
        try {
            runBlocking { repo.setDefaultStartDestination("home"); repo.setStartupOnboardingCompleted(false) }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor(R.string.mov_guide_find_title)
                // No wizard in front of Home: the normal navigation is still available.
                rule.onNode(settings).assertIsDisplayed()
                rule.onNodeWithText(text(R.string.mov_guide_next)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_return_title)).assertIsDisplayed()
                rule.onNodeWithContentDescription(text(R.string.mov_guide_close)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_return_title)).assertDoesNotExist()
            }
            assertTrue(runBlocking { repo.startupOnboardingCompletedFlow.filterNotNull().first() })
            ActivityScenario.launch(MainActivity::class.java).use {
                rule.waitUntil(timeoutMillis = 15_000) {
                    rule.onAllNodes(settings).fetchSemanticsNodes().isNotEmpty()
                }
                rule.onNodeWithText(text(R.string.mov_guide_find_title)).assertDoesNotExist()
                rule.onNode(settings).performClick()
                waitFor(R.string.mov_guide_name)
                rule.onNodeWithText(text(R.string.mov_guide_name)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_find_title)).assertIsDisplayed()
                rule.onNodeWithText(text(R.string.mov_guide_next)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_next)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_offline_title)).assertIsDisplayed()
                rule.onNodeWithText(text(R.string.action_done)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_name)).performClick()
                rule.onNodeWithText(text(R.string.mov_guide_find_title)).assertIsDisplayed()
            }
        } finally {
            runBlocking { repo.setStartupOnboardingCompleted(oldFlag); repo.setDefaultStartDestination(oldStart) }
        }
    }
}
