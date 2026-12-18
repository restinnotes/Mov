package moe.ouom.neriplayer.ui.screen.tab

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.defaultClassicalAggregateSources
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.viewmodel.tab.NeteaseExploreSearchType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicalSearchScopeSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun assumeDeviceUnlocked() {
        assumeComposeHostAvailable()
    }

    @Test
    fun aggregateIsFirstAndAnActuallyAvailableNeteaseCanBeEnabled() {
        var applied: Pair<ClassicalDefaultSearchMode, Set<ClassicalAggregateSource>>? = null
        rule.setContent {
            TestSearchScope(youtube = true, netease = true, onApply = { mode, _, sources ->
                applied = mode to sources
            })
        }
        rule.onNodeWithTag(CLASSICAL_SCOPE_TRIGGER).performClick()
        val aggregate = rule.onNodeWithTag("classical_scope_mode_AGGREGATE")
        val bili = rule.onNodeWithTag("classical_scope_mode_BILIBILI")
        assertTrue(aggregate.fetchSemanticsNode().boundsInRoot.top < bili.fetchSemanticsNode().boundsInRoot.top)
        bili.assertIsSelected()
        aggregate.performClick()
        rule.onNodeWithTag("classical_scope_source_NETEASE").performScrollTo()
            .assertIsEnabled().performClick().assertIsOn()
        rule.onNodeWithTag(CLASSICAL_SCOPE_DONE).performClick()
        rule.runOnIdle {
            assertEquals(ClassicalDefaultSearchMode.AGGREGATE to ClassicalAggregateSource.entries.toSet(), applied)
        }
        rule.onNodeWithTag(CLASSICAL_SCOPE_SHEET).assertDoesNotExist()
    }

    @Test
    fun gatedSourcesAndBackWorkAtLargeFontScale() {
        var applied = 0
        rule.setContent {
            TestSearchScope(
                youtube = false,
                netease = false,
                largeText = true,
                onApply = { _, _, _ -> applied++ }
            )
        }
        rule.onNodeWithTag(CLASSICAL_SCOPE_TRIGGER).performClick()
        rule.onNodeWithTag("classical_scope_mode_YOUTUBE").assertDoesNotExist()
        rule.onNodeWithTag("classical_scope_mode_AGGREGATE").performScrollTo().performClick()
        rule.onNodeWithTag("classical_scope_source_BILIBILI").performScrollTo().assertIsOn()
            .assertIsNotEnabled()
        rule.onNodeWithTag("classical_scope_source_NETEASE").performScrollTo().assertIsNotEnabled()
        pressBack()
        rule.onNodeWithTag(CLASSICAL_SCOPE_SHEET).assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, applied) }
    }

    @Test
    fun artistTypeIsAbsentAndOpeningAShareLinkDoesNotApplyTheDraft() {
        var links = 0
        var applied = 0
        rule.setContent {
            TestSearchScope(youtube = true, netease = true, onLink = { links++ }, onApply = { _, _, _ -> applied++ })
        }
        rule.onNodeWithTag(CLASSICAL_SCOPE_TRIGGER).performClick()
        rule.onNodeWithTag("classical_scope_mode_NETEASE").performClick()
        rule.onNodeWithTag("classical_scope_type_ARTIST").assertDoesNotExist()
        rule.onNodeWithTag("classical_scope_type_PODCAST").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag(CLASSICAL_SCOPE_LINK).performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(1, links)
            assertEquals(0, applied)
        }
    }

    @Test
    fun searchFieldHasOneEditableNodeAndImeSearchCallsSubmit() {
        var submits = 0
        rule.setContent {
            MaterialTheme {
                ClassicalSearchField(
                    query = "舒伯特 D. 899",
                    linkMode = false,
                    onValueChange = {},
                    onClear = {},
                    onSubmit = { submits++ }
                )
            }
        }
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        rule.onNodeWithTag("classical_query").performClick().performImeAction()
        rule.runOnIdle { assertEquals(1, submits) }
    }

    @Composable
    private fun TestSearchScope(
        youtube: Boolean,
        netease: Boolean,
        largeText: Boolean = false,
        onLink: () -> Unit = {},
        onApply: (ClassicalDefaultSearchMode, NeteaseExploreSearchType, Set<ClassicalAggregateSource>) -> Unit
    ) {
        MaterialTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (largeText) 2f else 1f)) {
                var open by remember { mutableStateOf(false) }
                Column(Modifier.width(360.dp)) {
                    ClassicalSearchScopeLine(
                        mode = ClassicalDefaultSearchMode.BILIBILI,
                        neteaseType = NeteaseExploreSearchType.SONG,
                        aggregateSourceCount = 2,
                        hasQuery = true,
                        linkMode = false,
                        onClick = { open = true }
                    )
                    if (open) {
                        ClassicalSearchScopeSheet(
                            mode = ClassicalDefaultSearchMode.BILIBILI,
                            neteaseType = NeteaseExploreSearchType.SONG,
                            preferredSources = defaultClassicalAggregateSources,
                            youtubeAvailable = youtube,
                            neteaseAvailable = netease,
                            sheetMaxWidth = 360.dp,
                            onDismiss = { open = false },
                            onApply = { mode, type, sources ->
                                onApply(mode, type, sources)
                                open = false
                            },
                            onOpenLink = {
                                onLink()
                                open = false
                            }
                        )
                    }
                }
            }
        }
    }
}
