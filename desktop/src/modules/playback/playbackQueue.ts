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

export interface QueueBiliGroupMeta {
  groupId: string
  complete: boolean
  edited: boolean
}

export interface BiliGroupLookupOptions<T> {
  getBvid: (track: T) => string | null
  sameTrack: (a: T, b: T) => boolean
  getGroupMeta?: (index: number) => QueueBiliGroupMeta | undefined
  pendingIndices?: ReadonlySet<number>
}

interface BiliGroupBucket {
  indices: number[]
  complete: boolean
  edited: boolean
}

function collectBiliGroups<T>(
  queue: readonly T[],
  options: BiliGroupLookupOptions<T>,
  targetBvid: string,
): BiliGroupBucket[] {
  const byId = new Map<string, BiliGroupBucket>()
  const buckets: BiliGroupBucket[] = []
  let i = 0
  while (i < queue.length) {
    if (options.getBvid(queue[i]) !== targetBvid) {
      i += 1
      continue
    }
    const meta = options.getGroupMeta?.(i)
    if (meta?.groupId) {
      let bucket = byId.get(meta.groupId)
      if (!bucket) {
        bucket = { indices: [], complete: meta.complete, edited: meta.edited }
        byId.set(meta.groupId, bucket)
        buckets.push(bucket)
      } else {
        bucket.complete = bucket.complete || meta.complete
        bucket.edited = bucket.edited || meta.edited
      }
      bucket.indices.push(i)
      i += 1
      continue
    }
    const run: number[] = [i]
    let j = i + 1
    while (j < queue.length && options.getBvid(queue[j]) === targetBvid && !options.getGroupMeta?.(j)?.groupId) {
      run.push(j)
      j += 1
    }
    buckets.push({ indices: run, complete: false, edited: false })
    i = j
  }
  return buckets.filter(bucket => bucket.indices.length >= 2)
}

function isBucketActive(
  bucket: BiliGroupBucket,
  current: number,
  pendingIndices?: ReadonlySet<number>,
): boolean {
  if (current >= 0 && bucket.indices.includes(current)) return true
  if (pendingIndices) return bucket.indices.some(idx => pendingIndices.has(idx))
  return bucket.indices.some(idx => idx >= current)
}

/**
 * When ordinary playback selects a part belonging to an active/current multi-part
 * Bilibili group in the queue, jump in-place instead of extracting it out of order.
 */
export function findExistingBiliPartJumpIndex<T>(
  queue: readonly T[],
  current: number,
  target: T,
  options: BiliGroupLookupOptions<T>,
): number {
  const bvid = options.getBvid(target)
  if (!bvid || queue.length === 0) return -1
  const buckets = collectBiliGroups(queue, options, bvid)
  if (buckets.length === 0) return -1

  // 1. Prefer the group containing the currently playing track (allows both forward and backward jumps).
  if (current >= 0 && current < queue.length) {
    const currentBucket = buckets.find(b => b.indices.includes(current))
    if (currentBucket) {
      const hit = currentBucket.indices.find(idx => options.sameTrack(queue[idx], target))
      if (hit !== undefined) return hit
    }
  }

  // 2. Otherwise prefer an active/pending multi-part group (spanning current first, then earliest pending).
  const activeMatches: Array<{ bucket: BiliGroupBucket; hit: number; spansCurrent: boolean; first: number }> = []
  for (const bucket of buckets) {
    if (!isBucketActive(bucket, current, options.pendingIndices)) continue
    const hit = bucket.indices.find(idx => options.sameTrack(queue[idx], target))
    if (hit === undefined) continue
    const first = bucket.indices[0]
    const last = bucket.indices[bucket.indices.length - 1]
    const spansCurrent = current >= 0 && first < current && last > current
    activeMatches.push({ bucket, hit, spansCurrent, first })
  }
  if (activeMatches.length === 0) return -1
  activeMatches.sort((a, b) => {
    if (a.spansCurrent !== b.spansCurrent) return a.spansCurrent ? -1 : 1
    return a.first - b.first
  })
  return activeMatches[0].hit
}

/**
 * Returns true if the queue already has an active curated or user-edited group for
 * the target Bilibili submission, so missing parts should be inserted singly rather
 * than re-expanding the entire submission.
 */
