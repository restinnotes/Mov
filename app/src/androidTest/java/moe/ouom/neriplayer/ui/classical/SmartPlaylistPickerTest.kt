package moe.ouom.neriplayer.ui.classical

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class SmartPlaylistPickerTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @Before fun unlocked() = assumeComposeHostAvailable()

    private val composer = Topic("c", "勃拉姆斯")
    private val work = PlaylistWork(Topic("83", "第二钢琴协奏曲"), "concerto", null)
    private val sources = listOf("演绎一", "演绎二").mapIndexed { i, id ->
        PlaylistTrack(id, id, id, "rec$i", composer, emptyList(), listOf(work), i)
    }
    private fun awaitText(text: String) = ui.waitUntil(timeoutMillis = 8_000) {
        ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun offlinePreviewHasNoNetworkActionAndOnlySaveWrites() {
        val writes = CopyOnWriteArrayList<Pair<String, List<String>>>()
        val loads = CopyOnWriteArrayList<Boolean>()
        val save = ui.activity.getString(R.string.smart_pl_create)
        ui.setContent {
            MaterialTheme {
                SmartPlaylistPicker(offline = true, titleOf = { it },
                    load = { online -> loads += online; SmartPlaylistRules(sources, ListeningEvidence()) },
                    save = { n, p -> writes += n to p.tracks; n }, onDismiss = {}, onSaved = {})
            }
        }
        awaitText(composer.name)
        ui.onNodeWithText(ui.activity.getString(R.string.smart_pl_fill)).assertDoesNotExist()
        ui.onNodeWithText(save).assertIsNotEnabled()
        ui.onNodeWithText(composer.name).performClick()
        awaitText(ui.activity.getString(R.string.smart_pl_preview, 2))
        assertTrue(writes.isEmpty())
        ui.onNodeWithText(save).performClick()
        ui.waitUntil(timeoutMillis = 8_000) { writes.size == 1 }
        assertEquals(listOf(false), loads.toList())
        assertEquals(composer.name to listOf("演绎一", "演绎二"), writes.single())
    }

    @Test fun onlineEnrichmentIsExplicitAndEnablesComparingKnownPerformances() {
        val loads = CopyOnWriteArrayList<Boolean>()
        ui.setContent { MaterialTheme {
            SmartPlaylistPicker(offline = false, titleOf = { it },
                load = { fetch -> loads += fetch; SmartPlaylistRules(if (fetch) sources else emptyList(), ListeningEvidence()) },
                save = { _, _ -> error("Preview cannot write") }, onDismiss = {}, onSaved = {})
        } }
        val fill = ui.activity.getString(R.string.smart_pl_fill)
        awaitText(fill)
        ui.onNodeWithText(ui.activity.getString(R.string.smart_pl_create)).assertIsNotEnabled()
        ui.onNodeWithText(fill).performClick()
        awaitText(composer.name)
        ui.onNodeWithText(ui.activity.getString(R.string.smart_pl_composer)).performClick()
        ui.onNodeWithText(ui.activity.getString(R.string.smart_pl_compare)).performClick()
        awaitText(work.topic.name)
        ui.onNodeWithText(work.topic.name).performClick()
        awaitText(ui.activity.getString(R.string.smart_pl_preview, 2))
        assertEquals(listOf(false, true), loads.toList())
    }
}
