import assert from 'node:assert/strict'
import fs from 'node:fs'
import { gunzipSync } from 'node:zlib'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  buildSmartPlaylistTopics,
  compileClassicalCatalog,
  inferNaturalPartOrder,
  mergeListeningSources,
  normalizeCatalogKey,
  statToTrackInfo,
} from '../src/modules/classical/smartPlaylists.ts'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const catalogPath = path.resolve(__dirname, '../public/classical/bootstrap.json')
const rawCatalog = JSON.parse(fs.readFileSync(catalogPath, 'utf8'))
const compiled = compileClassicalCatalog(rawCatalog)

// 1. Traditional Chinese & diacritics normalization
assert.equal(normalizeCatalogKey('貝多芬 · 鋼琴奏鳴曲'), '贝多芬钢琴奏鸣曲')
assert.equal(normalizeCatalogKey('Frédéric Chopin'), 'fredericchopin')

// 2. Android-synced Bilibili TrackStat with empty CID ("Bilibili||BV...")
const biliNoCid = statToTrackInfo({
  identityKey: '-1043680074802753988|bilibili|',
  id: '112912660169319',
  name: '【贝九200版】克伦佩勒指挥爱乐乐团（1957.11.15现场）',
  artist: 'LorinMaazel',
  album: 'Bilibili||BV1b2YKerEbq',
  albumId: '0',
  coverUrl: 'https://i1.hdslb.com/bfs/archive/test.jpg',
  mediaUri: null,
  durationMs: 4255000,
  totalListenMs: 612559,
  playCount: 2,
  lastPlayedAt: 1791572291633,
  firstPlayedAt: 1791565272131,
})
assert.ok(biliNoCid)
assert.equal(biliNoCid.id, 'bilibili:BV1b2YKerEbq')
assert.equal(biliNoCid.source, 'bilibili')
assert.equal(biliNoCid.syncPayload?.bvid, 'BV1b2YKerEbq')

// 3. Android-synced Bilibili TrackStat with CID and submissionTitle
const biliWithCid = statToTrackInfo({
  identityKey: '-1135993583547940547|bilibili|',
  id: '290047496',
  name: '07 Beethoven Piano Sonata 23 - 2nd Mvt. - Andante Con Moto',
  artist: '逗比的狮子老师',
  album: 'Bilibili|324065012|BV1Xf4y1W7ax|【Pristine历史录音】阿图尔·施纳贝尔：贝多芬钢琴奏鸣曲全集【Artur Schnabel/1932-1935】',
  albumId: '0',
  coverUrl: 'https://i2.hdslb.com/bfs/archive/test2.png',
  mediaUri: null,
  durationMs: 368000,
  totalListenMs: 360155,
  playCount: 1,
  lastPlayedAt: 1797625080073,
  firstPlayedAt: 1797624719146,
})
assert.ok(biliWithCid)
assert.equal(biliWithCid.id, 'bilibili:BV1Xf4y1W7ax')
assert.equal(biliWithCid.syncPayload?.subAudioId, '324065012')

// 4. Merging stats + history deduplicates the same Bilibili part cleanly
const merged = mergeListeningSources(
  [
    {
      identityKey: '-1135993583547940547|bilibili|',
      id: '290047496',
      name: '07 Beethoven Piano Sonata 23 - 2nd Mvt. - Andante Con Moto',
      artist: '逗比的狮子老师',
      album: 'Bilibili|324065012|BV1Xf4y1W7ax|【Pristine历史录音】阿图尔·施纳贝尔：贝多芬钢琴奏鸣曲全集【Artur Schnabel/1932-1935】',
      albumId: '0',
      coverUrl: 'https://i2.hdslb.com/bfs/archive/test2.png',
      mediaUri: null,
      durationMs: 368000,
      totalListenMs: 360155,
      playCount: 3,
      lastPlayedAt: 1797625080073,
      firstPlayedAt: 1797624719146,
    },
  ],
  [
    {
      track: biliWithCid,
      playedAt: 1797625090000,
    },
  ],
)
assert.equal(merged.length, 1)
assert.equal(merged[0].playCount, 3)

// 5. Classical recognition extracts composer + performer cleanly without using UP name
const topics = buildSmartPlaylistTopics(merged, compiled, 'listenTime')
const composerNames = topics.filter(t => t.dimension === 'composer').map(t => t.name)
const performerNames = topics.filter(t => t.dimension === 'performer').map(t => t.name)
assert.ok(composerNames.includes('Ludwig van Beethoven'), `expected Beethoven in ${composerNames}`)
assert.ok(performerNames.includes('Artur Schnabel'), `expected Artur Schnabel in ${performerNames}`)

// 6. Natural part/movement ordering
assert.equal(inferNaturalPartOrder('07 Beethoven Piano Sonata 23 - 2nd Mvt.'), 2)
assert.equal(inferNaturalPartOrder('II. Adagio'), 2)
assert.equal(inferNaturalPartOrder('P3 - Scherzo'), 3)

// Fetch transparently decodes Vite's Content-Encoding, whereas Tauri can serve
// the original compressed asset. Exercise both paths with separate module caches.
const compressed = fs.readFileSync(path.resolve(__dirname, '../public/classical/catalog-full.json.gz'))
const originalFetch = globalThis.fetch
try {
  for (const decoded of [false, true]) {
    const { loadClassicalFullCatalog } = await import(
      '../src/modules/classical/smartPlaylists.ts?decoded=' + decoded
    )
    globalThis.fetch = async () => new Response(decoded ? gunzipSync(compressed) : compressed)
    assert.equal((await loadClassicalFullCatalog())?.isFull, true)
  }
} finally {
  globalThis.fetch = originalFetch
}

console.log('test-smart-playlists: OK')
