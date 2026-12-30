import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { t } from '@/i18n'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { usePlaybackStatsStore, type TrackStat } from '@/stores/playbackStats'
import { statToTrackInfo } from '@/modules/classical/smartPlaylists'
import { basicSourceFromTrack } from '@/modules/classical/recognitionEngine'
import {
  buildOpenStatsDays,
  summarizeOpenStatsDays,
  type LocalDailyStatsBucket,
  type OpenStatsEntry,
  type OpenStatsPreviewSummary,
} from '@/modules/classical/openStats'

const ENABLED_KEY = 'mov_open_stats_enabled'
const LAST_UPLOAD_KEY = 'mov_open_stats_last_upload'
const AUTO_UPLOAD_INTERVAL_MS = 6 * 60 * 60 * 1000 // 6 hours
const CHECK_TICK_MS = 60 * 60 * 1000 // check hourly
const STARTUP_DELAY_MS = 30_000

export interface OpenStatsMineDay {
  day: string
  entryCount: number
  listenMs: number
  plays: number
  updatedAt: number
  entries: OpenStatsEntry[]
}

export interface OpenStatsMine {
  totalDays: number
  totalListenMs: number
  totalPlays: number
  days: OpenStatsMineDay[]
}

export interface OpenStatsSummaryRow {
  id: string
  listenMs: number
  plays: number
  listeners: number
}

export interface OpenStatsSummaryItemRow {
  source: string
  itemId: string
  listenMs: number
  plays: number
  listeners: number
}

export interface OpenStatsCommunitySummary {
  available: boolean
  threshold: number
  period: string
  from: string
  to: string
  participants?: number
  totalListenMs?: number
  totalPlays?: number
  composers?: OpenStatsSummaryRow[]
  works?: OpenStatsSummaryRow[]
  recordings?: OpenStatsSummaryRow[]
  performers?: OpenStatsSummaryRow[]
  items?: OpenStatsSummaryItemRow[]
  sources?: Record<string, { listenMs: number; plays: number; listeners: number }>
}

function readBool(key: string): boolean {
  try {
    return localStorage.getItem(key) === '1'
  } catch {
    return false
  }
}

function readNumber(key: string): number {
  try {
    const val = Number(localStorage.getItem(key) || '0')
    return Number.isFinite(val) && val > 0 ? val : 0
  } catch {
    return 0
  }
}

