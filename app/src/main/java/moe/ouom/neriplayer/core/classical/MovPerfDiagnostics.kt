package moe.ouom.neriplayer.core.classical

import android.os.SystemClock
import android.util.Log

/**
 * 零轮询、纯事件驱动、默认关闭的 Android 端性能与稳定性诊断埋点（Logcat 标签 `MovPerf`）。
 *
 * 设计约束：
 * - 绝对不启动任何后台协程、定时器或周期轮询；
 * - 默认完全关闭（Android 系统默认 tag 级别为 INFO，`Log.isLoggable("MovPerf", Log.DEBUG)` 返回 false），
 *   开启前几乎零 CPU / 零字符串分配 / 零唤醒开销；
 * - Release 包无需重编或 Root，执行 `adb shell setprop log.tag.MovPerf DEBUG` 即可实时开启，
 *   执行 `adb shell setprop log.tag.MovPerf INFO` 立即关闭。
 */
object MovPerfDiagnostics {
    internal const val TAG = "MovPerf"

    @Volatile
    private var testEnabledOverride: Boolean? = null

    @Volatile
    private var testClockMsProvider: (() -> Long)? = null

    @Volatile
    private var testSink: ((String) -> Unit)? = null

    private val lock = Any()

    // 1. 启动链路
    private var appCreateElapsedMs: Long = -1L
    private var firstFrameReported: Boolean = false

    // 2. 播放 TTFA 分段与稳定性（rebuffer / error / pause drift）
    private data class PlaybackAttempt(
        val token: Long,
        val source: String,
        val intentMs: Long,
        var urlResolvedMs: Long = -1L,
        var resolutionPath: String = "unknown",
        var mainMountEnteredMs: Long = -1L,
        var preparedMs: Long = -1L,
        var firstReadyMs: Long = -1L,
        var firstPlayingMs: Long = -1L,
        var firstPlayingReported: Boolean = false,
        var firstAudioAdvanceReported: Boolean = false,
        var rebufferStartedMs: Long = -1L,
        var rebufferCount: Int = 0,
        var rebufferTotalMs: Long = 0L,
    )

    private var activeAttempt: PlaybackAttempt? = null
    private var totalRebufferCount: Int = 0
    private var totalRebufferDurationMs: Long = 0L
    private var totalPlaybackErrorCount: Int = 0

    // 3. 预取真实命中率（区分已结算命中率与总体命中率，并显式暴露 pending 与 wastedBytes）
    private val prefetchedMediaBytesByKey = LinkedHashMap<String, Long>(16, 0.75f, true)
    private var prefetchCompletedCount: Int = 0
    private var prefetchConsumedCount: Int = 0
    private var prefetchWastedCount: Int = 0
    private var prefetchTotalBytes: Long = 0L
    private var prefetchConsumedBytes: Long = 0L
    private var prefetchWastedBytes: Long = 0L

    // 4. 分区缓存 & 封面取色缓存命中统计
    private var partitionCacheHits: Int = 0
    private var partitionCacheMisses: Int = 0
    private var coverColorHits: Int = 0
    private var coverColorMisses: Int = 0

    // 5. 内存裁剪计数
    private var trimMemoryEventCount: Int = 0
    private var trimMemoryImageClearCount: Int = 0

