import assert from 'node:assert/strict'

const partsModule = await import('../src/modules/playback/biliParts.ts')
const {
  groupConsecutiveBiliRuns,
  buildBiliPartTracks,
  extractTrackBvid,
  extractTrackCid,
  extractVideoTitle,
} = partsModule

const queueModule = await import('../src/modules/playback/playbackQueue.ts')
const { resolvePlaybackQueueStartIndex } = queueModule

// 1. extractTrackBvid & extractTrackCid
assert.equal(
  extractTrackBvid({
    id: 'bilibili:BV1Q4y1x7x9z',
    album: 'Bilibili|12345|BV1Q4y1x7x9z|测试视频',
    syncPayload: { bvid: 'BV1Q4y1x7x9z', subAudioId: '12345' },
    title: '测试',
    artist: 'UP',
    durationMs: 1000,
    coverUrl: '',
    audioUrl: '',
  }),
  'BV1Q4y1x7x9z',
)
assert.equal(
  extractTrackCid({
    id: 'bilibili:BV1Q4y1x7x9z',
    album: 'Bilibili|12345|BV1Q4y1x7x9z|测试视频',
    syncPayload: { bvid: 'BV1Q4y1x7x9z', subAudioId: '12345' },
    title: '测试',
    artist: 'UP',
    durationMs: 1000,
    coverUrl: '',
    audioUrl: '',
  }),
  12345,
)

// 2. buildBiliPartTracks
const baseTrack = {
  id: 'bilibili:BV1Q4y1x7x9z',
  title: '卡拉扬贝九',
  artist: '卡拉扬',
  album: 'Bilibili|101|BV1Q4y1x7x9z|卡拉扬贝九全集',
  durationMs: 1400000,
  coverUrl: 'https://cover.jpg',
  audioUrl: '',
  source: 'bilibili',
  syncPayload: { bvid: 'BV1Q4y1x7x9z', avid: 123456 },
}
const pages = [
  { page: 1, cid: 101, part: '第一乐章', duration: 800 },
  { page: 2, cid: 102, part: '第二乐章', duration: 900 },
  { page: 3, cid: 103, part: '第三乐章', duration: 1100 },
]
const built = buildBiliPartTracks('BV1Q4y1x7x9z', baseTrack, pages)
assert.equal(built.length, 3)
assert.equal(built[0].title, '第一乐章')
assert.equal(built[0].durationMs, 800000)
assert.equal(built[0].album, 'Bilibili|101|BV1Q4y1x7x9z|卡拉扬贝九全集')
assert.equal(built[1].title, '第二乐章')
assert.equal(built[1].syncPayload?.subAudioId, '102')

// 3. groupConsecutiveBiliRuns
const mixedQueue = [
  { id: 'local:1', title: '巴赫', artist: 'Gould', album: 'Goldberg', durationMs: 1000, coverUrl: '', audioUrl: '' },
  built[0],
  built[1],
  built[2],
  { id: 'local:2', title: '肖邦', artist: 'Rubinstein', album: 'Nocturnes', durationMs: 2000, coverUrl: '', audioUrl: '' },
]
const rows = groupConsecutiveBiliRuns(mixedQueue)
assert.equal(rows.length, 6) // 1 plain + 1 group header + 3 grouped songs + 1 plain
assert.equal(rows[0].type, 'song')
assert.equal(rows[0].queueIndex, 0)
assert.equal(rows[1].type, 'group')
if (rows[1].type === 'group') {
  assert.equal(rows[1].bvid, 'BV1Q4y1x7x9z')
  assert.equal(rows[1].count, 3)
  assert.equal(rows[1].title, '卡拉扬贝九全集')
}
assert.equal(rows[2].type, 'song')
assert.equal(rows[2].queueIndex, 1)
assert.ok(rows[2].groupKey)
assert.equal(rows[5].type, 'song')
assert.equal(rows[5].queueIndex, 4)
assert.equal(rows[5].groupKey, null)

console.log('bili parts: ok')

