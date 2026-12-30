package moe.ouom.neriplayer.util.platform

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class LanguageManagerTest {

    @Test
    fun systemLanguageUsesOnlyThePrimarySystemLocale() {
        assertEquals(
            Locale.SIMPLIFIED_CHINESE,
            LanguageManager.resolveApplicationLocale(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = listOf(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH),
                fallbackLocale = Locale.ENGLISH
            )
        )
    }

    @Test
    fun changingThePrimarySystemLocaleChangesTheResolvedLanguage() {
        val beforeEnglishIsMovedToSecond = LanguageManager.resolveApplicationLocale(
            language = LanguageManager.Language.SYSTEM,
            systemLocales = listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE),
            fallbackLocale = Locale.SIMPLIFIED_CHINESE
        )
        val afterEnglishIsMovedToSecond = LanguageManager.resolveApplicationLocale(
            language = LanguageManager.Language.SYSTEM,
            systemLocales = listOf(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH),
            fallbackLocale = Locale.ENGLISH
        )

        assertEquals(Locale.ENGLISH, beforeEnglishIsMovedToSecond)
        assertEquals(Locale.SIMPLIFIED_CHINESE, afterEnglishIsMovedToSecond)
    }

    @Test
    fun manualLanguageOverridesEverySystemLocale() {
        assertEquals(
            Locale.ENGLISH,
            LanguageManager.resolveApplicationLocale(
                language = LanguageManager.Language.ENGLISH,
                systemLocales = listOf(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH),
                fallbackLocale = Locale.SIMPLIFIED_CHINESE
            )
        )
        assertEquals(
            Locale.forLanguageTag("zh"),
            LanguageManager.resolveApplicationLocale(
                language = LanguageManager.Language.CHINESE,
                systemLocales = listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE),
                fallbackLocale = Locale.ENGLISH
            )
        )
    }

    @Test
    fun systemLanguageUsesFallbackWhenTheSystemLocaleListIsEmpty() {
        assertEquals(
            Locale.ENGLISH,
            LanguageManager.resolveApplicationLocale(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = emptyList(),
                fallbackLocale = Locale.ENGLISH
            )
        )
    }

    @Test
    fun nonChineseSystemLocalesFallBackToEnglishUi() {
        val nonChineseLocales = listOf(
            Locale.forLanguageTag("ja-JP"),
            Locale.forLanguageTag("de-DE"),
            Locale.forLanguageTag("fr-FR"),
            Locale.forLanguageTag("es-ES")
        )
        for (systemLocale in nonChineseLocales) {
            assertEquals(
                Locale.ENGLISH,
                LanguageManager.resolveApplicationLocale(
                    language = LanguageManager.Language.SYSTEM,
                    systemLocales = listOf(systemLocale),
                    fallbackLocale = Locale.SIMPLIFIED_CHINESE
                )
            )
        }
    }

    @Test
    fun nonChineseFallbackLocaleFallsBackToEnglishUi() {
        assertEquals(
            Locale.ENGLISH,
            LanguageManager.resolveApplicationLocale(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = emptyList(),
                fallbackLocale = Locale.JAPANESE
            )
        )
    }

    @Test
    fun nonChineseSystemLocalesPreserveRealLanguageTagForBilibiliTranslation() {
        assertEquals(
            "ja-JP",
            LanguageManager.resolveBiliLanguageTag(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = listOf(Locale.forLanguageTag("ja-JP")),
                fallbackLocale = Locale.ENGLISH
            )
        )
        assertEquals(
            "es-ES",
            LanguageManager.resolveBiliLanguageTag(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = listOf(Locale.forLanguageTag("es-ES")),
                fallbackLocale = Locale.ENGLISH
            )
        )
        assertEquals(
            "zh-CN",
            LanguageManager.resolveBiliLanguageTag(
                language = LanguageManager.Language.SYSTEM,
                systemLocales = listOf(Locale.SIMPLIFIED_CHINESE),
                fallbackLocale = Locale.ENGLISH
            )
        )
        assertEquals(
            "zh",
            LanguageManager.resolveBiliLanguageTag(
                language = LanguageManager.Language.CHINESE,
                systemLocales = listOf(Locale.forLanguageTag("ja-JP")),
                fallbackLocale = Locale.ENGLISH
            )
        )
        assertEquals(
            "en",
            LanguageManager.resolveBiliLanguageTag(
                language = LanguageManager.Language.ENGLISH,
                systemLocales = listOf(Locale.forLanguageTag("ja-JP")),
                fallbackLocale = Locale.SIMPLIFIED_CHINESE
            )
        )
    }

}
