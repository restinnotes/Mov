import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  buildOpenStatsDays,
  recognitionToCanonicalIds,
  resolveOpenStatsSourceFromItem,
  summarizeOpenStatsDays,
} from '../src/modules/classical/openStats.ts'

function baseItem(overrides = {}) {
  return {
    identityKey: 'k1',
    id: 'bilibili:BV123:456',
    name: 'Private raw title',
    artist: 'Private uploader',
    album: 'Bilibili|456|BV123|Parent',
    albumId: '',
    coverUrl: null,
    mediaUri: null,
    durationMs: 300_000,
    totalListenMs: 120_000,
    playCount: 1,
    lastPlayedAt: 0,
    firstPlayedAt: 0,
    ...overrides,
  }
}

test('extracts only canonical IDs from PERFORMANCE recognitions', () => {
  const res = recognitionToCanonicalIds({
    kind: 'PERFORMANCE',
    composer: { id: 'wd:Q255', name: '贝多芬' },
    programComposers: [],
    works: [
      { id: 'oo:work-03f56b84116d7c127fb63640bf8c0376~2', name: '第九交响曲', composerId: 'wd:Q255' },
      { id: 'title:should-drop', name: 'Raw', composerId: 'wd:Q255' },
    ],
    performers: [
      { id: 'local:abbado', name: '阿巴多', roles: new Set(['conductor']) },
      { id: '贝多芬', name: 'bad', roles: new Set() },
    ],
    performanceCluster: { id: 'ref:mb:08277ab8-b69c-4ba6-b021-461b14be059f' },
  })
  assert.deepEqual(res, {
    composerId: 'wd:Q255',
    workIds: ['oo:work-03f56b84116d7c127fb63640bf8c0376~2'],
    clusterId: 'ref:mb:08277ab8-b69c-4ba6-b021-461b14be059f',
    performerIds: ['local:abbado'],
  })

  // Non-performance and multi-composer recitals never invent a single composer
  assert.deepEqual(
    recognitionToCanonicalIds({
      kind: 'LECTURE',
      composer: { id: 'wd:Q255', name: '贝多芬' },
      programComposers: [],
      works: [],
      performers: [],
      performanceCluster: null,
    }),
    {},
  )
  assert.equal(
    recognitionToCanonicalIds({
      kind: 'PERFORMANCE',
      composer: null,
      programComposers: [
        { id: 'wd:Q255', name: 'A' },
        { id: 'local:bach', name: 'B' },
      ],
      works: [],
      performers: [],
      performanceCluster: null,
    }).composerId,
    undefined,
  )
})

test('builds merged daily payloads without private metadata and caps totals', () => {
  const days = buildOpenStatsDays(
    [
      {
        day: '2026-12-27',
        items: [
          baseItem({ identityKey: 'a', totalListenMs: 120_000, playCount: 1 }),
          baseItem({ identityKey: 'b', totalListenMs: 60_000, playCount: 1 }),
          baseItem({ identityKey: 'short', totalListenMs: 500, playCount: 0 }),
          baseItem({ identityKey: 'netease', id: 'netease:1', album: '', totalListenMs: 90_000, playCount: 1 }),
        ],
      },
      {
        day: '2024-12-31',
        items: [baseItem()],
      },
    ],
    item =>
      item.identityKey === 'a' || item.identityKey === 'b'
        ? {
            kind: 'PERFORMANCE',
            composer: { id: 'local:bach', name: '巴赫' },
            programComposers: [],
            works: [{ id: 'local:bach-bwv988', name: '哥德堡变奏曲', composerId: 'local:bach' }],
            performers: [{ id: 'local:gould', name: '古尔德', roles: new Set(['piano']) }],
            performanceCluster: { id: 'take:' + 'a'.repeat(64) },
          }
        : null,
    { maxDay: '2026-12-28' },
  )

  assert.equal(days.length, 1)
  assert.equal(days[0].day, '2026-12-27')
  assert.equal(days[0].entries.length, 2)
  assert.deepEqual(days[0].entries[0], {
    source: 'bilibili',
    composerId: 'local:bach',
    workIds: ['local:bach-bwv988'],
    clusterId: 'take:' + 'a'.repeat(64),
    performerIds: ['local:gould'],
    listenMs: 180_000,
    plays: 2,
  })
  assert.deepEqual(days[0].entries[1], {
    source: 'netease',
    listenMs: 90_000,
    plays: 1,
  })

  const serialized = JSON.stringify(days)
  assert.equal(serialized.includes('Private raw title'), false)
  assert.equal(serialized.includes('Private uploader'), false)
  assert.equal(serialized.includes('BV123'), false)

  const summary = summarizeOpenStatsDays(days)
  assert.equal(summary.dayCount, 1)
  assert.equal(summary.entryCount, 2)
  assert.equal(summary.recognizedEntryCount, 1)
  assert.equal(summary.totalListenMs, 270_000)
  assert.equal(summary.totalPlays, 3)
  assert.equal(summary.sources.bilibili, 180_000)
  assert.equal(summary.sources.netease, 90_000)
})

test('source resolver maps platform prefixes and uris', () => {
  assert.equal(resolveOpenStatsSourceFromItem({ id: 'qq:1', album: '', mediaUri: null }), 'qq')
  assert.equal(resolveOpenStatsSourceFromItem({ id: '123', album: 'Bilibili|1|BV1', mediaUri: null }), 'bilibili')
  assert.equal(resolveOpenStatsSourceFromItem({ id: '123', album: '', mediaUri: 'ytmusic://video/abc' }), 'youtube')
  assert.equal(resolveOpenStatsSourceFromItem({ id: '123', album: '', mediaUri: 'content://media/1' }), 'local')
  assert.equal(resolveOpenStatsSourceFromItem({ id: '123', album: '', mediaUri: null }), 'other')
})
