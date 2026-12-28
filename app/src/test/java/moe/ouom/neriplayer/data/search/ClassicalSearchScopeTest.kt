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
                ClassicalDefaultSearchMode.NETEASE, ClassicalDefaultSearchMode.QQ, ClassicalDefaultSearchMode.YOUTUBE),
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
    fun aggregatePickerAndResultsUseAccountOrder() {
        assertEquals(
            listOf(BILIBILI, NETEASE, ClassicalAggregateSource.QQ, YOUTUBE),
            classicalAggregateAvailableSources(youtubeAvailable = true).toList()
        )
    }

    @Test
    fun freshAggregateDefaultsToBilibiliAndNeteaseWithYoutubeOptIn() {
        val fresh = decodeClassicalAggregateSources(null)
        assertEquals(setOf(BILIBILI, NETEASE), fresh)
        assertEquals(setOf(BILIBILI, NETEASE), resolveClassicalAggregateSources(
            fresh, classicalAggregateAvailableSources(youtubeAvailable = true)
        ))
        assertEquals(setOf(BILIBILI, NETEASE), resolveClassicalAggregateSources(
            fresh, classicalAggregateAvailableSources(youtubeAvailable = false)
        ))
        assertEquals(fresh, decodeClassicalAggregateSources(setOf("not-a-source")))
        assertEquals(setOf(NETEASE), decodeClassicalAggregateSources(setOf("NETEASE", "unknown")))
    }

    @Test
    fun oldSavedSubsetIsPreservedUntilUserMakesAnExplicitChange() {
        val saved = decodeClassicalAggregateSources(setOf("BILIBILI", "YOUTUBE"))
        val enabled = classicalAggregateAvailableSources(youtubeAvailable = true)
        assertEquals(setOf(BILIBILI, YOUTUBE), resolveClassicalAggregateSources(saved, enabled))
        assertEquals(saved + NETEASE, toggleClassicalAggregateSource(saved, enabled, NETEASE))
        assertEquals(enabled, toggleClassicalAggregateSource(saved + NETEASE, enabled, ClassicalAggregateSource.QQ))
    }

    @Test
    fun lastAvailableSourceCannotBeUncheckedEvenWhenSignedOut() {
        val available = classicalAggregateAvailableSources(youtubeAvailable = false)
        val preferred = setOf(NETEASE)
        assertEquals(setOf(NETEASE), resolveClassicalAggregateSources(preferred, available))
        assertFalse(canToggleClassicalAggregateSource(NETEASE, setOf(NETEASE), available))
        assertEquals(preferred, toggleClassicalAggregateSource(preferred, available, NETEASE))
        assertEquals(preferred, toggleClassicalAggregateSource(preferred, available, YOUTUBE))
    }

    @Test
    fun hiddenSourcesKeepTheirPreferenceAndFallbackIsNotPermanentlySaved() {
        val onlyYoutube = setOf(YOUTUBE)
        val hidden = classicalAggregateAvailableSources(youtubeAvailable = false)
        assertEquals(setOf(BILIBILI), resolveClassicalAggregateSources(onlyYoutube, hidden))
        assertEquals(onlyYoutube, toggleClassicalAggregateSource(onlyYoutube, hidden, BILIBILI))
        val enabled = classicalAggregateAvailableSources(youtubeAvailable = true)
        assertEquals(onlyYoutube, resolveClassicalAggregateSources(onlyYoutube, enabled))
        val edited = toggleClassicalAggregateSource(onlyYoutube, hidden, NETEASE)
        assertEquals(setOf(BILIBILI, YOUTUBE, NETEASE), edited)
    }
}
