package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.data.playlist.usage.PlaylistUsageRepository
import moe.ouom.neriplayer.data.playlist.usage.UsageEntry

internal const val LOCAL_CATEGORY_PLAYLIST = 0
internal const val LOCAL_CATEGORY_ARTIST = 1

/** Old saved states can still contain the Artist category after a Classical upgrade. */
internal fun visibleLocalLibraryCategory(savedCategory: Int, showLocalArtists: Boolean): Int =
    if (showLocalArtists && savedCategory == LOCAL_CATEGORY_ARTIST) {
        LOCAL_CATEGORY_ARTIST
    } else {
        LOCAL_CATEGORY_PLAYLIST
    }

internal fun restoredLocalArtistName(savedName: Any?, showLocalArtists: Boolean): String? =
    (savedName as? String)?.takeIf { showLocalArtists && it.isNotBlank() }

/** Filter the presentation, not the stored/synced usage records. */
internal fun visibleLibraryUsageEntries(
    entries: List<UsageEntry>,
    showLocalArtists: Boolean
): List<UsageEntry> =
    if (showLocalArtists) {
        entries
    } else {
        entries.filterNot { it.source.equals(PlaylistUsageRepository.SOURCE_LOCAL_ARTIST, ignoreCase = true) }
    }
