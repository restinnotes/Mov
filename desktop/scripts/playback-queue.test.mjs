import assert from 'node:assert/strict'
import {
  computeQueueReorderTargetIndex,
  remapIndexAfterMove,
  reorderQueueItems,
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

console.log('playback queue tests passed')
