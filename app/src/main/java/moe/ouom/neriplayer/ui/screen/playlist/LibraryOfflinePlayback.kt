package moe.ouom.neriplayer.ui.screen.playlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.download.DownloadedSong
import moe.ouom.neriplayer.data.library.LibraryAudioReferences
import moe.ouom.neriplayer.data.library.LibraryOfflineCopies
import moe.ouom.neriplayer.data.model.SongItem

/** Run on catalogue/playlist changes or foreground entry, not during scrolling or player ticks. */
@Composable
internal fun rememberOfflinePlaybackCopies(
    rows: List<SongItem>, imports: List<SongItem>, downloads: List<DownloadedSong>, thisFileOnly: Boolean
): Map<SongItem, SongItem>? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var verified by remember(rows, imports, downloads, thisFileOnly) {
        mutableStateOf<Map<SongItem, SongItem>?>(null)
    }
    LaunchedEffect(lifecycle, rows, imports, downloads, thisFileOnly) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                verified = withContext(Dispatchers.IO) {
                    val references = LibraryAudioReferences(context)
                    val index = LibraryOfflineCopies(imports, downloads)
                    val sizes = mutableMapOf<String, Long>()
                    buildMap {
                        for (row in rows) {
                            ensureActive()
                            val copy = index.playableCopy(row, thisFileOnly) { ref ->
                                sizes.getOrPut(ref) { references.readableSize(ref) ?: -1L }
                            }
                            if (copy != null) put(row, copy)
                        }
                    }
                }
                awaitCancellation()
            } finally {
                verified = null
            }
        }
    }
    return verified
}
