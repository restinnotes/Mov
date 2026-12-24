import type { TrackInfo } from '@/stores/player'

export type MovSourceKind = 'bilibili' | 'youtube' | 'netease' | 'qq' | 'local' | 'unknown'

export function resolveTrackSource(
  track?: Pick<TrackInfo, 'id' | 'source' | 'album'> | null,
): MovSourceKind {
  if (!track) return 'unknown'
  const src = (track.source || '').toLowerCase()
  const id = (track.id || '').toLowerCase()
  const albumPrefix = (track.album || '').split('|')[0].trim().toLowerCase()

  if (src === 'bilibili' || id.startsWith('bilibili:') || albumPrefix === 'bilibili') {
    return 'bilibili'
  }
  if (src === 'youtube' || src === 'youtubemusic' || src === 'youtube_music' || id.startsWith('youtube:')) {
    return 'youtube'
  }
  if (src === 'netease' || id.startsWith('netease:') || albumPrefix === 'netease') {
    return 'netease'
  }
  if (src === 'qq' || src === 'qqmusic' || src === 'qq_music' || id.startsWith('qq:') || albumPrefix === 'qq') {
    return 'qq'
  }
  if (src === 'local' || id.startsWith('local:')) {
    return 'local'
  }
  return 'unknown'
}

export function resolveYouTubeWatchUrl(track?: Pick<TrackInfo, 'id' | 'source'> | null): string | null {
  if (!track) return null
  const id = (track.id || '').trim()
  if (id.startsWith('youtube:')) {
    const vid = id.slice('youtube:'.length).trim()
    if (vid) return `https://www.youtube.com/watch?v=${encodeURIComponent(vid)}`
  }
  return null
}
