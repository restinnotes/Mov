import assert from 'node:assert/strict'
import {
  deriveDeterministicTrackCoverUrl,
  estimatePlayback,
  extractHandoffTrackCoverUrl,
  sanitizeHandoffCoverUrl,
} from '../src/modules/playback/handoff.ts'

const checkpoint = { positionMs: 10000, speed: 1.5, status: 'playing', updatedAt: 1000 }
assert.deepEqual(estimatePlayback(checkpoint, 0, 11000), { live: true, positionMs: 25000, resumeMs: 22000 })
assert.equal(estimatePlayback(checkpoint, 12000, 11000).positionMs, 12000)
assert.equal(estimatePlayback({ ...checkpoint, status: 'paused' }, 0, 3000).resumeMs, 10000)
assert.deepEqual(estimatePlayback(checkpoint, 0, 91000), { live: false, positionMs: 10000, resumeMs: 10000 })
assert.equal(estimatePlayback({ ...checkpoint, positionMs: 500 }, 0, 1000).resumeMs, 0)

assert.equal(sanitizeHandoffCoverUrl('  https://i0.hdslb.com/bfs/archive/a.jpg  '), 'https://i0.hdslb.com/bfs/archive/a.jpg')
assert.equal(sanitizeHandoffCoverUrl('http://p1.music.126.net/a.jpg'), 'http://p1.music.126.net/a.jpg')
assert.equal(sanitizeHandoffCoverUrl('file:///C:/a.jpg'), '')
assert.equal(sanitizeHandoffCoverUrl('data:image/png;base64,AAAA'), '')
assert.equal(sanitizeHandoffCoverUrl('https://a.test/' + 'x'.repeat(1024)), '')

assert.equal(
  extractHandoffTrackCoverUrl({
    coverUrl: 'https://base.test/a.jpg',
    syncPayload: { customCoverUrl: 'https://custom.test/b.jpg' },
  }),
  'https://custom.test/b.jpg',
)
assert.equal(
  extractHandoffTrackCoverUrl({
    coverUrl: 'https://base.test/a.jpg',
    syncPayload: { customCoverUrl: 'file:///local.jpg' },
  }),
  'https://base.test/a.jpg',
)

assert.equal(
  deriveDeterministicTrackCoverUrl({ id: 'youtube:dQw4w9WgXcQ' }),
  'https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg',
)
assert.equal(
  deriveDeterministicTrackCoverUrl({ id: 'x', syncPayload: { mediaUri: 'ytmusic://video/abc123?playlistId=p1' } }),
  'https://i.ytimg.com/vi/abc123/hqdefault.jpg',
)
assert.equal(deriveDeterministicTrackCoverUrl({ id: 'bilibili:BV123' }), '')
