import { downloadKey } from '../modules/download/identity.ts'
import { defineStore } from 'pinia'
import { ref, computed, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen } from '@tauri-apps/api/event'
import { useHistoryStore } from './history'
import { useToastStore } from './toast'
import {
  MAX_MEDIA_CACHE_SIZE_MB,
  MIN_MEDIA_CACHE_SIZE_MB,
  useSettingsStore,
} from './settings'
import { useDownloadStore } from './download'
import { consumePlaybackClickWaitMs, emitPerfEvent } from '@/utils/perfMetrics'
import { useListenTogetherStore } from './listenTogether'
import { useTrackGainStore } from './trackGain'
import i18n from '@/i18n'
import { ClassicalLowPower } from '@/classical'
import {
  canonicalizePlaybackTrack,
  getPlaybackSourceKind,
  isRemotePlaybackTrack,
  normalizeBitrateKbps,
  playbackCacheReadCandidates,
  playbackCacheWriteOptions,
  playbackPrefetchCacheId,
  playbackUrlResolver,
  resolvePlaybackResult,
  isDirectStreamUrl,
  type PlaybackAudioSource,
  type PlaybackCacheReadCandidate,
  type PlaybackSourceSettings,
  type PlaybackResolution,
  type ResolvedPlaybackSource,
} from '@/modules/playback/playbackSource'
import { PlaybackPrefetchManager } from '@/modules/playback/playbackPrefetch'
import {
  PlaybackStartupWatchdog,
  resolvePlaybackFailureAdvanceAction,
} from '@/modules/playback/playbackPolicy'
import {
  findExistingBiliPartJumpIndex,
  findSameListRowIndex,
  hasActiveCuratedOrEditedBiliGroup,
  planMergeSplitBiliGroup,
  planQueueInsertion,
  planSameListReinsertIndex,
  remapIndexAfterMove,
  remapIndexAfterRangeMove,
  reorderQueueItems,
  reorderQueueRange,
  resolvePlaybackQueueStartIndex,
  type QueueBiliGroupMeta,
} from '@/modules/playback/playbackQueue'
import { storedPart } from '@/modules/sourceInspector/originalVideo'
import {
  isPlaybackSeekCompletionCurrent,
  resolvePlaybackLoadStart,
  shouldDeferPlaybackSeek,
  initialPlaybackPrefetchWindow,
  shouldResolvePlaybackSourceInParallel,
  type DeferredPlaybackSeek,
} from '@/modules/playback/playbackRequest'
import { createLogger } from '@/utils/logger'
import { formatTimeMs as formatTime } from '@/utils/timeFormat'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { fetchPlatformTrackCoverUrl } from '@/modules/playback/coverBackfill'
import {
  buildPersistedPlaybackQueue,
  buildRawToRestoredIndexMap,
  remapPersistedIndices,
  restorePersistedPlaybackQueue,
} from '@/modules/playback/playerState'
import {
  extractExplicitVideoTitle,
  extractTrackBvid,
  extractTrackCid,
  extractVideoTitle,
  fetchBiliVideoPages,
  expandBiliQueue,
  isSameTrackIdentity,
  trackPlaybackIdentityKey,
} from '@/modules/playback/biliParts'
import {
  singleBiliTitleFromEvidence,
  type ObservedBiliEvidence,
} from '@/modules/classical/recognitionEngine'
import {
  getObservedBiliEvidence,
  registerObservedBiliListener,
} from './classicalCatalog'
import { summarizeLogError } from '@/utils/logSanitizer'

const log = createLogger('player')
const uiLog = createLogger('playback-ui')

export interface TrackInfo {
  id: string
  title: string
  artist: string
  album: string
  durationMs: number
  coverUrl: string
  audioUrl: string
  source?: string
  addedAt?: number
  syncPayload?: Record<string, unknown>
  playlistKey?: string
}

/**
 * 将后端返回的 snake_case TrackInfo 映射为前端 camelCase。
 * 前端手动构造的对象已经是 camelCase，此函数同时兼容两种格式
 */
export function normalizeTrack(raw: any): TrackInfo {
  const syncPayload = raw.syncPayload ?? raw.sync_payload
  const coverUrl = getTrackCoverUrl({
    coverUrl: raw.coverUrl,
    cover_url: raw.cover_url,
    syncPayload,
  })
  return canonicalizePlaybackTrack({
    id: raw.id ?? '',
    title: raw.title ?? '',
    artist: raw.artist ?? '',
    album: raw.album ?? '',
    durationMs: raw.durationMs ?? raw.duration_ms ?? 0,
    coverUrl,
    audioUrl: raw.audioUrl ?? raw.audio_url ?? raw.url ?? '',
    source: raw.source,
    addedAt: raw.addedAt ?? raw.added_at ?? 0,
    syncPayload,
    playlistKey: raw.playlistKey ?? raw.playlist_key,
  })
}

export function tracePlaybackUi(
  stage: string,
  track?: TrackInfo | null,
  detail?: string,
  requestGeneration?: number,
) {
  const source = track ? getPlaybackSourceKind(track) || track.source || 'local' : undefined
  const safeDetail = detail ? summarizeLogError(detail) : undefined
  uiLog.info(
    `stage=${stage}`,
    { generation: requestGeneration, id: track?.id, source, detail: safeDetail },
  )
  if (!import.meta.env?.DEV) return
  void invoke<void>('trace_playback_ui', {
    request: {
      stage,
      trackId: track?.id,
      source,
      detail: safeDetail,
      requestGeneration,
    },
  }).catch((error) => {
    uiLog.warn('backend trace unavailable:', error)
  })
}

/** UI 显示用的专辑名：清理 B站 "Bilibili|{cid}" 等内部格式 */
export function displayAlbum(album: string): string {
  if (album.startsWith('Bilibili|') || album === 'Bilibili') return 'Bilibili'
  if (album.startsWith('Netease')) return album.replace(/^Netease/, '').trim() || album
  return album
}

export interface LyricWord {
  startMs: number
  durationMs: number
  text: string
}

export interface LyricLine {
  startMs: number
  durationMs: number
  words: LyricWord[]
  text: string
  translation?: string
  roman?: string
}

export type RepeatMode = 'off' | 'all' | 'one'
export type PlaybackCommandSource = 'local' | 'remote_sync'

export interface SeekCommandSnapshot {
  seq: number
  positionMs: number
  source: PlaybackCommandSource
  requestGeneration: number
}

// 当前音频质量信息
export interface AudioInfo {
  bitrate?: number  // kbps
  codec?: string    // e.g. "MP3", "FLAC", "AAC", "Opus"
  format?: string   // 原始格式标识
  source?: PlaybackAudioSource
  qualityKey?: string
  qualityLabel?: string
  qualityOptions?: Array<{ key: string; label: string }>
  mimeType?: string
  sampleRateHz?: number
  bitDepth?: number
  channelCount?: number
  specLabel?: string
}


// 纸面音质名: 与 NowPlaying 音质列表 / 设置页一致, 供缓存命中与 UI 共用
const NETEASE_QUALITY_KEYS: Record<string, string> = {
  standard: 'quality.standard',
  higher: 'quality.higher',
  exhigh: 'quality.exhigh',
  lossless: 'quality.lossless',
  jyeffect: 'quality.jyeffect',
  sky: 'quality.sky',
  jymaster: 'quality.jymaster',
}
const QQ_QUALITY_KEYS: Record<string, string> = {
  standard: 'quality.standard',
  high: 'quality.high',
  lossless: 'quality.lossless',
}
const YOUTUBE_QUALITY_KEYS: Record<string, string> = {
  low: 'quality.low',
  medium: 'quality.medium',
  high: 'quality.high',
  very_high: 'quality.very_high',
}
const BILI_QUALITY_KEYS: Record<string, string> = {
  low: 'quality.bili_low',
  medium: 'quality.standard',
  high: 'quality.bili_high',
  lossless: 'quality.lossless',
  dolby: 'quality.dolby',
}

function qualityLabelFromKey(source?: string | null, key?: string | null): string | undefined {
  if (!key) return undefined
  const k = key.trim().toLowerCase()
  if (!k) return undefined
  if (k === 'hires') return 'Hi-Res'
  const map =
    source === 'netease' ? NETEASE_QUALITY_KEYS
    : source === 'qq' ? QQ_QUALITY_KEYS
    : source === 'youtube' ? YOUTUBE_QUALITY_KEYS
    : source === 'bilibili' ? BILI_QUALITY_KEYS
    : null
  const i18nKey = map?.[k]
  return i18nKey ? (i18n.global as any).t(i18nKey) : key
}

function qualityOptionsFromSource(source?: string | null): Array<{ key: string; label: string }> | undefined {
  const keys =
    source === 'netease' ? ['standard', 'higher', 'exhigh', 'lossless', 'hires', 'jyeffect', 'sky', 'jymaster']
    : source === 'qq' ? ['standard', 'high', 'lossless']
    : source === 'youtube' ? ['low', 'medium', 'high', 'very_high']
    : source === 'bilibili' ? ['low', 'medium', 'high', 'lossless', 'hires', 'dolby']
    : null
  if (!keys) return undefined
  return keys.map(key => ({ key, label: qualityLabelFromKey(source, key) ?? key }))
}

interface PendingSeekState {
  targetMs: number
  issuedAt: number
  expiresAt: number
}

// 均衡器预设（5频段: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz，单位 mB）
export const EQ_PRESETS: Record<string, number[]> = {
  flat:           [0, 0, 0, 0, 0],
  acoustic:       [300, 200, 0, 100, 200],
  bass_boost:     [600, 400, 0, 0, 0],
  bass_reduce:    [-600, -400, 0, 0, 0],
  classical:      [400, 200, -100, 200, 300],
  dance:          [500, 200, 100, -100, 200],
  deep:           [500, 300, 100, -100, -200],
  electronic:     [500, 300, 0, 100, 400],
  hip_hop:        [500, 300, 0, 100, 300],
  jazz:           [300, 100, -100, 100, 300],
  latin:          [300, 0, -100, 200, 400],
  loudness:       [500, 200, 0, -100, -200],
  lounge:         [-200, -100, 0, 100, 200],
  piano:          [200, 100, 0, 100, 200],
  pop:            [-100, 200, 400, 200, -100],
  rnb:            [500, 400, 100, -100, 200],
  rock:           [400, 200, -100, 200, 400],
  small_speakers: [400, 200, 100, 200, 400],
  spoken_word:    [-200, 0, 300, 200, -100],
  treble_boost:   [0, 0, 0, 400, 600],
  treble_reduce:  [0, 0, 0, -400, -600],
  vocal_boost:    [-200, 0, 400, 300, 0],
  custom:         [0, 0, 0, 0, 0],
}

// 播放位置插值状态（模块级，rAF 驱动）
let _interpAnchorMs = 0         // 上次后端报告的位置
let _interpAnchorTime = 0       // 对应的 performance.now() 锚点
let _interpRenderedMs = 0       // 上次渲染的插值位置
let _interpSpeed = 1.0          // 当前播放速度快照
let _interpIsPlaying = false    // 当前播放状态快照
let _interpDurationMs = 0       // 当前时长快照
let _interpLoopStarted = false  // rAF 循环是否已启动
const SEEK_EVENT_GUARD_MS = 900
const SEEK_SETTLE_TIMEOUT_MS = 4500
const SEEK_BACKWARD_TOLERANCE_MS = 600
const SEEK_FORWARD_TOLERANCE_MS = 1200
const POSITION_BACKWARD_TOLERANCE_MS = 250
// 回退超过该值视为时钟跳变（睡眠唤醒），强制重锚
const CLOCK_JUMP_BACKWARD_MS = 30_000
const PAUSE_EVENT_GUARD_MS = 2500
const PAUSE_BACKWARD_TOLERANCE_MS = 250

// 连续失败熔断
let consecutivePlayFailures = 0
const MAX_CONSECUTIVE_FAILURES = 10
let _isAutoSkipping = false
let _isAutoAdvancing = false
let manualPlaybackIntent = 0

function claimManualPlaybackIntent(): number {
  return ++manualPlaybackIntent
}

function isManualPlaybackIntentCurrent(intent: number): boolean {
  return intent === manualPlaybackIntent
}
let _stallRecovering = false
let _stallRecoveryTrackKey = ''
let _stallRecoveryPosMs = -1
let _stallRecoveryCount = 0
const MAX_STALL_RECOVERIES_AT_SAME_SPOT = 3
const NEAR_END_PREFETCH_WINDOW_MS = 45_000
let _nearEndPrefetchToken = 0
let _pendingResumeOnOnline = false

// Shuffle 三栈模型
let shuffleBag: number[] = []       // 未播放索引池
let shuffleHistory: number[] = []   // 已播放栈 (previous 回溯)
let shuffleFuture: number[] = []    // 预排队栈 (next 或 previous 回退)

// playbackRequestToken 防竞态
let playbackRequestToken = Date.now() * 1000

// URL 过期检测 (10min)
let lastUrlResolveTime = 0
const URL_EXPIRY_MS = 10 * 60 * 1000

// 播放抽象层：解析缓存、预热仲裁、启动看门狗
const playbackPrefetchManager = new PlaybackPrefetchManager()
const playbackStartupWatchdog = new PlaybackStartupWatchdog()
let startupRecoveryAttempts = 0
const MAX_STARTUP_RECOVERY_ATTEMPTS = 2
const STARTUP_WATCHDOG_REMOTE_MS = 8_000
const STARTUP_WATCHDOG_YOUTUBE_MS = 12_000

// 状态持久化
const PLAYER_STATE_KEY = 'neri:player-state'
const PLAYER_PROGRESS_KEY = 'neri:player-progress'
let _persistDebounceTimer: ReturnType<typeof setTimeout> | null = null
let _progressPersistTime = 0
const PERSIST_DEBOUNCE_MS = 250
const PROGRESS_PERSIST_INTERVAL_MS = 15000
// 恢复后需重新加载标记
let _needsReload = false
let _remoteSyncGuardUntil = 0
let _currentLoadedFromDownloadPath: string | null = null

