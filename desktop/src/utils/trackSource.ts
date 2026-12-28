export type MovSourceKind = 'bilibili' | 'youtube' | 'netease' | 'qq' | 'local' | 'unknown'

export type TrackSourceLike = {
  id?: unknown
  source?: unknown
  album?: unknown
  syncPayload?: Record<string, unknown> | null
}

function asString(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

export function resolveTrackSource(
  track?: TrackSourceLike | null,
): MovSourceKind {
  if (!track) return 'unknown'
  const src = asString(track.source).toLowerCase()
  const id = asString(track.id).toLowerCase()
  const albumPrefix = asString(track.album).split('|')[0].trim().toLowerCase()
  const channelId = String(track.syncPayload?.channelId ?? '').trim().toLowerCase()

  if (src === 'bilibili' || id.startsWith('bilibili:') || albumPrefix === 'bilibili' || channelId === 'bilibili') {
    return 'bilibili'
  }
  if (
    src === 'youtube' ||
    src === 'youtubemusic' ||
    src === 'youtube_music' ||
    id.startsWith('youtube:') ||
    channelId === 'youtube' ||
    channelId === 'youtubemusic' ||
    channelId === 'youtube_music'
  ) {
    return 'youtube'
  }
  if (src === 'netease' || id.startsWith('netease:') || albumPrefix === 'netease' || channelId === 'netease') {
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

function extractVideoIdFromMediaUri(raw?: unknown): string | null {
  if (typeof raw !== 'string') return null
  const trimmed = raw.trim()
  if (!trimmed) return null
  if (trimmed.startsWith('ytmusic://video/')) {
    const rest = trimmed.slice('ytmusic://video/'.length)
    const id = decodeURIComponent(rest.split(/[?#]/)[0] || '').trim()
    return id || null
  }
  try {
    const url = new URL(trimmed)
    const host = url.hostname.toLowerCase()
    if (host === 'youtu.be') {
      const id = url.pathname.replace(/^\/+/, '').split('/')[0]?.trim()
      return id || null
    }
    if (host === 'youtube.com' || host.endsWith('.youtube.com')) {
      const v = url.searchParams.get('v')?.trim()
      return v || null
    }
  } catch {
    // ignore invalid URI
  }
  return null
}

export function extractYouTubeVideoId(track?: TrackSourceLike | null): string | null {
  if (!track) return null
  const id = asString(track.id).trim()
  if (id.startsWith('youtube:')) {
    const vid = id.slice('youtube:'.length).trim()
    if (vid) return vid
  }
  const payload = track.syncPayload
  if (payload && typeof payload === 'object') {
    const fromUri = extractVideoIdFromMediaUri(payload.mediaUri ?? payload.media_uri)
    if (fromUri) return fromUri
    const channelId = String(payload.channelId ?? '').trim().toLowerCase()
    if (channelId === 'youtube' || channelId === 'youtubemusic' || channelId === 'youtube_music' || resolveTrackSource(track) === 'youtube') {
      const audioId = String(payload.audioId ?? payload.audio_id ?? '').trim()
      if (audioId) return audioId
    }
  }
  return null
}

export function resolveYouTubeWatchUrl(
  track?: TrackSourceLike | null,
  progressSeconds?: number | null,
): string | null {
  const vid = extractYouTubeVideoId(track)
  if (!vid) return null
  const url = new URL('https://www.youtube.com/watch')
  url.searchParams.set('v', vid)
  if (typeof progressSeconds === 'number' && Number.isFinite(progressSeconds) && progressSeconds >= 1) {
    url.searchParams.set('t', `${Math.floor(progressSeconds)}s`)
  }
  return url.href
}

export function resolveYouTubePlaylistUrl(playlistOrBrowseId?: string | null): string | null {
  const raw = (playlistOrBrowseId || '').trim()
  if (!raw) return null
  const playlistId = raw.startsWith('VL') && raw.length > 2 ? raw.slice(2) : raw
  if (!playlistId) return null
  const url = new URL('https://www.youtube.com/playlist')
  url.searchParams.set('list', playlistId)
  return url.href
}
