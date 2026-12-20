package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.data.model.SongItem

internal data class ClassicalRecordingCredit(
    val performer: String? = null,
    val uploader: String? = null,
    val platform: String? = null
)

/** Bili search stores the uploader in artist. Never elevate it (or a YouTube video credit). */
internal fun classicalRecordingCredit(song: SongItem): ClassicalRecordingCredit {
    val custom = song.customArtist?.trim()?.takeIf { it.isNotEmpty() }
    val supplied = song.artist.trim().takeIf { it.isNotEmpty() }
    val isBili = song.channelId.equals("bilibili", ignoreCase = true) ||
        song.album.startsWith("Bilibili", ignoreCase = true)
    return when {
        isBili ->
            ClassicalRecordingCredit(performer = custom, uploader = supplied)
        song.channelId.equals("youtubeMusic", ignoreCase = true) ->
            ClassicalRecordingCredit(performer = custom, platform = supplied?.takeUnless { it == "YouTube" })
        else -> ClassicalRecordingCredit(performer = custom ?: supplied)
    }
}
