package moe.ouom.neriplayer.core.classical

import moe.ouom.neriplayer.BuildConfig

/**
 * Classical low-power fork 的集中 gate。
 *
 * 设计约束（方便以后 rebase upstream）:
 * - 所有 Classical 行为分支都经过这里，不要在业务代码里散落魔法常量；
 * - 默认实现直接读 BuildConfig.CLASSICAL_LOW_POWER（classical flavor 为 true）；
 * - 测试可通过 [overrideForTests] 覆盖，不碰 BuildConfig。
 */
object ClassicalLowPower {
    @Volatile
    private var testOverride: Boolean? = null

    /** Mov. 独立发行构建在 Release 下编译期常量折叠为 true，让 R8 自动裁剪死分支；Debug 单测支持覆写。 */
    val enabled: Boolean
        get() = if (BuildConfig.DEBUG) (testOverride ?: BuildConfig.CLASSICAL_LOW_POWER) else true

    /** Classical 不把作品署名、视频 UP 主和演奏者混作本地歌手目录。 */
    val localArtistDirectoryEnabled: Boolean
        get() = !enabled

    /** 歌词子系统总开关：Classical 下彻底不运行（不断网、不解析、不 tick）。 */
    val lyricsDisabled: Boolean
        get() = enabled

    /** Lyricon/SuperLyric 独立 200ms feed：Classical 下不启动。 */
    val lyriconDisabled: Boolean
        get() = enabled

    /** 悬浮/状态栏/蓝牙/灵动岛歌词：Classical 下不提供内容。 */
    val externalLyricsDisabled: Boolean
        get() = enabled

    /** 动态背景/Hyper shader：Classical 下不 compose。 */
    val dynamicBackgroundDisabled: Boolean
        get() = enabled

    /** AudioReactive PCM 分流（level/beat）：Classical 下不启用（熄屏零计算）。 */
    val audioReactiveDisabled: Boolean
        get() = enabled

    /** YouTube Music 后台预热/bootstrap：Classical 下默认禁用。 */
    val youTubePrewarmDisabled: Boolean
        get() = enabled

    /** 播放/切歌淡入淡出：古典音乐不能接受吞掉弱起（pp）开头或破坏乐章衔接，Classical 下彻底禁用。 */
    val playbackFadeDisabled: Boolean
        get() = enabled

    /** 首页流行推荐流（网易云热力与榜单/私人雷达/推荐歌单及 YTM 首页流）：Classical 下隐藏入口并跳过启动拉取。 */
    val homePopFeedsDisabled: Boolean
        get() = enabled

    /** 进度条音质/解码格式/音源规格展示：Classical 播放页采用极简进度条，隐藏对应开关并关闭展示。 */
    val progressAudioInfoDisabled: Boolean
        get() = enabled

    /** 国际化（首页/探索页切 YouTube Music 推荐流）：Classical 首页与探索页均不采用 YTM 推荐流，隐藏入口。 */
    val internationalizationDisabled: Boolean
        get() = enabled

    /** 上游旧版播放页外观/主控排版开关：Classical 竖屏使用自研 BBPlayerPlaybackContent，隐藏未接入的死开关。 */
    val legacyNowPlayingChromeDisabled: Boolean
        get() = enabled

    /** Classical 默认 2GB 流式缓存（仅用于新安装默认值，不改已有用户设置）。 */
    const val DEFAULT_CLASSICAL_CACHE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Upstream 默认 1GB；official flavor 沿用。 */
    const val DEFAULT_UPSTREAM_CACHE_BYTES = 1024L * 1024L * 1024L

    /** 新安装默认值：classical→2GB，official→1GB。已存用户设置不受影响。 */
    fun effectiveDefaultCacheBytes(): Long =
        if (enabled) DEFAULT_CLASSICAL_CACHE_BYTES else DEFAULT_UPSTREAM_CACHE_BYTES

    internal fun overrideForTests(enabled: Boolean?) {
        testOverride = enabled
    }
}
