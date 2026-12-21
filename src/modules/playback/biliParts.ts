// Bilibili 多分 P 视频入队与队列分组（对齐 Android BiliQueueGrouping）。
//
// 1. 点播一个 B 站视频时，当前选中的分 P（或 P1）立即起播。
// 2. 后台异步拉取分 P 列表（带 30 分钟 LRU 缓存，避免重复请求）。
// 3. 若该视频包含多 P（pages.length > 1），自动把其余分 P 作为独立 TrackInfo
//    按顺序插入当前播放项之后，不丢失多 P，切歌后晚到结果直接丢弃。
// 4. 队列中同一视频的连续多分 P 在 UI 上聚合成折叠组。

import { extractBiliSourceIdentity } from '../sourceInspector/identity.ts'
import { invoke } from '@tauri-apps/api/core'
import { canonicalBilibiliBvid } from '../markers/domain.ts'
import type { TrackInfo } from '@/stores/player'

export interface BiliVideoPageItem {
  page: number
  cid: number
  part: string
  duration: number
}

// 进程级分 P 缓存 (容量 32, TTL 30 分钟)
interface CacheEntry {
  pages: BiliVideoPageItem[]
  time: number
}
const pageCache = new Map<string, CacheEntry>()
const PAGE_CACHE_TTL_MS = 30 * 60 * 1000
const PAGE_CACHE_MAX_SIZE = 32

export async function fetchBiliVideoPages(bvid: string): Promise<BiliVideoPageItem[]> {
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical) return []

  const cached = pageCache.get(canonical)
  if (cached && Date.now() - cached.time < PAGE_CACHE_TTL_MS) {
    return cached.pages
  }

  try {
    const pages = await invoke<BiliVideoPageItem[]>('get_bili_video_pages', { bvid: canonical })
    if (pages && pages.length > 0) {
      if (pageCache.size >= PAGE_CACHE_MAX_SIZE) {
        const oldestKey = pageCache.keys().next().value
        if (oldestKey) pageCache.delete(oldestKey)
      }
      pageCache.set(canonical, { pages, time: Date.now() })
      return pages
    }
  } catch {
    // 接口失败时不影响当前播放
  }
  return []
}

export function extractTrackBvid(track: TrackInfo | null | undefined): string | null {
  if (!track) return null
  const rawBvid = (typeof track.syncPayload?.bvid === 'string' ? track.syncPayload.bvid : undefined)
    || track.album?.match(/^Bilibili\|\d+\|([^|]+)/i)?.[1]
    || track.id.match(/^bilibili:([^:]+)/i)?.[1]
  return rawBvid ? canonicalBilibiliBvid(rawBvid) : null
}

export function extractTrackCid(track: TrackInfo | null | undefined): number | null {
  if (!track) return null
  const cidValue = track.syncPayload?.subAudioId ?? track.syncPayload?.sub_audio_id ?? track.syncPayload?.cid
    ?? track.album?.match(/^Bilibili\|(\d+)/i)?.[1]
  const cid = Number(cidValue)
  return Number.isSafeInteger(cid) && cid > 0 ? cid : null
}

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

export function extractVideoTitle(track: TrackInfo | null | undefined): string {
  if (!track) return ''
  const saved = track.syncPayload?.submissionTitle
  if (typeof saved === 'string' && saved.trim()) return saved.trim()
  const parts = track.album?.split('|')
  if (parts && parts.length >= 4 && parts[3].trim()) {
    return parts.slice(3).join('|').trim()
  }
  return track.title
}

export function buildBiliPartTracks(
  bvid: string,
  baseTrack: TrackInfo,
  pages: BiliVideoPageItem[],
): TrackInfo[] {
  const videoTitle = extractVideoTitle(baseTrack)
  const avid = baseTrack.syncPayload?.avid ?? baseTrack.syncPayload?.aid
  return pages.map(page => ({
    id: `bilibili:${bvid}`,
    title: page.part.trim() || `${videoTitle} - P${page.page}`,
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
      ...(avid ? { avid } : {}),
      subAudioId: String(page.cid),
    },
  }))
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
    rows.push({
      type: 'group',
      groupKey,
      bvid,
      title,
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
