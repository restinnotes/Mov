package moe.ouom.neriplayer.core.classical

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.first
import moe.ouom.neriplayer.data.settings.SettingsRepository

/**
 * Classical 一次性默认值。
 *
 * - 仅 classical flavor：
 *   1. 新安装默认关闭普通 Trending/Radar/Recommendation 卡片（雷达歌单、私人雷达、每日推荐等网易推荐流）；
 *   2. 默认关闭播放页常亮（`nowplaying_keep_screen_on`），避免听长乐章忘息屏导致 screen-bright 持锁耗电；
 * - 每项只做一次，用户在设置页可随时改回；official flavor 不触碰。
 */
object ClassicalHomeDefaults {
    private const val PREFS = "classical_home_defaults"
    private const val KEY_APPLIED = "applied_v1"
    private const val KEY_KEEP_SCREEN_ON_APPLIED = "keep_screen_on_v1"

    suspend fun applyIfNeeded(context: Context, settings: SettingsRepository) {
        if (!ClassicalLowPower.enabled) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_APPLIED, false)) {
            val trending = runCatching { settings.homeCardTrendingFlow.first() }.getOrDefault(true)
            val radar = runCatching { settings.homeCardRadarFlow.first() }.getOrDefault(true)
            val recommended = runCatching { settings.homeCardRecommendedFlow.first() }.getOrDefault(true)
            // 仅当三者仍是 schema 默认（全 true）时降级；用户改过任意一项就不动。
            if (trending && radar && recommended) {
                runCatching { settings.setHomeCardTrending(false) }
                runCatching { settings.setHomeCardRadar(false) }
                runCatching { settings.setHomeCardRecommended(false) }
            }
            prefs.edit { putBoolean(KEY_APPLIED, true) }
        }
        if (!prefs.getBoolean(KEY_KEEP_SCREEN_ON_APPLIED, false)) {
            val keepScreenOn = runCatching { settings.nowPlayingKeepScreenOnFlow.first() }.getOrDefault(true)
            if (keepScreenOn) {
                runCatching { settings.setNowPlayingKeepScreenOn(false) }
            }
            prefs.edit { putBoolean(KEY_KEEP_SCREEN_ON_APPLIED, true) }
        }
    }
}