    fun isEnabled(): Boolean {
        testEnabledOverride?.let { return it }
        return runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false)
    }

    /** 仅在开启诊断时抓取时间戳，关闭状态下零开销返回 -1L。 */
    fun captureElapsedMsIfEnabled(): Long = if (isEnabled()) nowElapsedMs() else -1L

    private fun nowElapsedMs(): Long {
        testClockMsProvider?.let { return it() }
        return runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    }

    private fun emit(event: String, fields: String) {
        val line = if (fields.isEmpty()) "event=$event" else "event=$event $fields"
        val customSink = testSink
        if (customSink != null) {
            customSink(line)
        } else {
            runCatching { Log.d(TAG, line) }
        }
    }

    fun onAppCreateStart() {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        synchronized(lock) {
            appCreateElapsedMs = now
            firstFrameReported = false
        }
        emit("app_create_start", "elapsedMs=$now")
    }

    fun onFirstFrameRendered() {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val deltaMs = synchronized(lock) {
            if (firstFrameReported) return
            firstFrameReported = true
            if (appCreateElapsedMs >= 0L) (now - appCreateElapsedMs).coerceAtLeast(0L) else -1L
        }
        emit("first_frame_rendered", "appCreateToFirstFrameMs=$deltaMs")
    }

    fun onPlaybackIntent(
        requestToken: Long,
        source: String,
        resumePositionMs: Long,
        commandSource: String,
        intentElapsedMs: Long = -1L
    ) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val effectiveIntentMs = if (intentElapsedMs >= 0L) intentElapsedMs else now
        val preIntentWorkMs = (now - effectiveIntentMs).coerceAtLeast(0L)
        synchronized(lock) {
            activeAttempt = PlaybackAttempt(
                token = requestToken,
                source = sanitizeToken(source),
                intentMs = effectiveIntentMs
            )
        }
        emit(
            "ttfa_intent",
            "token=$requestToken source=${sanitizeToken(source)} " +
                "resumePosMs=${resumePositionMs.coerceAtLeast(0L)} cmd=${sanitizeToken(commandSource)} " +
                "preIntentMs=$preIntentWorkMs"
        )
    }

    fun onUrlResolved(
        requestToken: Long,
        source: String,
        resolutionPath: String
    ) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val resolveMs = synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == requestToken } ?: return
            if (attempt.urlResolvedMs >= 0L) return
            attempt.urlResolvedMs = now
            attempt.resolutionPath = sanitizeToken(resolutionPath)
            (now - attempt.intentMs).coerceAtLeast(0L)
        }
        emit(
            "ttfa_url_resolved",
            "token=$requestToken source=${sanitizeToken(source)} " +
                "path=${sanitizeToken(resolutionPath)} resolveMs=$resolveMs"
        )
    }

    fun onMainThreadMountEntered(requestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == requestToken } ?: return
            if (attempt.mainMountEnteredMs < 0L) {
                attempt.mainMountEnteredMs = now
            }
        }
    }

    fun onMediaPrepared(requestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val fields = synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == requestToken }
            if (attempt != null) {
                attempt.preparedMs = now
                val total = (now - attempt.intentMs).coerceAtLeast(0L)
                val resolveToPrepare = if (attempt.urlResolvedMs >= 0L) {
                    (now - attempt.urlResolvedMs).coerceAtLeast(0L)
                } else {
                    -1L
                }
                val mainDispatchMs = if (attempt.urlResolvedMs >= 0L && attempt.mainMountEnteredMs >= 0L) {
                    (attempt.mainMountEnteredMs - attempt.urlResolvedMs).coerceAtLeast(0L)
                } else {
                    -1L
                }
                val prepareCallMs = if (attempt.mainMountEnteredMs >= 0L) {
                    (now - attempt.mainMountEnteredMs).coerceAtLeast(0L)
                } else {
                    -1L
                }
                "token=$requestToken sinceIntentMs=$total resolveToPrepareMs=$resolveToPrepare " +
                    "mainDispatchMs=$mainDispatchMs prepareCallMs=$prepareCallMs"
            } else {
                "token=$requestToken sinceIntentMs=-1 resolveToPrepareMs=-1 mainDispatchMs=-1 prepareCallMs=-1"
            }
        }
        emit("ttfa_media_prepared", fields)
    }

    fun onFirstAudioPlaying(loadedRequestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val summary = synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == loadedRequestToken } ?: return
            if (attempt.firstPlayingReported) {
                // 已出声后的再次 isPlaying=true，若此前处于中途卡顿则结算 rebuffer
                val rebufferDuration = finishRebufferLocked(attempt, now)
                if (rebufferDuration >= 0L) {
                    emit(
                        "playback_rebuffer_end",
                        "token=$loadedRequestToken source=${attempt.source} " +
                            "durationMs=$rebufferDuration trackRebufferCount=${attempt.rebufferCount} " +
                            "sessionRebufferCount=$totalRebufferCount sessionRebufferMs=$totalRebufferDurationMs"
                    )
                }
                return
            }
            attempt.firstPlayingReported = true
            attempt.firstPlayingMs = now
            val totalTtfaMs = (now - attempt.intentMs).coerceAtLeast(0L)
            val resolveMs = if (attempt.urlResolvedMs >= 0L) {
                (attempt.urlResolvedMs - attempt.intentMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            val mainDispatchMs = if (attempt.urlResolvedMs >= 0L && attempt.mainMountEnteredMs >= 0L) {
                (attempt.mainMountEnteredMs - attempt.urlResolvedMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            val prepareCallMs = if (attempt.mainMountEnteredMs >= 0L && attempt.preparedMs >= 0L) {
                (attempt.preparedMs - attempt.mainMountEnteredMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            val prepareToReadyMs = if (attempt.preparedMs >= 0L && attempt.firstReadyMs >= 0L) {
                (attempt.firstReadyMs - attempt.preparedMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            val prepareToAudioMs = if (attempt.preparedMs >= 0L) {
                (now - attempt.preparedMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            "token=$loadedRequestToken source=${attempt.source} path=${attempt.resolutionPath} " +
                "ttfaMs=$totalTtfaMs resolveMs=$resolveMs mainDispatchMs=$mainDispatchMs " +
                "prepareCallMs=$prepareCallMs prepareToReadyMs=$prepareToReadyMs " +
                "prepareToAudioMs=$prepareToAudioMs"
        }
        emit("ttfa_first_audio", summary)
    }

    fun onFirstAudioProgressAdvanced(loadedRequestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val fields = synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == loadedRequestToken } ?: return
            if (attempt.firstAudioAdvanceReported) return
            attempt.firstAudioAdvanceReported = true
            val totalMs = (now - attempt.intentMs).coerceAtLeast(0L)
            val playingToAdvanceMs = if (attempt.firstPlayingMs >= 0L) {
                (now - attempt.firstPlayingMs).coerceAtLeast(0L)
            } else {
                -1L
            }
            "token=$loadedRequestToken source=${attempt.source} path=${attempt.resolutionPath} " +
                "totalToAdvanceMs=$totalMs playingToAdvanceMs=$playingToAdvanceMs"
        }
        emit("ttfa_audio_advanced", fields)
    }

    fun onPlaybackBuffering(loadedRequestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val source = synchronized(lock) {
            val attempt = activeAttempt?.takeIf {
                it.token == loadedRequestToken && it.firstPlayingReported
            } ?: return
            if (attempt.rebufferStartedMs >= 0L) return
            attempt.rebufferStartedMs = now
            attempt.source
        }
        emit("playback_rebuffer_start", "token=$loadedRequestToken source=$source")
    }

    fun onPlaybackReady(loadedRequestToken: Long) {
        if (!isEnabled()) return
        val now = nowElapsedMs()
        val rebufferFields = synchronized(lock) {
            val attempt = activeAttempt?.takeIf { it.token == loadedRequestToken } ?: return
            if (attempt.firstReadyMs < 0L) {
                attempt.firstReadyMs = now
            }
            if (!attempt.firstPlayingReported) return
            val rebufferDuration = finishRebufferLocked(attempt, now)
            if (rebufferDuration < 0L) return
            "token=$loadedRequestToken source=${attempt.source} " +
                "durationMs=$rebufferDuration trackRebufferCount=${attempt.rebufferCount} " +
                "sessionRebufferCount=$totalRebufferCount sessionRebufferMs=$totalRebufferDurationMs"
        }
        emit("playback_rebuffer_end", rebufferFields)
    }

    private fun finishRebufferLocked(attempt: PlaybackAttempt, now: Long): Long {
        val started = attempt.rebufferStartedMs
        if (started < 0L) return -1L
        attempt.rebufferStartedMs = -1L
        val duration = (now - started).coerceAtLeast(0L)
        attempt.rebufferCount += 1
        attempt.rebufferTotalMs += duration
        totalRebufferCount += 1
        totalRebufferDurationMs += duration
        return duration
    }

    fun onPlayerError(loadedRequestToken: Long, errorCodeName: String) {
        if (!isEnabled()) return
        val (source, count) = synchronized(lock) {
            totalPlaybackErrorCount += 1
            val src = activeAttempt?.takeIf { it.token == loadedRequestToken }?.source ?: "unknown"
            src to totalPlaybackErrorCount
        }
        emit(
            "playback_error",
            "token=$loadedRequestToken source=$source code=${sanitizeToken(errorCodeName)} " +
                "sessionErrors=$count"
        )
    }

    fun onPausePositionSync(
        previousUiPositionMs: Long,
        actualPlayerPositionMs: Long,
        reason: String
    ) {
        if (!isEnabled()) return
        val driftMs = kotlin.math.abs(actualPlayerPositionMs - previousUiPositionMs)
        emit(
            "pause_position_sync",
            "uiPosMs=$previousUiPositionMs actualPosMs=$actualPlayerPositionMs " +
                "driftMs=$driftMs reason=${sanitizeToken(reason)}"
        )
    }

    fun onPrefetchCompleted(cacheKey: String, mediaBytes: Long) {
        if (!isEnabled()) return
        val safeBytes = mediaBytes.coerceAtLeast(0L)
        val fields = synchronized(lock) {
            val previousBytes = prefetchedMediaBytesByKey.remove(cacheKey)
            if (previousBytes != null) {
                prefetchWastedCount += 1
                prefetchWastedBytes += previousBytes
            } else if (prefetchedMediaBytesByKey.size >= 32) {
                val eldest = prefetchedMediaBytesByKey.entries.iterator().next()
                prefetchedMediaBytesByKey.remove(eldest.key)
                prefetchWastedCount += 1
                prefetchWastedBytes += eldest.value
            }
            prefetchedMediaBytesByKey[cacheKey] = safeBytes
            prefetchCompletedCount += 1
            prefetchTotalBytes += safeBytes
            formatPrefetchStatsLocked("completed", safeBytes)
        }
        emit("prefetch", fields)
    }

    fun onPrefetchConsumed(cacheKey: String) {
        if (!isEnabled()) return
        val fields = synchronized(lock) {
            val bytes = prefetchedMediaBytesByKey.remove(cacheKey) ?: 0L
            prefetchConsumedCount += 1
            prefetchConsumedBytes += bytes
            formatPrefetchStatsLocked("consumed_hit", bytes)
        }
        emit("prefetch", fields)
    }

    fun onPrefetchCancelled(cacheKey: String?, reason: String) {
        if (!isEnabled()) return
        val fields = synchronized(lock) {
            val wastedBytes = if (cacheKey != null) {
                prefetchedMediaBytesByKey.remove(cacheKey)
            } else {
                null
            }
            if (wastedBytes != null) {
                prefetchWastedCount += 1
                prefetchWastedBytes += wastedBytes
            }
            formatPrefetchStatsLocked("cancelled_${sanitizeToken(reason)}", wastedBytes ?: 0L)
        }
        emit("prefetch", fields)
    }

    private fun formatPrefetchStatsLocked(action: String, bytes: Long): String {
        val pending = prefetchedMediaBytesByKey.size
        val settled = prefetchConsumedCount + prefetchWastedCount
        val settledHitRatePct = if (settled > 0) (prefetchConsumedCount * 100) / settled else -1
        val overallHitRatePct = if (prefetchCompletedCount > 0) {
            (prefetchConsumedCount * 100) / prefetchCompletedCount
        } else {
            -1
        }
        return "action=$action bytes=$bytes completed=$prefetchCompletedCount " +
            "consumed=$prefetchConsumedCount wasted=$prefetchWastedCount pending=$pending " +
            "settledHitRatePct=$settledHitRatePct overallHitRatePct=$overallHitRatePct " +
            "totalBytes=$prefetchTotalBytes consumedBytes=$prefetchConsumedBytes " +
            "wastedBytes=$prefetchWastedBytes"
    }

    fun onTrimMemory(level: Int, clearedImageAndColorCaches: Boolean) {
        if (!isEnabled()) return
        val (events, clears) = synchronized(lock) {
            trimMemoryEventCount += 1
            if (clearedImageAndColorCaches) {
                trimMemoryImageClearCount += 1
            }
            trimMemoryEventCount to trimMemoryImageClearCount
        }
        emit(
            "trim_memory",
            "level=$level clearedImageAndColor=$clearedImageAndColorCaches " +
                "totalTrimEvents=$events totalImageClears=$clears"
        )
    }

    fun onPlaylistOpenTiming(
        playlistId: Long,
        initWaitMs: Long,
        totalToFirstEmitMs: Long,
        trackCount: Int,
        coldRepoInit: Boolean
    ) {
        if (!isEnabled()) return
        emit(
            "playlist_open",
            "playlistId=$playlistId initWaitMs=${initWaitMs.coerceAtLeast(0L)} " +
                "totalMs=${totalToFirstEmitMs.coerceAtLeast(0L)} tracks=$trackCount coldInit=$coldRepoInit"
        )
    }

    fun onPartitionCacheLookup(hit: Boolean) {
        if (!isEnabled()) return
        val fields = synchronized(lock) {
            if (hit) partitionCacheHits += 1 else partitionCacheMisses += 1
            val total = partitionCacheHits + partitionCacheMisses
            val hitRatePct = if (total > 0) (partitionCacheHits * 100) / total else 0
            "cache=bili_partition hit=$hit hits=$partitionCacheHits misses=$partitionCacheMisses hitRatePct=$hitRatePct"
        }
        emit("cache_lookup", fields)
    }

    fun onCoverColorLookup(hit: Boolean) {
        if (!isEnabled()) return
        val fields = synchronized(lock) {
            if (hit) coverColorHits += 1 else coverColorMisses += 1
            val total = coverColorHits + coverColorMisses
            val hitRatePct = if (total > 0) (coverColorHits * 100) / total else 0
            "cache=cover_color hit=$hit hits=$coverColorHits misses=$coverColorMisses hitRatePct=$hitRatePct"
        }
        emit("cache_lookup", fields)
    }

    private fun sanitizeToken(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_.:/-]"), "_")
        return cleaned.ifEmpty { "unknown" }
    }

    internal fun configureForTests(
        enabled: Boolean?,
        clockMsProvider: (() -> Long)? = null,
        sink: ((String) -> Unit)? = null
    ) {
        synchronized(lock) {
            testEnabledOverride = enabled
            testClockMsProvider = clockMsProvider
            testSink = sink
            appCreateElapsedMs = -1L
            firstFrameReported = false
            activeAttempt = null
            totalRebufferCount = 0
            totalRebufferDurationMs = 0L
            totalPlaybackErrorCount = 0
            prefetchedMediaBytesByKey.clear()
            prefetchCompletedCount = 0
            prefetchConsumedCount = 0
            prefetchWastedCount = 0
            prefetchTotalBytes = 0L
            prefetchConsumedBytes = 0L
            prefetchWastedBytes = 0L
            partitionCacheHits = 0
            partitionCacheMisses = 0
            coverColorHits = 0
            coverColorMisses = 0
            trimMemoryEventCount = 0
            trimMemoryImageClearCount = 0
        }
    }
}
