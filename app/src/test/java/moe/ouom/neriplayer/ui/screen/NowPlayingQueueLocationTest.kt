package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.queue.BiliQueueRow
import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingQueueLocationTest {

    @Test
    fun locatesByQueuePositionEvenWhenSameTrackAppearsTwice() {
        val song = song(1)
        val rows = listOf(
            BiliQueueRow.Song(song, 0, null),
            BiliQueueRow.Song(song(2), 1, null),
            BiliQueueRow.Song(song, 2, null)
        )
        assertEquals(NowPlayingQueueLocation(2, null), resolveNowPlayingQueueLocation(rows, emptySet(), 2))
    }

    @Test
    fun expandsOnlyTheGroupContainingTheCurrentPart() {
        val rows = listOf(
            header("a", 0), part(0, "a"), part(1, "a"),
            header("b", 2), part(2, "b"), part(3, "b"),
            header("c", 4), part(4, "c"), part(5, "c")
        )
        val collapsed = setOf("a", "b", "c")
        val location = checkNotNull(resolveNowPlayingQueueLocation(rows, collapsed, 3))
        assertEquals(NowPlayingQueueLocation(3, "b"), location)
        val revealed = visibleNowPlayingQueueRows(rows, collapsed - checkNotNull(location.groupToExpand))
        assertEquals(rows[5], revealed[location.displayIndex])
        assertEquals(listOf(rows[0], rows[3], rows[4], rows[5], rows[6]), revealed)
    }

    @Test
    fun locatesVisiblePartAfterAnotherCollapsedGroup() {
        val rows = listOf(header("a", 0), part(0, "a"), part(1, "a"), part(2, null))
        assertEquals(NowPlayingQueueLocation(1, null), resolveNowPlayingQueueLocation(rows, setOf("a"), 2))
    }

    @Test
    fun missingCurrentPartDoesNotSuggestScrollOrExpansion() {
        assertNull(resolveNowPlayingQueueLocation(emptyList(), emptySet(), -1))
        assertNull(resolveNowPlayingQueueLocation(listOf(part(0, null)), emptySet(), 1))
    }

    @Test
    fun collapsedHeaderIsMarkedOnlyForTheExactCurrentRun() {
        // Distinct runs of the same submission must not both be highlighted.
        val first = header("a:0", 0).copy(bvid = "a")
        val second = header("a:3", 3).copy(bvid = "a")
        val bothCollapsed = setOf(first.groupKey, second.groupKey)
        assertFalse(shouldMarkCollapsedQueueGroup(first, bothCollapsed, 3))
        assertTrue(shouldMarkCollapsedQueueGroup(second, bothCollapsed, 3))
        assertTrue(shouldMarkCollapsedQueueGroup(second, bothCollapsed, 4))
        assertFalse(shouldMarkCollapsedQueueGroup(second, bothCollapsed, 5))
        assertFalse(shouldMarkCollapsedQueueGroup(second, bothCollapsed, -1))
        assertFalse(shouldMarkCollapsedQueueGroup(second, setOf(first.groupKey), 3))
    }

    @Test
    fun groupedTitleKeepsDistinctRecordingDatesButNotRepeatedComposer() {
        val may = ClassicalDisplayFields(
            composer = "Ludwig van Beethoven",
            headline = "Piano Sonata No. 32 in C minor",
            catalogue = "Op. 111",
            recordingDate = "1954.5.18-20",
            rawTitle = "Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20",
        )
        val july = may.copy(recordingDate = "1954.7.28")
        assertEquals(
            ClassicalQueueTrackText("Piano Sonata No. 32 in C minor, Op. 111", "1954.5.18-20"),
            classicalQueueTrackText(may, inGroup = true, fallbackArtist = "tANcL-4", showPartArtist = false),
        )
        assertEquals(
            "1954.7.28",
            classicalQueueTrackText(july, inGroup = true, fallbackArtist = "tANcL-4", showPartArtist = false).subtitle,
        )
    }

    @Test
    fun standaloneQueueTitleMovesComposerToSubtitleAndDoesNotRepeatAnEqualArtist() {
        val display = ClassicalDisplayFields(
            composer = "巴赫",
            headline = "B小调弥撒",
            performer = "Busch Quartet",
            note = "tahra",
            rawTitle = "巴赫：B小调弥撒",
        )
        assertEquals(
            ClassicalQueueTrackText("B小调弥撒", "巴赫 · Busch Quartet · tahra"),
            classicalQueueTrackText(display, inGroup = false, fallbackArtist = "Busch Quartet", showPartArtist = false),
        )
    }

    private fun header(key: String, start: Int) = BiliQueueRow.GroupHeader(
        groupKey = key, bvid = key, title = key, count = 2, firstQueueIndex = start
    )

    private fun part(index: Int, groupKey: String?) =
        BiliQueueRow.Song(song(index + 1), index, groupKey)

    private fun song(id: Int) = SongItem(
        id = id.toLong(), name = "Part $id", artist = "Pianist", album = "Work", albumId = 0,
        durationMs = 60_000L, coverUrl = null
    )
}
