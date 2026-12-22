// Exact TypeScript port of Android classical presentation, recent works, Bili parts
// presentation, search subtitle, playlist display, and listening rows / history topics:
// - ClassicalPlayerTitle.kt
// - ClassicalRecordingRowPresentation.kt
// - ClassicalRecordingCredit.kt
// - RecentRecordingText.kt
// - ClassicalPresentation.kt
// - BiliPlaylistDetailRowPresentation.kt
// - ClassicalSearchRowText.kt & ClassicalSearchSongRow.kt
// - BiliVideoPartsPresentation.kt
// - ClassicalListeningRows.kt & HistoryTopics.kt

import type { TrackInfo } from '@/stores/player'
import { extractTrackBvid, extractTrackCid, extractVideoTitle, trackPlaybackIdentityKey } from '../playback/biliParts.ts'
import { findAllMatches, findFirstMatch, matchEntire, singleOrNull } from './classicalTitleText.ts'
import {
  ClassicalDisplayNormalizer,
  displayListTitle,
  displaySecondaryLine,
  isNormalizedDisplay,
} from './displayNormalizer.ts'
import { isBilibiliTrackLike } from './recognitionEngine.ts'
import { recognitionComposers, type ClassicalDisplayFields, type ClassicalMetadataLanguage, type RecordingRecognition } from './types.ts'

// --- 1. ClassicalPlayerTitle.kt ---

const CATALOGUE_WORDS_RE = /[\p{L}\p{M}]+|\d+/gu

export function headlineWithCatalogue(display: ClassicalDisplayFields): string {
  const title = display.headline.trim() || display.rawTitle
  const number = display.catalogue?.trim()
  if (!number) return title
  const tokens = (val: string) => findAllMatches(CATALOGUE_WORDS_RE, val.toLowerCase()).map(m => m.value)
  const numberTokens = tokens(number)
  if (numberTokens.length === 0) return title
  const titleTokens = tokens(title)
  for (let i = 0; i <= titleTokens.length - numberTokens.length; i++) {
    let same = true
    for (let j = 0; j < numberTokens.length; j++) {
      if (titleTokens[i + j] !== numberTokens[j]) {
        same = false
        break
      }
    }
    if (same) return title
  }
  return title ? `${title.replace(/[,，]+$/u, '')}, ${number}` : number
}

export interface ClassicalPlayerTitle {
  headline: string
  composer: string | null
  performer: string | null
  details: string | null
}

export function classicalPlayerTitle(display: ClassicalDisplayFields): ClassicalPlayerTitle {
  const composer = display.composer?.trim() || null
  const detailsParts = [display.recordingDate, display.note].filter((s): s is string => Boolean(s && s.trim()))
  return {
    headline: headlineWithCatalogue(display),
    composer: composer ? composer.toUpperCase() : null,
    performer: display.performer?.trim() || null,
    details: detailsParts.length > 0 ? detailsParts.join(' · ') : null,
  }
}

// --- 2. ClassicalRecordingRowPresentation.kt ---

export function titleWithWorkNumber(display: ClassicalDisplayFields, includeComposer = false): string {
  const titleFields: ClassicalDisplayFields = includeComposer ? display : { ...display, composer: null }
  const missingCatalogue = displaySecondaryLine({
    ...titleFields,
    performer: null,
    recordingDate: null,
    note: null,
  })
  return [displayListTitle(titleFields), missingCatalogue].filter(s => s.trim().length > 0).join(', ')
}

export interface ClassicalRecordingRowText {
  title: string
  composer: string | null
  performer: string | null
  recordingInfo: string | null
  uploader: string | null
}

export function classicalRecordingRowText(
  display: ClassicalDisplayFields,
  opts?: {
    fallbackPerformer?: string | null
    uploader?: string | null
    customTitle?: string | null
    customPerformer?: string | null
    includeComposer?: boolean
  },
): ClassicalRecordingRowText {
  const includeComposer = opts?.includeComposer ?? true
  const nonBlank = (s?: string | null) => {
    const t = s?.trim()
    return t ? t : null
  }
  const resolvedTitle = nonBlank(opts?.customTitle) ?? titleWithWorkNumber(display, false)
  const resolvedComposer = includeComposer
    ? (() => {
        const comp = nonBlank(display.composer)
        return comp && !resolvedTitle.toLowerCase().includes(comp.toLowerCase()) ? comp : null
      })()
    : null
  const recordingInfo = nonBlank(displaySecondaryLine({ ...display, performer: null }, null, false))
  return {
    title: resolvedTitle,
    composer: resolvedComposer,
    performer: nonBlank(opts?.customPerformer) ?? nonBlank(display.performer) ?? nonBlank(opts?.fallbackPerformer),
    recordingInfo,
    uploader: nonBlank(opts?.uploader),
  }
}

