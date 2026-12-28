import { extractTrackCid } from '../sourceInspector/identity.ts'

export interface PlaybackQueueTrackIdentity {
  id: string
  playlistKey?: string
  syncPayload?: Record<string, unknown> | null
  album?: string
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
      track => track.id === normalizedTrackId && extractTrackCid(track) === requestedBiliCid,
    )
    if (cidIndex >= 0) return cidIndex
  }
  return firstIndex
}
