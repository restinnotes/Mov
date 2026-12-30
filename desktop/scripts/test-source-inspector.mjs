import assert from 'node:assert/strict'

const identity = await import('../src/modules/sourceInspector/identity.ts')
const { extractBiliSourceIdentity, extractCommentSourceIdentity } = identity

const lruMod = await import('../src/modules/sourceInspector/lru.ts')
const { LruCache } = lruMod

const pagination = await import('../src/modules/sourceInspector/pagination.ts')
const {
  initialCommentListState,
  startInitialLoad,
  applyCommentPageSuccess,
  applyCommentPageFailure,
  canLoadCommentMore,
  markCommentLoadingMore,
} = pagination

const markers = await import('../src/modules/markers/domain.ts')
const { splitTimestampSegments } = markers

// ---- identity：B 站判定与 BVID/AVID/CID 提取 ----
assert.deepEqual(
  extractBiliSourceIdentity({
    id: 'bilibili:BV1Q4y1x7x9z',
    album: 'Bilibili|12345|BV1Q4y1x7x9z',
    syncPayload: { bvid: 'BV1Q4y1x7x9z', avid: 999, subAudioId: 12345 },
  }),
  { key: 'BV1Q4y1x7x9z', bvid: 'BV1Q4y1x7x9z', avid: 999, cid: 12345 },
)
// 纯 avid（数字 id）也可建 key，评论照常用 oid 拉取
assert.deepEqual(
  extractBiliSourceIdentity({ id: 'bilibili:170001', album: 'Bilibili', syncPayload: {} }),
  { key: 'av170001', bvid: null, avid: 170001, cid: null },
)
// 非 B 站返回 null
assert.equal(extractBiliSourceIdentity({ id: 'local:/a.flac', album: 'Album', source: 'local' }), null)
assert.equal(extractBiliSourceIdentity(null), null)
// bvid 大小写归一（bv -> BV）
assert.equal(
  extractBiliSourceIdentity({ id: 'bilibili:bv1Q4y1x7x9z', syncPayload: {} })?.bvid,
  'BV1Q4y1x7x9z',
)

// ---- LRU：有界 5，淘汰最久未用；get 刷新 recency ----
const cache = new LruCache(3)
cache.set('a', 1)
cache.set('b', 2)
cache.set('c', 3)
assert.equal(cache.size, 3)
cache.set('d', 4)
assert.equal(cache.has('a'), false)
assert.equal(cache.size, 3)
cache.get('b')
cache.set('e', 5)
assert.equal(cache.has('c'), false)
assert.equal(cache.has('b'), true)
assert.deepEqual(cache.keys(), ['d', 'b', 'e'])

// ---- 分页状态机 ----
let state = initialCommentListState()
assert.equal(state.status, 'IDLE')
state = startInitialLoad()
assert.equal(state.status, 'INITIAL_LOADING')
assert.deepEqual(state.items, [])

const page1 = {
  comments: [
    { rpid: '1', mid: 1, uname: 'u1', avatar: '', ctime: 1, message: 'a', like: 0, rcount: 0 },
    { rpid: '2', mid: 2, uname: 'u2', avatar: '', ctime: 2, message: 'b', like: 0, rcount: 0 },
  ],
  pageNum: 1,
  pageSize: 2,
  total: 3,
  hasMore: true,
  nextCursor: 5531,
}
state = applyCommentPageSuccess(state, page1)
assert.equal(state.status, 'READY')
assert.equal(state.items.length, 2)
assert.equal(state.nextCursor, 5531)
assert.equal(canLoadCommentMore(state), true)

// page2 失败：保留已有数据，状态 ERROR，可重试
state = markCommentLoadingMore(state)
assert.equal(state.status, 'LOADING_MORE')
state = applyCommentPageFailure(state)
assert.equal(state.status, 'ERROR')
assert.equal(state.items.length, 2)
assert.equal(canLoadCommentMore(state), true)

// page2 成功：追加 + rpid 去重
state = markCommentLoadingMore(state)
state = applyCommentPageSuccess(state, {
  comments: [
    { rpid: '2', mid: 2, uname: 'u2', avatar: '', ctime: 2, message: 'b', like: 0, rcount: 0 },
    { rpid: '3', mid: 3, uname: 'u3', avatar: '', ctime: 3, message: 'c', like: 0, rcount: 0 },
  ],
  pageNum: 2,
  pageSize: 2,
  total: 3,
  hasMore: false,
  nextCursor: 0,
})
assert.equal(state.status, 'END')
assert.equal(state.nextCursor, 0)
assert.deepEqual(state.items.map(item => item.rpid), ['1', '2', '3'])
assert.equal(canLoadCommentMore(state), false)

// 第一页失败：空列表 + ERROR（UI 展示整区错误 + 重试）
let empty = applyCommentPageFailure(startInitialLoad(20))
assert.equal(empty.status, 'ERROR')
assert.equal(empty.items.length, 0)

// ---- 时间戳切分：规则与 parseTimestampMarkers 一致 ----
const segments = splitTimestampSegments('前奏 01:23 副歌\n?t=372 尾奏 1:02:11', 5_000_000)
const clickable = segments.filter(seg => seg.positionMs !== null)
assert.deepEqual(clickable.map(seg => seg.positionMs), [83_000, 372_000, 3_731_000])
assert.ok(segments.every(seg => typeof seg.text === 'string' && seg.text.length > 0))
assert.equal(splitTimestampSegments('12:60 无效', 4_000_000).filter(seg => seg.positionMs !== null).length, 0)

// ---- 统一评论来源提取：bilibili / netease / qq ----
assert.deepEqual(
  extractCommentSourceIdentity({ id: 'netease:186016', source: 'netease' }),
  { provider: 'netease', key: 'netease:186016', sourceId: '186016', bili: null },
)
assert.deepEqual(
  extractCommentSourceIdentity({ id: 'qq:0039MnYb0qxYhV', source: 'qq' }),
  { provider: 'qq', key: 'qq:0039MnYb0qxYhV', sourceId: '0039MnYb0qxYhV', bili: null },
)
assert.equal(
  extractCommentSourceIdentity({ id: 'bilibili:BV1Q4y1x7x9z', syncPayload: { avid: 999 } })?.provider,
  'bilibili',
)
assert.equal(extractCommentSourceIdentity({ id: 'local:/a.flac', source: 'local' }), null)

// ---- 字符串游标保留 ----
const cursorState = applyCommentPageSuccess(startInitialLoad(20), {
  comments: [{ rpid: '10', mid: 1, uname: 'u', avatar: '', ctime: 1, message: 'hi', like: 0, rcount: 0 }],
  pageNum: 1,
  pageSize: 20,
  total: 100,
  hasMore: true,
  nextCursor: 0,
  cursor: 'normalHot#2',
})
assert.equal(cursorState.cursor, 'normalHot#2')
assert.equal(canLoadCommentMore(cursorState), true)

console.log('source inspector: ok')
