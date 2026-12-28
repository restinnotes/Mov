import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { createPinia, setActivePinia } from 'pinia'

test('track-ended advances the real player queue by playback request', async t => {
  t.mock.timers.enable({ apis: ['setTimeout', 'Date'], now: 100000 })
  const events = new Map()
  const plays = []
  const pages = Array.from({ length: 16 }, (_, i) => ({
    page: i + 1, cid: 31000000000 + i, part: 'Part ' + (i + 1), duration: 1272,
  }))
  globalThis.window = Object.assign(new EventTarget(), { setTimeout })
  globalThis.requestAnimationFrame = () => 1
  globalThis.localStorage = { getItem: () => null, setItem() {} }
  globalThis.playerTest = {
    listen: (name, fn) => events.set(name, fn),
    invoke: async (cmd, args) => {
      if (cmd === 'get_bili_video_pages') return pages
      if (cmd === 'play_file') {
        plays.push(args)
        return args.durationHintMs
      }
    },
  }
  const stubs = {
    '@tauri-apps/api/core': 'export const invoke = playerTest.invoke',
    '@tauri-apps/api/event': 'export const listen = playerTest.listen',
    './settings': `export const MAX_MEDIA_CACHE_SIZE_MB=1000, MIN_MEDIA_CACHE_SIZE_MB=1,
      useSettingsStore=()=>({volume:1, playbackSpeed:1, equalizerBands:[], biliQuality:'high'})`,
    './listenTogether': 'export const useListenTogetherStore=()=>({isConnected:false})',
    './download': "export const useDownloadStore=()=>({getDownloadedTrack:key=>({filePath:key+'.m4a'})})",
    '@/utils/logger': 'export const createLogger=()=>({info(){}, warn(){}, error(){}, debug(){}})',
    '@/i18n': 'export default {global:{t:key=>key}}',
    '@/classical': 'export const ClassicalLowPower={enabled:true,audioReactiveDisabled:true}',
  }
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
      if (specifier.startsWith('@/')) specifier = new URL('../src/' + specifier.slice(2), import.meta.url).href
      if (/^(file:|\.\.?\/)/.test(specifier) && !/\.\w+$/.test(specifier)) specifier += '.ts'
      return next(specifier, context)
    },
  })
  const { usePlayerStore } = await import('../src/stores/player.ts')
  const { buildBiliPartTracks } = await import('../src/modules/playback/biliParts.ts')
  hooks.deregister()
  setActivePinia(createPinia())
  const player = usePlayerStore()
  const parts = buildBiliPartTracks('BV1Q4y1x7x9z', { title: 'Concert', artist: 'Quartet', album: '' }, pages)
  const settle = () => new Promise(resolve => setImmediate(resolve))
  async function end(requestGeneration = plays.at(-1).requestGeneration) {
    events.get('player:track-ended')({ payload: { requestGeneration } })
    await settle()
  }

  await player.toggleShuffle()
  player.playAll(parts, parts[10].id, undefined, pages[10].cid)
  await settle()
  assert.equal(player.queueIndex, 10)
  assert.equal(player.isPlaying, true)
  const first = plays.at(-1).requestGeneration
  const visited = new Set([10])
  for (let i = 1; i < parts.length; i++) {
    await end()
    assert.equal(plays.length, i + 1, 'expected a new playback request after track ' + i)
    assert.ok(!visited.has(player.queueIndex))
    visited.add(player.queueIndex)
    await end(first)
    assert.equal(plays.length, i + 1, 'ignore stale end events')
  }
  await end()
  assert.equal(player.isPlaying, false)
  assert.equal(player.currentRenderedPosition(), 0)
  assert.equal(plays.length, 16)
  assert.equal(player.queue.length, 16)

  await player.toggleShuffle()
  assert.equal(player.shuffleEnabled, false)
  player.shufflePlay(parts)
  await settle()
  assert.equal(player.shuffleEnabled, true, 'playlist shuffle also turns on the player control')
  assert.deepEqual(player.queue.map(t => t.id), parts.map(t => t.id))
  const shuffledStart = player.queueIndex
  await end()
  assert.notEqual(player.queueIndex, shuffledStart)
  player.startSleepTimerEndOfTrack()
  await end()
  assert.equal(player.isPlaying, false)
  assert.equal(plays.length, 18)
  await end()
  assert.equal(plays.length, 18, 'duplicate notification must not restart after sleep')
  await player.togglePlayPause()
  assert.equal(plays.at(-1).startPositionMs, 0)
  assert.equal(plays.length, 19)

  const pair = ['a', 'b'].map(id => ({ id: 'local:' + id, audioUrl: id + '.wav',
    title: id, artist: '', album: '', coverUrl: '', durationMs: 90000 }))
  player.playAll(pair)
  await settle()
  await player.play(pair[1])
  await end()
  assert.equal(player.isPlaying, false, 'manual selection consumes the remaining shuffle entry')

  await player.toggleShuffle()
  player.playAll(pair)
  await settle()
  await end()
  assert.equal(player.queueIndex, 1)
  await player.toggleRepeatMode()
  await end()
  assert.equal(player.queueIndex, 0, 'repeat all wraps around')
  await player.toggleRepeatMode()
  const beforeRepeat = plays.length
  await end()
  assert.equal(plays.length, beforeRepeat + 1)
  assert.equal(player.queueIndex, 0, 'repeat one replays the same entry')

  await player.toggleRepeatMode()
  await player.toggleShuffle()
  player.playAll(pair)
  player.startSleepTimerEndOfQueue()
  await settle()
  await end()
  assert.equal(player.isPlaying, true)
  assert.equal(player.queueIndex, 1)
  await end()
  assert.equal(player.isPlaying, false)
  assert.equal(player.sleepTimerMode, null)
})