export const useOpenStatsStore = defineStore('openStats', () => {
  const enabled = ref(readBool(ENABLED_KEY))
  const hasExplicitChoice = ref(
    typeof window !== 'undefined' && localStorage.getItem(ENABLED_KEY) !== null,
  )
  const lastUploadedAt = ref(readNumber(LAST_UPLOAD_KEY))
  const hasRemoteToken = ref(false)
  const busy = ref(false)
  const status = ref('')
  const error = ref('')

  let startupTimer: ReturnType<typeof setTimeout> | null = null
  let periodicTimer: ReturnType<typeof setInterval> | null = null
  let connected = false

  function setEnabled(next: boolean) {
    enabled.value = next
    hasExplicitChoice.value = true
    error.value = ''
    try {
      localStorage.setItem(ENABLED_KEY, next ? '1' : '0')
    } catch {
      // ignore storage failure
    }
    if (next) {
      status.value = t('open_stats.preparing')
      void uploadNow(30, false)
    } else {
      status.value = ''
    }
  }

  async function refreshTokenStatus() {
    try {
      const res = await invoke<{ hasToken: boolean }>('mov_open_stats_status')
      hasRemoteToken.value = Boolean(res?.hasToken)
    } catch {
      hasRemoteToken.value = false
    }
  }

  async function buildPreview(days = 30): Promise<OpenStatsPreviewSummary> {
    const catalog = useClassicalCatalogStore()
    const stats = usePlaybackStatsStore()
    await Promise.allSettled([catalog.ensureLoaded(), stats.flushFinal()])
    const raw = await invoke<LocalDailyStatsBucket[]>('mov_local_daily_stats', { days })
    const engine = catalog.compiled?.engine
    const payloads = buildOpenStatsDays(raw, (item: TrackStat) => {
      if (!engine) return null
      const track = statToTrackInfo(item)
      if (!track) return null
      try {
        return engine.recognizeListening(basicSourceFromTrack(track))
      } catch {
        return null
      }
    })
    return summarizeOpenStatsDays(payloads)
  }

  async function uploadNow(days = 30, force = true): Promise<boolean> {
    if (!enabled.value || busy.value) return false
    if (!force && lastUploadedAt.value > 0 && Date.now() - lastUploadedAt.value < AUTO_UPLOAD_INTERVAL_MS) {
      return false
    }
    busy.value = true
    error.value = ''
    try {
      const preview = await buildPreview(days)
      if (preview.days.length === 0) {
        status.value = t('open_stats.no_recent_records')
        return false
      }
      const res = await invoke<{ ok: boolean; acceptedDays: number; updatedAt?: number }>(
        'mov_open_stats_upload',
        { days: preview.days },
      )
      const ts = res.updatedAt || Date.now()
      lastUploadedAt.value = ts
      hasRemoteToken.value = true
      try {
        localStorage.setItem(LAST_UPLOAD_KEY, String(ts))
      } catch {
        // ignore
      }
      status.value = t('open_stats.uploaded_summary', {
        days: res.acceptedDays,
        minutes: Math.floor(preview.totalListenMs / 60000),
      })
      return true
    } catch (e) {
      error.value = t('open_stats.upload_failed', { error: String(e) })
      return false
    } finally {
      busy.value = false
    }
  }

  async function fetchMine(): Promise<OpenStatsMine> {
    return await invoke<OpenStatsMine>('mov_open_stats_mine')
  }

  async function fetchSummary(period: 'week' | 'month' | 'year' = 'month'): Promise<OpenStatsCommunitySummary> {
    return await invoke<OpenStatsCommunitySummary>('mov_open_stats_summary', { period })
  }

  async function withdrawAll(): Promise<number> {
    busy.value = true
    error.value = ''
    try {
      const res = await invoke<{ ok: boolean; deletedDays: number }>('mov_open_stats_withdraw_all')
      enabled.value = false
      hasRemoteToken.value = false
      lastUploadedAt.value = 0
      try {
        localStorage.setItem(ENABLED_KEY, '0')
        localStorage.removeItem(LAST_UPLOAD_KEY)
      } catch {
        // ignore
      }
      status.value = res.deletedDays > 0
        ? t('open_stats.withdrawn_days', { days: res.deletedDays })
        : t('open_stats.withdrawn_empty')
      return res.deletedDays || 0
    } catch (e) {
      error.value = t('open_stats.withdraw_failed_detail', { error: String(e) })
      throw e
    } finally {
      busy.value = false
    }
  }

  function onOnline() {
    if (enabled.value) void uploadNow(30, false)
  }

  function connect(): () => void {
    if (connected) return () => {}
    connected = true
    void refreshTokenStatus()
    startupTimer = setTimeout(() => {
      if (enabled.value) void uploadNow(30, false)
    }, STARTUP_DELAY_MS)
    periodicTimer = setInterval(() => {
      if (enabled.value) void uploadNow(30, false)
    }, CHECK_TICK_MS)
    window.addEventListener('online', onOnline)

    return () => {
      connected = false
      if (startupTimer) clearTimeout(startupTimer)
      if (periodicTimer) clearInterval(periodicTimer)
      startupTimer = null
      periodicTimer = null
      window.removeEventListener('online', onOnline)
    }
  }

  return {
    enabled,
    hasExplicitChoice,
    lastUploadedAt,
    hasRemoteToken,
    busy,
    status,
    error,
    setEnabled,
    refreshTokenStatus,
    buildPreview,
    uploadNow,
    fetchMine,
    fetchSummary,
    withdrawAll,
    connect,
  }
})
