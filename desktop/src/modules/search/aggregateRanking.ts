// Simple, positive-evidence cross-platform aggregate ranking.
// - Never deletes results returned by a platform because the local dictionary didn't recognize them.
// - Prefers original query hits, explicit catalogue/work numbers, years/performers, reliable aliases,
//   multi-variant consensus (capped), and the platform's own original rank.
// - Ignores play count / popularity.
// - Splits confirmed unplayable / non-VIP gated tracks into a collapsible `restricted` list.

import { normalizeCatalogKey } from '../classical/catalogFold.ts'
import type { ExploreClassicalSearchPlan } from '../classical/classicalSearch.ts'
import {
  classifyTrackPlayability,
  hasPaywallFlag,
  playabilitySortOrder,
  type SearchEntitlements,
  type TrackPlayability,
} from './entitlement.ts'

export interface RankableSearchItem {
  id: string
  title: string
  artist: string
  album: string
  source: string
  fee?: number | null
  duration_ms: number
  cover_url: string | null
  play_count?: number | null
  /** Optional extra metadata confirmed by user review for this specific recording only. */
  reviewText?: string
  /** Original 0-based position returned by the platform. */
  platformRank?: number
  /** How many query variants returned this same item (for consensus bonus). */
  variantHits?: number
  /** True when this item was returned directly by the user's pre-expansion original query. */
  fromOriginalQuery?: boolean
}

export interface RankedAggregateResults<T extends RankableSearchItem> {
  items: T[]
  restricted: T[]
}

const CATALOGUE_NUM_RE = /\b(?:op|bwv|kv|k|d|hob|rv|woo|wab|s|hwv|twv|l)\.?\s*(\d+[a-z]?)(?:\s*(?:no|nr)\.?\s*(\d+))?\b/giu
const YEAR_RE = /\b(18\d{2}|19\d{2}|20\d{2})\b/g

function extractCatalogueKeys(text: string): string[] {
  const out = new Set<string>()
  CATALOGUE_NUM_RE.lastIndex = 0
  let m: RegExpExecArray | null
  while ((m = CATALOGUE_NUM_RE.exec(text)) !== null) {
    const base = normalizeCatalogKey(`${m[0]}`)
    if (base) out.add(base)
  }
  return Array.from(out)
}

function extractYears(text: string): string[] {
  const out = new Set<string>()
  YEAR_RE.lastIndex = 0
  let m: RegExpExecArray | null
  while ((m = YEAR_RE.exec(text)) !== null) out.add(m[1])
  return Array.from(out)
}

function splitOriginalTokens(raw: string): string[] {
  return raw
    .trim()
    .split(/[\s,，、；;：:·•/\\|()（）\[\]【】《》「」]+/u)
    .map(normalizeCatalogKey)
    .filter(tok => tok.length >= 2)
}

export function sortItemsByPlayability<T extends { source?: string; fee?: number | null }>(
  items: readonly T[],
  entitlements: SearchEntitlements,
): T[] {
  if (items.length <= 1) return [...items]
  return [...items].sort((a, b) =>
    playabilitySortOrder(a, classifyTrackPlayability(a, entitlements)) -
    playabilitySortOrder(b, classifyTrackPlayability(b, entitlements)),
  )
}

function variantDedupeKey(item: RankableSearchItem): string {
  const source = (item.source || '').toLowerCase()
  return `${source}:${source === 'bilibili' ? item.id : (item.id || '').toLowerCase()}`
}