export const usePlayerStore = defineStore('player', () => {
  const settings = useSettingsStore()
  const isPlaying = ref(false)
  const currentTrack = ref<TrackInfo | null>(null)
  const positionMs = ref(0)
  const durationMs = ref(0)
  const queue = ref<TrackInfo[]>([])
  const queueIndex = ref(-1)
  const repeatMode = ref<RepeatMode>('off')
  const shuffleEnabled = ref(false)
  const volume = ref(settings.volume)
  const lyrics = ref<LyricLine[]>([])

  // 播放错误信息（供 UI 展示）
  const playError = ref<string | null>(null)
  // 是否正在加载音频（下载/解码中）
  const isLoadingAudio = ref(false)
  // 加载持续超过 1s 才置真, 供播放按钮转圈; 短加载不闪 spinner
  const isLoadingAudioSlow = ref(false)
  let loadingSpinnerTimer: number | null = null
  watch(isLoadingAudio, (loading) => {
    if (loading) {
      if (loadingSpinnerTimer === null) {
        loadingSpinnerTimer = window.setTimeout(() => {
          loadingSpinnerTimer = null
          isLoadingAudioSlow.value = isLoadingAudio.value
        }, 1000)
      }
    } else {
      if (loadingSpinnerTimer !== null) {
        clearTimeout(loadingSpinnerTimer)
        loadingSpinnerTimer = null
      }
      isLoadingAudioSlow.value = false
    }
  })
  // 是否存在可见播放上下文；恢复态由 _needsReload 标记后端尚未装载
  const hasPlaybackSession = ref(false)

  // 当前音频质量信息
  const audioInfo = ref<AudioInfo | null>(null)
  const isPlayingFromDownload = ref(false)
  // 当前会话是否命中播放缓存 (非下载文件)
  const isPlayingFromCache = ref(false)

  // 睡眠定时器（对齐 Android SleepTimerManager 四模式）
  const SLEEP_FINISH_CURRENT_KEY = 'mov:sleep-finish-current'
  const sleepTimerEndMs = ref(0) // 0 = 未启用
  const sleepTimerTotalSeconds = ref(0)
  const sleepTimerMode = ref<'countdown' | 'countdown_finish_current' | 'end_of_track' | 'end_of_queue' | null>(null)
  const sleepTimerNowMs = ref(Date.now())
  const sleepTimerFinishCurrentOnExpiry = ref(localStorage.getItem(SLEEP_FINISH_CURRENT_KEY) === '1')
  let _sleepTimerInterval: ReturnType<typeof setInterval> | null = null

  const isSleepTimerActive = computed(() => sleepTimerMode.value !== null)

  function setSleepTimerFinishCurrentOnExpiry(enabled: boolean) {
    sleepTimerFinishCurrentOnExpiry.value = enabled
    try { localStorage.setItem(SLEEP_FINISH_CURRENT_KEY, enabled ? '1' : '0') } catch { /* ignore */ }
  }

  /** 剩余睡眠时间（秒）；-1 = 播完当前曲目，-2 = 播完播放列表 */
  const sleepRemainingSeconds = computed(() => {
    if (!sleepTimerMode.value || sleepTimerEndMs.value <= 0) return 0
    if (sleepTimerMode.value === 'end_of_track') return -1
    if (sleepTimerMode.value === 'end_of_queue') return -2
    return Math.max(0, Math.ceil((sleepTimerEndMs.value - sleepTimerNowMs.value) / 1000))
  })

  function startSleepTimer(minutes: number, finishCurrentOnExpiry = sleepTimerFinishCurrentOnExpiry.value) {
    cancelSleepTimer()
    const safeMinutes = Math.max(1, Math.round(minutes))
    const now = Date.now()
    const totalMs = safeMinutes * 60 * 1000
    sleepTimerMode.value = finishCurrentOnExpiry ? 'countdown_finish_current' : 'countdown'
    sleepTimerNowMs.value = now
    sleepTimerEndMs.value = now + totalMs
    sleepTimerTotalSeconds.value = safeMinutes * 60
    _sleepTimerInterval = setInterval(() => {
      const tickNow = Date.now()
      sleepTimerNowMs.value = tickNow
      if (tickNow >= sleepTimerEndMs.value) {
        if (sleepTimerMode.value === 'countdown_finish_current') {
          if (_sleepTimerInterval) {
            clearInterval(_sleepTimerInterval)
            _sleepTimerInterval = null
          }
          sleepTimerMode.value = 'end_of_track'
          sleepTimerEndMs.value = 1
          sleepTimerTotalSeconds.value = 0
        } else {
          void pause()
          cancelSleepTimer()
        }
      }
    }, 1000)
  }

  function extendSleepTimer(deltaMinutes: number) {
    if (sleepTimerMode.value !== 'countdown' && sleepTimerMode.value !== 'countdown_finish_current') {
      return
    }
    const deltaMs = Math.round(deltaMinutes) * 60 * 1000
    const now = Date.now()
    sleepTimerNowMs.value = now
    sleepTimerEndMs.value = Math.max(now + 60_000, sleepTimerEndMs.value + deltaMs)
    sleepTimerTotalSeconds.value = Math.max(
      sleepTimerTotalSeconds.value,
      Math.ceil((sleepTimerEndMs.value - now) / 1000),
    )
  }

  function startSleepTimerEndOfTrack() {
    cancelSleepTimer()
    sleepTimerMode.value = 'end_of_track'
    sleepTimerEndMs.value = 1 // 非零表示启用
    sleepTimerTotalSeconds.value = 0
  }

  function startSleepTimerEndOfQueue() {
    cancelSleepTimer()
    sleepTimerMode.value = 'end_of_queue'
    sleepTimerEndMs.value = 1
    sleepTimerTotalSeconds.value = 0
  }

  function cancelSleepTimer() {
    if (_sleepTimerInterval) {
      clearInterval(_sleepTimerInterval)
      _sleepTimerInterval = null
    }
    sleepTimerMode.value = null
    sleepTimerEndMs.value = 0
    sleepTimerTotalSeconds.value = 0
    sleepTimerNowMs.value = Date.now()
  }

  // 音频分析数据
  const audioLevel = ref(0)
  const beatImpulse = ref(0)

  // 插值后的播放位置（rAF 驱动，60fps 平滑）
  const interpolatedPositionMs = ref(0)
  const interpolatedProgress = computed(() =>
    durationMs.value > 0 ? interpolatedPositionMs.value / durationMs.value : 0
  )

  const progress = computed(() =>
    durationMs.value > 0 ? positionMs.value / durationMs.value : 0
  )
  const currentTimeFormatted = computed(() => formatTime(interpolatedPositionMs.value))
  const durationFormatted = computed(() => formatTime(durationMs.value))

  // 是否已初始化事件监听
  let eventsInitialized = false
  // seek 后忽略 position 事件的时间窗口
  let seekGuardUntil = 0
  // 记住最后 seek 的位置，用于 resume 时重新 seek（防止后端丢失 seek-while-paused）
  let lastSeekedMs: number | null = null
  // seek 后等待后端位置收敛，防止刚开播的旧 position 把进度条拉回去
  let pendingSeek: PendingSeekState | null = null
  let pauseGuardUntil = 0
  let pauseFrozenMs: number | null = null
  const lastCommandSource = ref<PlaybackCommandSource>('local')
  const lastSeekCommand = ref<SeekCommandSnapshot>({
    seq: 0,
    positionMs: 0,
    source: 'local',
    requestGeneration: 0,
  })
  let loadedPlaybackRequestToken = 0
  let lastEndedGeneration: number | null = null
  let deferredPlaybackSeek: DeferredPlaybackSeek | null = null
  let _speedInvokeTimer: ReturnType<typeof setTimeout> | null = null

  function markCommandSource(source: PlaybackCommandSource) {
    lastCommandSource.value = source
    if (source === 'remote_sync') {
      _remoteSyncGuardUntil = Date.now() + 3000
    }
  }

  function isRemoteSyncGuardActive() {
    return Date.now() < _remoteSyncGuardUntil
  }

  let sourceKey = ''
  let manualNext: number[] = []
  let biliGroupMeta: Array<QueueBiliGroupMeta | undefined> = []
  let biliGroupSeq = 0
  const queueReplaceGeneration = ref(0)

  function createBiliGroupMeta(bvid: string, complete: boolean, edited = false): QueueBiliGroupMeta {
    return { groupId: `${bvid}#${++biliGroupSeq}`, complete, edited }
  }

  function initBiliGroupMetaForQueue(tracks: readonly TrackInfo[], completeRuns = false) {
    biliGroupMeta = new Array(tracks.length).fill(undefined)
    let i = 0
    while (i < tracks.length) {
      const bvid = extractTrackBvid(tracks[i])
      if (!bvid) {
        i += 1
        continue
      }
      let end = i + 1
      while (end < tracks.length && extractTrackBvid(tracks[end]) === bvid) {
        end += 1
      }
      if (end - i >= 2) {
        const meta = createBiliGroupMeta(bvid, completeRuns, false)
        for (let k = i; k < end; k += 1) biliGroupMeta[k] = meta
      }
      i = end
    }
  }

  function cloneBiliGroupMeta(metaList: ReadonlyArray<QueueBiliGroupMeta | undefined>): Array<QueueBiliGroupMeta | undefined> {
    const clones = new Map<string, QueueBiliGroupMeta>()
    return metaList.map(meta => {
      if (!meta) return undefined
      let copy = clones.get(meta.groupId)
      if (!copy) {
        copy = { ...meta }
        clones.set(meta.groupId, copy)
      }
      return copy
    })
  }

  function markBiliGroupEditedAt(index: number) {
    const meta = biliGroupMeta[index]
    if (meta) meta.edited = true
  }

  function cleanManualNext() {
    const seen = new Set<number>()
    manualNext = manualNext.filter(i => {
      if (i < 0 || i >= queue.value.length || i === queueIndex.value || seen.has(i)) return false
      seen.add(i)
      return true
    })
  }

  function resolveNextTrackIndex(force = false): number {
    if (!queue.value.length) return -1
    cleanManualNext()
    if (manualNext.length > 0) return manualNext[0]
    if (shuffleEnabled.value) {
      if (shuffleFuture.length > 0) return shuffleFuture[shuffleFuture.length - 1]
      if (shuffleBag.length > 0) return shuffleBag[0]
      return -1
    }
    const nextIndex = queueIndex.value + 1
    if (nextIndex < queue.value.length) return nextIndex
    return (force || repeatMode.value === 'all') ? 0 : -1
  }

  function isScheduledNext(index: number): boolean {
    cleanManualNext()
    return manualNext.length > 0 && manualNext[0] === index
  }

  // 状态持久化函数
  function persistedPlayerState(compact = false): Record<string, any> {
    const settings = useSettingsStore()
    const persistedQueue = buildPersistedPlaybackQueue(
      queue.value,
      queueIndex.value,
      currentTrack.value,
      compact,
    )
    const state: Record<string, any> = {
      ...persistedQueue,
      volume: volume.value,
    }
    if (!compact) {
      if (sourceKey) state.sourceKey = sourceKey
      cleanManualNext()
      if (manualNext.length) state.manualNext = manualNext.slice()
      const groupRuns: Array<{ groupId: string; complete: boolean; edited: boolean; indices: number[] }> = []
      const runMap = new Map<string, { groupId: string; complete: boolean; edited: boolean; indices: number[] }>()
      for (let i = 0; i < biliGroupMeta.length; i += 1) {
        const meta = biliGroupMeta[i]
        if (!meta) continue
        let entry = runMap.get(meta.groupId)
        if (!entry) {
          entry = { groupId: meta.groupId, complete: meta.complete, edited: meta.edited, indices: [] }
          runMap.set(meta.groupId, entry)
          groupRuns.push(entry)
        }
        entry.indices.push(i)
      }
      if (groupRuns.length) state.biliGroups = groupRuns
      if (settings.keepPlaybackMode && shuffleEnabled.value) {
        state.shuffleBag = shuffleBag.slice()
        state.shuffleHistory = shuffleHistory.slice()
        state.shuffleFuture = shuffleFuture.slice()
      }
    }
    if (settings.keepProgress) {
      state.positionMs = currentRenderedPosition()
    }
    if (settings.keepPlaybackMode) {
      state.repeatMode = repeatMode.value
      state.shuffleEnabled = shuffleEnabled.value
    }
    return state
  }

  const RESUME_MIN_DURATION_MS = 2 * 60 * 1000 // 对齐手机端：>= 2 分钟曲目/分 P 记录并同步续播时间
  const RESUME_MIN_POSITION_MS = 5 * 1000
  const RESUME_COMPLETION_TOLERANCE_MS = 30 * 1000

  function resolveRememberedResumePosition(track: TrackInfo | null | undefined): number {
    if (!track) return 0
    const saved = useHistoryStore().getResumePosition(track)
    if (saved < RESUME_MIN_POSITION_MS) return 0
    const dur = Math.max(0, track.durationMs || 0)
    if (dur > 0) {
      if (dur < RESUME_MIN_DURATION_MS) return 0
      const maxPos = Math.max(0, dur - RESUME_COMPLETION_TOLERANCE_MS)
      return saved < maxPos ? saved : 0
    }
    return saved
  }

  function persistTrackResumePosition(
    track: TrackInfo | null | undefined,
    posMs: number,
    durMs: number,
    options?: { emitSync?: boolean; forceZero?: boolean; periodic?: boolean },
  ) {
    if (!track || !track.id) return
    const effectiveDur = Math.max(0, durMs || track.durationMs || 0)
    if (options?.forceZero) {
      useHistoryStore().updateResumePosition(track, 0, { emitSync: options.emitSync })
      return
    }
    if (effectiveDur > 0 && effectiveDur < RESUME_MIN_DURATION_MS) return
    const safePos = Math.max(0, Math.round(posMs))
    const latestPos = effectiveDur > 0 ? Math.max(0, effectiveDur - RESUME_COMPLETION_TOLERANCE_MS) : Number.MAX_SAFE_INTEGER
    if (effectiveDur > 0 && safePos >= latestPos) {
      useHistoryStore().updateResumePosition(track, 0, options)
      return
    }
    if (safePos >= RESUME_MIN_POSITION_MS) {
      useHistoryStore().updateResumePosition(track, safePos, options)
    }
  }

  /** 退出前立即落盘，避免防抖定时器尚未执行 */
  function flushPlayerState() {
    if (_persistDebounceTimer) {
      clearTimeout(_persistDebounceTimer)
      _persistDebounceTimer = null
    }
    persistTrackResumePosition(
      currentTrack.value,
      currentRenderedPosition(),
      durationMs.value || currentTrack.value?.durationMs || 0,
      { emitSync: false },
    )
    try {
      const payload = persistedPlayerState()
      payload.savedAt = Date.now()
      localStorage.setItem(PLAYER_STATE_KEY, JSON.stringify(payload))
      try {
        localStorage.removeItem(PLAYER_PROGRESS_KEY)
      } catch { /* ignore */ }
      uiLog.info('state persisted', {
        queueSize: queue.value.length,
        queueIndex: queueIndex.value,
        trackId: currentTrack.value?.id,
        positionMs: currentRenderedPosition(),
      })
    } catch (fullStateError) {
      try {
        const compactState = persistedPlayerState(true)
        localStorage.setItem(PLAYER_STATE_KEY, JSON.stringify(compactState))
        uiLog.warn('full queue persistence failed, compact state saved:', {
          queueSize: queue.value.length,
          trackId: currentTrack.value?.id,
          error: fullStateError,
        })
      } catch (compactStateError) {
        uiLog.error('state persistence failed:', {
          fullStateError,
          compactStateError,
        })
      }
    }
  }

  /** 保存播放器状态到 localStorage（250ms debounce） */
  function savePlayerState() {
    if (_persistDebounceTimer) clearTimeout(_persistDebounceTimer)
    _persistDebounceTimer = setTimeout(() => {
      flushPlayerState()
    }, PERSIST_DEBOUNCE_MS)
  }

  /** 从 localStorage 恢复播放器状态（store 初始化时调用，不自动播放） */
  function loadPlayerState() {
    try {
      hasPlaybackSession.value = false
      const raw = localStorage.getItem(PLAYER_STATE_KEY)
      if (!raw) return
      const state = JSON.parse(raw)
      const settings = useSettingsStore()

      const canRestore = (track: TrackInfo) => !!track.id && (!!track.audioUrl || !track.id.startsWith('local:'))
      const restored = restorePersistedPlaybackQueue(
        state.queue,
        state.queueIndex,
        state.hasPlaybackSession,
        state.currentTrackId,
        state.currentTrackPlaylistKey,
        normalizeTrack,
        canRestore,
        state.currentTrackCid,
      )
      const rawToRestored = buildRawToRestoredIndexMap(state.queue, normalizeTrack, canRestore)
      queue.value = restored.queue
      queueIndex.value = restored.queueIndex
      currentTrack.value = restored.currentTrack
      _needsReload = restored.hasPlaybackSession
      // 恢复的是可见播放上下文；音频后端会在用户再次点击播放时装载
      hasPlaybackSession.value = restored.hasPlaybackSession

      sourceKey = typeof state.sourceKey === 'string' ? state.sourceKey : ''
      manualNext = remapPersistedIndices(state.manualNext, rawToRestored, queue.value.length, queueIndex.value)
      biliGroupMeta = new Array(queue.value.length).fill(undefined)
      if (Array.isArray(state.biliGroups) && state.biliGroups.length > 0) {
        for (const rawGroup of state.biliGroups) {
          if (!rawGroup || typeof rawGroup.groupId !== 'string') continue
          const indices = remapPersistedIndices(rawGroup.indices, rawToRestored, queue.value.length)
          if (indices.length === 0) continue
          const meta: QueueBiliGroupMeta = {
            groupId: rawGroup.groupId,
            complete: !!rawGroup.complete,
            edited: !!rawGroup.edited,
          }
          for (const idx of indices) biliGroupMeta[idx] = meta
        }
      } else {
        initBiliGroupMetaForQueue(queue.value)
      }

      if (settings.keepProgress) {
        let restoredPos = typeof state.positionMs === 'number' ? state.positionMs : null
        try {
          const progressRaw = localStorage.getItem(PLAYER_PROGRESS_KEY)
          if (progressRaw && currentTrack.value) {
            const progress = JSON.parse(progressRaw)
            const stateSavedAt = typeof state.savedAt === 'number' ? state.savedAt : 0
            const currentIdentityKey = trackPlaybackIdentityKey(currentTrack.value)
            const matchesTrack = typeof progress?.trackKey === 'string' && progress.trackKey
              ? progress.trackKey === currentIdentityKey
              : progress?.trackId === currentTrack.value.id
            if (
              progress
              && matchesTrack
              && typeof progress.positionMs === 'number'
              && Number.isFinite(progress.positionMs)
              && (typeof progress.updatedAt !== 'number' || progress.updatedAt >= stateSavedAt)
            ) {
              restoredPos = progress.positionMs
            }
          }
        } catch { /* ignore corrupted progress cache */ }
        if (restoredPos !== null) {
          setRenderedPosition(restoredPos)
        }
      }

      if (settings.keepPlaybackMode) {
        if (state.repeatMode && ['off', 'all', 'one'].includes(state.repeatMode)) {
          repeatMode.value = state.repeatMode
        }
        if (typeof state.shuffleEnabled === 'boolean') {
          shuffleEnabled.value = state.shuffleEnabled
          if (state.shuffleEnabled && repeatMode.value === 'one') {
            repeatMode.value = 'off'
          }
          if (state.shuffleEnabled && queue.value.length > 1) {
            const hasSavedShuffle = Array.isArray(state.shuffleBag)
              || Array.isArray(state.shuffleHistory)
              || Array.isArray(state.shuffleFuture)
            if (hasSavedShuffle) {
              shuffleHistory = remapPersistedIndices(state.shuffleHistory, rawToRestored, queue.value.length, queueIndex.value)
              shuffleFuture = remapPersistedIndices(state.shuffleFuture, rawToRestored, queue.value.length, queueIndex.value)
              const manualSet = new Set(manualNext)
              shuffleBag = remapPersistedIndices(state.shuffleBag, rawToRestored, queue.value.length, queueIndex.value)
                .filter(i => !manualSet.has(i))
            } else {
              rebuildShuffleBag()
            }
          }
        }
      }

      // 恢复 durationMs 以便 UI 显示进度条
      if (currentTrack.value && currentTrack.value.durationMs > 0) {
        durationMs.value = currentTrack.value.durationMs
      }
      uiLog.info('state restored', {
        queueSize: queue.value.length,
        queueIndex: queueIndex.value,
        trackId: currentTrack.value?.id,
        positionMs: positionMs.value,
        miniPlayerVisible: hasPlaybackSession.value,
      })
    } catch (error) {
      uiLog.warn('state restore failed:', error)
    }
  }

  /** 节流保存进度（每 15s，仅写轻量进度键，避免周期性整份序列化大队列） */
  function maybePersistProgress() {
    const now = Date.now()
    if (now - _progressPersistTime >= PROGRESS_PERSIST_INTERVAL_MS) {
      _progressPersistTime = now
      const track = currentTrack.value
      const posMs = currentRenderedPosition()
      const settings = useSettingsStore()
      if (settings.keepProgress && track?.id) {
        try {
          localStorage.setItem(
            PLAYER_PROGRESS_KEY,
            JSON.stringify({
              trackId: track.id,
              trackKey: trackPlaybackIdentityKey(track),
              positionMs: posMs,
              updatedAt: now,
            }),
          )
        } catch { /* ignore quota */ }
      }
      persistTrackResumePosition(
        track,
        posMs,
        durationMs.value || track?.durationMs || 0,
        { periodic: true },
      )
    }
  }

  // Shuffle 三栈辅助函数
  function resetShuffleOrder() {
    shuffleHistory = []
    shuffleFuture = []
    if (shuffleEnabled.value) rebuildShuffleBag()
    else shuffleBag = []
  }

  /** Fisher-Yates 洗牌重建 shuffleBag，排除当前索引及手动指定的下一首 */
  function rebuildShuffleBag() {
    cleanManualNext()
    const excluded = new Set(manualNext)
    shuffleBag = []
    for (let i = 0; i < queue.value.length; i++) {
      if (i !== queueIndex.value && !excluded.has(i)) shuffleBag.push(i)
    }
    for (let i = shuffleBag.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [shuffleBag[i], shuffleBag[j]] = [shuffleBag[j], shuffleBag[i]]
    }
  }

  /** 队列插入后更新手动优先及 shuffle 索引 */
  function shiftIndicesForInsert(insertIdx: number, count = 1, addToShuffleBag = true) {
    const shift = (i: number) => i >= insertIdx ? i + count : i
    manualNext = manualNext.map(shift)
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.map(shift)
      shuffleHistory = shuffleHistory.map(shift)
      shuffleFuture = shuffleFuture.map(shift)
      if (addToShuffleBag) {
        for (let i = 0; i < count; i++) shuffleBag.push(insertIdx + i)
      }
    }
  }

  /** 队列移除后更新手动优先及 shuffle 索引 */
  function shiftIndicesForRemove(removeIdx: number) {
    manualNext = manualNext.filter(i => i !== removeIdx).map(i => i > removeIdx ? i - 1 : i)
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.filter(i => i !== removeIdx).map(i => i > removeIdx ? i - 1 : i)
      shuffleHistory = shuffleHistory.filter(i => i !== removeIdx).map(i => i > removeIdx ? i - 1 : i)
      shuffleFuture = shuffleFuture.filter(i => i !== removeIdx).map(i => i > removeIdx ? i - 1 : i)
    }
  }

  // URL 预热
  function playbackSourceSettings(): PlaybackSourceSettings {
    return {
      neteaseQuality: settings.neteaseQuality,
      qqMusicQuality: settings.qqMusicQuality,
      biliQuality: settings.biliQuality,
      youtubeQuality: settings.youtubeQuality,
    }
  }

  function playbackDemandKey(track: TrackInfo | null): string | null {
    if (!track || !isRemotePlaybackTrack(track)) return null
    return playbackPrefetchCacheId(track, playbackSourceSettings())
  }

  function replacePlaybackDemand(track: TrackInfo | null): void {
    playbackPrefetchManager.replacePlaybackDemand(playbackDemandKey(track))
  }

  function nextPrefetchTracks(): TrackInfo[] {
    if (!queue.value.length) return []

    const firstIndex = resolveNextTrackIndex(false)
    if (firstIndex < 0) return []

    const tracks: TrackInfo[] = []
    const maxWindow = getPlaybackSourceKindForPrefetch(queue.value[firstIndex]) === 'youtube'
      ? 6
      : 1
    let index = firstIndex
    for (let count = 0; count < maxWindow; count += 1) {
      const track = queue.value[index]
      if (track && isRemotePlaybackTrack(track)) tracks.push(track)
      if (maxWindow === 1) break
      index += 1
      if (index >= queue.value.length) {
        if (repeatMode.value !== 'all') break
        index = 0
      }
      if (index === queueIndex.value) break
    }
    return tracks
  }

  function getPlaybackSourceKindForPrefetch(track?: TrackInfo): string | null {
    return track ? getPlaybackSourceKind(track) : null
  }

  /** 预热后续曲目的解析结果，当前播放需求始终拥有优先级 */
  function maybePrefetchNext() {
    const tracks = nextPrefetchTracks()
    if (tracks.length === 0) return

    playbackPrefetchManager.prefetchWindow(
      tracks,
      playbackSourceSettings(),
      playbackUrlResolver,
    )
  }

  function prefetchPlaybackTracks(tracks: readonly TrackInfo[]) {
    const candidates = initialPlaybackPrefetchWindow(tracks)
      .filter(track => isRemotePlaybackTrack(track))
    if (candidates.length === 0) return
    playbackPrefetchManager.prefetchWindow(
      // Bilibili resolution writes the first CID and part title back to its input.
      // Browsing a list must not turn a whole video into an explicit P1 selection.
      candidates.map(track => ({
        ...track,
        syncPayload: track.syncPayload && { ...track.syncPayload },
      })),
      playbackSourceSettings(),
      playbackUrlResolver,
    )
  }

  async function resolvePlaybackUrl(
    track: TrackInfo,
    forceRefresh = false,
    qualityOverride?: string,
  ): Promise<PlaybackResolution> {
    return resolvePlaybackResult(track, playbackSourceSettings(), {
      forceRefresh,
      qualityOverride,
      requestGeneration: playbackRequestToken,
    })
  }

  function takePrefetchedPlaybackUrl(track: TrackInfo): ResolvedPlaybackSource | null {
    return playbackPrefetchManager.take(track, playbackSourceSettings())
  }

  function schedulePlaybackStartupWatchdog(
    token: number,
    track: TrackInfo,
    startPositionMs: number,
    commandSource: PlaybackCommandSource,
  ): void {
    if (!isRemotePlaybackTrack(track)) return
    const sourceKind = getPlaybackSourceKind(track)
    const timeoutMs = sourceKind === 'youtube'
      ? STARTUP_WATCHDOG_YOUTUBE_MS
      : STARTUP_WATCHDOG_REMOTE_MS
    playbackStartupWatchdog.schedule({
      timeoutMs,
      startPositionMs,
      getPositionMs: () => positionMs.value,
      isActive: () => token === playbackRequestToken
        && currentTrack.value?.id === track.id
        && isPlaying.value
        && !isLoadingAudio.value,
      onStall: () => {
        if (token !== playbackRequestToken) return
        if (startupRecoveryAttempts >= MAX_STARTUP_RECOVERY_ATTEMPTS) {
          playbackStartupWatchdog.cancel()
          consecutivePlayFailures += 1
          _isAutoSkipping = true
          void next(true, commandSource).finally(() => {
            _isAutoSkipping = false
          })
          return
        }
        startupRecoveryAttempts += 1
        const resumePositionMs = currentRenderedPosition()
        void play(track, commandSource, resumePositionMs, true)
      },
    })
  }

  function commitBackendPosition(nextPositionMs: number, nextDurationMs?: number, forceRendered = false) {
    const safeDurationMs = nextDurationMs || durationMs.value || currentTrack.value?.durationMs || 0
    const safePositionMs = safeDurationMs > 0
      ? Math.min(Math.max(0, nextPositionMs), safeDurationMs)
      : Math.max(0, nextPositionMs)

    if (typeof nextDurationMs === 'number' && nextDurationMs > 0) {
      durationMs.value = nextDurationMs
    }

    const renderedMs = clampPlaybackPosition(_interpRenderedMs)
    // 后端位置比渲染值回退超过 30s 视为时钟跳变（睡眠唤醒后 performance.now 大跳
    // 把渲染值冲到曲末），此时必须强制重锚而非忽略，否则进度永久卡死
    const isClockJump = _interpIsPlaying && !forceRendered
      && renderedMs - safePositionMs > CLOCK_JUMP_BACKWARD_MS
    // 倍速播放时后端时钟与插值都应按速度前进；仍拒绝明显回跳
    if (_interpIsPlaying && !forceRendered && !isClockJump
      && safePositionMs < renderedMs - POSITION_BACKWARD_TOLERANCE_MS) {
      // 仅忽略回跳，不把锚点锁死在旧渲染值（否则倍速歌词会落后）
      return
    }

    positionMs.value = safePositionMs
    _interpAnchorMs = safePositionMs
    _interpAnchorTime = performance.now()
    _interpDurationMs = Math.max(durationMs.value || _interpDurationMs, safePositionMs)
    // 播放中也允许后端时钟校准插值，保证歌词与倍速同步
    if (!_interpIsPlaying || forceRendered || isClockJump || Math.abs(safePositionMs - renderedMs) > 80) {
      _interpRenderedMs = safePositionMs
      interpolatedPositionMs.value = safePositionMs
    }
    // 播放中位置事件到达即确保插值循环在跑（停表后的兜底重启点）
    if (_interpIsPlaying) _startInterpolationLoop()
  }

  function clampPlaybackPosition(position: number, durationOverride?: number): number {
    const safeDurationMs = durationOverride && durationOverride > 0
      ? durationOverride
      : durationMs.value || currentTrack.value?.durationMs || _interpDurationMs || 0
    const safePositionMs = Number.isFinite(position) ? Math.max(0, Math.round(position)) : 0
    return safeDurationMs > 0 ? Math.min(safePositionMs, safeDurationMs) : safePositionMs
  }

  function clearPauseGuard(): void {
    pauseFrozenMs = null
    pauseGuardUntil = 0
  }

  function armPendingSeek(targetMs: number): void {
    const now = Date.now()
    pendingSeek = {
      targetMs,
      issuedAt: now,
      expiresAt: now + SEEK_SETTLE_TIMEOUT_MS,
    }
    seekGuardUntil = now + SEEK_EVENT_GUARD_MS
    // 停表状态下发起 seek 也要恢复插值循环，等待后端确认
    _startInterpolationLoop()
  }

  function currentRenderedPosition(): number {
    return clampPlaybackPosition(_interpRenderedMs || interpolatedPositionMs.value || positionMs.value)
  }

  function setRenderedPosition(position: number, durationOverride?: number): number {
    const safePositionMs = clampPlaybackPosition(position, durationOverride)
    positionMs.value = safePositionMs
    _interpAnchorMs = safePositionMs
    _interpAnchorTime = performance.now()
    _interpRenderedMs = safePositionMs
    _interpDurationMs = Math.max(
      durationOverride || durationMs.value || currentTrack.value?.durationMs || _interpDurationMs,
      safePositionMs,
    )
    interpolatedPositionMs.value = safePositionMs
    return safePositionMs
  }

  function markOptimisticSeek(
    targetMs: number,
    commandSource: PlaybackCommandSource,
    options: { bumpSeq?: boolean; durationMs?: number } = {},
  ): number {
    const safeTargetMs = setRenderedPosition(targetMs, options.durationMs)
    lastSeekCommand.value = {
      seq: options.bumpSeq === false ? lastSeekCommand.value.seq : lastSeekCommand.value.seq + 1,
      positionMs: safeTargetMs,
      source: commandSource,
      requestGeneration: playbackRequestToken,
    }
    lastSeekedMs = safeTargetMs
    clearPauseGuard()
    armPendingSeek(safeTargetMs)
    return safeTargetMs
  }

  function freezeRenderedPosition(): number {
    const frozenMs = setRenderedPosition(currentRenderedPosition())
    pauseFrozenMs = frozenMs
    pauseGuardUntil = Date.now() + PAUSE_EVENT_GUARD_MS
    return frozenMs
  }

  function startInterpolationFromRenderedPosition(): void {
    const startMs = setRenderedPosition(currentRenderedPosition())
    _interpAnchorMs = startMs
    _interpAnchorTime = performance.now()
    _interpRenderedMs = startMs
    _interpSpeed = effectivePlaybackSpeed()
    _interpIsPlaying = true
    clearPauseGuard()
    // 从暂停停表状态恢复播放时重启插值循环
    _startInterpolationLoop()
  }

  function normalizePositionAfterPause(nextPositionMs: number): number | null {
    if (pauseFrozenMs === null) return nextPositionMs

    const now = Date.now()
    if (now >= pauseGuardUntil) {
      clearPauseGuard()
      return nextPositionMs
    }

    if (nextPositionMs < pauseFrozenMs - PAUSE_BACKWARD_TOLERANCE_MS) {
      return null
    }

    return pauseFrozenMs
  }

  function shouldAcceptPositionAfterSeek(nextPositionMs: number, nextDurationMs?: number): boolean {
    if (!pendingSeek) return true

    const now = Date.now()
    if (now >= pendingSeek.expiresAt) {
      pendingSeek.expiresAt = now + SEEK_SETTLE_TIMEOUT_MS
      seekGuardUntil = 0
    }

    const elapsedMs = Math.max(0, now - pendingSeek.issuedAt)
    const speed = _interpIsPlaying ? Math.max(0.25, effectivePlaybackSpeed() || _interpSpeed || 1) : 0
    const durationLimit = nextDurationMs || durationMs.value || currentTrack.value?.durationMs || 0
    const lowerBound = Math.max(0, pendingSeek.targetMs - SEEK_BACKWARD_TOLERANCE_MS)
    const upperCandidate = pendingSeek.targetMs + elapsedMs * speed + SEEK_FORWARD_TOLERANCE_MS
    const upperBound = durationLimit > 0 ? Math.min(durationLimit, upperCandidate) : upperCandidate
    const accepted = nextPositionMs >= lowerBound && nextPositionMs <= upperBound
    if (accepted) {
      pendingSeek = null
      seekGuardUntil = 0
    }
    return accepted
  }

  /** 按需启动 rAF 插值循环：暂停且无待确认 seek 时自动停表，状态恢复时重启 */
  function _startInterpolationLoop() {
    if (_interpLoopStarted) return
    _interpLoopStarted = true

    let lastPublish = 0
    function tick() {
      // 空闲（未播放且无 pendingSeek）时渲染一次最终位置后停表，避免常驻逐帧唤醒
      if (!_interpIsPlaying && !pendingSeek) {
        interpolatedPositionMs.value = Math.round(_interpRenderedMs)
        _interpLoopStarted = false
        return
      }
      requestAnimationFrame(tick)

      // seek 等待后端确认期间冻结进度条，避免「seek 完成仍空转」
      if (pendingSeek) {
        interpolatedPositionMs.value = Math.round(pendingSeek.targetMs)
        _interpRenderedMs = pendingSeek.targetMs
        _interpAnchorMs = pendingSeek.targetMs
        _interpAnchorTime = performance.now()
        return
      }

      const now = performance.now()
      const elapsed = (now - _interpAnchorTime) * _interpSpeed
      const predicted = _interpAnchorMs + elapsed
      const clamped = Math.max(0, Math.min(predicted, _interpDurationMs))

      // 普通进度同步不允许把 UI 时间轴拉回，真正回跳只走 seek
      if (clamped >= _interpRenderedMs - 24) {
        _interpRenderedMs = Math.max(_interpRenderedMs, clamped)
      }

      // Keep the internal clock precise without rerendering both playback surfaces at monitor Hz.
      if (now - lastPublish >= 60 || clamped === _interpDurationMs) {
        lastPublish = now
        interpolatedPositionMs.value = Math.round(_interpRenderedMs)
      }
    }

    requestAnimationFrame(tick)
  }

  function initEvents() {
    if (eventsInitialized) return
    eventsInitialized = true
    _startInterpolationLoop()

    // 监听后端播放位置更新
    listen<{
      positionMs: number
      durationMs: number
      requestGeneration: number
    }>('player:position', (e) => {
      if (e.payload.requestGeneration !== playbackRequestToken) return
      if (e.payload.requestGeneration === lastEndedGeneration) return
      // seek 后时间窗口内忽略旧位置事件
      if (Date.now() < seekGuardUntil) return
      if (!shouldAcceptPositionAfterSeek(e.payload.positionMs, e.payload.durationMs)) return
      const normalizedPositionMs = normalizePositionAfterPause(e.payload.positionMs)
      if (normalizedPositionMs === null) return
      commitBackendPosition(normalizedPositionMs, e.payload.durationMs)

      // 节流保存播放进度（每 15s）
      if (_interpIsPlaying) {
        maybePersistProgress()
        // 长曲目（如古典乐章）起播时预热的下一首 URL 可能在曲终前过期，在临近尾声时再预热一次
        if (
          e.payload.durationMs > NEAR_END_PREFETCH_WINDOW_MS * 2
          && e.payload.durationMs - normalizedPositionMs <= NEAR_END_PREFETCH_WINDOW_MS
          && _nearEndPrefetchToken !== playbackRequestToken
        ) {
          _nearEndPrefetchToken = playbackRequestToken
          maybePrefetchNext()
        }
      }
    })

    listen<{ level: number; beat: number }>('player:audio-level', (e) => {
      audioLevel.value = e.payload.level
      beatImpulse.value = e.payload.beat
    })

    // 监听播放完成（对齐 Android handleTrackEnded）
    listen<{ requestGeneration: number }>('player:track-ended', (e) => {
      if (e.payload.requestGeneration !== playbackRequestToken) return
      // 同一 BV 的不同分 P 共用曲目 ID，只对同一次播放去重。
      if (lastEndedGeneration === e.payload.requestGeneration) return
      lastEndedGeneration = e.payload.requestGeneration
      handleTrackEnded()
    })

    // 曲中断流: 后端发 stalled 而非 track-ended, 从当前位置重试当前曲, 超限再跳（PB-02）
    listen<{ positionMs: number; requestGeneration: number }>('player:playback-stalled', (e) => {
      if (e.payload.requestGeneration !== playbackRequestToken) return
      const track = currentTrack.value
      if (!track || _stallRecovering) return
      const resumeAt = Math.max(0, Math.round(e.payload.positionMs))
      const trackKey = trackPlaybackIdentityKey(track)
      if (trackKey === _stallRecoveryTrackKey && Math.abs(resumeAt - _stallRecoveryPosMs) <= 5000) {
        _stallRecoveryCount += 1
      } else {
        _stallRecoveryTrackKey = trackKey
        _stallRecoveryPosMs = resumeAt
        _stallRecoveryCount = 1
      }
      if (_stallRecoveryCount > MAX_STALL_RECOVERIES_AT_SAME_SPOT) {
        log.warn('playback-stalled recovery cap reached:', { trackKey, resumeAt, count: _stallRecoveryCount })
        _stallRecoveryCount = 0
        if (!_isAutoSkipping) {
          _isAutoSkipping = true
          void next(true, 'local').finally(() => { _isAutoSkipping = false })
        }
        return
      }
      _stallRecovering = true
      void play(track, 'local', resumeAt, true)
        .catch(() => {
          if (!_isAutoSkipping) {
            _isAutoSkipping = true
            void next(true, 'local').finally(() => { _isAutoSkipping = false })
          }
        })
        .finally(() => { _stallRecovering = false })
    })

    initMediaCommands()
  }

  // AppKit's Playback menu can be used before the first play() call, e.g. on a
  // paused/restored queue. Attach once without starting the interpolation loop.
  let mediaCommandsInitialized = false
  function initMediaCommands() {
    if (mediaCommandsInitialized) return
    mediaCommandsInitialized = true
    listen('media:play', () => {
      if (currentTrack.value) void resume()
    })

    listen('media:pause', () => {
      void pause()
    })

    listen('media:toggle', () => {
      if (currentTrack.value) void togglePlayPause()
    })

    listen('media:next', () => {
      next()
    })

    listen('media:previous', () => {
      previous()
    })

    if (typeof window !== 'undefined') {
      window.addEventListener('online', () => {
        if (!_pendingResumeOnOnline) return
        _pendingResumeOnOnline = false
        if (currentTrack.value && !isPlaying.value && !isLoadingAudio.value) {
          void play(currentTrack.value, 'local', currentRenderedPosition(), true)
        }
      })
    }

    listen<{ positionMs: number }>('media:seek-requested', (e) => {
      void seekTo(e.payload.positionMs)
    })
  }

  function applySingleBiliEvidenceToTrack(
    target: TrackInfo | null | undefined,
    bvid: string,
    evidence: ObservedBiliEvidence,
  ): boolean {
    if (!target || extractTrackBvid(target) !== bvid) return false
    const repairedTitle = singleBiliTitleFromEvidence(target, evidence)
    if (!repairedTitle) return false
    let changed = false
    if (target.title !== repairedTitle) {
      target.title = repairedTitle
      changed = true
    }
    const existingSub = typeof target.syncPayload?.submissionTitle === 'string'
      ? target.syncPayload.submissionTitle.trim()
      : ''
    if (existingSub !== repairedTitle) {
      target.syncPayload = { ...target.syncPayload, submissionTitle: repairedTitle }
      changed = true
    }
    const onlyCid = evidence.pages?.[0]?.cid
    if (onlyCid && onlyCid > 0) {
      const currentCid = extractTrackCid(target)
      if (!currentCid) {
        target.album = `Bilibili|${onlyCid}|${bvid}|${repairedTitle}`
        target.syncPayload = { ...target.syncPayload, bvid, subAudioId: String(onlyCid) }
        changed = true
      } else if (!extractExplicitVideoTitle(target)) {
        target.album = `Bilibili|${currentCid}|${bvid}|${repairedTitle}`
        changed = true
      }
    }
    return changed
  }

  function repairSingleBiliTracks(bvid: string, evidence: ObservedBiliEvidence) {
    if (!evidence.pages || evidence.pages.length !== 1) return
    let anyChanged = false
    let currentChanged = false
    for (const item of queue.value) {
      if (applySingleBiliEvidenceToTrack(item, bvid, evidence)) {
        anyChanged = true
        if (item === currentTrack.value) currentChanged = true
      }
    }
    if (currentTrack.value && applySingleBiliEvidenceToTrack(currentTrack.value, bvid, evidence)) {
      anyChanged = true
      currentChanged = true
    }
    if (currentChanged && currentTrack.value) {
      const cur = currentTrack.value
      void invoke('update_media_metadata', {
        id: cur.id,
        title: cur.title,
        artist: cur.artist,
        album: cur.album || '',
        coverUrl: cur.coverUrl || null,
        durationMs: cur.durationMs || 0,
      }).catch(() => {})
    }
    if (anyChanged) {
      savePlayerState()
    }
  }

  registerObservedBiliListener(repairSingleBiliTracks)

  let queueRevision = 0
  async function autoExpandBiliParts(track: TrackInfo, token: number) {
    const revision = queueRevision
    const bvid = extractTrackBvid(track)
    if (!bvid) return
    const pages = await fetchBiliVideoPages(bvid)
    if (token !== playbackRequestToken) return
    if (revision !== queueRevision) return
    if (pages.length === 1) {
      const observed = getObservedBiliEvidence(bvid)
      if (observed) repairSingleBiliTracks(bvid, observed)
      return
    }
    if (pages.length <= 1) return

    const index = queueIndex.value
    if (!isSameTrackIdentity(queue.value[index], track)) return
    const existingMeta = biliGroupMeta[index]
    if (existingMeta?.complete || existingMeta?.edited) return

    let sliceStart = index
    let sliceEnd = index + 1
    while (sliceStart > 0 && extractTrackBvid(queue.value[sliceStart - 1]) === bvid && biliGroupMeta[sliceStart - 1]?.groupId === existingMeta?.groupId) {
      sliceStart -= 1
    }
    while (sliceEnd < queue.value.length && extractTrackBvid(queue.value[sliceEnd]) === bvid && biliGroupMeta[sliceEnd]?.groupId === existingMeta?.groupId) {
      sliceEnd += 1
    }
    const merged = expandBiliQueue(queue.value.slice(sliceStart, sliceEnd), index - sliceStart, bvid, pages)
    if (!merged) return
    const { part, remap } = merged
    const update = (target: TrackInfo) => {
      if (!target.title || target.title === extractVideoTitle(target)) target.title = part.title
      if (!extractTrackCid(target)) {
        target.album = part.album
        target.syncPayload = { ...target.syncPayload, ...part.syncPayload }
      }
      if (part.durationMs > 0 && (!target.durationMs || target.durationMs > part.durationMs * 2 || target.durationMs > 3600000)) {
        target.durationMs = part.durationMs
        durationMs.value = part.durationMs
      }
    }
    update(merged.tracks[merged.current])
    update(track)
    const oldSliceLen = sliceEnd - sliceStart
    const groupMeta = createBiliGroupMeta(bvid, true, false)
    if (merged.added.length || remap.size !== oldSliceLen) {
      const delta = merged.tracks.length - oldSliceLen
      const shiftIndex = (i: number): number[] => {
        if (i < sliceStart) return [i]
        if (i >= sliceEnd) return [i + delta]
        const mapped = remap.get(i - sliceStart)
        return mapped !== undefined ? [sliceStart + mapped] : []
      }
      manualNext = manualNext.flatMap(shiftIndex)
      if (shuffleEnabled.value) {
        shuffleBag = shuffleBag.flatMap(shiftIndex)
        shuffleHistory = shuffleHistory.flatMap(shiftIndex)
        shuffleFuture = shuffleFuture.flatMap(shiftIndex)
        for (const i of merged.added) {
          if (i > merged.current) shuffleFuture.unshift(sliceStart + i)
          else if (i < merged.current) shuffleBag.push(sliceStart + i)
        }
      }
      queue.value = [
        ...queue.value.slice(0, sliceStart),
        ...merged.tracks,
        ...queue.value.slice(sliceEnd),
      ]
      biliGroupMeta = [
        ...biliGroupMeta.slice(0, sliceStart),
        ...merged.tracks.map(() => groupMeta),
        ...biliGroupMeta.slice(sliceEnd),
      ]
      queueIndex.value = sliceStart + merged.current
    } else {
      for (let i = sliceStart; i < sliceEnd; i += 1) {
        biliGroupMeta[i] = groupMeta
      }
    }
    savePlayerState()
  }

  async function play(
    track: TrackInfo,
    commandSource: PlaybackCommandSource = 'local',
    startPositionMs = 0,
    forceResolve = false,
    allowRememberedPosition = true,
    expandParts = false,
  ) {
    initEvents()
    markCommandSource(commandSource)
    if (!_isAutoSkipping && !_isAutoAdvancing) {
      manualPlaybackIntent++
    }
    const token = ++playbackRequestToken
    const requestStarted = performance.now()
    tracePlaybackUi(
      'store_play_enter',
      track,
      `command=${commandSource}, startMs=${Math.max(0, Math.round(startPositionMs))}, force=${forceResolve}`,
      token,
    )
    const previousTrack = currentTrack.value
    const isSwitchingTrack = !!previousTrack && !isSameTrackIdentity(previousTrack, track)
    const wasPlayingBeforeSwitch = isPlaying.value
    const hadPlaybackSessionBeforeRequest = hasPlaybackSession.value
    const settings = useSettingsStore()
    const fadeInDurationMs = ClassicalLowPower.enabled ? 0 : Math.max(0, Math.round(settings.fadeInDuration))
    const fadeOutDurationMs = Math.max(0, Math.round(settings.fadeOutDuration))
    const overlapFadeInDurationMs = !ClassicalLowPower.enabled && settings.crossfadeNext
      ? Math.max(0, Math.round(settings.crossfadeInDuration))
      : fadeInDurationMs
    const overlapFadeOutDurationMs = !ClassicalLowPower.enabled && settings.crossfadeNext
      ? Math.max(0, Math.round(settings.crossfadeOutDuration))
      : fadeOutDurationMs
    const useOverlapCrossfade = wasPlayingBeforeSwitch && isSwitchingTrack
      && !ClassicalLowPower.enabled
      && (settings.crossfadeNext || settings.crossfade)
      && overlapFadeOutDurationMs > 0
      && overlapFadeInDurationMs > 0
    const useTrackSwitchFadeIn = !ClassicalLowPower.enabled && settings.fadeIn
      && wasPlayingBeforeSwitch
      && isSwitchingTrack
      && !useOverlapCrossfade
      && fadeInDurationMs > 0
    const stopPrevious = !useOverlapCrossfade && isSwitchingTrack
    const claimStarted = performance.now()
    void invoke<void>('begin_playback_request', {
      requestGeneration: token,
      trackId: track.id,
      source: getPlaybackSourceKind(track) || track.source || 'local',
      hasCover: !!getTrackCoverUrl(track),
      hasAudioUrl: !!track.audioUrl,
      hasSyncPayload: !!track.syncPayload,
      stopPrevious,
    }).then(() => {
      if (token !== playbackRequestToken) return
      tracePlaybackUi(
        'backend_request_claimed',
        track,
        `invokeMs=${Math.round(performance.now() - claimStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
        token,
      )
    }).catch((error) => {
      if (token === playbackRequestToken) {
        log.warn('playback request preclaim failed:', error)
      }
    })
    replacePlaybackDemand(track)
    playbackStartupWatchdog.cancel()
    if (isSwitchingTrack && previousTrack) {
      persistTrackResumePosition(
        previousTrack,
        currentRenderedPosition(),
        durationMs.value || previousTrack.durationMs || 0,
      )
    }
    // 直链只在本次请求确认有效时共享，切歌或强制刷新先清掉旧 URL
    currentStreamUrl.value = !forceResolve && isDirectStreamUrl(track.audioUrl)
      ? track.audioUrl.trim()
      : null
    let trackCommitted = false
    const explicitPosition = startPositionMs > 0 && !allowRememberedPosition
    const effectiveStartPositionMs = explicitPosition || startPositionMs > 1000
      ? startPositionMs
      : (allowRememberedPosition && commandSource === 'local'
        ? resolveRememberedResumePosition(track)
        : 0)
    const usedRememberedResume = !(startPositionMs > 1000) && effectiveStartPositionMs > 1000
    let requestedStartMs = explicitPosition || effectiveStartPositionMs > 1000
      ? track.durationMs > 0
        ? clampPlaybackPosition(effectiveStartPositionMs, track.durationMs)
        : Math.max(0, Math.round(effectiveStartPositionMs))
      : 0
    const useInitialFadeIn = !ClassicalLowPower.enabled && settings.fadeIn
      && !wasPlayingBeforeSwitch
      && fadeInDurationMs > 0
      && requestedStartMs === 0
    const transitionFadeInMs = useTrackSwitchFadeIn || useInitialFadeIn
      ? fadeInDurationMs
      : overlapFadeInDurationMs
    const wantsCrossfade = useOverlapCrossfade || useTrackSwitchFadeIn || useInitialFadeIn
    const transitionFadeOutMs = useOverlapCrossfade ? overlapFadeOutDurationMs : 0
    let appliedLoadSeekSeq: number | null = null
    let appliedLoadPositionMs = 0

    if (requestedStartMs > 0) {
      markOptimisticSeek(requestedStartMs, commandSource, { durationMs: track.durationMs })
      deferredPlaybackSeek = {
        requestGeneration: token,
        positionMs: requestedStartMs,
        seekSeq: lastSeekCommand.value.seq,
      }
    } else {
      deferredPlaybackSeek = null
      pendingSeek = null
      seekGuardUntil = 0
      setRenderedPosition(0, track.durationMs)
    }

    function currentLoadStartPlan() {
      const start = resolvePlaybackLoadStart(
        token,
        requestedStartMs,
        deferredPlaybackSeek,
      )
      return {
        ...start,
        useCrossfade: wantsCrossfade && start.positionMs === 0,
      }
    }

    function markLoadStartApplied(start: { positionMs: number; seekSeq: number | null }) {
      appliedLoadPositionMs = start.positionMs
      if (start.seekSeq !== null) appliedLoadSeekSeq = start.seekSeq
    }

    function commitTrack() {
      if (trackCommitted) return
      currentTrack.value = track
      const exact = queue.value.indexOf(track)
      if (exact >= 0) queueIndex.value = exact
      else if (!isSameTrackIdentity(queue.value[queueIndex.value], track)) {
        queueIndex.value = resolvePlaybackQueueStartIndex(
          queue.value, track.id, track.playlistKey, extractTrackCid(track),
        )
      }
      // 手动点选队列中的分 P 也算已播放，不能再从手动下一首或随机池重复抽到它。
      manualNext = manualNext.filter(i => i !== queueIndex.value)
      if (shuffleEnabled.value) {
        shuffleFuture = shuffleFuture.filter(i => i !== queueIndex.value)
        const pending = shuffleBag.indexOf(queueIndex.value)
        if (pending >= 0) shuffleBag.splice(pending, 1)
      }
      // 推送元数据到后端镜像, 供系统媒体会话(SMTC/MPRIS)展示标题/歌手/封面/时长（PB-01）
      void invoke('update_media_metadata', {
        id: track.id,
        title: track.title,
        artist: track.artist,
        album: track.album || '',
        coverUrl: track.coverUrl || null,
        durationMs: track.durationMs || 0,
      }).catch(() => {})
      trackCommitted = true
    }

    // 加入队列
    const trackBvid = extractTrackBvid(track)
    if (trackBvid) {
      const observed = getObservedBiliEvidence(trackBvid)
      if (observed) applySingleBiliEvidenceToTrack(track, trackBvid, observed)
    }
    if (!queue.value.some(t => isSameTrackIdentity(t, track))) {
      queue.value.push(track)
      biliGroupMeta.push(undefined)
    }
    // 当前选择代表用户的最新播放意图，必须在任何异步解析前提交
    commitTrack()
    if (!getTrackCoverUrl(track) && isRemotePlaybackTrack(track)) {
      void fetchPlatformTrackCoverUrl(track).then((resolvedCover) => {
        if (!resolvedCover) return
        let queueChanged = false
        queue.value = queue.value.map((item) => {
          if (isSameTrackIdentity(item, track) && !getTrackCoverUrl(item)) {
            queueChanged = true
            return { ...item, coverUrl: resolvedCover }
          }
          return item
        })
        if (currentTrack.value && isSameTrackIdentity(currentTrack.value, track) && !getTrackCoverUrl(currentTrack.value)) {
          currentTrack.value = { ...currentTrack.value, coverUrl: resolvedCover }
          void invoke('update_media_metadata', {
            id: currentTrack.value.id,
            title: currentTrack.value.title,
            artist: currentTrack.value.artist,
            album: currentTrack.value.album || '',
            coverUrl: resolvedCover,
            durationMs: durationMs.value || currentTrack.value.durationMs || 0,
          }).catch(() => {})
          queueChanged = true
        }
        useHistoryStore().patchTrackCover(track, resolvedCover)
        if (queueChanged) savePlayerState()
      })
    }
    isLoadingAudio.value = true
    hasPlaybackSession.value = true
    // 网络和解码尚未完成时也保存用户的最新播放意图
    savePlayerState()
    const work = expandParts ? extractTrackBvid(track) : null
    if (work && !biliGroupMeta[queueIndex.value]?.complete && !biliGroupMeta[queueIndex.value]?.edited) {
      void autoExpandBiliParts(track, token).catch(error => log.warn('Bili parts:', error))
    }
    // overlap-crossfade 切歌时旧会话仍在出声直到新会话淡入, 立即置 false 会让播放按钮
    // 闪示暂停态（PB-10）。此场景保持播放态, 仅非交叉淡入切歌才落 false
    if (!(useOverlapCrossfade && wasPlayingBeforeSwitch)) {
      isPlaying.value = false
      _interpIsPlaying = false
    }

    const perfPreIntentMs = consumePlaybackClickWaitMs(requestStarted)
    const perfSource = getPlaybackSourceKind(track) ?? (track.source || 'local')
    let perfPath = 'local'
    let perfCacheLookupMs = 0
    let perfResolveMs = 0
    let perfStreamStartMs = 0
    let perfRetries = 0
    let perfCandidateFallback = false
    let perfResumeFallback = false

    try {
      if (token !== playbackRequestToken) return

      let dur = 0
      let playedFromDownloadedFile = false
      let playedFromPlaybackCache = false
      playError.value = null
      audioInfo.value = null
      isPlayingFromDownload.value = false
      isPlayingFromCache.value = false

      const downloaded = useDownloadStore().getDownloadedTrack(downloadKey(track))
      if (downloaded?.filePath && isRemotePlaybackTrack(track)) {
        try {
          const startPlan = currentLoadStartPlan()
          const dlStarted = performance.now()
          dur = await playDownloadedFile(
            downloaded.filePath,
            downloaded.durationMs || track.durationMs,
            startPlan.useCrossfade,
            transitionFadeOutMs,
            transitionFadeInMs,
            token,
            startPlan.positionMs,
          )
          if (token !== playbackRequestToken) return
          perfStreamStartMs = Math.round(performance.now() - dlStarted)
          perfPath = 'download_cache'
          markLoadStartApplied(startPlan)
          playedFromDownloadedFile = true
          _currentLoadedFromDownloadPath = downloaded.filePath
          isPlayingFromDownload.value = true
        } catch (e) {
          if (token !== playbackRequestToken) return
          log.warn('downloaded file unavailable, falling back to online source:', e)
          _currentLoadedFromDownloadPath = null
          isPlayingFromDownload.value = false
        }
      }

      if (playedFromDownloadedFile) {
        void useTrackGainStore().activateTrack(track, {
          filePath: downloaded?.filePath ?? null,
        })
        // 本地下载：不展示 Local/download 占位；格式从扩展名推断，码率有则显示
        const ext = downloaded?.filePath
          ?.split(/[\\/]/)
          .pop()
          ?.split('.')
          .pop()
          ?.toLowerCase()
        const formatFromExt = ext && ext.length <= 5 ? ext : undefined
        audioInfo.value = {
          // 不写 codec: Local，避免进度条下出现 Local · download
          format: formatFromExt,
          // getPlaybackSourceKind 已覆盖远程源；仅当明确是 local 时回退
          source: getPlaybackSourceKind(track)
            ?? (track.source === 'local' ? 'local' : undefined),
          qualityKey: undefined,
        }
        lastUrlResolveTime = 0
      } else if (isRemotePlaybackTrack(track)) {
        _currentLoadedFromDownloadPath = null
        isPlayingFromDownload.value = false
        // 进入在线解析前默认非缓存; 命中缓存时会再置 true
        isPlayingFromCache.value = false
        let prefetchedResolution = takePrefetchedPlaybackUrl(track)
        const resolveInParallel = shouldResolvePlaybackSourceInParallel(
          hadPlaybackSessionBeforeRequest,
          !!prefetchedResolution,
        )
        const coldResolution = resolveInParallel
          ? resolvePlaybackUrl(track, forceResolve).catch((error): PlaybackResolution => ({
              type: 'failure',
              message: error instanceof Error ? error.message : String(error),
              retryable: true,
            }))
          : null
        const cacheCandidates = playbackCacheReadCandidates(track, playbackSourceSettings())
        tracePlaybackUi(
          'remote_pipeline_start',
          track,
          `cacheCandidates=${cacheCandidates.length}, prefetched=${!!prefetchedResolution}, parallelResolve=${resolveInParallel}`,
          token,
        )
        try {
          const startPlan = currentLoadStartPlan()
          const cacheLookupStarted = performance.now()
          tracePlaybackUi(
            'cache_lookup_start',
            track,
            `candidates=${cacheCandidates.length}, startMs=${startPlan.positionMs}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
            token,
          )
          const cached = await playCachedRemoteAudioCandidates(
            cacheCandidates,
            track.durationMs,
            startPlan.useCrossfade,
            transitionFadeOutMs,
            transitionFadeInMs,
            token,
            startPlan.positionMs,
          )
          if (token !== playbackRequestToken) return
          if (cached) {
            void useTrackGainStore().activateTrack(track, {
              cacheKeys: cacheCandidates.map(c => c.cacheKey),
            })
            markLoadStartApplied(startPlan)
            dur = cached.durationMs
            playedFromPlaybackCache = true
            isPlayingFromCache.value = true
            perfPath = 'offline_cache'
            perfCacheLookupMs = Math.round(performance.now() - cacheLookupStarted)
            audioInfo.value = {
              source: cached.source,
              qualityKey: cached.qualityKey,
              // 缓存命中也要展示纸面音质名 (最高/极高…), 不能只塞 raw key
              qualityLabel: qualityLabelFromKey(cached.source, cached.qualityKey),
              qualityOptions: qualityOptionsFromSource(cached.source),
            }
            tracePlaybackUi(
              'cache_lookup_hit',
              track,
              `quality=${cached.qualityKey}, durationMs=${cached.durationMs}, lookupMs=${Math.round(performance.now() - cacheLookupStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
              token,
            )
          } else {
            perfCacheLookupMs = Math.round(performance.now() - cacheLookupStarted)
            tracePlaybackUi(
              'cache_lookup_miss',
              track,
              `lookupMs=${Math.round(performance.now() - cacheLookupStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
              token,
            )
          }
        } catch (error) {
          if (token !== playbackRequestToken) return
          log.warn('persistent cache unavailable, resolving online source:', error)
        }

        if (!playedFromPlaybackCache) {
          let result = prefetchedResolution
          prefetchedResolution = null
          perfPath = result ? 'prefetch_hit' : 'network'
          if (!result) {
            const resolveStarted = performance.now()
            tracePlaybackUi(
              'source_resolve_wait',
              track,
              `parallel=${!!coldResolution}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
              token,
            )
            const resolution = await (coldResolution ?? resolvePlaybackUrl(track, forceResolve))
            perfResolveMs = Math.round(performance.now() - resolveStarted)
            tracePlaybackUi(
              'source_resolve_returned',
              track,
              `type=${resolution.type}, resolveMs=${Math.round(performance.now() - resolveStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
              token,
            )
            if (resolution.type !== 'success') {
              if (resolution.type === 'requires_login') {
                throw new Error(resolution.message || 'Playback requires login')
              }
              if (resolution.type === 'waiting_for_authoritative_stream') {
                throw new Error('Waiting for authoritative playback stream')
              }
              throw new Error(resolution.message)
            }
            result = resolution
          }
          tracePlaybackUi(
            'source_resolved',
            track,
            `quality=${result.qualityKey}, candidates=${result.candidateUrls?.length ?? 0}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
            token,
          )
          if (token !== playbackRequestToken) return

          const playResolvedSource = async (resolved: ResolvedPlaybackSource) => {
            let lastError: unknown = null
            const candidates = [resolved.url, ...resolved.candidateUrls]
              .filter((url, index, values) => values.indexOf(url) === index)
            for (const [candidateIndex, candidateUrl] of candidates.entries()) {
              if (token !== playbackRequestToken) return 0
              const candidateStarted = performance.now()
              try {
                const cacheWrite = playbackCacheWriteOptions(resolved, candidateIndex)
                  const startPlan = currentLoadStartPlan()
                  tracePlaybackUi(
                    'backend_stream_start',
                    track,
                    `candidate=${candidateIndex}, startMs=${startPlan.positionMs}, crossfade=${startPlan.useCrossfade}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
                    token,
                  )
                  const duration = await playRemoteUrl(
                  candidateUrl,
                  track.durationMs,
                  startPlan.useCrossfade,
                  transitionFadeOutMs,
                  transitionFadeInMs,
                  token,
                  startPlan.positionMs,
                  cacheWrite.cacheKey,
                  cacheWrite.expectedContentLength,
                  )
                  if (token === playbackRequestToken) currentStreamUrl.value = candidateUrl
                  markLoadStartApplied(startPlan)
                  perfStreamStartMs = Math.round(performance.now() - candidateStarted)
                  if (candidateIndex > 0) perfCandidateFallback = true
                  tracePlaybackUi(
                    'backend_stream_ready',
                    track,
                    `candidate=${candidateIndex}, durationMs=${duration}, candidateMs=${Math.round(performance.now() - candidateStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}`,
                    token,
                  )
                  return duration
              } catch (error) {
                lastError = error
                tracePlaybackUi(
                  'backend_stream_failed',
                  track,
                  `candidate=${candidateIndex}, candidateMs=${Math.round(performance.now() - candidateStarted)}, elapsedMs=${Math.round(performance.now() - requestStarted)}, error=${summarizeLogError(error)}`,
                  token,
                )
              }
            }
            throw lastError instanceof Error
              ? lastError
              : new Error(String(lastError || 'All playback candidates failed'))
          }

          try {
            dur = await playResolvedSource(result)
          } catch (firstError) {
            if (token !== playbackRequestToken) return
            perfRetries += 1
            playbackUrlResolver.invalidate(track, playbackSourceSettings())
            const refreshed = await resolvePlaybackUrl(
              track,
              true,
            )
            if (refreshed.type === 'success') {
              result = refreshed
              try {
                dur = await playResolvedSource(result)
              } catch (secondError) {
                if (token !== playbackRequestToken) return
                // 自动续播位置起播失败（例如流不支持中途 seek）时回退到 00:00 重试，
                // 避免整首曲目直接失败退出播放会话
                if (usedRememberedResume && requestedStartMs > 0) {
                  perfResumeFallback = true
                  log.warn('remembered resume start failed, falling back to 0ms:', secondError)
                  requestedStartMs = 0
                  if (deferredPlaybackSeek?.requestGeneration === token) {
                    deferredPlaybackSeek = null
                  }
                  pendingSeek = null
                  seekGuardUntil = 0
                  setRenderedPosition(0, track.durationMs)
                  dur = await playResolvedSource(result)
                } else {
                  throw secondError
                }
              }
            } else if (usedRememberedResume && requestedStartMs > 0) {
              log.warn('remembered resume refresh failed, retrying initial url from 0ms:', firstError)
              requestedStartMs = 0
              if (deferredPlaybackSeek?.requestGeneration === token) {
                deferredPlaybackSeek = null
              }
              pendingSeek = null
              seekGuardUntil = 0
              setRenderedPosition(0, track.durationMs)
              dur = await playResolvedSource(result)
            } else {
              throw firstError
            }
          }
          if (token !== playbackRequestToken) return
          if (result.biliLoudness) {
            useTrackGainStore().recordBiliLoudness(track, result.biliLoudness)
          }
          if (typeof result.youtubeLoudnessDb === 'number' && Number.isFinite(result.youtubeLoudnessDb)) {
            useTrackGainStore().recordYouTubeLoudness(track, result.youtubeLoudnessDb)
          }
          void useTrackGainStore().activateTrack(track, {
            cacheKeys: result.cacheKey ? [result.cacheKey] : cacheCandidates.map(c => c.cacheKey),
          })
          {
            const qKey = result.audioInfo?.qualityKey ?? result.qualityKey
            const rawLabel = result.audioInfo?.qualityLabel
            const paperLabel =
              (rawLabel && rawLabel !== qKey && !/kbps/i.test(rawLabel))
                ? rawLabel
                : qualityLabelFromKey(result.source, qKey)
            audioInfo.value = {
              bitrate: result.audioInfo?.bitrateKbps
                ?? normalizeBitrateKbps(result.bitrate),
              codec: result.audioInfo?.codecLabel ?? result.codec,
              format: result.format || result.audioInfo?.mimeType,
              source: result.source,
              qualityKey: qKey,
              qualityLabel: paperLabel,
              qualityOptions: result.audioInfo?.qualityOptions
                ?? qualityOptionsFromSource(result.source),
              mimeType: result.audioInfo?.mimeType,
              sampleRateHz: result.audioInfo?.sampleRateHz,
              bitDepth: result.audioInfo?.bitDepth,
              channelCount: result.audioInfo?.channelCount,
              // 过滤 kbps, 只保留纸面规格
              specLabel: result.audioInfo?.specLabel
                ?.split('|')
                .map(s => s.trim())
                .filter(s => s && !/kbps/i.test(s))
                .join(' | ') || undefined,
            }
          }
        }
      } else {
        _currentLoadedFromDownloadPath = null
        isPlayingFromDownload.value = false
        isPlayingFromCache.value = false
        // 本地文件
        const startPlan = currentLoadStartPlan()
        tracePlaybackUi(
          'backend_file_start',
          track,
          `startMs=${startPlan.positionMs}, crossfade=${startPlan.useCrossfade}`,
          token,
        )
        if (startPlan.useCrossfade) {
          dur = await invoke<number>('crossfade_file', {
            path: track.audioUrl,
            durationHintMs: track.durationMs,
            fadeOutMs: transitionFadeOutMs, fadeInMs: transitionFadeInMs,
            requestGeneration: token,
          })
        } else {
          dur = await invoke<number>('play_file', {
            path: track.audioUrl,
            durationHintMs: track.durationMs,
            startPositionMs: startPlan.positionMs,
            requestGeneration: token,
          })
        }
        if (token !== playbackRequestToken) return
        markLoadStartApplied(startPlan)
        void useTrackGainStore().activateTrack(track, {
          filePath: track.audioUrl,
        })
      }

      commitTrack()
      durationMs.value = dur || track.durationMs
      loadedPlaybackRequestToken = token
      const deferredSeek = deferredPlaybackSeek?.requestGeneration === token
        ? deferredPlaybackSeek
        : null
      let deferredSeekFailed = false
      if (deferredSeek && deferredSeek.seekSeq !== appliedLoadSeekSeq) {
        try {
          await invoke<void>('seek', {
            positionMs: deferredSeek.positionMs,
            requestGeneration: token,
          })
          if (token !== playbackRequestToken) return
          if (isPlaybackSeekCompletionCurrent(
            token,
            playbackRequestToken,
            deferredSeek.seekSeq,
            lastSeekCommand.value.seq,
          )) {
            appliedLoadSeekSeq = deferredSeek.seekSeq
          }
        } catch (error) {
          if (isPlaybackSeekCompletionCurrent(
            token,
            playbackRequestToken,
            deferredSeek.seekSeq,
            lastSeekCommand.value.seq,
          )) {
            deferredSeekFailed = true
            pendingSeek = null
            seekGuardUntil = 0
            lastSeekedMs = null
            log.warn('deferred seek failed after media load:', error)
          }
        }
      }
      if (deferredPlaybackSeek?.requestGeneration === token) {
        deferredPlaybackSeek = null
      }
      const startMs = !deferredSeekFailed
        && lastSeekCommand.value.requestGeneration === token
        ? clampPlaybackPosition(lastSeekCommand.value.positionMs)
        : clampPlaybackPosition(appliedLoadPositionMs)
      if (startMs > 0) {
        setRenderedPosition(startMs)
        lastSeekedMs = startMs
        armPendingSeek(startMs)
      } else {
        setRenderedPosition(0)
        pendingSeek = null
        seekGuardUntil = 0
        clearPauseGuard()
        lastSeekedMs = null
      }
      isPlaying.value = true
      hasPlaybackSession.value = true
      isLoadingAudio.value = false
      const perfTotalMs = Math.round(performance.now() - requestStarted)
      tracePlaybackUi(
        'session_committed',
        track,
        `durationMs=${durationMs.value}, startMs=${startMs}, totalMs=${perfTotalMs}`,
        token,
      )
      emitPerfEvent('ttfa_perf', {
        source: perfSource,
        path: perfPath,
        ttfaMs: perfTotalMs,
        clickToAudioMs: perfTotalMs + perfPreIntentMs,
        preIntentMs: perfPreIntentMs,
        cacheLookupMs: perfCacheLookupMs,
        resolveMs: perfResolveMs,
        streamStartMs: perfStreamStartMs,
        retries: perfRetries,
        candidateFallback: perfCandidateFallback,
        resumeFallback: perfResumeFallback,
        outcome: (perfRetries > 0 || perfCandidateFallback || perfResumeFallback) ? 'retry_ok' : 'ok',
      })

      // 重置插值状态
      _interpAnchorMs = startMs
      _interpAnchorTime = performance.now()
      _interpRenderedMs = startMs
      _interpSpeed = effectivePlaybackSpeed()
      _interpIsPlaying = true
      _interpDurationMs = durationMs.value
      _startInterpolationLoop()

      // 重置连续失败计数
      consecutivePlayFailures = 0
      startupRecoveryAttempts = 0
      // 记录 URL 解析时间（用于过期检测）
      if (playedFromPlaybackCache) {
        lastUrlResolveTime = 0
      } else if (!_currentLoadedFromDownloadPath) {
        lastUrlResolveTime = Date.now()
      }
      // 标记已加载（取消 restore 重载标记）
      _needsReload = false

      // 记录播放历史
      if (commandSource === 'local') {
        const history = useHistoryStore()
        history.record(track, track.durationMs >= RESUME_MIN_DURATION_MS ? startMs : 0)
      }

      // 持久化状态 + 预热下一首
      savePlayerState()
      maybePrefetchNext()
      schedulePlaybackStartupWatchdog(token, track, startMs, commandSource)
    } catch (e) {
      if (token !== playbackRequestToken) return // 竞态过期请求，静默忽略

      playbackStartupWatchdog.cancel()

      if (deferredPlaybackSeek?.requestGeneration === token) {
        deferredPlaybackSeek = null
      }
      if (lastSeekCommand.value.requestGeneration === token) {
        pendingSeek = null
        seekGuardUntil = 0
      }

      const rawMessage = e instanceof Error ? e.message : String(e)
      const qqReason = rawMessage.match(/qq_(vip|preview|unavailable|expired)/)?.[1]
      const msg = qqReason ? (i18n.global as any).t('qq.' + qqReason) : rawMessage
      log.error('Play failed:', summarizeLogError(msg))
      const perfFailMs = Math.round(performance.now() - requestStarted)
      tracePlaybackUi(
        'play_failed',
        track,
        `${summarizeLogError(msg)}, totalMs=${perfFailMs}`,
        token,
      )
      emitPerfEvent('ttfa_perf', {
        source: perfSource,
        path: perfPath,
        ttfaMs: perfFailMs,
        clickToAudioMs: perfFailMs + perfPreIntentMs,
        preIntentMs: perfPreIntentMs,
        cacheLookupMs: perfCacheLookupMs,
        resolveMs: perfResolveMs,
        streamStartMs: perfStreamStartMs,
        retries: perfRetries,
        candidateFallback: perfCandidateFallback,
        resumeFallback: perfResumeFallback,
        outcome: 'failed',
      })
      playError.value = summarizeLogError(msg)
      isPlayingFromDownload.value = false
      isPlayingFromCache.value = false
      // 保留当前曲目的播放上下文并标记 _needsReload，避免偶发失败把整个底栏和播放页
      // 突然清空成「未在播放」导致用户无法直接点击播放重试
      const hasTrack = !!currentTrack.value
      hasPlaybackSession.value = hasTrack
      _needsReload = hasTrack
      // crossfade 失败时旧后端会话可能仍在出声（PCM ring 最多 4s 已解码帧），
      // 一律回查后端真实状态决定 isPlaying，而非武断置 false。原 `!trackCommitted`
      // 条件恒为 false（commitTrack 在 try 前已置位），使该恢复分支永为死代码（PB-05）
      const shouldRestorePreviousPlaybackState = useOverlapCrossfade && wasPlayingBeforeSwitch
      if (shouldRestorePreviousPlaybackState) {
        try {
          const state = await invoke<{ is_playing?: boolean }>('get_player_state')
          isPlaying.value = !!state?.is_playing
          _interpIsPlaying = isPlaying.value
        } catch {
          isPlaying.value = true
          _interpIsPlaying = true
        }
        if (_interpIsPlaying) _startInterpolationLoop()
      } else {
        isPlaying.value = false
        _interpIsPlaying = false
      }
      isLoadingAudio.value = false

      const toast = useToastStore()
      // 断网时原地暂停等待网络恢复后自动续播，不再把队列后面的歌连续跳过
      if (
        isRemotePlaybackTrack(track)
        && typeof navigator !== 'undefined'
        && navigator.onLine === false
      ) {
        _pendingResumeOnOnline = true
        consecutivePlayFailures = 0
        toast.show((i18n.global as any).t('player.offline_wait_reconnect', '网络已断开，恢复后将自动续播'), 'info')
        return
      }
      _pendingResumeOnOnline = false

      toast.error((i18n.global as any).t('player.play_failed', { msg }))

      // 连续失败熔断 + 自动 skip
      consecutivePlayFailures++
      const failureAction = resolvePlaybackFailureAdvanceAction({
        currentIndex: queueIndex.value,
        queueSize: queue.value.length,
        repeatAll: repeatMode.value === 'all',
        shuffle: shuffleEnabled.value,
        shuffleFutureSize: shuffleFuture.length,
        shuffleBagSize: shuffleBag.length,
      })
      if (
        consecutivePlayFailures < MAX_CONSECUTIVE_FAILURES
        && failureAction !== 'stop'
      ) {
        _isAutoSkipping = true
        try {
          await next(failureAction === 'wrap', commandSource)
        } finally {
          _isAutoSkipping = false
        }
      } else if (consecutivePlayFailures >= MAX_CONSECUTIVE_FAILURES) {
        toast.error((i18n.global as any).t('player.too_many_failures', '连续播放失败过多，已停止'))
      }
    }
  }

  async function togglePlayPause(commandSource: PlaybackCommandSource = 'local') {
    markCommandSource(commandSource)
    log.info('togglePlayPause:', { source: commandSource, wasPlaying: isPlaying.value, trackId: currentTrack.value?.id })
    if (isLoadingAudio.value && shouldDeferPlaybackSeek(
      playbackRequestToken,
      loadedPlaybackRequestToken,
    )) {
      await pause(commandSource)
      return
    }
    // 恢复后首次播放：需要重新加载曲目
    if (!isPlaying.value && currentTrack.value && _needsReload) {
      _needsReload = false
      const savedPos = positionMs.value
      await play(currentTrack.value, commandSource, savedPos)
      return
    }

    // URL 过期检测（10min）：暂停超 10 分钟后通过空格/底栏恢复播放，同样需要重解析直链
    if (
      !isPlaying.value
      && currentTrack.value
      && isRemotePlaybackTrack(currentTrack.value)
      && lastUrlResolveTime > 0
      && Date.now() - lastUrlResolveTime > URL_EXPIRY_MS
    ) {
      await play(currentTrack.value, commandSource, currentRenderedPosition(), true)
      return
    }

    // 乐观更新：立即翻转 UI 状态，消除 IPC 延迟感
    const previousPlaying = isPlaying.value
    const optimistic = !isPlaying.value
    isPlaying.value = optimistic
    if (optimistic) {
      startInterpolationFromRenderedPosition()
    } else {
      _interpIsPlaying = false
      freezeRenderedPosition()
      persistTrackResumePosition(
        currentTrack.value,
        currentRenderedPosition(),
        durationMs.value || currentTrack.value?.durationMs || 0,
      )
    }

    try {
      const settings = useSettingsStore()
      if (optimistic) {
        if (settings.fadeIn && settings.fadeInDuration > 0) {
          await invoke('resume_with_fade', { durationMs: settings.fadeInDuration })
        } else {
          await invoke('resume')
        }
        // 恢复播放成功后不再需要 pause seek 兜底
        lastSeekedMs = null
      } else if (settings.fadeIn && settings.fadeOutDuration > 0) {
        playbackStartupWatchdog.cancel()
        await invoke('pause_with_fade', { durationMs: settings.fadeOutDuration })
      } else {
        playbackStartupWatchdog.cancel()
        await invoke('pause')
      }
    } catch {
      isPlaying.value = previousPlaying
      if (previousPlaying) {
        startInterpolationFromRenderedPosition()
      } else {
        _interpIsPlaying = false
        freezeRenderedPosition()
      }
    }
  }

  async function pause(commandSource: PlaybackCommandSource = 'local') {
    markCommandSource(commandSource)
    _pendingResumeOnOnline = false
    playbackStartupWatchdog.cancel()
    // 乐观更新
    isPlaying.value = false
    _interpIsPlaying = false
    freezeRenderedPosition()
    persistTrackResumePosition(
      currentTrack.value,
      currentRenderedPosition(),
      durationMs.value || currentTrack.value?.durationMs || 0,
    )
    if (isLoadingAudio.value && shouldDeferPlaybackSeek(
      playbackRequestToken,
      loadedPlaybackRequestToken,
    )) {
      const cancellationToken = ++playbackRequestToken
      deferredPlaybackSeek = null
      isLoadingAudio.value = false
      const hasTrack = !!currentTrack.value
      hasPlaybackSession.value = hasTrack
      _needsReload = hasTrack
      replacePlaybackDemand(null)
      // 立即暂停旧会话输出：切歌加载中按暂停时，旧后端会话的 PCM ring（~4s 已解码帧）
      // 会继续出声而 UI 已显示暂停。fire-and-forget，不阻塞取消流程（PB-06）
      void invoke('pause').catch(() => {})
      try {
        await invoke<void>('begin_playback_request', {
          requestGeneration: cancellationToken,
          trackId: currentTrack.value?.id,
          source: currentTrack.value
            ? getPlaybackSourceKind(currentTrack.value) || currentTrack.value.source || 'local'
            : 'local',
        })
      } catch {}
      savePlayerState()
      return
    }
    try {
      const settings = useSettingsStore()
      if (settings.fadeIn && settings.fadeOutDuration > 0) {
        await invoke('pause_with_fade', { durationMs: settings.fadeOutDuration })
      } else {
        await invoke('pause')
      }
    } catch {}
    savePlayerState()
  }

  async function resume(commandSource: PlaybackCommandSource = 'local') {
    markCommandSource(commandSource)
    if (!currentTrack.value) return
    if (isLoadingAudio.value && shouldDeferPlaybackSeek(
      playbackRequestToken,
      loadedPlaybackRequestToken,
    )) {
      return
    }

    if (_needsReload) {
      _needsReload = false
      const savedPos = positionMs.value
      await play(currentTrack.value, commandSource, savedPos)
      return
    }

    // URL 过期检测（10min）：在线来源 URL 过期后需重新解析
    const isOnlineSource = isRemotePlaybackTrack(currentTrack.value)
    if (isOnlineSource && lastUrlResolveTime > 0
      && Date.now() - lastUrlResolveTime > URL_EXPIRY_MS) {
      // URL 已过期，重新解析
      await play(currentTrack.value, commandSource, currentRenderedPosition(), true)
      return
    }

    // 乐观更新
    isPlaying.value = true
    startInterpolationFromRenderedPosition()
    try {
      const settings = useSettingsStore()
      if (settings.fadeIn && settings.fadeInDuration > 0) {
        await invoke('resume_with_fade', { durationMs: settings.fadeInDuration })
      } else {
        await invoke('resume')
      }
    } catch {}
  }

  async function seekTo(ms: number, commandSource: PlaybackCommandSource = 'local') {
    markCommandSource(commandSource)
    const roundedMs = Math.max(0, Math.round(ms))
    const maxSeekMs = durationMs.value || currentTrack.value?.durationMs || 0
    const posMs = maxSeekMs > 0 ? Math.min(roundedMs, maxSeekMs) : roundedMs
    const safePosMs = markOptimisticSeek(posMs, commandSource, { durationMs: maxSeekMs })
    persistTrackResumePosition(currentTrack.value, safePosMs, maxSeekMs)
    const seekSeq = lastSeekCommand.value.seq
    const requestGeneration = playbackRequestToken

    if (shouldDeferPlaybackSeek(requestGeneration, loadedPlaybackRequestToken)) {
      deferredPlaybackSeek = {
        requestGeneration,
        positionMs: safePosMs,
        seekSeq,
      }
      return
    }

    // Fire-and-forget：不阻塞 UI，后端异步执行 seek
    const seekStartedAt = performance.now()
    const seekSource = currentTrack.value
      ? (getPlaybackSourceKind(currentTrack.value) ?? currentTrack.value.source ?? 'local')
      : 'unknown'
    const seekJumpMs = Math.abs(safePosMs - currentRenderedPosition())
    invoke('seek', { positionMs: safePosMs, requestGeneration }).then(() => {
      if (!isPlaybackSeekCompletionCurrent(
        requestGeneration,
        playbackRequestToken,
        seekSeq,
        lastSeekCommand.value.seq,
      )) return
      emitPerfEvent('seek_perf', {
        source: seekSource,
        seekMs: Math.round(performance.now() - seekStartedAt),
        jumpMs: Math.round(seekJumpMs),
        outcome: 'ok',
      })
      // 后端确认后才钉死目标位置；失败时 catch 会回滚
      setRenderedPosition(safePosMs)
      seekGuardUntil = Math.max(seekGuardUntil, Date.now() + SEEK_EVENT_GUARD_MS)
    }).catch((e) => {
      if (!isPlaybackSeekCompletionCurrent(
        requestGeneration,
        playbackRequestToken,
        seekSeq,
        lastSeekCommand.value.seq,
      )) return
      // 远端对目标区间返回 403（googlevideo 直链对远跳 range 的风控）：
      // 直链本身已不可用于该偏移，唯一出路是重新解析 URL 并从目标位置起播
      // （对齐 Android YouTubeSeekRefreshPolicy 的 seek 前刷新语义）
      const message = String((e as Error)?.message ?? e ?? '')
      if (message.includes('remote range request forbidden')
        && currentTrack.value && isRemotePlaybackTrack(currentTrack.value)) {
        emitPerfEvent('seek_perf', {
          source: seekSource,
          seekMs: Math.round(performance.now() - seekStartedAt),
          jumpMs: Math.round(seekJumpMs),
          outcome: 're_resolve',
        })
        log.warn('Seek hit forbidden range, re-resolving stream URL:', message)
        void play(currentTrack.value, commandSource, safePosMs, true)
        return
      }
      emitPerfEvent('seek_perf', {
        source: seekSource,
        seekMs: Math.round(performance.now() - seekStartedAt),
        jumpMs: Math.round(seekJumpMs),
        outcome: 'failed',
      })
      pendingSeek = null
      seekGuardUntil = 0
      // seek 失败：停止乐观插值，回到后端真实位置，避免「进度条在走但无声」
      _interpIsPlaying = isPlaying.value
      if (_interpIsPlaying) _startInterpolationLoop()
      void invoke<{
        is_playing?: boolean
        position_ms?: number
        duration_ms?: number
      }>('get_player_state').then((state) => {
        if (!isPlaybackSeekCompletionCurrent(
          requestGeneration,
          playbackRequestToken,
          seekSeq,
          lastSeekCommand.value.seq,
        )) return
        if (typeof state?.position_ms === 'number') {
          setRenderedPosition(state.position_ms, state.duration_ms)
        }
        if (typeof state?.is_playing === 'boolean') {
          isPlaying.value = state.is_playing
          _interpIsPlaying = state.is_playing
          if (_interpIsPlaying) _startInterpolationLoop()
        }
      }).catch(() => {})
      log.error('Seek failed:', e)
    })
  }

  /**
   * 播放结束自动触发（对齐 Android handleTrackEnded）
   * - repeat_one: 重新播放当前
   * - repeat_all: next(force=true) 强制推进
   * - off: 还有下一首则推进，否则停止播放但保留队列
   */
  async function handleTrackEnded() {
    const trackId = currentTrack.value?.id ?? null
    window.dispatchEvent(new Event('mov:ended'))

    // 一起听会话激活时听众不本地推进: 暂停并上报 TRACK_FINISHED, 由房主/服务端决定切歌,
    // 避免因流时长差异先于房主播完而反向拖动整个房间（LB-02/LT-08）
    const lt = useListenTogetherStore()
    if (lt.isConnected && lt.roomId && !lt.isController) {
      await pause('remote_sync')
      lt.reportTrackFinished(trackId)
      return
    }

    // 曲目完整播放完毕：清除该曲目续播点，下次重听从头开始
    persistTrackResumePosition(currentTrack.value, 0, durationMs.value || currentTrack.value?.durationMs || 0, {
      forceZero: true,
    })

    cleanManualNext()
    const isLast = manualNext.length === 0 && (shuffleEnabled.value
      ? !shuffleFuture.length && !shuffleBag.length
      : queueIndex.value >= queue.value.length - 1)
    const sleep = sleepTimerMode.value === 'end_of_track'
      || (sleepTimerMode.value === 'end_of_queue' && isLast)
    if (sleep || !queue.value.length || (isLast && repeatMode.value === 'off')) {
      if (sleep) cancelSleepTimer()
      // 后端已耗尽音频，下一次点播放需要重新装载，不能 resume 空缓冲。
      playbackStartupWatchdog.cancel()
      isPlaying.value = false
      _interpIsPlaying = false
      _needsReload = !!currentTrack.value
      pendingSeek = null
      setRenderedPosition(0)
      if (shuffleEnabled.value && isLast) rebuildShuffleBag()
      savePlayerState()
      return
    }
    if (currentTrack.value && (repeatMode.value === 'one' || (isLast && queue.value.length === 1))) {
      await play(currentTrack.value, 'local', 0, false, false)
      return
    }
    _isAutoAdvancing = true
    try {
      await next(repeatMode.value === 'all', 'local', false)
    } finally {
      _isAutoAdvancing = false
    }
  }

  /**
   * 用户手动下一首（对齐 Android nextImpl）
   * - 不管 repeat_one，始终推进
   * - force=true 时列表末尾回绕
   * - Shuffle 模式使用三栈模型
   */
  async function next(
    force: boolean = false,
    commandSource: PlaybackCommandSource = 'local',
    allowRememberedPosition = false,
  ) {
    markCommandSource(commandSource)
    log.info('next:', { source: commandSource, force, shuffle: shuffleEnabled.value, repeat: repeatMode.value, index: queueIndex.value, queueLen: queue.value.length })
    if (queue.value.length === 0) return
    // 用户手动操作重置失败计数（自动 skip 不重置）
    if (!_isAutoSkipping) {
      consecutivePlayFailures = 0
      _pendingResumeOnOnline = false
    }

    let nextIdx: number
    cleanManualNext()
    if (manualNext.length > 0) {
      nextIdx = manualNext.shift()!
      if (shuffleEnabled.value && queueIndex.value >= 0) {
        shuffleHistory.push(queueIndex.value)
      }
    } else if (shuffleEnabled.value) {
      // Shuffle 三栈模型
      if (shuffleFuture.length > 0) {
        // 优先从 future 栈弹出（previous 回退过的）
        shuffleHistory.push(queueIndex.value)
        nextIdx = shuffleFuture.pop()!
      } else if (shuffleBag.length > 0) {
        // 顺序消费 Fisher-Yates 洗好的 shuffleBag，确保与 nextPrefetchTracks 预热的 shuffleBag[0] 对齐
        shuffleHistory.push(queueIndex.value)
        nextIdx = shuffleBag.shift()!
      } else {
        // bag 已空
        if (force || repeatMode.value === 'all') {
          rebuildShuffleBag()
          if (shuffleBag.length > 0) {
            shuffleHistory.push(queueIndex.value)
            nextIdx = shuffleBag.shift()!
          } else {
            return
          }
        } else {
          return // 顺序播放结束
        }
      }
    } else {
      if (queueIndex.value < queue.value.length - 1) {
        nextIdx = queueIndex.value + 1
      } else {
        if (force || repeatMode.value === 'all') {
          nextIdx = 0
        } else {
          // 已在末尾，不动
          return
        }
      }
    }
    await play(queue.value[nextIdx], commandSource, 0, false, allowRememberedPosition)
  }

  /**
   * 用户手动上一首（对齐 Android previousImpl）
   * - 播放超过 3 秒则回到开头
   * - Shuffle 模式使用 history 栈回溯
   * - 非 shuffle：只有 repeat_all 才回绕到末尾
   */
  async function previous(commandSource: PlaybackCommandSource = 'local') {
    markCommandSource(commandSource)
    manualPlaybackIntent++
    log.info('previous:', { source: commandSource, shuffle: shuffleEnabled.value, positionMs: Math.round(positionMs.value) })
    consecutivePlayFailures = 0
    if (queue.value.length === 0) return

    // 播放超过 3 秒则回到开头
    if (positionMs.value > 3000) {
      seekTo(0, commandSource)
      return
    }

    if (shuffleEnabled.value) {
      // Shuffle：从 history 栈回溯
      if (shuffleHistory.length > 0) {
        shuffleFuture.push(queueIndex.value)
        const prevIdx = shuffleHistory.pop()!
        await play(queue.value[prevIdx], commandSource)
      } else {
        seekTo(0, commandSource) // 无历史，重新开始当前曲目
      }
      return
    }

    // 非 shuffle 模式
    if (queueIndex.value > 0) {
      await play(queue.value[queueIndex.value - 1], commandSource)
    } else if (repeatMode.value === 'all') {
      await play(queue.value[queue.value.length - 1], commandSource)
    }
    // else: 已在开头且非列表循环，不动
  }

  async function toggleRepeatMode() {
    // 播放模式在前端本地推进（对齐 Android cycleRepeatModeImpl）, 不再采信后端
    // PlayQueue 独立状态机的返回值: 后端进程启动恒为 Off, 与前端从 localStorage 恢复的
    // 模式不同步, 会导致重启后首次点击跳档/无效（PB-03）
    const modes: RepeatMode[] = ['off', 'all', 'one']
    const idx = modes.indexOf(repeatMode.value)
    repeatMode.value = modes[(idx + 1) % modes.length]
    log.info('repeat mode ->', repeatMode.value)
    savePlayerState()
  }

  async function toggleShuffle() {
    // 同 PB-03: 本地翻转, 不采信后端 toggle_shuffle 返回值
    shuffleEnabled.value = !shuffleEnabled.value
    if (shuffleEnabled.value && repeatMode.value === 'one') {
      repeatMode.value = 'off'
    }
    resetShuffleOrder()
    log.info('shuffle ->', shuffleEnabled.value)
    savePlayerState()
  }

  /**
   * 统一播放模式循环切换：顺序播放 -> 列表循环 -> 单曲循环 -> 随机播放 -> 顺序播放
   * 合并 repeat + shuffle 为一个按钮的逻辑
   */
  type PlayMode = 'sequential' | 'repeat_all' | 'repeat_one' | 'shuffle'

  const playMode = computed<PlayMode>(() => {
    if (shuffleEnabled.value) return 'shuffle'
    if (repeatMode.value === 'all') return 'repeat_all'
    if (repeatMode.value === 'one') return 'repeat_one'
    return 'sequential'
  })

  async function cyclePlayMode() {
    const current = playMode.value
    switch (current) {
      case 'sequential':
        // -> 列表循环
        if (shuffleEnabled.value) await toggleShuffle()
        repeatMode.value = 'all'
        try { await invoke<string>('cycle_repeat') } catch {}
        break
      case 'repeat_all':
        // -> 单曲循环
        repeatMode.value = 'one'
        try { await invoke<string>('cycle_repeat') } catch {}
        break
      case 'repeat_one':
        // -> 随机播放
        repeatMode.value = 'off'
        try { await invoke<string>('cycle_repeat') } catch {}
        if (!shuffleEnabled.value) await toggleShuffle()
        break
      case 'shuffle':
        // -> 顺序播放
        if (shuffleEnabled.value) await toggleShuffle()
        repeatMode.value = 'off'
        break
    }
    savePlayerState()
  }

  /**
   * 一起听远端模式应用 (对齐 Android applyListenTogetherPlaybackMode)
   * 仅本地落状态, 不反向上报, 由调用方负责 suppress watch
   */
  function applyListenTogetherPlaybackMode(options: {
    repeatMode?: number | null
    shuffleEnabled?: boolean | null
  }) {
    let changed = false
    if (options.repeatMode !== null && options.repeatMode !== undefined) {
      const mapped =
        options.repeatMode === 1 ? 'one'
          : options.repeatMode === 2 ? 'all'
            : options.repeatMode === 0 ? 'off'
              : null
      if (mapped && repeatMode.value !== mapped) {
        repeatMode.value = mapped
        changed = true
      }
    }
    if (typeof options.shuffleEnabled === 'boolean' && shuffleEnabled.value !== options.shuffleEnabled) {
      shuffleEnabled.value = options.shuffleEnabled
      resetShuffleOrder()
      changed = true
    }
    if (changed) savePlayerState()
  }

  async function setVolume(vol: number) {
    volume.value = Math.max(0, Math.min(1, vol))
    settings.volume = volume.value
    try { await invoke('set_volume', { level: volume.value }) } catch {}
    savePlayerState()
  }

  // 播放速度
  const playbackSpeed = ref(settings.playbackSpeed)
  const currentStreamUrl = ref<string | null>(null)
  let listenTogetherSyncRateMultiplier: number | null = null

  function effectivePlaybackSpeed(): number {
    const multiplier = listenTogetherSyncRateMultiplier ?? 1
    return Math.max(0.25, Math.min(3, playbackSpeed.value * multiplier))
  }

  function setListenTogetherSyncPlaybackRate(multiplier: number | null) {
    listenTogetherSyncRateMultiplier = multiplier === null
      ? null
      : Math.max(0.9, Math.min(1.1, multiplier))
    const nowMs = currentRenderedPosition()
    _interpSpeed = effectivePlaybackSpeed()
    _interpAnchorMs = nowMs
    _interpAnchorTime = performance.now()
    _interpRenderedMs = nowMs
    interpolatedPositionMs.value = nowMs
    if (_speedInvokeTimer) clearTimeout(_speedInvokeTimer)
    _speedInvokeTimer = setTimeout(() => {
      _speedInvokeTimer = null
      invoke('set_speed', { speed: effectivePlaybackSpeed() }).catch(() => {})
    }, 80)
  }

  function getCurrentStreamUrl(trackId?: string): string | null {
    if (!currentTrack.value || (trackId && currentTrack.value.id !== trackId)) return null
    return currentStreamUrl.value
  }

  async function setSpeed(spd: number) {
    const next = Math.max(0.25, Math.min(3, spd))
    const wasPlaying = _interpIsPlaying
    // 先锚定当前渲染位置，立刻切换插值速度，歌词/进度同步跟手
    const nowMs = currentRenderedPosition()
    playbackSpeed.value = next
    settings.playbackSpeed = next
    _interpSpeed = effectivePlaybackSpeed()
    _interpAnchorMs = nowMs
    _interpAnchorTime = performance.now()
    _interpRenderedMs = nowMs
    interpolatedPositionMs.value = nowMs
    // 通知歌词组件强制 seek 到当前点，避免倍速后视觉落后
    if (wasPlaying) {
      lastSeekCommand.value = {
        seq: lastSeekCommand.value.seq + 1,
        positionMs: nowMs,
        source: 'local',
        requestGeneration: playbackRequestToken,
      }
    }
    // 去抖后再下发：后端改速度要从当前位置重建解码会话，滑条 @input
    // 每 tick 连发会触发连环重建。UI/插值已即时更新，音频落地晚 200ms 无感
    if (_speedInvokeTimer) clearTimeout(_speedInvokeTimer)
    _speedInvokeTimer = setTimeout(() => {
      _speedInvokeTimer = null
      invoke('set_speed', { speed: effectivePlaybackSpeed() }).catch(() => {})
    }, 200)
  }

  // 音效参数（响度增益 + 均衡器）
  const loudnessGainMb = ref(settings.loudnessGainMb)
  const equalizerEnabled = ref(settings.equalizerEnabled)
  const equalizerPresetId = ref(settings.equalizerPresetId)
  const equalizerBands = ref([...settings.equalizerBands]) // 5 bands, mB values

  /** 是否有任何非默认音效 */
  const hasActiveEffects = computed(() =>
    playbackSpeed.value !== 1.0
    || loudnessGainMb.value !== 0
    || equalizerEnabled.value
  )

  async function setLoudnessGain(mb: number) {
    if (ClassicalLowPower.enabled) mb = 0
    loudnessGainMb.value = Math.round(Math.max(0, Math.min(1500, mb)))
    settings.loudnessGainMb = loudnessGainMb.value
    try { await invoke('set_loudness_gain', { gainMb: loudnessGainMb.value }) } catch {}
  }

  // 静态单条音频响度均衡由 useTrackGainStore 接管，关闭旧版流式 DSP 避免双重处理与重建会话
  watch(() => settings.normalizeVolume, () => {
    void invoke('set_normalize_volume', { enabled: false }).catch(() => {})
    if (currentTrack.value) {
      void useTrackGainStore().activateTrack(currentTrack.value)
    } else {
      useTrackGainStore().pushGainsToEngine()
    }
  })

  async function setEqualizer(enabled: boolean, bands: number[]) {
    if (ClassicalLowPower.enabled) enabled = false
    equalizerEnabled.value = enabled
    equalizerBands.value = bands.map(v => Math.round(Math.max(-1500, Math.min(1500, v))))
    settings.equalizerEnabled = enabled
    settings.equalizerBands = [...equalizerBands.value]
    try { await invoke('set_equalizer', { enabled, bandLevelsMb: equalizerBands.value }) } catch {}
  }

  async function setEqualizerPreset(presetId: string) {
    equalizerPresetId.value = presetId
    settings.equalizerPresetId = presetId
    const bands = EQ_PRESETS[presetId] || [0, 0, 0, 0, 0]
    await setEqualizer(presetId !== 'flat', [...bands])
  }

  async function resetAudioEffects() {
    loudnessGainMb.value = 0
    equalizerEnabled.value = false
    equalizerPresetId.value = 'flat'
    equalizerBands.value = [0, 0, 0, 0, 0]
    playbackSpeed.value = 1.0
    listenTogetherSyncRateMultiplier = null
    settings.loudnessGainMb = 0
    settings.equalizerEnabled = false
    settings.equalizerPresetId = 'flat'
    settings.equalizerBands = [0, 0, 0, 0, 0]
    settings.playbackSpeed = 1.0
    _interpSpeed = 1.0
    try {
      await invoke('reset_audio_effects')
      await invoke('set_speed', { speed: 1.0 })
    } catch {}
  }

  async function applyPersistedSettings() {
    volume.value = Math.max(0, Math.min(1, settings.volume))
    playbackSpeed.value = Math.max(0.25, Math.min(3, settings.playbackSpeed))
    loudnessGainMb.value = Math.round(Math.max(0, Math.min(1500, settings.loudnessGainMb)))
    equalizerEnabled.value = settings.equalizerEnabled
    equalizerPresetId.value = settings.equalizerPresetId
    equalizerBands.value = settings.equalizerBands.map(value => Math.round(Math.max(-1500, Math.min(1500, value))))
    _interpSpeed = playbackSpeed.value

    await Promise.allSettled([
      invoke('set_volume', { level: volume.value }),
      invoke('set_speed', { speed: effectivePlaybackSpeed() }),
      invoke('set_loudness_gain', { gainMb: loudnessGainMb.value }),
      invoke('set_normalize_volume', { enabled: false }),
      invoke('set_equalizer', { enabled: ClassicalLowPower.enabled ? false : equalizerEnabled.value, bandLevelsMb: equalizerBands.value }),
    ])
    if (currentTrack.value) {
      void useTrackGainStore().activateTrack(currentTrack.value)
    } else {
      useTrackGainStore().pushGainsToEngine()
    }
  }

  const canRestoreQueue = ref(false)
  function snapshotQueue() {
    return {
      tracks: queue.value.slice(), index: queueIndex.value, position: currentRenderedPosition(),
      shuffle: shuffleEnabled.value, repeat: repeatMode.value, sourceKey,
      bag: shuffleBag.slice(), history: shuffleHistory.slice(), future: shuffleFuture.slice(),
      manualNext: manualNext.slice(),
      biliGroupMeta: cloneBiliGroupMeta(biliGroupMeta),
    }
  }
  let previousQueue: ReturnType<typeof snapshotQueue> | undefined
  function beforeReplace(key: string) {
    queueRevision++
    queueReplaceGeneration.value++
    previousQueue = undefined
    canRestoreQueue.value = false
    if (queue.value[queueIndex.value] && !useListenTogetherStore().roomId) {
      const snapshot = snapshotQueue()
      previousQueue = snapshot
      canRestoreQueue.value = true
      useToastStore().show((i18n.global as any).t('player.queue_switched'), 'info', {
        duration: 5000,
        action: { label: (i18n.global as any).t('player.undo'), handler: () => {
          if (previousQueue === snapshot) restorePreviousQueue()
        } },
      })
    }
    sourceKey = key
    manualNext = []
  }

  function restorePreviousQueue() {
    const saved = previousQueue
    if (!saved || useListenTogetherStore().roomId) return
    queueRevision++
    queueReplaceGeneration.value++
    previousQueue = undefined
    canRestoreQueue.value = false
    queue.value = saved.tracks
    queueIndex.value = saved.index
    shuffleEnabled.value = saved.shuffle
    repeatMode.value = saved.repeat
    sourceKey = saved.sourceKey
    shuffleBag = saved.bag
    shuffleHistory = saved.history
    shuffleFuture = saved.future
    manualNext = saved.manualNext.slice()
    biliGroupMeta = cloneBiliGroupMeta(saved.biliGroupMeta)
    void play(queue.value[saved.index], 'local', saved.position, false, false)
  }

  function jumpTo(index: number) {
    if (!queue.value[index]) return
    if (queueIndex.value === index && currentTrack.value) {
      claimManualPlaybackIntent()
      return
    }
    manualNext = manualNext.filter(i => i !== index)
    if (shuffleEnabled.value) {
      if (queueIndex.value >= 0) shuffleHistory.push(queueIndex.value)
      shuffleFuture = shuffleFuture.filter(i => i !== index)
    }
    void play(queue.value[index])
  }

  function playSourceList(tracks: TrackInfo[], key: string) {
    playAll(tracks, undefined, undefined, undefined, key)
  }

  function playListRow(tracks: TrackInfo[], track: TrackInfo, key: string) {
    if (key && key === sourceKey && queue.value.length > 0) {
      const index = findSameListRowIndex(queue.value, queueIndex.value, track, isSameTrackIdentity)
      if (index >= 0) return jumpTo(index)
      // Same source list, but the target row was previously removed: restore it without wiping manual edits.
      const insertAt = planSameListReinsertIndex(queue.value, tracks, track, queueIndex.value, isSameTrackIdentity)
      queueRevision++
      const oldCurrent = queueIndex.value
      const copy = { ...track }
      queue.value.splice(insertAt, 0, copy)
      biliGroupMeta.splice(insertAt, 0, undefined)
      if (oldCurrent >= insertAt) queueIndex.value = oldCurrent + 1
      shiftIndicesForInsert(insertAt, 1, false)
      if (shuffleEnabled.value && queueIndex.value >= 0) {
        shuffleHistory.push(queueIndex.value)
      }
      queueIndex.value = insertAt
      void play(copy)
      return
    }
    playAll(tracks, track.id, track.playlistKey, extractTrackCid(track), key)
  }

  // 批量替换队列，并且只发起一次目标曲目的播放请求
  function playAll(
    tracks: TrackInfo[],
    requestedTrackId?: string,
    requestedPlaylistKey?: string,
    requestedBiliCid?: number | null,
    key = '',
  ) {
    const startIndex = resolvePlaybackQueueStartIndex(
      tracks,
      requestedTrackId,
      requestedPlaylistKey,
      requestedBiliCid,
    )
    if (startIndex < 0) {
      tracePlaybackUi(
        'queue_start_rejected',
        undefined,
        `tracks=${tracks.length}, requestedId=${requestedTrackId || '-'}, requestedKey=${requestedPlaylistKey || '-'}`,
      )
      return
    }
    tracePlaybackUi(
      'queue_start_resolved',
      tracks[startIndex],
      `index=${startIndex}, tracks=${tracks.length}, requestedId=${requestedTrackId || '-'}`,
    )
    beforeReplace(key)
    queue.value = [...tracks]
    initBiliGroupMetaForQueue(queue.value)
    queueIndex.value = startIndex
    resetShuffleOrder()
    void play(queue.value[startIndex])
  }

  // 随机选首曲，后续交给同一个随机播放开关。关闭时可直接按歌单顺序继续。
  function shufflePlay(tracks: TrackInfo[], key = '') {
    if (tracks.length === 0) return
    beforeReplace(key)
    if (repeatMode.value === 'one') repeatMode.value = 'off'
    shuffleEnabled.value = true
    queue.value = [...tracks]
    initBiliGroupMetaForQueue(queue.value)
    queueIndex.value = Math.floor(Math.random() * tracks.length)
    resetShuffleOrder()
    void play(queue.value[queueIndex.value])
  }

  /** 一起听等远端权威队列同步入口：统一更新版本、清除失效本地来源/优先项并同步随机池 */
  function applyRemoteQueue(tracks: TrackInfo[], nextIndex: number) {
    queueRevision++
    queueReplaceGeneration.value++
    sourceKey = ''
    manualNext = []
    previousQueue = undefined
    canRestoreQueue.value = false
    queue.value = [...tracks]
    initBiliGroupMetaForQueue(queue.value)
    queueIndex.value = tracks.length > 0
      ? Math.max(0, Math.min(nextIndex, tracks.length - 1))
      : -1
    resetShuffleOrder()
    savePlayerState()
  }

  function playSearchResult(track: TrackInfo) {
    playPreservingQueue(track, undefined, true)
  }

  function pendingIndices() {
    if (!shuffleEnabled.value) return undefined
    cleanManualNext()
    return new Set([...manualNext, ...shuffleBag, ...shuffleFuture])
  }

  function insertAfterCurrent(track: TrackInfo) {
    const plan = planQueueInsertion(queue.value, queueIndex.value, track, isSameTrackIdentity, pendingIndices())
    if (!plan) return
    queueRevision++
    const { existing, previous, target } = plan
    if (existing >= 0) {
      markBiliGroupEditedAt(existing)
      shiftIndicesForRemove(existing)
      track = queue.value.splice(existing, 1)[0]
      biliGroupMeta.splice(existing, 1)
    }
    // Give a replay its own object so committing it cannot select a historical occurrence.
    queue.value.splice(target, 0, { ...track })
    biliGroupMeta.splice(target, 0, undefined)
    queueIndex.value = previous
    shiftIndicesForInsert(target, 1, false)
    return target
  }

  function playPreservingQueue(track: TrackInfo, startMs?: number, expandParts = false) {
    const lookupOptions = {
      getBvid: extractTrackBvid,
      sameTrack: isSameTrackIdentity,
      getGroupMeta: (i: number) => biliGroupMeta[i],
      pendingIndices: pendingIndices(),
    }
    const existingPartIdx = findExistingBiliPartJumpIndex(queue.value, queueIndex.value, track, lookupOptions)
    if (existingPartIdx >= 0) {
      if (existingPartIdx === queueIndex.value && currentTrack.value) {
        if (startMs !== undefined) {
          void play(queue.value[existingPartIdx], 'local', startMs, false, false, false)
        } else {
          claimManualPlaybackIntent()
        }
        return
      }
      manualNext = manualNext.filter(i => i !== existingPartIdx)
      if (shuffleEnabled.value) {
        if (queueIndex.value >= 0) shuffleHistory.push(queueIndex.value)
        shuffleFuture = shuffleFuture.filter(i => i !== existingPartIdx)
      }
      void play(queue.value[existingPartIdx], 'local', startMs ?? 0, false, startMs === undefined, false)
      return
    }

    const suppressExpand = expandParts
      && hasActiveCuratedOrEditedBiliGroup(queue.value, queueIndex.value, track, lookupOptions)
    const target = insertAfterCurrent(track)
    if (target === undefined && startMs === undefined) {
      claimManualPlaybackIntent()
      return
    }
    if (target !== undefined && shuffleEnabled.value && queueIndex.value >= 0) {
      shuffleHistory.push(queueIndex.value)
    }
    const item = queue.value[target ?? queueIndex.value]
    void play(item, 'local', startMs ?? 0, false, startMs === undefined, expandParts && !suppressExpand)
  }

  function addToQueueNext(track: TrackInfo) {
    addTracksToQueueNext([track])
  }

  function addTracksToQueueNext(tracks: TrackInfo[]) {
    if (!tracks.length) return
    const unique = [...new Map(tracks.map(t => [trackPlaybackIdentityKey(t), t])).values()]
    if (!queue.value.length) playPreservingQueue(unique.shift()!)
    for (const track of unique.reverse()) {
      const target = insertAfterCurrent(track)
      if (target !== undefined) {
        manualNext = [target, ...manualNext.filter(i => i !== target)]
        if (shuffleEnabled.value) {
          shuffleBag = shuffleBag.filter(i => i !== target)
          shuffleFuture = shuffleFuture.filter(i => i !== target)
        }
      }
    }
    savePlayerState()
  }

  function addToQueueEnd(track: TrackInfo) {
    addTracksToQueueEnd([track])
  }

  // 批量追加只去重和保存一次，保留 B 站分 P 身份。空队列从第一首开始播放。
  function addTracksToQueueEnd(tracks: TrackInfo[]) {
    if (!tracks.length) return 0
    const start = queue.value.length
    const pending = pendingIndices()
    const seen = new Set(queue.value.filter((_, i) => i === queueIndex.value ||
      (pending ? pending.has(i) : i > queueIndex.value)).map(trackPlaybackIdentityKey))
    const additions = tracks.filter(track => {
      const key = trackPlaybackIdentityKey(track)
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
    if (!additions.length) return 0
    queueRevision++
    queue.value.push(...additions.map(track => ({ ...track })))
    biliGroupMeta.push(...additions.map(() => undefined))
    if (!start) {
      queueIndex.value = 0
      initBiliGroupMetaForQueue(queue.value)
      if (shuffleEnabled.value) rebuildShuffleBag()
      void play(queue.value[0])
    } else {
      shiftIndicesForInsert(start, additions.length, true)
      savePlayerState()
    }
    return additions.length
  }

  // 从队列移除指定索引
  function removeFromQueue(index: number) {
    if (index < 0 || index >= queue.value.length) return
    queueRevision++
    if (queue.value.length === 1) return clearQueue()
    const wasCurrentTrack = index === queueIndex.value
    const wasPlayingOrLoading = isPlaying.value || isLoadingAudio.value

    let successorBeforeSplice = -1
    let needRepeatAllRebuild = false
    if (wasCurrentTrack) {
      cleanManualNext()
      if (manualNext.length > 0) {
        successorBeforeSplice = manualNext.shift()!
      } else if (shuffleEnabled.value) {
        if (shuffleFuture.length > 0) {
          successorBeforeSplice = shuffleFuture.pop()!
        } else if (shuffleBag.length > 0) {
          successorBeforeSplice = shuffleBag.shift()!
        } else if (repeatMode.value === 'all') {
          needRepeatAllRebuild = true
        }
      } else {
        if (index < queue.value.length - 1) {
          successorBeforeSplice = index + 1
        } else if (repeatMode.value === 'all') {
          successorBeforeSplice = 0
        }
      }
    }

    markBiliGroupEditedAt(index)
    shiftIndicesForRemove(index)
    queue.value.splice(index, 1)
    biliGroupMeta.splice(index, 1)

    if (index < queueIndex.value) {
      queueIndex.value--
    } else if (wasCurrentTrack) {
      let nextIdx = successorBeforeSplice >= 0
        ? (successorBeforeSplice > index ? successorBeforeSplice - 1 : successorBeforeSplice)
        : -1
      if (needRepeatAllRebuild && queue.value.length > 0) {
        queueIndex.value = -1
        rebuildShuffleBag()
        if (shuffleBag.length > 0) nextIdx = shuffleBag.shift()!
      }
      if (nextIdx >= 0 && nextIdx < queue.value.length) {
        queueIndex.value = nextIdx
        if (wasPlayingOrLoading) void play(queue.value[queueIndex.value])
        else {
          currentTrack.value = queue.value[queueIndex.value]
          durationMs.value = currentTrack.value.durationMs || 0
          setRenderedPosition(0)
          _needsReload = true
        }
      } else {
        playbackRequestToken++
        playbackStartupWatchdog.cancel()
        isPlaying.value = false
        _interpIsPlaying = false
        isLoadingAudio.value = false
        pendingSeek = null
        void invoke('pause').catch(() => {})
        queueIndex.value = Math.min(index, queue.value.length - 1)
        currentTrack.value = queue.value[queueIndex.value] ?? null
        durationMs.value = currentTrack.value?.durationMs || 0
        setRenderedPosition(0)
        _needsReload = !!currentTrack.value
      }
    }
    savePlayerState()
  }

  // 拖动调整队列顺序，保持当前播放项、手动下一首与 shuffle 索引一致
  function moveQueueItem(fromIndex: number, toIndex: number): boolean {
    const oldCurrent = queueIndex.value
    const wasInManualNext = manualNext.includes(fromIndex)
    const result = reorderQueueItems(queue.value, fromIndex, toIndex, oldCurrent)
    if (!result) return false
    queueRevision++
    markBiliGroupEditedAt(fromIndex)
    markBiliGroupEditedAt(toIndex)
    queue.value = result.items
    const [movedMeta] = biliGroupMeta.splice(fromIndex, 1)
    biliGroupMeta.splice(toIndex, 0, movedMeta)
    queueIndex.value = result.currentIndex
    const remap = (i: number) => remapIndexAfterMove(i, fromIndex, toIndex)
    manualNext = manualNext.map(remap)
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.map(remap)
      shuffleHistory = shuffleHistory.map(remap)
      shuffleFuture = shuffleFuture.map(remap)
    }
    if (fromIndex !== oldCurrent) {
      if (toIndex === result.currentIndex + 1) {
        manualNext = [toIndex, ...manualNext.filter(i => i !== toIndex)]
        if (shuffleEnabled.value) {
          shuffleBag = shuffleBag.filter(i => i !== toIndex)
          shuffleFuture = shuffleFuture.filter(i => i !== toIndex)
        }
      } else if (wasInManualNext) {
        manualNext = manualNext.filter(i => i !== toIndex)
        if (
          shuffleEnabled.value
          && !shuffleBag.includes(toIndex)
          && !shuffleHistory.includes(toIndex)
          && !shuffleFuture.includes(toIndex)
        ) {
          shuffleBag.push(toIndex)
        }
      }
    }
    savePlayerState()
    return true
  }

  function unifyContiguousBiliGroupMeta(anchorIndex: number) {
    if (anchorIndex < 0 || anchorIndex >= queue.value.length) return
    const bvid = extractTrackBvid(queue.value[anchorIndex])
    if (!bvid) return
    let start = anchorIndex
    while (start > 0 && extractTrackBvid(queue.value[start - 1]) === bvid) start -= 1
    let end = anchorIndex + 1
    while (end < queue.value.length && extractTrackBvid(queue.value[end]) === bvid) end += 1
    if (end - start < 2) return
    let baseMeta: QueueBiliGroupMeta | undefined
    let anyComplete = false
    let anyEdited = false
    for (let i = start; i < end; i += 1) {
      const m = biliGroupMeta[i]
      if (m) {
        if (!baseMeta) baseMeta = m
        if (m.complete) anyComplete = true
        if (m.edited) anyEdited = true
      }
    }
    const unified = baseMeta
      ? { ...baseMeta, complete: anyComplete, edited: anyEdited }
      : createBiliGroupMeta(bvid, anyComplete, anyEdited)
    for (let i = start; i < end; i += 1) {
      biliGroupMeta[i] = unified
    }
  }

  // 整组拖动队列中的连续区间（如 B 站多分 P 稿件），自动映射播放游标、手动下一首与随机池
  function moveQueueRange(fromStart: number, fromCount: number, destStart: number): boolean {
    if (fromCount === 1) return moveQueueItem(fromStart, destStart)
    const oldCurrent = queueIndex.value
    const result = reorderQueueRange(queue.value, fromStart, fromCount, destStart, oldCurrent)
    if (!result) return false
    queueRevision++
    queue.value = result.items
    const nextMeta = biliGroupMeta.slice()
    const movedMeta = nextMeta.splice(fromStart, fromCount)
    nextMeta.splice(destStart, 0, ...movedMeta)
    biliGroupMeta = nextMeta
    unifyContiguousBiliGroupMeta(destStart)
    queueIndex.value = result.currentIndex
    const remap = (i: number) => remapIndexAfterRangeMove(i, fromStart, fromCount, destStart)
    manualNext = manualNext.map(remap)
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.map(remap)
      shuffleHistory = shuffleHistory.map(remap)
      shuffleFuture = shuffleFuture.map(remap)
    }
    savePlayerState()
    return true
  }

  // 将队列中同一 B 站稿件被拆散的多段分 P 重新归拢到指定锚点位置
  function mergeSplitBiliGroup(
    bvid: string,
    anchorIndex: number,
  ): { mergedStart: number; mergedCount: number } | null {
    const result = planMergeSplitBiliGroup(queue.value, bvid, anchorIndex, queueIndex.value, {
      getBvid: extractTrackBvid,
      getPartKey: trackPlaybackIdentityKey,
      getPageNumber: track => storedPart(track),
    })
    if (!result) return null
    queueRevision++
    const nextMeta: Array<QueueBiliGroupMeta | undefined> = new Array(result.items.length).fill(undefined)
    result.oldToNew.forEach((newIdx, oldIdx) => {
      nextMeta[newIdx] = biliGroupMeta[oldIdx]
    })
    queue.value = result.items
    biliGroupMeta = nextMeta
    unifyContiguousBiliGroupMeta(result.mergedStart)
    queueIndex.value = result.currentIndex
    const remap = (i: number) => result.oldToNew.get(i) ?? i
    manualNext = manualNext.map(remap)
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.map(remap)
      shuffleHistory = shuffleHistory.map(remap)
      shuffleFuture = shuffleFuture.map(remap)
    }
    savePlayerState()
    return { mergedStart: result.mergedStart, mergedCount: result.mergedCount }
  }

  // 原子移除队列中的连续区间（用于「移除整组」）
  function removeQueueRange(startIndex: number, count: number): boolean {
    if (count <= 0 || startIndex < 0 || startIndex + count > queue.value.length) return false
    if (count === 1) {
      removeFromQueue(startIndex)
      return true
    }
    if (startIndex === 0 && count === queue.value.length) {
      clearQueue()
      return true
    }
    queueRevision++
    const endIndex = startIndex + count
    const wasCurrentInRange = queueIndex.value >= startIndex && queueIndex.value < endIndex
    const wasPlayingOrLoading = isPlaying.value || isLoadingAudio.value

    let successorBeforeSplice = -1
    let needRepeatAllRebuild = false
    if (wasCurrentInRange) {
      cleanManualNext()
      const outsideManualIdx = manualNext.findIndex(i => i < startIndex || i >= endIndex)
      if (outsideManualIdx >= 0) {
        successorBeforeSplice = manualNext.splice(outsideManualIdx, 1)[0]
      } else if (shuffleEnabled.value) {
        const outsideFutureIdx = [...shuffleFuture].reverse().findIndex(i => i < startIndex || i >= endIndex)
        if (outsideFutureIdx >= 0) {
          const realIdx = shuffleFuture.length - 1 - outsideFutureIdx
          successorBeforeSplice = shuffleFuture.splice(realIdx, 1)[0]
        } else {
          const outsideBagIdx = shuffleBag.findIndex(i => i < startIndex || i >= endIndex)
          if (outsideBagIdx >= 0) {
            successorBeforeSplice = shuffleBag.splice(outsideBagIdx, 1)[0]
          } else if (repeatMode.value === 'all') {
            needRepeatAllRebuild = true
          }
        }
      } else if (endIndex < queue.value.length) {
        successorBeforeSplice = endIndex
      } else if (repeatMode.value === 'all') {
        successorBeforeSplice = 0
      }
    }

    for (let i = startIndex; i < endIndex; i += 1) {
      markBiliGroupEditedAt(i)
    }
    const shiftRemove = (list: number[]) => list
      .filter(i => i < startIndex || i >= endIndex)
      .map(i => (i >= endIndex ? i - count : i))
    manualNext = shiftRemove(manualNext)
    if (shuffleEnabled.value) {
      shuffleBag = shiftRemove(shuffleBag)
      shuffleHistory = shiftRemove(shuffleHistory)
      shuffleFuture = shiftRemove(shuffleFuture)
    }

    queue.value.splice(startIndex, count)
    biliGroupMeta.splice(startIndex, count)

    if (queueIndex.value >= endIndex) {
      queueIndex.value -= count
    } else if (wasCurrentInRange) {
      let nextIdx = successorBeforeSplice >= 0
        ? (successorBeforeSplice >= endIndex ? successorBeforeSplice - count : successorBeforeSplice)
        : -1
      if (needRepeatAllRebuild && queue.value.length > 0) {
        queueIndex.value = -1
        rebuildShuffleBag()
        if (shuffleBag.length > 0) nextIdx = shuffleBag.shift()!
      }
      if (nextIdx >= 0 && nextIdx < queue.value.length) {
        queueIndex.value = nextIdx
        if (wasPlayingOrLoading) void play(queue.value[queueIndex.value])
        else {
          currentTrack.value = queue.value[queueIndex.value]
          durationMs.value = currentTrack.value.durationMs || 0
          setRenderedPosition(0)
          _needsReload = true
        }
      } else {
        playbackRequestToken++
        playbackStartupWatchdog.cancel()
        isPlaying.value = false
        _interpIsPlaying = false
        isLoadingAudio.value = false
        pendingSeek = null
        void invoke('pause').catch(() => {})
        queueIndex.value = Math.min(startIndex, queue.value.length - 1)
        currentTrack.value = queue.value[queueIndex.value] ?? null
        durationMs.value = currentTrack.value?.durationMs || 0
        setRenderedPosition(0)
        _needsReload = !!currentTrack.value
      }
    }
    savePlayerState()
    return true
  }

  function scheduleQueueItemNext(index: number): boolean {
    if (index < 0 || index >= queue.value.length || index === queueIndex.value) return false
    const current = queueIndex.value
    const target = current < 0 ? 0 : (index < current ? current : current + 1)
    if (index !== target) {
      return moveQueueItem(index, target)
    }
    manualNext = [index, ...manualNext.filter(i => i !== index)]
    if (shuffleEnabled.value) {
      shuffleBag = shuffleBag.filter(i => i !== index)
      shuffleFuture = shuffleFuture.filter(i => i !== index)
    }
    savePlayerState()
    return true
  }

  function clearQueue() {
    queueRevision++
    queueReplaceGeneration.value++
    claimManualPlaybackIntent()
    void pause()
    previousQueue = undefined
    canRestoreQueue.value = false
    sourceKey = ''
    manualNext = []
    biliGroupMeta = []
    currentTrack.value = null
    durationMs.value = 0
    setRenderedPosition(0)
    hasPlaybackSession.value = false
    queue.value = []
    queueIndex.value = -1
    shuffleBag = []
    shuffleHistory = []
    shuffleFuture = []
    savePlayerState()
  }

  // 编辑当前曲目信息
  let originalTrackInfo: TrackInfo | null = null

  function updateCurrentTrackInfo(patch: Partial<TrackInfo>) {
    if (!currentTrack.value) return
    if (!originalTrackInfo) {
      originalTrackInfo = { ...currentTrack.value }
    }
    currentTrack.value = { ...currentTrack.value, ...patch }
  }

  /** 更新当前来源分 P，不覆盖同一投稿内其他 CID。 */
  function patchCurrentTrackSyncPayload(
    nextPayload: Record<string, unknown> | null | undefined,
  ) {
    if (!currentTrack.value) return
    const payload = nextPayload ? { ...nextPayload } : undefined
    const old = currentTrack.value
    updateCurrentTrackInfo({ syncPayload: payload })
    queue.value = queue.value.map((item) =>
      isSameTrackIdentity(item, old) ? { ...item, syncPayload: payload } : item,
    )
  }

  function restoreOriginalTrackInfo() {
    if (originalTrackInfo && currentTrack.value) {
      currentTrack.value = { ...originalTrackInfo }
      originalTrackInfo = null
    }
  }

  function hasOriginalTrackInfo() {
    return originalTrackInfo !== null
  }

  function handleDownloadedFileRemoved(trackId: string, filePath?: string) {
    if (!currentTrack.value || downloadKey(currentTrack.value) !== trackId) return
    if (filePath && _currentLoadedFromDownloadPath && _currentLoadedFromDownloadPath !== filePath) return

    _currentLoadedFromDownloadPath = null
    isPlayingFromDownload.value = false
    lastUrlResolveTime = 0
    if (!isPlaying.value) {
      _needsReload = true
    }
  }

  // 用指定音质重新播放当前曲目（保持进度）
  async function replayWithQuality() {
    const track = currentTrack.value
    if (!track) return
    const pos = positionMs.value
    const wasPlaying = isPlaying.value
    const sourceSettings = playbackSourceSettings()
    playbackPrefetchManager.clearForTrack(track, sourceSettings)
    playbackUrlResolver.invalidate(track, sourceSettings)
    lastUrlResolveTime = 0
    playError.value = null
    await play(track, 'local', pos, true)
    if (playError.value) {
      throw new Error(playError.value)
    }
    if (!wasPlaying && currentTrack.value?.id === track.id) {
      await pause('local')
    }
  }

  // 初始化：恢复持久化状态
  loadPlayerState()
  void applyPersistedSettings()

  return {
    isPlaying, currentTrack, positionMs, durationMs, queue, queueIndex,
    repeatMode, shuffleEnabled, volume, lyrics, playError, isLoadingAudio, isLoadingAudioSlow,
    hasPlaybackSession,
    audioLevel, beatImpulse, audioInfo, isPlayingFromDownload, isPlayingFromCache,
    lastCommandSource, lastSeekCommand, isRemoteSyncGuardActive,
    playbackSpeed, currentStreamUrl,
    sleepTimerMode, sleepRemainingSeconds, sleepTimerEndMs, sleepTimerTotalSeconds,
    sleepTimerFinishCurrentOnExpiry, isSleepTimerActive,
    loudnessGainMb, equalizerEnabled, equalizerPresetId, equalizerBands, hasActiveEffects,
    progress, interpolatedPositionMs, interpolatedProgress,
    currentTimeFormatted, durationFormatted,
    play, togglePlayPause, pause, resume, seekTo, next, previous,
    claimManualPlaybackIntent, isManualPlaybackIntentCurrent,
    flushPlayerState, currentRenderedPosition,
    toggleRepeatMode, toggleShuffle, cyclePlayMode, applyListenTogetherPlaybackMode,
    playMode, setVolume, setSpeed, setListenTogetherSyncPlaybackRate, getCurrentStreamUrl,
    setLoudnessGain, setEqualizer, setEqualizerPreset, resetAudioEffects,
    applyPersistedSettings, initMediaCommands,
    startSleepTimer, extendSleepTimer, startSleepTimerEndOfTrack, startSleepTimerEndOfQueue,
    cancelSleepTimer, setSleepTimerFinishCurrentOnExpiry,
    playSourceList, playListRow, addTracksToQueueNext, jumpTo, canRestoreQueue, restorePreviousQueue,
    playAll, playPreservingQueue, playSearchResult, shufflePlay, applyRemoteQueue, addToQueueNext, addToQueueEnd, addTracksToQueueEnd, removeFromQueue, removeQueueRange, moveQueueItem, moveQueueRange, mergeSplitBiliGroup, scheduleQueueItemNext, isScheduledNext, resolveNextTrackIndex, queueReplaceGeneration, clearQueue,
    prefetchPlaybackTracks,
    updateCurrentTrackInfo, patchCurrentTrackSyncPayload, restoreOriginalTrackInfo, hasOriginalTrackInfo,
    handleDownloadedFileRemoved, replayWithQuality,
  }
})