// --- 3. ClassicalRecordingCredit.kt ---

export interface ClassicalRecordingCredit {
  performer: string | null
  uploader: string | null
  platform: string | null
}

const LIKELY_SPLIT_BILI_FRAGMENT_RE =
  /^(?:\d{1,3}\.\s+\S|(?:no|nr)\.?\s*\d{1,3}(?:\s*[,.:–—-]|\s+\S)|[IVX]{1,5}\.\s+\S|第[一二三四五六七八九十\d]+[乐樂]章)/iu

export function classicalRecordingCredit(track: TrackInfo): ClassicalRecordingCredit {
  const supplied = track.artist?.trim() || null
  if (isBilibiliTrackLike(track)) {
    const hasCid = extractTrackCid(track) !== null
    const uploader = supplied && !(hasCid && LIKELY_SPLIT_BILI_FRAGMENT_RE.test(supplied)) ? supplied : null
    return { performer: null, uploader, platform: null }
  }
  const src = (track.source || '').toLowerCase()
  if (src === 'youtube' || track.id.toLowerCase().startsWith('youtube:')) {
    return { performer: null, uploader: null, platform: supplied && supplied !== 'YouTube' ? supplied : null }
  }
  return { performer: supplied, uploader: null, platform: null }
}

// --- 4. ClassicalPresentation.kt (classicalRecentWorks) ---

export type MovRecordingSource = 'BILIBILI' | 'YOUTUBE' | 'NETEASE' | 'LOCAL' | 'UNKNOWN'

export interface ClassicalRecentPlayback {
  key: string
  title: string
  lastPartTitle: string | null
  source: MovRecordingSource
  track: TrackInfo
  groupTracks: TrackInfo[]
}

export function trackMovRecordingSource(track: TrackInfo): MovRecordingSource {
  if (isBilibiliTrackLike(track)) return 'BILIBILI'
  const src = (track.source || '').toLowerCase()
  const id = (track.id || '').toLowerCase()
  if (src === 'youtube' || id.startsWith('youtube:')) return 'YOUTUBE'
  if (src === 'netease' || id.startsWith('netease:')) return 'NETEASE'
  if (src === 'local' || id.startsWith('local:')) return 'LOCAL'
  return 'UNKNOWN'
}

function explicitBiliAid(track: TrackInfo): number | null {
  const sp = track.syncPayload
  const candidates = [
    sp?.avid,
    sp?.aid,
    sp?.audioId,
    sp?.audio_id,
    sp?.id,
    track.id.match(/^bilibili:(\d+)$/i)?.[1],
  ]
  for (const raw of candidates) {
    if (raw === undefined || raw === null || raw === '') continue
    const s = String(raw).trim()
    if (!/^\d+$/.test(s)) continue
    const n = Number(s)
    // Skip synthetic 64-bit SHA hashes (those exceed Bilibili's AID range ~1e15)
    if (Number.isSafeInteger(n) && n > 0 && n < 1_000_000_000_000_000) return n
  }
  return null
}

/**
 * Exact parity with Android classicalRecentWorks(songs, currentSong):
 * Groups Bilibili manuscripts by BVID/AID (bridging legacy AV->BV via official relations),
 * excludes the currently playing recording when currentTrack is supplied,
 * and preserves the latest played part for resume.
 */
