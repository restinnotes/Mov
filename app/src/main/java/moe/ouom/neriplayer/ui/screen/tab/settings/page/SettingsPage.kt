package moe.ouom.neriplayer.ui.screen.tab.settings.page

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.ui.graphics.vector.ImageVector
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.settings.AutoSettingsSchema
import moe.ouom.neriplayer.ksp.annotations.AutoSettingsSectionEntry

internal enum class SettingsPage(
    val titleRes: Int,
    val descriptionRes: Int,
    val icon: ImageVector
) {
    General(
        AutoSettingsSchema.general.metadata,
        Icons.Outlined.Settings
    ),
    Theme(
        AutoSettingsSchema.theme.metadata,
        Icons.Outlined.Palette
    ),
    Accounts(
        titleRes = R.string.settings_login_platforms,
        descriptionRes = R.string.settings_accounts_desc,
        icon = Icons.Filled.AccountCircle
    ),
    Personalization(
        AutoSettingsSchema.personalization.metadata,
        Icons.Outlined.Tune
    ),
    Motion(
        AutoSettingsSchema.motion.metadata,
        Icons.Outlined.Bolt
    ),
    Lyrics(
        AutoSettingsSchema.lyrics.metadata,
        Icons.Outlined.Subtitles
    ),
    Network(
        AutoSettingsSchema.network.metadata,
        Icons.Outlined.Router
    ),
    Playback(
        AutoSettingsSchema.playback.metadata,
        Icons.AutoMirrored.Outlined.PlaylistPlay
    ),
    UsbExclusive(
        titleRes = R.string.settings_usb_exclusive_playback,
        descriptionRes = R.string.settings_usb_exclusive_page_desc,
        icon = Icons.Outlined.Usb
    ),
    PlaybackSource(
        titleRes = R.string.settings_playback_source,
        descriptionRes = R.string.settings_playback_source_desc,
        icon = Icons.Outlined.LibraryMusic
    ),
    AudioQuality(
        AutoSettingsSchema.audioQuality.metadata,
        Icons.Filled.Audiotrack
    ),
    Storage(
        AutoSettingsSchema.storage.metadata,
        Icons.Outlined.Storage
    ),
    StorageCacheDetails(
        titleRes = R.string.settings_storage_cache_details,
        descriptionRes = R.string.settings_storage_cache_details_desc,
        icon = Icons.Outlined.Storage
    ),
    TrafficManagement(
        AutoSettingsSchema.trafficManagement.metadata,
        Icons.Outlined.Analytics
    ),
    Downloads(
        AutoSettingsSchema.download.metadata,
        Icons.Outlined.Download
    ),
    Backup(
        AutoSettingsSchema.backup.metadata,
        Icons.Outlined.Sync
    ),
    ListenTogether(
        titleRes = R.string.settings_listen_together_title,
        descriptionRes = R.string.settings_listen_together_expand,
        icon = Icons.Outlined.Cloud
    ),
    About(
        titleRes = R.string.settings_about,
        descriptionRes = R.string.settings_about_desc,
        icon = Icons.Outlined.Info
    );

    constructor(section: AutoSettingsSectionEntry, fallbackIcon: ImageVector) : this(
        titleRes = section.titleRes,
        descriptionRes = section.descriptionRes,
        icon = section.icon.toSettingsPageIcon(fallbackIcon)
    )
}

internal val SettingsHomePageGroups: List<List<SettingsPage>> = listOf(
    listOf(
        SettingsPage.Accounts,
        SettingsPage.General
    ),
    listOf(
        SettingsPage.Theme,
        SettingsPage.Personalization,
        SettingsPage.Motion
    ),
    listOf(
        SettingsPage.Playback,
        SettingsPage.AudioQuality,
        SettingsPage.PlaybackSource,
        SettingsPage.Lyrics
    ),
    listOf(
        SettingsPage.Network,
        SettingsPage.Downloads,
        SettingsPage.Storage,
        SettingsPage.TrafficManagement
    ),
    listOf(
        SettingsPage.Backup,
        SettingsPage.ListenTogether,
        SettingsPage.About
    )
)

// Group existing destinations without changing search anchors, saved preferences or deep links.
internal data class MovSettingsEntry(
    val first: SettingsPage,
    val title: Int = first.titleRes,
    val description: Int = first.descriptionRes,
    val pages: List<SettingsPage> = listOf(first)
)

internal val movSettingsGroups = listOf(
    R.string.mov_group_accounts to listOf(
        MovSettingsEntry(SettingsPage.Accounts, R.string.mov_home_accounts, R.string.mov_home_accounts_desc)
    ),
    R.string.mov_group_listen to listOf(
        MovSettingsEntry(SettingsPage.Playback, R.string.mov_home_playback, R.string.mov_home_playback_desc,
            listOf(SettingsPage.Playback, SettingsPage.AudioQuality, SettingsPage.PlaybackSource)),
        MovSettingsEntry(SettingsPage.Theme, R.string.mov_home_appearance, R.string.mov_home_appearance_desc,
            listOf(SettingsPage.Theme, SettingsPage.Personalization))
    ),
    R.string.mov_group_data to listOf(
        MovSettingsEntry(SettingsPage.Downloads, R.string.mov_home_downloads, R.string.mov_home_downloads_desc,
            listOf(SettingsPage.Downloads, SettingsPage.Storage, SettingsPage.TrafficManagement)),
        MovSettingsEntry(SettingsPage.Backup, R.string.mov_home_backup),
        MovSettingsEntry(SettingsPage.ListenTogether)
    ),
    R.string.mov_group_system to listOf(
        MovSettingsEntry(SettingsPage.General, R.string.mov_home_general),
        MovSettingsEntry(SettingsPage.Network, R.string.mov_home_advanced, R.string.mov_home_advanced_desc,
            listOf(SettingsPage.Network, SettingsPage.Motion)),
        MovSettingsEntry(SettingsPage.About)
    )
)

internal fun SettingsPage.movHomeEntry(): MovSettingsEntry? =
    if (moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled)
        movSettingsGroups.firstNotNullOfOrNull { (_, entries) -> entries.find { this in it.pages } }
    else null

internal fun resolveSettingsHomePageGroups(): List<List<SettingsPage>> {
    if (!moe.ouom.neriplayer.core.classical.ClassicalLowPower.enabled) {
        return SettingsHomePageGroups
    }
    return movSettingsGroups.map { (_, entries) -> entries.map { it.first } }
}

internal fun SettingsPage.backTargetPage(): SettingsPage? = when (this) {
    SettingsPage.UsbExclusive -> SettingsPage.Playback
    SettingsPage.StorageCacheDetails -> SettingsPage.Storage
    else -> null
}
