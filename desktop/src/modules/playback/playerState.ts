import { extractTrackCid } from '../sourceInspector/identity.ts'
export interface PlaybackStateTrackIdentity {
  id: string
  playlistKey?: string
}

export interface PersistedPlaybackQueue<T> {
  queue: T[]
  queueIndex: number
  hasPlaybackSession: boolean
  currentTrackCid?: number
  currentTrackId?: string
  currentTrackPlaylistKey?: string
}

export interface RestoredPlaybackQueue<T> {
  queue: T[]
  queueIndex: number
  currentTrack: T | null
  hasPlaybackSession: boolean
}

export function buildPersistedPlaybackQueue<T extends PlaybackStateTrackIdentity>(
  queue: readonly T[],
  queueIndex: number,
  currentTrack: T | null,
  compact: boolean,
): PersistedPlaybackQueue<T> {
  const persistedQueue = compact
    ? currentTrack ? [currentTrack] : []
    : [...queue]
  let persistedIndex = -1
  if (persistedQueue.length > 0 && currentTrack) {
    persistedIndex = compact
      ? 0
      : clampQueueIndex(queueIndex, persistedQueue.length)
  }

  return {
    queue: persistedQueue,
    queueIndex: persistedIndex,
    hasPlaybackSession: currentTrack !== null,
    ...(extractTrackCid(currentTrack) ? { currentTrackCid: extractTrackCid(currentTrack)! } : {}),
    currentTrackId: currentTrack?.id,
    currentTrackPlaylistKey: currentTrack?.playlistKey,
  }
}

export function restorePersistedPlaybackQueue<T extends PlaybackStateTrackIdentity>(
  rawQueue: unknown,
  rawQueueIndex: unknown,
  rawHasPlaybackSession: unknown,
  currentTrackId: unknown,
  currentTrackPlaylistKey: unknown,
  normalizeTrack: (raw: unknown) => T,
  canRestoreTrack: (track: T) => boolean,
  currentTrackCid?: number,
): RestoredPlaybackQueue<T> {
  let retainedSlot = -1
  let retainedCount = 0
  const queue = Array.isArray(rawQueue)
    ? rawQueue.flatMap((raw, rawIndex) => {
        try {
          const track = normalizeTrack(raw)
          if (!canRestoreTrack(track)) return []
          if (rawIndex === rawQueueIndex) retainedSlot = retainedCount
          retainedCount++
          return [track]
        } catch {
          return []
        }
      })
    : []

  if (queue.length === 0) {
    return {
      queue,
      queueIndex: -1,
      currentTrack: null,
      hasPlaybackSession: false,
    }
  }

  const hasPersistedIdentity = (
    typeof currentTrackId === 'string' && currentTrackId.length > 0
  ) || (
    typeof currentTrackPlaylistKey === 'string' && currentTrackPlaylistKey.length > 0
  )
  const explicitlyWithoutSession = rawHasPlaybackSession === false
  const legacyStateWithoutSession = rawHasPlaybackSession === undefined
    && !hasPersistedIdentity
    && typeof rawQueueIndex === 'number'
    && rawQueueIndex < 0
  if (explicitlyWithoutSession || legacyStateWithoutSession) {
    return {
      queue,
      queueIndex: -1,
      currentTrack: null,
      hasPlaybackSession: false,
    }
  }

  const partIndex = currentTrackCid ? queue.findIndex(track =>
    track.id === currentTrackId && extractTrackCid(track) === currentTrackCid) : -1
  const restoredTrackIndex = partIndex >= 0 ? partIndex : findTrackIndex(
    queue,
    typeof currentTrackId === 'string' ? currentTrackId : '',
    typeof currentTrackPlaylistKey === 'string' ? currentTrackPlaylistKey : '',
  )
  const fallbackIndex = typeof rawQueueIndex === 'number'
    ? clampQueueIndex(rawQueueIndex, queue.length)
    : 0
  // A submission's parts share a track id. Prefer the checked saved slot,
  // adjusted for files no longer present, rather than the first matching id.
  const slot = queue[retainedSlot]
  const correctSlot = slot && (!currentTrackCid || extractTrackCid(slot) === currentTrackCid) && (!currentTrackId || slot.id === currentTrackId)
    && (!currentTrackPlaylistKey || slot.playlistKey === currentTrackPlaylistKey)
  const queueIndex = correctSlot ? retainedSlot : restoredTrackIndex >= 0 ? restoredTrackIndex : fallbackIndex
  const currentTrack = queue[queueIndex] ?? null

  return {
    queue,
    queueIndex,
    currentTrack,
    hasPlaybackSession: currentTrack !== null,
  }
}

export function remapPersistedIndices(
  rawIndices: unknown,
  rawToRestored: ReadonlyMap<number, number>,
  queueLength: number,
  excludeIndex?: number,
): number[] {
  if (!Array.isArray(rawIndices)) return []
  const seen = new Set<number>()
  const out: number[] = []
  for (const raw of rawIndices) {
    if (typeof raw !== 'number' || !Number.isInteger(raw)) continue
    const mapped = rawToRestored.get(raw)
    if (mapped === undefined || mapped < 0 || mapped >= queueLength) continue
    if (excludeIndex !== undefined && mapped === excludeIndex) continue
    if (seen.has(mapped)) continue
    seen.add(mapped)
    out.push(mapped)
  }
  return out
}

export function buildRawToRestoredIndexMap<T extends PlaybackStateTrackIdentity>(
  rawQueue: unknown,
  normalizeTrack: (raw: unknown) => T,
  canRestoreTrack: (track: T) => boolean,
): Map<number, number> {
  const map = new Map<number, number>()
  if (!Array.isArray(rawQueue)) return map
  let retainedCount = 0
  for (let rawIndex = 0; rawIndex < rawQueue.length; rawIndex += 1) {
    try {
      const track = normalizeTrack(rawQueue[rawIndex])
      if (!canRestoreTrack(track)) continue
      map.set(rawIndex, retainedCount)
      retainedCount += 1
    } catch {
      // skip invalid entries
    }
  }
  return map
}

function findTrackIndex<T extends PlaybackStateTrackIdentity>(
  queue: readonly T[],
  currentTrackId: string,
  currentTrackPlaylistKey: string,
): number {
  if (currentTrackPlaylistKey) {
    const playlistIndex = queue.findIndex(track => track.playlistKey === currentTrackPlaylistKey)
    if (playlistIndex >= 0) return playlistIndex
  }
  if (currentTrackId) {
    return queue.findIndex(track => track.id === currentTrackId)
  }
  return -1
}

function clampQueueIndex(queueIndex: number, queueLength: number): number {
  if (queueLength <= 0) return -1
  const integerIndex = Number.isFinite(queueIndex) ? Math.trunc(queueIndex) : 0
  return Math.min(Math.max(integerIndex, 0), queueLength - 1)
}
