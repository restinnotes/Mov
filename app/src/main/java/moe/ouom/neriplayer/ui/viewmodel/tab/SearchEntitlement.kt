package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.data.model.SongItem

enum class QqEntitlementStatus {
    ANONYMOUS,
    EXPIRED,
    NONE,
    VIP,
    SVIP,
    UNKNOWN,
}

enum class NeteaseEntitlementStatus {
    ANONYMOUS,
    NONE,
    VIP,
    UNKNOWN,
}

data class SearchEntitlements(
    val qq: QqEntitlementStatus = QqEntitlementStatus.UNKNOWN,
    val netease: NeteaseEntitlementStatus = NeteaseEntitlementStatus.UNKNOWN,
)

enum class TrackPlayability {
    PLAYABLE,
    RESTRICTED,
    UNKNOWN,
}

fun hasSongPaywallFlag(song: SongItem): Boolean = when (song.channelId?.lowercase().orEmpty()) {
    "qq" -> song.qqAccess?.lowercase() in setOf("vip", "unavailable", "preview")
    "netease" -> song.neteaseFee == 1 || song.neteaseFee == 4
    else -> false
}

/**
 * Stable sort tier for placing playable/unflagged tracks ahead of
 * unknown-entitlement VIP/paid tracks and confirmed restricted tracks.
 */
fun playabilitySortTier(song: SongItem?, playability: TrackPlayability): Int = when {
    playability == TrackPlayability.RESTRICTED -> 2
    playability == TrackPlayability.UNKNOWN && song != null && hasSongPaywallFlag(song) -> 1
    else -> 0
}

internal fun sortExploreResultsByPlayability(
    items: List<ExploreSearchResult>,
    entitlements: SearchEntitlements,
): List<ExploreSearchResult> {
    if (items.size <= 1) return items
    return items.sortedBy { item ->
        val song = (item as? ExploreSearchResult.Song)?.song ?: return@sortedBy 0
        playabilitySortTier(song, classifySongPlayability(song, entitlements))
    }
}

/**
 * Conservative entitlement classification for aggregate search.
 * Only folds tracks confirmed unavailable or VIP-gated when the account is confirmed
 * anonymous/expired/non-VIP. Unknown or failed entitlement lookups remain visible.
 */
fun classifySongPlayability(
    song: SongItem,
    entitlements: SearchEntitlements,
): TrackPlayability {
    val source = song.channelId?.lowercase().orEmpty()
    return when (source) {
        "qq" -> when (song.qqAccess?.lowercase()) {
            "unavailable", "preview" -> TrackPlayability.RESTRICTED
            "vip" -> when (entitlements.qq) {
                QqEntitlementStatus.VIP, QqEntitlementStatus.SVIP -> TrackPlayability.PLAYABLE
                QqEntitlementStatus.ANONYMOUS, QqEntitlementStatus.EXPIRED, QqEntitlementStatus.NONE -> TrackPlayability.RESTRICTED
                QqEntitlementStatus.UNKNOWN -> TrackPlayability.UNKNOWN
            }
            null, "" -> TrackPlayability.PLAYABLE
            else -> TrackPlayability.UNKNOWN
        }
        "netease" -> when (song.neteaseFee) {
            // A paid album may already be owned. Membership alone cannot tell us.
            4 -> if (entitlements.netease == NeteaseEntitlementStatus.ANONYMOUS)
                TrackPlayability.RESTRICTED else TrackPlayability.UNKNOWN
            1 -> when (entitlements.netease) {
                NeteaseEntitlementStatus.VIP -> TrackPlayability.PLAYABLE
                NeteaseEntitlementStatus.ANONYMOUS, NeteaseEntitlementStatus.NONE -> TrackPlayability.RESTRICTED
                NeteaseEntitlementStatus.UNKNOWN -> TrackPlayability.UNKNOWN
            }
            0, 8 -> TrackPlayability.PLAYABLE
            else -> TrackPlayability.UNKNOWN
        }
        else -> TrackPlayability.PLAYABLE
    }
}

fun parseNeteaseEntitlementJson(root: org.json.JSONObject): NeteaseEntitlementStatus {
    if (root.optInt("code", -1) != 200) return NeteaseEntitlementStatus.UNKNOWN
    val account = root.optJSONObject("account")
    val profile = root.optJSONObject("profile")
    if (root.has("account") && root.isNull("account") && profile == null) return NeteaseEntitlementStatus.ANONYMOUS
    val types = listOfNotNull(account, profile).map { it.optInt("vipType", -1) }
    return when {
        types.any { it > 0 } -> NeteaseEntitlementStatus.VIP
        0 in types -> NeteaseEntitlementStatus.NONE
        else -> NeteaseEntitlementStatus.UNKNOWN
    }
}
