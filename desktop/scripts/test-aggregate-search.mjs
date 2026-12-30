import assert from 'node:assert/strict'
import test from 'node:test'
import { classifyTrackPlayability } from '../src/modules/search/entitlement.ts'
import { rankAggregateResults } from '../src/modules/search/aggregateRanking.ts'
import {
  createInitialAvailability,
  isLikelyNetworkFailure,
  isSourceInCooldown,
  recordSearchFailure,
  recordSearchSuccess,
  resetSourceAvailability,
} from '../src/modules/search/sourceAvailability.ts'
import { recognizePlaylistLink } from '../src/modules/search/playlistLink.ts'

test('entitlement classification folds only confirmed restricted tracks', () => {
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 1 }, { qq: 'none', netease: 'unknown' }), 'restricted')
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 1 }, { qq: 'anonymous', netease: 'unknown' }), 'restricted')
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 1 }, { qq: 'vip', netease: 'unknown' }), 'playable')
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 1 }, { qq: 'svip', netease: 'unknown' }), 'playable')
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 1 }, { qq: 'unknown', netease: 'unknown' }), 'unknown')
  assert.equal(classifyTrackPlayability({ source: 'qq', fee: 2 }, { qq: 'svip', netease: 'vip' }), 'restricted')
  assert.equal(classifyTrackPlayability({ source: 'netease', fee: 1 }, { qq: 'unknown', netease: 'none' }), 'restricted')
  assert.equal(classifyTrackPlayability({ source: 'netease', fee: 1 }, { qq: 'unknown', netease: 'vip' }), 'playable')
  assert.equal(classifyTrackPlayability({ source: 'netease', fee: 1 }, { qq: 'unknown', netease: 'unknown' }), 'unknown')
  for (const netease of ['vip', 'none', 'unknown']) {
    assert.equal(classifyTrackPlayability({ source: 'netease', fee: 4 }, { qq: 'unknown', netease }), 'unknown')
  }
  assert.equal(classifyTrackPlayability({ source: 'netease', fee: 4 }, { qq: 'unknown', netease: 'anonymous' }), 'restricted')
  assert.equal(classifyTrackPlayability({ source: 'bilibili', fee: null }, { qq: 'none', netease: 'none' }), 'playable')
  assert.equal(classifyTrackPlayability({ source: 'youtube', fee: null }, { qq: 'none', netease: 'none' }), 'playable')
})

test('source availability backs off only on repeated network errors and resets cleanly', () => {
  assert.equal(isLikelyNetworkFailure(new Error('qq_expired')), false)
  assert.equal(isLikelyNetworkFailure(new Error('YouTube not logged in')), false)
  assert.equal(isLikelyNetworkFailure(new Error('HTTP 401 unauthorized')), false)
  assert.equal(isLikelyNetworkFailure(new Error('connection timed out')), true)
  assert.equal(isLikelyNetworkFailure(new Error('dns resolve failed')), true)

  let rec = createInitialAvailability()
  rec = recordSearchFailure(rec, new Error('YouTube not logged in'), 1000)
  assert.equal(rec.consecutiveNetworkFailures, 0)
  assert.equal(isSourceInCooldown(rec, 1000), false)

  rec = recordSearchFailure(rec, new Error('connection timed out'), 2000)
  assert.equal(rec.consecutiveNetworkFailures, 1)
  assert.equal(isSourceInCooldown(rec, 2000), false)

  rec = recordSearchFailure(rec, new Error('connection timed out'), 3000)
  assert.equal(rec.consecutiveNetworkFailures, 2)
  assert.equal(isSourceInCooldown(rec, 3000), true)
  assert.equal(isSourceInCooldown(rec, 63_000), false)

  rec = resetSourceAvailability(rec)
  assert.equal(rec.consecutiveNetworkFailures, 0)
  assert.equal(isSourceInCooldown(rec, 3000), false)

  rec = recordSearchSuccess(rec, 5000)
  assert.equal(rec.searchStatus, 'ok')
  assert.equal(rec.lastSuccessAt, 5000)
})