async function playDownloadedFile(
  path: string,
  durationHintMs: number,
  useCrossfade: boolean,
  fadeOutMs: number,
  fadeInMs: number,
  requestGeneration: number,
  startPositionMs = 0,
): Promise<number> {
  if (useCrossfade) {
    return invoke<number>('crossfade_file', {
      path,
      durationHintMs,
      fadeOutMs,
      fadeInMs,
      requestGeneration,
    })
  }
  return invoke<number>('play_file', {
    path,
    durationHintMs,
    startPositionMs: Math.max(0, Math.round(startPositionMs)),
    requestGeneration,
  })
}

async function playRemoteUrl(
  url: string,
  durationHintMs: number,
  useCrossfade: boolean,
  fadeOutMs: number,
  fadeInMs: number,
  requestGeneration: number,
  startPositionMs = 0,
  cacheKey?: string,
  expectedContentLength?: number,
): Promise<number> {
  const safeStartMs = Math.max(0, Math.round(startPositionMs))
  const cacheLimitBytes = playbackCacheLimitBytes()
  if (useCrossfade) {
    try {
      return await invoke<number>('crossfade_url_streaming', {
        url,
        durationHintMs,
        fadeOutMs,
        fadeInMs,
        cacheKey,
        cacheLimitBytes,
        expectedContentLength,
        requestGeneration,
      })
    } catch (streamError) {
      if (requestGeneration !== playbackRequestToken) throw streamError
      log.warn(
        'streaming playback failed, falling back to temp-file playback:',
        summarizeLogError(streamError),
      )
      return invoke<number>('crossfade_url_fast', {
        url,
        durationHintMs,
        fadeOutMs,
        fadeInMs,
        cacheKey,
        cacheLimitBytes,
        expectedContentLength,
        requestGeneration,
      })
    }
  }

  try {
    return await invoke<number>('play_url_streaming', {
      url,
      durationHintMs,
      startPositionMs: safeStartMs,
      cacheKey,
      cacheLimitBytes,
      expectedContentLength,
      requestGeneration,
    })
  } catch (streamError) {
    if (requestGeneration !== playbackRequestToken) throw streamError
    log.warn(
      'streaming playback failed, falling back to temp-file playback:',
      summarizeLogError(streamError),
    )
    return invoke<number>('play_url_fast', {
      url,
      durationHintMs,
      startPositionMs: safeStartMs,
      cacheKey,
      cacheLimitBytes,
      expectedContentLength,
      requestGeneration,
    })
  }
}

