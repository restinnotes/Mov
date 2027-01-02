import { test } from 'node:test'
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { reactive, nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'

test('handoff scheduling and ownership with the real Pinia store', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval', 'Date'], now: 100000 })
  const player = reactive({
    currentTrack: null, queue: [], isPlaying: false, isLoadingAudio: false, lastSeekCommand: { seq: 0 },
    playbackSpeed: 1, currentRenderedPosition: () => 15000,
  })
  const history = reactive({ entries: [] })
  const sync = reactive({ isMovCloudConnected: true, webdav: { handoff: true, autoSync: true, username: 'one', serverUrl: 'https://mov-cloud-sync.restinnotes.workers.dev' } })
  const writes = []
  const writeTracks = []
  let offline = false
  let accept = true
  let remote = null
  let takeOver
  player.playPreservingQueue = (track, pos) => { takeOver = [track.id, pos, track.coverUrl] }
  globalThis.window = new EventTarget()
  globalThis.document = { hasFocus: () => true }
  globalThis.localStorage = { getItem: () => 'local-device', setItem() {} }
  globalThis.handoffTest = {
    player, history, sync, invoke: async (_, args) => {
      if (args.update) {
        writes.push(args.update)
        writeTracks.push(args.track)
      }
      if (offline) throw new Error('Offline')
      return { accepted: accept, serverTime: Date.now(), playback: remote }
    },
  }
  const stubs = {
    './player': 'export const normalizeTrack = x => x, usePlayerStore = () => handoffTest.player',
    './history': 'export const useHistoryStore = () => handoffTest.history',
    './sync': 'export const useSyncStore = () => handoffTest.sync',
    '@tauri-apps/api/core': 'export const invoke = handoffTest.invoke',
    '@/modules/playback/biliParts': 'export const trackPlaybackIdentityKey = t => t.id',
  }
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
      if (specifier === '@/modules/playback/handoff') specifier = '../modules/playback/handoff.ts'
      return next(specifier, context)
    },
  })
  const { useHandoffStore } = await import('../src/stores/handoff.ts')
  hooks.deregister()
  setActivePinia(createPinia())
  const store = useHandoffStore()
  const stop = store.connect()
  async function advance(ms) {
    await nextTick()
    t.mock.timers.tick(ms)
    await nextTick()
  }
  player.currentTrack = { id: 'netease:1', durationMs: 30000 }
  player.isPlaying = true
  await advance(2000)
  player.currentTrack = { id: 'netease:2', durationMs: 30000, coverUrl: 'https://p1.music.126.net/cover2.jpg' }
  await advance(2999)
  assert.equal(writes.length, 0)
  await advance(1)
  assert.equal(writes[0].claim, true)
  assert.equal(writeTracks[0].cover_url, 'https://p1.music.126.net/cover2.jpg')
  await advance(59999)
  assert.equal(writes.length, 1)
  await advance(1)
  assert.equal(writes[1].claim, false)
  player.lastSeekCommand.seq++
  await advance(1500)
  player.lastSeekCommand.seq++
  await advance(1999)
  assert.equal(writes.length, 2)
  await advance(1)
  assert.equal(writes.length, 3)
  player.isPlaying = false
  await advance(0)
  assert.equal(writes.at(-1).status, 'paused')
  await advance(120000)
  assert.equal(writes.length, 4)
  player.isPlaying = true
  await advance(0)
  assert.equal(writes.at(-1).status, 'playing')
  window.dispatchEvent(new Event('mov:ended'))
  player.isPlaying = false
  await advance(1000)
  assert.equal(writes.at(-1).status, 'ended')
  player.isPlaying = true
  accept = false
  history.entries = [{ track: { id: 'qq:5', coverUrl: 'https://y.gtimg.cn/cover5.jpg' }, playedAt: 1 }]
  remote = { sessionId: 'other', deviceId: 'other', status: 'paused', track: { id: 'qq:5', coverUrl: '' }, positionMs: 5000 }
  await advance(3000)
  await advance(120000)
  assert.equal(writes.length, 7)
  assert.equal(store.remote.track.coverUrl, 'https://y.gtimg.cn/cover5.jpg')
  await store.takeOver()
  assert.deepEqual(takeOver, ['qq:5', 5000, 'https://y.gtimg.cn/cover5.jpg'])
  sync.webdav.autoSync = false
  await advance(60000)
  assert.equal(store.remote, null)
  assert.equal(writes.length, 7)
  accept = true
  offline = true
  sync.webdav.autoSync = true
  await advance(3000)
  player.isPlaying = false
  await advance(0)
  const attempted = writes.length
  await advance(30000)
  await advance(60000)
  assert.equal(writes.length, attempted + 1)
  offline = false
  window.dispatchEvent(new Event('online'))
  await advance(0)
  assert.equal(writes.length, attempted + 2)
  assert.equal(writes.at(-1).status, 'paused')
  remote = { sessionId: 'phone', deviceId: 'other', status: 'playing', speed: 1,
    updatedAt: Date.now() - 35000, track: { id: 'qq:7', durationMs: 800000 }, positionMs: 10000 }
  await store.refresh(true)
  await advance(25000)
  remote = { ...remote, updatedAt: Date.now(), positionMs: 70000 }
  await advance(30000)
  await advance(0)
  assert.equal(store.estimate.live, true)
  assert.equal(store.estimate.positionMs, 100000)
  remote = { sessionId: 'yt', deviceId: 'other', status: 'paused', speed: 1,
    updatedAt: Date.now(), track: { id: 'youtube:abc123', durationMs: 180000, coverUrl: '' }, positionMs: 5000 }
  await store.refresh(true)
  assert.equal(store.remote.track.coverUrl, 'https://i.ytimg.com/vi/abc123/hqdefault.jpg')
  stop()
})
