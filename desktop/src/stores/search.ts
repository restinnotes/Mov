import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { createLogger } from '@/utils/logger'
import { useClassicalCatalogStore } from './classicalCatalog'
import { normalizeCatalogKey } from '@/modules/classical/catalogFold'
import type { ExploreClassicalSearchPlan } from '@/modules/classical/classicalSearch'
import {
  UNKNOWN_ENTITLEMENTS,
  type SearchEntitlements,
} from '@/modules/search/entitlement'
import {
  mergePlatformVariantResults,
  rankAggregateResults,
  sortItemsByPlayability,
} from '@/modules/search/aggregateRanking'
import {
  createInitialAvailability,
  isSourceInCooldown,
  recordSearchFailure,
  recordSearchSuccess,
  resetSourceAvailability,
  type SourceAvailabilityRecord,
} from '@/modules/search/sourceAvailability'
import { classifySearchErrorOutcome, emitPerfEvent } from '@/utils/perfMetrics'

const log = createLogger('search')

export interface SearchResult {
  id: string
  title: string
  artist: string
  album: string
  disc?: number
  number?: number
  year?: string
  album_id?: number | null
  artists_meta?: Array<{ id: number; name: string }> | null
  qq_singers?: Array<{ mid: string; name: string }> | null
  fee?: number | null
  duration_ms: number
  source: string
  cover_url: string | null
  play_count?: number | null
  synced_lyrics?: string | null
  plain_lyrics?: string | null
  translated_lyrics?: string | null
  reviewText?: string
  platformRank?: number
  variantHits?: number
  fromOriginalQuery?: boolean
}

interface NeteaseAlbumResult {
  id: number
  name: string
  artist: string
  cover_url: string | null
  track_count: number
  year: number | null
}

interface NeteaseAlbumPage {
  items: NeteaseAlbumResult[]
  next_offset: number | null
}

export interface NeteaseArtistResult {
  id: number
  name: string
  alias: string
  cover_url: string | null
  album_size: number
  music_size: number
}

interface NeteaseArtistPage {
  items: NeteaseArtistResult[]
  next_offset: number | null
}

interface BilibiliSearchPage {
  items: SearchResult[]
  next_page: number | null
}

function fetchBiliPage(query: string, page: number) {
  return invoke<BilibiliSearchPage>('search_bilibili_page', { query, page })
}

function delay(ms: number): Promise<void> {
  return new Promise(resolve => setTimeout(resolve, ms))
}

function dedupeKey(item: SearchResult): string {
  const source = (item.source || '').toLowerCase()
  // BV 号区分大小写。
  return `${source}:${source === 'bilibili' ? item.id : (item.id || '').toLowerCase()}`
}

