package moe.ouom.neriplayer.core.player.policy.wake

import androidx.media3.common.C

private const val OFFLINE_CACHE_HOST = "offline.cache"
internal const val ADAPTIVE_WIFI_LOCK_RELEASE_MIN_BUFFERED_MS = 30_000L
internal const val ADAPTIVE_WIFI_LOCK_RELEASE_MIN_BUFFERED_PERCENT = 95

internal const val DEFAULT_PLAYBACK_WAKE_MODE = C.WAKE_MODE_NETWORK

fun resolvePlaybackWakeMode(url: String?): Int {
    val normalized = url?.trim().orEmpty()
    if (normalized.isBlank()) return C.WAKE_MODE_NONE

    val lower = normalized.lowercase()
    return when {
        lower.startsWith("http://$OFFLINE_CACHE_HOST/") -> C.WAKE_MODE_LOCAL
        lower.startsWith("https://") || lower.startsWith("http://") -> C.WAKE_MODE_NETWORK
        lower.startsWith("file://") -> C.WAKE_MODE_LOCAL
        lower.startsWith("content://") -> C.WAKE_MODE_LOCAL
        lower.startsWith("android.resource://") -> C.WAKE_MODE_LOCAL
        lower.startsWith("/") -> C.WAKE_MODE_LOCAL
        else -> C.WAKE_MODE_LOCAL
    }
}

/**
 * 低功耗动态唤醒模式：
 * - DSP Offload 休眠中时直接释放唤醒锁（C.WAKE_MODE_NONE），允许 AP 深度休眠；
 * - 在线音频已缓冲充足且当前未拉流（isLoading == false）时，把 WAKE_MODE_NETWORK
 *   降级为 WAKE_MODE_LOCAL，放行 Wi-Fi 射频休眠；重新拉流时立即恢复 WAKE_MODE_NETWORK。
 */
internal fun resolveAdaptivePlaybackWakeMode(
    baseWakeMode: Int,
    isLoading: Boolean,
    bufferedDurationMs: Long,
    bufferedPercentage: Int,
    sleepingForOffload: Boolean,
    classicalLowPowerEnabled: Boolean
): Int {
    if (!classicalLowPowerEnabled) return baseWakeMode
    if (sleepingForOffload) return C.WAKE_MODE_NONE
    if (baseWakeMode != C.WAKE_MODE_NETWORK) return baseWakeMode
    val bufferHealthy = !isLoading && (
        bufferedDurationMs >= ADAPTIVE_WIFI_LOCK_RELEASE_MIN_BUFFERED_MS ||
            bufferedPercentage >= ADAPTIVE_WIFI_LOCK_RELEASE_MIN_BUFFERED_PERCENT
        )
    return if (bufferHealthy) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK
}
