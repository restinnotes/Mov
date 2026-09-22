export interface PlaybackQueueTrackIdentity {
  id: string
  playlistKey?: string
  syncPayload?: Record<string, unknown> | null
  album?: string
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

/** 与 biliParts.extractTrackCid 同规则的本地实现（保持本模块零依赖、可单测） */
function trackBiliCid(track: PlaybackQueueTrackIdentity): number | null {
  const payload: Record<string, unknown> =
    track.syncPayload && typeof track.syncPayload === 'object' ? track.syncPayload : {}
  let cid = payloadNumber(payload, ['subAudioId', 'sub_audio_id', 'cid'])
  if ((!cid || cid <= 0) && typeof track.album === 'string') {
    const albumCid = track.album.match(/^Bilibili\|(\d+)/i)?.[1]
    if (albumCid) cid = Number(albumCid)
  }
  return cid && cid > 0 ? cid : null
}

export function resolvePlaybackQueueStartIndex(
  tracks: readonly PlaybackQueueTrackIdentity[],
  requestedTrackId?: string,
  requestedPlaylistKey?: string,
  requestedBiliCid?: number | null,
): number {
  if (tracks.length === 0) return -1

  const normalizedPlaylistKey = requestedPlaylistKey?.trim()
  if (normalizedPlaylistKey) {
    const requestedIndex = tracks.findIndex(
      track => track.playlistKey === normalizedPlaylistKey,
    )
    if (requestedIndex >= 0) return requestedIndex
  }

  const normalizedTrackId = requestedTrackId?.trim()
  if (!normalizedTrackId) return 0

  const firstIndex = tracks.findIndex(track => track.id === normalizedTrackId)
  if (firstIndex < 0) return 0

  // 同一视频多分 P 共用 id：用 cid 精确定位，否则高亮永远卡在第一项
  if (requestedBiliCid && requestedBiliCid > 0) {
    const cidIndex = tracks.findIndex(
      track => track.id === normalizedTrackId && trackBiliCid(track) === requestedBiliCid,
    )
    if (cidIndex >= 0) return cidIndex
  }
  return firstIndex
}