export const useSearchStore = defineStore('search', () => {
  const results = ref<SearchResult[]>([])
  const restrictedResults = ref<SearchResult[]>([])
  const cooldownSources = ref<string[]>([])
  const availability = ref<Record<string, SourceAvailabilityRecord>>({})
  const entitlements = ref<SearchEntitlements>({ ...UNKNOWN_ENTITLEMENTS })
  const isSearching = ref(false)
  const query = ref('')
  const platform = ref('all') // all | aggregate | netease | qq | bilibili | youtube
  const expandedQueries = ref<string[]>([])
  const failed = ref<string[]>([])
  const pendingSources = ref<string[]>([])
  const completedSources = ref<string[]>([])
  const albums = ref<NeteaseAlbumResult[]>([])
  const albumNext = ref<number | null>(null)
  const albumLoadState = ref<'idle' | 'loading' | 'error'>('idle')
  const artists = ref<NeteaseArtistResult[]>([])
  const artistNext = ref<number | null>(null)
  const artistLoadState = ref<'idle' | 'loading' | 'error'>('idle')
  const biliNext = ref<{ query: string; page: number } | null>(null)
  const biliLoadState = ref<'idle' | 'loading' | 'error'>('idle')

  function ensureAvailability(source: string): SourceAvailabilityRecord {
    return availability.value[source] ?? createInitialAvailability()
  }

  function markSearchOk(source: string) {
    availability.value = {
      ...availability.value,
      [source]: recordSearchSuccess(ensureAvailability(source)),
    }
    cooldownSources.value = cooldownSources.value.filter(s => s !== source)
  }

  function markSearchErr(source: string, err: unknown) {
    const next = recordSearchFailure(ensureAvailability(source), err)
    availability.value = {
      ...availability.value,
      [source]: next,
    }
    if (isSourceInCooldown(next) && !cooldownSources.value.includes(source)) {
      cooldownSources.value = [...cooldownSources.value, source]
    }
  }

  function resetSourceCooldown(source?: string) {
    if (!source) {
      const next: Record<string, SourceAvailabilityRecord> = {}
      for (const [k, rec] of Object.entries(availability.value)) {
        next[k] = resetSourceAvailability(rec)
      }
      availability.value = next
      cooldownSources.value = []
      return
    }
    availability.value = {
      ...availability.value,
      [source]: resetSourceAvailability(ensureAvailability(source)),
    }
    cooldownSources.value = cooldownSources.value.filter(s => s !== source)
  }

  async function refreshEntitlements(force = false, sources?: string[]): Promise<SearchEntitlements> {
    // The backend caches per session. Never reuse a prior search's flags across logins.
    const gen = generation
    entitlements.value = { ...UNKNOWN_ENTITLEMENTS }
    if (sources && !sources.some(s => s === 'qq' || s === 'netease')) return entitlements.value
    try {
      const res = await invoke<SearchEntitlements>('get_search_entitlements', { force, sources })
      if (gen === generation && res && typeof res.qq === 'string' && typeof res.netease === 'string') {
        entitlements.value = res
      }
    } catch (err) {
      log.warn('entitlement check skipped:', err)
    }
    return entitlements.value
  }

  if (typeof window !== 'undefined') {
    window.addEventListener('online', () => resetSourceCooldown())
  }

  let generation = 0

  async function searchArtists(q: string) {
    clear()
    query.value = q.trim()
    if (!query.value) return
    platform.value = 'netease'
    await fetchArtistPage(0)
  }

  async function loadMoreArtists() {
    if (artistNext.value === null || artistLoadState.value === 'loading') return
    await fetchArtistPage(artistNext.value)
  }

  async function fetchArtistPage(offset: number) {
    const gen = generation
    isSearching.value = offset === 0
    artistLoadState.value = 'loading'
    try {
      const page = await invoke<NeteaseArtistPage>('search_netease_artists', { query: query.value, offset })
      if (gen !== generation) return
      const seen = new Set(artists.value.map(a => a.id))
      for (const artist of page.items) {
        if (seen.has(artist.id)) continue
        seen.add(artist.id)
        artists.value.push(artist)
      }
      artistNext.value = page.next_offset
      artistLoadState.value = 'idle'
    } catch (err) {
      if (gen !== generation) return
      log.warn('netease artist search failed:', err)
      if (offset === 0) failed.value = ['netease']
      artistLoadState.value = 'error'
    } finally {
      if (gen === generation) isSearching.value = false
    }
  }

  async function searchAlbums(q: string) {
    clear()
    query.value = q.trim()
    if (!query.value) return
    platform.value = 'netease'
    await fetchAlbumPage(0)
  }

  async function loadMoreAlbums() {
    if (albumNext.value === null || albumLoadState.value === 'loading') return
    await fetchAlbumPage(albumNext.value)
  }

  async function fetchAlbumPage(offset: number) {
    const gen = generation
    isSearching.value = offset === 0
    albumLoadState.value = 'loading'
    try {
      const page = await invoke<NeteaseAlbumPage>('search_netease_albums', { query: query.value, offset })
      if (gen !== generation) return
      const seen = new Set(albums.value.map(album => album.id))
      for (const album of page.items) {
        if (seen.has(album.id)) continue
        seen.add(album.id)
        albums.value.push(album)
      }
      albumNext.value = page.next_offset
      albumLoadState.value = 'idle'
    } catch (err) {
      if (gen !== generation) return
      log.warn('netease album search failed:', err)
      if (offset === 0) failed.value = ['netease']
      albumLoadState.value = 'error'
    } finally {
      if (gen === generation) isSearching.value = false
    }
  }

  async function loadMoreBili() {
    const next = biliNext.value
    if (!next || isSearching.value || biliLoadState.value === 'loading') return
    const gen = generation
    biliLoadState.value = 'loading'
    try {
      const { items, next_page } = await fetchBiliPage(next.query, next.page)
      if (gen !== generation) return
      const seen = new Set(results.value.map(dedupeKey))
      for (const item of items) {
        const key = dedupeKey(item)
        if (seen.has(key)) continue
        seen.add(key)
        results.value.push(item)
      }
      biliNext.value = next_page ? { query: next.query, page: next_page } : null
      biliLoadState.value = 'idle'
    } catch (err) {
      if (gen !== generation) return
      log.warn('bilibili pagination failed:', err)
      biliLoadState.value = 'error'
    }
  }

  async function searchSinglePlatform(
    targetPlatform: string,
    plan: ExploreClassicalSearchPlan,
    gen: number,
    onPreliminary?: (items: SearchResult[]) => void,
  ): Promise<{ ok: boolean; items: SearchResult[]; ttfrReady: boolean; error?: unknown }> {
    const queries =
      targetPlatform === 'bilibili' || targetPlatform === 'netease' || targetPlatform === 'youtube' || targetPlatform === 'qq'
        ? plan.byPlatform[targetPlatform]
        : plan.allVariants.slice(0, 3)

    if (queries.length === 0) return { ok: true, items: [], ttfrReady: false }

    // B 站搜索有 WBI / -412 频控：最多发 3 条互补检索词（原词 -> 中文俗称 -> 精简外文名），
    // P1 优化：首词返回后立即发布首屏可点播结果（不白等 520ms + 2 次串行 RTT），
    // 扩展词继续轻度错峰 260ms 在后台拉取并增量合并，任一扩展词触发风控静默保留已召回结果
    if (targetPlatform === 'bilibili') {
      const biliQueries = queries.slice(0, 3)
      const collected: SearchResult[][] = []
      const origIdx = biliQueries.findIndex(q => normalizeCatalogKey(q) === normalizeCatalogKey(plan.original))
      let emittedPreliminary = false
      try {
        const first = await fetchBiliPage(biliQueries[0], 1)
        if (gen !== generation) return { ok: true, items: [], ttfrReady: false }
        // 与 Android 一致，扩展词只参与首屏合并，后续只翻原检索词。
        biliNext.value = first.next_page ? { query: biliQueries[0], page: first.next_page } : null
        collected.push(first.items)
        if (first.items.length > 0 && biliQueries.length > 1 && onPreliminary) {
          emittedPreliminary = true
          onPreliminary(
            first.items.map((item, idx) => ({
              ...item,
              platformRank: idx,
              variantHits: 1,
              fromOriginalQuery: origIdx === 0,
            })),
          )
        }
      } catch (err) {
        log.error('search failed:', 'bilibili', err)
        return { ok: false, items: [], ttfrReady: false, error: err }
      }
      for (let i = 1; i < biliQueries.length; i++) {
        await delay(260)
        if (gen !== generation) break
        try {
          const extra = await fetchBiliPage(biliQueries[i], 1)
          if (extra.items.length > 0) collected.push(extra.items)
        } catch (err) {
          log.warn('expanded bilibili search skipped:', biliQueries[i], err)
          break // 触发风控即停止后续扩展请求
        }
      }
      return {
        ok: true,
        ttfrReady: emittedPreliminary,
        items: collected.length === 1
          ? collected[0].map((item, idx) => ({ ...item, platformRank: idx, variantHits: 1, fromOriginalQuery: origIdx === 0 }))
          : mergePlatformVariantResults(collected, plan, origIdx),
      }
    }

    // 网易云 / YouTube / QQ：并发执行扩展检索词；首个成功结果到达即先发布首屏，
    // 其余扩展词附带 4s 软超时，避免单条慢扩展词拖死首屏与完成态
    const variantPromises = queries.map((q, idx) =>
      invoke<SearchResult[]>('search', { query: q, platform: targetPlatform }).then(
        items => ({ idx, q, ok: true as const, items }),
        err => ({ idx, q, ok: false as const, err }),
      ),
    )
    let emittedPreliminary = false
    if (queries.length > 1 && onPreliminary) {
      variantPromises[0].then((firstRes) => {
        if (gen !== generation || !firstRes.ok || !Array.isArray(firstRes.items) || firstRes.items.length === 0) return
        emittedPreliminary = true
        const isOrig = normalizeCatalogKey(firstRes.q) === normalizeCatalogKey(plan.original)
        onPreliminary(
          firstRes.items.map((item, idx) => ({
            ...item,
            platformRank: idx,
            variantHits: 1,
            fromOriginalQuery: isOrig,
          })),
        )
      })
    }
    const settled = await Promise.all(
      variantPromises.map((p, idx) =>
        idx === 0
          ? p
          : Promise.race([
              p,
              delay(4000).then(() => ({ idx, q: queries[idx], ok: false as const, err: new Error('variant soft timeout') })),
            ]),
      ),
    )
    if (gen !== generation) return { ok: true, items: [], ttfrReady: emittedPreliminary }

    const lists: SearchResult[][] = []
    const succeededQueries: string[] = []
    let anySucceeded = false
    let firstError: unknown
    settled.forEach((res) => {
      if (res.ok && Array.isArray(res.items)) {
        anySucceeded = true
        lists.push(res.items)
        succeededQueries.push(res.q)
      } else if (!res.ok && firstError === undefined) {
        firstError = res.err
      }
    })
    if (!anySucceeded) {
      log.error('search failed:', targetPlatform, firstError)
      return { ok: false, items: [], ttfrReady: false, error: firstError }
    }
    const origIdx = succeededQueries.findIndex(q => normalizeCatalogKey(q) === normalizeCatalogKey(plan.original))
    return {
      ok: true,
      ttfrReady: emittedPreliminary,
      items: lists.length === 1
        ? lists[0].map((item, idx) => ({ ...item, platformRank: idx, variantHits: 1, fromOriginalQuery: origIdx === 0 }))
        : mergePlatformVariantResults(lists, plan, origIdx),
    }
  }

  async function search(q: string, p?: string, sources?: readonly string[], forceRetrySources?: readonly string[]) {
    clear()
    const g = generation
    const trimmed = q.trim()
    if (!trimmed) return
    query.value = trimmed
    if (p) platform.value = p
    isSearching.value = true
    if (forceRetrySources?.length) {
      for (const s of forceRetrySources) resetSourceCooldown(s)
    } else if (platform.value !== 'aggregate' && platform.value !== 'all') {
      // Explicitly clicking a single platform tab always resets its network cooldown
      resetSourceCooldown(platform.value)
    }

    const searchStartedAt = performance.now()
    const searchMode = platform.value === 'aggregate' ? 'aggregate' : 'single'
    const catalogStartedAt = performance.now()
    const classical = useClassicalCatalogStore()
    await classical.ensureLoaded()
    if (g !== generation) return
    const catalogMs = Math.round(performance.now() - catalogStartedAt)

    const plan = classical.buildExploreSearchPlan(trimmed)
    const requested = platform.value === 'aggregate'
      ? [...new Set(sources?.length ? sources : ['bilibili', 'netease'])]
      : [platform.value]

    // 展示本次实际触发的所有互补检索词（去重）
    const activeQueries: string[] = [trimmed]
    const seenChip = new Set<string>([normalizeCatalogKey(trimmed)])
    for (const target of requested) {
      const list =
        target === 'bilibili' || target === 'netease' || target === 'youtube' || target === 'qq'
          ? plan.byPlatform[target]
          : plan.allVariants.slice(0, 3)
      for (const item of list) {
        const k = normalizeCatalogKey(item)
        if (!seenChip.has(k)) {
          seenChip.add(k)
          activeQueries.push(item)
        }
      }
    }
    expandedQueries.value = activeQueries

    const skippedCooldown = platform.value === 'aggregate'
      ? requested.filter(src => isSourceInCooldown(availability.value[src]))
      : []
    for (const src of skippedCooldown) {
      emitPerfEvent('search_perf', {
        mode: searchMode,
        source: src,
        catalogMs,
        ttfrMs: -1,
        fullMs: 0,
        items: 0,
        expanded: 0,
        outcome: 'cooldown',
      })
    }
    const toFetch = requested.filter(src => !skippedCooldown.includes(src))
    cooldownSources.value = skippedCooldown
    pendingSources.value = [...toFetch]
    completedSources.value = []

    // Start entitlement refresh in parallel for QQ/NetEase (both aggregate and single-platform).
    const needsEntitlements = toFetch.some(s => s === 'qq' || s === 'netease')
    const entPromise = needsEntitlements ? refreshEntitlements(false, toFetch) : Promise.resolve(entitlements.value)

    const bySource = new Map<string, SearchResult[]>()
    const publishAvailableResults = () => {
      if (platform.value === 'aggregate') {
        const merged: SearchResult[] = []
        for (const src of requested) {
          const list = bySource.get(src)
          if (list) merged.push(...list)
        }
        const ranked = rankAggregateResults(merged, plan, trimmed, entitlements.value)
        results.value = ranked.items
        restrictedResults.value = ranked.restricted
      } else {
        const ordered = requested.map(src => bySource.get(src) ?? [])
        const next: SearchResult[] = []
        const maxLen = Math.max(0, ...ordered.map(v => v.length))
        for (let i = 0; i < maxLen; i++) {
          for (const group of ordered) {
            if (group[i]) next.push(group[i])
          }
        }
        results.value = needsEntitlements ? sortItemsByPlayability(next, entitlements.value) : next
        restrictedResults.value = []
      }
    }

    await Promise.allSettled([
      entPromise.then(() => {
        if (g === generation && (results.value.length || restrictedResults.value.length)) {
          publishAvailableResults()
        }
      }),
      ...toFetch.map(async (target) => {
        let targetTtfrMs = -1
        try {
          const res = await searchSinglePlatform(target, plan, g, (preliminaryItems) => {
            if (g !== generation || preliminaryItems.length === 0) return
            if (targetTtfrMs < 0) {
              targetTtfrMs = Math.round(performance.now() - searchStartedAt)
            }
            bySource.set(target, preliminaryItems)
            if (!completedSources.value.includes(target)) {
              completedSources.value = [...completedSources.value, target]
            }
            publishAvailableResults()
            if (platform.value !== 'aggregate') {
              isSearching.value = false
            }
          })
          if (g !== generation) return
          const fullMs = Math.round(performance.now() - searchStartedAt)
          pendingSources.value = pendingSources.value.filter(src => src !== target)
          if (res.ok) {
            markSearchOk(target)
            bySource.set(target, res.items)
            if (res.items.length > 0 && !completedSources.value.includes(target)) {
              completedSources.value = [...completedSources.value, target]
            }
            publishAvailableResults()
            emitPerfEvent('search_perf', {
              mode: searchMode,
              source: target,
              catalogMs,
              ttfrMs: targetTtfrMs >= 0 ? targetTtfrMs : (res.items.length > 0 ? fullMs : -1),
              fullMs,
              items: res.items.length,
              expanded: Math.max(0, (plan.byPlatform[target as 'bilibili' | 'netease' | 'youtube' | 'qq']?.length ?? 1) - 1),
              outcome: res.items.length > 0 ? 'ok' : 'empty',
            })
          } else {
            markSearchErr(target, res.error)
            if (!failed.value.includes(target)) {
              failed.value = [...failed.value, target]
            }
            emitPerfEvent('search_perf', {
              mode: searchMode,
              source: target,
              catalogMs,
              ttfrMs: -1,
              fullMs,
              items: 0,
              expanded: 0,
              outcome: classifySearchErrorOutcome(res.error),
            })
          }
        } catch (err) {
          if (g !== generation) return
          const fullMs = Math.round(performance.now() - searchStartedAt)
          markSearchErr(target, err)
          pendingSources.value = pendingSources.value.filter(src => src !== target)
          if (!failed.value.includes(target)) {
            failed.value = [...failed.value, target]
          }
          emitPerfEvent('search_perf', {
            mode: searchMode,
            source: target,
            catalogMs,
            ttfrMs: -1,
            fullMs,
            items: 0,
            expanded: 0,
            outcome: classifySearchErrorOutcome(err),
          })
        }
      }),
    ])
    if (g !== generation) return
    pendingSources.value = []
    isSearching.value = false
  }

  function clear() {
    generation++
    albums.value = []
    albumNext.value = null
    albumLoadState.value = 'idle'
    artists.value = []
    artistNext.value = null
    artistLoadState.value = 'idle'
    results.value = []
    restrictedResults.value = []
    cooldownSources.value = []
    query.value = ''
    expandedQueries.value = []
    failed.value = []
    pendingSources.value = []
    completedSources.value = []
    isSearching.value = false
    biliNext.value = null
    biliLoadState.value = 'idle'
  }

  return {
    results, restrictedResults, cooldownSources, availability, entitlements,
    refreshEntitlements, resetSourceCooldown,
    failed, pendingSources, completedSources, isSearching, query, platform, expandedQueries, search, clear,
    albums, albumNext, albumLoadState, searchAlbums, loadMoreAlbums,
    artists, artistNext, artistLoadState, searchArtists, loadMoreArtists,
    biliNext, biliLoadState, loadMoreBili,
  }
})
