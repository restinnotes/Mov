package moe.ouom.neriplayer.ui.screen.classical

import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicalPlaybackPagerGestureTest {
    @Test
    fun `normal touch slop scales by multiplier for diagonal horizontal priority`() {
        val result = resolveClassicalPagerSidePageTouchSlop(
            baseTouchSlopPx = 24f,
            maxExtraSlopPx = 18f
        )
        assertEquals(34.8f, result, 0.001f)
    }

    @Test
    fun `large oem touch slop is capped by max extra slop`() {
        val result = resolveClassicalPagerSidePageTouchSlop(
            baseTouchSlopPx = 48f,
            maxExtraSlopPx = 18f
        )
        assertEquals(66f, result, 0.001f)
    }

    @Test
    fun `non positive base slop stays unchanged`() {
        assertEquals(0f, resolveClassicalPagerSidePageTouchSlop(0f, 18f), 0.001f)
        assertEquals(24f, resolveClassicalPagerSidePageTouchSlop(24f, 0f), 0.001f)
    }
}
