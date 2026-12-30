package moe.ouom.neriplayer.core.player.model

import java.util.Locale

enum class PlaybackAudioSource {
    LOCAL,
    NETEASE,
    BILIBILI,
    YOUTUBE_MUSIC,
    QQ
}

data class PlaybackQualityOption(
    val key: String,
    val label: String
)

data class PlaybackAudioInfo(
    val source: PlaybackAudioSource,
    val isNeteaseLocalFallback: Boolean = false,
    val qualityKey: String? = null,
    val qualityLabel: String? = null,
    val qualityOptions: List<PlaybackQualityOption> = emptyList(),
    val codecLabel: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val channelCount: Int? = null
) {
    val specLabel: String?
        get() = buildPlaybackSpecLabel(
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps
        )

    fun hasResolvedTrackDetails(): Boolean =
        !codecLabel.isNullOrBlank() ||
            !mimeType.isNullOrBlank() ||
            (bitrateKbps != null && bitrateKbps > 0) ||
            (sampleRateHz != null && sampleRateHz > 0) ||
            (bitDepth != null && bitDepth > 0) ||
            (channelCount != null && channelCount > 0)
}

fun buildPlaybackSpecLabel(
    sampleRateHz: Int?,
    bitDepth: Int?,
    bitrateKbps: Int?
): String? {
    val parts = mutableListOf<String>()
    sampleRateHz?.takeIf { it > 0 }?.let { parts += formatPlaybackSampleRate(it) }
    bitDepth?.takeIf { it > 0 }?.let { parts += "$it bit" }
    bitrateKbps?.takeIf { it > 0 }?.let { parts += "$it kbps" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(separator = " | ")
}

fun formatPlaybackSampleRate(sampleRateHz: Int): String {
    if (sampleRateHz <= 0) return "0 Hz"
    if (sampleRateHz < 1000) return "$sampleRateHz Hz"
    val sampleRateKhz = sampleRateHz / 1000.0
    return if (sampleRateHz % 1000 == 0) {
        String.format(Locale.US, "%.0f kHz", sampleRateKhz)
    } else {
        String.format(Locale.US, "%.1f kHz", sampleRateKhz)
    }
}

fun deriveCodecLabel(mimeType: String?): String? {
    val normalizedMimeType = mimeType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase(Locale.US)
        ?.takeIf { it.isNotBlank() }
        ?: return null

    return when (normalizedMimeType) {
        "audio/flac" -> "FLAC"
        "audio/eac3",
        "audio/e-ac-3" -> "E-AC-3"
        "audio/mp4",
        "audio/m4a",
        "audio/aac" -> "AAC"
        "audio/mpeg",
        "audio/mp3" -> "MP3"
        "audio/webm" -> "OPUS"
        "application/vnd.apple.mpegurl",
        "application/x-mpegurl",
        "audio/mpegurl" -> "HLS"
        else -> normalizedMimeType.substringAfter('/', missingDelimiterValue = normalizedMimeType)
            .ifBlank { normalizedMimeType }
            .uppercase(Locale.US)
    }
}

fun estimateBitrateKbps(
    contentLength: Long?,
    durationMs: Long?
): Int? {
    if (contentLength == null || contentLength <= 0L) return null
    if (durationMs == null || durationMs <= 0L) return null
    return ((contentLength * 8L) / durationMs)
        .toInt()
        .takeIf { it > 0 }
}

fun mergeLocalPlaybackAudioInfoWithRemoteQuality(
    localAudioInfo: PlaybackAudioInfo?,
    previousAudioInfo: PlaybackAudioInfo?
): PlaybackAudioInfo? {
    val resolvedLocalAudioInfo = localAudioInfo ?: return null
    if (resolvedLocalAudioInfo.source != PlaybackAudioSource.LOCAL) {
        return resolvedLocalAudioInfo
    }

    val remoteQualityInfo = previousAudioInfo
        ?.takeIf { it.source != PlaybackAudioSource.LOCAL }
        ?.takeIf { !it.qualityLabel.isNullOrBlank() || !it.qualityKey.isNullOrBlank() }
        ?: return resolvedLocalAudioInfo

    // 本地缓存命中时，保留远端原先展示的音质标签，避免 UI 在 metadata 回填后跳变
    return resolvedLocalAudioInfo.copy(
        qualityKey = remoteQualityInfo.qualityKey,
        qualityLabel = remoteQualityInfo.qualityLabel,
        qualityOptions = emptyList()
    )
}

/**
 * 将异步探测完成的本地音轨详情合并到当前已挂载的 [currentAudioInfo] 中：
 * - 保留已有远端/合并后的音质标签与回退标记；
 * - 保证不丢失已解析字段（非空优先）。
 */
fun mergeHydratedLocalPlaybackAudioInfo(
    currentAudioInfo: PlaybackAudioInfo?,
    hydratedLocalAudioInfo: PlaybackAudioInfo
): PlaybackAudioInfo {
    if (currentAudioInfo == null) {
        return hydratedLocalAudioInfo
    }
    if (currentAudioInfo.source != PlaybackAudioSource.LOCAL) {
        return mergeLocalPlaybackAudioInfoWithRemoteQuality(
            localAudioInfo = hydratedLocalAudioInfo,
            previousAudioInfo = currentAudioInfo
        ) ?: hydratedLocalAudioInfo
    }
    return hydratedLocalAudioInfo.copy(
        isNeteaseLocalFallback = hydratedLocalAudioInfo.isNeteaseLocalFallback ||
            currentAudioInfo.isNeteaseLocalFallback,
        qualityKey = hydratedLocalAudioInfo.qualityKey ?: currentAudioInfo.qualityKey,
        qualityLabel = hydratedLocalAudioInfo.qualityLabel ?: currentAudioInfo.qualityLabel,
        qualityOptions = hydratedLocalAudioInfo.qualityOptions.ifEmpty { currentAudioInfo.qualityOptions },
        codecLabel = hydratedLocalAudioInfo.codecLabel ?: currentAudioInfo.codecLabel,
        mimeType = hydratedLocalAudioInfo.mimeType ?: currentAudioInfo.mimeType,
        bitrateKbps = hydratedLocalAudioInfo.bitrateKbps ?: currentAudioInfo.bitrateKbps,
        sampleRateHz = hydratedLocalAudioInfo.sampleRateHz ?: currentAudioInfo.sampleRateHz,
        bitDepth = hydratedLocalAudioInfo.bitDepth ?: currentAudioInfo.bitDepth,
        channelCount = hydratedLocalAudioInfo.channelCount ?: currentAudioInfo.channelCount
    )
}

/**
 * 防止新提交的占位 [selectedAudioInfo] 覆盖已经补全的本地音轨详情。
 */
fun mergeSelectedPlaybackAudioInfo(
    selectedAudioInfo: PlaybackAudioInfo?,
    existingAudioInfo: PlaybackAudioInfo?
): PlaybackAudioInfo? {
    if (selectedAudioInfo == null) return existingAudioInfo
    if (
        selectedAudioInfo.source == PlaybackAudioSource.LOCAL &&
        !selectedAudioInfo.hasResolvedTrackDetails() &&
        existingAudioInfo?.source == PlaybackAudioSource.LOCAL &&
        existingAudioInfo.hasResolvedTrackDetails()
    ) {
        return mergeHydratedLocalPlaybackAudioInfo(
            currentAudioInfo = selectedAudioInfo,
            hydratedLocalAudioInfo = existingAudioInfo
        )
    }
    return selectedAudioInfo
}

fun inferYouTubeQualityKeyFromBitrate(bitrateKbps: Int?): String {
    val safeBitrate = bitrateKbps ?: return "low"
    return when {
        safeBitrate >= 160 -> "very_high"
        safeBitrate >= 128 -> "high"
        safeBitrate >= 96 -> "medium"
        else -> "low"
    }
}

data class PreferredQualityKeys(
    val netease: String = "exhigh",
    val youtube: String = "high",
    val bili: String = "high"
)

fun PreferredQualityKeys.forSource(source: PlaybackAudioSource): String? {
    return when (source) {
        PlaybackAudioSource.NETEASE -> netease
        PlaybackAudioSource.YOUTUBE_MUSIC -> youtube
        PlaybackAudioSource.BILIBILI -> bili
        PlaybackAudioSource.QQ, PlaybackAudioSource.LOCAL -> null
    }
}