interface CachedRemoteAudioResult {
  durationMs: number
  source: 'netease' | 'qq' | 'bilibili' | 'youtube'
  qualityKey: string
}

async function playCachedRemoteAudioCandidates(
  candidates: PlaybackCacheReadCandidate[],
  durationHintMs: number,
  useCrossfade: boolean,
  fadeOutMs: number,
  fadeInMs: number,
  requestGeneration: number,
  startPositionMs = 0,
): Promise<CachedRemoteAudioResult | null> {
  if (candidates.length === 0) return null
  return invoke<CachedRemoteAudioResult | null>('play_cached_audio_candidates', {
    request: {
      candidates,
      durationHintMs,
      startPositionMs: Math.max(0, Math.round(startPositionMs)),
      useCrossfade,
      fadeOutMs,
      fadeInMs,
      cacheLimitBytes: playbackCacheLimitBytes(),
      requestGeneration,
    },
  })
}

function playbackCacheLimitBytes(): number {
  const settings = useSettingsStore()
  const cacheSizeMb = Math.min(
    MAX_MEDIA_CACHE_SIZE_MB,
    Math.max(MIN_MEDIA_CACHE_SIZE_MB, settings.maxCacheSize),
  )
  return Math.round(cacheSizeMb * 1024 * 1024)
}
