package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.data.search.classicalSearchModeOptions

/** Resolve one step in the source bar's order. A swipe never wraps or skips a source. */
internal fun classicalSearchSwipeTarget(
    currentMode: ClassicalDefaultSearchMode,
    youtubeAvailable: Boolean,
    dragPx: Float,
    thresholdPx: Float
): ClassicalDefaultSearchMode? {
    val step = when {
        dragPx <= -thresholdPx -> 1
        dragPx >= thresholdPx -> -1
        else -> return null
    }
    val options = classicalSearchModeOptions(youtubeAvailable)
    val currentIndex = options.indexOf(currentMode)
    if (currentIndex < 0) return null
    return options.getOrNull(currentIndex + step)
}