// 4. resolvePlaybackQueueStartIndex：同 id 多分 P 靠 cid 精确定位
const dupQueue = [
  { id: 'local:1', title: 'a' },
  { id: 'bilibili:BV1X', title: 'P1', syncPayload: { subAudioId: '101' } },
  { id: 'bilibili:BV1X', title: 'P2', syncPayload: { subAudioId: '102' } },
  { id: 'bilibili:BV1X', title: 'P3', syncPayload: { subAudioId: '103' } },
]
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'bilibili:BV1X', undefined, 102), 2)
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'bilibili:BV1X', undefined, 103), 3)
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'bilibili:BV1X', undefined, null), 1)
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'bilibili:BV1X', undefined, 999), 1)
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'local:1'), 0)
assert.equal(resolvePlaybackQueueStartIndex(dupQueue, 'missing'), 0)
assert.equal(resolvePlaybackQueueStartIndex([], 'bilibili:BV1X'), -1)
// album 形式 cid 同样可定位
const albumQueue = [
  { id: 'bilibili:BV1Y', album: 'Bilibili|201|BV1Y|t', title: 'P1' },
  { id: 'bilibili:BV1Y', album: 'Bilibili|202|BV1Y|t', title: 'P2' },
]
assert.equal(resolvePlaybackQueueStartIndex(albumQueue, 'bilibili:BV1Y', undefined, 202), 1)
// playlistKey 仍优先
const keyedQueue = [
  { id: 'bilibili:BV1Z', playlistKey: 'k1', syncPayload: { subAudioId: '301' } },
  { id: 'bilibili:BV1Z', playlistKey: 'k2', syncPayload: { subAudioId: '302' } },
]
assert.equal(resolvePlaybackQueueStartIndex(keyedQueue, 'bilibili:BV1Z', 'k2', 301), 1)

console.log('queue index cid: ok')

const aidOnly = { ...baseTrack, id:'bilibili:123456', album:'', syncPayload:{aid:123456,cid:471,page:20} }
const nextPart = { ...aidOnly, syncPayload:{aid:123456,cid:472,page:21} }
assert.notEqual(partsModule.trackPlaybackIdentityKey(aidOnly),partsModule.trackPlaybackIdentityKey(nextPart))
assert.equal(partsModule.extractTrackCid(aidOnly),471)
assert.equal(built[1].syncPayload.page,2)
assert.equal(partsModule.extractVideoTitle({...built[1],album:'Bilibili|102'}),'卡拉扬贝九全集')

// Exercise queue expansion and persistence together. IDs alone cannot distinguish movements.
{
  const { buildPersistedPlaybackQueue, restorePersistedPlaybackQueue } = await import('../src/modules/playback/playerState.ts')
  const { downloadKey, platformTrackId } = await import('../src/modules/download/identity.ts')
  const { extractBiliSourceIdentity } = await import('../src/modules/sourceInspector/identity.ts')
  const { expandBiliQueue, buildBiliPartTracks, extractTrackCid } = partsModule
  const bv = 'BV1Q4y1x7x9z'
  const pages = [1, 2, 3].map(page => ({ page, cid: 100 + page, part: 'P' + page, duration: 200 }))
  const root = { id: 'bilibili:' + bv, title: 'Concert', artist: 'A', album: 'Bilibili||' + bv }
  const [a, b, c] = buildBiliPartTracks(bv, root, pages)
  assert.equal(extractBiliSourceIdentity({ id: '-123', album: root.album }).bvid, bv)
  assert.equal(extractTrackCid({ album: 'Bilibili|0|' + bv }), null)
  assert.notEqual(downloadKey(a), downloadKey(b))
  assert.equal(platformTrackId(downloadKey(a)), a.id)
  assert.notEqual(downloadKey(root), downloadKey(b))
  for (const queue of [[a,c], [c], [root,c], [root,a,c]]) {
    const merged = expandBiliQueue(queue, queue.length - 1, bv, pages)
    assert.equal(merged.current, 2)
    assert.equal(merged.remap.get(queue.length-1), 2)
    const saved = buildPersistedPlaybackQueue(merged.tracks, merged.current, c, false)
    const restored = restorePersistedPlaybackQueue(saved.queue, 1, true, saved.currentTrackId, undefined, t => t, () => true, saved.currentTrackCid)
    assert.equal(extractTrackCid(restored.currentTrack), 103)
  }
  assert.deepEqual(expandBiliQueue([a,c],1,bv,pages).tracks.map(extractTrackCid), [101,102,103])
  assert.equal(expandBiliQueue([root],0,bv,pages).tracks.length,3)
  assert.equal(expandBiliQueue([c],0,bv,pages.slice(0,2)),undefined)
}
