import type { TrackInfo } from '@/stores/player'
import { resolveNeteaseCover } from '../../utils/neteaseCover.ts'
import {
  extractNeteaseSongId, isNeteaseTrack, parseNeteasePrivilegeFeeMap, parseNeteaseSongFee,
  type NeteaseArtistRef,
} from './metadata.ts'

export function parseNeteaseArtistRefs(raw: any): NeteaseArtistRef[] {
  const list = Array.isArray(raw) ? raw : (raw ? [raw] : [])
  const seen = new Set<number>()
  const out: NeteaseArtistRef[] = []
  for (const item of list) {
    const id = Number(item?.id)
    const name = String(item?.name || '').trim()
    if (!Number.isSafeInteger(id) || id <= 0 || !name || seen.has(id)) continue
    seen.add(id)
    out.push({ id, name })
  }
  return out
}

export function parseNeteaseTracks(data: any, albumId?: number): TrackInfo[] {
  const album = albumId ? data?.album : undefined
  const songs = albumId ? data?.songs : data?.playlist?.tracks
  if (!Array.isArray(songs)) return []
  const fees = parseNeteasePrivilegeFeeMap(data)
  const seen = new Set<number>()
  const tracks: TrackInfo[] = []
  for (const song of songs) {
    const id = Number(song?.id)
    if (!Number.isSafeInteger(id) || id <= 0 || seen.has(id)) continue
    seen.add(id)
    const artists = parseNeteaseArtistRefs(song.ar || song.artists)
    const al = song.al || song.album
    const albumKey = Number(al?.id || album?.id || albumId)
    const fee = parseNeteaseSongFee(song, fees.get(id))
    tracks.push({
      id: `netease:${id}`,
      title: song.name || '',
      artist: (song.ar || song.artists || []).map((a: any) => a.name).join(', '),
      album: al?.name || album?.name || '',
      durationMs: song.dt || song.duration || 0,
      coverUrl: resolveNeteaseCover(al?.picUrl, al?.pic, album?.picUrl, album?.blurPicUrl,
        album?.picUrl_str, album?.coverImgUrl, album?.pic),
      audioUrl: '',
      source: 'netease',
      syncPayload: {
        channelId: 'netease', audioId: String(id),
        ...(Number.isSafeInteger(albumKey) && albumKey > 0 ? { albumId: albumKey } : {}),
        ...(artists.length ? { neteaseArtists: artists } : {}),
        ...(fee !== null ? { neteaseFee: fee } : {}),
      },
    })
  }
  return tracks
}

// 只插入缺失的曲目。以点中的那首为锚点，保留旧队列中其他歌曲的位置关系。
export function missingAlbumTracks(queue: TrackInfo[], current: TrackInfo, album: TrackInfo[]) {
  const id = extractNeteaseSongId(current)
  const index = album.findIndex(track => extractNeteaseSongId(track) === id)
  if (!id || index < 0) return { before: [], after: [] }
  const seen = new Set(queue.filter(isNeteaseTrack).map(extractNeteaseSongId))
  const missing = (track: TrackInfo) => {
    const key = extractNeteaseSongId(track)
    if (!key || seen.has(key)) return false
    seen.add(key)
    return true
  }
  return { before: album.slice(0, index).filter(missing), after: album.slice(index + 1).filter(missing) }
}
