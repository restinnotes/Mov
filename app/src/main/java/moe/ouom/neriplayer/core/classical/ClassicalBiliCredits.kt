package moe.ouom.neriplayer.core.classical

import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.classical.source.BiliSourceIntro
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.BiliUploaderSummary
import moe.ouom.neriplayer.data.model.SongItem

internal sealed interface ClassicalBiliUploaderTarget {
    data class ByBvid(val bvid: String) : ClassicalBiliUploaderTarget
    data class ByAid(val aid: Long, val cid: Long? = null) : ClassicalBiliUploaderTarget

    fun matches(bvid: String, aid: Long): Boolean = when (this) {
        is ByBvid -> this.bvid == bvid
        is ByAid -> this.aid == aid
    }
}

internal fun SongItem.isClassicalBiliCreditSource(): Boolean {
    val source = channelId?.trim()
    return if (!source.isNullOrBlank()) {
        source.equals("bilibili", ignoreCase = true)
    } else {
        album.substringBefore('|').equals(PlayerManager.BILI_SOURCE_TAG, ignoreCase = true)
    }
}

/** Legacy song IDs can encode a part number; never treat them as an uploader lookup key. */
internal fun SongItem.classicalBiliUploaderTarget(): ClassicalBiliUploaderTarget? {
    if (!isClassicalBiliCreditSource()) return null
    val bvid = biliBvidOrNull()
    if (bvid != null) return ClassicalBiliUploaderTarget.ByBvid(bvid)
    val aid = audioId?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: return null
    return ClassicalBiliUploaderTarget.ByAid(aid, cid = biliCidOrNull())
}

/** Only the matching video's owner record, never title punctuation or a legacy artist string. */
internal fun ClassicalBiliUploaderTarget?.verifiedBiliUploaderName(intro: BiliSourceIntro?): String? {
    if (this == null || intro == null || intro.uploaderMid <= 0L || !matches(intro.bvid, intro.aid)) return null
    return intro.uploaderName.trim().takeIf { it.isNotEmpty() }
}

/** The click opens a verified owner MID, not a search by the displayed name. */
internal fun ClassicalBiliUploaderTarget.verifiedBiliUploader(
    info: BiliClient.VideoBasicInfo
): BiliUploaderSummary? {
    if (!matches(info.bvid, info.aid) || info.ownerMid <= 0L) return null
    // Some old saved parts have only an AID hint. Check their known CID as well.
    if (this is ClassicalBiliUploaderTarget.ByAid && cid != null && info.pages.none { it.cid == cid }) {
        return null
    }
    val name = info.ownerName.trim().takeIf { it.isNotEmpty() } ?: return null
    return BiliUploaderSummary(info.ownerMid, name, info.ownerFace)
}
