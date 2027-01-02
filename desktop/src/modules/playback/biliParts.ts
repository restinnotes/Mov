// Bilibili 多分 P 视频入队与队列分组（对齐 Android BiliQueueGrouping）。
//
// 1. 点播一个 B 站视频时，当前选中的分 P（或 P1）立即起播。
// 2. 后台异步拉取分 P 列表（带 30 分钟 LRU 缓存，避免重复请求）。
// 3. 若该视频包含多 P（pages.length > 1），自动把其余分 P 作为独立 TrackInfo
//    按顺序补齐缺失的分 P，不丢失多 P，切歌后晚到结果直接丢弃。
// 4. 队列中同一视频的连续多分 P 在 UI 上聚合成折叠组。

import { extractBiliSourceIdentity, extractTrackBvid, extractTrackCid } from '../sourceInspector/identity.ts'
import { invoke } from '@tauri-apps/api/core'
import { canonicalBilibiliBvid } from '../markers/domain.ts'
import { tr } from '../../i18n/translate.ts'
import type { TrackInfo } from '@/stores/player'

export interface BiliVideoPageItem {
  page: number
  cid: number
  part: string
  duration: number
  originalPart?: string
}

// 进程级分 P 缓存 (容量 32, TTL 30 分钟)
interface CacheEntry {
  pages: BiliVideoPageItem[]
  time: number
}
const pageCache = new Map<string, CacheEntry>()
const PAGE_CACHE_TTL_MS = 30 * 60 * 1000
const PAGE_CACHE_MAX_SIZE = 32

export type BiliPagesObserver = (bvid: string, pages: BiliVideoPageItem[]) => void
const pageObservers = new Set<BiliPagesObserver>()

export function registerBiliPagesObserver(observer: BiliPagesObserver): () => void {
  pageObservers.add(observer)
  return () => pageObservers.delete(observer)
}

export interface BiliVideoPagesResult {
  status: 'ok' | 'empty' | 'error'
  pages: BiliVideoPageItem[]
  error?: string
}

export function getCachedBiliVideoPageCount(bvid: string): number | null {
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical) return null
  const cached = pageCache.get(canonical)
  if (cached && Date.now() - cached.time < PAGE_CACHE_TTL_MS) {
    return cached.pages.length
  }
  return null
}

// Reuse a pending lookup across pointer-down, double-click, the picker and the queue.
const inFlight = new Map<string, Promise<BiliVideoPagesResult>>()

export function seedBiliVideoPagesCache(bvid: string, pages: BiliVideoPageItem[]) {
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical || !pages.length) return
  if (pageCache.size >= PAGE_CACHE_MAX_SIZE && !pageCache.has(canonical)) {
    const oldestKey = pageCache.keys().next().value
    if (oldestKey) pageCache.delete(oldestKey)
  }
  pageCache.set(canonical, { pages, time: Date.now() })
  for (const observer of pageObservers) {
    try { observer(canonical, pages) } catch { /* ignore */ }
  }
}

export function clearBiliVideoPagesCache() {
  pageCache.clear()
  inFlight.clear()
}

export async function fetchBiliVideoPagesDetailed(bvid: string): Promise<BiliVideoPagesResult> {
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical) return { status: 'empty', pages: [] }

  const cached = pageCache.get(canonical)
  if (cached && Date.now() - cached.time < PAGE_CACHE_TTL_MS) {
    return {
      status: cached.pages.length > 0 ? 'ok' : 'empty',
      pages: cached.pages,
    }
  }

  const pending = inFlight.get(canonical)
  if (pending) return pending
  const request = loadPages(canonical).finally(() => inFlight.delete(canonical))
  inFlight.set(canonical, request)
  return request
}

async function loadPages(canonical: string): Promise<BiliVideoPagesResult> {
  try {
    const pages = await invoke<BiliVideoPageItem[]>('get_bili_video_pages', { bvid: canonical })
    if (pages && pages.length > 0) {
      if (pageCache.size >= PAGE_CACHE_MAX_SIZE) {
        const oldestKey = pageCache.keys().next().value
        if (oldestKey) pageCache.delete(oldestKey)
      }
      pageCache.set(canonical, { pages, time: Date.now() })
      for (const observer of pageObservers) {
        try { observer(canonical, pages) } catch { /* ignore */ }
      }
      return { status: 'ok', pages }
    }
    return { status: 'empty', pages: [] }
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err || tr('source.loadPartsFailed', 'Failed to load video parts'))
    return { status: 'error', pages: [], error: message }
  }
}