export function variantRelevanceAdjustment(
  item: Pick<RankableSearchItem, 'title' | 'artist' | 'album'>,
  plan: ExploreClassicalSearchPlan,
): number {
  if (!plan.isClassical || plan.relevanceKeys.length === 0) return 0
  const haystack = normalizeCatalogKey(`${item.title} ${item.artist} ${item.album}`)
  if (!haystack) return 0

  const orig = (plan.original || '').trim()
  const origKey = normalizeCatalogKey(orig)
  const hasOriginalWhole = origKey.length >= 2 && haystack.includes(origKey)
  const origTokens = splitOriginalTokens(orig)
  let matchedOrigTokens = 0
  for (const tok of origTokens) {
    if (haystack.includes(tok)) matchedOrigTokens += 1
  }
  const origTokenBonus =
    Math.min(matchedOrigTokens * 16, 48) +
    (origTokens.length > 1 && matchedOrigTokens === origTokens.length ? 20 : 0)

  const hasComposer = plan.composerKeys.length > 0 && plan.composerKeys.some(k => haystack.includes(k))
  const hasWork = plan.workKeys.length > 0 && plan.workKeys.some(k => haystack.includes(k))
  const hasPerformer = plan.performerKeys.length > 0 && plan.performerKeys.some(k => haystack.includes(k))

  let bonus = Math.max(hasOriginalWhole ? 36 : 0, origTokenBonus)
  if (hasComposer) bonus += 24
  if (hasWork) bonus += 28
  if (hasPerformer) bonus += 24

  // Demote zero-relevance fuzzy recall noise from BOTH primary and expanded queries
  // so genuine classical recordings in expanded variants always outrank unrelated videos.
  if (!hasComposer && !hasWork && !hasPerformer && !hasOriginalWhole && matchedOrigTokens === 0) {
    bonus -= 180
  }
  return bonus
}

/**
 * 合并同一平台下多个扩展检索词的结果：
 * - 按 source:id 去重
 * - 大幅优先用户输入的扩展前原词召回结果，扩展词主要负责补充跨语言漏召回和跨语言共识确认
 * - 跨语言共识分设上限（仅扩展词交叉命中不会反超原词前排高相关结果）
 */
export function mergePlatformVariantResults<T extends RankableSearchItem>(
  variantLists: T[][],
  plan: ExploreClassicalSearchPlan,
  originalVariantIdx = 0,
): T[] {
  const map = new Map<string, {
    item: T
    bestScore: number
    bestRank: number
    hits: number
    fromOriginal: boolean
    hasRelevantHit: boolean
  }>()

  variantLists.forEach((list, variantIdx) => {
    const isOriginal = variantIdx === originalVariantIdx
    const isPrimary = originalVariantIdx >= 0 ? isOriginal : variantIdx === 0
    const baseBonus = isPrimary ? 220 : 90
    const minRankScore = isPrimary ? 100 : 1
    list.forEach((item, rank) => {
      const key = variantDedupeKey(item)
      const relAdj = variantRelevanceAdjustment(item, plan)
      const rankScore = Math.max(minRankScore, baseBonus - rank * 3) + relAdj
      const existing = map.get(key)
      if (existing) {
        existing.hits += 1
        existing.fromOriginal = existing.fromOriginal || isOriginal
        existing.hasRelevantHit = existing.hasRelevantHit || relAdj >= 0
        if (rankScore > existing.bestScore) existing.bestScore = rankScore
        if (rank < existing.bestRank) existing.bestRank = rank
      } else {
        map.set(key, {
          item,
          bestScore: rankScore,
          bestRank: rank,
          hits: 1,
          fromOriginal: isOriginal,
          hasRelevantHit: relAdj >= 0,
        })
      }
    })
  })

  return Array.from(map.values())
    .map(entry => {
      const consensusBonus = !entry.hasRelevantHit || entry.hits <= 1
        ? 0
        : (entry.fromOriginal ? 55 : 24)
      return { ...entry, finalScore: entry.bestScore + consensusBonus }
    })
    .sort((a, b) => b.finalScore - a.finalScore || a.bestRank - b.bestRank)
    .map((entry, idx) => ({
      ...entry.item,
      platformRank: idx,
      variantHits: entry.hits,
      fromOriginalQuery: entry.fromOriginal,
    }))
}

