package moe.ouom.neriplayer.ui.screen

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.toColorInt
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import moe.ouom.neriplayer.data.settings.ThemeDefaults

private const val NOW_PLAYING_ACCENT_TRANSITION_MS = 360

@Immutable
internal data class NowPlayingAccentColors(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color
)

/**
 * 播放页局部动态强调色（基于 compositionLocalOf）。
 *
 * 与整树 staticCompositionLocalOf(LocalColorScheme) 不同，仅触发实际读取强调色的
 * 控件叶子节点（播放按钮、进度条、指示点、队列当前项）做平滑渐变，避免切歌时整棵 3 屏 Pager 全量重组。
 */
internal val LocalNowPlayingAccentColors = compositionLocalOf<NowPlayingAccentColors?> { null }

@Composable
internal fun nowPlayingAccentPrimary(): Color =
    LocalNowPlayingAccentColors.current?.primary ?: MaterialTheme.colorScheme.primary

@Composable
internal fun nowPlayingAccentOnPrimary(): Color =
    LocalNowPlayingAccentColors.current?.onPrimary ?: MaterialTheme.colorScheme.onPrimary

@Composable
internal fun nowPlayingAccentPrimaryContainer(): Color =
    LocalNowPlayingAccentColors.current?.primaryContainer ?: MaterialTheme.colorScheme.primaryContainer

@Composable
internal fun nowPlayingAccentOnPrimaryContainer(): Color =
    LocalNowPlayingAccentColors.current?.onPrimaryContainer ?: MaterialTheme.colorScheme.onPrimaryContainer

@Composable
internal fun rememberAnimatedNowPlayingAccentColors(
    dynamicColorEnabled: Boolean,
    coverSeedHex: String?,
    hasVisualCover: Boolean,
    isDark: Boolean,
    paletteStyle: PaletteStyle,
    colorSpec: ColorSpec.SpecVersion
): NowPlayingAccentColors {
    val context = LocalContext.current
    val baseScheme = MaterialTheme.colorScheme
    val target = remember(
        dynamicColorEnabled,
        coverSeedHex,
        hasVisualCover,
        isDark,
        paletteStyle,
        colorSpec,
        baseScheme
    ) {
        when {
            !dynamicColorEnabled -> NowPlayingAccentColors(
                primary = baseScheme.primary,
                onPrimary = baseScheme.onPrimary,
                primaryContainer = baseScheme.primaryContainer,
                onPrimaryContainer = baseScheme.onPrimaryContainer
            )
            !coverSeedHex.isNullOrBlank() -> {
                val sanitized = ThemeDefaults.sanitizeSeedColorHex(coverSeedHex)
                val seed = Color(("#$sanitized").toColorInt())
                // 黑白/灰阶封面使用 Monochrome 样式，避免 MaterialKolor TonalSpot 强行拉出 chroma=36 偏色
                val effectiveStyle = if (moe.ouom.neriplayer.util.media.isAchromaticSeedHex(sanitized)) {
                    PaletteStyle.Monochrome
                } else {
                    paletteStyle
                }
                val scheme = dynamicColorScheme(
                    seedColor = seed,
                    isDark = isDark,
                    style = effectiveStyle,
                    specVersion = colorSpec
                )
                NowPlayingAccentColors(
                    primary = scheme.primary,
                    onPrimary = scheme.onPrimary,
                    primaryContainer = scheme.primaryContainer,
                    onPrimaryContainer = scheme.onPrimaryContainer
                )
            }
            !hasVisualCover && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val scheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                NowPlayingAccentColors(
                    primary = scheme.primary,
                    onPrimary = scheme.onPrimary,
                    primaryContainer = scheme.primaryContainer,
                    onPrimaryContainer = scheme.onPrimaryContainer
                )
            }
            else -> NowPlayingAccentColors(
                primary = baseScheme.primary,
                onPrimary = baseScheme.onPrimary,
                primaryContainer = baseScheme.primaryContainer,
                onPrimaryContainer = baseScheme.onPrimaryContainer
            )
        }
    }

    val primary by animateColorAsState(
        targetValue = target.primary,
        animationSpec = tween(NOW_PLAYING_ACCENT_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "np-accent-primary"
    )
    val onPrimary by animateColorAsState(
        targetValue = target.onPrimary,
        animationSpec = tween(NOW_PLAYING_ACCENT_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "np-accent-on-primary"
    )
    val primaryContainer by animateColorAsState(
        targetValue = target.primaryContainer,
        animationSpec = tween(NOW_PLAYING_ACCENT_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "np-accent-primary-container"
    )
    val onPrimaryContainer by animateColorAsState(
        targetValue = target.onPrimaryContainer,
        animationSpec = tween(NOW_PLAYING_ACCENT_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "np-accent-on-primary-container"
    )
    return NowPlayingAccentColors(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer
    )
}
