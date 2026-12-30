import { platformTrackId } from '../download/identity.ts'
import type { TrackInfo } from '@/stores/player'
import type { DownloadedTrack } from '@/stores/download'

export const LOCAL_NAMES = ['本地文件', '本地音乐', '本機音樂', '本機檔案', 'ローカル音楽', 'ローカルファイル', 'Local Files', 'Local Music']
export const LIKED_NAMES = ['我喜欢的音乐', '我喜歡的音樂', 'お気に入りの曲', 'Liked Songs', 'My Favorite Music']

export function isLikedPlaylistName(name: string | null | undefined): boolean {
  const trimmed = (name || '').trim().toLowerCase()
  return Boolean(trimmed) && LIKED_NAMES.some(n => n.toLowerCase() === trimmed)
}

export function isLocalPlaylistName(name: string | null | undefined): boolean {
  const trimmed = (name || '').trim().toLowerCase()
  return Boolean(trimmed) && LOCAL_NAMES.some(n => n.toLowerCase() === trimmed)
}

export function displayPlaylistName(
  name: string | null | undefined,
  t: (key: string) => string,
): string {
  if (isLikedPlaylistName(name)) return t('library.liked_songs')
  if (isLocalPlaylistName(name)) return t('library.local_files')
  return name || ''
}

export type LibraryScope = 'all' | 'mov' | 'bilibili' | 'netease' | 'youtube' | 'offline'

export function libraryScope(tab: unknown): LibraryScope {
  switch (tab) {
    case 'local': case 'mov': return 'mov'
    case 'downloads': case 'offline': return 'offline'
    case 'bilibili_favorites': case 'bilibili': return 'bilibili'
    case 'netease_playlists': case 'netease_albums': case 'netease': return 'netease'
    case 'youtube_playlists': case 'youtube': return 'youtube'
    default: return 'all'
  }
}

interface Collection {
  id: string | number
  name: string
  coverUrl: string
  trackCount: number
  artist?: string
  creator?: string
}

export interface SavedCollection extends Collection {
  id: string
  source: string
  isDeleted?: boolean
  browseId?: string
  playlistId?: string
}

export function libraryCollections(
  scope: LibraryScope, query: string, platforms: Record<string, Collection[]>,
  albums: Collection[], saved: SavedCollection[],
) {
  const rows: (SavedCollection & { key: string })[] = []
  const seen = new Set<string>()
  const search = query.trim().toLowerCase()
  function add(source: string, item: Collection, browseId?: string) {
    const platform = source === 'bili' ? 'bilibili' : source === 'youtubeMusic' ? 'youtube'
      : source.startsWith('netease') ? 'netease' : source
    if (scope !== 'all' && scope !== platform) return
    const id = String(item.id)
    const key = source + ':' + (browseId || id)
    if ((!id && !browseId) || seen.has(key)) return
    if (search && ![item.name, item.artist, item.creator, source].some(field => field?.toLowerCase().includes(search))) return
    seen.add(key)
    rows.push({ ...item, source, id, browseId, key })
  }
  for (const item of platforms.bilibili ?? []) add('bili', item)
  for (const item of platforms.netease ?? []) add('netease', item)
  for (const item of albums) add('neteaseAlbum', item)
  for (const item of platforms.youtube ?? []) add('youtubeMusic', item, String(item.id))
  for (const item of saved) {
    if (item.isDeleted) continue
    const browseId = item.source === 'youtubeMusic'
      ? item.browseId || (item.playlistId ? 'VL' + item.playlistId : undefined) : undefined
    add(item.source, item, browseId)
  }
  return rows
}

function fileKey(path: string) {
  return /^[a-z]:[\\/]|^\\\\/i.test(path) ? path.replaceAll('/', '\\').toLowerCase() : path
}

// 同一文件被导入和下载清单同时引用时只显示导入项，不在此处提供删除原件的菜单。
export function offlineRows(imported: TrackInfo[], downloads: DownloadedTrack[]) {
  const seen = new Set<string>()
  const rows: { track: TrackInfo; download?: DownloadedTrack }[] = []
  for (const track of imported) {
    if (!track.audioUrl || seen.has(fileKey(track.audioUrl))) continue
    seen.add(fileKey(track.audioUrl))
    rows.push({ track })
  }
  for (const dl of downloads) {
    if (!dl.filePath || seen.has(fileKey(dl.filePath))) continue
    seen.add(fileKey(dl.filePath))
    rows.push({
      track: { id: platformTrackId(dl.id), playlistKey: dl.id, title: dl.title, artist: dl.artist, album: dl.album, durationMs: dl.durationMs,
        coverUrl: dl.coverUrl || '', audioUrl: dl.filePath, source: dl.source },
      download: dl,
    })
  }
  return rows
}
