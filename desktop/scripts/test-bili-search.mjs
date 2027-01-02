import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { createPinia } from 'pinia'

const stubs = {
  '@tauri-apps/api/core': 'export const invoke = (...args) => globalThis.searchInvoke(...args)',
  '@/utils/logger': 'export const createLogger = () => ({ warn() {}, error() {} })',
  '@/utils/perfMetrics': 'export const emitPerfEvent = () => {}; export const classifySearchErrorOutcome = () => "error"',
  './classicalCatalog': `export const useClassicalCatalogStore = () => ({
    async ensureLoaded() {},
    buildExploreSearchPlan: q => ({
      original: q, composerKeys: [], performerKeys: [], workKeys: [],
      byPlatform: { bilibili: q === '舒伯特' ? [q, 'Schubert'] : [q], netease: [q] },
    }),
  })`,
}
const hooks = registerHooks({
  resolve(specifier, context, next) {
    if (specifier in stubs) return { shortCircuit: true, url: 'data:text/javascript,' + encodeURIComponent(stubs[specifier]) }
    if (specifier.startsWith('@/modules/')) {
      return { shortCircuit: true, url: new URL('../src/' + specifier.slice(2) + '.ts', import.meta.url).href }
    }
    return next(specifier, context)
  },
})
const { useSearchStore } = await import('../src/stores/search.ts')
hooks.deregister()

function page(next_page, ...ids) {
  return { next_page, items: ids.map(id => ({ source: 'bilibili', id })) }
}

test('aggregate search pages only the original Bilibili query and keeps other sources intact', async () => {
  const store = useSearchStore(createPinia())
  const calls = []
  globalThis.searchInvoke = async (cmd, args) => {
    if (cmd === 'get_search_entitlements') {
      calls.push([cmd, args.sources])
      return { qq: 'unknown', netease: 'anonymous' }
    }
    calls.push([cmd, args.query, args.page])
    if (cmd === 'search') return [{ source: 'netease', id: 'song' }]
    if (args.query === 'Schubert') return page(2, 'alt')
    return args.page === 1 ? page(2, 'one') : page(null, 'one', 'alt', 'two', 'two')
  }
  await store.search('舒伯特', 'aggregate')
  const before = store.results.map(item => item.id)
  assert.deepEqual(before, ['one', 'song', 'alt'])
  await Promise.all([store.loadMoreBili(), store.loadMoreBili()])
  await store.loadMoreBili()
  assert.deepEqual(store.results.map(item => item.id), [...before, 'two'])
  assert.equal(store.biliNext, null)
  assert.deepEqual(calls, [
    ['get_search_entitlements', ['bilibili', 'netease']],
    ['search_bilibili_page', '舒伯特', 1], ['search', '舒伯特', undefined],
    ['search_bilibili_page', 'Schubert', 1], ['search_bilibili_page', '舒伯特', 2],
  ])
})

test('a failed request can retry the same page and a late response cannot overwrite a new search', async () => {
  const store = useSearchStore(createPinia())
  const pending = Promise.withResolvers()
  const pages = []
  globalThis.searchInvoke = async (_, args) => {
    pages.push(args.page)
    if (args.page === 1) return page(2, args.query)
    if (pages.length === 2) throw new Error('offline')
    if (args.page === 2) return page(3, 'two')
    return pending.promise
  }
  await store.search('舒伯特 956', 'bilibili')
  await store.loadMoreBili()
  assert.equal(store.biliLoadState, 'error')
  assert.equal(store.results.length, 1)
  await store.loadMoreBili()
  assert.equal(store.biliLoadState, 'idle')
  assert.equal(store.results.length, 2)
  const late = store.loadMoreBili()
  await store.search('舒伯特 960', 'bilibili')
  pending.resolve(page(null, 'late'))
  await late
  assert.deepEqual(pages, [1, 2, 2, 3, 1])
  assert.deepEqual(store.results.map(item => item.id), ['舒伯特 960'])
  assert.equal(store.biliNext.page, 2)
  store.clear()
  assert.equal(store.biliNext, null)
})

