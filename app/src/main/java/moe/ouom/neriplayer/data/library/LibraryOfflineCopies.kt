package moe.ouom.neriplayer.data.library

import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.local.media.preferredLocalMediaReference
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

/** Read-only projection. The inputs are imports and the finalized download catalogue, never
 * PlayerCache, pending jobs, title/artist guesses, or the user's favorite memberships. */
internal class LibraryOfflineCopies(imports: List<SongItem>, downloads: List<DownloadedSong>) {
    private data class Copy(val song: SongItem, val minimumSize: Long)
    private val saved = downloads.map { Copy(it.toPlaybackSongItem(), it.fileSize.coerceAtLeast(1)) }
    private val byRecording = (imports.map { Copy(it, 1) } + saved).groupBy { it.song.stableKey() }
    private val minimumSizeByReference: Map<String, Long> = buildMap {
        for (copy in saved) for (ref in copy.song.localReferences()) {
            put(ref, maxOf(get(ref) ?: 1L, copy.minimumSize))
        }
    }

    /** In a storage folder validate *this file*, not a sibling copy. In a playlist, find
     * an exact recording's usable copy without replacing the persisted playlist row. */
    fun playableCopy(song: SongItem, thisFileOnly: Boolean, readableSize: (String) -> Long?): SongItem? {
        val direct = resolve(song, song, 1L, readableSize)
        if (direct != null || thisFileOnly) return direct
        return byRecording[song.stableKey()].orEmpty().firstNotNullOfOrNull { candidate ->
            resolve(song, candidate.song, candidate.minimumSize, readableSize)
        }
    }

    private fun resolve(
        row: SongItem, candidate: SongItem, minimumSize: Long, readableSize: (String) -> Long?
    ): SongItem? {
        val ref = candidate.localReferences().firstOrNull {
            val size = readableSize(it)
            size != null && size >= maxOf(minimumSize, minimumSizeByReference[it] ?: 1L)
        } ?: return null
        if (row === candidate && ref == preferredLocalMediaReference(row.localFilePath, row.mediaUri)) return row
        return row.copy(
            mediaUri = ref,
            localFilePath = ref.takeIf { it.startsWith("/") },
            localFileName = candidate.localFileName,
            sourceStableKey = row.sourceStableKey ?: row.stableKey().takeUnless { LocalSongSupport.isLocalSong(row) }
        )
    }
}

internal fun SongItem.localReferences(): List<String> =
    listOfNotNull(preferredLocalMediaReference(localFilePath, mediaUri), localFilePath, mediaUri)
        .distinct().filter(LocalSongSupport::isLocalMediaUri)


// A sidecar filename, positive length or general audio MIME is not enough in a shared folder.
internal inline fun confirmedLibraryDownload(
    hasSavedSource: Boolean, inPrivateDownloadDirectory: () -> Boolean, hasDownloadManifest: () -> Boolean
): Boolean = hasSavedSource || inPrivateDownloadDirectory() || hasDownloadManifest()
