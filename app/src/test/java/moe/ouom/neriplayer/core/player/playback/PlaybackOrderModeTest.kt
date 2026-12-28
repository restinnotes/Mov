package moe.ouom.neriplayer.core.player.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackOrderModeTest {
    @Test
    fun `two taps reach repeat one and four restore sequential playback`() {
        var mode = PlaybackOrderMode.from(Player.REPEAT_MODE_OFF, false)
        for ((repeat, shuffle) in listOf(
            Player.REPEAT_MODE_ALL to false,
            Player.REPEAT_MODE_ONE to false,
            Player.REPEAT_MODE_OFF to true,
            Player.REPEAT_MODE_OFF to false
        )) {
            val next = mode.next()
            assertEquals(repeat, next.repeatMode)
            assertEquals(shuffle, next.shuffleEnabled)
            mode = PlaybackOrderMode.from(repeat, shuffle)
            assertEquals(next, mode)
        }
    }

    @Test
    fun `combined settings from another controller show the effective mode`() {
        val one = PlaybackOrderMode.from(Player.REPEAT_MODE_ONE, true)
        assertEquals(PlaybackOrderMode.REPEAT_ONE, one)
        assertEquals(PlaybackOrderMode.SHUFFLE, one.next())
        val shuffled = PlaybackOrderMode.from(Player.REPEAT_MODE_ALL, true)
        assertEquals(PlaybackOrderMode.SHUFFLE, shuffled)
        assertEquals(PlaybackOrderMode.SEQUENTIAL, shuffled.next())
    }
}
