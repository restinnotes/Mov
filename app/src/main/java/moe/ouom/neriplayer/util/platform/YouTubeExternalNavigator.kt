package moe.ouom.neriplayer.util.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.platform.youtube.YOUTUBE_MUSIC_MEDIA_URI_SCHEME
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

sealed class YouTubeExternalTarget {
    abstract val webUrl: String

    data class Video(
        val videoId: String,
        val playlistId: String? = null,
        val progressMs: Long? = null
    ) : YouTubeExternalTarget() {
        val cleanVideoId: String = videoId.trim()
        val cleanPlaylistId: String? = playlistId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanProgressSeconds: Long? = progressMs?.takeIf { it >= 1_000L }?.div(1_000L)

        override val webUrl: String
            get() {
                if (cleanVideoId.isEmpty()) return "https://www.youtube.com/"
                val query = buildList {
                    add("v=${urlEncode(cleanVideoId)}")
                    cleanPlaylistId?.let { add("list=${urlEncode(it)}") }
                    cleanProgressSeconds?.let { add("t=${it}s") }
                }
                return "https://www.youtube.com/watch?${query.joinToString("&")}"
            }
    }

    data class Playlist(val playlistId: String) : YouTubeExternalTarget() {
        val cleanPlaylistId: String = playlistId.trim()
        override val webUrl: String =
            if (cleanPlaylistId.isEmpty()) "https://www.youtube.com/"
            else "https://www.youtube.com/playlist?list=${urlEncode(cleanPlaylistId)}"
    }

    data class Channel(val browseId: String) : YouTubeExternalTarget() {
        val cleanBrowseId: String = browseId.trim()
        override val webUrl: String =
            if (cleanBrowseId.isEmpty()) "https://www.youtube.com/"
            else "https://www.youtube.com/channel/${urlEncode(cleanBrowseId)}"
    }

    companion object {
        fun fromSong(
            song: SongItem,
            progressMs: Long? = null
        ): Video? {
            val videoId = extractYouTubeMusicVideoId(song.mediaUri)
                ?: song.audioId?.trim()?.takeIf {
                    it.isNotEmpty() && (
                        song.channelId.equals("youtubeMusic", ignoreCase = true) ||
                            song.channelId.equals("youtube", ignoreCase = true)
                        )
                }
                ?: return null
            val playlistId = extractPlaylistIdFromMediaUri(song.mediaUri)
                ?: song.playlistContextId?.trim()?.takeIf { it.isNotEmpty() }
            return Video(
                videoId = videoId,
                playlistId = playlistId,
                progressMs = progressMs
            )
        }

        fun fromPlaylist(playlist: YouTubeMusicPlaylist): Playlist? {
            val id = playlist.playlistId.trim()
                .ifBlank { playlist.browseId.trim().removePrefix("VL") }
                .takeIf { it.isNotEmpty() }
                ?: return null
            return Playlist(playlistId = id)
        }

        fun fromCreator(creator: YouTubeMusicCreatorSummary): Channel? {
            val browseId = creator.browseId.trim().takeIf { it.isNotEmpty() } ?: return null
            return Channel(browseId = browseId)
        }

        private fun extractPlaylistIdFromMediaUri(mediaUri: String?): String? {
            if (mediaUri.isNullOrBlank()) return null
            return runCatching {
                val query = if (mediaUri.startsWith("$YOUTUBE_MUSIC_MEDIA_URI_SCHEME://")) {
                    mediaUri.substringAfter('?', "")
                } else {
                    URI(mediaUri).rawQuery.orEmpty()
                }
                if (query.isBlank()) return@runCatching null
                query.split('&')
                    .mapNotNull { seg ->
                        val k = URLDecoder.decode(seg.substringBefore('='), Charsets.UTF_8.name())
                        val v = URLDecoder.decode(seg.substringAfter('=', ""), Charsets.UTF_8.name())
                        if (k.isBlank()) null else k to v
                    }
                    .toMap()
                    .let { map -> (map["playlistId"] ?: map["list"])?.trim()?.takeIf { it.isNotEmpty() } }
            }.getOrNull()
        }

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8.name())
    }
}

object YouTubeExternalNavigator {
    fun open(
        context: Context,
        target: YouTubeExternalTarget
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target.webUrl)).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.youtube_external_open_failed, Toast.LENGTH_SHORT).show()
            false
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.youtube_external_open_failed, Toast.LENGTH_SHORT).show()
            false
        }
    }
}
