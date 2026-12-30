// Simple, positive-evidence cross-platform aggregate ranking.
// - Never deletes results returned by a platform because the local dictionary didn't recognize them.
// - Prefers original query hits, explicit catalogue/work numbers, years/performers, reliable aliases,
//   multi-variant consensus (capped), and the platform's own original rank.
// - Ignores play count / popularity.
// - Splits confirmed unplayable / non-VIP gated tracks into a collapsible `restricted` list.

import { normalizeCatalogKey } from '../classical/catalogFold.ts'
import type { ExploreClassicalSearchPlan } from '../classical/classicalSearch.ts'
import { classifyTrackPlayability, type SearchEntitlements } from './entitlement.ts'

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
  /** Present on items surfaced directly from locally cached multi-part Bilibili videos. */
  localPart?: {
    bvid: string
    cid: number
    page: number
    parentTitle: string
  }
  /** Optional extra metadata confirmed by user review for this specific recording only. */
  reviewText?: string
  /** Original 0-based position returned by the platform. */
  platformRank?: number
  /** How many query variants returned this same item (for consensus bonus). */
  variantHits?: number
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

export function scoreAggregateCandidate(
  item: RankableSearchItem,
  plan: ExploreClassicalSearchPlan,
  query: string,
): number {
  const orig = (query || plan.original || '').trim()
  const origKey = normalizeCatalogKey(orig)
  const hayRaw = [
    item.title,
    item.artist,
    item.album,
    item.localPart?.parentTitle ?? '',
    item.reviewText ?? '',
  ].filter(Boolean).join(' ')
  const hay = normalizeCatalogKey(hayRaw)

  let score = 0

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

  // 7. Gentle boost for confirmed local multi-part hit
  if (item.localPart) score += 10

  return score
}

export function rankAggregateResults<T extends RankableSearchItem>(
  candidates: T[],
  plan: ExploreClassicalSearchPlan,
  query: string,
  entitlements: SearchEntitlements,
): RankedAggregateResults<T> {
  const deduped = new Map<string, { item: T; score: number; rank: number }>()

  for (const item of candidates) {
    const src = (item.source || '').toLowerCase()
    const partSuffix = item.localPart ? `:cid:${item.localPart.cid}` : ''
    const key = `${src}:${src === 'bilibili' ? item.id : item.id.toLowerCase()}${partSuffix}`
    const score = scoreAggregateCandidate(item, plan, query)
    const rank = item.platformRank ?? Number.MAX_SAFE_INTEGER
    const prev = deduped.get(key)
    if (!prev || score > prev.score || (score === prev.score && rank < prev.rank)) {
      deduped.set(key, { item, score, rank })
    }
  }

  const ordered = Array.from(deduped.values())
    .sort((a, b) => b.score - a.score || a.rank - b.rank)
    .map(e => e.item)

  const items: T[] = []
  const restricted: T[] = []
  for (const item of ordered) {
    if (classifyTrackPlayability(item, entitlements) === 'restricted') {
      restricted.push(item)
    } else {
      items.push(item)
    }
  }
  return { items, restricted }
}
