package moe.ouom.neriplayer.data.library

import android.content.Context
import android.os.Environment
import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.core.download.ManagedDownloadStorage
import moe.ouom.neriplayer.core.download.remoteSourceIdentityOrNull
import moe.ouom.neriplayer.core.download.storage.ROOT_DIR_NAME
import java.io.File

/** The legacy scanner also finds audio with similarly named cover/lyric sidecars in a
 * user-chosen SAF tree. Those are useful recovery candidates, NOT proof of a Mov save. */
internal class LibraryDownloadEvidence(private val context: Context) {
    private val privateRoot by lazy {
        File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, ROOT_DIR_NAME)
    }
    private val snapshot by lazy { ManagedDownloadStorage.cachedDownloadLibrarySnapshot(context) }

    fun confirmed(song: DownloadedSong): Boolean = confirmedLibraryDownload(
        hasSavedSource = song.remoteSourceIdentityOrNull() != null,
        inPrivateDownloadDirectory = {
            song.filePath.startsWith("/") &&
                ManagedDownloadStorage.isFileReferenceUnderManagedRoot(song.filePath, privateRoot.absolutePath)
        },
        hasDownloadManifest = {
            snapshot?.let { index ->
                index.audioEntriesByLookupKey[song.filePath]?.let { it.name in index.metadataByAudioName } == true
            } == true
        }
    )
}
