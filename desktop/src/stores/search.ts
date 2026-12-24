import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { createLogger } from '@/utils/logger'
import { useClassicalCatalogStore } from './classicalCatalog'
import { normalizeCatalogKey } from '@/modules/classical/catalogFold'
import type { ExploreClassicalSearchPlan } from '@/modules/classical/classicalSearch'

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

function relevanceAdjustment(item: SearchResult, plan: ExploreClassicalSearchPlan, variantIdx: number): number {
  if (!plan.isClassical || plan.relevanceKeys.length === 0) return 0
  const haystack = normalizeCatalogKey(`${item.title} ${item.artist} ${item.album}`)
  if (!haystack) return 0

  let bonus = 0
  const hasComposer = plan.composerKeys.length > 0 && plan.composerKeys.some(k => haystack.includes(k))
  const hasWork = plan.workKeys.length > 0 && plan.workKeys.some(k => haystack.includes(k))
  const hasPerformer = plan.performerKeys.length > 0 && plan.performerKeys.some(k => haystack.includes(k))

  if (hasComposer) bonus += 24
  if (hasWork) bonus += 28
  if (hasPerformer) bonus += 24
  // Expanded variant returned an item matching NONE of composer/work/performer -> gently demote noise
  if (variantIdx > 0 && !hasComposer && !hasWork && !hasPerformer) {
    bonus -= 45
  }
  return bonus
}

/**
 * 合并同一平台下多个扩展检索词的结果：
 * - 按 source:id 去重
 * - 多组扩展词同时命中的条目优先（跨语言共识加分，通常是最精准版本）
 * - 结合古典实体相关性微调，压低扩展词带来的无关噪音
 */
function mergePlatformVariantResults(
  variantLists: SearchResult[][],
  plan: ExploreClassicalSearchPlan,
): SearchResult[] {
  const map = new Map<string, { item: SearchResult; score: number; bestRank: number }>()
  variantLists.forEach((list, variantIdx) => {
    const baseBonus = variantIdx === 0 ? 120 : 88
    list.forEach((item, rank) => {
      const key = dedupeKey(item)
      const rankScore = Math.max(1, baseBonus - rank * 3) + relevanceAdjustment(item, plan, variantIdx)
      const existing = map.get(key)
      if (existing) {
        existing.score += Math.max(10, rankScore) + 45 // 多语言扩展词交叉命中加分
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
    plan: ExploreClassicalSearchPlan,
    gen: number,
  ): Promise<{ ok: boolean; items: SearchResult[] }> {
    const queries =
      targetPlatform === 'bilibili' || targetPlatform === 'netease' || targetPlatform === 'youtube' || targetPlatform === 'qq'
        ? plan.byPlatform[targetPlatform]
        : plan.allVariants.slice(0, 3)

    if (queries.length === 0) return { ok: true, items: [] }

    // B 站搜索有 WBI / -412 频控：最多发 3 条互补检索词（原词 -> 中文俗称 -> 精简外文名），
    // 轻度错峰 260ms 串行执行，任一扩展词触发风控静默保留已召回结果
    if (targetPlatform === 'bilibili') {
      const biliQueries = queries.slice(0, 3)
      const collected: SearchResult[][] = []
      try {
        const res = await invoke<SearchResult[]>('search', { query: biliQueries[0], platform: 'bilibili' })
        collected.push(Array.isArray(res) ? res : [])
      } catch (err) {
        log.error('search failed:', 'bilibili', err)
        return { ok: false, items: [] }
      }
      if (gen !== generation) return { ok: true, items: collected[0] }

      for (let i = 1; i < biliQueries.length; i++) {
        await delay(260)
        if (gen !== generation) break
        try {
          const extra = await invoke<SearchResult[]>('search', { query: biliQueries[i], platform: 'bilibili' })
          if (Array.isArray(extra) && extra.length > 0) {
            collected.push(extra)
          }
        } catch (err) {
          log.warn('expanded bilibili search skipped:', biliQueries[i], err)
          break // 触发风控即停止后续扩展请求
        }
      }
      return {
        ok: true,
        items: collected.length === 1 ? collected[0] : mergePlatformVariantResults(collected, plan),
      }
    }

    // 网易云 / YouTube / QQ：按平台定制的最多 3 个扩展检索词并发执行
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
      items: lists.length === 1 ? lists[0] : mergePlatformVariantResults(lists, plan),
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

    const settled = await Promise.allSettled(
      requested.map(target => searchSinglePlatform(target, plan, g)),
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
