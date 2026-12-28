import assert from 'node:assert/strict'
import test from 'node:test'
import { BiliRadarSession, extractRadarSeedBvids, rankRadarVideos } from '../src/modules/classical/biliRadar.ts'

test('radar preserves order, stops early and skips recent videos', async () => {
  const radar = new BiliRadarSession()
  const rows = [7, 2, 2, 4, 5, 6, 8].map(bvid => ({ bvid: String(bvid) }))
  const calls = []
  const load = async page => { calls.push(page); return rows }
  assert.deepEqual((await radar.scan(load)).map(row => row.bvid), ['7', '2', '4', '5', '6', '8'])
  assert.deepEqual(calls, [1])
  assert.deepEqual(await radar.scan(load), [])
  assert.deepEqual(calls, [1, 2, 3, 4])
})

test('a failed page can be retried without losing earlier matches', async () => {
  const radar = new BiliRadarSession()
  const calls = []
  const load = async page => {
    calls.push(page)
    if (page === 2) throw new Error('offline')
    return [{ bvid: 'BV1' }]
  }
  assert.deepEqual(await radar.scan(load), [{ bvid: 'BV1' }])
  await assert.rejects(radar.scan(load), /offline/)
  assert.deepEqual(calls, [1, 2, 2])
})

test('ranking boosts historical recordings and matching performers while demoting already listened videos', () => {
  const candidates = [
    { bvid: 'BV1111111111', title: '肖邦练习曲', author: '普通UP', durationMs: 120_000 },
    { bvid: 'BV2222222222', title: '富特文格勒 1942 贝多芬第九交响曲 历史录音', author: '古典留声机', durationMs: 4_200_000 },
    { bvid: 'BV3333333333', title: '莫扎特小夜曲', author: '爱乐厅', durationMs: 600_000 },
  ]
  const history = [
    { bvid: 'BV1111111111', title: '肖邦练习曲', artist: '普通UP' },
    { album: 'Bilibili|123|BV4444444444|富特文格勒 1944 历史录音', title: '富特文格勒 1944 老唱片', artist: '古典留声机' },
    { title: '富特文格勒 贝多芬第五交响曲 1943', artist: '古典留声机' },
  ]
  assert.deepEqual(extractRadarSeedBvids(history), ['BV1111111111', 'BV4444444444'])
  assert.deepEqual(rankRadarVideos(candidates, history).map(v => v.bvid), [
    'BV2222222222',
    'BV3333333333',
    'BV1111111111',
  ])
})
