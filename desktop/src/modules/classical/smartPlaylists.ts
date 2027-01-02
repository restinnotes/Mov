// Mobile-aligned Smart Playlists & Listening Sources module.
// Delegates normalization, recognition, listening aggregation, and ordering to
// the 1:1 Android classical core modules so desktop obeys mobile business rules.

import type { TrackInfo } from '@/stores/player'
import type { TrackStat } from '@/stores/playbackStats'
import type { PlayedEntry } from '@/stores/history'
import { canonicalBilibiliBvid } from '../markers/domain.ts'
import { extractTrackBvid, extractTrackCid } from '../playback/biliParts.ts'
import { normalizeCatalogKey } from './catalogFold.ts'
import {
  BootstrapDictionary,
  FullCatalogDictionary,
  RecognitionEngine,
  basicSourceFromTrack,
  type ObservedBiliEvidence,
  type RawBootstrapJson,
  type RawFullCatalogJson,
} from './recognitionEngine.ts'
import {
  classicalListeningRows,
  inferNaturalPartOrder,
  orderPlaylistTracks,
  recognitionRecordingWork,
  type ListeningDimension,
  type SourceMeasure,
} from './presentation.ts'
import type {
  ClassicalDictionary,
  ClassicalMetadataLanguage,
  Composer,
  Performer,
  RecordingRecognition,
  Work,
} from './types.ts'
import { localizeEntityName } from './metadataLanguage.ts'

export { normalizeCatalogKey, inferNaturalPartOrder }

export type SmartTopicDimension = 'composer' | 'performer' | 'work'

export interface ListeningTrackItem {
  canonicalKey: string
  track: TrackInfo
  listenMs: number
  playCount: number
  lastPlayedAt: number
}

export interface SmartPlaylistTopic {
  key: string
  dimension: SmartTopicDimension
  entityId: string
  name: string
  composerName?: string
  totalListenMs: number
  totalPlays: number
  tracks: ListeningTrackItem[]
  coverUrl: string
}

export type SmartSortMode = 'listenTime' | 'playCount'

export interface CompiledClassicalCatalog {
  raw: RawBootstrapJson
  dictionary: ClassicalDictionary
  engine: RecognitionEngine
  isFull?: boolean
}

export function compileClassicalCatalog(raw: RawBootstrapJson): CompiledClassicalCatalog {
  const dictionary = new BootstrapDictionary(raw)
  const engine = new RecognitionEngine(dictionary)
  return { raw, dictionary, engine, isFull: false }
}

export function compileFullClassicalCatalog(
  fullRaw: RawFullCatalogJson,
  bootstrapRaw: RawBootstrapJson = {},
): CompiledClassicalCatalog {
  const dictionary = new FullCatalogDictionary(fullRaw)
  const engine = new RecognitionEngine(dictionary)
  return { raw: bootstrapRaw, dictionary, engine, isFull: true }
}

/**
 * 将后端 TrackStat 还原为可播放的 TrackInfo。
 * 修复了 Android 同步下来的 B 站曲目 album 形如 "Bilibili||BV1b2YKerEbq"（无 cid）
 * 或 "Bilibili|30758733016|BV1Hj3czDE3x|投稿标题" 时 id 为 Android 数值哈希无法直播的问题。
 */
