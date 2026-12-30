import { test } from 'node:test'
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { createPinia, setActivePinia } from 'pinia'
import { downloadKey } from '../src/modules/download/identity.ts'

test('same BV, independent downloads, cancellation, restart, deletion and redownload', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const files = new Map()
  const events = new Map()
  const requests = []
  const downloadCalls = []
  const errors = []
  const notices = []
  const settings = {
    biliQuality: 'high', neteaseQuality: 'exhigh', qqMusicQuality: 'high', youtubeQuality: 'very_high',
    downloadDir: 'D:/test', downloadNameTemplate: '{artist} - {title}',
  }
  const pending = Promise.withResolvers()
  let validations = 0
  let holdFirst = true
  globalThis.downloadTest = {
    settings, errors, notices,
    async listen(name, handler) {
      events.set(name, handler)
      return () => events.delete(name)
    },
    async invoke(cmd, args) {
      switch (cmd) {
        case 'get_bili_audio_url':
          assert.equal(args.quality, settings.biliQuality)
          requests.push([args.bvid, args.cid])
          if (args.cid === 101 && holdFirst) await pending.promise
          return { url: 'mock-' + args.cid }
        case 'get_netease_song_url':
          return { url: 'https://mov.test/preview', is_preview: true, bitrate: 128000, format: 'mp3' }
        case 'get_youtube_audio_url':
          assert.equal(args.videoId, 'video1')
          return [
            { url: 'https://mov.test/stream.webm', bitrate: 192000, mime_type: 'audio/webm' },
            { url: 'https://mov.test/stream.m4a', bitrate: 128000, mime_type: 'audio/mp4' },
          ]
        case 'get_qq_song_url':
          assert.equal(args.quality, settings.qqMusicQuality)
          if (args.songMid === 'vip1') throw new Error('qq_vip')
          if (args.songMid === 'prev1') throw new Error('qq_preview')
          if (args.songMid === 'exp1') throw new Error('qq_expired')
          if (args.songMid === 'unavail1') throw new Error('qq_unavailable')
          assert.equal(args.songMid, 'mid1')
          return { url: 'https://mov.test/qq.mp3', bitrate: 320000, format: 'mp3' }
        case 'download_track':
          downloadCalls.push(args)
          files.set(args.trackId, { id: args.trackId, album: args.album, file_path: args.url })
          events.get('download-progress')({ payload: { trackId: args.trackId, status: 'complete' } })
          return
        case 'cancel_download': return false
        case 'delete_download': return files.delete(args.trackId)
        case 'validate_downloads':
          validations++
          return { tracks: Array.from(files.values()) }
        default: throw new Error(cmd)
      }
    },
  }
  const stubs = {
    './settings': 'export const useSettingsStore = () => downloadTest.settings',
    './toast': 'export const useToastStore = () => ({ success: msg => downloadTest.notices.push(msg), show() {}, error: msg => downloadTest.errors.push(msg) })',
    '@/i18n': 'export default { global: { t: key => key } }',
    '@/utils/logger': 'export const createLogger = () => ({ error() {} })',
    '@tauri-apps/api/core': 'export const invoke = downloadTest.invoke',
    '@tauri-apps/api/event': 'export const listen = downloadTest.listen',
  }
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
      if (specifier === '@/modules/download/downloadCancellation') specifier = '../modules/download/downloadCancellation.ts'
      return next(specifier, context)
    },
  })
  const { useDownloadStore } = await import('../src/stores/download.ts')
  hooks.deregister()
  setActivePinia(createPinia())
  const store = useDownloadStore()
  const bv = 'BV1Q4y1x7x9z'
  const [a, b] = [101, 102].map(cid => ({
    id: 'bilibili:' + bv, syncPayload: { cid }, title: 'Part ' + cid, album: '', artist: 'A', durationMs: 2000,
  }))
  const keyA = downloadKey(a), keyB = downloadKey(b)
  const first = store.downloadTrack(a)
  await store.downloadTrack(b)
  assert.deepEqual(requests, [[bv, 101], [bv, 102]])
  assert.equal(await store.cancelDownload(keyA), true)
  holdFirst = false
  pending.resolve()
  await first
  assert.deepEqual([...files.keys()], [keyB])
  await store.downloadTrack(a)
  t.mock.timers.tick(300)
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(validations, 1)
  assert.equal(store.getDownloadedTrack(keyA).filePath, 'mock-101')
  assert.equal(store.getDownloadedTrack(keyB).filePath, 'mock-102')
  setActivePinia(createPinia())
  const reopened = useDownloadStore()
  await reopened.loadDownloads()
  await reopened.deleteDownload(keyA)
  assert.equal(reopened.isDownloaded(keyA), false)
  assert.equal(reopened.getDownloadedTrack(keyB).filePath, 'mock-102')
  await reopened.redownloadTrack(b)
  assert.deepEqual(requests.at(-1), [bv, 102])
  assert.deepEqual([...files.keys()], [keyB])
  t.mock.timers.tick(300)
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(errors, [])

  await t.test('batch skips local, existing, duplicate and just-completed tracks', async () => {
    const local = { id: 'local:1', audioUrl: 'file.mp3', title: 'File', artist: 'Artist', durationMs: 100 }
    const yt = { ...local, id: 'legacy', syncPayload: { mediaUri: 'ytmusic://video/video1' } }
    const qq = { ...local, id: 'qq:mid1' }
    const before = downloadCalls.length
    const beforeNotices = notices.length
    reopened.downloadTracks([local, yt, yt, qq, b])
    await new Promise(resolve => setImmediate(resolve))
    await reopened.downloadTrack(qq)
    assert.equal(downloadCalls.length, before + 2)
    assert.equal(files.get('youtube:video1').file_path, 'https://mov.test/stream.m4a')
    assert.equal(files.get('qq:mid1').file_path, 'https://mov.test/qq.mp3')
    const ytCall = downloadCalls.find(c => c.trackId === 'youtube:video1')
    assert.deepEqual(ytCall.fallbackUrls, ['https://mov.test/stream.webm'])
    for (const call of downloadCalls) {
      assert.equal(call.downloadDir, settings.downloadDir)
      assert.equal(call.nameTemplate, settings.downloadNameTemplate)
    }
    t.mock.timers.tick(300)
    await new Promise(resolve => setImmediate(resolve))
    assert.equal(notices.length, beforeNotices + 1)
    assert.deepEqual(errors, [])
  })
  await t.test('preview-only resources never reach the file writer', async () => {
    const before = downloadCalls.length
    await reopened.downloadTrack({ id: 'netease:123', title: 'Preview', album: '', artist: 'A', durationMs: 60000 })
    assert.equal(downloadCalls.length, before)
    assert.equal(reopened.isDownloading('netease:123'), false)
    assert.deepEqual(errors, ['download.download_failed: download.preview_only'])
  })

  await t.test('QQ music download errors are mapped to localized keys', async () => {
    errors.length = 0
    for (const [mid, expectedKey] of [
      ['vip1', 'download.qq_vip'],
      ['prev1', 'download.preview_only'],
      ['exp1', 'download.qq_expired'],
      ['unavail1', 'download.qq_unavailable'],
    ]) {
      await reopened.downloadTrack({ id: 'qq:' + mid, title: mid, album: '', artist: 'A', durationMs: 60000 })
      assert.equal(reopened.isDownloading('qq:' + mid), false)
      assert.equal(errors.at(-1), 'download.download_failed: ' + expectedKey)
    }
  })
})