export function classicalRecentWorks(
  tracks: TrackInfo[],
  currentTrack: TrackInfo | null = null,
): ClassicalRecentPlayback[] {
  const sourcePairs = tracks.map(track => ({ track, source: trackMovRecordingSource(track) }))
  const current = currentTrack ? { track: currentTrack, source: trackMovRecordingSource(currentTrack) } : null

  const bvSetByAid = new Map<number, Set<string>>()
  for (const item of [...sourcePairs, ...(current ? [current] : [])]) {
    if (item.source !== 'BILIBILI') continue
    const av = explicitBiliAid(item.track)
    const bv = extractTrackBvid(item.track)
    if (av !== null && bv) {
      let set = bvSetByAid.get(av)
      if (!set) {
        set = new Set()
        bvSetByAid.set(av, set)
      }
      set.add(bv)
    }
  }
  const officialBvByAid = new Map<number, string>()
  for (const [av, set] of bvSetByAid.entries()) {
    if (set.size === 1) officialBvByAid.set(av, [...set][0])
  }

  const recordingKey = (track: TrackInfo, source: MovRecordingSource): string => {
    const av = explicitBiliAid(track)
    const bvid = source === 'BILIBILI' ? extractTrackBvid(track) ?? (av !== null ? officialBvByAid.get(av) ?? null : null) : null
    if (bvid) return `bili:bv:${bvid}`
    if (source === 'BILIBILI' && av !== null) return `bili:av:${av}`
    return `${source}:${trackPlaybackIdentityKey(track)}`
  }

  const currentKey = current ? recordingKey(current.track, current.source) : null
  const groups = new Map<string, Array<{ track: TrackInfo; source: MovRecordingSource }>>()
  for (const pair of sourcePairs) {
    const key = recordingKey(pair.track, pair.source)
    if (key === currentKey) continue
    const arr = groups.get(key)
    if (arr) arr.push(pair)
    else groups.set(key, [pair])
  }

  const result: ClassicalRecentPlayback[] = []
  for (const [key, entries] of groups.entries()) {
    const { track: latest, source } = entries[0]
    let parentTitle: string | null = null
    if (source === 'BILIBILI') {
      for (const e of entries) {
        const vt = extractVideoTitle(e.track)
        if (vt && vt !== e.track.title) {
          parentTitle = vt
          break
        }
        const parts = e.track.album?.split('|')
        if (parts && parts.length >= 4 && parts[3].trim()) {
          parentTitle = parts.slice(3).join('|').trim()
          break
        }
      }
    }
    const lastTitle = (latest.title || '').trim()
    result.push({
      key,
      title: parentTitle ?? lastTitle,
      lastPartTitle:
        parentTitle && lastTitle && lastTitle.toLowerCase() !== parentTitle.trim().toLowerCase()
          ? lastTitle
          : null,
      source,
      track: latest,
      groupTracks: entries.map(e => e.track),
    })
  }
  return result
}

// --- 5. RecentRecordingText.kt ---

export interface RecentRecordingText {
  title: string
  subtitle: string
}

const NUMBERED_PART_RE = /^no\.?\s*\d+(?:\s*[,，、]\s*\d+)*$/iu
const ENCODED_PART_RE = /^([a-z]?\d+)[_ -][xh]26[45]$/iu

export function unescapeRecordingText(raw: string): string {
  if (!raw.includes('&')) return raw
  return raw
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&')
}

export function recentRecordingText(
  recording: ClassicalRecentPlayback,
  display: ClassicalDisplayFields,
  language: ClassicalMetadataLanguage,
  opts?: { customName?: string | null; customArtist?: string | null },
): RecentRecordingText {
  const row = classicalRecordingRowText(display, {
    fallbackPerformer: classicalRecordingCredit(recording.track).performer,
    customTitle: opts?.customName,
    customPerformer: opts?.customArtist,
  })
  const placeholder =
    !row.title.trim() ||
    ClassicalDisplayNormalizer.isPlaceholderTitle(row.title) ||
    row.title.toLowerCase() === 'video'
  const filePart = matchEntire(ENCODED_PART_RE, row.title)?.groups[0] ?? null
  const useParent =
    !opts?.customName?.trim() &&
    recording.lastPartTitle !== null &&
    (placeholder || filePart !== null || NUMBERED_PART_RE.test(row.title))

  const title = useParent
    ? (() => {
        const parent = ClassicalDisplayNormalizer.normalize(recording.title)
        const loc = ClassicalDisplayNormalizer.localized(parent, language)
        return titleWithWorkNumber(loc) || recording.title
      })()
    : row.title

  const partCandidate = filePart ?? row.title
  const part = useParent && /\d/.test(partCandidate) ? partCandidate : null

  const seen = new Set<string>()
  const subParts: string[] = []
  for (const val of [display.recordingDate, part, row.composer, row.performer, display.note]) {
    const trimmed = val?.trim()
    if (!trimmed || trimmed.toLowerCase() === title.toLowerCase()) continue
    const lower = trimmed.toLowerCase()
    if (!seen.has(lower)) {
      seen.add(lower)
      subParts.push(trimmed)
    }
  }

  return {
    title: opts?.customName?.trim() ? title : unescapeRecordingText(title),
    subtitle: unescapeRecordingText(subParts.join(' · ')),
  }
}

