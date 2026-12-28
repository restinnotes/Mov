package moe.ouom.neriplayer.data.settings

import java.util.Locale

enum class BiliExternalAppPreference(
    val storageValue: String
) {
    BILIBILI("bilibili"),
    PILIPLUS("piliplus"),
    BROWSER("browser")
}

const val DEFAULT_BILI_EXTERNAL_APP = "bilibili"

object BiliExternalAppPreferencePolicy {
    fun normalize(value: String): String = fromStorage(value).storageValue

    fun fromStorage(value: String?): BiliExternalAppPreference {
        return when (value?.trim()?.lowercase(Locale.ROOT)) {
            BiliExternalAppPreference.BILIBILI.storageValue,
            "bili",
            "official" -> BiliExternalAppPreference.BILIBILI
            BiliExternalAppPreference.PILIPLUS.storageValue,
            "pili_plus",
            "pili" -> BiliExternalAppPreference.PILIPLUS
            BiliExternalAppPreference.BROWSER.storageValue,
            "system",
            "web" -> BiliExternalAppPreference.BROWSER
            else -> BiliExternalAppPreference.BILIBILI
        }
    }
}