export function statToTrackInfo(item: TrackStat): TrackInfo | null {
  const album = item.album || ''
  const mediaUri = item.mediaUri || ''
  const rawId = String(item.id || '')

  // 1. Bilibili：优先从 album 或 id 解析真实 BVID / CID / 投稿标题
  const biliAlbum = album.match(/^Bilibili\|(\d*)\|([^|]+)(?:\|(.*))?$/i)
  const cidOnlyAlbum = !biliAlbum ? album.match(/^Bilibili\|(\d+)$/i) : null
  const idBili = rawId.match(/^bilibili:([^:]+)/i)
  const bvid = canonicalBilibiliBvid(biliAlbum?.[2] || idBili?.[1] || '')
  if (bvid || album.startsWith('Bilibili|') || rawId.startsWith('bilibili:')) {
    const cidStr = (biliAlbum?.[1] || cidOnlyAlbum?.[1] || '').trim()
    const cid = cidStr ? Number(cidStr) : 0
    const hasCid = Number.isSafeInteger(cid) && cid > 0
    const rawParts = album.split('|')
    const hasTrailingRootCid = rawParts.length >= 5 && /^\d+$/.test(rawParts[rawParts.length - 1].trim())
    const submissionTitle = (hasTrailingRootCid ? rawParts.slice(3, -1).join('|') : (biliAlbum?.[3] || '')).trim()
    const validRawId = rawId && rawId !== '0' ? rawId : ''
    const resolvedId = bvid
      ? `bilibili:${bvid}`
      : (validRawId.startsWith('bilibili:')
          ? validRawId
          : (validRawId ? `bilibili:${validRawId}` : (hasCid ? `bilibili:cid:${cid}` : '')))
    if (!resolvedId) return null
    return {
      id: resolvedId,
      title: item.name || submissionTitle || resolvedId,
      artist: item.artist || '',
      album,
      durationMs: Math.max(0, Number(item.durationMs || 0)),
      coverUrl: item.coverUrl || '',
      audioUrl: '',
      source: 'bilibili',
      addedAt: 0,
      syncPayload: {
        ...(bvid ? { bvid } : {}),
        ...(hasCid ? { subAudioId: String(cid) } : {}),
        ...(submissionTitle ? { submissionTitle } : {}),
      },
    }
  }

  // 2. YouTube：ytmusic://video/<vid> 或 youtube:<vid>
  const ytUri = mediaUri.match(/ytmusic:\/\/video\/([A-Za-z0-9_-]{11})/i)
  const ytId = rawId.match(/^youtube:([A-Za-z0-9_-]{11})/i)
  if (ytUri || ytId || album.toLowerCase().startsWith('youtube')) {
    const vid = ytUri?.[1] || ytId?.[1] || rawId.replace(/^youtube:/i, '')
    if (vid) {
      return {
        id: `youtube:${vid}`,
        title: item.name || vid,
        artist: item.artist || '',
        album,
        durationMs: Math.max(0, Number(item.durationMs || 0)),
        coverUrl: item.coverUrl || '',
        audioUrl: '',
        source: 'youtube',
        addedAt: 0,
      }
    }
  }

  // 3. NetEase
  if (rawId.startsWith('netease:') || (item.identityKey || '').includes('|netease|')) {
    const neId = rawId.replace(/^netease:/i, '')
    if (neId) {
      return {
        id: `netease:${neId}`,
        title: item.name || neId,
        artist: item.artist || '',
        album,
        durationMs: Math.max(0, Number(item.durationMs || 0)),
        coverUrl: item.coverUrl || '',
        audioUrl: '',
        source: 'netease',
        addedAt: 0,
      }
    }
  }

  // 4. Local / QQ / Other
  if (!rawId && !item.name) return null
  const prefix = rawId.split(':')[0]
  const source = (['qq', 'local', 'netease', 'bilibili', 'youtube'].includes(prefix)
    ? prefix
    : (mediaUri.startsWith('file:') ? 'local' : 'netease')) as TrackInfo['source']
  return {
    id: rawId.includes(':') ? rawId : `${source}:${rawId}`,
    title: item.name || rawId,
    artist: item.artist || '',
    album,
    durationMs: Math.max(0, Number(item.durationMs || 0)),
    coverUrl: item.coverUrl || '',
    audioUrl: mediaUri,
    source,
    addedAt: 0,
  }
}

export function canonicalListeningKey(track: TrackInfo): string {
  const bvid = extractTrackBvid(track)
  if (bvid) {
    const cid = extractTrackCid(track)
    if (cid) return `bilibili:${bvid}:${cid}`
    return `bilibili:${bvid}:${normalizeCatalogKey(track.title)}`
  }
  const id = (track.id || '').trim()
  if (id.startsWith('youtube:') || id.startsWith('netease:') || id.startsWith('qq:') || id.startsWith('local:')) {
    return id.toLowerCase()
  }
  return `${track.source || 'unknown'}:${id || normalizeCatalogKey(track.title)}:${normalizeCatalogKey(track.album || '')}`
}

/**
 * 合并 playbackStats（全部周期）与 history（最近播放）为统一听歌来源列表。
 */
