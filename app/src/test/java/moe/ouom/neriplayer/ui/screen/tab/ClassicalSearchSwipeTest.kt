package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode.AGGREGATE
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode.BILIBILI
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode.NETEASE
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode.QQ
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode.YOUTUBE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicalSearchSwipeTest {
    @Test fun movesOneStepInBothDirectionsIncludingAggregate() {
        assertEquals(BILIBILI, classicalSearchSwipeTarget(AGGREGATE, true, -40f, 40f))
        assertEquals(NETEASE, classicalSearchSwipeTarget(BILIBILI, true, -400f, 40f))
        assertEquals(AGGREGATE, classicalSearchSwipeTarget(BILIBILI, true, 40f, 40f))
        assertEquals(BILIBILI, classicalSearchSwipeTarget(NETEASE, true, 40f, 40f))
    }

    @Test fun youtubeParticipatesOnlyWhenAvailable() {
        assertEquals(QQ, classicalSearchSwipeTarget(NETEASE, true, -40f, 40f))
        assertEquals(YOUTUBE, classicalSearchSwipeTarget(QQ, true, -40f, 40f))
        assertEquals(QQ, classicalSearchSwipeTarget(YOUTUBE, true, 40f, 40f))
        assertNull(classicalSearchSwipeTarget(QQ, false, -40f, 40f))
        assertNull(classicalSearchSwipeTarget(YOUTUBE, false, 40f, 40f))
    }

    @Test fun ignoresSmallDragsAndDoesNotWrapAtEitherEnd() {
        assertNull(classicalSearchSwipeTarget(BILIBILI, true, -39f, 40f))
        assertNull(classicalSearchSwipeTarget(BILIBILI, true, 39f, 40f))
        assertNull(classicalSearchSwipeTarget(AGGREGATE, true, 200f, 40f))
        assertNull(classicalSearchSwipeTarget(YOUTUBE, true, -200f, 40f))
    }
}