// --- 6. BiliPlaylistDetailRowPresentation.kt ---

export interface BiliPlaylistDisplayTitle {
  title: string
  credit: string | null
  recordingNote: string | null
}

const EXPLICITLY_CONDUCTED_TITLE_RE =
  /^([\p{L}][\p{L} .·-]{1,79}?)\s*指挥\s*([^《》]{1,24})《([^《》]{1,80})》(?:\s*[(（]((?:18|19|20)\d{2})[)）])?\s*$/u
const CREDITED_WORK_RE =
  /^【([^【】]{2,80})】\s*([^【】|｜]{2,120}?)(?:\s*[|｜]\s*([^【】|｜]{2,60}))?\s*$/u
const WORK_PREFIX_RE = /^[\p{Script=Han}·–-]{1,18}(?::|：)\s*\S/u
const NAMED_COLLECTION_RE = /^[\p{Script=Han}][\p{Script=Han}\s·–-]{0,45}\s+(?:\d+\s*首|[一二三四五六七八九十]+\s*首).{1,80}$/u
const HISTORICAL_NOTE_RE = /^\d{4}s(?:[–-]\d{2,4}s)?\s*历史录音$/u

export function splitBiliPlaylistDisplayTitle(original: string): BiliPlaylistDisplayTitle {
  const normalized = original.trim()
  const cond = matchEntire(EXPLICITLY_CONDUCTED_TITLE_RE, normalized)
  if (cond) {
    const [conductor, composer, work, year] = cond.groups
    return {
      title: `${composer!.trim()} · ${work!}`,
      credit: `${conductor!.trim()} 指挥`,
      recordingNote: year || null,
    }
  }
  const credited = matchEntire(CREDITED_WORK_RE, normalized)
  if (credited) {
    const credit = credited.groups[0] || ''
    const work = credited.groups[1] || ''
    const annotation = credited.groups[2] || ''
    const isHistoricalNote = HISTORICAL_NOTE_RE.test(credit)
    if (WORK_PREFIX_RE.test(work) || NAMED_COLLECTION_RE.test(work) || isHistoricalNote) {
      const notes = [isHistoricalNote ? credit.trim() : null, annotation.trim() || null].filter(
        (x): x is string => Boolean(x),
      )
      return {
        title: work.replace(/[\t ]{2,}/g, ' ').trim(),
        credit: isHistoricalNote ? null : credit.trim(),
        recordingNote: notes.length > 0 ? notes.join(' · ') : null,
      }
    }
  }
  return { title: original, credit: null, recordingNote: null }
}

export function biliNormalizedPlaylistRow(
  display: ClassicalDisplayFields,
  uploader?: string | null,
): ClassicalRecordingRowText {
  const fallback = isNormalizedDisplay(display) ? null : splitBiliPlaylistDisplayTitle(display.rawTitle)
  const usableFallback = fallback && !fallback.recordingNote ? fallback : null
  return classicalRecordingRowText(display, {
    customTitle: usableFallback?.title,
    fallbackPerformer: usableFallback?.credit,
    uploader,
  })
}

// --- 7. ClassicalSearchRowText.kt & ClassicalSearchSongRow.kt ---

const SEARCH_AUDIO_EXT_RE = /\.(?:wav|m4a|flac|mp3|opus|ogg|aac|aiff|alac|wma)$/iu
const LEADING_CAT_INDEX_RE = /^(?:(?:cd|disc|track|part|p)\s*\d+\s*[-–—._:\s]+|\d{1,3}\s*[-–—._)\s]+)/iu

export function classicalSearchDisplayText(raw: string): string {
  return raw.trim().replace(SEARCH_AUDIO_EXT_RE, '').trimEnd() || raw.trim()
}

