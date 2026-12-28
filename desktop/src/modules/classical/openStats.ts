import type { TrackStat } from '@/stores/playbackStats'
import type { RecordingRecognition } from './types'

export type OpenStatsSource = 'bilibili' | 'netease' | 'youtube' | 'qq' | 'local' | 'other'

export interface OpenStatsEntry {
  source: OpenStatsSource
  composerId?: string
  workIds?: string[]
  clusterId?: string
  performerIds?: string[]
  listenMs: number
  plays: number
}

export interface OpenStatsDayPayload {
  day: string
  entries: OpenStatsEntry[]
}

export interface LocalDailyStatsBucket {
  day: string
  items: TrackStat[]
}

export interface OpenStatsPreviewSummary {
  dayCount: number
  entryCount: number
  totalListenMs: number
  totalPlays: number
  recognizedEntryCount: number
  sources: Partial<Record<OpenStatsSource, number>>
  days: OpenStatsDayPayload[]
}

const ENTITY_ID_RE = /^(?:local|wd|oo|mb):[a-zA-Z0-9._~-]{1,96}$/
const CLUSTER_ID_RE = /^(?:ref:(?:local|mb|wd|oo):[a-zA-Z0-9._~-]{1,96}|take:[a-f0-9]{64})$/
const DAY_RE = /^\d{4}-\d{2}-\d{2}$/
const EARLIEST_DAY = '2025-01-01'
const MAX_DAILY_LISTEN_MS = 24 * 60 * 60 * 1000
const MAX_DAILY_PLAYS = 1000
const MAX_PLAYS_PER_ENTRY = 500
const MAX_ENTRIES_PER_DAY = 100
const MAX_WORKS_PER_ENTRY = 8
const MAX_PERFORMERS_PER_ENTRY = 12
const MIN_ENTRY_LISTEN_MS = 1000

export const OPEN_STATS_SOURCE_LABELS: Record<OpenStatsSource, string> = {
  bilibili: 'B 站',
  netease: '网易云',
  youtube: 'YouTube',
  qq: 'QQ 音乐',
  local: '本地',
  other: '其他',
}

export function normalizeOpenStatsSource(raw?: string | null): OpenStatsSource {
  const value = (raw || '').trim().toLowerCase()
  if (value === 'bilibili' || value === 'bili') return 'bilibili'
  if (value === 'netease') return 'netease'
  if (value === 'youtube' || value === 'youtube_music' || value === 'ytmusic') return 'youtube'
  if (value === 'qq' || value === 'qqmusic') return 'qq'
  if (value === 'local') return 'local'
  return 'other'
}

export function resolveOpenStatsSourceFromItem(item: Pick<TrackStat, 'id' | 'album' | 'mediaUri'>): OpenStatsSource {
  const idPrefix = String(item.id || '').split(':')[0].toLowerCase()
  if (idPrefix === 'bilibili' || idPrefix === 'netease' || idPrefix === 'qq' || idPrefix === 'qqmusic' || idPrefix === 'youtube' || idPrefix === 'youtube_music' || idPrefix === 'local') {
    return normalizeOpenStatsSource(idPrefix)
  }
  const album = (item.album || '').toLowerCase()
  if (album.startsWith('bilibili|')) return 'bilibili'
  if (album.startsWith('netease')) return 'netease'
  if (album.startsWith('qq')) return 'qq'
  if (item.mediaUri?.startsWith('ytmusic://')) return 'youtube'
  if (item.mediaUri?.startsWith('content:') || item.mediaUri?.startsWith('file:')) return 'local'
  return 'other'
}

function uniqueValidIds(ids: string[], maxLen: number): string[] {
  const out: string[] = []
  const seen = new Set<string>()
  for (const raw of ids) {
    const id = raw.trim()
    if (!ENTITY_ID_RE.test(id) || seen.has(id)) continue
    seen.add(id)
    out.push(id)
  }
  return out.sort().slice(0, maxLen)
}

