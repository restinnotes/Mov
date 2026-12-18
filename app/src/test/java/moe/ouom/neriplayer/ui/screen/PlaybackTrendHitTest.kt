package moe.ouom.neriplayer.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTrendHitTest {
    @Test fun everyDayIncludingBothEdgesSelectsItsOwnBar() {
        for (count in listOf(1, 7, 13, 30)) {
            val width = 301
            for (index in 0 until count) {
                val center = (index + 0.5f) * width / count
                assertEquals(index, trendBinAt(center, width, count, rtl = false))
                assertEquals(count - 1 - index, trendBinAt(center, width, count, rtl = true))
            }
            assertEquals(0, trendBinAt(0f, width, count, false))
            assertEquals(count - 1, trendBinAt(width.toFloat(), width, count, false))
        }
    }

    @Test fun invalidCoordinatesAndEmptyChartsDoNotSelectAnUnrelatedBar() {
        for (x in listOf(-0.1f, 111f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull(trendBinAt(x, 110, 7, false))
        }
        assertNull(trendBinAt(0f, 0, 7, false))
        assertNull(trendBinAt(0f, 100, 0, false))
    }
}