export async function fetchBiliVideoPages(bvid: string): Promise<BiliVideoPageItem[]> {
  const result = await fetchBiliVideoPagesDetailed(bvid)
  return result.pages
}

function extractAlbumStrings(track: TrackInfo | null | undefined): string[] {
  if (!track) return []
  const out: string[] = []
  if (typeof track.album === 'string' && track.album.trim()) out.push(track.album)
  const spAlbum = track.syncPayload?.album
  if (typeof spAlbum === 'string' && spAlbum.trim() && spAlbum !== track.album) {
    out.push(spAlbum)
  }
  return out
}

export { extractTrackBvid, extractTrackCid }

/** 生成包含分 P 区分的稳定身份键（B站同一视频多分 P 靠 cid 隔离统计和历史） */
export function trackPlaybackIdentityKey(track: TrackInfo | null | undefined): string {
  if (!track) return ''
  const identity = extractBiliSourceIdentity(track)
  if (identity) {
    const base = 'bilibili:' + identity.key
    if (identity.cid) return base + ':' + identity.cid
    const page = Number(track.syncPayload?.page ?? track.syncPayload?.partNumber)
    return Number.isSafeInteger(page) && page > 0 ? base + ':p' + page : base
  }
  return `${track.source || 'unknown'}:${track.id}`
}

export function isSameTrackIdentity(a: TrackInfo | null | undefined, b: TrackInfo | null | undefined): boolean {
  if (!a || !b) return false
  return trackPlaybackIdentityKey(a) === trackPlaybackIdentityKey(b)
}

function extractAlbumResolvedRootCid(track: TrackInfo | null | undefined): string {
  if (!track) return ''
  for (const album of extractAlbumStrings(track)) {
    const parts = album.split('|')
    if (
      parts.length >= 5
      && parts[0].trim().toLowerCase() === 'bilibili'
      && (!parts[1].trim() || parts[1].trim() === '0')
      && /^\d+$/.test(parts[parts.length - 1].trim())
    ) {
      return parts[parts.length - 1].trim()
    }
  }
  return ''
}

function stripLeakedRootCidSuffix(title: string, rootCid: string): string {
  const trimmed = title.trim()
  if (!trimmed) return ''
  if (rootCid && trimmed.endsWith(`|${rootCid}`)) {
    return trimmed.slice(0, -(rootCid.length + 1)).trim()
  }
  return trimmed
}

export function extractExplicitVideoTitle(track: TrackInfo | null | undefined): string {
  if (!track) return ''
  const rootCid = extractAlbumResolvedRootCid(track)
  const saved = track.syncPayload?.submissionTitle
  if (typeof saved === 'string' && saved.trim()) {
    return stripLeakedRootCidSuffix(saved, rootCid)
  }
  for (const album of extractAlbumStrings(track)) {
    const parts = album.split('|')
    if (parts.length >= 4 && parts[3].trim()) {
      const hasTrailingRootCid =
        parts.length >= 5
        && parts[0].trim().toLowerCase() === 'bilibili'
        && (!parts[1].trim() || parts[1].trim() === '0')
        && /^\d+$/.test(parts[parts.length - 1].trim())
      const titleParts = hasTrailingRootCid ? parts.slice(3, -1) : parts.slice(3)
      const joined = titleParts.join('|').trim()
      if (joined) return joined
    }
  }
  return ''
}

export function extractVideoTitle(track: TrackInfo | null | undefined): string {
  if (!track) return ''
  const rootCid = extractAlbumResolvedRootCid(track)
  return extractExplicitVideoTitle(track) || stripLeakedRootCidSuffix(track.title || '', rootCid)
}

export function buildBiliPartTracks(
  bvid: string,
  baseTrack: TrackInfo,
  pages: BiliVideoPageItem[],
): TrackInfo[] {
  const videoTitle = extractVideoTitle(baseTrack)
  const avid = baseTrack.syncPayload?.avid ?? baseTrack.syncPayload?.aid
  const isMultiPart = pages.length > 1
  return pages.map(page => {
    const canonicalPart = (page.originalPart || '').trim() || page.part.trim()
    return {
      id: `bilibili:${bvid}`,
      title: isMultiPart ? (canonicalPart || `${videoTitle} - P${page.page}`) : (videoTitle || baseTrack.title),
      artist: baseTrack.artist,
      album: `Bilibili|${page.cid}|${bvid}|${videoTitle}`,
      durationMs: (page.duration || 0) * 1000,
      coverUrl: baseTrack.coverUrl,
      audioUrl: '',
      source: 'bilibili',
      syncPayload: {
        bvid,
        page: page.page,
        submissionTitle: videoTitle,
        ...(page.originalPart ? { originalPart: page.originalPart } : {}),
        ...(avid ? { avid } : {}),
        subAudioId: String(page.cid),
      },
    }
  })
}

