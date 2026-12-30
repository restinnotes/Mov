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

/** Reuse pending occurrences, but keep the played prefix as history. */
export function planQueueInsertion<T>(
  queue: readonly T[], current: number, item: T, same: (a: T, b: T) => boolean,
  pending?: ReadonlySet<number>,
) {
  if (current >= 0 && current < queue.length && same(queue[current], item)) return null
  const existing = queue.findIndex((row, i) =>
    (pending ? pending.has(i) : i > current) && same(row, item))
  const previous = existing >= 0 && existing < current ? current - 1 : current
  return { existing, previous, target: previous + 1 }
}

export function computeQueueReorderTargetIndex(
  length: number,
  fromIndex: number,
  toIndex: number,
  position: 'before' | 'after',
): number | null {
  if (fromIndex < 0 || fromIndex >= length || toIndex < 0 || toIndex >= length) return null
  if (fromIndex === toIndex) return null
  const adjustedTo = toIndex > fromIndex ? toIndex - 1 : toIndex
  const insertIndex = position === 'after' ? adjustedTo + 1 : adjustedTo
  if (insertIndex < 0 || insertIndex >= length || insertIndex === fromIndex) return null
  return insertIndex
}

export function remapIndexAfterMove(
  index: number,
  fromIndex: number,
  insertIndex: number,
): number {
  if (index === fromIndex) return insertIndex
  if (fromIndex < insertIndex) {
    return index > fromIndex && index <= insertIndex ? index - 1 : index
  }
  return index >= insertIndex && index < fromIndex ? index + 1 : index
}

export function reorderQueueItems<T>(
  items: readonly T[],
  fromIndex: number,
  toIndex: number,
  currentIndex: number,
): { items: T[]; currentIndex: number } | null {
  if (fromIndex < 0 || fromIndex >= items.length || toIndex < 0 || toIndex >= items.length) return null
  if (fromIndex === toIndex) return null
  const next = items.slice()
  const [moved] = next.splice(fromIndex, 1)
  next.splice(toIndex, 0, moved)
  const nextCurrent = currentIndex >= 0 && currentIndex < items.length
    ? remapIndexAfterMove(currentIndex, fromIndex, toIndex)
    : currentIndex
  return { items: next, currentIndex: nextCurrent }
}
