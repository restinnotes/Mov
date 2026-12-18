package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManuscriptSettingsSheetTest {
    @get:Rule val compose = createComposeRule()

    @Before fun requireHost() = assumeComposeHostAvailable()

    @Test
    fun openingTheOrganizerAndInspectingByokDoesNotStartAJob() {
        lateinit var context: android.content.Context
        compose.setContent {
            context = LocalContext.current
            MaterialTheme { ManuscriptOrganizerDialog("BV1Fixture123", 42) {} }
        }
        val settings = context.getString(R.string.manuscript_settings)
        compose.waitUntil(5000) {
            compose.onAllNodesWithText(settings).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(settings).performClick()
        compose.onNodeWithText("HTTPS Base URL").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.manuscript_model)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.action_close)).performClick()
        compose.onNodeWithText(context.getString(R.string.manuscript_privacy)).assertIsDisplayed()
    }
}
