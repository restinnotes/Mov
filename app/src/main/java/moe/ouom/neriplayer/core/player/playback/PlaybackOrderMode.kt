package moe.ouom.neriplayer.core.player.playback

import androidx.media3.common.Player

internal enum class PlaybackOrderMode(val repeatMode: Int, val shuffleEnabled: Boolean = false) {
    SEQUENTIAL(Player.REPEAT_MODE_OFF),
    REPEAT_ALL(Player.REPEAT_MODE_ALL),
    REPEAT_ONE(Player.REPEAT_MODE_ONE),
    SHUFFLE(Player.REPEAT_MODE_OFF, shuffleEnabled = true);

    fun next(): PlaybackOrderMode = when (this) {
        SEQUENTIAL -> REPEAT_ALL
        REPEAT_ALL -> REPEAT_ONE
        REPEAT_ONE -> SHUFFLE
        SHUFFLE -> SEQUENTIAL
    }

    companion object {
        // 横屏和一起听允许组合状态。优先显示当前曲目结束后的实际行为。
        fun from(repeatMode: Int, shuffleEnabled: Boolean): PlaybackOrderMode = when {
            repeatMode == Player.REPEAT_MODE_ONE -> REPEAT_ONE
            shuffleEnabled -> SHUFFLE
            repeatMode == Player.REPEAT_MODE_ALL -> REPEAT_ALL
            else -> SEQUENTIAL
        }
    }
}