function subtitleKey(raw: string): string {
  const norm = classicalSearchDisplayText(raw)
    .normalize('NFKC')
    .replace(LEADING_CAT_INDEX_RE, '')
    .toLowerCase()
  let out = ''
  for (const ch of norm) {
    if (/[\p{L}\p{N}#♯♭]/u.test(ch)) out += ch
  }
  return out
}

export function isRedundantSubtitle(title: string, subtitle: string): boolean {
  const a = subtitleKey(title)
  const b = subtitleKey(subtitle)
  const [shorter, longer] = a.length <= b.length ? [a, b] : [b, a]
  if (!shorter || shorter.length * 100 < longer.length * 65) return false
  let start = longer.indexOf(shorter)
  while (start >= 0) {
    const end = start + shorter.length
    const splitsLeadingNumber = /\d/.test(shorter[0]) && start > 0 && /\d/.test(longer[start - 1])
    const splitsTrailingNumber = /\d/.test(shorter[shorter.length - 1]) && end < longer.length && /\d/.test(longer[end])
    if (!splitsLeadingNumber && !splitsTrailingNumber) return true
    start = longer.indexOf(shorter, start + 1)
  }
  return false
}

export function classicalSearchSubtitleLine(opts: {
  title: string
  rawTitle: string
  metadata: string
  album?: string | null
  provider?: string | null
  channel?: string | null
}): string {
  const distinctAlbum =
    opts.album
      ? (() => {
          const clean = classicalSearchDisplayText(opts.album)
          return clean && !isRedundantSubtitle(opts.title, clean) && !isRedundantSubtitle(opts.rawTitle, clean)
            ? clean
            : null
        })()
      : null
  const seen = new Set<string>()
  const parts: string[] = []
  for (const item of [...opts.metadata.split(' · '), opts.provider, opts.channel, distinctAlbum]) {
    const trimmed = item?.trim()
    if (!trimmed || trimmed.toLowerCase() === opts.title.toLowerCase()) continue
    const lower = trimmed.toLowerCase()
    if (!seen.has(lower)) {
      seen.add(lower)
      parts.push(trimmed)
    }
  }
  return parts.join(' · ')
}

// --- 8. BiliVideoPartsPresentation.kt ---

const QUERY_WHITESPACE_RE = /\s+/u
const PAGE_NUMBER_QUERY_RE = /^p?\s*(\d+)$/iu

function partSearchKey(value: string): string {
  return value.normalize('NFKC').toLowerCase()
}

export interface BiliVideoPartPresentation {
  pageNumber: number
  rawTitle: string
  display: ClassicalDisplayFields
  title: string
  hasDistinctRawTitle: boolean
  details: string
  matches(query: string): boolean
}

export function createBiliVideoPartPresentation(
  pageNumber: number,
  rawTitle: string,
  display: ClassicalDisplayFields,
): BiliVideoPartPresentation {
  const title = headlineWithCatalogue(display)
  const hasDistinctRawTitle = rawTitle.trim().length > 0 && partSearchKey(rawTitle) !== partSearchKey(title)
  const details = [display.recordingDate, display.note]
    .filter((s): s is string => Boolean(s && s.trim()))
    .join(' · ')
  const searchFields = [title, display.composer, display.performer, rawTitle]
    .filter((s): s is string => Boolean(s))
    .map(partSearchKey)

  return {
    pageNumber,
    rawTitle,
    display,
    title,
    hasDistinctRawTitle,
    details,
    matches(query: string): boolean {
      const normalizedQuery = partSearchKey(query.trim())
      if (!normalizedQuery) return true
      const pageMatch = matchEntire(PAGE_NUMBER_QUERY_RE, normalizedQuery)
      if (pageMatch && Number(pageMatch.groups[0]) === pageNumber) return true
      const tokens = normalizedQuery.split(QUERY_WHITESPACE_RE).filter(Boolean)
      return tokens.every(token => searchFields.some(f => f.includes(token)))
    },
  }
}

// --- 9. ClassicalListeningRows.kt & HistoryTopics.kt ---

export type ListeningDimension = 'RECORDING' | 'COMPOSER' | 'PERFORMER' | 'WORK'
export type UnlabelledKind = 'NONE' | 'UNKNOWN' | 'MULTIPLE_WORKS' | 'NON_PERFORMANCE'

export interface SourceMeasure {
  key: string
  title: string
  ms: number
  plays: number
  coverUrl?: string | null
}

export interface ListeningRow {
  key: string
  label: string | null
  unlabelled: UnlabelledKind
  performers: string[]
  sources: SourceMeasure[]
  ms: number
  plays: number
}

export function recognitionRecordingWork(r: RecordingRecognition): [string, string] | null {
  if (r.kind !== 'PERFORMANCE' || recognitionComposers(r).length > 1) return null
  const cluster = r.performanceCluster?.id?.trim()
  if (!cluster) return null
  const distinctWorkIds = [...new Set(r.works.map(w => w.id).filter(id => id.trim().length > 0))]
  if (distinctWorkIds.length !== 1) return null
  return [cluster, distinctWorkIds[0]]
}

export function classicalListeningRows(
  sources: SourceMeasure[],
  evidence: Map<string, RecordingRecognition>,
  dimension: ListeningDimension,
  sortByCount = false,
): ListeningRow[] {
  const unique = new Map<string, SourceMeasure>()
  for (const s of sources) {
    if (!s.key.trim()) continue
    const prior = unique.get(s.key)
    if (!prior) {
      unique.set(s.key, s)
    } else {
      const label = s.ms > prior.ms ? s : prior
      unique.set(s.key, {
        ...label,
        ms: Math.max(s.ms, prior.ms),
        plays: Math.max(s.plays, prior.plays),
      })
    }
  }

  interface RowIdentity {
    key: string
    label: string | null
    unlabelled: UnlabelledKind
  }
  interface Group {
    identity: RowIdentity
    sources: SourceMeasure[]
    credits: Set<string>
  }
  const groups = new Map<string, Group>()

  for (const s of unique.values()) {
    if (s.ms <= 0 && s.plays <= 0) continue
    const raw = evidence.get(s.key)
    const rec = raw?.kind === 'PERFORMANCE' ? raw : undefined
    const other = raw?.kind === 'LECTURE' || raw?.kind === 'NON_CLASSICAL'
    const distinctWorks = rec ? [...new Map(rec.works.map(w => [w.id, w])).values()] : []
    const work =
      rec && recognitionComposers(rec).length <= 1 && distinctWorks.length === 1 ? distinctWorks[0] : null
    const missing: UnlabelledKind = other ? 'NON_PERFORMANCE' : 'UNKNOWN'

    let ids: RowIdentity[] = []
    if (dimension === 'RECORDING') {
      const proven = rec ? recognitionRecordingWork(rec) : null
      const key = proven ? `pair:${proven[0].length}:${proven[0]}${proven[1]}` : `source:${s.key}`
      const label = (work?.name?.trim() ? work.name : null) ?? (s.title.trim() ? s.title : null)
      ids = [{ key, label, unlabelled: other ? missing : 'NONE' }]
    } else if (dimension === 'COMPOSER') {
      const confirmed = rec
        ? [...new Map(recognitionComposers(rec).map(c => [c.id, c])).values()].sort((a, b) =>
            a.id.localeCompare(b.id),
          )
        : []
      if (confirmed.length === 1) {
        ids = [{ key: `id:${confirmed[0].id}`, label: confirmed[0].name, unlabelled: 'NONE' }]
      } else if (confirmed.length > 1) {
        const key = `program:${confirmed.map(c => `${c.id.length}:${c.id}`).join('')}`
        ids = [{ key, label: confirmed.map(c => c.name).join(' / '), unlabelled: 'NONE' }]
      }
    } else if (dimension === 'PERFORMER') {
      const perfs = rec ? [...new Map(rec.performers.map(p => [p.id, p])).values()] : []
      ids = perfs.map(p => ({ key: `id:${p.id}`, label: p.name, unlabelled: 'NONE' }))
    } else if (dimension === 'WORK') {
      if (work) {
        ids = [{ key: `id:${work.id}`, label: work.name, unlabelled: 'NONE' }]
      } else if (rec && (distinctWorks.length > 1 || recognitionComposers(rec).length > 1)) {
        ids = [{ key: 'multiple', label: null, unlabelled: 'MULTIPLE_WORKS' }]
      }
    }
    if (ids.length === 0) {
      ids = [{ key: `missing:${missing}`, label: null, unlabelled: missing }]
    }
    for (const id of ids) {
      let group = groups.get(id.key)
      if (!group) {
        group = { identity: id, sources: [], credits: new Set() }
        groups.set(id.key, group)
      }
      group.sources.push(s)
      if (dimension === 'RECORDING' && rec) {
        for (const p of rec.performers) group.credits.add(p.name)
      }
    }
  }

  const rows: ListeningRow[] = []
  for (const { identity, sources: entries, credits } of groups.values()) {
    const sortedSources = [...entries].sort((a, b) => b.ms - a.ms || a.key.localeCompare(b.key))
    rows.push({
      key: identity.key,
      label: identity.label,
      unlabelled: identity.unlabelled,
      performers: [...credits].sort(),
      sources: sortedSources,
      ms: sortedSources.reduce((acc, e) => acc + Math.max(0, e.ms), 0),
      plays: sortedSources.reduce((acc, e) => acc + Math.max(0, e.plays), 0),
    })
  }

  rows.sort((a, b) => {
    const metric = sortByCount ? b.plays - a.plays : b.ms - a.ms
    if (metric !== 0) return metric
    const labelCmp = (a.label ?? '').localeCompare(b.label ?? '')
    if (labelCmp !== 0) return labelCmp
    return a.key.localeCompare(b.key)
  })
  return rows
}

// --- Natural Part Ordering & Playlist Track Ordering (exact port of HistoryTopics.kt) ---

const ACT_SCENE_ORDER_RE = /\bact\s*(\d{1,2})\s*[,.:;\-/\s]*scene\s*(\d{1,2})\b/iu
const EXPLICIT_PART_ORDER_RE =
  /(?:(?:^|[\s\[\(【（\-_/])(?:分\s*P|P|Part|CD|Disc|Track|Mvt\.?|Mov\.?|Movement)\s*#?\s*(\d{1,4})(?!\d)|第\s*([0-9一二两三四五六七八九十百]{1,4})\s*(?:乐章|樂章|首|部|幕|集|P)|(?<!\d)([1-9])(?:st|nd|rd|th)\s*(?:mvt|mov|movement)\b)/iu
const ROMAN_MOVEMENT_ORDER_RE =
  /(?:^|[\s\-–—_:/|,，\(（])([IVX]{1,4})(?=\s*[.\-–—:：)）\s]\s*(?:[A-Za-z\p{Script=Han}]|$))/u
const SEP_MOVEMENT_ORDER_RE = /(?:_|–|—|:|：|,|，|\s-\s)\s*(\d{1,2})\.\s*[A-Za-z\p{Script=Han}]/u
const PAREN_PART_ORDER_RE = /[\(（]\s*(\d{1,2})\s*[\)）]\s*(?:[A-Za-z\p{Script=Han}]|$)/u
const LEADING_TRACK_ORDER_RE = /^\s*(?:No\.?\s*)?(\d{1,3})\s*(?:[.\-–—_、\)）]|(?=\s+in\s+[A-G]))/iu

const ROMAN_MAP: Record<string, number> = {
  I: 1, II: 2, III: 3, IV: 4, V: 5, VI: 6, VII: 7, VIII: 8, IX: 9, X: 10, XI: 11, XII: 12,
}

function parsePartOrdinal(raw: string): number | null {
  if (/^\d+$/.test(raw)) {
    const n = Number(raw)
    return n >= 1 && n <= 9999 ? n : null
  }
  let acc = 0
  let pending = 0
  for (const ch of raw) {
    if (ch === '百') {
      acc += (pending === 0 ? 1 : pending) * 100
      pending = 0
    } else if (ch === '十') {
      acc += (pending === 0 ? 1 : pending) * 10
      pending = 0
    } else if (ch === '两') {
      pending = 2
    } else {
      const idx = '一二三四五六七八九'.indexOf(ch)
      if (idx >= 0) pending = idx + 1
      else return null
    }
  }
  const total = acc + pending
  return total >= 1 && total <= 9999 ? total : null
}

export function inferNaturalPartOrder(title: string): number | null {
  const trimmed = title.trim()
  if (!trimmed) return null
  const actScene = findFirstMatch(ACT_SCENE_ORDER_RE, trimmed)
  if (actScene) {
    const act = Number(actScene.groups[0])
    const scene = Number(actScene.groups[1])
    if (Number.isFinite(act) && Number.isFinite(scene)) return act * 100 + scene
  }
  const exp = findFirstMatch(EXPLICIT_PART_ORDER_RE, trimmed)
  if (exp) {
    const raw = exp.groups[0] || exp.groups[1] || exp.groups[2] || ''
    const parsed = parsePartOrdinal(raw)
    if (parsed !== null) return parsed
  }
  const rom = findFirstMatch(ROMAN_MOVEMENT_ORDER_RE, trimmed)
  if (rom && ROMAN_MAP[rom.groups[0] || '']) return ROMAN_MAP[rom.groups[0]!]
  const sep = findFirstMatch(SEP_MOVEMENT_ORDER_RE, trimmed)
  if (sep) {
    const n = Number(sep.groups[0])
    if (n >= 1 && n <= 99) return n
  }
  const paren = findFirstMatch(PAREN_PART_ORDER_RE, trimmed)
  if (paren) {
    const n = Number(paren.groups[0])
    if (n >= 1 && n <= 99) return n
  }
  const lead = findFirstMatch(LEADING_TRACK_ORDER_RE, trimmed)
  if (lead) {
    const n = Number(lead.groups[0])
    if (n >= 1 && n <= 999) return n
  }
  return null
}

export function orderSubmissionItems<T>(
  items: T[],
  partIndexOf: (item: T) => number | null,
  titleOf: (item: T) => string,
): T[] {
  if (items.length <= 1) return items
  const seenPages = new Set<number>()
  const unique = items.filter(item => {
    const p = partIndexOf(item)
    if (p === null) return true
    if (seenPages.has(p)) return false
    seenPages.add(p)
    return true
  })
  const withOrder = unique.map((item, idx) => {
    const rawP = partIndexOf(item)
    const official = rawP !== null && rawP > 0 ? rawP : null
    const natural = official === null ? inferNaturalPartOrder(titleOf(item)) : null
    return { item, official, natural, idx }
  })
  if (withOrder.some(e => e.official !== null)) {
    const numbered = withOrder.filter(e => e.official !== null).sort((a, b) => a.official! - b.official!)
    let cursor = 0
    return withOrder.map(e => (e.official !== null ? numbered[cursor++].item : e.item))
  }
  if (withOrder.filter(e => e.natural !== null).length >= 2) {
    const sortedHints = withOrder
      .filter(e => e.natural !== null)
      .sort((a, b) => a.natural! - b.natural! || a.idx - b.idx)
    let cursor = 0
    return withOrder.map(e => (e.natural !== null ? sortedHints[cursor++].item : e.item))
  }
  return unique
}

export function orderPlaylistTracks<T>(
  dimension: ListeningDimension,
  tracks: T[],
  recognition: (item: T) => RecordingRecognition | undefined,
  keyOf: (item: T) => string,
  titleOf: (item: T) => string,
  rank?: (group: T[]) => [number, number],
): T[] {
  if (tracks.length < 2) return tracks
  const workOf = (item: T) => {
    const r = recognition(item)
    const w = r ? singleOrNull(r.works) : null
    return w?.id?.trim() || null
  }
  const partTitleOf = (item: T) => {
    const pt = recognition(item)?.source.partTitle?.trim()
    return pt || titleOf(item)
  }
  const ranked = <B>(blocks: B[], itemsOf: (b: B) => T[]): B[] => {
    if (!rank || blocks.length < 2) return blocks
    return blocks
      .map(b => ({ b, score: rank(itemsOf(b)) }))
      .sort((a, b) => b.score[0] - a.score[0] || b.score[1] - a.score[1])
      .map(x => x.b)
  }

  let composerGroups: T[][]
  if (dimension === 'PERFORMER') {
    const byComp = new Map<string | null, T[]>()
    for (const t of tracks) {
      const cid = recognition(t)?.composer?.id?.trim() || null
      const arr = byComp.get(cid)
      if (arr) arr.push(t)
      else byComp.set(cid, [t])
    }
    const known = ranked(
      [...byComp.entries()].filter(([k]) => k !== null).map(([, v]) => v),
      x => x,
    )
    const unknown = byComp.get(null)
    composerGroups = unknown ? [...known, unknown] : known
  } else {
    composerGroups = [tracks]
  }

  const out: T[] = []
  for (const group of composerGroups) {
    const submissions = new Map<string, T[]>()
    for (const item of group) {
      const subId = recognition(item)?.source.groupId?.trim() || keyOf(item)
      const arr = submissions.get(subId)
      if (arr) arr.push(item)
      else submissions.set(subId, [item])
    }
    const byWork = new Map<string, Array<[string, T[]]>>()
    for (const entry of submissions.entries()) {
      const [id, items] = entry
      const singleItem = items.length === 1 ? items[0] : null
      const singleWork = singleItem ? workOf(singleItem) : null
      const bucketKey = singleWork ? `work:${singleWork}` : `submission:${id}`
      const arr = byWork.get(bucketKey)
      if (arr) arr.push(entry)
      else byWork.set(bucketKey, [entry])
    }
    const rankedWorkGroups = ranked([...byWork.values()], blocks => blocks.flatMap(([, items]) => items))
    for (const blocks of rankedWorkGroups) {
      if (blocks.length > 1) {
        const singleItems = ranked(blocks, ([, items]) => items).map(([, items]) => items[0])
        out.push(...orderSubmissionItems(singleItems, () => null, partTitleOf))
      } else {
        out.push(
          ...orderSubmissionItems(
            blocks[0][1],
            item => {
              const p = recognition(item)?.source.partIndex
              return p !== null && p !== undefined && p > 0 ? p : null
            },
            partTitleOf,
          ),
        )
      }
    }
  }
  return out
}
