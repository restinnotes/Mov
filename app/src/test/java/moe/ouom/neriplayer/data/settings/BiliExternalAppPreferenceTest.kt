package moe.ouom.neriplayer.data.settings

import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.settings.generated.AutoSettingsMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BiliExternalAppPreferenceTest {
    @Test
    fun normalize_keepsSupportedValuesAndAliases() {
        assertEquals(
            BiliExternalAppPreference.BILIBILI.storageValue,
            BiliExternalAppPreferencePolicy.normalize(" bilibili ")
        )
        assertEquals(
            BiliExternalAppPreference.BILIBILI.storageValue,
            BiliExternalAppPreferencePolicy.normalize("OFFICIAL")
        )
        assertEquals(
            BiliExternalAppPreference.PILIPLUS.storageValue,
            BiliExternalAppPreferencePolicy.normalize("PiliPlus")
        )
        assertEquals(
            BiliExternalAppPreference.PILIPLUS.storageValue,
            BiliExternalAppPreferencePolicy.normalize("pili_plus")
        )
        assertEquals(
            BiliExternalAppPreference.BROWSER.storageValue,
            BiliExternalAppPreferencePolicy.normalize("browser")
        )
        assertEquals(
            BiliExternalAppPreference.BROWSER.storageValue,
            BiliExternalAppPreferencePolicy.normalize("system")
        )
    }

    @Test
    fun normalize_defaultsToOfficialBilibiliForUnknownValues() {
        assertEquals(
            DEFAULT_BILI_EXTERNAL_APP,
            BiliExternalAppPreferencePolicy.normalize("")
        )
        assertEquals(
            DEFAULT_BILI_EXTERNAL_APP,
            BiliExternalAppPreferencePolicy.normalize("unknown-app")
        )
        assertEquals(
            BiliExternalAppPreference.BILIBILI,
            BiliExternalAppPreferencePolicy.fromStorage(null)
        )
    }

    @Test
    fun schemaRegistersGeneralExternalAppSetting() {
        val setting = AutoSettingsSchema.general.biliExternalApp
        val metadata = AutoSettingsMetadata.setting("bili_external_app")
        assertNotNull(metadata)
        assertEquals("bili_external_app", setting.key)
        assertEquals(DEFAULT_BILI_EXTERNAL_APP, setting.defaultValue)
        assertEquals(R.string.settings_bili_external_app, metadata?.titleRes)
        assertEquals(R.drawable.ic_bilibili, setting.iconRes)
    }
}
