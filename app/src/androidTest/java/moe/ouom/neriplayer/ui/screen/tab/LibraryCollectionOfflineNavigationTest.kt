package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.host.LibraryHostScreen
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryCollectionOfflineNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun libraryOpensOneOfflineListAndLocalStaysAnIndependentPeer() {
        assumeComposeHostAvailable()
        assumeTrue(ClassicalLowPower.enabled)
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun label(id: Int) = context.getString(id)
        fun tab(id: Int) = compose.onNode(hasContentDescription(label(id)) and hasClickAction())
        fun exists(id: Int) = compose.onAllNodes(hasContentDescription(label(id))).fetchSemanticsNodes().isNotEmpty()
        compose.setContent { MaterialTheme { LibraryHostScreen(onOpenRecent = {}, offlineMode = true) } }
        compose.waitUntil(10_000) { exists(R.string.mov_library_all) }
        tab(R.string.mov_bili).performClick().assertIsSelected()
        compose.onNodeWithContentDescription(label(R.string.action_refresh)).assertExists()
        compose.onNodeWithContentDescription(label(R.string.mov_library_search)).assertExists()
        tab(R.string.library_offline).performClick().assertIsSelected()
        compose.onNodeWithContentDescription(label(R.string.action_refresh)).assertDoesNotExist()
        compose.waitUntil(10_000) {
            exists(R.string.mov_import_audio)
        }
        compose.onNode(hasText(label(R.string.library_my_files_hint))).assertDoesNotExist()
        compose.onNode(hasText(label(R.string.library_downloads_hint))).assertDoesNotExist()
        compose.onNode(hasText(label(R.string.library_my_files))).assertDoesNotExist()
        tab(R.string.mov_library_local_playlists).performClick().assertIsSelected()
        compose.waitUntil(10_000) {
            !exists(R.string.mov_import_audio)
        }
    }
}
