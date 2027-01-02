package moe.ouom.neriplayer.core.player.policy.usb

import moe.ouom.neriplayer.core.player.usb.transport.suppressesSystemFallbackPlayback
import moe.ouom.neriplayer.core.player.usb.transport.usbExclusiveErrorCode

internal fun isTransientUsbExclusiveOpenGate(reason: String): Boolean {
    val normalizedReason = reason.trim().lowercase()
    return normalizedReason.startsWith("native_open_deferred:route_jitter") ||
        normalizedReason.startsWith("native_open_deferred:native_close_in_flight") ||
        normalizedReason.startsWith("native_transition_in_flight") ||
        normalizedReason.startsWith("native_refresh_deferred")
}

internal fun shouldBypassCooldownForUsbExclusiveOpenGateRetry(reason: String): Boolean {
    val normalizedReason = reason.trim().lowercase()
    return normalizedReason.contains("native_transition_in_flight")
}

internal fun shouldSuppressSystemFallbackForUsbExclusiveFailure(
    usbExclusivePlaybackEnabled: Boolean,
    reason: String,
    bitPerfect: Boolean = false,
    usbOutputStillActive: Boolean = false
): Boolean {
    if (!usbExclusivePlaybackEnabled) return false
    val normalizedReason = reason.trim().lowercase()
    if (normalizedReason.isEmpty()) return true
    if (normalizedReason == "no_usb_device_connected") {
        // 未插 USB 音频设备时，手动点播应无感走手机外放/蓝牙，绝不拦截
        return false
    }
    val isPhysicalDisconnectOrNoisyRoute =
        normalizedReason == "usb_device_detached" ||
            normalizedReason.contains("libusb_error_no_device") ||
            normalizedReason.contains("deviceonline=false") ||
            normalizedReason.contains("route_noisy") ||
            normalizedReason.contains("no_device")
    if (isPhysicalDisconnectOrNoisyRoute) return true
    if (usbOutputStillActive && !bitPerfect) {
        // 同一 USB 耳机仍在系统输出上且未开比特完美，回退到系统 USB 音频不会变成外放，
        // 也不会触发比特完美 0 dB 音量突变，直接安全降级并轻提示即可
        return false
    }
    if (reason.usbExclusiveErrorCode().suppressesSystemFallbackPlayback) return true
    return normalizedReason.startsWith("native_open_deferred") ||
        normalizedReason.startsWith("native_reopen_cooling_down") ||
        normalizedReason.startsWith("native_open_failed") ||
        normalizedReason.startsWith("no_") ||
        normalizedReason.contains("no usb") ||
        normalizedReason.contains("no device") ||
        normalizedReason.contains("permission") ||
        normalizedReason.contains("securityexception") ||
        normalizedReason.contains("transport") ||
        normalizedReason.contains("transfer") ||
        normalizedReason.contains("submit") ||
        normalizedReason.contains("start") ||
        normalizedReason.contains("resume") ||
        normalizedReason.contains("play") ||
        normalizedReason.contains("pause") ||
        normalizedReason.contains("flush")
}
