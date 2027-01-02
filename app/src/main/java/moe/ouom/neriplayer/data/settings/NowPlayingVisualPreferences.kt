package moe.ouom.neriplayer.data.settings

/**
 * 正在播放页背景视觉与功耗档位。
 *
 * - [SOLID_ACCENT]：低功耗（默认），静态封面强调色暗底，0 常驻 GPU 开销。
 * - [COVER_BLUR]：低功耗，静态高斯模糊封面背景（Android 12+）。
 * - [HYPER_BALANCED]：中功耗，4 色团柔和流光渐变，限帧 24fps，不触碰音频管线。
 * - [HYPER_FULL]：高功耗，60fps 流畅流光渲染（Android 13+ 走 AGSL RuntimeShader）。
 */
enum class NowPlayingBackgroundMode(val storageValue: String) {
    SOLID_ACCENT("solid_accent"),
    COVER_BLUR("cover_blur"),
    HYPER_BALANCED("hyper_balanced"),
    HYPER_FULL("hyper_full");

    val isHyper: Boolean
        get() = this == HYPER_BALANCED || this == HYPER_FULL

    val isCoverBlur: Boolean
        get() = this == COVER_BLUR

    /** 目标渲染帧间隔（纳秒）。非流光模式返回 0 表示静态。 */
    val targetFrameIntervalNs: Long
        get() = when (this) {
            HYPER_BALANCED -> 41_666_667L // ~24fps，柔和流光肉眼流畅且大幅降低 GPU 负载
            HYPER_FULL -> 16_666_667L // ~60fps 上限，避免高刷屏无谓耗电
            SOLID_ACCENT, COVER_BLUR -> 0L
        }

    companion object {
        fun fromStorage(
            raw: String?,
            legacyCoverBlurEnabled: Boolean = false
        ): NowPlayingBackgroundMode {
            val normalized = raw?.trim()?.lowercase()
            if (!normalized.isNullOrEmpty()) {
                entries.firstOrNull { it.storageValue == normalized }?.let { return it }
            }
            return if (legacyCoverBlurEnabled) COVER_BLUR else SOLID_ACCENT
        }
    }
}
