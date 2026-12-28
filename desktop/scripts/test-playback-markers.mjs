import assert from 'node:assert/strict'

const source = await import('../src/modules/markers/domain.ts')
const {
  parseTimestampMarkers,
  bilibiliPlaybackMarkerTrackKey,
  canonicalBilibiliBvid,
  bilibiliViewPointMarkerId,
  bilibiliCommentMarkerId,
  sortAndDeduplicateMarkers,
} = source

assert.deepEqual(parseTimestampMarkers('0:42\n14：32 Adagio\n?t=1h2m35s\n12:60 bad', 4_000_000), [
  { positionMs: 42_000, label: null },
  { positionMs: 872_000, label: 'Adagio' },
  { positionMs: 3_755_000, label: null },
])
assert.equal(canonicalBilibiliBvid(' bv1Q4y1x7x9z '), 'BV1Q4y1x7x9z')
assert.equal(canonicalBilibiliBvid('BV1Q4y1x7x9'), null)
assert.equal(bilibiliPlaybackMarkerTrackKey(' bv1Q4y1x7x9z ', 123), 'bili:BV1Q4y1x7x9z:123')
assert.throws(() => bilibiliPlaybackMarkerTrackKey('BV1Q4y1x7x9z', 0))
assert.equal(bilibiliViewPointMarkerId('bili:BV1Q4y1x7x9z:123', 42000), 'bili-view-point:bili:BV1Q4y1x7x9z:123:42000')
assert.equal(bilibiliCommentMarkerId('bili:BV1Q4y1x7x9z:123', ' 987 ', 42000), 'bili-comment:bili:BV1Q4y1x7x9z:123:987:42000')

assert.deepEqual(parseTimestampMarkers('00:00\n59:59\n1:00:00\n23:59:59', 24 * 60 * 60 * 1000).map(item => item.positionMs), [0, 3599000, 3600000, 86399000])
assert.deepEqual(parseTimestampMarkers('0:60\n00:99\n1:60:00\n1:00:60\n12:30pm\n2026:09\nOp. 27:2\nBeethoven 9:4', 4_000_000), [])
assert.deepEqual(parseTimestampMarkers('01:00', 60_000), [])

assert.equal(sortAndDeduplicateMarkers([
  { id: 'a', trackKey: 'bili:BV:1', positionMs: 1, label: null, source: 'USER', sourceRef: null, createdAt: 1, updatedAt: 1 },
  { id: 'b', trackKey: 'bili:BV:1', positionMs: 1, label: 'Intro', source: 'USER', sourceRef: null, createdAt: 1, updatedAt: 2 },
], 2).length, 1)
assert.equal(sortAndDeduplicateMarkers([
  { id: 'chapter-a', trackKey: 'bili:BV1Q4y1x7x9z:123', positionMs: 42000, label: 'Intro', source: 'BILIBILI_VIEW_POINT', sourceRef: '0s-30s', createdAt: 1, updatedAt: 1 },
  { id: 'chapter-b', trackKey: 'bili:BV1Q4y1x7x9z:123', positionMs: 42000, label: 'Intro revised', source: 'BILIBILI_VIEW_POINT', sourceRef: '0s-40s', createdAt: 1, updatedAt: 2 },
], 60_000).length, 1)
console.log('playback markers: ok')
