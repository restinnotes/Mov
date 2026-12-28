import { extractTrackCid } from '../sourceInspector/identity.ts'
import type { TrackInfo } from '@/stores/player'

/** Only the download manifest and task registry use this suffix. */
export function downloadKey(track: Pick<TrackInfo, 'id' | 'album' | 'syncPayload'>): string {
  const cid = track.id.startsWith('bilibili:') && extractTrackCid(track)
  return cid ? platformTrackId(track.id) + ':cid:' + cid : track.id
}

export function platformTrackId(key: string): string {
  return key.startsWith('bilibili:') ? key.replace(/:cid:\d+$/, '') : key
}
