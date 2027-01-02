package moe.ouom.neriplayer.core.player.loudness

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.core.player.engine.PlaybackVolumeNormalizationState
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

/** 与桌面端对齐的静态响度归一化参数（ITU-R BS.1770-4 / EBU R128，不压缩动态） */
const val TARGET_LUFS = -18.0
const val AUTO_NORM_TRUE_PEAK_CEILING_DB = -1.0
const val MANUAL_LOSSLESS_PEAK_CEILING_DB = -0.5
const val MIN_NORM_GAIN_DB = -12.0
const val MAX_NORM_GAIN_DB = 12.0
const val MIN_APP_VOLUME_PCT = 0
const val MAX_APP_VOLUME_PCT = 100
const val MIN_TRACK_BOOST_PCT = 100
const val MAX_TRACK_BOOST_PCT = 200
const val YOUTUBE_REFERENCE_LUFS = -14.0

private const val LOUDNESS_CACHE_FILE = "loudness-cache.json"
private const val APP_VOLUME_FILE = "app-volume.json"
private const val MAX_CACHE_ENTRIES = 4_096
private const val TAG = "TrackLoudnessStore"

data class TrackLoudnessInfo(
    val integratedLufs: Double?,
    val truePeakDb: Double?,
    val lraLu: Double? = null,
    /** "bilibili" | "youtube" | "scan" */
    val source: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ActiveTrackLoudnessState(
    val trackKey: String? = null,
    val loudnessInfo: TrackLoudnessInfo? = null,
    val normalizationEnabled: Boolean = false,
    val normalizationGainDb: Double = 0.0,
    val appVolumePct: Int = MAX_APP_VOLUME_PCT,
    val trackBoostPct: Int = MIN_TRACK_BOOST_PCT,
    val maxLosslessBoostPct: Int? = null
) {
    val appVolumeGain: Float
        get() = appVolumePctToLinearGain(appVolumePct)

    val trackBoostGain: Float
        get() = (trackBoostPct / 100.0).coerceIn(1.0, MAX_TRACK_BOOST_PCT / 100.0).toFloat()

    val boostExceedsSafeLimit: Boolean
        get() = maxLosslessBoostPct != null && trackBoostPct > maxLosslessBoostPct
}

/** 与桌面端 volumeCurve.ts 一致的二次幂人耳感知音量曲线：0% 静音，100% 为 1.0f 原声直通 */
fun appVolumePctToLinearGain(pct: Int): Float {
    val slider = pct.coerceIn(MIN_APP_VOLUME_PCT, MAX_APP_VOLUME_PCT) / 100.0
    return (slider * slider).toFloat()
}

fun dbToLinearGain(db: Double): Double {
    if (!db.isFinite()) return 1.0
    return 10.0.pow(db / 20.0)
}

fun linearGainToDb(gain: Double): Double {
    if (!gain.isFinite() || gain <= 1e-6) return -120.0
    return 20.0 * log10(gain)
}

fun formatSignedDb(db: Double): String {
    if (!db.isFinite() || abs(db) < 0.05) return "0.0 dB"
    val sign = if (db > 0.0) "+" else ""
    return "$sign${"%.1f".format(java.util.Locale.US, db)} dB"
}

internal fun isBiliPlaceholderValue(value: Double?): Boolean {
    return value == null || !value.isFinite() || abs(value - 0.001) < 1e-6
}

internal fun sanitizeTrackLoudnessInfo(info: TrackLoudnessInfo): TrackLoudnessInfo? {
    val sanitized = if (info.source.equals("bilibili", ignoreCase = true)) {
        info.copy(
            integratedLufs = info.integratedLufs?.takeIf { !isBiliPlaceholderValue(it) && it < 0.0 },
            truePeakDb = info.truePeakDb?.takeIf { !isBiliPlaceholderValue(it) },
            lraLu = info.lraLu?.takeIf { !isBiliPlaceholderValue(it) && it >= 0.0 }
        )
    } else {
        info.copy(
            integratedLufs = info.integratedLufs?.takeIf { it.isFinite() },
            truePeakDb = info.truePeakDb?.takeIf { it.isFinite() },
            lraLu = info.lraLu?.takeIf { it.isFinite() }
        )
    }
    return if (sanitized.integratedLufs != null || sanitized.truePeakDb != null) sanitized else null
}

/**
 * 计算静态等比响度归一化增益（dB）：
 * - 目标响度 -18 LUFS，限制在 [-12, +12] dB
 * - 已知真峰值时，峰值严格封顶在 -1.0 dBTP（不削波、不压动态）
 * - 未知真峰值时（例如仅有 YouTube loudnessDb），保守“只降不升”（<= 0 dB），避免把高动态古典乐顶破音
 */
fun computeStaticNormalizationGainDb(info: TrackLoudnessInfo?): Double {
    val lufs = info?.integratedLufs?.takeIf { it.isFinite() } ?: return 0.0
    val rawDb = (TARGET_LUFS - lufs).coerceIn(MIN_NORM_GAIN_DB, MAX_NORM_GAIN_DB)
    val tpDb = info.truePeakDb?.takeIf { it.isFinite() }
    return if (tpDb != null) {
        min(rawDb, AUTO_NORM_TRUE_PEAK_CEILING_DB - tpDb)
    } else {
        min(rawDb, 0.0)
    }
}

/**
 * 计算在已应用自动归一化增益后，手动还能无损增强的上限百分比（-0.5 dBTP 封顶）。
 */
fun computeMaxLosslessBoostPct(
    info: TrackLoudnessInfo?,
    appliedNormDb: Double
): Int? {
    val tpDb = info?.truePeakDb?.takeIf { it.isFinite() } ?: return null
    val headroomDb = (MANUAL_LOSSLESS_PEAK_CEILING_DB - (tpDb + appliedNormDb)).coerceAtLeast(0.0)
    val pct = floor(dbToLinearGain(headroomDb) * 100.0).toInt()
    return pct.coerceIn(100, 1000)
}

/**
 * YouTube `loudnessDb` 是相对约 -14 LUFS 的偏移值（正数表示更响、负数表示更轻）。
 */
fun youtubeLoudnessDbToIntegratedLufs(loudnessDb: Double): Double? {
    if (!loudnessDb.isFinite()) return null
    return YOUTUBE_REFERENCE_LUFS + loudnessDb
}

fun biliLoudnessKey(bvid: String, cid: Long?): String {
    val normalizedBv = bvid.trim()
    return if (cid != null && cid > 0L) "bili:$normalizedBv:$cid" else "bili:$normalizedBv"
}

fun youtubeLoudnessKey(videoId: String): String = "youtube:${videoId.trim()}"

fun resolveTrackLoudnessKey(song: SongItem?): String? {
    if (song == null) return null
    val bvid = song.biliBvidOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    if (bvid != null) {
        return biliLoudnessKey(bvid, song.biliPlaybackCidOrNull())
    }
    val ytId = extractYouTubeMusicVideoId(song.mediaUri)
        ?: extractYouTubeMusicVideoId(song.channelId)
    if (!ytId.isNullOrBlank()) {
        return youtubeLoudnessKey(ytId)
    }
    return song.stableKey().trim().takeIf { it.isNotEmpty() }
}

/**
 * 单曲静态响度元数据、应用独立音量与临时曲目增益存储（线程安全 + 原子落盘）。
 *
 * - 应用独立音量（0..100%，默认 100% 原声直通）持久化保存，独立于系统媒体音量；
 * - 临时曲目增益（100..200%）仅在当前曲目生效，切歌自动清零防炸耳。
 */
object TrackLoudnessStore {
    private val lock = Any()
    private var storageDir: File? = null
    private var loaded = false
    private val loudnessCache = LinkedHashMap<String, TrackLoudnessInfo>()
    private var activeTrackKey: String? = null
    private var normalizationEnabled: Boolean = false
    private var appVolumePct: Int = MAX_APP_VOLUME_PCT
    private var currentTrackBoostPct: Int = MIN_TRACK_BOOST_PCT
    private var onBoostActivationChanged: ((Boolean) -> Unit)? = null

    private val _activeState = MutableStateFlow(ActiveTrackLoudnessState())
    val activeState: StateFlow<ActiveTrackLoudnessState> = _activeState.asStateFlow()

    fun initialize(filesDir: File, onBoostActiveChanged: ((Boolean) -> Unit)? = null) {
        synchronized(lock) {
            storageDir = filesDir
            if (onBoostActiveChanged != null) {
                onBoostActivationChanged = onBoostActiveChanged
            }
            if (!loaded) {
                loadFromDiskLocked(filesDir)
                loaded = true
            }
            publishActiveStateLocked(notifyAudioPipeline = false)
        }
    }

    fun setNormalizationEnabled(enabled: Boolean) {
        synchronized(lock) {
            if (normalizationEnabled == enabled) {
                publishActiveStateLocked(notifyAudioPipeline = false)
                return
            }
            normalizationEnabled = enabled
            publishActiveStateLocked(notifyAudioPipeline = false)
        }
    }

    fun activateTrack(song: SongItem?) {
        val key = resolveTrackLoudnessKey(song)
        var notifyGainChange: Boolean? = null
        synchronized(lock) {
            val prevActive = isGainControlActiveLocked()
            val trackChanged = key != activeTrackKey
            activeTrackKey = key
            if (trackChanged) {
                // 切歌自动清零临时增音，避免轻录音拉高后切到强奏炸耳
                currentTrackBoostPct = MIN_TRACK_BOOST_PCT
            }
            val nextActive = isGainControlActiveLocked()
            publishActiveStateLocked(notifyAudioPipeline = false)
            if (prevActive != nextActive) {
                notifyGainChange = nextActive
            }
        }
        notifyGainChange?.let { active -> onBoostActivationChanged?.invoke(active) }
    }

    fun recordBiliLoudness(
        bvid: String,
        cid: Long?,
        measuredI: Double?,
        measuredTp: Double?,
        measuredLra: Double?
    ) {
        if (bvid.isBlank()) return
        val clean = sanitizeTrackLoudnessInfo(
            TrackLoudnessInfo(
                integratedLufs = measuredI,
                truePeakDb = measuredTp,
                lraLu = measuredLra,
                source = "bilibili",
                updatedAt = System.currentTimeMillis()
            )
        ) ?: return
        putMetadata(trackKey = biliLoudnessKey(bvid, cid), info = clean)
    }

    fun recordYouTubeLoudness(videoId: String, loudnessDb: Double?) {
        if (videoId.isBlank()) return
        val integrated = loudnessDb?.let(::youtubeLoudnessDbToIntegratedLufs) ?: return
        putMetadata(
            trackKey = youtubeLoudnessKey(videoId),
            info = TrackLoudnessInfo(
                integratedLufs = integrated,
                truePeakDb = null,
                lraLu = null,
                source = "youtube",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    fun putMetadata(trackKey: String, info: TrackLoudnessInfo) {
        val key = trackKey.trim()
        if (key.isEmpty()) return
        val cleanInfo = sanitizeTrackLoudnessInfo(info) ?: return
        synchronized(lock) {
            val existing = loudnessCache[key]
            val merged = cleanInfo.copy(
                integratedLufs = cleanInfo.integratedLufs ?: existing?.integratedLufs,
                truePeakDb = cleanInfo.truePeakDb ?: existing?.truePeakDb,
                lraLu = cleanInfo.lraLu ?: existing?.lraLu,
                updatedAt = System.currentTimeMillis()
            )
            loudnessCache[key] = merged
            trimLoudnessCacheLocked()
            persistLoudnessCacheLocked()
            if (key == activeTrackKey) {
                publishActiveStateLocked(notifyAudioPipeline = false)
            }
        }
    }

    fun getMetadata(trackKey: String?): TrackLoudnessInfo? {
        val key = trackKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        synchronized(lock) {
            return loudnessCache[key]
        }
    }

    fun setAppVolumePct(pct: Int, persist: Boolean = true) {
        val clamped = pct.coerceIn(MIN_APP_VOLUME_PCT, MAX_APP_VOLUME_PCT)
        var notifyGainChange: Boolean? = null
        synchronized(lock) {
            val prevActive = isGainControlActiveLocked()
            appVolumePct = clamped
            if (clamped < MAX_APP_VOLUME_PCT && currentTrackBoostPct > MIN_TRACK_BOOST_PCT) {
                currentTrackBoostPct = MIN_TRACK_BOOST_PCT
            }
            if (persist) {
                persistAppVolumeLocked()
            }
            val nextActive = isGainControlActiveLocked()
            publishActiveStateLocked(notifyAudioPipeline = false)
            if (prevActive != nextActive) {
                notifyGainChange = nextActive
            }
        }
        notifyGainChange?.let { active -> onBoostActivationChanged?.invoke(active) }
    }

    fun resetAppVolume(persist: Boolean = true) {
        setAppVolumePct(MAX_APP_VOLUME_PCT, persist = persist)
    }

    fun setTrackBoostPct(pct: Int, song: SongItem? = null, persist: Boolean = true) {
        @Suppress("UNUSED_PARAMETER")
        val ignoredSong = song
        @Suppress("UNUSED_PARAMETER")
        val ignoredPersist = persist
        val clamped = pct.coerceIn(MIN_TRACK_BOOST_PCT, MAX_TRACK_BOOST_PCT)
        var notifyGainChange: Boolean? = null
        synchronized(lock) {
            val prevActive = isGainControlActiveLocked()
            currentTrackBoostPct = clamped
            val nextActive = isGainControlActiveLocked()
            publishActiveStateLocked(notifyAudioPipeline = false)
            if (prevActive != nextActive) {
                notifyGainChange = nextActive
            }
        }
        notifyGainChange?.let { active -> onBoostActivationChanged?.invoke(active) }
    }

    fun resetTrackBoost(song: SongItem? = null) {
        setTrackBoostPct(MIN_TRACK_BOOST_PCT, song = song, persist = false)
    }

    fun getTrackBoostPct(song: SongItem?): Int {
        val key = resolveTrackLoudnessKey(song) ?: return MIN_TRACK_BOOST_PCT
        synchronized(lock) {
            return if (key == activeTrackKey) currentTrackBoostPct else MIN_TRACK_BOOST_PCT
        }
    }

    private fun isGainControlActiveLocked(): Boolean {
        val appVolGain = appVolumePctToLinearGain(appVolumePct)
        val boostGain = (currentTrackBoostPct / 100.0).coerceIn(1.0, MAX_TRACK_BOOST_PCT / 100.0).toFloat()
        return appVolGain < 0.9999f || boostGain > 1.0001f
    }

    private fun publishActiveStateLocked(notifyAudioPipeline: Boolean) {
        val key = activeTrackKey
        val info = key?.let { loudnessCache[it] }
        val normDb = if (normalizationEnabled) computeStaticNormalizationGainDb(info) else 0.0
        val safeMaxPct = computeMaxLosslessBoostPct(info, normDb)

        val state = ActiveTrackLoudnessState(
            trackKey = key,
            loudnessInfo = info,
            normalizationEnabled = normalizationEnabled,
            normalizationGainDb = normDb,
            appVolumePct = appVolumePct,
            trackBoostPct = currentTrackBoostPct,
            maxLosslessBoostPct = safeMaxPct
        )
        _activeState.value = state

        // 古典版（Mov）全程走纯静态等比增益（绝不触发实时 RMS AGC）；
        // 有响度元数据时按计算出的静态增益，无元数据时保持 1.0f（原声）直到拿到数据。
        val staticGainForEngine: Float? = when {
            info != null -> dbToLinearGain(normDb).toFloat()
            ClassicalLowPower.enabled -> 1.0f
            else -> null
        }
        PlaybackVolumeNormalizationState.updateGainControls(
            staticGain = staticGainForEngine,
            trackBoostGain = state.trackBoostGain,
            appVolumeGain = state.appVolumeGain
        )
        @Suppress("UNUSED_EXPRESSION")
        notifyAudioPipeline
    }

    private fun trimLoudnessCacheLocked() {
        if (loudnessCache.size <= MAX_CACHE_ENTRIES) return
        val toRemove = loudnessCache.entries
            .sortedBy { it.value.updatedAt }
            .take(loudnessCache.size - MAX_CACHE_ENTRIES)
            .map { it.key }
        toRemove.forEach { loudnessCache.remove(it) }
    }

    private fun loadFromDiskLocked(dir: File) {
        runCatching {
            val cacheFile = File(dir, LOUDNESS_CACHE_FILE)
            if (cacheFile.isFile) {
                val root = JSONObject(cacheFile.readText())
                val entries = root.optJSONObject("entries") ?: root
                val keys = entries.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = entries.optJSONObject(k) ?: continue
                    val lufs = obj.optDouble("integratedLufs", Double.NaN).takeIf { it.isFinite() }
                    val tp = obj.optDouble("truePeakDb", Double.NaN).takeIf { it.isFinite() }
                    val lra = obj.optDouble("lraLu", Double.NaN).takeIf { it.isFinite() }
                    val source = obj.optString("source", "scan")
                    val updatedAt = obj.optLong("updatedAt", 0L)
                    val cleaned = sanitizeTrackLoudnessInfo(
                        TrackLoudnessInfo(
                            integratedLufs = lufs,
                            truePeakDb = tp,
                            lraLu = lra,
                            source = source,
                            updatedAt = updatedAt
                        )
                    )
                    if (cleaned != null) {
                        loudnessCache[k] = cleaned
                    }
                }
            }
        }.onFailure { NPLogger.w(TAG, "Failed to load loudness cache", it) }

        runCatching {
            val appVolFile = File(dir, APP_VOLUME_FILE)
            if (appVolFile.isFile) {
                val root = JSONObject(appVolFile.readText())
                val raw = root.optInt("appVolumePct", MAX_APP_VOLUME_PCT)
                appVolumePct = raw.coerceIn(MIN_APP_VOLUME_PCT, MAX_APP_VOLUME_PCT)
            }
        }.onFailure { NPLogger.w(TAG, "Failed to load app volume", it) }
    }

    private fun persistLoudnessCacheLocked() {
        val dir = storageDir ?: return
        runCatching {
            val entries = JSONObject()
            loudnessCache.forEach { (k, v) ->
                val obj = JSONObject().apply {
                    v.integratedLufs?.let { put("integratedLufs", it) }
                    v.truePeakDb?.let { put("truePeakDb", it) }
                    v.lraLu?.let { put("lraLu", it) }
                    put("source", v.source)
                    put("updatedAt", v.updatedAt)
                }
                entries.put(k, obj)
            }
            val root = JSONObject().put("entries", entries)
            writeAtomic(File(dir, LOUDNESS_CACHE_FILE), root.toString())
        }.onFailure { NPLogger.w(TAG, "Failed to persist loudness cache", it) }
    }

    private fun persistAppVolumeLocked() {
        val dir = storageDir ?: return
        runCatching {
            val root = JSONObject().put("appVolumePct", appVolumePct)
            writeAtomic(File(dir, APP_VOLUME_FILE), root.toString())
        }.onFailure { NPLogger.w(TAG, "Failed to persist app volume", it) }
    }

    private fun writeAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }
}
