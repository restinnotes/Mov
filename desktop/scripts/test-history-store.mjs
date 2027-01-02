import { test } from 'node:test'
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { createPinia, setActivePinia } from 'pinia'

async function loadHistoryStore() {
  const storage = new Map()
  globalThis.window = new EventTarget()
  globalThis.localStorage = {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => { storage.set(key, String(value)) },
    removeItem: key => { storage.delete(key) },
  }
  const stubs = {
    '@tauri-apps/api/core': 'export const invoke = async () => []',
  }
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      if (specifier in stubs) {
        return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
      }
      if (specifier === '@/modules/playback/biliParts') {
        return next('../modules/playback/biliParts.ts', context)
      }
      return next(specifier, context)
    },
  })
  const [{ useHistoryStore }, { classicalRecentWorks }] = await Promise.all([
    import('../src/stores/history.ts'),
    import('../src/modules/classical/presentation.ts'),
  ])
  hooks.deregister()
  setActivePinia(createPinia())
  return { store: useHistoryStore(), classicalRecentWorks }
}

test('removeTracks deletes an entire aggregated Bilibili work in one call', async () => {
  const { store, classicalRecentWorks } = await loadHistoryStore()
  const part1 = {
    id: 'bilibili:11324567890',
    title: 'I. Allegro',
    artist: 'Uploader',
    album: 'Bilibili|101|BV1Q4y1x7x9z|Beethoven Symphony No. 9',
    durationMs: 600000,
    coverUrl: '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { avid: 11324567890, bvid: 'BV1Q4y1x7x9z', subAudioId: '101' },
  }
  const part2 = {
    id: 'bilibili:BV1Q4y1x7x9z',
    title: 'II. Molto vivace',
    artist: 'Uploader',
    album: 'Bilibili|102|BV1Q4y1x7x9z|Beethoven Symphony No. 9',
    durationMs: 700000,
    coverUrl: '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { avid: 11324567890, bvid: 'BV1Q4y1x7x9z', subAudioId: '102' },
  }
  const other = {
    id: 'netease:42',
    title: 'Other Piece',
    artist: 'Artist',
    album: 'Album',
    durationMs: 180000,
    coverUrl: '',
    audioUrl: '',
    source: 'netease',
  }

  store.record(other)
  store.record(part1)
  store.record(part2)

  const works = classicalRecentWorks(store.entries.map(e => e.track), null)
  assert.equal(works.length, 2)
  assert.equal(works[0].groupTracks.length, 2)

  store.removeTracks(works[0].groupTracks)

  assert.deepEqual(store.entries.map(e => e.track.id), ['netease:42'])
  assert.equal(store.deletions.length, 2)
})

test('applySyncPayload skips stale snapshots when a local deletion occurred mid-sync', async () => {
  const { store } = await loadHistoryStore()
  const track = {
    id: 'netease:100',
    title: 'Nocturne',
    artist: 'Chopin',
    album: 'Album',
    durationMs: 240000,
    coverUrl: '',
    audioUrl: '',
    source: 'netease',
  }

  store.record(track)
  const snapshotBeforeDelete = store.getSyncSnapshot()

  // User deletes locally while sync with snapshotBeforeDelete is still in flight
  store.removeTracks([track])
  assert.equal(store.entries.length, 0)

  const applied = await store.applySyncPayload({
    entries: [{ track, playedAt: Date.now(), resumePositionMs: 0 }],
    deletions: [],
  }, snapshotBeforeDelete.mutationVersion)

  assert.equal(applied, false)
  assert.equal(store.entries.length, 0)
  assert.equal(store.deletions.length, 1)
})

test('updateResumePosition does not resurrect a deleted track until record is called again', async () => {
  const { store } = await loadHistoryStore()
  const track = {
    id: 'netease:200',
    title: 'Etude',
    artist: 'Chopin',
    album: 'Album',
    durationMs: 200000,
    coverUrl: '',
    audioUrl: '',
    source: 'netease',
  }

  store.record(track, 10000)
  store.removeTracks([track])
  assert.equal(store.entries.length, 0)

  // Periodic progress update while still paused/playing must not re-add the deleted track
  store.updateResumePosition(track, 15000, { periodic: true })
  assert.equal(store.entries.length, 0)

  // Explicit new playback clears tombstone and records again
  store.record(track, 0)
  assert.equal(store.entries.length, 1)
  assert.equal(store.deletions.length, 0)
})

test('applySyncPayload deduplicates raw and normalized deletion tombstones', async () => {
  const { store } = await loadHistoryStore()
  const track = {
    id: 'netease:300',
    title: 'Prelude',
    artist: 'Bach',
    album: 'Original Album',
    durationMs: 120000,
    coverUrl: '',
    audioUrl: '',
    source: 'netease',
  }

  store.record(track)
  store.removeTracks([track])
  const snapshot = store.getSyncSnapshot()

  const applied = await store.applySyncPayload({
    entries: [],
    deletions: [
      { songId: '300', album: 'Original Album', mediaUri: '', deletedAt: 1000 },
      { songId: '300', album: 'netease', mediaUri: '', deletedAt: 2000 },
    ],
  }, snapshot.mutationVersion)

  assert.equal(applied, true)
  assert.equal(store.deletions.length, 1)
  assert.equal(store.deletions[0].deletedAt, 2000)
})
