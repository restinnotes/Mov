package moe.ouom.neriplayer.data.platform.netease

import androidx.annotation.StringRes
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import org.json.JSONObject

/**
 * 网易云音乐歌曲付费/会员标记（依据接口 `fee` / `privilege.fee` 字段）：
 * - fee == 1: VIP 歌曲（非会员仅试听或无法完整播放）
 * - fee == 4: 付费专辑歌曲（需购买数字专辑）
 * - fee == 0 / 8: 免费或非会员可免费听标准音质，不标为 VIP 限制
 */
enum class NeteaseAccessTag(
    @StringRes val badgeRes: Int,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
) {
    VIP(
        badgeRes = R.string.netease_vip_badge,
        labelRes = R.string.netease_vip_song_label,
        descriptionRes = R.string.netease_vip_song_desc
    ),
    PAID_ALBUM(
        badgeRes = R.string.netease_paid_badge,
        labelRes = R.string.netease_paid_album_label,
        descriptionRes = R.string.netease_paid_album_desc
    );

    companion object {
        fun fromFee(fee: Int?): NeteaseAccessTag? = when (fee) {
            1 -> VIP
            4 -> PAID_ALBUM
            else -> null
        }
    }
}

fun parseNeteasePrivilegeFeeMap(root: JSONObject): Map<Long, Int> {
    val privileges = root.optJSONArray("privileges") ?: return emptyMap()
    val result = HashMap<Long, Int>(privileges.length())
    for (index in 0 until privileges.length()) {
        val item = privileges.optJSONObject(index) ?: continue
        val id = item.optLong("id", 0L)
        if (id <= 0L) continue
        val fee = item.optIntOrNull("fee") ?: continue
        result[id] = fee
    }
    return result
}

fun parseNeteaseSongFee(
    song: JSONObject,
    privilegeFee: Int? = null
): Int? {
    val songFee = song.optIntOrNull("fee")
    val nestedPrivFee = song.optJSONObject("privilege")?.optIntOrNull("fee")
    // 优先采用明确的受限标记（1 = VIP, 4 = 付费专辑），避免某一方缺失或为 0 覆盖真实限制
    val candidates = listOfNotNull(songFee, nestedPrivFee, privilegeFee)
    return candidates.firstOrNull { it == 1 || it == 4 }
        ?: candidates.firstOrNull()
}

fun SongItem.neteaseAccessTag(): NeteaseAccessTag? {
    val isNetease = channelId.equals("netease", ignoreCase = true) ||
        album.startsWith(PlayerManager.NETEASE_SOURCE_TAG, ignoreCase = true) ||
        mediaUri?.contains("music.163.com", ignoreCase = true) == true
    if (!isNetease && neteaseFee == null) return null
    return NeteaseAccessTag.fromFee(neteaseFee)
}

private fun JSONObject.optIntOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val raw = opt(key) ?: return null
    return when (raw) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }
}
