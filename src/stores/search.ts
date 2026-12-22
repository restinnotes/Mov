import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { createLogger } from '@/utils/logger'
import { useClassicalCatalogStore } from './classicalCatalog'

const log = createLogger('search')

export interface SearchResult {
  id: string
  title: string
  artist: string
  album: string
  duration_ms: number
  source: string
  cover_url: string | null
  play_count?: number | null
  synced_lyrics?: string | null
  plain_lyrics?: string | null
  translated_lyrics?: string | null
}

function delay(ms: number): Promise<void> {
  return new Promise(resolve => setTimeout(resolve, ms))
}

function dedupeKey(item: SearchResult): string {
  return `${(item.source || '').toLowerCase()}:${(item.id || '').toLowerCase()}`
}

/**
 * 合并同一平台下多个扩展检索词的结果：
 * - 按 source:id 去重
 * - 多组扩展词同时命中的条目优先（通常是最精准的版本）
 * - 主检索词排名权重略高于扩展词，避免冲掉用户精确搜索的结果
 */
function mergePlatformVariantResults(variantLists: SearchResult[][]): SearchResult[] {
  const map = new Map<string, { item: SearchResult; score: number; bestRank: number }>()
  variantLists.forEach((list, variantIdx) => {
    const baseBonus = variantIdx === 0 ? 120 : 80
    list.forEach((item, rank) => {
      const key = dedupeKey(item)
      const rankScore = Math.max(1, baseBonus - rank * 3)
      const existing = map.get(key)
      if (existing) {
        existing.score += rankScore + 45 // 多语言扩展词交叉命中加分
        existing.bestRank = Math.min(existing.bestRank, rank)
      } else {
        map.set(key, { item, score: rankScore, bestRank: rank })
      }
    })
  })
  return Array.from(map.values())
    .sort((a, b) => b.score - a.score || a.bestRank - b.bestRank)
    .map(entry => entry.item)
}

export const useSearchStore = defineStore('search', () => {
  const results = ref<SearchResult[]>([])
  const isSearching = ref(false)
  const query = ref('')
  const platform = ref('all') // all | aggregate | netease | qq | bilibili | youtube
  const expandedQueries = ref<string[]>([])
  const failed = ref<string[]>([])

  let generation = 0

  async function searchSinglePlatform(
    targetPlatform: string,
    queries: string[],
    gen: number,
  ): Promise<{ ok: boolean; items: SearchResult[] }> {
    if (queries.length === 0) return { ok: true, items: [] }

    // B 站搜索有严格 WBI / -412 频控：最多扩展 1 个互补检索词，且轻度错峰 280ms，扩展失败不影响主检索结果
    if (targetPlatform === 'bilibili') {
      const biliQueries = queries.slice(0, 2)
      let primaryItems: SearchResult[] | null = null
      try {
        const res = await invoke<SearchResult[]>('search', { query: biliQueries[0], platform: 'bilibili' })
        primaryItems = Array.isArray(res) ? res : []
      } catch (err) {
        log.error('search failed:', 'bilibili', err)
        return { ok: false, items: [] }
      }
      if (gen !== generation) return { ok: true, items: primaryItems }
      if (biliQueries.length === 1) return { ok: true, items: primaryItems }

      await delay(280)
      if (gen !== generation) return { ok: true, items: primaryItems }
      try {
        const extra = await invoke<SearchResult[]>('search', { query: biliQueries[1], platform: 'bilibili' })
        if (Array.isArray(extra) && extra.length > 0) {
          return { ok: true, items: mergePlatformVariantResults([primaryItems, extra]) }
        }
      } catch (err) {
        // 扩展词触发风控或超时时静默保留主检索词结果
        log.warn('expanded bilibili search skipped:', biliQueries[1], err)
      }
      return { ok: true, items: primaryItems }
    }

    // 网易云 / YouTube / QQ：最多 3 个扩展检索词异步并发执行，速度最快
    const settled = await Promise.allSettled(
      queries.map(q => invoke<SearchResult[]>('search', { query: q, platform: targetPlatform })),
    )
    if (gen !== generation) return { ok: true, items: [] }

    const lists: SearchResult[][] = []
    let anySucceeded = false
    for (const res of settled) {
      if (res.status === 'fulfilled' && Array.isArray(res.value)) {
        anySucceeded = true
        lists.push(res.value)
      }
    }
    if (!anySucceeded) {
      log.error('search failed:', targetPlatform)
      return { ok: false, items: [] }
    }
    return {
      ok: true,
      items: lists.length === 1 ? lists[0] : mergePlatformVariantResults(lists),
    }
  }

  async function search(q: string, p?: string, sources?: readonly string[]) {
    const g = ++generation
    const trimmed = q.trim()
    if (!trimmed) {
      clear()
      return
    }
    query.value = trimmed
    if (p) platform.value = p
    isSearching.value = true
    failed.value = []

    const classical = useClassicalCatalogStore()
    await classical.ensureLoaded()
    if (g !== generation) return

    const variants = classical.expandExploreQueries(trimmed, 3)
    expandedQueries.value = variants

    const requested = platform.value === 'aggregate'
      ? [...new Set(sources?.length ? sources : ['bilibili', 'netease'])]
      : [platform.value]

    const settled = await Promise.allSettled(
      requested.map(target => searchSinglePlatform(target, variants, g)),
    )
    if (g !== generation) return

    const groups = settled.map((res, idx) => {
      if (res.status === 'fulfilled' && res.value.ok) return res.value.items
      failed.value.push(requested[idx])
      return []
    })

    // 保留各来源内部排序，仅在总列表中交替投影（ExploreView 按来源分组展示）
    const next: SearchResult[] = []
    const maxLen = Math.max(0, ...groups.map(v => v.length))
    for (let i = 0; i < maxLen; i++) {
      for (const group of groups) {
        if (group[i]) next.push(group[i])
      }
    }
    results.value = next
    isSearching.value = false
  }

  function clear() {
    generation++
    results.value = []
    query.value = ''
    expandedQueries.value = []
    failed.value = []
    isSearching.value = false
  }

  return { results, failed, isSearching, query, platform, expandedQueries, search, clear }
})