export function hasActiveCuratedOrEditedBiliGroup<T>(
  queue: readonly T[],
  current: number,
  target: T,
  options: BiliGroupLookupOptions<T>,
): boolean {
  const bvid = options.getBvid(target)
  if (!bvid || queue.length === 0) return false
  const buckets = collectBiliGroups(queue, options, bvid)
  return buckets.some(bucket =>
    isBucketActive(bucket, current, options.pendingIndices)
    && (bucket.edited || !bucket.complete),
  )
}

export function findSameListRowIndex<T extends PlaybackQueueTrackIdentity>(
  queue: readonly T[],
  currentIndex: number,
  target: T,
  sameTrack: (a: T, b: T) => boolean,
): number {
  const key = target.playlistKey?.trim()
  if (key) {
    if (currentIndex >= 0 && currentIndex < queue.length && queue[currentIndex].playlistKey === key) {
      return currentIndex
    }
    const exact = queue.findIndex(row => row.playlistKey === key)
    if (exact >= 0) return exact
    if (queue.some(row => !!row.playlistKey?.trim())) return -1
  }
  if (currentIndex >= 0 && currentIndex < queue.length && sameTrack(queue[currentIndex], target)) {
    return currentIndex
  }
  return queue.findIndex(row => sameTrack(row, target))
}

