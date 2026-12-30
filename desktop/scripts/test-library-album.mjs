import assert from 'node:assert/strict'
import { test } from 'node:test'
import { registerHooks } from 'node:module'
import { libraryCollections, libraryScope, offlineRows } from '../src/modules/library/shelves.ts'
import { missingAlbumTracks, parseNeteaseTracks } from '../src/modules/netease/album.ts'

const songs = [1, 2, 3, 4].map(id => ({ id, name: 'Track ' + id, dt: id * 1000, ar: [{ id: 12, name: 'Soloist' }] }))
const data = {
  album: { id: 7, name: 'Recital', picUrl: 'https://example.test/cover.jpg' },
  privileges: [{ id: 2, fee: 1 }], songs,
}
const album = parseNeteaseTracks(data, 7)
const ids = tracks => tracks.map(track => track.id)

test('album details, batch saves and queue expansion share the same metadata and order', () => {
  const parsed = parseNeteaseTracks({ ...data, songs: [null, ...songs, songs[0], { id: 0 }] }, 7)
  assert.deepEqual(ids(parsed), ['netease:1', 'netease:2', 'netease:3', 'netease:4'])
  assert.equal(parsed[1].album, 'Recital')
  assert.equal(parsed[1].coverUrl, data.album.picUrl)
  assert.equal(parsed[1].syncPayload.albumId, 7)
  assert.equal(parsed[1].syncPayload.neteaseFee, 1)
  assert.deepEqual(parsed[1].syncPayload.neteaseArtists, songs[1].ar)
  const playlist = parseNeteaseTracks({ playlist: { tracks: [{ ...songs[0], al: { id: 88 } }] } })
  assert.equal(playlist[0].syncPayload.albumId, 88)
})

test('expand around the clicked track without duplicating queued songs or matching another platform', () => {
  const queue = [{ id: 'bilibili:1', syncPayload: { audioId: '1' } }, album[1], album[3]]
  const { before, after } = missingAlbumTracks(queue, album[1], album)
  assert.deepEqual(ids(before), ['netease:1'])
  assert.deepEqual(ids(after), ['netease:3'])
  assert.deepEqual(ids(queue), ['bilibili:1', 'netease:2', 'netease:4'])
  assert.deepEqual(missingAlbumTracks(album, album[1], album), { before: [], after: [] })
  assert.deepEqual(missingAlbumTracks(queue, album[1], [album[0]]), { before: [], after: [] })
})

test('album lookup shares concurrent requests, recovers missing metadata and rejects unrelated songs', async () => {
  const calls = []
  globalThis.albumInvoke = async (name, args) => {
    calls.push([name, args])
    if (name === 'get_netease_song_detail') return { songs: [{ id: 2, al: data.album }] }
    return data
  }
  const stubs = {
    '@tauri-apps/api/core': 'export const invoke = globalThis.albumInvoke',
    '@/utils/logger': 'export const createLogger = () => ({})',
  }
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
      if (specifier === './metadata' || specifier === './album' || specifier === '../../i18n/translate') specifier += '.ts'
      return next(specifier, context)
    },
  })
  try {
    const { loadNeteaseTrackAlbum } = await import('../src/modules/netease/navigation.ts')
    const [first, second] = await Promise.all([loadNeteaseTrackAlbum(album[0]), loadNeteaseTrackAlbum(album[1])])
    assert.deepEqual(first, album)
    assert.deepEqual(second, album)
    assert.deepEqual(calls, [['get_album_detail', { albumId: 7 }]])
    assert.deepEqual(await loadNeteaseTrackAlbum({ id: 'netease:2' }), album)
    assert.deepEqual(calls[1], ['get_netease_song_detail', { songId: 2 }])
    assert.deepEqual(await loadNeteaseTrackAlbum({ ...album[0], id: 'netease:99' }), [])
  } finally {
    hooks.deregister()
    delete globalThis.albumInvoke
  }
})

test('library merges synced and online rows by source and kind, keeping old links usable', () => {
  const item = { id: 9, name: 'Solo', trackCount: 4 }
  const cloud = { netease: [item], bilibili: [item], youtube: [{ ...item, id: 'VL9' }] }
  const saved = [
    { ...item, source: 'netease', id: '9' },
    { ...item, source: 'youtubeMusic', id: '55', playlistId: '9' },
    { ...item, source: 'neteaseAlbum', id: '10', isDeleted: true },
    { ...item, source: 'bili', id: '12' },
  ]
  const keys = (tab, query = '') => libraryCollections(libraryScope(tab), query, cloud, [{ ...item, artist: 'DuO' }], saved).map(row => row.key)
  assert.deepEqual(keys('favorites'), ['bili:9', 'netease:9', 'neteaseAlbum:9', 'youtubeMusic:VL9', 'bili:12'])
  assert.deepEqual(keys('netease_albums', ' duo '), ['neteaseAlbum:9'])
  assert.deepEqual(keys('bilibili_favorites'), ['bili:9', 'bili:12'])
  assert.equal(libraryScope('local'), 'mov')
  assert.deepEqual(keys('mov'), [])
  assert.equal(libraryScope('downloads'), 'offline')
})

test('offline deduplicates a shared Windows file and keeps the original free of download actions', () => {
  const imported = { id: 'local:1', audioUrl: 'D:/Music/A.flac' }
  const rows = offlineRows([imported, { id: 'missing' }], [
    { id: 'netease:1', filePath: 'd:\\music\\a.flac' },
    { id: 'netease:2', filePath: 'D:/Music/B.flac' },
  ])
  assert.deepEqual(ids(rows.map(row => row.track)), ['local:1', 'netease:2'])
  assert.equal(rows[0].download, undefined)
  assert.equal(rows[1].download.id, 'netease:2')
})
