export interface Checkpoint {
  status: 'playing' | 'paused' | 'ended'
  positionMs: number
  speed: number
  updatedAt: number
}

const HANDOFF_COVER_URL_MAX_LENGTH = 1024

export function sanitizeHandoffCoverUrl(url: unknown): string {
  if (typeof url !== 'string') return ''
  const trimmed = url.trim()
  if (!trimmed || trimmed.length > HANDOFF_COVER_URL_MAX_LENGTH) return ''
  return /^https?:\/\//i.test(trimmed) ? trimmed : ''
}

export function extractHandoffTrackCoverUrl(track: {
  coverUrl?: unknown
  syncPayload?: Record<string, unknown> | null
} | null | undefined): string {
  const payload = track?.syncPayload
  for (const candidate of [
    payload?.customCoverUrl,
    payload?.custom_cover_url,
    track?.coverUrl,
    payload?.coverUrl,
    payload?.cover_url,
  ]) {
    const valid = sanitizeHandoffCoverUrl(candidate)
    if (valid) return valid
  }
  return ''
}

export function deriveDeterministicTrackCoverUrl(track: {
  id?: unknown
  syncPayload?: Record<string, unknown> | null
} | null | undefined): string {
  const id = typeof track?.id === 'string' ? track.id.trim() : ''
  if (id.startsWith('youtube:')) {
    const videoId = id.slice('youtube:'.length).trim()
    if (videoId) return `https://i.ytimg.com/vi/${encodeURIComponent(videoId)}/hqdefault.jpg`
  }
  const mediaUri = String(track?.syncPayload?.mediaUri ?? track?.syncPayload?.media_uri ?? '').trim()
  if (mediaUri.startsWith('ytmusic://video/')) {
    const videoId = mediaUri.slice('ytmusic://video/'.length).split('?')[0].trim()
    if (videoId) return `https://i.ytimg.com/vi/${encodeURIComponent(videoId)}/hqdefault.jpg`
  }
  return ''
}

export function estimatePlayback(state: Checkpoint, durationMs: number, now: number) {
  const age = Math.max(0, now - state.updatedAt)
  const live = state.status === 'playing' && age < 90_000
  const position = Math.round(state.positionMs + (live ? age * state.speed : 0))
  const positionMs = durationMs > 0 ? Math.min(durationMs, position) : position
  return { live, positionMs, resumeMs: Math.max(0, positionMs - (live ? 3000 : 0)) }
}