export function scoreAggregateCandidate(
  item: RankableSearchItem,
  plan: ExploreClassicalSearchPlan,
  query: string,
  playability: TrackPlayability = 'playable',
): number {
  const orig = (query || plan.original || '').trim()
  const origKey = normalizeCatalogKey(orig)
  const hayRaw = [
    item.title,
    item.artist,
    item.album,
    item.reviewText ?? '',
  ].filter(Boolean).join(' ')
  const hay = normalizeCatalogKey(hayRaw)

  let score = 0

  // 0. Direct hit from the user's pre-expansion original query (high)
  if (item.fromOriginalQuery) {
    score += 40
  }

  // 1. Original user query match (very high)
  if (origKey.length >= 2 && hay.includes(origKey)) {
    score += 52
  }
  const origTokens = splitOriginalTokens(orig)
  if (origTokens.length > 0) {
    let matchedTokens = 0
    for (const tok of origTokens) {
      if (hay.includes(tok)) matchedTokens += 1
    }
    score += Math.min(matchedTokens * 18, 54)
    if (origTokens.length > 1 && matchedTokens === origTokens.length) {
      score += 18
    }
  }

  // 2. Explicit catalogue / work numbers (very high)
  const catKeys = extractCatalogueKeys(orig)
  if (catKeys.length > 0) {
    let catMatched = 0
    for (const ck of catKeys) {
      if (hay.includes(ck)) catMatched += 1
    }
    score += Math.min(catMatched * 40, 60)
  }

  // 3. Explicit year (high)
  const years = extractYears(orig)
  for (const y of years) {
    if (hayRaw.includes(y)) score += 24
  }

  // 4. Reliable bilingual / alias entity matches (high, positive evidence only)
  if (plan.composerKeys.length > 0 && plan.composerKeys.some(k => hay.includes(k))) {
    score += 20
  }
  if (plan.workKeys.length > 0 && plan.workKeys.some(k => hay.includes(k))) {
    score += 28
  }
  if (plan.performerKeys.length > 0 && plan.performerKeys.some(k => hay.includes(k))) {
    score += 26
  }

  // 5. Consensus across query variants (medium, capped)
  const extraHits = Math.max(0, (item.variantHits ?? 1) - 1)
  score += Math.min(extraHits * 12, 24)

  // 6. Platform's own original search ranking (medium)
  const rank = Math.max(0, item.platformRank ?? 0)
  score += Math.max(0, 18 - rank * 0.6)

  // 7. Demote VIP/paid tracks whose entitlement could not be confirmed below confirmed playable tracks
  if (playability === 'unknown' && hasPaywallFlag(item)) score -= 35

  return score
}

export function rankAggregateResults<T extends RankableSearchItem>(
  candidates: T[],
  plan: ExploreClassicalSearchPlan,
  query: string,
  entitlements: SearchEntitlements,
): RankedAggregateResults<T> {
  const deduped = new Map<string, { item: T; score: number; rank: number; playability: TrackPlayability }>()

  for (const item of candidates) {
    const src = (item.source || '').toLowerCase()
    const key = `${src}:${src === 'bilibili' ? item.id : item.id.toLowerCase()}`
    const playability = classifyTrackPlayability(item, entitlements)
    const score = scoreAggregateCandidate(item, plan, query, playability)
    const rank = item.platformRank ?? Number.MAX_SAFE_INTEGER
    const prev = deduped.get(key)
    if (!prev || score > prev.score || (score === prev.score && rank < prev.rank)) {
      deduped.set(key, { item, score, rank, playability })
    }
  }

  const ordered = Array.from(deduped.values())
    .sort((a, b) =>
      playabilitySortOrder(a.item, a.playability) - playabilitySortOrder(b.item, b.playability) ||
      b.score - a.score ||
      a.rank - b.rank,
    )

  const items: T[] = []
  const restricted: T[] = []
  for (const entry of ordered) {
    if (entry.playability === 'restricted') {
      restricted.push(entry.item)
    } else {
      items.push(entry.item)
    }
  }
  return { items, restricted }
}
