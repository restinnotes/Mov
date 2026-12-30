package moe.ouom.neriplayer.core.player.url

import android.content.Context
import android.net.Uri
import moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.PlaybackAudioSource
import moe.ouom.neriplayer.core.player.model.deriveCodecLabel
import moe.ouom.neriplayer.data.local.media.LocalMediaSupport
import moe.ouom.neriplayer.data.local.media.localMediaUri
import moe.ouom.neriplayer.data.model.SongItem
import java.io.File

private const val LOCAL_AUDIO_INFO_CACHE_MAX_SIZE = 64

internal data class LocalAudioInfoFileFingerprint(
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

private data class LocalAudioInfoCacheEntry(
    val audioInfo: PlaybackAudioInfo,
    val fileFingerprint: LocalAudioInfoFileFingerprint?
)

private val localAudioInfoCacheLock = Any()
private val localAudioInfoCache = object : LinkedHashMap<String, LocalAudioInfoCacheEntry>(
    LOCAL_AUDIO_INFO_CACHE_MAX_SIZE,
    0.75f,
    true
) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, LocalAudioInfoCacheEntry>?
    ): Boolean = size > LOCAL_AUDIO_INFO_CACHE_MAX_SIZE
}

internal fun normalizeLocalAudioInfoCacheKey(referenceOrUri: String?): String? {
    val trimmed = referenceOrUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.startsWith("/")) {
        return "file://$trimmed"
    }
    if (trimmed.startsWith("file://", ignoreCase = true)) {
        val rawPath = runCatching { Uri.parse(trimmed)?.path }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: trimmed.substring(7).substringBefore('?').substringBefore('#')
        if (rawPath.isNotBlank()) {
            return "file://$rawPath"
        }
    }
    return trimmed
}

internal fun localFilePathForAudioInfoFingerprint(uriString: String): String? {
    val trimmed = uriString.trim()
    if (trimmed.startsWith("/")) return trimmed
    if (trimmed.startsWith("file://", ignoreCase = true)) {
        val parsedPath = runCatching { Uri.parse(trimmed)?.path }.getOrNull()
            ?.takeIf { it.isNotBlank() }
        return parsedPath ?: trimmed.substring(7).substringBefore('?').substringBefore('#')
            .takeIf { it.isNotBlank() }
    }
    return null
}

internal fun readLocalAudioInfoFileFingerprint(uriString: String): LocalAudioInfoFileFingerprint? {
    val path = localFilePathForAudioInfoFingerprint(uriString) ?: return null
    val file = File(path)
    if (!file.isFile) return null
    return LocalAudioInfoFileFingerprint(
        sizeBytes = file.length(),
        lastModifiedMs = file.lastModified()
    )
}

internal fun peekCachedLocalPlaybackAudioInfo(
    localUri: Uri,
    fingerprintProvider: (String) -> LocalAudioInfoFileFingerprint? = ::readLocalAudioInfoFileFingerprint
): PlaybackAudioInfo? = peekCachedLocalPlaybackAudioInfo(
    referenceOrUri = localUri.toString(),
    fingerprintProvider = fingerprintProvider
)

internal fun peekCachedLocalPlaybackAudioInfo(
    referenceOrUri: String,
    fingerprintProvider: (String) -> LocalAudioInfoFileFingerprint? = ::readLocalAudioInfoFileFingerprint
): PlaybackAudioInfo? {
    val key = normalizeLocalAudioInfoCacheKey(referenceOrUri) ?: return null
    val hasFilePath = localFilePathForAudioInfoFingerprint(key) != null
    val currentFingerprint = if (hasFilePath) fingerprintProvider(key) else null
    return synchronized(localAudioInfoCacheLock) {
        val entry = localAudioInfoCache[key] ?: return@synchronized null
        if (hasFilePath) {
            // 文件被删除、替换或修改后立即失效，避免展示过期的编码/采样率/位深
            if (currentFingerprint == null || entry.fileFingerprint != currentFingerprint) {
                localAudioInfoCache.remove(key)
                return@synchronized null
            }
        }
        entry.audioInfo
    }
}

internal fun putCachedLocalPlaybackAudioInfo(
    referenceOrUri: String,
    audioInfo: PlaybackAudioInfo,
    fingerprintProvider: (String) -> LocalAudioInfoFileFingerprint? = ::readLocalAudioInfoFileFingerprint
) {
    val key = normalizeLocalAudioInfoCacheKey(referenceOrUri) ?: return
    val hasFilePath = localFilePathForAudioInfoFingerprint(key) != null
    val fingerprint = if (hasFilePath) fingerprintProvider(key) else null
    if (hasFilePath && fingerprint == null) {
        return
    }
    synchronized(localAudioInfoCacheLock) {
        localAudioInfoCache[key] = LocalAudioInfoCacheEntry(
            audioInfo = audioInfo,
            fileFingerprint = fingerprint
        )
    }
}

fun invalidateLocalPlaybackAudioInfoCache(referenceOrUri: String?) {
    val key = normalizeLocalAudioInfoCacheKey(referenceOrUri) ?: return
    synchronized(localAudioInfoCacheLock) {
        localAudioInfoCache.remove(key)
    }
}

fun clearLocalPlaybackAudioInfoCache() {
    synchronized(localAudioInfoCacheLock) {
        localAudioInfoCache.clear()
    }
}

internal fun placeholderLocalPlaybackAudioInfo(): PlaybackAudioInfo =
    PlaybackAudioInfo(source = PlaybackAudioSource.LOCAL)

internal fun buildLocalPlaybackAudioInfo(
    song: SongItem,
    context: Context,
    bypassCache: Boolean = false
): PlaybackAudioInfo? {
    val localUri = song.localMediaUri() ?: return null
    return buildLocalPlaybackAudioInfo(localUri, context, bypassCache = bypassCache)
}

internal fun buildLocalPlaybackAudioInfo(
    localUri: Uri,
    context: Context,
    bypassCache: Boolean = false
): PlaybackAudioInfo? {
    val uriString = localUri.toString()
    if (!bypassCache) {
        peekCachedLocalPlaybackAudioInfo(uriString)?.let { return it }
    }
    val resolved = runCatching {
        LocalMediaSupport.inspectQuick(
            context = context,
            uri = localUri,
            includeAudioTrackInfo = true
        )
    }.getOrNull()?.let { details ->
        PlaybackAudioInfo(
            source = PlaybackAudioSource.LOCAL,
            codecLabel = deriveCodecLabel(details.audioMimeType ?: details.mimeType),
            mimeType = details.audioMimeType ?: details.mimeType,
            bitrateKbps = details.bitrateKbps,
            sampleRateHz = details.sampleRateHz,
            bitDepth = details.bitsPerSample,
            channelCount = details.channelCount
        )
    }
    if (resolved != null) {
        putCachedLocalPlaybackAudioInfo(uriString, resolved)
    }
    return resolved
}
