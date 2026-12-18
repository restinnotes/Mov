package moe.ouom.neriplayer.data.search

import moe.ouom.neriplayer.data.search.ClassicalAggregateSource.BILIBILI
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource.NETEASE
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource.YOUTUBE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ClassicalSearchScopeTest {
    @Test
    fun aggregateIsListedFirstButDoesNotReplaceStartupPreference() {
        assertEquals(
            listOf(ClassicalDefaultSearchMode.AGGREGATE, ClassicalDefaultSearchMode.BILIBILI,
                ClassicalDefaultSearchMode.NETEASE, ClassicalDefaultSearchMode.YOUTUBE),
            classicalSearchModeOptions(youtubeAvailable = true)
        )
        assertFalse(ClassicalDefaultSearchMode.YOUTUBE in classicalSearchModeOptions(youtubeAvailable = false))
        assertEquals(ClassicalDefaultSearchMode.BILIBILI, normalizeDefaultSearchMode(null, youtubeAvailable = true))
        assertEquals(
            ClassicalDefaultSearchMode.NETEASE,
            normalizeDefaultSearchMode("NETEASE", youtubeAvailable = true)
        )
    }

    @Test
    fun existingAggregateKeepsBiliAndOptionalYoutubeNotNetease() {
        val existing = decodeClassicalAggregateSources(null)
        assertEquals(setOf(BILIBILI, YOUTUBE), existing)
        assertEquals(setOf(BILIBILI), resolveClassicalAggregateSources(
            existing, classicalAggregateAvailableSources(youtubeAvailable = false, neteaseAvailable = true)
        ))
        assertEquals(existing, decodeClassicalAggregateSources(setOf("not-a-source")))
        assertEquals(setOf(NETEASE), decodeClassicalAggregateSources(setOf("NETEASE", "unknown")))
    }

    @Test
    fun lastAvailableSourceCannotBeUnchecked() {
        val available = classicalAggregateAvailableSources(youtubeAvailable = false, neteaseAvailable = false)
        val preferred = setOf(BILIBILI, YOUTUBE)
        assertEquals(setOf(BILIBILI), resolveClassicalAggregateSources(preferred, available))
        assertFalse(canToggleClassicalAggregateSource(BILIBILI, setOf(BILIBILI), available))
        assertEquals(preferred, toggleClassicalAggregateSource(preferred, available, BILIBILI))
        assertEquals(preferred, toggleClassicalAggregateSource(preferred, available, NETEASE))
    }

    @Test
    fun hiddenSourcesKeepTheirPreferenceAndFallbackIsNotPermanentlySaved() {
        val onlyYoutube = setOf(YOUTUBE)
        val hidden = classicalAggregateAvailableSources(youtubeAvailable = false, neteaseAvailable = true)
        assertEquals(setOf(BILIBILI), resolveClassicalAggregateSources(onlyYoutube, hidden))
        assertEquals(onlyYoutube, toggleClassicalAggregateSource(onlyYoutube, hidden, BILIBILI))
        val enabled = classicalAggregateAvailableSources(youtubeAvailable = true, neteaseAvailable = true)
        assertEquals(onlyYoutube, resolveClassicalAggregateSources(onlyYoutube, enabled))
        val edited = toggleClassicalAggregateSource(onlyYoutube, hidden, NETEASE)
        assertEquals(setOf(BILIBILI, YOUTUBE, NETEASE), edited)
    }
}
