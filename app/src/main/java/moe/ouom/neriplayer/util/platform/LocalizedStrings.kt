package moe.ouom.neriplayer.util.platform

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import moe.ouom.neriplayer.core.di.AppContainer

/**
 * Resolves a localized string using the active app language when [AppContainer] is initialized,
 * or falls back cleanly to [fallback] in pure JVM unit tests where Android resources are unavailable.
 */
internal fun appString(@StringRes resId: Int, fallback: String, vararg args: Any): String {
    if (!AppContainer.isInitialized) {
        return formatFallback(fallback, args)
    }
    return runCatching {
        val ctx = LanguageManager.applyLanguage(AppContainer.applicationContext)
        if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }.getOrElse {
        formatFallback(fallback, args)
    }
}

internal fun appQuantityString(
    @PluralsRes resId: Int,
    quantity: Int,
    fallback: String,
    vararg args: Any
): String {
    if (!AppContainer.isInitialized) {
        return formatFallback(fallback, args)
    }
    return runCatching {
        val ctx = LanguageManager.applyLanguage(AppContainer.applicationContext)
        if (args.isEmpty()) {
            ctx.resources.getQuantityString(resId, quantity)
        } else {
            ctx.resources.getQuantityString(resId, quantity, *args)
        }
    }.getOrElse {
        formatFallback(fallback, args)
    }
}

private fun formatFallback(fallback: String, args: Array<out Any>): String {
    if (args.isEmpty()) return fallback
    return runCatching { String.format(fallback, *args) }.getOrDefault(fallback)
}
