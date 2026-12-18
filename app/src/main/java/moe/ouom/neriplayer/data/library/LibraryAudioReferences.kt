package moe.ouom.neriplayer.data.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.system.Os
import androidx.core.net.toUri
import moe.ouom.neriplayer.core.download.storage.DOWNLOAD_STAGING_DIR_NAME
import moe.ouom.neriplayer.core.download.storage.DOWNLOAD_STAGING_FILE_SUFFIX
import moe.ouom.neriplayer.core.download.storage.PENDING_AUDIO_WRITE_MARKER
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import java.io.File
import java.io.FileInputStream

/** Call on IO, not from Compose layout or the player thread. A catalogue row, an
 * exists() response or a persisted URI grant alone isn't evidence of readable audio. */
internal class LibraryAudioReferences(private val context: Context) {
    private val temporaryRoots = (listOf(context.cacheDir, File(context.filesDir, DOWNLOAD_STAGING_DIR_NAME)) +
        context.externalCacheDirs.filterNotNull()).map { it.canonicalFile }

    /** Never compare a title, source ID or basename for deletion. A distinct imported copy
     * of the same recording must survive without preventing removal of the managed copy. */
    fun physicalKeys(reference: String): Set<String> = buildSet {
        add(reference)
        val uri = if (reference.startsWith("/")) Uri.fromFile(File(reference)) else reference.toUri()
        val file = when (uri.scheme) {
            "file" -> uri.path?.let(::File)
            "content" -> {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    add("document:${uri.authority}:${DocumentsContract.getDocumentId(uri)}")
                }
                // SAF and MediaStore may expose the same audio under different URIs.
                runCatching { LocalMediaSupport.resolveLocalFile(context, uri) }.getOrNull()
            }
            else -> null
        }
        file?.let { add(it.canonicalPath) }
    }

    fun readableSize(reference: String): Long? = try {
        val uri = if (reference.startsWith("/")) Uri.fromFile(File(reference)) else reference.toUri()
        if (uri.lastPathSegment.orEmpty().let {
                it.contains(PENDING_AUDIO_WRITE_MARKER) || it.endsWith(DOWNLOAD_STAGING_FILE_SUFFIX)
            }
        ) null else when (uri.scheme) {
            "file" -> uri.path?.let { path ->
                val file = File(path).canonicalFile
                if (!file.isFile || temporaryRoots.any { file.startsWith(it) }) null
                else FileInputStream(file).use { it.channel.size() }
            }
            "content", "android.resource" -> context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                // A pipe/stream (including a cloud-only document) is not proof of a local copy.
                val descriptor = fd.parcelFileDescriptor
                val size = descriptor.statSize
                val target = runCatching { Os.readlink("/proc/self/fd/${descriptor.fd}") }.getOrNull()
                val temporary = target?.takeIf { it.startsWith("/") }?.let {
                    val file = File(it).canonicalFile
                    it.endsWith(" (deleted)") || temporaryRoots.any { root -> file.startsWith(root) }
                } == true
                if (size <= 0L || temporary) null else {
                    val available = (size - fd.startOffset).coerceAtLeast(0L)
                    fd.declaredLength.takeIf { it >= 0L }?.coerceAtMost(available) ?: available
                }
            }
            else -> null
        }
    } catch (_: Exception) { null }
}
