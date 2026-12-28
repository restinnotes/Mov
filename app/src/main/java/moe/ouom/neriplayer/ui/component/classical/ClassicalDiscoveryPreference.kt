package moe.ouom.neriplayer.ui.component.classical

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

// Device preference, deliberately outside synchronised user data and upstream settings.
internal class RecommendationSwitch(val enabled: Boolean, val set: (Boolean) -> Unit)
@Composable
internal fun rememberRecommendationSwitch(): RecommendationSwitch {
    val app = LocalContext.current.applicationContext
    val prefs = remember(app) { app.getSharedPreferences("mov_classical_home", Context.MODE_PRIVATE) }
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean("recommendations", true)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "recommendations") enabled = p.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        enabled = prefs.getBoolean("recommendations", true)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return RecommendationSwitch(enabled) { value ->
        enabled = value
        prefs.edit().putBoolean("recommendations", value).apply()
    }
}
