package moe.ouom.neriplayer.ui.screen.classical

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.LOCAL_CATEGORY_ARTIST
import moe.ouom.neriplayer.ui.screen.tab.ClassicalSearchSongRow
import moe.ouom.neriplayer.ui.screen.tab.LocalArtistSortMode
import moe.ouom.neriplayer.ui.screen.tab.LocalLibraryHeaderContent
import moe.ouom.neriplayer.ui.screen.visibleLocalLibraryCategory
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicalArtistControlsTest {
    @get:Rule val compose = createComposeRule()
    @Before fun requireHost() = assumeComposeHostAvailable()

    @Test
    fun savedArtistCategoryDoesNotReplaceTheLocalPlaylistSearch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.setContent {
            MaterialTheme {
                LocalLibraryHeaderContent(
                    selectedLocalCategory = visibleLocalLibraryCategory(LOCAL_CATEGORY_ARTIST, false),
                    showLocalArtists = false,
                    selectionMode = false,
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onCreatePlaylist = {},
                    artistSortMode = LocalArtistSortMode.SONG_COUNT,
                    onArtistSortModeChange = {},
                    onPlaylistSelected = {},
                    onArtistSelected = { error("Classical should not show the artist tab") }
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.library_favorite_tab_artists)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.library_local_playlist_search_hint)).assertIsDisplayed()
    }

    @Test
    fun explicitUploaderLabelIsActionableOnlyWhenOnline() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val isOnline = mutableStateOf(true)
        val name = mutableStateOf<String?>(null)
        val uploader = "阿图尔_施纳贝尔"
        var forwards = 0
        compose.setContent {
            MaterialTheme {
                ClassicalBiliUploaderLabel(
                    uploaderName = name.value,
                    onOpenUploader = if (isOnline.value) ({ forwards++ }) else null
                )
            }
        }
        val unnamed = context.getString(R.string.classical_playback_open_uploader)
        compose.onNodeWithText(unnamed).assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(1, forwards)
            name.value = uploader
        }
        compose.onNodeWithText(uploader).assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(2, forwards)
            isOnline.value = false
        }
        compose.onNodeWithText(uploader).assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText(unnamed).assertDoesNotExist()
    }

    @Test
    fun biliSearchShowsABareNameOnceWhenTheSavedCreditsMatch() {
        val name = "Fixture uploader"
        val song = SongItem(42L, "Fixture recording", name, "Album", 0L, 60_000L, null,
            channelId = "bilibili", customArtist = name)
        compose.setContent {
            MaterialTheme {
                ClassicalSearchSongRow(song, offlineMode = true, onClick = {}) {}
            }
        }
        compose.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
    }
}