export function mergeListeningSources(
  statsItems: TrackStat[],
  historyEntries: PlayedEntry[],
): ListeningTrackItem[] {
  const merged = new Map<string, ListeningTrackItem>()
  const biliByCid = new Map<number, TrackInfo>()

  const rememberBiliWithBvid = (track: TrackInfo) => {
    const bvid = extractTrackBvid(track)
    const cid = extractTrackCid(track)
    if (bvid && cid && !biliByCid.has(cid)) biliByCid.set(cid, track)
  }

  for (const entry of historyEntries) {
    if (entry?.track) rememberBiliWithBvid(entry.track)
  }
  const normalizedStats: Array<{ stat: TrackStat; track: TrackInfo }> = []
  for (const stat of statsItems) {
    const track = statToTrackInfo(stat)
    if (!track || !track.title.trim()) continue
    rememberBiliWithBvid(track)
    normalizedStats.push({ stat, track })
  }

  const healBiliTrackByCid = (track: TrackInfo): TrackInfo => {
    if (extractTrackBvid(track)) return track
    const cid = extractTrackCid(track)
    if (!cid) return track
    const donor = biliByCid.get(cid)
    if (!donor) return track
    const donorBvid = extractTrackBvid(donor)
    if (!donorBvid) return track
    return {
      ...track,
      id: `bilibili:${donorBvid}`,
      album: donor.album || track.album,
      coverUrl: track.coverUrl || donor.coverUrl,
      syncPayload: {
        ...donor.syncPayload,
        ...track.syncPayload,
        bvid: donorBvid,
        subAudioId: String(cid),
      },
    }
  }

  for (const { stat, track: rawTrack } of normalizedStats) {
    const track = healBiliTrackByCid(rawTrack)
    const key = canonicalListeningKey(track)
    const existing = merged.get(key)
    const listenMs = Math.max(0, Number(stat.totalListenMs || 0))
    const playCount = Math.max(0, Number(stat.playCount || 0))
    const lastPlayedAt = Math.max(0, Number(stat.lastPlayedAt || 0))
    if (existing) {
      existing.listenMs = Math.max(existing.listenMs, listenMs)
      existing.playCount = Math.max(existing.playCount, playCount)
      existing.lastPlayedAt = Math.max(existing.lastPlayedAt, lastPlayedAt)
      if (!existing.track.coverUrl && track.coverUrl) existing.track.coverUrl = track.coverUrl
      if (existing.track.album.length < track.album.length) existing.track.album = track.album
    } else {
      merged.set(key, {
        canonicalKey: key,
        track,
        listenMs,
        playCount: playCount > 0 ? playCount : (listenMs > 0 ? 1 : 0),
        lastPlayedAt,
      })
    }
  }

  for (const entry of historyEntries) {
    if (!entry?.track?.title?.trim()) continue
    const track = entry.track
    const key = canonicalListeningKey(track)
    const existing = merged.get(key)
    const playedAt = Math.max(0, Number(entry.playedAt || 0))
    if (existing) {
      existing.lastPlayedAt = Math.max(existing.lastPlayedAt, playedAt)
      if (existing.playCount <= 0) existing.playCount = 1
      if (!existing.track.coverUrl && track.coverUrl) existing.track.coverUrl = track.coverUrl
      if (track.album && track.album.length > existing.track.album.length) {
        existing.track.album = track.album
      }
      if (track.syncPayload && !existing.track.syncPayload) {
        existing.track.syncPayload = track.syncPayload
      }
    } else {
      merged.set(key, {
        canonicalKey: key,
        track,
        listenMs: 0,
        playCount: 1,
        lastPlayedAt: playedAt,
      })
    }
  }

  return [...merged.values()]
}

export interface RecognitionResult {
  composers: Composer[]
  performers: Performer[]
  works: Work[]
  raw: RecordingRecognition
}

export function recognizeTrackClassical(
  track: TrackInfo,
  compiled: CompiledClassicalCatalog,
  observed?: ObservedBiliEvidence | null,
): RecognitionResult | null {
  const source = basicSourceFromTrack(track, observed?.description || '', observed)
  const rec = compiled.engine.recognize(source)
  if (rec.kind !== 'PERFORMANCE') return null
  const composers = rec.composer ? [rec.composer] : rec.programComposers
  if (composers.length === 0 && rec.performers.length === 0 && rec.works.length === 0) {
    return null
  }
  return {
    composers,
    performers: rec.performers,
    works: rec.works,
    raw: rec,
  }
}

function shortComposerLabel(topic: SmartPlaylistTopic): string | null {
  if (topic.dimension !== 'work') return null
  const comp = topic.composerName?.trim()
  if (!comp) return null
  const parts = comp.split(/\s+/)
  const last = parts[parts.length - 1]?.trim() || ''
  const surname = last.length >= 3 ? last : comp
  if (
    topic.name.toLowerCase().includes(surname.toLowerCase()) ||
    topic.name.toLowerCase().includes(comp.toLowerCase())
  ) {
    return null
  }
  return surname
}

export function formatTopicDisplayLabel(
  topic: SmartPlaylistTopic,
  language?: ClassicalMetadataLanguage,
): string {
  const name =
    language && (topic.dimension === 'composer' || topic.dimension === 'performer')
      ? localizeEntityName(topic.name, language)
      : topic.name
  const comp = shortComposerLabel(topic)
  if (!comp) return name
  const localizedComp = language ? localizeEntityName(topic.composerName || comp, language) : comp
  return `${localizedComp} · ${name}`
}