export function planSameListReinsertIndex<T extends PlaybackQueueTrackIdentity>(
  queue: readonly T[],
  sourceTracks: readonly T[],
  target: T,
  currentIndex: number,
  sameTrack: (a: T, b: T) => boolean,
): number {
  const targetKey = target.playlistKey?.trim()
  const matchesSource = (a: T, b: T) => {
    const aKey = a.playlistKey?.trim()
    const bKey = b.playlistKey?.trim()
    if (aKey && bKey) return aKey === bKey
    return sameTrack(a, b)
  }
  const srcIndex = targetKey
    ? sourceTracks.findIndex(row => row.playlistKey?.trim() === targetKey)
    : sourceTracks.findIndex(row => sameTrack(row, target))

  if (srcIndex >= 0) {
    for (let j = srcIndex + 1; j < sourceTracks.length; j += 1) {
      const qIdx = queue.findIndex(row => matchesSource(row, sourceTracks[j]))
      if (qIdx >= 0) return qIdx
    }
    for (let j = srcIndex - 1; j >= 0; j -= 1) {
      const qIdx = queue.findIndex(row => matchesSource(row, sourceTracks[j]))
      if (qIdx >= 0) return qIdx + 1
    }
  }
  return currentIndex >= 0 && currentIndex < queue.length ? currentIndex + 1 : queue.length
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

export function computeQueueRangeReorderTargetIndex(
  length: number,
  fromStart: number,
  fromCount: number,
  targetStart: number,
  targetCount: number,
  position: 'before' | 'after',
): number | null {
  if (fromCount < 1 || targetCount < 1) return null
  const fromEnd = fromStart + fromCount
  const targetEnd = targetStart + targetCount
  if (fromStart < 0 || fromEnd > length || targetStart < 0 || targetEnd > length) return null
  // Reject dropping a block onto/inside itself
  if (targetStart < fromEnd && targetEnd > fromStart) return null
  const rawBoundary = position === 'before' ? targetStart : targetEnd
  const destStart = rawBoundary > fromStart ? rawBoundary - fromCount : rawBoundary
  if (destStart < 0 || destStart > length - fromCount || destStart === fromStart) return null
  return destStart
}

export function remapIndexAfterRangeMove(
  index: number,
  fromStart: number,
  fromCount: number,
  destStart: number,
): number {
  const fromEnd = fromStart + fromCount
  if (index >= fromStart && index < fromEnd) {
    return destStart + (index - fromStart)
  }
  if (destStart > fromStart) {
    return index >= fromEnd && index < destStart + fromCount ? index - fromCount : index
  }
  return index >= destStart && index < fromStart ? index + fromCount : index
}

export function reorderQueueRange<T>(
  items: readonly T[],
  fromStart: number,
  fromCount: number,
  destStart: number,
  currentIndex: number,
): { items: T[]; currentIndex: number } | null {
  if (fromCount < 1 || fromStart < 0 || fromStart + fromCount > items.length) return null
  if (destStart < 0 || destStart > items.length - fromCount || destStart === fromStart) return null
  const next = items.slice()
  const moved = next.splice(fromStart, fromCount)
  next.splice(destStart, 0, ...moved)
  const nextCurrent = currentIndex >= 0 && currentIndex < items.length
    ? remapIndexAfterRangeMove(currentIndex, fromStart, fromCount, destStart)
    : currentIndex
  return { items: next, currentIndex: nextCurrent }
}

export function hasSplitBiliGroupRuns<T>(
  queue: readonly T[],
  bvid: string,
  getBvid: (track: T) => string | null,
): boolean {
  if (!bvid || queue.length < 2) return false
  let runs = 0
  let inRun = false
  for (let i = 0; i < queue.length; i += 1) {
    if (getBvid(queue[i]) === bvid) {
      if (!inRun) {
        runs += 1
        if (runs >= 2) return true
        inRun = true
      }
    } else {
      inRun = false
    }
  }
  return false
}

export interface MergeSplitBiliGroupOptions<T> {
  getBvid: (track: T) => string | null
  getPartKey?: (track: T) => string | null
  getPageNumber?: (track: T) => number | null
}

export interface MergeSplitBiliGroupResult<T> {
  items: T[]
  currentIndex: number
  oldToNew: Map<number, number>
  mergedStart: number
  mergedCount: number
}

/**
 * Gather all non-contiguous runs of a Bilibili submission into one contiguous group
 * anchored at [anchorIndex] (a queue index belonging to the target submission).
 * Pure permutation: preserves all tracks, remaps currentIndex, and sorts parts by
 * page number when all gathered parts have distinct identities.
 */
export function planMergeSplitBiliGroup<T>(
  queue: readonly T[],
  bvid: string,
  anchorIndex: number,
  currentIndex: number,
  options: MergeSplitBiliGroupOptions<T>,
): MergeSplitBiliGroupResult<T> | null {
  if (!bvid || queue.length < 2) return null
  if (!hasSplitBiliGroupRuns(queue, bvid, options.getBvid)) return null

  const matchIndices: number[] = []
  const nonMatchIndices: number[] = []
  for (let i = 0; i < queue.length; i += 1) {
    if (options.getBvid(queue[i]) === bvid) matchIndices.push(i)
    else nonMatchIndices.push(i)
  }
  if (matchIndices.length < 2) return null

  const effectiveAnchor = anchorIndex >= 0 && anchorIndex < queue.length && options.getBvid(queue[anchorIndex]) === bvid
    ? anchorIndex
    : matchIndices[0]

  let nonMatchBefore = 0
  for (const idx of nonMatchIndices) {
    if (idx < effectiveAnchor) nonMatchBefore += 1
    else break
  }

  let orderedMatches = matchIndices.slice()
  if (options.getPageNumber) {
    let distinctParts = true
    if (options.getPartKey) {
      const seen = new Set<string>()
      for (const idx of matchIndices) {
        const key = options.getPartKey(queue[idx])
        if (!key || seen.has(key)) {
          distinctParts = false
          break
        }
        seen.add(key)
      }
    }
    if (distinctParts) {
      const pageByIndex = new Map<number, number | null>()
      let knownPages = 0
      for (const idx of matchIndices) {
        const page = options.getPageNumber(queue[idx])
        const valid = page !== null && Number.isFinite(page) && page > 0 ? page : null
        if (valid !== null) knownPages += 1
        pageByIndex.set(idx, valid)
      }
      if (knownPages >= 2) {
        orderedMatches.sort((a, b) => {
          const pa = pageByIndex.get(a) ?? Number.POSITIVE_INFINITY
          const pb = pageByIndex.get(b) ?? Number.POSITIVE_INFINITY
          if (pa !== pb) return pa - pb
          return a - b
        })
      }
    }
  }

  const newOrder = [
    ...nonMatchIndices.slice(0, nonMatchBefore),
    ...orderedMatches,
    ...nonMatchIndices.slice(nonMatchBefore),
  ]
  const oldToNew = new Map<number, number>()
  newOrder.forEach((oldIdx, newIdx) => oldToNew.set(oldIdx, newIdx))

  const items = newOrder.map(oldIdx => queue[oldIdx])
  const nextCurrent = currentIndex >= 0 && currentIndex < queue.length
    ? (oldToNew.get(currentIndex) ?? currentIndex)
    : currentIndex

  return {
    items,
    currentIndex: nextCurrent,
    oldToNew,
    mergedStart: nonMatchBefore,
    mergedCount: orderedMatches.length,
  }
}
