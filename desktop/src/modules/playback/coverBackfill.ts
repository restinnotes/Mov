import { invoke } from '@tauri-apps/api/core'
import { extractBiliSourceIdentity, extractTrackBvid } from '../sourceInspector/identity.ts'
import { deriveDeterministicTrackCoverUrl, sanitizeHandoffCoverUrl } from './handoff.ts'
import type { TrackInfo } from '@/stores/player'

const resolvedCoverCache = new Map<string, string>()
const inFlight = new Map<string, Promise<string>>()

export async function fetchPlatformTrackCoverUrl(track: TrackInfo): Promise<string> {
  const deterministic = deriveDeterministicTrackCoverUrl(track)
  if (deterministic) return deterministic

  const key = `${track.id}|${track.album || ''}`
  const cached = resolvedCoverCache.get(key)
  if (cached) return cached
  const pending = inFlight.get(key)
  if (pending) return pending

  const request = (async () => {
    try {
      const source = track.source || track.id.split(':')[0]
      if (source === 'bilibili' || track.id.startsWith('bilibili:')) {
        const bvid = extractTrackBvid(track)
        const identity = extractBiliSourceIdentity(track)
        const avid = identity?.avid ?? null
        if (!bvid && !avid) return ''
        const info = await invoke<{ cover?: string }>('get_bili_source_info', {
          bvid: bvid || null,
          avid: avid && Number.isFinite(avid) && avid > 0 ? avid : null,
          bypassTranslation: true,
        })
        const cover = sanitizeHandoffCoverUrl(info?.cover)
        if (cover) resolvedCoverCache.set(key, cover)
        return cover
      }
      if (source === 'netease' || track.id.startsWith('netease:')) {
        const rawId = Number(track.id.replace(/^netease:/, ''))
        if (!Number.isSafeInteger(rawId) || rawId <= 0) return ''
        const detail = await invoke<{ songs?: Array<{ al?: { picUrl?: string } }> }>(
          'get_netease_song_detail',
          { songId: rawId },
        )
        const rawPic = detail?.songs?.[0]?.al?.picUrl
        const cover = sanitizeHandoffCoverUrl(
          typeof rawPic === 'string' ? rawPic.replace(/^http:\/\//i, 'https://') : '',
        )
        if (cover) resolvedCoverCache.set(key, cover)
        return cover
      }
      return ''
    } catch {
      return ''
    } finally {
      inFlight.delete(key)
    }
  })()

  inFlight.set(key, request)
  return request
}