export function formatTopicPlaylistTitle(topic: SmartPlaylistTopic): string {
  const comp = shortComposerLabel(topic)
  return comp ? `${comp} - ${topic.name}` : topic.name
}

export function formatTopicSearchQuery(topic: SmartPlaylistTopic): string {
  const comp = shortComposerLabel(topic)
  return comp ? `${comp} ${topic.name}` : topic.name
}

const DIM_MAP: Array<[SmartTopicDimension, ListeningDimension]> = [
  ['composer', 'COMPOSER'],
  ['performer', 'PERFORMER'],
  ['work', 'WORK'],
]

function orderTopicHistorySources(
  sources: SourceMeasure[],
  evidence: Map<string, RecordingRecognition>,
  dimension: ListeningDimension,
  byCount: boolean,
): string[] {
  // Exact parity with Android HistoryTopics.orderedHistorySources:
  // deduplicate proven mirrors only, keeping the edition with most distinct parts -> most listenMs.
  const groups = new Map<string, SourceMeasure[]>()
  for (const s of sources) {
    const r = evidence.get(s.key)!
    const proven = recognitionRecordingWork(r)
    const groupKey = proven
      ? `proven:${proven[0].length}:${proven[0]}:${proven[1]}`
      : `parent:${r.source.groupId || s.key}`
    const arr = groups.get(groupKey)
    if (arr) arr.push(s)
    else groups.set(groupKey, [s])
  }

  const surviving: SourceMeasure[] = []
  for (const group of groups.values()) {
    const editions = new Map<string, SourceMeasure[]>()
    for (const s of group) {
      const r = evidence.get(s.key)!
      const edKey = r.source.groupId || s.key
      const arr = editions.get(edKey)
      if (arr) arr.push(s)
      else editions.set(edKey, [s])
    }
    let bestKey = ''
    let bestRows: SourceMeasure[] = []
    let bestDistinctParts = -1
    let bestMs = -1
    for (const [edKey, rows] of editions.entries()) {
      const partKeys = new Set(
        rows.map(s => {
          const p = evidence.get(s.key)?.source.partIndex
          return p && p > 0 ? `p:${p}` : `s:${s.key}`
        }),
      )
      const ms = rows.reduce((sum, s) => sum + s.ms, 0)
      if (
        partKeys.size > bestDistinctParts ||
        (partKeys.size === bestDistinctParts && ms > bestMs) ||
        (partKeys.size === bestDistinctParts && ms === bestMs && edKey < bestKey)
      ) {
        bestKey = edKey
        bestRows = rows
        bestDistinctParts = partKeys.size
        bestMs = ms
      }
    }
    surviving.push(...bestRows)
  }

  return orderPlaylistTracks(
    dimension,
    surviving,
    item => evidence.get(item.key),
    item => item.key,
    item => item.title,
    group => {
      const plays = group.reduce((sum, s) => sum + Math.max(0, s.plays), 0)
      const ms = group.reduce((sum, s) => sum + Math.max(0, s.ms), 0)
      return byCount ? [plays, ms] : [ms, plays]
    },
  ).map(s => s.key)
}

/**
 * Exact parity with Android HistoryTopics.historyTopics():
 * Uses classicalListeningRows (confirmed catalogue IDs only, no multi-composer double counting,
 * no multi-work misattribution) and orderPlaylistTracks / orderSubmissionItems.
 */
export function buildSmartPlaylistTopics(
  items: ListeningTrackItem[],
  compiled: CompiledClassicalCatalog,
  sortMode: SmartSortMode = 'listenTime',
  observedByBvid?: (bvid: string) => ObservedBiliEvidence | null | undefined,
): SmartPlaylistTopic[] {
  if (!items.length) return []
  return sortSmartTopics(prepareSmartSources(items, compiled, observedByBvid), sortMode)
}

export function prepareSmartSources(
  items: ListeningTrackItem[],
  compiled: CompiledClassicalCatalog,
  observedByBvid?: (bvid: string) => ObservedBiliEvidence | null | undefined,
) {
  const byKey = new Map<string, ListeningTrackItem>()
  const sources: SourceMeasure[] = []
  const evidence = new Map<string, RecordingRecognition>()

  for (const item of items) {
    byKey.set(item.canonicalKey, item)
    const bvid = extractTrackBvid(item.track)
    const observed = bvid && observedByBvid ? observedByBvid(bvid) : null
    const src = basicSourceFromTrack(item.track, observed?.description || '', observed)
    evidence.set(item.canonicalKey, compiled.engine.recognizeListening(src))
    sources.push({
      key: item.canonicalKey,
      title: item.track.title,
      ms: item.listenMs,
      plays: item.playCount,
      coverUrl: item.track.coverUrl,
    })
  }

  return { byKey, sources, evidence }
}

