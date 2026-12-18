package moe.ouom.neriplayer.core.classical.manuscript

import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters

internal data class ManuscriptTimeline(val part: BiliPartChapters?, val local: Boolean)

/**
 * The platform wins as a whole. Never borrow markers from a neighbouring CID. During loading, wait
 * for the platform; if offline, local overlays are clearly labelled and cannot invent a share P.
 */
internal fun manuscriptTimeline(
    official: BiliPartChapters?,
    failed: Boolean,
    playingCid: Long?,
    aid: Long?,
    edition: Edition?,
    language: TitleLanguage,
): ManuscriptTimeline {
    if (official != null && playingCid != null && official.cid != playingCid)
        return ManuscriptTimeline(null, false)
    if (official?.chapters?.isNotEmpty() == true || (official == null && !failed))
        return ManuscriptTimeline(official, false)
    val cid = official?.cid ?: playingCid ?: return ManuscriptTimeline(official, false)
    val marks =
        edition?.chapters(cid, language).orEmpty().map { (s, text) ->
            BiliChapter(text, s.toLong())
        }
    if (marks.isEmpty()) return ManuscriptTimeline(official, false)
    return ManuscriptTimeline(
        official?.copy(chapters = marks) ?: BiliPartChapters(aid ?: 0, cid, null, marks),
        true,
    )
}
