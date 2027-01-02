package moe.ouom.neriplayer.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingActionPreferencesTest {

    @Test
    fun `layout avoids orphan middle row until 5 actions`() {
        assertEquals(NowPlayingQuickBarLayout.NONE, resolveNowPlayingQuickBarLayout(0))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_SLOTS, resolveNowPlayingQuickBarLayout(1))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_SLOTS, resolveNowPlayingQuickBarLayout(2))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_SLOTS, resolveNowPlayingQuickBarLayout(3))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_SLOTS, resolveNowPlayingQuickBarLayout(4))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_PLUS_EXTRA_ROW, resolveNowPlayingQuickBarLayout(5))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_PLUS_EXTRA_ROW, resolveNowPlayingQuickBarLayout(6))
        assertEquals(NowPlayingQuickBarLayout.ORIGINAL_PLUS_EXTRA_ROW, resolveNowPlayingQuickBarLayout(7))
    }

    @Test
    fun `zero one and two actions stay balanced without asymmetric bottom bar`() {
        val zero = resolveNowPlayingQuickActionSlots(emptyList())
        assertTrue(zero.titleRight.isEmpty())
        assertFalse(zero.hasBottomControls)
        assertTrue(zero.extraRow.isEmpty())

        val one = resolveNowPlayingQuickActionSlots(listOf(NowPlayingQuickAction.FAVORITE))
        assertEquals(listOf(NowPlayingQuickAction.FAVORITE), one.titleRight)
        assertFalse(one.hasBottomControls)
        assertTrue(one.extraRow.isEmpty())

        val two = resolveNowPlayingQuickActionSlots(
            listOf(NowPlayingQuickAction.PLAYBACK_MODE, NowPlayingQuickAction.SLEEP_TIMER)
        )
        assertTrue(two.titleRight.isEmpty())
        assertEquals(NowPlayingQuickAction.PLAYBACK_MODE, two.bottomLeft)
        assertEquals(NowPlayingQuickAction.SLEEP_TIMER, two.bottomRight)
        assertTrue(two.extraRow.isEmpty())
    }

    @Test
    fun `default actions restore heart plus playback mode and sleep timer without extra row`() {
        val slots = resolveNowPlayingQuickActionSlots(NowPlayingQuickAction.DEFAULT_ACTIONS)
        assertEquals(listOf(NowPlayingQuickAction.FAVORITE), slots.titleRight)
        assertEquals(NowPlayingQuickAction.PLAYBACK_MODE, slots.bottomLeft)
        assertEquals(NowPlayingQuickAction.SLEEP_TIMER, slots.bottomRight)
        assertTrue(slots.extraRow.isEmpty())
    }

    @Test
    fun `fourth action docks beside title instead of opening an orphan middle row`() {
        val slots = resolveNowPlayingQuickActionSlots(
            listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.PLAYBACK_MODE,
                NowPlayingQuickAction.SLEEP_TIMER,
                NowPlayingQuickAction.SOUND
            )
        )
        assertEquals(
            listOf(NowPlayingQuickAction.FAVORITE, NowPlayingQuickAction.SOUND),
            slots.titleRight
        )
        assertEquals(NowPlayingQuickAction.PLAYBACK_MODE, slots.bottomLeft)
        assertEquals(NowPlayingQuickAction.SLEEP_TIMER, slots.bottomRight)
        assertTrue(slots.extraRow.isEmpty())
    }

    @Test
    fun `five to seven actions keep bottom flanks and open a full 3-to-5 middle row`() {
        val five = resolveNowPlayingQuickActionSlots(
            listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.PLAYBACK_MODE,
                NowPlayingQuickAction.SLEEP_TIMER,
                NowPlayingQuickAction.SOUND,
                NowPlayingQuickAction.DOWNLOAD
            )
        )
        assertTrue(five.titleRight.isEmpty())
        assertEquals(NowPlayingQuickAction.PLAYBACK_MODE, five.bottomLeft)
        assertEquals(NowPlayingQuickAction.SLEEP_TIMER, five.bottomRight)
        assertEquals(
            listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.SOUND,
                NowPlayingQuickAction.DOWNLOAD
            ),
            five.extraRow
        )

        val seven = resolveNowPlayingQuickActionSlots(
            listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.PLAYBACK_MODE,
                NowPlayingQuickAction.SLEEP_TIMER,
                NowPlayingQuickAction.SOUND,
                NowPlayingQuickAction.DOWNLOAD,
                NowPlayingQuickAction.NORMALIZE,
                NowPlayingQuickAction.SHARE
            )
        )
        assertTrue(seven.titleRight.isEmpty())
        assertEquals(NowPlayingQuickAction.PLAYBACK_MODE, seven.bottomLeft)
        assertEquals(NowPlayingQuickAction.SLEEP_TIMER, seven.bottomRight)
        assertEquals(5, seven.extraRow.size)
        assertNull(resolveNowPlayingQuickActionSlots(emptyList()).bottomLeft)
    }

    @Test
    fun `slot kind helper matches resolved layout for every count`() {
        assertEquals(
            listOf(NowPlayingQuickActionSlotKind.BOTTOM_LEFT, NowPlayingQuickActionSlotKind.BOTTOM_RIGHT),
            (0 until 2).map { resolveNowPlayingQuickActionSlotKind(it, 2) }
        )
        assertEquals(
            listOf(
                NowPlayingQuickActionSlotKind.TITLE_RIGHT,
                NowPlayingQuickActionSlotKind.BOTTOM_LEFT,
                NowPlayingQuickActionSlotKind.BOTTOM_RIGHT,
                NowPlayingQuickActionSlotKind.TITLE_RIGHT
            ),
            (0 until 4).map { resolveNowPlayingQuickActionSlotKind(it, 4) }
        )
        assertEquals(
            listOf(
                NowPlayingQuickActionSlotKind.MIDDLE_ROW,
                NowPlayingQuickActionSlotKind.BOTTOM_LEFT,
                NowPlayingQuickActionSlotKind.BOTTOM_RIGHT,
                NowPlayingQuickActionSlotKind.MIDDLE_ROW,
                NowPlayingQuickActionSlotKind.MIDDLE_ROW
            ),
            (0 until 5).map { resolveNowPlayingQuickActionSlotKind(it, 5) }
        )
    }

    @Test
    fun `empty selection round-trips via sentinel without reverting to defaults`() {
        val raw = serializeNowPlayingQuickActions(emptyList())
        val parsed = parseNowPlayingQuickActions(raw)
        assertTrue(parsed.isEmpty())
    }

    @Test
    fun `null or blank storage falls back to default actions`() {
        assertEquals(NowPlayingQuickAction.DEFAULT_ACTIONS, parseNowPlayingQuickActions(null))
        assertEquals(NowPlayingQuickAction.DEFAULT_ACTIONS, parseNowPlayingQuickActions("   "))
    }

    @Test
    fun `serialization deduplicates and caps at max 7 actions`() {
        val oversized = listOf(
            NowPlayingQuickAction.FAVORITE,
            NowPlayingQuickAction.SOUND,
            NowPlayingQuickAction.FAVORITE,
            NowPlayingQuickAction.DOWNLOAD,
            NowPlayingQuickAction.SLEEP_TIMER,
            NowPlayingQuickAction.SHARE,
            NowPlayingQuickAction.OPEN_SOURCE,
            NowPlayingQuickAction.NORMALIZE,
            NowPlayingQuickAction.QUALITY,
            NowPlayingQuickAction.PLAYLIST
        )
        val roundTrip = parseNowPlayingQuickActions(serializeNowPlayingQuickActions(oversized))
        assertEquals(MAX_NOW_PLAYING_QUICK_ACTIONS, roundTrip.size)
        assertEquals(
            listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.SOUND,
                NowPlayingQuickAction.DOWNLOAD,
                NowPlayingQuickAction.SLEEP_TIMER,
                NowPlayingQuickAction.SHARE,
                NowPlayingQuickAction.OPEN_SOURCE,
                NowPlayingQuickAction.NORMALIZE
            ),
            roundTrip
        )
    }

    @Test
    fun `overflow actions are strictly complementary to visible player actions`() {
        val visible = resolveVisibleNowPlayingQuickActions(
            configured = listOf(
                NowPlayingQuickAction.FAVORITE,
                NowPlayingQuickAction.SOUND,
                NowPlayingQuickAction.OPEN_SOURCE
            ),
            canOpenSource = false,
            canSwitchQuality = false
        )
        assertEquals(
            listOf(NowPlayingQuickAction.FAVORITE, NowPlayingQuickAction.SOUND),
            visible
        )
        val overflow = resolveOverflowNowPlayingQuickActions(visible)
        assertFalse(NowPlayingQuickAction.FAVORITE in overflow)
        assertFalse(NowPlayingQuickAction.SOUND in overflow)
        assertTrue(NowPlayingQuickAction.OPEN_SOURCE in overflow)
        assertTrue(NowPlayingQuickAction.DOWNLOAD in overflow)
        assertTrue(NowPlayingQuickAction.SLEEP_TIMER in overflow)
        assertTrue(NowPlayingQuickAction.PLAYBACK_MODE in overflow)
    }
}
