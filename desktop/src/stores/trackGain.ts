import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { useSettingsStore } from '@/stores/settings'
import { extractTrackBvid, extractTrackCid } from '@/modules/sourceInspector/identity'
import { extractYouTubeVideoId, resolveTrackSource } from '@/utils/trackSource'
import { dbToLinearGain, linearGainToDb } from '@/utils/volumeCurve'

export const TARGET_LUFS = -18.0
export const AUTO_NORM_PEAK_CEILING_DB = -1.0
export const MANUAL_LOSSLESS_PEAK_CEILING_DB = -0.5
export const MIN_NORM_GAIN_DB = -12.0
export const MAX_NORM_GAIN_DB = 12.0
export const MIN_BOOST_PCT = 100
export const MAX_BOOST_PCT = 200
export const YOUTUBE_REFERENCE_LUFS = -14.0

export interface TrackLoudnessInfo {
  integratedLufs: number | null
  truePeakDb: number | null
  lraLu: number | null
  source: string
  updatedAt: number
}

export interface BiliLoudnessPayload {
  measuredI?: number | null
  measuredLra?: number | null
  measuredTp?: number | null
  targetTp?: number | null
  normalTargetI?: number | null
  highDynamicTargetI?: number | null
}

type TrackLike = {
  id?: string | null
  source?: string | null
  url?: string | null
  audioUrl?: string | null
  album?: string | null
  durationMs?: number | null
  syncPayload?: Record<string, unknown> | null
} | null | undefined

/** 单条音频唯一键：各调各的，不跨分 P 合并 */
export function resolveTrackGainKey(track: TrackLike): string | null {
  if (!track) return null
  const src = resolveTrackSource(track)
  if (src === 'bilibili') {
    const bvid = extractTrackBvid(track)
    const cid = extractTrackCid(track)
    if (bvid && cid) return `bili:${bvid}:${cid}`
    if (bvid) return `bili:${bvid}`
  }
  if (src === 'youtube') {
    const vid = extractYouTubeVideoId(track)
    if (vid) return `youtube:${vid}`
  }
  const id = typeof track.id === 'string' ? track.id.trim() : ''
  if (id) return id
  return null
}

export function computeNormalizationGainDb(info: TrackLoudnessInfo | null | undefined): number {
  if (!info || typeof info.integratedLufs !== 'number' || !Number.isFinite(info.integratedLufs)) {
    return 0
  }
  const rawDb = Math.max(MIN_NORM_GAIN_DB, Math.min(MAX_NORM_GAIN_DB, TARGET_LUFS - info.integratedLufs))
  if (typeof info.truePeakDb === 'number' && Number.isFinite(info.truePeakDb)) {
    return Math.min(rawDb, AUTO_NORM_PEAK_CEILING_DB - info.truePeakDb)
  }
  return rawDb
}

export function computeMaxLosslessBoostPct(
  info: TrackLoudnessInfo | null | undefined,
  appliedNormDb: number,
): number | null {
  if (!info || typeof info.truePeakDb !== 'number' || !Number.isFinite(info.truePeakDb)) {
    return null
  }
  const headroomDb = Math.max(0, MANUAL_LOSSLESS_PEAK_CEILING_DB - (info.truePeakDb + appliedNormDb))
  const pct = Math.floor(dbToLinearGain(headroomDb) * 100)
  return Math.max(100, Math.min(1000, pct))
}

function isBiliPlaceholder(v: unknown): boolean {
  return typeof v !== 'number' || !Number.isFinite(v) || Math.abs(v - 0.001) < 1e-6
}

