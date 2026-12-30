package moe.ouom.neriplayer.ui.screen.classical

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.*

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerGestureGuideTest {
    private val context = mock(Context::class.java)
    private val preferences = mock(SharedPreferences::class.java)
    private val editor = mock(SharedPreferences.Editor::class.java)
    private val awaitingFrame = CompletableDeferred<Unit>()
    private val clock = BroadcastFrameClock { awaitingFrame.complete(Unit) }

    init {
        `when`(context.getSharedPreferences("mov_player_guide", Context.MODE_PRIVATE)).thenReturn(preferences)
        `when`(preferences.edit()).thenReturn(editor)
        `when`(editor.putBoolean("shown", true)).thenReturn(editor)
        doAnswer {
            `when`(preferences.getBoolean("shown", false)).thenReturn(true)
            null
        }.`when`(editor).apply()
    }

    @Test
    fun `first frame starts 5500 ms and a new player stays quiet`() = runTest {
        val guide = PlayerGestureGuide()
        launch(clock) { guide.showOnce(context, hasParts = false) }
        awaitingFrame.await()
        clock.sendFrame(0L)
        runCurrent()
        advanceTimeBy(5_499)
        assertTrue(guide.visible)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(guide.visible)
        val reopened = PlayerGestureGuide()
        reopened.showOnce(context, hasParts = false)
        assertFalse(reopened.visible)
        verify(editor, times(1)).apply()
    }

    @Test
    fun `touch dismisses immediately and leaving early does not replay the guide`() = runTest {
        val guide = PlayerGestureGuide()
        val job = launch(clock) { guide.showOnce(context, hasParts = false) }
        awaitingFrame.await()
        clock.sendFrame(0L)
        runCurrent()
        assertTrue(guide.visible)
        guide.dismiss()
        assertFalse(guide.visible)
        job.cancelAndJoin()
        guide.showOnce(context, hasParts = false)
        assertFalse(guide.visible)
    }

    @Test
    fun `leaving before first frame does not consume the guide`() = runTest {
        val guide = PlayerGestureGuide()
        val job = launch(clock) { guide.showOnce(context, hasParts = false) }
        awaitingFrame.await()
        job.cancelAndJoin()
        assertFalse(guide.visible)
        verify(preferences, never()).edit()
    }
}