export function sortSmartTopics(
  { byKey, sources, evidence }: ReturnType<typeof prepareSmartSources>,
  sortMode: SmartSortMode,
): SmartPlaylistTopic[] {
  const byCount = sortMode === 'playCount'
  const topics: SmartPlaylistTopic[] = []

  for (const [smartDim, listenDim] of DIM_MAP) {
    const rows = classicalListeningRows(sources, evidence, listenDim, byCount)
    for (const r of rows) {
      const name = r.label?.trim()
      if (!name || r.unlabelled !== 'NONE' || !r.key.startsWith('id:')) continue
      const entityId = r.key.slice('id:'.length).trim()
      if (!entityId) continue

      let composerName: string | undefined
      if (smartDim === 'work') {
        const compNames = new Set<string>()
        for (const s of r.sources) {
          const cn = evidence.get(s.key)?.composer?.name?.trim()
          if (cn) compNames.add(cn)
        }
        if (compNames.size === 1) composerName = [...compNames][0]
      }

      const orderedKeys = orderTopicHistorySources(r.sources, evidence, listenDim, byCount)
      const tracks = orderedKeys
        .map(k => byKey.get(k))
        .filter((x): x is ListeningTrackItem => Boolean(x))
      if (!tracks.length) continue
      const coverUrl = tracks.find(t => Boolean(t.track.coverUrl))?.track.coverUrl || ''

      topics.push({
        key: `${smartDim}:${entityId}`,
        dimension: smartDim,
        entityId,
        name,
        composerName,
        totalListenMs: r.ms,
        totalPlays: r.plays,
        tracks,
        coverUrl,
      })
    }
  }

  topics.sort((a, b) => {
    const primary = byCount
      ? (b.totalPlays - a.totalPlays) || (b.totalListenMs - a.totalListenMs)
      : (b.totalListenMs - a.totalListenMs) || (b.totalPlays - a.totalPlays)
    if (primary !== 0) return primary
    const nameCmp = a.name.localeCompare(b.name)
    if (nameCmp !== 0) return nameCmp
    return a.key.localeCompare(b.key)
  })

  return topics
}

let cachedCatalogPromise: Promise<CompiledClassicalCatalog | null> | null = null
let cachedFullCatalogPromise: Promise<CompiledClassicalCatalog | null> | null = null

export function loadClassicalBootstrapCatalog(): Promise<CompiledClassicalCatalog | null> {
  if (!cachedCatalogPromise) {
    cachedCatalogPromise = fetch('/classical/bootstrap.json')
      .then(async res => {
        if (!res.ok) return null
        const json = (await res.json()) as RawBootstrapJson
        return compileClassicalCatalog(json)
      })
      .catch(() => null)
  }
  return cachedCatalogPromise
}

async function readGzipJson<T>(res: Response): Promise<T | null> {
  // Vite serves .json.gz with Content-Encoding: gzip, which fetch decodes.
  // Packaged desktop assets can instead arrive as raw gzip bytes.
  const body = await res.blob()
  const header = new Uint8Array(await body.slice(0, 2).arrayBuffer())
  if (header[0] !== 0x1f || header[1] !== 0x8b) return JSON.parse(await body.text()) as T
  if (typeof DecompressionStream !== 'function') return null
  const decompressed = body.stream().pipeThrough(new DecompressionStream('gzip'))
  return await new Response(decompressed).json() as T
}

/**
 * Loads the full offline classical catalog (~18.6k composers, 62k performers, 25k works, 165k aliases)
 * exported directly from Android's catalog.db so Desktop achieves 100% recognition parity.
 */
export function loadClassicalFullCatalog(
  bootstrapRaw?: RawBootstrapJson,
): Promise<CompiledClassicalCatalog | null> {
  if (!cachedFullCatalogPromise) {
    cachedFullCatalogPromise = fetch('/classical/catalog-full.json.gz')
      .then(async res => {
        if (!res.ok) return null
        const fullRaw = await readGzipJson<RawFullCatalogJson>(res)
        if (!fullRaw || !Array.isArray(fullRaw.c) || !fullRaw.a) return null
        return compileFullClassicalCatalog(fullRaw, bootstrapRaw || {})
      })
      .catch(() => null)
  }
  return cachedFullCatalogPromise
}
