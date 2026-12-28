package moe.ouom.neriplayer.ui.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class ClassicalHistoryToolsTest {
    @get:Rule val ui = createComposeRule()
    @Before fun unlocked() = assumeComposeHostAvailable()

    private val c = HistoryTopic(ListeningDimension.COMPOSER, "c", "舒伯特", 720_000, 4, listOf("p1","p2"), setOf("p1","p2"))
    private val p = HistoryTopic(ListeningDimension.PERFORMER, "p", "施纳贝尔", 480_000, 2, listOf("p1"), setOf("p1"))
    private fun song(id: Long, name: String) = SongItem(id, name, "上传者", "来源", 0, 0, null)
    private val s1 = song(1, "录音 P1")
    private val s2 = song(2, "录音 P2")
    private val songs = mapOf("p1" to s1, "p2" to s2)

    @Test fun chipOpensBrowseThenOnlyExplicitResultTapPlaysWithoutWriting() {
        val queries = CopyOnWriteArrayList<String>()
        val played = CopyOnWriteArrayList<Long>()
        ui.setContent { MaterialTheme {
            HistoryToolsContent(listOf(c,p), true, false, songs,
                browse = { queries += it.key; HistoryBrowseResults(listOf(song(3, "其他录音"))) },
                save = { error("Browsing never creates a playlist") },
                onSongClick = { list, index -> played += list[index].id })
        } }
        ui.runOnIdle { assertTrue(queries.isEmpty()); assertTrue(played.isEmpty()) }
        ui.onNodeWithTag("discover:COMPOSER:c").performClick()
        ui.onNodeWithText("录音 P1").assertExists()
        ui.onNodeWithText("其他录音").assertExists()
        ui.runOnIdle { assertEquals(listOf(c.key), queries.toList()); assertTrue(played.isEmpty()) }
        ui.onNodeWithText("其他录音").performClick()
        ui.runOnIdle { assertEquals(listOf(3L), played.toList()) }
    }

    @Test fun oneTapSaveThenSelectAllSkipsNamesWithoutSendingAnyPlayback() {
        val batches = CopyOnWriteArrayList<List<HistorySaveRequest<SongItem>>>()
        ui.setContent { MaterialTheme {
            HistoryToolsContent(listOf(c,p), true, false, songs,
                browse = { error("Saving must not scan or search the library") },
                save = { requests ->
                    batches += listOf(requests)
                    if (requests[0].key == c.key) HistorySaveResult(mapOf(c.key to c.name), emptySet(), emptySet())
                    else HistorySaveResult(emptyMap(), setOf(p.key), emptySet())
                }, onSongClick = { _, _ -> error("Saving must not change playback") })
        } }
        ui.onNodeWithTag("history-playlists-open").performClick()
        ui.onNodeWithTag("history-pl-save-selection").assertIsNotEnabled()
        ui.onNodeWithTag("history-pl-save:COMPOSER:c").performClick()
        ui.onNodeWithTag("history-pl-save:COMPOSER:c").assertIsNotEnabled()
        ui.onNodeWithTag("history-pl-select-all").performClick()
        ui.onNodeWithTag("history-pl-save-selection").performClick()
        ui.onNodeWithTag("history-pl-result").assertExists()
        ui.onNodeWithTag("history-pl-select-all").assertIsNotEnabled()
        ui.onNodeWithTag("history-pl-save:PERFORMER:p").assertIsNotEnabled()
        ui.runOnIdle {
            assertEquals(listOf(listOf(c.key), listOf(p.key)), batches.map { req -> req.map { it.key } })
            assertEquals(listOf(1L,2L), batches[0].single().tracks.map { it.id })
        }
    }

    @Test fun selectingAllActuallyWritesMultipleCandidatesInOrderAndKeepsFailuresRetryable() {
        val written = CopyOnWriteArrayList<List<String>>()
        ui.setContent { MaterialTheme {
            HistoryToolsContent(listOf(c,p), false, true, songs,
                browse = { error("Hidden discovery must not load") },
                save = { requests ->
                    written += listOf(requests.map { it.key })
                    if (written.size == 1) HistorySaveResult(mapOf(c.key to c.name), emptySet(), setOf(p.key))
                    else HistorySaveResult(mapOf(p.key to p.name), emptySet(), emptySet())
                }, onSongClick = { _, _ -> error("Saving must not play") })
        } }
        ui.onNodeWithTag("discover:COMPOSER:c").assertDoesNotExist()
        ui.onNodeWithTag("history-playlists-open").performClick()
        ui.onNodeWithTag("history-pl-select-all").performClick()
        ui.onNodeWithTag("history-pl-save-selection").performClick()
        ui.onNodeWithTag("history-pl-save:COMPOSER:c").assertIsNotEnabled()
        ui.onNodeWithTag("history-pl-save:PERFORMER:p").performClick()
        ui.runOnIdle { assertEquals(listOf(listOf(c.key,p.key), listOf(p.key)), written.toList()) }
    }

    @Test fun offlineHistoricalRowsWithoutAReadableCopyCannotPlay() {
        val played = CopyOnWriteArrayList<Long>()
        ui.setContent { MaterialTheme {
            HistoryToolsContent(listOf(c), true, true, songs,
                browse = { HistoryBrowseResults(emptyList(), mapOf("p2" to song(22, "本地副本"))) },
                save = { error("Browsing never saves") }, onSongClick = { list, i -> played += list[i].id })
        } }
        ui.onNodeWithTag("discover:COMPOSER:c").performClick()
        ui.onNodeWithText("录音 P1").assertIsNotEnabled()
        ui.onNodeWithText("录音 P2").performClick()
        ui.runOnIdle { assertEquals(listOf(22L), played.toList()) }
    }

    @Test fun clearingHistoryLeavesNoStaleTagsOrSaveAction() {
        val data = androidx.compose.runtime.mutableStateOf(listOf(c))
        ui.setContent { MaterialTheme {
            HistoryToolsContent(data.value, true, true, songs, { HistoryBrowseResults(emptyList()) },
                save = { error("Empty history cannot save") }, onSongClick = { _, _ -> error("Empty history cannot play") })
        } }
        ui.onNodeWithTag("discover:COMPOSER:c").assertExists()
        ui.runOnIdle { data.value = emptyList() }
        ui.onNodeWithTag("discover:COMPOSER:c").assertDoesNotExist()
        ui.onNodeWithTag("history-playlists-open").assertIsNotEnabled()
    }
}