export function recognitionToCanonicalIds(recognition?: RecordingRecognition | null): {
  composerId?: string
  workIds?: string[]
  clusterId?: string
  performerIds?: string[]
} {
  if (!recognition || recognition.kind !== 'PERFORMANCE') return {}

  const out: {
    composerId?: string
    workIds?: string[]
    clusterId?: string
    performerIds?: string[]
  } = {}

  const rawComposerId =
    recognition.composer?.id ??
    (recognition.programComposers.length === 1 ? recognition.programComposers[0].id : undefined)
  if (rawComposerId && ENTITY_ID_RE.test(rawComposerId)) {
    out.composerId = rawComposerId
  }

  const workIds = uniqueValidIds(recognition.works.map(w => w.id), MAX_WORKS_PER_ENTRY)
  if (workIds.length > 0) out.workIds = workIds

  const rawClusterId = recognition.performanceCluster?.id
  if (rawClusterId && CLUSTER_ID_RE.test(rawClusterId)) {
    out.clusterId = rawClusterId
  }

  const performerIds = uniqueValidIds(recognition.performers.map(p => p.id), MAX_PERFORMERS_PER_ENTRY)
  if (performerIds.length > 0) out.performerIds = performerIds

  return out
}

function entryKey(e: OpenStatsEntry): string {
  return [
    e.source,
    e.composerId || '',
    (e.workIds || []).join(','),
    e.clusterId || '',
    (e.performerIds || []).join(','),
  ].join('|')
}

export function buildOpenStatsDays(
  dailyBuckets: LocalDailyStatsBucket[],
  recognizeItem: (item: TrackStat) => RecordingRecognition | null | undefined,
  opts?: { maxDay?: string },
): OpenStatsDayPayload[] {
  const maxDay = opts?.maxDay || new Date(Date.now() + 86_400_000).toISOString().slice(0, 10)
  const daysOut: OpenStatsDayPayload[] = []

  for (const bucket of dailyBuckets) {
    if (!DAY_RE.test(bucket.day) || bucket.day < EARLIEST_DAY || bucket.day > maxDay) continue
    const merged = new Map<string, OpenStatsEntry>()

    for (const item of bucket.items) {
      const listenMs = Math.floor(item.totalListenMs || 0)
      if (listenMs < MIN_ENTRY_LISTEN_MS) continue
      const plays = Math.min(Math.max(Math.floor(item.playCount || 0), 0), MAX_PLAYS_PER_ENTRY)
      const source = resolveOpenStatsSourceFromItem(item)
      const canonical = recognitionToCanonicalIds(recognizeItem(item))
      const entry: OpenStatsEntry = {
        source,
        ...canonical,
        listenMs: Math.min(listenMs, MAX_DAILY_LISTEN_MS),
        plays,
      }
      const key = entryKey(entry)
      const prev = merged.get(key)
      if (prev) {
        prev.listenMs = Math.min(prev.listenMs + entry.listenMs, MAX_DAILY_LISTEN_MS)
        prev.plays = Math.min(prev.plays + entry.plays, MAX_PLAYS_PER_ENTRY)
      } else {
        merged.set(key, entry)
      }
    }

    const sorted = [...merged.values()]
      .sort((a, b) => b.listenMs - a.listenMs)
      .slice(0, MAX_ENTRIES_PER_DAY)

    const entries: OpenStatsEntry[] = []
    let dayMs = 0
    let dayPlays = 0
    for (const candidate of sorted) {
      const remainingMs = MAX_DAILY_LISTEN_MS - dayMs
      if (remainingMs < MIN_ENTRY_LISTEN_MS) break
      const listenMs = Math.min(candidate.listenMs, remainingMs)
      const plays = Math.min(candidate.plays, MAX_DAILY_PLAYS - dayPlays)
      dayMs += listenMs
      dayPlays += plays
      entries.push({ ...candidate, listenMs, plays })
    }

    if (entries.length > 0) {
      daysOut.push({ day: bucket.day, entries })
    }
  }

  return daysOut.sort((a, b) => a.day.localeCompare(b.day))
}

export function summarizeOpenStatsDays(days: OpenStatsDayPayload[]): OpenStatsPreviewSummary {
  let entryCount = 0
  let totalListenMs = 0
  let totalPlays = 0
  let recognizedEntryCount = 0
  const sources: Partial<Record<OpenStatsSource, number>> = {}

  for (const day of days) {
    for (const entry of day.entries) {
      entryCount++
      totalListenMs += entry.listenMs
      totalPlays += entry.plays
      sources[entry.source] = (sources[entry.source] || 0) + entry.listenMs
      if (entry.composerId || entry.workIds?.length || entry.clusterId || entry.performerIds?.length) {
        recognizedEntryCount++
      }
    }
  }

  return {
    dayCount: days.length,
    entryCount,
    totalListenMs,
    totalPlays,
    recognizedEntryCount,
    sources,
    days,
  }
}
