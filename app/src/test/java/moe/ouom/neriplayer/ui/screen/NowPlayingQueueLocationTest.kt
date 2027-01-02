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

    @Test
    fun moveNowPlayingQueueBlockReordersWholeGroupsAndSingleTracksCleanly() {
        val a1 = song(1)
        val a2 = song(2)
        val b1 = song(3)
        val a3 = song(4)
        val a4 = song(5)
        val entries = mutableListOf(
            NowPlayingQueueEntry("k1", 0, a1),
            NowPlayingQueueEntry("k2", 1, a2),
            NowPlayingQueueEntry("k3", 2, b1),
            NowPlayingQueueEntry("k4", 3, a3),
            NowPlayingQueueEntry("k5", 4, a4),
        )
        val rows = listOf(
            header("g1", 0), part(0, "g1"), part(1, "g1"),
            part(2, null),
            header("g2", 3), part(3, "g2"), part(4, "g2"),
        )

        // Drag second split group up past single track B1 to stitch right after g1
        assertTrue(moveNowPlayingQueueBlock(entries, rows, setOf("g2"), "header:g2", "k3"))
        assertEquals(listOf("k1", "k2", "k4", "k5", "k3"), entries.map { it.key })

        // Drag single track k3 up past collapsed group g2 (now at 2..3)
        val rowsAfter = listOf(
            header("g1", 0), part(0, "g1"), part(1, "g1"),
            header("g2", 2), part(2, "g2"), part(3, "g2"),
            part(4, null),
        )
        assertTrue(moveNowPlayingQueueBlock(entries, rowsAfter, setOf("g2"), "k3", "header:g2"))
        assertEquals(listOf("k1", "k2", "k3", "k4", "k5"), entries.map { it.key })

        // Drag group g2 up over expanded g1's child k2 jumps across entire g1 without splitting g1
        assertTrue(moveNowPlayingQueueBlock(entries, rows, setOf("g2"), "header:g2", "k2"))
        assertEquals(listOf("k4", "k5", "k1", "k2", "k3"), entries.map { it.key })
    }

    @Test
    fun longActiveGroupShowsHeaderPlusFourAdjacentPartsOnly() {
        val groupHeader = BiliQueueRow.GroupHeader(
            groupKey = "long", bvid = "BV1long", title = "Complete Symphonies", count = 10, firstQueueIndex = 0
        )
        val rows = listOf(groupHeader) + (0 until 10).map { part(it, "long") } + listOf(part(10, null))

        // Playing P6 (index 5) -> header + indices 4, 5, 6, 7 + next track (no redundant footer row)
        val midDisplay = buildWindowedNowPlayingQueueRows(
            rows = rows,
            collapsedGroups = emptySet(),
            activeQueueIndex = 5
        )
        assertEquals(6, midDisplay.size)
        assertTrue(midDisplay[0] is NowPlayingQueueDisplayRow.Header)
        assertEquals(listOf(4, 5, 6, 7), midDisplay.subList(1, 5).map { (it as NowPlayingQueueDisplayRow.Song).row.queueIndex })
        assertEquals(10, (midDisplay[5] as NowPlayingQueueDisplayRow.Song).row.queueIndex)

        // Scroll target frames the group header together with the active adjacent parts!
        assertEquals(0, resolveWindowedQueueScrollTarget(midDisplay, currentQueueIndex = 5))

        // At start edge (index 0) -> shows indices 0, 1, 2, 3
        val startDisplay = buildWindowedNowPlayingQueueRows(rows, emptySet(), activeQueueIndex = 0)
        assertEquals(listOf(0, 1, 2, 3), startDisplay.subList(1, 5).map { (it as NowPlayingQueueDisplayRow.Song).row.queueIndex })

        // At end edge (index 9) -> shows indices 6, 7, 8, 9
        val endDisplay = buildWindowedNowPlayingQueueRows(rows, emptySet(), activeQueueIndex = 9)
        assertEquals(listOf(6, 7, 8, 9), endDisplay.subList(1, 5).map { (it as NowPlayingQueueDisplayRow.Song).row.queueIndex })
    }

    @Test
    fun shortActiveGroupAndSelectionModeNeverHideParts() {
        val shortHeader = BiliQueueRow.GroupHeader(
            groupKey = "short", bvid = "BV1short", title = "Sonata", count = 5, firstQueueIndex = 0
        )
        val shortRows = listOf(shortHeader) + (0 until 5).map { part(it, "short") }
        val shortDisplay = buildWindowedNowPlayingQueueRows(shortRows, emptySet(), activeQueueIndex = 2)
        assertEquals(6, shortDisplay.size) // header + all 5 parts

        val longHeader = BiliQueueRow.GroupHeader(
            groupKey = "long", bvid = "BV1long", title = "Complete", count = 10, firstQueueIndex = 0
        )
        val longRows = listOf(longHeader) + (0 until 10).map { part(it, "long") }
        val selectionDisplay = buildWindowedNowPlayingQueueRows(
            longRows, emptySet(), activeQueueIndex = 5, selectionMode = true
        )
        assertEquals(11, selectionDisplay.size) // header + all 10 parts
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
