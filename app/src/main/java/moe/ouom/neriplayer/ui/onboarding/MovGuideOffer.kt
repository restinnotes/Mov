package moe.ouom.neriplayer.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import moe.ouom.neriplayer.core.logging.NPLogger
import java.io.IOException

@Composable
internal fun rememberMovGuideOffer(enabled: Boolean, claimIfNew: suspend () -> Boolean): MutableState<Boolean> {
    val show = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (enabled) {
            try {
                // Do not hide a restored, in-progress card just because it was already claimed.
                if (claimIfNew()) show.value = true
            } catch (e: IOException) {
                // A failed settings read/write must never block entry to Home.
                NPLogger.w("MovGuide", "Could not check the listening guide flag", e)
            }
        } else {
            show.value = false
        }
    }
    return show
}
