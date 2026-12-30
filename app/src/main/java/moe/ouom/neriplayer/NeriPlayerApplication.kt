package moe.ouom.neriplayer

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer/NeriPlayerApplication
 * Created: 2025/8/19
 */

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.webkit.WebView
import coil.Coil
import kotlinx.coroutines.flow.collect
import moe.ouom.neriplayer.activity.UsbDeviceAttachHandling
import moe.ouom.neriplayer.core.classical.MovPerfDiagnostics
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.ManagedDownloadStorage
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.startup.LegacyJsonCleanupScheduler
import moe.ouom.neriplayer.core.startup.app.AppImageLoaderInitializer
import moe.ouom.neriplayer.core.startup.app.AppProcessClassifier
import moe.ouom.neriplayer.core.startup.app.AppStartupPlanner
import moe.ouom.neriplayer.core.startup.app.WebViewDataDirectorySuffix
import moe.ouom.neriplayer.core.startup.app.YouTubeMusicUiGatewayInitializer
import moe.ouom.neriplayer.data.auth.youtube.YouTubeAuthRotationWorker
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.util.crash.AnrWatchdog
import moe.ouom.neriplayer.core.crash.ExceptionHandler
import moe.ouom.neriplayer.util.platform.LanguageManager
import moe.ouom.neriplayer.util.crash.NativeCrashHandler
import moe.ouom.neriplayer.core.startup.safemode.SafeModeManager
import moe.ouom.neriplayer.ui.feedback.AppFeedback

class NeriPlayerApplication : Application() {
    @Volatile
    private var normalComponentsInitialized = false

    override fun onCreate() {
        super.onCreate()
        MovPerfDiagnostics.onAppCreateStart()
        AppFeedback.initialize(this)
        // 冷启动首个播放点击可能早于 Compose 的 SideEffect, 先把 Application 绑给播放器
        PlayerManager.bindApplication(this)
        val runningInMainProcess = AppProcessClassifier.isMainProcess(
            currentProcessName = getProcessName(),
            configuredMainProcessName = applicationInfo.processName,
            packageName = packageName
        )
        configureWebViewDataDirectoryIfNeeded(runningInMainProcess)

        // 初始化语言设置
        LanguageManager.init(this)
        val startupPlan = AppStartupPlanner.plan(
            runningInMainProcess = runningInMainProcess,
            safeModeRequested = runningInMainProcess && SafeModeManager.shouldEnterSafeMode(this)
        )
        if (startupPlan.shouldCapturePreviousAnr) {
            AnrWatchdog.capturePreviousAnrIfNeeded(this)
        }
        ExceptionHandler.init(
            this,
            installNativeCrashHandler = startupPlan.shouldInstallNativeCrashHandler
        )

        if (!startupPlan.shouldInitializeNormalComponents) {
            return
        }
        initializeNormalComponents()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        LanguageManager.applyLanguage(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!normalComponentsInitialized) return
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                MovPerfDiagnostics.onTrimMemory(level = level, clearedImageAndColorCaches = true)
                releaseTransientMemory(clearImageAndColorCaches = true)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                // 普通按 Home / 切微信回消息属于 UI_HIDDEN，不清空图片内存缓存和极轻量的封面取色缓存，
                // 避免短暂切回时封面闪烁重解码、动态主题色重算
                MovPerfDiagnostics.onTrimMemory(level = level, clearedImageAndColorCaches = false)
                releaseTransientMemory(clearImageAndColorCaches = false)
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!normalComponentsInitialized) return
        MovPerfDiagnostics.onTrimMemory(
            level = ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
            clearedImageAndColorCaches = true
        )
        releaseTransientMemory(clearImageAndColorCaches = true)
    }

    private fun releaseTransientMemory(clearImageAndColorCaches: Boolean) {
        if (clearImageAndColorCaches) {
            runCatching { Coil.imageLoader(this).memoryCache?.clear() }
            runCatching { moe.ouom.neriplayer.util.media.CoverArtColorCache.clear() }
        }
        runCatching { moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog.trimMemory() }
        runCatching { SQLiteDatabase.releaseMemory() }
    }

    private fun configureWebViewDataDirectoryIfNeeded(runningInMainProcess: Boolean) {
        if (runningInMainProcess) {
            return
        }
        WebView.setDataDirectorySuffix(
            WebViewDataDirectorySuffix.forProcess(getProcessName())
        )
    }

    internal fun initializeNormalComponents() {
        if (normalComponentsInitialized) return
        synchronized(this) {
            if (normalComponentsInitialized) {
                return@synchronized
            }

            NativeCrashHandler.init(this)
            AppContainer.initialize(this)
            ManagedDownloadStorage.initialize(this)
            AppImageLoaderInitializer.initialize(this)

            // 非首屏必需的仓库预热、旧缓存导入、统计加载与下载扫描延后至首帧绘制后串行执行，
            // 避免在冷启动最关键的 200ms 内并发抢占 SQLite 锁、磁盘 I/O 与 CPU。
            AppContainer.launchAfterFirstFrame {
                GlobalDownloadManager.initialize(this@NeriPlayerApplication)
                FavoritePlaylistRepository.getInstance(this@NeriPlayerApplication)
                AppContainer.playHistoryRepo
                AppContainer.playlistUsageRepo
                AppContainer.localPlaylistPlaybackStatsRepo
                AppContainer.playbackStatsRepo
                AppContainer.trafficStatsRepo

                val legacyImportPrefs = getSharedPreferences(
                    "legacy_cache_import_state",
                    MODE_PRIVATE
                )
                if (!legacyImportPrefs.getBoolean("imported_v1", false)) {
                    val allImported = runCatching {
                        AppContainer.neteasePlaylistCacheRepo.importLegacyCaches()
                        AppContainer.biliFavoriteFolderCacheRepo.importLegacyCaches()
                        AppContainer.biliArchiveCacheRepo.importLegacyCaches()
                        AppContainer.youtubeMusicPlaylistCacheRepo.importLegacyCaches()
                        true
                    }.getOrDefault(false)
                    if (allImported) {
                        legacyImportPrefs.edit().putBoolean("imported_v1", true).apply()
                    }
                }

                runCatching {
                    moe.ouom.neriplayer.core.classical.ClassicalHomeDefaults.applyIfNeeded(
                        this@NeriPlayerApplication,
                        AppContainer.settingsRepo
                    )
                }

                LegacyJsonCleanupScheduler.schedule(this@NeriPlayerApplication, "app-init")
            }

            AppContainer.launchAfterFirstFrame {
                AppContainer.settingsRepo.biliTranslateEnabledFlow.collect { enabled ->
                    moe.ouom.neriplayer.core.api.bili.BiliLocale.autoTranslateEnabled = enabled
                }
            }

            AppContainer.launchAfterFirstFrame {
                AppContainer.settingsRepo.usbDeviceAttachHandlingEnabledFlow.collect { enabled ->
                    UsbDeviceAttachHandling.applyComponentState(
                        this@NeriPlayerApplication,
                        enabled
                    )
                }
            }

            if (!moe.ouom.neriplayer.core.classical.ClassicalLowPower.youTubePrewarmDisabled) {
                YouTubeMusicUiGatewayInitializer.initialize()
                // 长期不开 App 时没有任何前台流程会去续期, 靠这个周期任务把会话保活
                YouTubeAuthRotationWorker.schedulePeriodicRotation(this)
            }

            normalComponentsInitialized = true
        }
    }
}
