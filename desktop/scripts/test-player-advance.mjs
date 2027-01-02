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

  // The real store must keep the slot, not just the song id, across replays.
  await player.toggleShuffle()
  const rows = [...'abcdef'].map(id => ({ ...pair[0], id, title: id }))
  const ids = () => player.queue.map(t => t.id).join('')
  player.playListRow(rows, rows[2], 'playlist:1')
  await settle()
  player.playSearchResult(rows[5])
  await settle()
  assert.equal(ids(), 'abcfde')
  assert.equal(player.queueIndex, 3)
  player.playSearchResult(rows[0])
  await settle()
  assert.equal(ids(), 'abcfade')
  assert.equal(player.queueIndex, 4)
  const replay = plays.length
  player.playSearchResult(rows[0])
  await settle()
  assert.equal(plays.length, replay)
  await end()
  assert.equal(player.currentTrack.id, 'd')
  player.addToQueueEnd(rows[1])
  player.addToQueueEnd(rows[1])
  assert.equal(ids(), 'abcfadeb')
  player.playListRow(rows, rows[4], 'playlist:1')
  await settle()
  assert.equal(ids(), 'abcfadeb')
  assert.equal(player.queueIndex, 6)
  await player.seekTo(24000)
  player.playAll(pair)
  await settle()
  assert.equal(player.canRestoreQueue, true)
  player.restorePreviousQueue()
  await settle()
  assert.equal(ids(), 'abcfadeb')
  assert.equal(player.queueIndex, 6)
  assert.equal(plays.at(-1).startPositionMs, 24000)
  assert.equal(player.canRestoreQueue, false)
  player.playAll(rows, 'c')
  await settle()
  await player.toggleShuffle()
  player.addToQueueNext(rows[3])
  player.addToQueueNext(rows[5])
  await end()
  assert.equal(player.currentTrack.id, 'f')
  await end()
  assert.equal(player.currentTrack.id, 'd')
  await player.toggleShuffle()
  player.playAll([parts[1], rows[2]])
  await settle()
  assert.equal(player.queue.length, 2, 'a curated part must stay isolated')
  player.playAll(pair)
  await settle()
  player.playSearchResult(parts[2])
  await settle()
  assert.equal(player.queue.length, pages.length + 2)
  assert.equal(player.queueIndex, 3)
  assert.equal(player.queue.at(-1).id, pair[1].id)
  player.jumpTo(0)
  await settle()
  player.removeFromQueue(0)
  await settle()
  assert.equal(player.queueIndex, 0)
  assert.equal(player.currentTrack.title, parts[0].title)
  player.clearQueue()
  await settle()
  assert.equal(player.currentTrack, null)
  assert.equal(player.queue.length, 0)
  assert.equal(player.isPlaying, false)
  player.addToQueueNext(rows[0])
  await settle()
  assert.equal(player.currentTrack.id, 'a')
  player.addTracksToQueueNext([rows[2], rows[1], rows[3]])
  assert.equal(ids(), 'acbd')
  player.playSearchResult(parts[1])
  player.addToQueueNext(rows[5])
  await settle()
  assert.equal(player.queue.length, 6, 'late expansion must not overwrite a manual edit')
  await end()
  assert.equal(player.currentTrack.id, 'f')
  player.playSearchResult(parts[3])
  player.playSearchResult(rows[4])
  await settle()
  assert.equal(player.currentTrack.id, 'e')
  assert.equal(player.queue.length, 8, 'late expansion must not follow a new playback request')
  player.playAll(rows, 'c')
  await settle()
  player.playPreservingQueue(rows[5], 45000)
  await settle()
  assert.equal(ids(), 'abcfde')
  assert.equal(plays.at(-1).startPositionMs, 45000)
  await end()
  assert.equal(player.currentTrack.id, 'd')
  player.addToQueueNext(rows[0])
  player.shufflePlay(pair)
  await settle()
  player.restorePreviousQueue()
  await settle()
  assert.equal(ids(), 'abcfdae')
  assert.equal(player.shuffleEnabled, false)
  await end()
  assert.equal(player.currentTrack.id, 'a')

  // Multi-part Bili group rules: in-place jump, no duplicate expansion, curated/edited respect.
  const partNum = t => t.syncPayload?.page || t.title
  const order = () => player.queue.map(partNum)
  player.playAll([rows[2], rows[3]])
  await settle()
  player.playSearchResult(parts[10])
  await settle()
  assert.equal(player.queue.length, pages.length + 2)
  assert.equal(player.queueIndex, 11)
  player.jumpTo(1)
  await settle()
  player.playSearchResult(parts[13])
  await settle()
  assert.equal(player.queueIndex, 14, 'forward search in same expanded Bili group jumps in-place')
  await end()
  assert.equal(partNum(player.currentTrack), 15, 'natural advance after in-place jump continues to next part')
  player.playSearchResult(parts[0])
  await settle()
  assert.equal(player.queue.length, pages.length + 2, 'backward search in same group does not duplicate')
  assert.equal(player.queueIndex, 1)

  // Pending complete Bili group ahead of current: search jumps in-place.
  player.playAll([rows[2], ...parts, rows[3]])
  await settle()
  player.playSearchResult(parts[12])
  await settle()
  assert.equal(player.queueIndex, 13)
  assert.equal(partNum(player.queue[player.queueIndex + 1]), 14)

  // Outside song inserted mid-group, then returning to the same Bili group must not duplicate earlier parts.
  player.playAll([rows[2], rows[3]])
  await settle()
  player.playSearchResult(parts[1])
  await settle()
  player.playSearchResult(rows[4])
  await settle()
  player.playSearchResult(parts[12])
  await settle()
  assert.equal(order().filter(v => v === 1).length, 1, 'must not duplicate P1 after outside insertion')
  assert.equal(order().includes('e'), true, 'must keep inserted outside track')
  await end()
  assert.equal(partNum(player.currentTrack), 14)

  // Curated subset or user-deleted part must not trigger auto-expansion of missing parts.
  player.playAll([parts[1], parts[3]])
  await settle()
  player.playSearchResult(parts[5])
  await settle()
  assert.equal(player.queue.length, 3, 'missing part inserted singly without expanding curated subset')

  // Completed historical Bili group strictly before current allows fresh replay.
  player.playAll([...parts, rows[3]])
  await settle()
  player.jumpTo(parts.length)
  await settle()
  player.playSearchResult(parts[2])
  await settle()
  assert.equal(player.queue.length, parts.length * 2 + 1)
  assert.equal(player.queueIndex, parts.length + 3)

  // Same-list row reuse: preserves manual edits when target was removed; distinguishes duplicate playlistKeys.
  player.playAll(rows, rows[2].id, undefined, undefined, 'playlist:same')
  await settle()
  player.addToQueueNext({ ...rows[0], id: 'x', title: 'x' })
  player.removeFromQueue(5) // remove 'e'
  player.playListRow(rows, rows[4], 'playlist:same')
  await settle()
  assert.equal(ids().includes('x'), true, 're-inserting removed row from same list keeps manual insertion')
  assert.equal(player.currentTrack.id, 'e')

  const dupRows = [
    { ...rows[0], playlistKey: 'dup:first' },
    rows[1],
    { ...rows[0], playlistKey: 'dup:second' },
    rows[3],
  ]
  player.playAll(dupRows, dupRows[1].id, dupRows[1].playlistKey, undefined, 'playlist:dup')
  await settle()
  player.playListRow(dupRows, dupRows[2], 'playlist:dup')
  await settle()
  assert.equal(player.queueIndex, 2, 'duplicate recording matches exact playlistKey row')

  // Removing last track in sequential mode stops playback instead of playing previous track.
  player.playAll(rows, rows[5].id)
  await settle()
  assert.equal(player.isPlaying, true)
  player.removeFromQueue(5)
  await settle()
  assert.equal(player.isPlaying, false, 'removing last track in sequential mode stops playback')
  assert.equal(player.queue.length, 5)

  // Removing last track under repeat_all wraps to first track.
  await player.toggleRepeatMode() // repeat_all
  player.playAll(rows, rows[5].id)
  await settle()
  player.removeFromQueue(5)
  await settle()
  assert.equal(player.isPlaying, true)
  assert.equal(player.queueIndex, 0, 'removing last track under repeat_all wraps to index 0')
  await player.toggleRepeatMode() // repeat_one
  await player.toggleRepeatMode() // off

  // Shuffle + queue move / scheduleQueueItemNext / toggleShuffle preserving manual next.
  player.playAll(rows, rows[2].id)
  await settle()
  await player.toggleShuffle()
  player.moveQueueItem(5, 3)
  await end()
  assert.equal(player.currentTrack.id, 'f', 'moving item right after current schedules it next under shuffle')
  await player.toggleShuffle()

  player.playAll(rows, rows[2].id)
  await settle()
  player.addToQueueNext(rows[5])
  await player.toggleShuffle()
  await end()
  assert.equal(player.currentTrack.id, 'f', 'enabling shuffle preserves manually scheduled next track')
  await player.toggleShuffle()

  // shufflePlay overrides repeat_one so shuffle actually advances.
  player.playAll(rows, rows[1].id)
  await settle()
  await player.toggleRepeatMode() // all
  await player.toggleRepeatMode() // one
  player.shufflePlay(rows)
  await settle()
  assert.equal(player.repeatMode, 'off', 'shufflePlay clears repeat_one')
  const startIdx = player.queueIndex
  await end()
  assert.notEqual(player.queueIndex, startIdx, 'shufflePlay advances to a different track')
  await player.toggleShuffle()

  // applyRemoteQueue resets stale sourceKey and manualNext and bumps queueReplaceGeneration.
  const genBeforeRemote = player.queueReplaceGeneration
  player.playAll(rows, rows[0].id, undefined, undefined, 'playlist:local')
  await settle()
  player.addToQueueNext(rows[5])
  player.applyRemoteQueue(pair, 1)
  assert.equal(player.queueReplaceGeneration, genBeforeRemote + 2)
  assert.equal(player.queueIndex, 1)
  assert.equal(player.queue.length, 2)

  // useTrackSelection distinguishes Bili multi-part items sharing the same track id.
  const { useTrackSelection } = await import('../src/composables/useTrackSelection.ts')
  const selList = { value: [parts[0], parts[13]] }
  const sel = useTrackSelection(selList, selList)
  sel.toggleSelected(parts[13])
  assert.deepEqual(sel.selectedItems.value.map(partNum), [14])
})