/** Merge missing pages without moving manually ordered tracks or unrelated entries. */
export function expandBiliQueue(queue: TrackInfo[], current: number, bvid: string, pages: BiliVideoPageItem[]) {
  const selected = queue[current]
  if (!selected || extractTrackBvid(selected) !== bvid || pages.length < 2) return
  const parts = buildBiliPartTracks(bvid, selected, pages)
  const order = new Map(pages.map((p, i) => [p.cid, i]))
  const pageFor = (t: TrackInfo) => {
    const cid = extractTrackCid(t)
    if (cid) return order.get(cid)
    const page = Number(t.syncPayload?.page ?? t.syncPayload?.partNumber ?? 1)
    const idx = pages.findIndex(p => p.page === page)
    return idx < 0 ? undefined : idx
  }
  const active = pageFor(selected)
  if (active === undefined) return
  const existing = new Map<number, number>()
  const skip = new Set<number>()
  queue.forEach((t, i) => {
    if (extractTrackBvid(t) !== bvid) return
    const page = pageFor(t)
    if (page === undefined) return
    const other = existing.get(page)
    if (other === undefined) existing.set(page, i)
    else if (!extractTrackCid(t) || !extractTrackCid(queue[other])) {
      // A whole submission and its first page can represent the same item.
      const keep = i === current || (other !== current && extractTrackCid(t))
      skip.add(keep ? other : i)
      if (keep) existing.set(page, i)
    }
  })

  const before = new Map<number, TrackInfo[]>()
  let next = -1
  for (let page = parts.length - 1; page >= 0; page--) {
    const index = existing.get(page)
    if (index !== undefined) next = index
    else {
      if (next < 0) next = Math.max(...existing.values()) + 1
      if (!before.has(next)) before.set(next, [])
      before.get(next)!.push(parts[page])
    }
  }
  const tracks: TrackInfo[] = []
  const added: number[] = []
  const remap = new Map<number, number>()
  for (let i = 0; i <= queue.length; i++) {
    for (const part of (before.get(i) ?? []).reverse()) {
      added.push(tracks.length)
      tracks.push(part)
    }
    if (i === queue.length || skip.has(i)) continue
    remap.set(i, tracks.length)
    tracks.push(queue[i])
  }
  return { tracks, added, remap, current: remap.get(current)!, part: parts[active] }
}

export interface BiliQueueRowSong {
  type: 'song'
  track: TrackInfo
  queueIndex: number
  groupKey: string | null
}

export interface BiliQueueRowGroupHeader {
  type: 'group'
  groupKey: string
  bvid: string
  title: string
  coverUrl: string
  totalDurationMs: number
  count: number
  firstQueueIndex: number
}

export type BiliQueueRow = BiliQueueRowSong | BiliQueueRowGroupHeader

/**
 * 将队列中连续相同 BVID 的多项 (>= 2) 聚合为可折叠的分组行。
 * 单项或非 B 站音频保持普通行展示。
 */
export function groupConsecutiveBiliRuns(queue: TrackInfo[]): BiliQueueRow[] {
  if (!queue || queue.length === 0) return []
  const rows: BiliQueueRow[] = []
  let index = 0

  while (index < queue.length) {
    const track = queue[index]
    const bvid = extractTrackBvid(track)
    if (!bvid) {
      rows.push({ type: 'song', track, queueIndex: index, groupKey: null })
      index += 1
      continue
    }

    let end = index + 1
    while (end < queue.length && extractTrackBvid(queue[end]) === bvid) {
      end += 1
    }

    if (end - index < 2) {
      rows.push({ type: 'song', track, queueIndex: index, groupKey: null })
      index += 1
      continue
    }

    const groupKey = `${bvid}@${index}`
    const title = extractVideoTitle(track) || track.title
    let coverUrl = ''
    let totalDurationMs = 0
    for (let i = index; i < end; i += 1) {
      if (!coverUrl && queue[i].coverUrl) coverUrl = queue[i].coverUrl
      totalDurationMs += Math.max(0, queue[i].durationMs || 0)
    }
    rows.push({
      type: 'group',
      groupKey,
      bvid,
      title,
      coverUrl,
      totalDurationMs,
      count: end - index,
      firstQueueIndex: index,
    })

    for (let i = index; i < end; i += 1) {
      rows.push({
        type: 'song',
        track: queue[i],
        queueIndex: i,
        groupKey,
      })
    }
    index = end
  }
  return rows
}
