package moe.ouom.neriplayer.core.player.download

import moe.ouom.neriplayer.util.network.hostMatchesAnyDomain
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

private val BILI_DOWNLOAD_CDN_DOMAINS = listOf("bilivideo.com", "bilivideo.cn", "mountaintoys.cn")
private const val BILI_DOWNLOAD_INITIAL_RANGE = "bytes=0-"
private val BILI_CONTENT_RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

// Some Bilibili CDN locations reject a whole-file GET but accept an open-ended range.
// This is for downloads only; the player uses its own bounded ranges for long recordings.
internal fun Request.withBiliDownloadInitialRange(): Request {
    if (!hostMatchesAnyDomain(url.host, BILI_DOWNLOAD_CDN_DOMAINS) || header("Range") != null) {
        return this
    }
    return newBuilder().header("Range", BILI_DOWNLOAD_INITIAL_RANGE).build()
}

/**
 * A 206 for our open-ended request must cover the entire remaining file. Returning the total
 * makes the existing on-disk byte count reject an incomplete body, even without Content-Length.
 * A 200 is allowed: the existing downloader treats it as a fresh, whole-file response.
 */
internal fun Request.biliDownloadRangeTotalOrNull(response: Response, expectedStart: Long): Long? {
    if (
        response.code != 206 ||
        header("Range") != BILI_DOWNLOAD_INITIAL_RANGE ||
        !hostMatchesAnyDomain(url.host, BILI_DOWNLOAD_CDN_DOMAINS)
    ) {
        return null
    }

    val contentRange = response.headers.values("Content-Range").singleOrNull()
    val match = contentRange?.let { BILI_CONTENT_RANGE.matchEntire(it.trim()) }
    val start = match?.groupValues?.get(1)?.toLongOrNull()
    val end = match?.groupValues?.get(2)?.toLongOrNull()
    val total = match?.groupValues?.get(3)?.toLongOrNull()
    if (start != expectedStart || total == null || total <= expectedStart || end != total - 1L) {
        throw IOException("Bilibili download returned an invalid or incomplete Content-Range")
    }
    val contentLength = response.body.contentLength()
    if (contentLength >= 0L && contentLength != total - expectedStart) {
        throw IOException("Bilibili download Content-Length does not match Content-Range")
    }
    return total
}
