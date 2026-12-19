package moe.ouom.neriplayer.ui.onboarding

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    @Test fun homeOffersHelpWithoutOpeningItAndSettingsCanReplayAndNavigate() {
        assumeComposeHostAvailable()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        val oldFlag = runBlocking { repo.startupOnboardingCompletedFlow.filterNotNull().first() }
        val oldStart = runBlocking { repo.defaultStartDestinationFlow.first() }
        val strings = LanguageManager.localizedContext(context, LanguageManager.getCurrentLanguage(context))
        fun text(id: Int) = strings.getString(id)
        fun button(id: Int) = hasText(text(id)) and hasClickAction()
        fun tab(id: Int) = (hasText(text(id)) or hasContentDescription(text(id))) and hasClickAction()
        fun waitFor(matcher: SemanticsMatcher) = rule.waitUntil(timeoutMillis = 15_000) {
            rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
        val guide = button(R.string.mov_guide_name)
        val close = hasContentDescription(text(R.string.mov_guide_close))
        val settings = tab(R.string.nav_settings)
        val listenTip = text(R.string.mov_guide_listen_title)
        val saveTip = strings.getString(
            R.string.mov_guide_save_body,
            text(R.string.favorite_my_music),
            text(R.string.classical_collect_to),
            text(R.string.classical_create_collection)
        )
        try {
            runBlocking {
                repo.setDefaultStartDestination("home")
                repo.setStartupOnboardingCompleted(false)
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor(guide)
                rule.onNode(close).assertDoesNotExist()
                rule.onNode(settings).assertIsDisplayed()
                rule.onNode(guide).performClick()
                waitFor(close)
                rule.onNodeWithText(listenTip).performScrollTo().assertIsDisplayed()
                rule.onNodeWithText(saveTip).performScrollTo().assertIsDisplayed()
                rule.onNode(close).performScrollTo().performClick()
                rule.onNode(close).assertDoesNotExist()
                rule.onNode(guide).assertDoesNotExist()
            }
            assertTrue(runBlocking { repo.startupOnboardingCompletedFlow.filterNotNull().first() })
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor(settings)
                rule.onNode(guide).assertDoesNotExist()
                rule.onNode(settings).performClick()
                waitFor(guide)
                rule.onNode(guide).performClick()
                waitFor(close)
                rule.onNodeWithText(listenTip).performScrollTo().assertIsDisplayed()
                rule.onNodeWithText(saveTip).performScrollTo().assertIsDisplayed()
                rule.onNode(close).performScrollTo().performClick()
                rule.onNode(guide).performClick()
                waitFor(close)
                rule.onNode(button(R.string.mov_guide_library)).performScrollTo().performClick()
                val library = tab(R.string.nav_library) and
                    SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)
                waitFor(library)
                rule.onNode(close).assertDoesNotExist()
            }
        } finally {
            runBlocking {
                repo.setStartupOnboardingCompleted(oldFlag)
                repo.setDefaultStartDestination(oldStart)
            }
        }
    }
}
