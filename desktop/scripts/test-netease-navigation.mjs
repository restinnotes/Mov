import assert from 'node:assert/strict'
import {
  clearNeteaseTrackMetadataCache,
  extractKnownNeteaseAlbum,
  extractKnownNeteaseArtists,
  extractKnownNeteaseFee,
  extractNeteaseSongId,
  isNeteaseTrack,
  parseNeteasePrivilegeFeeMap,
  parseNeteaseSongDetailMetadata,
  parseNeteaseSongFee,
  resolveNeteaseAccessTag,
  resolveNeteaseTrackMetadataWithFetcher as resolveNeteaseTrackMetadata,
} from '../src/modules/netease/metadata.ts'
import {
  extractYouTubeVideoId,
  resolveYouTubePlaylistUrl,
  resolveYouTubeWatchUrl,
} from '../src/utils/trackSource.ts'

// 1. Source detection and ID extraction
const baseNetease = {
  id: 'netease:33894312',
  title: 'Nocturne Op. 9 No. 2',
  artist: 'Arthur Rubinstein',
  album: 'Chopin: Nocturnes',
  durationMs: 270000,
  coverUrl: 'https://p1.music.126.net/demo.jpg',
  audioUrl: '',
  source: 'netease',
}

assert.equal(isNeteaseTrack(baseNetease), true)
assert.equal(extractNeteaseSongId(baseNetease), 33894312)

const biliTrack = {
  id: 'bilibili:BV1xx411c7mD',
  title: 'Demo Bili',
  artist: 'Uploader',
  album: 'Bilibili|123|BV1xx411c7mD|Demo Bili',
  durationMs: 120000,
  coverUrl: 'https://i0.hdslb.com/demo.jpg',
  audioUrl: '',
  source: 'bilibili',
  syncPayload: { channelId: 'bilibili', matchedSongId: '9999' },
}
assert.equal(isNeteaseTrack(biliTrack), false)
assert.equal(extractNeteaseSongId(biliTrack), null)

// 2. Known metadata from syncPayload
const enrichedTrack = {
  ...baseNetease,
  syncPayload: {
    channelId: 'netease',
    audioId: '33894312',
    albumId: 987654,
    neteaseArtists: [
      { id: 101, name: 'Arthur Rubinstein' },
      { id: 102, name: 'Frédéric Chopin' },
      { id: 101, name: 'Arthur Rubinstein' }, // duplicate
    ],
  },
}
const knownAlbum = extractKnownNeteaseAlbum(enrichedTrack)
assert.deepEqual(knownAlbum, {
  id: 987654,
  name: 'Chopin: Nocturnes',
  coverUrl: 'https://p1.music.126.net/demo.jpg',
})
assert.deepEqual(extractKnownNeteaseArtists(enrichedTrack), [
  { id: 101, name: 'Arthur Rubinstein' },
  { id: 102, name: 'Frédéric Chopin' },
])

// 3. Parsing song detail response
const parsed = parseNeteaseSongDetailMetadata({
  code: 200,
  songs: [
    {
      id: 33894312,
      al: { id: 555666, name: 'Rubinstein Plays Chopin', picUrl: 'http://p2.music.126.net/a.jpg' },
      ar: [
        { id: 101, name: 'Arthur Rubinstein' },
        { id: 0, name: 'Invalid' },
        { id: 202, name: 'London Symphony Orchestra' },
      ],
    },
  ],
})
assert.deepEqual(parsed.album, {
  id: 555666,
  name: 'Rubinstein Plays Chopin',
  coverUrl: 'https://p2.music.126.net/a.jpg',
})
assert.deepEqual(parsed.artists, [
  { id: 101, name: 'Arthur Rubinstein' },
  { id: 202, name: 'London Symphony Orchestra' },
])