export const useTrackGainStore = defineStore('trackGain', () => {
  const settings = useSettingsStore()

  // 当前曲目临时增音（1.0..=2.0），切歌自动清零，不跨会话持久化防炸耳
  const currentTrackBoost = ref<number>(1)
  const loudnessByKey = ref<Record<string, TrackLoudnessInfo | null>>({})
  const activeKey = ref<string | null>(null)
  const isAnalyzing = ref(false)
  const inflightScans = new Set<string>()

  const currentTrackBoostPct = computed(() => Math.round(currentTrackBoost.value * 100))

  const currentLoudnessInfo = computed<TrackLoudnessInfo | null>(() => {
    const key = activeKey.value
    if (!key) return null
    return loudnessByKey.value[key] ?? null
  })

  const currentNormalizationDb = computed(() => {
    if (!settings.normalizeVolume) return 0
    return computeNormalizationGainDb(currentLoudnessInfo.value)
  })

  const currentNormalizationGain = computed(() => {
    if (!settings.normalizeVolume) return 1
    return dbToLinearGain(currentNormalizationDb.value)
  })

  const currentTotalGainDb = computed(() =>
    currentNormalizationDb.value + linearGainToDb(currentTrackBoost.value),
  )

  function pushGainsToEngine() {
    void invoke('set_track_gain', { gain: currentTrackBoost.value }).catch(() => {})
    void invoke('set_normalization_gain', { gain: currentNormalizationGain.value }).catch(() => {})
  }

  function setTrackBoost(gain: number, _track?: TrackLike) {
    const clamped = Number.isFinite(gain)
      ? Math.max(1, Math.min(MAX_BOOST_PCT / 100, gain))
      : 1
    currentTrackBoost.value = clamped <= 1.0001 ? 1 : clamped
    void invoke('set_track_gain', { gain: currentTrackBoost.value }).catch(() => {})
  }

  function setTrackBoostPct(pct: number, track?: TrackLike) {
    setTrackBoost(pct / 100, track)
  }

  function resetTrackBoost(_track?: TrackLike) {
    setTrackBoost(1)
  }

  function getBoostPctForTrack(track: TrackLike): number {
    const key = resolveTrackGainKey(track)
    if (!key || key !== activeKey.value) return 100
    return currentTrackBoostPct.value
  }

  async function saveMetadata(key: string, info: TrackLoudnessInfo) {
    const prev = loudnessByKey.value[key]
    const merged: TrackLoudnessInfo = {
      integratedLufs: info.integratedLufs ?? prev?.integratedLufs ?? null,
      truePeakDb: info.truePeakDb ?? prev?.truePeakDb ?? null,
      lraLu: info.lraLu ?? prev?.lraLu ?? null,
      source: info.source,
      updatedAt: Date.now(),
    }
    loudnessByKey.value = { ...loudnessByKey.value, [key]: merged }
    if (key === activeKey.value) {
      void invoke('set_normalization_gain', { gain: currentNormalizationGain.value }).catch(() => {})
    }
    try {
      const saved = await invoke<TrackLoudnessInfo>('save_loudness_metadata', {
        trackKey: key,
        info: merged,
      })
      if (saved) {
        loudnessByKey.value = { ...loudnessByKey.value, [key]: saved }
        if (key === activeKey.value) {
          void invoke('set_normalization_gain', { gain: currentNormalizationGain.value }).catch(() => {})
        }
      }
    } catch {
      // 忽略持久化失败，内存中仍可生效
    }
  }

  function recordBiliLoudness(track: TrackLike, payload?: BiliLoudnessPayload | null) {
    if (!payload) return
    const key = resolveTrackGainKey(track)
    if (!key) return
    // B 站未分析视频会返回 0.001 占位脏值，须过滤避免误判峰值顶满或误压 -12 dB
    const integratedLufs =
      !isBiliPlaceholder(payload.measuredI) && (payload.measuredI as number) < 0
        ? (payload.measuredI as number)
        : null
    const truePeakDb = !isBiliPlaceholder(payload.measuredTp)
      ? (payload.measuredTp as number)
      : null
    const lraLu =
      !isBiliPlaceholder(payload.measuredLra) && (payload.measuredLra as number) >= 0
        ? (payload.measuredLra as number)
        : null
    if (integratedLufs === null && truePeakDb === null) return
    void saveMetadata(key, {
      integratedLufs,
      truePeakDb,
      lraLu,
      source: 'bilibili',
      updatedAt: Date.now(),
    })
  }

  function recordYouTubeLoudness(track: TrackLike, loudnessDb?: number | null) {
    if (typeof loudnessDb !== 'number' || !Number.isFinite(loudnessDb)) return
    const key = resolveTrackGainKey(track)
    if (!key) return
    // YouTube loudnessDb 相对 -14 LUFS 基准（对齐 Android TrackLoudnessStore）
    const integratedLufs = YOUTUBE_REFERENCE_LUFS + loudnessDb
    if (!Number.isFinite(integratedLufs) || integratedLufs < -60 || integratedLufs > 0) return
    void saveMetadata(key, {
      integratedLufs,
      truePeakDb: null,
      lraLu: null,
      source: 'youtube',
      updatedAt: Date.now(),
    })
  }

  async function ensureLoudnessAnalyzed(
    track: TrackLike,
    options?: { filePath?: string | null; cacheKeys?: string[] | null },
  ) {
    const key = resolveTrackGainKey(track)
    if (!key) return
    const current = loudnessByKey.value[key]
    if (current && current.integratedLufs !== null && current.truePeakDb !== null) {
      return
    }
    if (inflightScans.has(key)) return
    inflightScans.add(key)
    if (key === activeKey.value) isAnalyzing.value = true
    try {
      const result = await invoke<TrackLoudnessInfo | null>('analyze_track_loudness', {
        trackKey: key,
        filePath: options?.filePath ?? null,
        cacheKeys: options?.cacheKeys ?? null,
        durationHintMs: track?.durationMs && track.durationMs > 0 ? Math.round(track.durationMs) : null,
      })
      if (result) {
        loudnessByKey.value = { ...loudnessByKey.value, [key]: result }
        if (key === activeKey.value) {
          void invoke('set_normalization_gain', { gain: currentNormalizationGain.value }).catch(() => {})
        }
      }
    } catch {
      // 扫描失败不阻塞播放
    } finally {
      inflightScans.delete(key)
      if (key === activeKey.value) isAnalyzing.value = false
    }
  }

  async function activateTrack(
    track: TrackLike,
    options?: { filePath?: string | null; cacheKeys?: string[] | null },
  ) {
    const key = resolveTrackGainKey(track)
    const changed = key !== activeKey.value
    activeKey.value = key
    if (changed) {
      // 切歌自动清零临时增音，防止轻录音加完增益后切到强奏炸耳
      currentTrackBoost.value = 1
    }
    pushGainsToEngine()
    if (!key) return

    if (!Object.prototype.hasOwnProperty.call(loudnessByKey.value, key)) {
      try {
        const cached = await invoke<TrackLoudnessInfo | null>('get_cached_loudness', { trackKey: key })
        if (cached) {
          loudnessByKey.value = { ...loudnessByKey.value, [key]: cached }
          if (key === activeKey.value) pushGainsToEngine()
        }
      } catch {
        // ignore cache lookup errors
      }
    }

    const filePath = options?.filePath ?? (resolveTrackSource(track) === 'local' ? (track?.audioUrl ?? track?.url ?? null) : null)
    if (filePath || (options?.cacheKeys && options.cacheKeys.length > 0)) {
      void ensureLoudnessAnalyzed(track, { filePath, cacheKeys: options?.cacheKeys ?? null })
    }
  }

  watch(
    () => settings.normalizeVolume,
    () => {
      pushGainsToEngine()
    },
  )

  return {
    loudnessByKey,
    activeKey,
    isAnalyzing,
    currentTrackBoost,
    currentTrackBoostPct,
    currentLoudnessInfo,
    currentNormalizationDb,
    currentNormalizationGain,
    currentTotalGainDb,
    setTrackBoost,
    setTrackBoostPct,
    resetTrackBoost,
    getBoostPctForTrack,
    recordBiliLoudness,
    recordYouTubeLoudness,
    ensureLoudnessAnalyzed,
    activateTrack,
    pushGainsToEngine,
  }
})
