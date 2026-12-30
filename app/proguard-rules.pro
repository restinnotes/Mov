# 运行时注解和泛型签名要保留，不然 Gson 和内联 serializer 很容易踩坑
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# JavaScript invokes these methods by their source name, without a bytecode call site
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# 只保留 Parcelable 约定需要的 CREATOR
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# Gson 的泛型 token 和入口类保留，仅对真正经由 Gson 反射序列化的 DTO 保留字段与构造器
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keep class com.google.gson.Gson { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class moe.ouom.neriplayer.data.sync.model.SyncPlaybackCounterShard {
    <fields>;
    <init>(...);
}
-keep class moe.ouom.neriplayer.data.playlist.usage.UsageEntry,
    moe.ouom.neriplayer.data.playlist.usage.LocalPlaylistPlayBucket,
    moe.ouom.neriplayer.data.playlist.usage.LocalPlaylistPlaybackStat,
    moe.ouom.neriplayer.data.playlist.usage.LocalPlaylistPlaybackSyncSnapshot {
    <fields>;
    <init>(...);
}
-keepclassmembers,allowoptimization class moe.ouom.neriplayer.data.model.** {
    <fields>;
    <init>(...);
}
-keepclassmembers,allowoptimization class moe.ouom.neriplayer.data.sync.model.** {
    <fields>;
    <init>(...);
}
-keepclassmembers,allowoptimization class moe.ouom.neriplayer.data.local.playlist.model.** {
    <fields>;
    <init>(...);
}
-keepclassmembers,allowoptimization class moe.ouom.neriplayer.data.local.playlist.LocalPlaylistSyncMutation,
    moe.ouom.neriplayer.data.local.playlist.LocalPlaylistSyncMutationOutbox,
    moe.ouom.neriplayer.core.player.model.PersistedSongItem,
    moe.ouom.neriplayer.core.player.model.PersistedState,
    moe.ouom.neriplayer.core.player.model.PersistedPlaybackState,
    moe.ouom.neriplayer.core.api.search.MusicPlatform,
    moe.ouom.neriplayer.core.api.youtube.YouTubeMusicCreatorSummary,
    moe.ouom.neriplayer.data.backup.BackupManager$BackupData,
    moe.ouom.neriplayer.data.history.PlayedEntry,
    moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylist,
    moe.ouom.neriplayer.data.playlist.usage.UsageEntry,
    moe.ouom.neriplayer.data.playlist.usage.LocalPlaylistPlaybackStat,
    moe.ouom.neriplayer.data.stats.TrackStat,
    moe.ouom.neriplayer.data.stats.PlaybackStatBucket,
    moe.ouom.neriplayer.data.stats.PlaybackClockHour,
    moe.ouom.neriplayer.data.stats.PlaybackStatsMetadata,
    moe.ouom.neriplayer.data.stats.PlaybackStatsCounterState,
    moe.ouom.neriplayer.data.traffic.TrafficStatsBucket,
    moe.ouom.neriplayer.data.platform.bili.CachedBiliArchiveVideo,
    moe.ouom.neriplayer.data.platform.bili.BiliArchiveContentCache,
    moe.ouom.neriplayer.data.platform.bili.CachedBiliFavoriteVideo,
    moe.ouom.neriplayer.data.platform.bili.BiliFavoriteFolderContentCache,
    moe.ouom.neriplayer.data.platform.netease.CachedNeteasePlaylistHeader,
    moe.ouom.neriplayer.data.platform.netease.CachedNeteaseArtist,
    moe.ouom.neriplayer.data.platform.netease.CachedNeteasePlaylistTrack,
    moe.ouom.neriplayer.data.platform.netease.CachedNeteasePlaylistDetail,
    moe.ouom.neriplayer.data.platform.youtube.CachedYouTubeMusicPlaylistTrack,
    moe.ouom.neriplayer.data.platform.youtube.CachedYouTubeMusicPlaylistDetail,
    moe.ouom.neriplayer.data.sync.github.GitHubApiClient$GitHubRepoResponse,
    moe.ouom.neriplayer.data.sync.github.GitHubReleaseSyncManifest,
    moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary,
    moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary,
    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist,
    moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind,
    moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist {
    <fields>;
    <init>(...);
}

# kotlinx.serialization 主要靠生成代码，补一个 Companion serializer 兜底更稳
-keepclassmembers class **$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class **$$serializer {
    static <fields>;
}

# WorkManager 会把 worker 类名落库，类名不能被改
-keepnames class * extends androidx.work.ListenableWorker
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# 当前 JNI 还是静态绑定，桥接类名和 native 方法名都得稳定
-keepclasseswithmembernames,includedescriptorclasses class moe.ouom.neriplayer.** {
    native <methods>;
}

# FFmpeg decoder 会从 native 回调打到这个私有扩容路径
-keep,allowoptimization,allowobfuscation class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    private java.nio.ByteBuffer growOutputBuffer(
        androidx.media3.decoder.SimpleDecoderOutputBuffer, int
    );
}

# 这些库有自己的 consumer rules，这里只压掉可选依赖告警
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn coil.util.CoilUtils
-dontwarn androidx.media3.**
-dontwarn com.google.api.client.http.**
-dontwarn org.joda.time.**
-dontwarn com.google.re2j.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.**

# NewPipe extractor 用 Mozilla Rhino 求值 YouTube player.js。Rhino 通过固定类名反射
# 加载 VMBridge 实现(org.mozilla.javascript.jdk18.VMBridge_jdk18 等),R8 一旦删除或改名
# 这些类,运行时按原始类名反射失败 -> NoClassDefFoundError + "Failed to create VMBridge instance",
# 导致签名/n 解密整条通道崩溃(issue #172/#257 的 YouTube 无法播放根因)。保留类名与成员
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-dontwarn org.mozilla.classfile.**

-dontwarn android.os.ServiceManager

# 给 R8 更多操作空间，让真正的 shrink 生效
-allowaccessmodification
-repackageclasses ''
