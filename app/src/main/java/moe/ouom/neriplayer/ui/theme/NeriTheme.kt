package moe.ouom.neriplayer.ui.theme

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.theme/NeriTheme
 * Created: 2025/8/8
 */

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.toColorInt
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import moe.ouom.neriplayer.data.settings.ThemeDefaults

private val NeriTypography = Typography()

internal val LocalNeriTargetColorScheme = staticCompositionLocalOf<ColorScheme> {
    lightColorScheme()
}

@Composable
fun NeriTheme(
    followSystemDark: Boolean,
    forceDark: Boolean,
    dynamicColor: Boolean,
    seedColorHex: String,
    paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    colorSpec: ColorSpec.SpecVersion = ColorSpec.SpecVersion.Default,
    systemDark: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    val isDark = when {
        forceDark -> true
        followSystemDark -> systemDark ?: isSystemInDarkTheme()
        else -> false
    }

    val targetColorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            remember(context, isDark) {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
        }
        else -> {
            // 兜底非法 hex: 解析前归一, 避免坏值使 toColorInt 在主题组合期抛异常崩溃
            val seed = remember(seedColorHex) {
                Color(("#${ThemeDefaults.sanitizeSeedColorHex(seedColorHex)}").toColorInt())
            }
            rememberDynamicColorScheme(
                seedColor = seed,
                isDark = isDark,
                style = paletteStyle,
                specVersion = colorSpec
            )
        }
    }

    // MaterialTheme 内部使用 staticCompositionLocalOf(LocalColorScheme)：
    // 此前 48 路逐帧 animateColorAsState 会在每次切歌后连续 420ms 每帧触发整棵应用树全量重组并造成掉帧。
    // 播放页背景已由局部的 NowPlayingAccentBackdrop 负责 450ms 平滑过渡，此处直接提供稳定的目标 ColorScheme。
    CompositionLocalProvider(LocalNeriTargetColorScheme provides targetColorScheme) {
        MaterialTheme(
            colorScheme = targetColorScheme,
            typography = NeriTypography,
            content = content
        )
    }
}
