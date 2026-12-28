import assert from 'node:assert/strict'
import { estimatePlayback } from '../src/modules/playback/handoff.ts'

const checkpoint = { positionMs: 10000, speed: 1.5, status: 'playing', updatedAt: 1000 }
assert.deepEqual(estimatePlayback(checkpoint, 0, 11000), { live: true, positionMs: 25000, resumeMs: 22000 })
assert.equal(estimatePlayback(checkpoint, 12000, 11000).positionMs, 12000)
assert.equal(estimatePlayback({ ...checkpoint, status: 'paused' }, 0, 3000).resumeMs, 10000)
assert.deepEqual(estimatePlayback(checkpoint, 0, 91000), { live: false, positionMs: 10000, resumeMs: 10000 })
assert.equal(estimatePlayback({ ...checkpoint, positionMs: 500 }, 0, 1000).resumeMs, 0)
