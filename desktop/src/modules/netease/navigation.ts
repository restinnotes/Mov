import { parseNeteaseTracks } from './album'
import { invoke } from '@tauri-apps/api/core'
import type { Router } from 'vue-router'
import type { TrackInfo } from '@/stores/player'
import { createLogger } from '@/utils/logger'
import {
  clearNeteaseTrackMetadataCache,
  extractKnownNeteaseAlbum,
  extractKnownNeteaseArtists,
  extractKnownNeteaseFee,
  extractNeteaseSongId,
  isNeteaseTrack,
  parseNeteasePrivilegeFeeMap,
  parseNeteaseSongDetailMetadata,
  parseNeteaseSongFee,
  resolveNeteaseAccessTag,
  resolveNeteaseTrackMetadataWithFetcher,
  type NeteaseAccessTag,
  type NeteaseAlbumRef,
  type NeteaseArtistRef,
  type NeteaseTrackMetadata,
} from './metadata'

export {
  clearNeteaseTrackMetadataCache,
  extractKnownNeteaseAlbum,
  extractKnownNeteaseArtists,
  extractKnownNeteaseFee,
  extractNeteaseSongId,
  isNeteaseTrack,
  parseNeteasePrivilegeFeeMap,
  parseNeteaseSongDetailMetadata,
  parseNeteaseSongFee,
  resolveNeteaseAccessTag,
  type NeteaseAccessTag,
  type NeteaseAlbumRef,
  type NeteaseArtistRef,
  type NeteaseTrackMetadata,
}

const log = createLogger('netease-nav')

export interface NeteaseWorkspaceNavHost {
  listenOpen: boolean
  showOriginalTitleModal: boolean
  openNeteaseArtistPicker: (artists: NeteaseArtistRef[]) => void
}

export interface NeteaseToastHost {
  error: (msg: string) => void
}

export async function resolveNeteaseTrackMetadata(
  track?: TrackInfo | null,
  fetcher: (songId: number) => Promise<any> = (songId) =>
    invoke<any>('get_netease_song_detail', { songId }),
): Promise<NeteaseTrackMetadata> {
  return resolveNeteaseTrackMetadataWithFetcher(track, fetcher)
}

const pendingAlbums = new Map<number, Promise<TrackInfo[]>>()

export async function loadNeteaseTrackAlbum(track: TrackInfo): Promise<TrackInfo[]> {
  const songId = extractNeteaseSongId(track)
  if (!songId || !isNeteaseTrack(track)) return []
  const album = extractKnownNeteaseAlbum(track) ?? (await resolveNeteaseTrackMetadata(track)).album
  if (!album) return []
  const albumId = album.id
  let request = pendingAlbums.get(albumId)
  if (!request) {
    request = invoke<any>('get_album_detail', { albumId })
      .then(data => parseNeteaseTracks(data, albumId))
      .finally(() => pendingAlbums.delete(albumId))
    pendingAlbums.set(albumId, request)
  }
  const tracks = await request
  return tracks.some(item => extractNeteaseSongId(item) === songId) ? tracks : []
}

export async function navigateToNeteaseAlbum(
  albumId: number,
  router: Router,
  ws?: Partial<NeteaseWorkspaceNavHost>,
) {
  if (!Number.isSafeInteger(albumId) || albumId <= 0) return
  if (ws) {
    if ('showOriginalTitleModal' in ws) ws.showOriginalTitleModal = false
    if ('listenOpen' in ws) ws.listenOpen = false
  }
  await router.push({ name: 'netease-album', params: { id: String(albumId) } })
}

export async function navigateToNeteaseArtist(
  artist: NeteaseArtistRef,
  router: Router,
  ws?: Partial<NeteaseWorkspaceNavHost>,
) {
  if (!Number.isSafeInteger(artist.id) || artist.id <= 0) return
  if (ws) {
    if ('showOriginalTitleModal' in ws) ws.showOriginalTitleModal = false
    if ('listenOpen' in ws) ws.listenOpen = false
  }
  await router.push({
    name: 'netease-artist',
    params: { id: String(artist.id) },
    query: artist.name ? { name: artist.name } : undefined,
  })
}

export async function openNeteaseTrackAlbum(
  track: TrackInfo | null | undefined,
  router: Router,
  ws?: Partial<NeteaseWorkspaceNavHost>,
  toast?: NeteaseToastHost,
): Promise<boolean> {
  if (!track || !isNeteaseTrack(track)) return false
  const knownAlbum = extractKnownNeteaseAlbum(track)
  if (knownAlbum) {
    await navigateToNeteaseAlbum(knownAlbum.id, router, ws)
    return true
  }
  try {
    const meta = await resolveNeteaseTrackMetadata(track)
    if (!meta.album) {
      toast?.error('暂无法获取该单曲的网易云专辑信息')
      return false
    }
    await navigateToNeteaseAlbum(meta.album.id, router, ws)
    return true
  } catch (e) {
    log.error('Open NetEase album failed:', e)
    toast?.error('获取专辑信息失败')
    return false
  }
}

export async function openNeteaseTrackArtist(
  track: TrackInfo | null | undefined,
  router: Router,
  ws?: NeteaseWorkspaceNavHost,
  toast?: NeteaseToastHost,
): Promise<boolean> {
  if (!track || !isNeteaseTrack(track)) return false
  const knownArtists = extractKnownNeteaseArtists(track)
  if (knownArtists.length === 1) {
    await navigateToNeteaseArtist(knownArtists[0], router, ws)
    return true
  }
  if (knownArtists.length > 1 && ws) {
    ws.openNeteaseArtistPicker(knownArtists)
    return true
  }
  try {
    const meta = await resolveNeteaseTrackMetadata(track)
    if (meta.artists.length === 0) {
      toast?.error('这首歌没有可打开的网易云歌手信息')
      return false
    }
    if (meta.artists.length === 1 || !ws) {
      await navigateToNeteaseArtist(meta.artists[0], router, ws)
      return true
    }
    ws.openNeteaseArtistPicker(meta.artists)
    return true
  } catch (e) {
    log.error('Open NetEase artist failed:', e)
    toast?.error('获取歌手信息失败')
    return false
  }
}
