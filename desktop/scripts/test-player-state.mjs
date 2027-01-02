import assert from 'node:assert/strict'
import {
  buildPersistedPlaybackQueue,
  buildRawToRestoredIndexMap,
  remapPersistedIndices,
  restorePersistedPlaybackQueue,
} from '../src/modules/playback/playerState.ts'


const first = { id: 'netease:1', playlistKey: 'playlist:first', audioUrl: '' }
const current = { id: 'netease:1', playlistKey: 'playlist:current', audioUrl: '' }
const last = { id: 'netease:2', playlistKey: 'playlist:last', audioUrl: '' }

const full = buildPersistedPlaybackQueue([first, current, last], 1, current, false)
assert.deepEqual(full, {
  queue: [first, current, last],
  queueIndex: 1,
  hasPlaybackSession: true,
  currentTrackId: 'netease:1',
  currentTrackPlaylistKey: 'playlist:current',
})

const compact = buildPersistedPlaybackQueue([first, current, last], 1, current, true)
assert.deepEqual(compact, {
  queue: [current],
  queueIndex: 0,
  hasPlaybackSession: true,
  currentTrackId: 'netease:1',
  currentTrackPlaylistKey: 'playlist:current',
})

const normalize = raw => {
  if (!raw || typeof raw !== 'object') throw new Error('invalid track')
  return raw
}
const canRestore = track => !!track.id && (!!track.audioUrl || !track.id.startsWith('local:'))

const restored = restorePersistedPlaybackQueue(
  [null, { id: 'local:missing', audioUrl: '' }, first, current, last],
  3,
  true,
  'netease:1',
  'playlist:current',
  normalize,
  canRestore,
)
assert.deepEqual(restored.queue, [first, current, last])
assert.equal(restored.queueIndex, 1)
assert.equal(restored.currentTrack, current)
assert.equal(restored.hasPlaybackSession, true)

const legacyRestored = restorePersistedPlaybackQueue(
  [first, last],
  99.8,
  undefined,
  undefined,
  undefined,
  normalize,
  canRestore,
)
assert.equal(legacyRestored.queueIndex, 1)
assert.equal(legacyRestored.currentTrack, last)
assert.equal(legacyRestored.hasPlaybackSession, true)

const empty = restorePersistedPlaybackQueue(
  [{ id: 'local:missing', audioUrl: '' }],
  0,
  true,
  'local:missing',
  undefined,
  normalize,
  canRestore,
)
assert.deepEqual(empty.queue, [])
assert.equal(empty.queueIndex, -1)
assert.equal(empty.currentTrack, null)
assert.equal(empty.hasPlaybackSession, false)

const queuedWithoutSession = buildPersistedPlaybackQueue([first, last], -1, null, false)
assert.equal(queuedWithoutSession.queueIndex, -1)
assert.equal(queuedWithoutSession.hasPlaybackSession, false)
const restoredWithoutSession = restorePersistedPlaybackQueue(
  queuedWithoutSession.queue,
  queuedWithoutSession.queueIndex,
  queuedWithoutSession.hasPlaybackSession,
  queuedWithoutSession.currentTrackId,
  queuedWithoutSession.currentTrackPlaylistKey,
  normalize,
  canRestore,
)
assert.deepEqual(restoredWithoutSession.queue, [first, last])
assert.equal(restoredWithoutSession.queueIndex, -1)
assert.equal(restoredWithoutSession.currentTrack, null)
assert.equal(restoredWithoutSession.hasPlaybackSession, false)

console.log('player state tests passed')

// Same submitted Bili video id does not identify its individual P after restart.
const restoredParts = Array.from({length:229}, (_,i) => ({id:'bilibili:117807362670895',syncPayload:{cid:8000+i, page:i===198?20:1}}))
const r199 = restorePersistedPlaybackQueue(restoredParts,198,true,restoredParts[198].id,undefined,normalize,canRestore)
assert.equal(r199.queueIndex,198)
assert.equal(r199.currentTrack,restoredParts[198])
const shifted = restorePersistedPlaybackQueue([null,...restoredParts],199,true,restoredParts[198].id,undefined,normalize,canRestore)
assert.equal(shifted.currentTrack,restoredParts[198])

// Persisted index remapping preserves manualNext / shuffle indices across filtered entries.
const rawWithMissing = [null, { id: 'local:missing', audioUrl: '' }, first, current, last]
const indexMap = buildRawToRestoredIndexMap(rawWithMissing, normalize, canRestore)
assert.deepEqual(remapPersistedIndices([0, 1, 2, 3, 4, 4, 99], indexMap, 3, 1), [0, 2])
