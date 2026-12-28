import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { createPinia, setActivePinia } from 'pinia'

registerHooks({
  resolve(specifier, context, next) {
    if (specifier === './settings' && context.parentURL?.endsWith('/stores/classicalCatalog.ts')) {
      return { shortCircuit: true, url: 'data:text/javascript,export const useSettingsStore=()=>({})' }
    }
    if (specifier.startsWith('@/')) {
      const path = specifier.slice(2).replace(/\.ts$/, '')
      return next(new URL('../src/' + path + '.ts', import.meta.url).href, context)
    }
    return next(specifier, context)
  },
})

const { useClassicalCatalogStore } = await import('../src/stores/classicalCatalog.ts')
const { useHistoryStore } = await import('../src/stores/history.ts')
const { buildBiliPartTracks, trackPlaybackIdentityKey } = await import('../src/modules/playback/biliParts.ts')

test('full dictionary loads on demand and typing reuses recognition beyond 512 rows', async t => {
  setActivePinia(createPinia())
  const paths = []
  t.mock.method(globalThis, 'fetch', async path => {
    paths.push(path)
    return new Response(readFileSync(new URL('../public' + path, import.meta.url)))
  })
  const store = useClassicalCatalogStore()
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(paths, ['/classical/bootstrap.json'])
  assert.equal(store.compiled?.isFull, false)
  store.buildExploreSearchPlan('梅特纳')
  await Promise.all([store.ensureLoaded(), store.ensureLoaded()])
  assert.equal(store.compiled?.isFull, true)
  assert.equal(paths.length, 2)
  assert.ok(store.buildExploreSearchPlan('BWV 582').allVariants.some(s => s.includes('Passacaglia')))
  assert.ok(store.buildExploreSearchPlan('梅特纳').allVariants.some(s => s.includes('Medtner')))
  const recognize = t.mock.method(store.compiled.engine, 'recognize')
  const titles = ['舒曼 交响练习曲', 'Schumann Op. 13', 'Beethoven Symphony No. 5',
    'Mahler Symphony No. 9', 'Chopin Ballade', 'Bach BWV 582', 'Debussy Clair de lune',
    'Rachmaninoff Op. 30', 'Mozart Requiem', 'Brahms Symphony No. 1']
  const tracks = Array.from({ length: 1000 }, (_, i) => ({
    id: 'netease:' + i, source: 'netease', artist: 'Artist', album: '',
    title: titles[i % 10] + ' Vol. ' + i, coverUrl: '', audioUrl: '', durationMs: 120000,
  }))
  const filter = q => tracks.filter(track => store.matchesQuery(q, track)).length
  const start = performance.now()
  assert.ok(filter('舒') > 0)
  assert.equal(recognize.mock.callCount(), tracks.length)
  const warm = performance.now()
  const counts = ['舒曼', '舒曼 o', '舒曼 op13', 'beeth', 'mahler 9', 'zzzzzz'].map(filter)
  t.diagnostic('1000 rows, cold ' + Math.round(warm - start) + ' ms, six warm filters ' +
    Math.round(performance.now() - warm) + ' ms, matches ' + counts.join(', '))
  assert.equal(counts.at(-1), 0)
  assert.ok(counts.slice(0, -1).every(n => n > 0))
  assert.equal(recognize.mock.callCount(), tracks.length)
  const track = tracks[0]
  track.title = 'UniqueMutatedTitle'
  assert.equal(store.matchesQuery('UniqueMutatedTitle', track), true)
  assert.equal(store.matchesQuery('ExtraSearchTerm', track, ['ExtraSearchTerm']), true)
  assert.equal(store.matchesQuery('ExtraSearchTerm', track), false)
})

test('deleting a grouped video persists all part markers across sync and replay', async () => {
  setActivePinia(createPinia())
  const history = useHistoryStore()
  const bv = 'BV1Q4y1x7x9z'
  const parts = buildBiliPartTracks(bv, { title: 'Video', artist: 'A', album: '' },
    [101, 102, 103].map((cid, i) => ({ cid, page: i + 1, part: 'Part ' + i, duration: 60 })))
  for (const part of parts) history.record(part, 3000)
  history.remove(parts[0].id)
  assert.equal(history.entries.length, 0)
  assert.equal(history.getSyncSnapshot().deletions.length, 3)
  const deletions = parts.map(track => ({
    songId: createHash('sha256').update('bilibili|' + bv + '|' + track.syncPayload.subAudioId)
      .digest().readBigInt64BE(0).toString(),
    album: track.album, deletedAt: Date.now(),
  }))
  await history.applySyncPayload({ entries: [], deletions })
  assert.equal(history.deletions.length, 3)
  history.record(parts[1])
  assert.equal(history.deletions.length, 2)
  history.clear()
  assert.equal(history.deletions.length, 3)
  history.record(parts[0])
  history.remove(parts[0].id, trackPlaybackIdentityKey(parts[0]))
  assert.equal(history.deletions.length, 3)
  const imported = { ...parts[0], syncPayload: { ...parts[0].syncPayload, id: '-9123456789876543210' } }
  history.record(imported)
  await history.applySyncPayload({ entries: [], deletions: [{ ...deletions[0], songId: imported.syncPayload.id }] })
  assert.equal(history.deletions[0].track.syncPayload.id, imported.syncPayload.id)
})