// 4. Caching & single-flight fetch
clearNeteaseTrackMetadataCache()
let fetchCount = 0
const fetcher = async (songId) => {
  fetchCount += 1
  return {
    code: 200,
    songs: [
      {
        id: songId,
        al: { id: 777, name: 'Resolved Album', picUrl: 'https://p2.music.126.net/x.jpg' },
        ar: [{ id: 888, name: 'Resolved Artist' }],
      },
    ],
  }
}
const [first, second] = await Promise.all([
  resolveNeteaseTrackMetadata(baseNetease, fetcher),
  resolveNeteaseTrackMetadata(baseNetease, fetcher),
])
assert.equal(fetchCount, 1)
assert.equal(first.album?.id, 777)
assert.equal(second.artists[0]?.id, 888)

const third = await resolveNeteaseTrackMetadata(baseNetease, fetcher)
assert.equal(fetchCount, 1)
assert.equal(third.album?.name, 'Resolved Album')

// Enriched track with both albumId and artists skips network completely
let skippedCalls = 0
const resolvedKnown = await resolveNeteaseTrackMetadata(enrichedTrack, async () => {
  skippedCalls += 1
  return {}
})
assert.equal(skippedCalls, 0)
assert.equal(resolvedKnown.album?.id, 987654)
assert.equal(resolvedKnown.artists.length, 2)

// 5. NetEase VIP / Paid Album fee parsing & badges
const privilegeMap = parseNeteasePrivilegeFeeMap({
  privileges: [
    { id: 1001, fee: 1 },
    { id: 1002, fee: 4 },
    { id: 1003, fee: 8 },
  ],
})
assert.equal(parseNeteaseSongFee({ id: 1001, fee: 0 }, privilegeMap.get(1001)), 1)
assert.equal(parseNeteaseSongFee({ id: 1002, fee: 4 }), 4)
assert.equal(parseNeteaseSongFee({ id: 1003, fee: 8 }), 8)
assert.equal(resolveNeteaseAccessTag(1)?.kind, 'vip')
assert.equal(resolveNeteaseAccessTag(1)?.badge, 'VIP')
assert.equal(resolveNeteaseAccessTag(4)?.kind, 'paid')
assert.ok(['付费', 'Paid'].includes(resolveNeteaseAccessTag(4)?.badge ?? ''))
assert.equal(resolveNeteaseAccessTag(0), null)
assert.equal(resolveNeteaseAccessTag(8), null)

const vipTrack = {
  ...baseNetease,
  syncPayload: { channelId: 'netease', neteaseFee: 1 },
}
assert.equal(extractKnownNeteaseFee(vipTrack), 1)
assert.equal(resolveNeteaseAccessTag(vipTrack)?.kind, 'vip')

const parsedVipDetail = parseNeteaseSongDetailMetadata({
  code: 200,
  songs: [{ id: 33894312, fee: 1, al: { id: 1, name: 'A' }, ar: [{ id: 2, name: 'B' }] }],
  privileges: [{ id: 33894312, fee: 1 }],
})
assert.equal(parsedVipDetail.fee, 1)

// 6. YouTube external jump URL resolution
assert.equal(extractYouTubeVideoId({ id: 'youtube:dQw4w9WgXcQ', source: 'youtube' }), 'dQw4w9WgXcQ')
assert.equal(
  extractYouTubeVideoId({
    id: 'local-sync-1',
    source: 'youtube',
    syncPayload: { mediaUri: 'ytmusic://video/abcDEF12345?playlistId=PL999' },
  }),
  'abcDEF12345',
)
assert.equal(
  extractYouTubeVideoId({
    id: 'custom',
    syncPayload: { channelId: 'youtubeMusic', audioId: 'xyz98765432' },
  }),
  'xyz98765432',
)
assert.equal(
  resolveYouTubeWatchUrl({ id: 'youtube:dQw4w9WgXcQ', source: 'youtube' }),
  'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
)
assert.equal(
  resolveYouTubeWatchUrl({ id: 'youtube:dQw4w9WgXcQ', source: 'youtube' }, 75.8),
  'https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=75s',
)
assert.equal(
  resolveYouTubePlaylistUrl('VLPL123456'),
  'https://www.youtube.com/playlist?list=PL123456',
)

console.log('test-netease-navigation passed')