test('unified aggregate ranking interleaves platforms, keeps unknown items, and folds restricted', () => {
  const plan = {
    original: '富特文格勒 贝九 1951',
    isClassical: true,
    allVariants: ['富特文格勒 贝九 1951', 'Furtwangler Beethoven Symphony No. 9 1951'],
    byPlatform: { bilibili: [], netease: [], youtube: [], qq: [] },
    relevanceKeys: [],
    composerKeys: ['beethoven', '贝多芬'],
    workKeys: ['symphonyno9', '第九交响曲', '贝九'],
    performerKeys: ['furtwangler', '富特文格勒'],
  }
  const ranked = rankAggregateResults(
    [
      { id: 'bili:1', title: '富特文格勒历史录音精选', artist: 'UP', album: '', source: 'bilibili', duration_ms: 1000, cover_url: null, platformRank: 0 },
      { id: 'yt:1', title: 'Furtwangler Beethoven Symphony No. 9 Bayreuth 1951', artist: 'Archive', album: '', source: 'youtube', duration_ms: 1000, cover_url: null, platformRank: 2 },
      { id: 'qq:vip', title: 'Furtwangler Beethoven Symphony No. 9 1951', artist: 'EMI', album: '', source: 'qq', fee: 1, duration_ms: 1000, cover_url: null, platformRank: 0 },
      { id: 'ne:unrecognized', title: 'Mystery Live Tape', artist: 'Unknown', album: '', source: 'netease', fee: 0, duration_ms: 1000, cover_url: null, platformRank: 3 },
      { id: 'bili:p7', title: '贝九 1951', artist: '富特文格勒', album: '全集', source: 'bilibili', duration_ms: 1000, cover_url: null, platformRank: 1, localPart: { bvid: 'BV1xx411c7mD', cid: 7, page: 7, parentTitle: '富特文格勒贝多芬全集' } },
    ],
    plan,
    '富特文格勒 贝九 1951',
    { qq: 'none', netease: 'none' },
  )
  assert.equal(ranked.items.length, 4)
  assert.deepEqual(new Set([ranked.items[0].id, ranked.items[1].id]), new Set(['bili:p7', 'yt:1']))
  assert.equal(ranked.items[2].id, 'bili:1')
  assert.ok(ranked.items.some(x => x.id === 'ne:unrecognized'), 'must not drop unrecognized platform results')
  assert.equal(ranked.restricted.length, 1)
  assert.equal(ranked.restricted[0].id, 'qq:vip')
})

test('playlist link recognizer handles YouTube, NetEase, Bilibili, and QQ links', () => {
  assert.deepEqual(
    recognizePlaylistLink('https://www.youtube.com/playlist?list=PL12345_abc'),
    { kind: 'youtube-playlist', playlistId: 'PL12345_abc', browseId: 'VLPL12345_abc' },
  )
  assert.deepEqual(
    recognizePlaylistLink('https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=OLAK5uy_test123'),
    { kind: 'youtube-playlist', playlistId: 'OLAK5uy_test123', browseId: 'VLOLAK5uy_test123' },
  )
  assert.deepEqual(
    recognizePlaylistLink('分享歌单 https://music.163.com/#/playlist?id=987654321 很好听'),
    { kind: 'netease-playlist', id: '987654321' },
  )
  assert.deepEqual(
    recognizePlaylistLink('https://space.bilibili.com/12345/favlist?fid=67890'),
    { kind: 'bili-favorite', mediaId: '67890' },
  )
  assert.deepEqual(
    recognizePlaylistLink('https://y.qq.com/n/ryqq/playlist/555666777'),
    { kind: 'qq-playlist', id: '555666777' },
  )
  assert.equal(recognizePlaylistLink('not a url'), null)
})
