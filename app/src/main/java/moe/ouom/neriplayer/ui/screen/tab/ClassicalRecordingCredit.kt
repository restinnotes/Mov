package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.data.model.SongItem

internal data class ClassicalRecordingCredit(
    val performer: String? = null,
    val uploader: String? = null,
    val platform: String? = null
)

private val splitBiliTrackFragment = Regex(
    """(?i)^(?:\d{1,3}\.\s+\S|(?:no|nr)\.?\s*\d{1,3}(?:\s*[,.:–—-]|\s+\S)|[IVX]{1,5}\.\s+\S|第[一二三四五六七八九十\d]+[乐樂]章)"""
)

internal fun isLikelySplitBiliTrackFragment(text: String): Boolean =
    splitBiliTrackFragment.containsMatchIn(text.trim())

/** Bili search stores the uploader in artist. Never elevate it (or a YouTube video credit). */
internal fun classicalRecordingCredit(song: SongItem): ClassicalRecordingCredit {
    val custom = song.customArtist?.trim()?.takeIf { it.isNotEmpty() }
    val supplied = song.artist.trim().takeIf { it.isNotEmpty() }
    val isBili = song.channelId.equals("bilibili", ignoreCase = true) ||
        song.album.startsWith("Bilibili", ignoreCase = true)
    return when {
        isBili -> {
            // Legacy Bilibili part songs saved before preserveFullClassicalTitle split
            // "Work - 1. Liebesbotschaft" into name="Work" and artist="1. Liebesbotschaft".
            val uploader = supplied?.takeUnless {
                song.biliCidOrNull() != null && isLikelySplitBiliTrackFragment(it)
            }
            ClassicalRecordingCredit(performer = custom, uploader = uploader)
        }
        song.channelId.equals("youtubeMusic", ignoreCase = true) ->
            ClassicalRecordingCredit(performer = custom, platform = supplied?.takeUnless { it == "YouTube" })
        else -> ClassicalRecordingCredit(performer = custom ?: supplied)
    }
}
