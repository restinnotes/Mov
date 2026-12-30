// B 站来源身份提取：判断当前播放项是否为 Bilibili，并取出 BVID / AID / CID。
// 逻辑与 NowPlaying markerTrack / playbackSource 物化规则同源，收敛到一处供
// Source Inspector 与 marker 复用。分 P 不在此另建管理界面，P 本身就是队列里的
// 正常 playable item（cid 仅用于 marker 定位与缓存 key 区分）。

import { canonicalBilibiliBvid } from '../markers/domain.ts'

export interface SourceTrackLike {
  id?: unknown
  album?: unknown
  source?: unknown
  syncPayload?: Record<string, unknown> | null | undefined
}

export interface BiliSourceIdentity {
  /** 缓存/请求 key：bvid 优先，否则 `av${avid}` */
  key: string
  bvid: string | null
  /** 评论 oid（= avid）。简介优先 bvid，评论必须 avid。 */
  avid: number | null
  cid: number | null
}

function payloadNumber(payload: Record<string, unknown>, keys: string[]): number | null {
  for (const key of keys) {
    const value = payload[key]
    if (typeof value === 'number' && Number.isSafeInteger(value) && value > 0) return value
    if (typeof value === 'string' && value.trim() !== '' && /^\d+$/.test(value.trim())) {
      const parsed = Number(value.trim())
      if (Number.isSafeInteger(parsed) && parsed > 0) return parsed
    }
  }
  return null
}

function albums(track: SourceTrackLike): string[] {
  return [track.album, track.syncPayload?.album].filter((s): s is string => typeof s === 'string')
}

export function extractTrackCid(track?: SourceTrackLike | null): number | null {
  if (!track) return null
  const cid = payloadNumber(track.syncPayload ?? {}, ['subAudioId', 'sub_audio_id', 'cid'])
  if (cid) return cid
  for (const album of albums(track)) {
    const n = Number(album.match(/^Bilibili\|(\d+)(?:\||$)/i)?.[1])
    if (Number.isSafeInteger(n) && n > 0) return n
  }
  return null
}

export function extractTrackBvid(track?: SourceTrackLike | null): string | null {
  if (!track) return null
  const p = track.syncPayload ?? {}
  const candidates = [p.bvid, p.bv_id, p.bvId, p.audioId, p.audio_id,
    ...albums(track).map(a => a.match(/^Bilibili\|\d*\|([^|]+)/i)?.[1]),
    String(track.id ?? '').match(/^bilibili:([^:]+)/i)?.[1]]
  for (const value of candidates) {
    if (typeof value !== 'string') continue
    const bv = canonicalBilibiliBvid(value.trim())
    if (bv) return bv
  }
  return null
}

export function extractBiliSourceIdentity(track?: SourceTrackLike | null): BiliSourceIdentity | null {
  if (!track) return null
  const id = String(track.id ?? '')
  if (!id.startsWith('bilibili:') && track.source !== 'bilibili' &&
      !albums(track).some(a => /^Bilibili/i.test(a)) && track.syncPayload?.channelId !== 'bilibili') return null
  const bvid = extractTrackBvid(track)
  const cid = extractTrackCid(track)
  const avid = payloadNumber(track.syncPayload ?? {}, ['avid', 'aid', 'audioId', 'audio_id', 'bvid'])
    ?? payloadNumber({ id: id.match(/^bilibili:(\d+)(?::|$)/)?.[1] }, ['id'])
  if (!bvid && !avid) return null
  return {
    key: bvid || `av${avid as number}`,
    bvid,
    avid: avid && avid > 0 ? avid : null,
    cid: cid && cid > 0 ? cid : null,
  }
}

export interface CommentSourceIdentity {
  provider: 'bilibili' | 'netease' | 'qq'
  key: string
  sourceId: string
  bili: BiliSourceIdentity | null
}

/** 统一评论来源提取：支持 Bilibili / 网易云音乐 / QQ 音乐。 */
export function extractCommentSourceIdentity(track?: SourceTrackLike | null): CommentSourceIdentity | null {
  if (!track) return null
  const bili = extractBiliSourceIdentity(track)
  if (bili) {
    return { provider: 'bilibili', key: bili.key, sourceId: bili.bvid || String(bili.avid ?? ''), bili }
  }
  const id = String(track.id ?? '').trim()
  const p = track.syncPayload ?? {}
  if (id.startsWith('netease:') || track.source === 'netease' || p.channelId === 'netease') {
    const rawId = id.match(/^netease:(\d+)/)?.[1] ?? (p.id != null ? String(p.id) : '')
    const num = Number(rawId)
    if (Number.isSafeInteger(num) && num > 0) {
      return { provider: 'netease', key: `netease:${num}`, sourceId: String(num), bili: null }
    }
  }
  if (id.startsWith('qq:') || track.source === 'qq' || p.channelId === 'qq') {
    const mid = (id.match(/^qq:([^:]+)/)?.[1] ?? (typeof p.audioId === 'string' ? p.audioId : '') ?? '').trim()
    if (mid) {
      return { provider: 'qq', key: `qq:${mid}`, sourceId: mid, bili: null }
    }
  }
  return null
}
