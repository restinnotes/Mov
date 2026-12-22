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

function payloadString(payload: Record<string, unknown>, keys: string[]): string | null {
  for (const key of keys) {
    const value = payload[key]
    if (typeof value === 'string' && value.trim()) return value.trim()
    if (typeof value === 'number' && Number.isSafeInteger(value)) return String(value)
  }
  return null
}

function payloadNumber(payload: Record<string, unknown>, keys: string[]): number | null {
  for (const key of keys) {
    const value = payload[key]
    if (typeof value === 'number' && Number.isSafeInteger(value)) return value
    if (typeof value === 'string' && value.trim() !== '' && /^\d+$/.test(value.trim())) {
      const parsed = Number(value.trim())
      if (Number.isSafeInteger(parsed)) return parsed
    }
  }
  return null
}

export function extractBiliSourceIdentity(
  track: SourceTrackLike | null | undefined,
): BiliSourceIdentity | null {
  if (!track) return null
  const id = typeof track.id === 'string' ? track.id : ''
  const album = typeof track.album === 'string' ? track.album : ''
  const source = typeof track.source === 'string' ? track.source : ''
  const payload: Record<string, unknown> =
    track.syncPayload && typeof track.syncPayload === 'object' ? track.syncPayload : {}

  const isBili = id.startsWith('bilibili:') || source === 'bilibili' || album.startsWith('Bilibili')
  if (!isBili) return null

  const albumBvid = album.match(/^Bilibili\|\d+\|([^|]+)/)?.[1]
  const idRemainder = id.match(/^bilibili:(.+)$/)?.[1]
  const rawBvid =
    payloadString(payload, ['bvid', 'bv_id', 'bvId']) || albumBvid || idRemainder || ''
  const looksNumeric = /^\d+$/.test(rawBvid)
  const bvid = rawBvid && !looksNumeric ? canonicalBilibiliBvid(rawBvid) : null

  let avid = payloadNumber(payload, ['avid', 'aid', 'audioId', 'audio_id'])
  if ((!avid || avid <= 0) && idRemainder && /^\d+$/.test(idRemainder)) avid = Number(idRemainder)
  if ((!avid || avid <= 0) && looksNumeric) avid = Number(rawBvid)

  let cid = payloadNumber(payload, ['subAudioId', 'sub_audio_id', 'cid'])
  const albumCid = album.match(/^Bilibili\|(\d+)/)?.[1]
  if ((!cid || cid <= 0) && albumCid) cid = Number(albumCid)

  if (!bvid && (!avid || avid <= 0)) return null
  return {
    key: bvid || `av${avid as number}`,
    bvid,
    avid: avid && avid > 0 ? avid : null,
    cid: cid && cid > 0 ? cid : null,
  }
}
