package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BiliChapterSheetTest {
    @get:Rule val compose = createComposeRule()
    @Before fun requireHost() = assumeComposeHostAvailable()

    @Test fun chapterTapSeeksInMillisecondsAndSwitchingPDoesNotKeepTheOldRows() {
        val song = mutableStateOf(SongItem(1, "First", "UP", "Bilibili|10|BV1", 0, 0, null,
            channelId = "bilibili", audioId = "1", subAudioId = "10"))
        var seek = -1L
        compose.setContent {
            MaterialTheme {
                BiliChapterSheet(song.value, seekEnabled = true, onSeek = { seek = it }, onDismiss = {},
                    load = { item ->
                        if (item.subAudioId == "10") BiliPartChapters(1, 10, 1, listOf(BiliChapter("Allegro", 415)))
                        else BiliPartChapters(1, 11, 2, listOf(BiliChapter("Adagio", 928)))
                    })
            }
        }
        compose.onNodeWithText("Allegro").performClick()
        compose.runOnIdle {
            assertEquals(415_000L, seek)
            song.value = song.value.copy(album = "Bilibili|11|BV1", subAudioId = "11")
        }
        compose.onNodeWithText("Allegro").assertDoesNotExist()
        compose.onNodeWithText("Adagio").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(928_000L, seek) }
    }
}