test('NetEase albums keep distinct editions, deduplicate IDs and retry the same offset', async () => {
  const store = useSearchStore(createPinia())
  const offsets = []
  globalThis.searchInvoke = async (cmd, args) => {
    assert.equal(cmd, 'search_netease_albums')
    assert.equal(args.query, 'Symphonies')
    offsets.push(args.offset)
    if (offsets.length === 2) throw new Error('offline')
    const ids = args.offset === 0 ? [7, 7, 8] : [8, 9]
    return { items: ids.map(id => ({ id, name: 'Symphonies' })), next_offset: args.offset === 0 ? 3 : null }
  }
  await store.searchAlbums(' Symphonies ')
  assert.deepEqual(store.albums.map(item => item.id), [7, 8])
  await store.loadMoreAlbums()
  assert.equal(store.albumLoadState, 'error')
  assert.equal(store.albumNext, 3)
  await Promise.all([store.loadMoreAlbums(), store.loadMoreAlbums()])
  assert.deepEqual(offsets, [0, 3, 3])
  assert.deepEqual(store.albums.map(item => item.id), [7, 8, 9])
  assert.equal(store.results.length, 0)
  assert.equal(store.albumNext, null)
})

test('switching between NetEase albums and tracks discards late pages from either mode', async () => {
  const store = useSearchStore(createPinia())
  const pending = Promise.withResolvers()
  globalThis.searchInvoke = async (cmd, args) => {
    if (cmd === 'search') return [{ source: 'netease', id: 'song' }]
    if (args.offset) return pending.promise
    return { items: [{ id: 7 }], next_offset: 1 }
  }
  await store.searchAlbums('Beethoven')
  const late = store.loadMoreAlbums()
  await store.search('Beethoven', 'netease')
  pending.resolve({ items: [{ id: 8 }], next_offset: 2 })
  await late
  assert.equal(store.albumNext, null)
  assert.deepEqual(store.albums, [])
  assert.deepEqual(store.results.map(item => item.id), ['song'])
  const songs = store.search('Schubert', 'netease')
  await store.searchAlbums('Schubert')
  await songs
  assert.deepEqual(store.results, [])
  assert.deepEqual(store.albums.map(item => item.id), [7])
})

test('a duplicate page still advances and distinct case-sensitive BV IDs are retained', async () => {
  const store = useSearchStore(createPinia())
  globalThis.searchInvoke = async (_, args) => args.page === 3
    ? page(null, 'bilibili:BV1a')
    : page(args.page + 1, 'bilibili:BV1A')
  await store.search('舒伯特 956', 'bilibili')
  await store.loadMoreBili()
  assert.equal(store.results.length, 1)
  assert.equal(store.biliNext.page, 3)
  await store.loadMoreBili()
  assert.deepEqual(store.results.map(item => item.id), ['bilibili:BV1A', 'bilibili:BV1a'])
  assert.equal(store.biliNext, null)
})

test('aggregate search refreshes membership after login and respects source selection', async () => {
  const store = useSearchStore(createPinia())
  const checks = []
  let netease = 'anonymous'
  globalThis.searchInvoke = async (cmd, args) => {
    if (cmd === 'get_search_entitlements') {
      checks.push([...args.sources])
      return { qq: 'unknown', netease }
    }
    if (cmd === 'search_bilibili_page') return page(null, 'video')
    return [{ source: 'netease', id: 'paid', fee: 1 }]
  }
  await store.search('Bach', 'aggregate', ['netease'])
  assert.deepEqual(store.results, [])
  assert.deepEqual(store.restrictedResults.map(item => item.id), ['paid'])
  netease = 'vip'
  await store.search('Bach', 'aggregate', ['netease'])
  assert.deepEqual(store.results.map(item => item.id), ['paid'])
  assert.deepEqual(store.restrictedResults, [])
  await store.search('Bach', 'aggregate', ['bilibili'])
  assert.deepEqual(store.results.map(item => item.id), ['video'])
  assert.deepEqual(checks, [['netease'], ['netease']])
})

test('single-platform NetEase search places free tracks above VIP tracks when not VIP', async () => {
  const store = useSearchStore(createPinia())
  globalThis.searchInvoke = async (cmd) => {
    if (cmd === 'get_search_entitlements') return { qq: 'unknown', netease: 'none' }
    return [
      { source: 'netease', id: 'vip1', fee: 1 },
      { source: 'netease', id: 'free1', fee: 0 },
      { source: 'netease', id: 'vip2', fee: 1 },
      { source: 'netease', id: 'free2', fee: 8 },
    ]
  }
  await store.search('Cortot', 'netease')
  assert.deepEqual(store.results.map(item => item.id), ['free1', 'free2', 'vip1', 'vip2'])
  assert.deepEqual(store.restrictedResults, [])
})
