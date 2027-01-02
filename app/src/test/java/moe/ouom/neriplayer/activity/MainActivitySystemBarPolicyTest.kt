package moe.ouom.neriplayer.activity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivitySystemBarPolicyTest {

    @Test
    fun `now playing follows app light and dark theme for system bar icons`() {
        assertFalse(
            shouldUseLightSystemBarIcons(
                isDarkTheme = false,
                isNowPlayingVisible = true
            )
        )
        assertTrue(
            shouldUseLightSystemBarIcons(
                isDarkTheme = true,
                isNowPlayingVisible = true
            )
        )
    }

    @Test
    fun `non player screens continue to follow the app theme`() {
        assertFalse(
            shouldUseLightSystemBarIcons(
                isDarkTheme = false,
                isNowPlayingVisible = false
            )
        )
        assertTrue(
            shouldUseLightSystemBarIcons(
                isDarkTheme = true,
                isNowPlayingVisible = false
            )
        )
    }
}
