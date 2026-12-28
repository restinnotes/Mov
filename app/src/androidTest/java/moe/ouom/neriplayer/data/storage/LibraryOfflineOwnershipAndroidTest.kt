package moe.ouom.neriplayer.data.storage

import android.content.Context
import android.content.ContextWrapper
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.ManagedDownloadStorage
import moe.ouom.neriplayer.core.download.storage.ROOT_DIR_NAME
import moe.ouom.neriplayer.data.history.PlayHistoryRepository
import moe.ouom.neriplayer.data.library.LibraryAudioReferences
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.system.FavoritesPlaylist
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryOfflineOwnershipAndroidTest {
    @Test fun sameFileIsProtectedAndSeparateDownloadCanBeRemovedWithoutMutatingLibrary() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val managed = File(app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: app.filesDir, ROOT_DIR_NAME)
        assumeTrue(ManagedDownloadStorage.currentSnapshotRootKey(app) == "file:${managed.absolutePath}")
        val unique = "library-test-${UUID.randomUUID()}"
        val original = File(managed, "${unique}-original.flac")
        val separate = File(managed, "${unique}-copy.flac")
        val id = System.nanoTime()
        val remote = SongItem(id, unique, unique, "Netease", 1, 1000, null, channelId = "netease", audioId = id.toString())
        val imported = remote.copy(mediaUri = original.toURI().toString(), localFilePath = original.path, sourceStableKey = remote.stableKey())
        fun download(file: File) = DownloadedSong(id, unique, unique, "Netease", file.path, file.length(), 1, stableKey = remote.stableKey())
        val repo = LocalPlaylistRepository.getInstance(app)
        val history = PlayHistoryRepository.getInstance(app)
        repo.requireInitialized()
        repo.createPlaylist(unique)
        val userPlaylist = repo.playlists.value.single { it.name == unique }.id
        try {
            managed.mkdirs()
            original.writeText("original")
            separate.writeText("saved copy")
            repo.addScannedSongsToLocalFilesPlaylistAndCount(listOf(imported))
            repo.addPreparedSongsToPlaylist(FavoritesPlaylist.SYSTEM_ID, listOf(remote))
            repo.addPreparedSongsToPlaylist(userPlaylist, listOf(remote))
            history.record(remote)
            withTimeout(5000) { history.historyFlow.first { entries -> entries.any { it.id == id } } }
            val result = GlobalDownloadManager.deleteDownloadedSongsWithResult(app, listOf(download(original), download(separate)))
            assertEquals(listOf(original.path), result.failedSongs.map { it.filePath })
            assertEquals(listOf(separate.path), result.deletedSongs.map { it.filePath })
            assertFalse(separate.exists())
            assertEquals("original", original.readText())
            val playlists = repo.playlists.value
            assertTrue(LocalFilesPlaylist.firstOrNull(playlists, app)!!.songs.any { it.localFilePath == original.path })
            assertEquals(1, FavoritesPlaylist.firstOrNull(playlists, app)!!.songs.count { it.stableKey() == remote.stableKey() })
            assertTrue(playlists.single { it.id == userPlaylist }.songs.any { it.stableKey() == remote.stableKey() })
            assertTrue(history.historyFlow.value.any { it.id == id })
        } finally {
            history.removeSongs(listOf(remote))
            repo.removeSongFromPlaylist(FavoritesPlaylist.SYSTEM_ID, remote)
            repo.removeSongFromPlaylist(LocalFilesPlaylist.SYSTEM_ID, imported)
            repo.deletePlaylist(userPlaylist)
            original.delete()
            separate.delete()
        }
    }

    @Test fun realStagingCacheClearDoesNotTraverseDownloadOrImportRoots() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val root = File(app.filesDir, "library-cache-test-${UUID.randomUUID()}")
        val isolated = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        }
        try {
            val staging = File(isolated.cacheDir, "download_staging").apply { mkdirs() }
            val temp = File(staging, "pending.download").apply { writeText("partial") }
            val saved = File(isolated.filesDir, "saved.flac").apply { writeText("saved") }
            val imported = File(root, "owned.mp3").apply { writeText("owned") }
            val refs = LibraryAudioReferences(isolated)
            assertNull(refs.readableSize(temp.path))
            assertEquals(5L, refs.readableSize(saved.path))
            clearExtraStorageCaches(isolated, StorageCacheClearOptions(downloadStaging = true))
            assertFalse(temp.exists())
            assertEquals("saved", saved.readText())
            assertEquals("owned", imported.readText())
        } finally { root.deleteRecursively() }
    }
}
