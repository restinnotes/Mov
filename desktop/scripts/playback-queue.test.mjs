import assert from 'node:assert/strict'
import {
  computeQueueRangeReorderTargetIndex,
  computeQueueReorderTargetIndex,
  hasSplitBiliGroupRuns,
  planMergeSplitBiliGroup,
  remapIndexAfterMove,
  remapIndexAfterRangeMove,
  reorderQueueItems,
  reorderQueueRange,
  resolvePlaybackQueueStartIndex,
} from '../src/modules/playback/playbackQueue.ts'


const tracks = [
  { id: 'first', playlistKey: 'membership:first' },
  { id: 'second', playlistKey: 'membership:second-a' },
  { id: 'second', playlistKey: 'membership:second-b' },
  { id: 'third', playlistKey: 'membership:third' },
]

assert.equal(resolvePlaybackQueueStartIndex([], 'second'), -1)
assert.equal(resolvePlaybackQueueStartIndex(tracks), 0)
assert.equal(resolvePlaybackQueueStartIndex(tracks, 'third'), 3)
assert.equal(resolvePlaybackQueueStartIndex(tracks, 'missing'), 0)
assert.equal(resolvePlaybackQueueStartIndex(tracks, '  second  '), 1)
assert.equal(
  resolvePlaybackQueueStartIndex(tracks, 'second', 'membership:second-b'),
  2,
)
assert.equal(
  resolvePlaybackQueueStartIndex(tracks, 'second', 'missing-membership'),
  1,
)

// Drag-reorder target resolution
assert.equal(computeQueueReorderTargetIndex(4, 1, 3, 'after'), 3)
assert.equal(computeQueueReorderTargetIndex(4, 1, 3, 'before'), 2)
assert.equal(computeQueueReorderTargetIndex(4, 3, 0, 'before'), 0)
assert.equal(computeQueueReorderTargetIndex(4, 3, 0, 'after'), 1)
assert.equal(computeQueueReorderTargetIndex(4, 1, 2, 'before'), null)
assert.equal(computeQueueReorderTargetIndex(4, 1, 0, 'after'), null)
assert.equal(computeQueueReorderTargetIndex(4, 1, 1, 'before'), null)
assert.equal(computeQueueReorderTargetIndex(4, -1, 2, 'before'), null)

// Reorder items + current index remapping
const letters = ['A', 'B', 'C', 'D']
const moveDown = reorderQueueItems(letters, 1, 3, 1)
assert.deepEqual(moveDown?.items, ['A', 'C', 'D', 'B'])
assert.equal(moveDown?.currentIndex, 3)

const movePastCurrentDown = reorderQueueItems(letters, 1, 3, 2)
assert.deepEqual(movePastCurrentDown?.items, ['A', 'C', 'D', 'B'])
assert.equal(movePastCurrentDown?.currentIndex, 1)

const moveUp = reorderQueueItems(letters, 3, 1, 3)
assert.deepEqual(moveUp?.items, ['A', 'D', 'B', 'C'])
assert.equal(moveUp?.currentIndex, 1)

const movePastCurrentUp = reorderQueueItems(letters, 3, 1, 1)
assert.deepEqual(movePastCurrentUp?.items, ['A', 'D', 'B', 'C'])
assert.equal(movePastCurrentUp?.currentIndex, 2)

const moveOutsideCurrent = reorderQueueItems(letters, 2, 3, 0)
assert.deepEqual(moveOutsideCurrent?.items, ['A', 'B', 'D', 'C'])
assert.equal(moveOutsideCurrent?.currentIndex, 0)

assert.equal(reorderQueueItems(letters, 1, 1, 0), null)
assert.equal(reorderQueueItems(letters, 0, 4, 0), null)
assert.equal(remapIndexAfterMove(2, 0, 2), 1)
assert.equal(remapIndexAfterMove(0, 2, 0), 1)

// Whole-group range drag-reorder target resolution & remapping
// Queue: [A1(0), A2(1), B1(2), B2(3), A3(4), A4(5)]
assert.equal(computeQueueRangeReorderTargetIndex(6, 4, 2, 0, 2, 'after'), 2)
assert.equal(computeQueueRangeReorderTargetIndex(6, 4, 2, 2, 1, 'before'), 2)
assert.equal(computeQueueRangeReorderTargetIndex(6, 0, 2, 4, 2, 'before'), 2)
assert.equal(computeQueueRangeReorderTargetIndex(6, 0, 2, 4, 2, 'after'), 4)
assert.equal(computeQueueRangeReorderTargetIndex(6, 4, 2, 3, 1, 'after'), null) // noop
assert.equal(computeQueueRangeReorderTargetIndex(6, 0, 2, 1, 1, 'before'), null) // overlap

