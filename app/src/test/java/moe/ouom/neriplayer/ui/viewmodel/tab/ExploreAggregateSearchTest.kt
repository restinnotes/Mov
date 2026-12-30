package moe.ouom.neriplayer.ui.viewmodel.tab

import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.search.classicalAggregateAvailableSources
import moe.ouom.neriplayer.data.search.defaultClassicalAggregateSources
import moe.ouom.neriplayer.data.search.resolveClassicalAggregateSources
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.normalizeDefaultSearchMode
import moe.ouom.neriplayer.data.settings.EnabledSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ExploreAggregateSearchTest {
    @Test
    fun `expanded terms follow completed searches and disappear during a query edit`() {
        val state = ExploreUiState(
            searchKeyword = "贝九", searchDisplayQuery = "贝九",
            expandedQueries = listOf("贝九", "贝多芬 第九交响曲", "Beethoven Symphony No. 9")
        )
        assertEquals(listOf("贝多芬 第九交响曲", "Beethoven Symphony No. 9"), state.visibleSearchExpansions("贝九 "))
        assertTrue(state.visibleSearchExpansions("贝五").isEmpty())
        assertTrue(state.visibleSearchExpansions("").isEmpty())
    }

    @Test
    fun `aggregate expansions deduplicate providers and survive pagination but not a fresh search`() {
        val first = AggregateProviderState().acceptPage(1, emptyList(), true, listOf("Beethoven"))
        val next = first.acceptPage(2, emptyList(), false)
        val other = AggregateProviderState(expandedQueries = listOf("BEETHOVEN", "贝多芬"))
        val state = ExploreUiState(aggregateEnabled = true, aggregate = AggregateSearchState(
            keyword = "贝多芬", matchQuery = "贝多芬",
            providers = mapOf(ClassicalAggregateSource.BILIBILI to next, ClassicalAggregateSource.NETEASE to other)
        ))
        assertEquals(listOf("Beethoven"), state.visibleSearchExpansions("贝多芬"))
        assertTrue(next.acceptPage(1, emptyList(), false).expandedQueries.isEmpty())
    }

    @Test
    fun `clean classical install defaults to bilibili`() {
        assertEquals(
            ExploreSearchMode.Provider(SearchSource.BILIBILI),
            resolveInitialSearchMode(
                classical = true,
                defaultMode = ClassicalDefaultSearchMode.BILIBILI,
                youtubeAvailable = true
            )
        )
    }

    @Test
    fun `preference switches default to aggregate or youtube`() {
        assertEquals(
            ExploreSearchMode.Aggregate,
            resolveInitialSearchMode(
                classical = true,
                defaultMode = ClassicalDefaultSearchMode.AGGREGATE,
                youtubeAvailable = true
            )
        )
        assertEquals(
            ExploreSearchMode.Provider(SearchSource.YOUTUBE_MUSIC),
            resolveInitialSearchMode(
                classical = true,
                defaultMode = ClassicalDefaultSearchMode.YOUTUBE,
                youtubeAvailable = true
            )
        )
    }

    @Test
    fun `stale youtube default falls back safely`() {
        assertEquals(
            ExploreSearchMode.Provider(SearchSource.BILIBILI),
            resolveInitialSearchMode(
                classical = true,
                defaultMode = ClassicalDefaultSearchMode.YOUTUBE,
                youtubeAvailable = false
            )
        )
        assertEquals(
            ClassicalDefaultSearchMode.BILIBILI,
            normalizeDefaultSearchMode("YOUTUBE", youtubeAvailable = false)
        )
        assertEquals(
            ClassicalDefaultSearchMode.BILIBILI,
            normalizeDefaultSearchMode("BOGUS", youtubeAvailable = true)
        )
    }

    @Test
    fun `official flavor falls back when netease is disabled`() {
        assertEquals(
            ExploreSearchMode.Provider(SearchSource.QQ),
            resolveInitialSearchMode(
                classical = false,
                defaultMode = ClassicalDefaultSearchMode.BILIBILI,
                youtubeAvailable = true,
                enabledSources = EnabledSources(bilibili = false, netease = false)
            )
        )
    }

    @Test
    fun `official flavor keeps legacy default`() {
        assertEquals(
            ExploreSearchMode.Provider(SearchSource.NETEASE),
            resolveInitialSearchMode(
                classical = false,
                defaultMode = ClassicalDefaultSearchMode.BILIBILI,
                youtubeAvailable = true
            )
        )
    }

    @Test
    fun `aggregate dedups only identical source identities`() {
        val song = biliSong(aid = 1001L, bvid = "BV1xx411c7mD")
        val first = listOf(ExploreSearchResult.Song(song))
        val merged = mergeAggregateProviderItems(first, listOf(ExploreSearchResult.Song(song)))
        assertEquals(1, merged.size)
        val other = biliSong(aid = 1002L, bvid = "BV1yy411c7mE")
        val grown = mergeAggregateProviderItems(first, listOf(ExploreSearchResult.Song(other)))
        assertEquals(2, grown.size)
        assertTrue(grown.map { it.stableKey }.distinct().size == 2)
    }

    @Test
    fun retriesTargetTheFailedSourceAndKeepOtherSourceState() {
        val ready = AggregateProviderState(page = 1, hasMore = true)
        val failed = AggregateProviderState(error = "login")
        val aggregate = AggregateSearchState(
            providers = mapOf(ClassicalAggregateSource.BILIBILI to ready, ClassicalAggregateSource.NETEASE to failed)
        )
        assertEquals(2, ready.nextRequestPage())
        assertEquals(1, failed.nextRequestPage())
        assertNull(failed.copy(loading = true).nextRequestPage())
        val updated = aggregate.updateProviderIfCurrent(ClassicalAggregateSource.NETEASE, 2, 2) {
            it.copy(loading = true, error = null)
        }
        assertSame(ready, updated.providers[ClassicalAggregateSource.BILIBILI])
        assertTrue(requireNotNull(updated.providers[ClassicalAggregateSource.NETEASE]).loading)
    }

    @Test
    fun staleRepliesAndDeselectedSourcesCannotPublishResults() {
        val aggregate = AggregateSearchState(
            providers = mapOf(ClassicalAggregateSource.BILIBILI to AggregateProviderState(loading = true))
        )
        assertSame(aggregate, aggregate.updateProviderIfCurrent(ClassicalAggregateSource.BILIBILI, 1, 2) {
            error("stale reply must not run")
        })
        assertSame(aggregate, aggregate.updateProviderIfCurrent(ClassicalAggregateSource.NETEASE, 2, 2) {
            error("deselected provider must not run")
        })
    }

    @Test
    fun pagingDeduplicatesIdsNotIdenticalTitles() {
        val first = ExploreSearchResult.Song(biliSong(1001, "BV1xx411c7mD").copy(name = "D. 899"))
        val differentRecording = ExploreSearchResult.Song(biliSong(1002, "BV1yy411c7mE").copy(name = "D. 899"))
        val initial = AggregateProviderState().acceptPage(1, listOf(first), hasMore = true)
        val next = initial.acceptPage(2, listOf(first, differentRecording), hasMore = false)
        assertEquals(listOf(first, differentRecording), next.items)
        assertNull(next.nextRequestPage())
    }

    @Test
    fun anonymousNeteaseDispatchesBothPagesAndKeepsItsOwnResults() = runTest {
        val selected = resolveClassicalAggregateSources(
            defaultClassicalAggregateSources, classicalAggregateAvailableSources(youtubeAvailable = false)
        )
        assertEquals(setOf(ClassicalAggregateSource.BILIBILI, ClassicalAggregateSource.NETEASE), selected)
        val requests = mutableListOf<Int>()
        suspend fun fetch(page: Int): List<ExploreSearchResult> = dispatchClassicalAggregatePage(
            source = ClassicalAggregateSource.NETEASE,
            page = page,
            fetchBilibili = { error("different provider") },
            fetchYouTube = { error("disabled provider") },
            fetchQq = { error("different provider") },
            fetchNetease = {
                requests += it
                listOf(ExploreSearchResult.Song(biliSong(it.toLong(), "fixture").copy(
                    channelId = "netease", audioId = it.toString(), album = "Netease"
                )))
            }
        )
        val first = AggregateProviderState().acceptPage(1, fetch(1), hasMore = true)
        val secondPage = requireNotNull(first.nextRequestPage())
        val second = first.acceptPage(secondPage, fetch(secondPage), hasMore = false)
        assertEquals(listOf(1, 2), requests)
        assertEquals(2, second.items.size)
        assertNull(second.nextRequestPage())
    }

    private fun biliSong(aid: Long, bvid: String): SongItem {
        return SongItem(
            id = aid,
            name = "title $bvid",
            artist = "uploader",
            album = "Bilibili|$bvid",
            albumId = 0L,
            durationMs = 180_000L,
            coverUrl = null,
            channelId = "bilibili",
            audioId = aid.toString()
        )
    }
}
