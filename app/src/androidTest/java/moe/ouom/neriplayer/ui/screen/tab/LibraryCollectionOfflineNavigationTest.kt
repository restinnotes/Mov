package moe.ouom.neriplayer.ui.screen.tab

import android.content.Context
import androidx.compose.material3.MaterialTheme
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

    @Test fun libraryOpensTwoSeparateStorageViewsAndReturnsToOffline() {
        assumeComposeHostAvailable()
        assumeTrue(ClassicalLowPower.enabled)
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun label(id: Int) = context.getString(id)
        fun clickText(id: Int) = compose.onNode(hasText(label(id)) and hasClickAction()).performClick()
        fun visible(id: Int) = compose.onAllNodes(hasText(label(id))).fetchSemanticsNodes().isNotEmpty()
        val scan = hasContentDescription(label(R.string.download_scan_local))
        compose.setContent { MaterialTheme { LibraryHostScreen(onOpenRecent = {}, offlineMode = true) } }
        compose.waitUntil(10_000) { visible(R.string.favorite_my_music) }
        clickText(R.string.library_offline)
        clickText(R.string.library_my_files)
        compose.waitUntil(10_000) { compose.onAllNodes(scan).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(label(R.string.action_back)).performClick()
        clickText(R.string.local_files_downloaded)
        compose.waitUntil(10_000) { visible(R.string.local_files_downloaded) && !visible(R.string.library_downloads_hint) }
        compose.onNode(scan).assertDoesNotExist()
        compose.onNodeWithContentDescription(label(R.string.action_back)).performClick()
        compose.waitUntil(10_000) { visible(R.string.library_my_files_hint) && visible(R.string.library_downloads_hint) }
    }
}
