import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36'
const MIXIN_INDEX = [46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13,37,48,7,16,24,55,40,61,26,17,0,1,60,51,30,4,22,25,54,21,56,62,6,63,57,20,34,52,59,11,36,44]

function mixinKey(imgKey, subKey) {
  const raw = imgKey + subKey
  return MIXIN_INDEX.map(i => raw[i]).filter(Boolean).join('').slice(0, 32)
}

async function wbiView(params) {
  const nav = await (await fetch('https://api.bilibili.com/x/web-interface/nav', { headers: { 'User-Agent': UA, Referer: 'https://www.bilibili.com' } })).json()
  const imgKey = (nav.data?.wbi_img?.img_url?.split('/').pop() || '').split('.')[0]
  const subKey = (nav.data?.wbi_img?.sub_url?.split('/').pop() || '').split('.')[0]
  const key = mixinKey(imgKey, subKey)
  const all = { ...params, wts: String(Math.floor(Date.now() / 1000)) }
  const query = Object.keys(all).sort().map(k => k + '=' + encodeURIComponent(all[k])).join('&')
  const wRid = createHash('md5').update(query + key).digest('hex')
  return (await fetch('https://api.bilibili.com/x/web-interface/wbi/view?' + query + '&w_rid=' + wRid, { headers: { 'User-Agent': UA, Referer: 'https://www.bilibili.com' } })).json()
}

// 1. 测试搜索“富特文格勒”第一项
const searchResp = await (await fetch('https://api.bilibili.com/x/web-interface/wbi/search/type?search_type=video&keyword=' + encodeURIComponent('富特文格勒'), { headers: { 'User-Agent': UA, Referer: 'https://www.bilibili.com' } })).json()
const first = searchResp.data?.result?.[0]
assert.ok(first, '搜索结果存在')
assert.ok(first.bvid, '首项包含 bvid')
assert.ok(first.play > 0, '首项包含播放量')
console.log('1. 搜索“富特文格勒”首项: bvid=' + first.bvid + ' 标题=' + first.title.replace(/<[^>]+>/g, '') + ' 播放量=' + first.play)

// 2. 测试 107 分 P 巨型视频 (BV1t94y1v7o1)
const view107 = await wbiView({ bvid: 'BV1t94y1v7o1' })
const pages107 = view107.data?.pages || []
assert.equal(pages107.length, 107, 'BV1t94y1v7o1 必须有 107 个分P')
console.log('2. 107 分 P 读取成功: 共 ' + pages107.length + ' 个分P')

// 3. 测试时长纠正：单 P 独立时长绝不能是全视频汇总的 104 小时
const p1 = pages107[0]
assert.equal(p1.duration, 1058)
const p1Ms = p1.duration * 1000
const { formatTimeMs } = await import('../src/utils/timeFormat.ts')
const p1Formatted = formatTimeMs(p1Ms)
console.log('3. P1 独立时长: ' + p1.duration + 's -> ' + p1Formatted + ' (绝非 6000 小时)')
assert.equal(p1Formatted, '17:38')

// 4. 测试分 P 曲目构建与队列分组
const partsModule = await import('../src/modules/playback/biliParts.ts')
const baseTrack = {
  id: 'bilibili:BV1t94y1v7o1',
  title: view107.data.title,
  artist: view107.data.owner?.name,
  album: `Bilibili|${p1.cid}|BV1t94y1v7o1|${view107.data.title}`,
  durationMs: p1Ms,
  coverUrl: view107.data.pic,
  audioUrl: '',
  source: 'bilibili',
  syncPayload: { bvid: 'BV1t94y1v7o1' },
}
const partTracks = partsModule.buildBiliPartTracks('BV1t94y1v7o1', baseTrack, pages107)
assert.equal(partTracks.length, 107)
assert.equal(partTracks[0].durationMs, 1058000)
assert.equal(partTracks[0].title, '亨德尔：大协奏曲 Op.6 No.5')

const grouped = partsModule.groupConsecutiveBiliRuns(partTracks)
assert.equal(grouped[0].type, 'group')
if (grouped[0].type === 'group') {
  assert.equal(grouped[0].count, 107)
  console.log('4. 队列分组成功: 大标题=' + grouped[0].title + ' 包含 ' + grouped[0].count + ' 个分P')
}

console.log('ALL FURTWANGLER TESTS PASS')