const splitQueue = ['A1', 'A2', 'B1', 'B2', 'A3', 'A4']
const stitchUp = reorderQueueRange(splitQueue, 4, 2, 2, 5)
assert.deepEqual(stitchUp?.items, ['A1', 'A2', 'A3', 'A4', 'B1', 'B2'])
assert.equal(stitchUp?.currentIndex, 3)

const stitchDown = reorderQueueRange(splitQueue, 0, 2, 2, 2)
assert.deepEqual(stitchDown?.items, ['B1', 'B2', 'A1', 'A2', 'A3', 'A4'])
assert.equal(stitchDown?.currentIndex, 0)

assert.equal(remapIndexAfterRangeMove(5, 4, 2, 2), 3)
assert.equal(remapIndexAfterRangeMove(2, 4, 2, 2), 4)
assert.equal(remapIndexAfterRangeMove(1, 0, 2, 3), 4)
assert.equal(remapIndexAfterRangeMove(3, 0, 2, 3), 1)

// Split-group detection and merge planning
const biliItem = (bvid, cid, page) => ({ bvid, cid, page, key: `${bvid}:${cid}` })
const other = (id) => ({ bvid: null, cid: null, page: null, key: id })
const fragmented = [
  biliItem('BV1', 101, 1),
  biliItem('BV1', 102, 2),
  other('B1'),
  other('B2'),
  biliItem('BV1', 103, 3),
  biliItem('BV1', 104, 4),
]
assert.equal(hasSplitBiliGroupRuns(fragmented, 'BV1', x => x.bvid), true)
assert.equal(hasSplitBiliGroupRuns(fragmented.slice(0, 2), 'BV1', x => x.bvid), false)

// Anchor at Run 1 (index 0) -> [BV1(1..4), B1, B2]
const mergedAtFirst = planMergeSplitBiliGroup(fragmented, 'BV1', 0, 5, {
  getBvid: x => x.bvid,
  getPartKey: x => x.key,
  getPageNumber: x => x.page,
})
assert.deepEqual(mergedAtFirst?.items.map(x => x.key), ['BV1:101', 'BV1:102', 'BV1:103', 'BV1:104', 'B1', 'B2'])
assert.equal(mergedAtFirst?.currentIndex, 3)
assert.equal(mergedAtFirst?.mergedStart, 0)
assert.equal(mergedAtFirst?.mergedCount, 4)

// Anchor at Run 2 (index 4) -> [B1, B2, BV1(1..4)] (already-played B1/B2 stay ahead)
const mergedAtSecond = planMergeSplitBiliGroup(fragmented, 'BV1', 4, 5, {
  getBvid: x => x.bvid,
  getPartKey: x => x.key,
  getPageNumber: x => x.page,
})
assert.deepEqual(mergedAtSecond?.items.map(x => x.key), ['B1', 'B2', 'BV1:101', 'BV1:102', 'BV1:103', 'BV1:104'])
assert.equal(mergedAtSecond?.currentIndex, 5)

// Out-of-order split fragments with distinct parts re-sort into canonical page order
const reversedFragments = [
  biliItem('BV1', 103, 3),
  biliItem('BV1', 104, 4),
  other('B1'),
  biliItem('BV1', 101, 1),
  biliItem('BV1', 102, 2),
]
const mergedSorted = planMergeSplitBiliGroup(reversedFragments, 'BV1', 0, 0, {
  getBvid: x => x.bvid,
  getPartKey: x => x.key,
  getPageNumber: x => x.page,
})
assert.deepEqual(mergedSorted?.items.map(x => x.key), ['BV1:101', 'BV1:102', 'BV1:103', 'BV1:104', 'B1'])
assert.equal(mergedSorted?.currentIndex, 2)

// Duplicate replay parts keep relative order instead of interleaving
const duplicateFragments = [
  biliItem('BV1', 101, 1),
  biliItem('BV1', 102, 2),
  other('B1'),
  biliItem('BV1', 101, 1),
  biliItem('BV1', 102, 2),
]
const mergedDup = planMergeSplitBiliGroup(duplicateFragments, 'BV1', 0, 3, {
  getBvid: x => x.bvid,
  getPartKey: x => x.key,
  getPageNumber: x => x.page,
})
assert.deepEqual(mergedDup?.items.map(x => x.key), ['BV1:101', 'BV1:102', 'BV1:101', 'BV1:102', 'B1'])
assert.equal(mergedDup?.currentIndex, 2)

console.log('playback queue tests passed')
