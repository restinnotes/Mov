package moe.ouom.neriplayer.ui.screen.tab

import org.junit.Assert.assertEquals
import org.junit.Test

class ExploreSearchHeaderCollapseTest {
    @Test
    fun `downward scroll collapses header within bounds and reports consumed delta`() {
        val (offset1, consumed1) = computeExploreSearchHeaderOffset(
            currentOffsetPx = 0f,
            deltaY = -80f,
            maxHeightPx = 200
        )
        assertEquals(-80f, offset1, 0.001f)
        assertEquals(-80f, consumed1, 0.001f)

        val (offset2, consumed2) = computeExploreSearchHeaderOffset(
            currentOffsetPx = offset1,
            deltaY = -200f,
            maxHeightPx = 200
        )
        assertEquals(-200f, offset2, 0.001f)
        assertEquals(-120f, consumed2, 0.001f)
    }

    @Test
    fun `upward scroll reveals collapsed header without deadzone after height shrinks`() {
        val (offset, consumed) = computeExploreSearchHeaderOffset(
            currentOffsetPx = -300f,
            deltaY = 50f,
            maxHeightPx = 200
        )
        assertEquals(-150f, offset, 0.001f)
        assertEquals(50f, consumed, 0.001f)
    }

    @Test
    fun `snap target expands on upward fling or at top and collapses past halfway`() {
        assertEquals(
            0f,
            resolveExploreSearchHeaderSnapTarget(
                offsetPx = -150f,
                maxHeightPx = 200,
                velocityY = 0f,
                forceExpand = true
            ),
            0.001f
        )
        assertEquals(
            0f,
            resolveExploreSearchHeaderSnapTarget(
                offsetPx = -160f,
                maxHeightPx = 200,
                velocityY = 600f,
                forceExpand = false
            ),
            0.001f
        )
        assertEquals(
            -200f,
            resolveExploreSearchHeaderSnapTarget(
                offsetPx = -40f,
                maxHeightPx = 200,
                velocityY = -600f,
                forceExpand = false
            ),
            0.001f
        )
        assertEquals(
            0f,
            resolveExploreSearchHeaderSnapTarget(
                offsetPx = -80f,
                maxHeightPx = 200,
                velocityY = 0f,
                forceExpand = false
            ),
            0.001f
        )
        assertEquals(
            -200f,
            resolveExploreSearchHeaderSnapTarget(
                offsetPx = -120f,
                maxHeightPx = 200,
                velocityY = 0f,
                forceExpand = false
            ),
            0.001f
        )
    }
}
