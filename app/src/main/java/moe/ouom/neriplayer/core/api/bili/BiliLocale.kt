package moe.ouom.neriplayer.core.api.bili

import org.json.JSONObject
import java.util.Locale

/**
 * Bilibili native multi-language (`x-bili-locale-json`) configuration and helpers.
 *
 * Only non-Chinese UI languages explicitly supported by Bilibili's web localization
 * layer attach `x-bili-locale-json` as a URL query parameter (included in WBI signing).
 * Chinese locales never attach the parameter, leaving domestic requests untouched.
 */
object BiliLocale {
    const val QUERY_PARAM = "x-bili-locale-json"

    private val SUPPORTED_TARGET_LANGUAGES = setOf(
        "en", "ja", "es", "pt", "id", "th", "ar", "vi"
    )

    @Volatile
    var autoTranslateEnabled: Boolean = true

    @Volatile
    var uiLanguageTag: String = ""

    fun resolveTargetLanguage(
        languageTag: String = uiLanguageTag,
        enabled: Boolean = autoTranslateEnabled
    ): String? {
        if (!enabled) return null
        val primary = languageTag.trim()
            .replace('_', '-')
            .substringBefore('-')
            .lowercase(Locale.ROOT)
        return primary.takeIf { it in SUPPORTED_TARGET_LANGUAGES }
    }

    fun currentTargetLanguage(): String? = resolveTargetLanguage()

    fun buildLocaleJson(lang: String): String =
        JSONObject()
            .put("c_locale", JSONObject().put("language", lang))
            .put("always_translate", true)
            .toString()

    fun localizeReferer(referer: String, lang: String?): String {
        val target = lang?.takeIf { it.isNotBlank() } ?: return referer
        val trimmed = referer.trimEnd('/')
        return if (trimmed == "https://www.bilibili.com") {
            "https://www.bilibili.com/$target/"
        } else {
            referer
        }
    }

    /**
     * Returns `(displayText, originalTextOrNull)`.
     * `originalTextOrNull` is populated only when a non-blank translation differs from the original.
     */
    fun preferTranslated(translated: String?, original: String): Pair<String, String?> {
        val cleanTranslated = translated?.trim().orEmpty()
        val cleanOriginal = original.trim()
        return if (cleanTranslated.isNotEmpty() && cleanTranslated != cleanOriginal) {
            cleanTranslated to cleanOriginal.takeIf { it.isNotEmpty() }
        } else {
            original to null
        }
    }

    fun isTranslatedStatus(obj: JSONObject, translatedField: String? = null): Boolean {
        if (obj.optString("translate_status") == "translated") return true
        return !translatedField.isNullOrBlank()
    }
}
