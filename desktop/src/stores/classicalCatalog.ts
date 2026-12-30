// Reactive Desktop Classical Catalog facade mirroring Android ClassicalCatalog.
// - Lazily loads /classical/bootstrap.json once (offline, zero extra network calls).
// - Passively records observed Bilibili video info / pages (exact parity with observedBiliSource).
// - Projects normalized & localized ClassicalDisplayFields for any TrackInfo or raw title.

import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import type { TrackInfo } from './player'
import { useSettingsStore } from './settings'
import { applyEdits, emptyReview, type ReviewState } from '@/modules/classical/review'
import { canonicalBilibiliBvid } from '@/modules/markers/domain'
import { extractTrackBvid, registerBiliPagesObserver, type BiliVideoPageItem } from '@/modules/playback/biliParts'
import {
  loadClassicalBootstrapCatalog,
  loadClassicalFullCatalog,
  type CompiledClassicalCatalog,
} from '@/modules/classical/smartPlaylists'
import {
  basicSourceFromTrack,
  type ObservedBiliEvidence,
} from '@/modules/classical/recognitionEngine'
import { ClassicalDisplayNormalizer } from '@/modules/classical/displayNormalizer'
import {
  buildExploreClassicalSearchPlan,
  expandExploreClassicalQueries,
  compileTrackQuery,
  trackSearchText,
  type ExploreClassicalSearchPlan,
  type ExploreSearchPlatform,
} from '@/modules/classical/classicalSearch'
import type {
  ClassicalDisplayFields,
  ClassicalMetadataLanguage,
  RecordingRecognition,
} from '@/modules/classical/types'

const MAX_OBSERVED_BILI = 96
const MAX_PERSISTED_BILI_PAGES = 64
const OBSERVED_BILI_STORAGE_KEY = 'mov.observed-bili-pages.v1'
const MAX_CACHE_ENTRIES = 512

// Module-level observed Bili evidence map so non-store helpers (like biliParts.ts) can
// passively record already-fetched video metadata without circular Pinia imports.
const observedBiliMap = new Map<string, ObservedBiliEvidence>()
const evidenceListeners = new Set<() => void>()

try {
  const raw = localStorage.getItem(OBSERVED_BILI_STORAGE_KEY)
  if (raw) {
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed)) {
      for (const entry of parsed.slice(-MAX_PERSISTED_BILI_PAGES)) {
        if (entry && typeof entry.bvid === 'string' && Array.isArray(entry.pages) && entry.pages.length > 1) {
          observedBiliMap.set(entry.bvid, entry)
        }
      }
    }
  }
} catch { /* Leave damaged storage untouched. */ }

function persistObservedBiliPages() {
  try {
    const multiPart = Array.from(observedBiliMap.values())
      .filter(e => e.pages && e.pages.length > 1)
      .slice(-MAX_PERSISTED_BILI_PAGES)
    localStorage.setItem(OBSERVED_BILI_STORAGE_KEY, JSON.stringify(multiPart))
  } catch { /* Storage quota exceeded or unavailable; keep in-memory cache intact. */ }
}

export function clearObservedBiliPages(): void {
  observedBiliMap.clear()
  try { localStorage.removeItem(OBSERVED_BILI_STORAGE_KEY) } catch { /* ignore */ }
  for (const fn of evidenceListeners) fn()
}

function touchObserved(bvid: string, updater: (prev?: ObservedBiliEvidence) => ObservedBiliEvidence): void {
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical) return
  const prev = observedBiliMap.get(canonical)
  const next = updater(prev)
  const prevJson = prev ? JSON.stringify(prev) : ''
  const nextJson = JSON.stringify(next)
  if (prevJson === nextJson) return
  observedBiliMap.delete(canonical)
  observedBiliMap.set(canonical, next)
  if (observedBiliMap.size > MAX_OBSERVED_BILI) {
    const oldest = observedBiliMap.keys().next().value
    if (oldest) observedBiliMap.delete(oldest)
  }
  if (next.pages && next.pages.length > 1) {
    persistObservedBiliPages()
  }
  for (const fn of evidenceListeners) fn()
}

export function observeBiliSourceInfo(info: {
  bvid?: string | null
  avid?: number | null
  title?: string | null
  owner?: string | null
  desc?: string | null
}): void {
  if (!info.bvid) return
  touchObserved(info.bvid, prev => ({
    bvid: canonicalBilibiliBvid(info.bvid!) || info.bvid!,
    aid: info.avid || prev?.aid,
    title: info.title?.trim() || prev?.title,
    uploader: info.owner?.trim() || prev?.uploader,
    description: info.desc ?? prev?.description,
    pages: prev?.pages,
  }))
}

export function observeBiliVideoPages(bvid: string, pages: BiliVideoPageItem[]): void {
  if (!bvid || !pages.length) return
  touchObserved(bvid, prev => ({
    bvid: canonicalBilibiliBvid(bvid) || bvid,
    aid: prev?.aid,
    title: prev?.title,
    uploader: prev?.uploader,
    description: prev?.description,
    pages: pages.map(p => ({ page: p.page, cid: p.cid, part: p.part, duration: p.duration })),
  }))
}

registerBiliPagesObserver(observeBiliVideoPages)

export function getObservedBiliEvidence(bvid?: string | null): ObservedBiliEvidence | null {
  if (!bvid) return null
  const canonical = canonicalBilibiliBvid(bvid)
  if (!canonical) return null
  return observedBiliMap.get(canonical) ?? null
}

export const useClassicalCatalogStore = defineStore('classicalCatalog', () => {
  const settings = useSettingsStore()
  const compiled = shallowRef<CompiledClassicalCatalog | null>(null)
  const loading = ref(false)
  const evidenceGeneration = ref(0)
  const storageKey = 'mov.classical.review.v1'
  const review = shallowRef<ReviewState>(emptyReview())
  function readReview(): ReviewState {
    const data = localStorage.getItem(storageKey)
    return data ? JSON.parse(data) : emptyReview()
  }
  try { review.value = readReview() } catch { /* Leave damaged storage untouched. */ }

  function saveReview(next: ReviewState) {
    if (readReview().revision !== next.revision - 1) throw Error('整理记录已变化，请刷新后重试')
    localStorage.setItem(storageKey, JSON.stringify(next))
    review.value = next
    bumpGeneration()
  }

  const recognitionCache = new Map<string, RecordingRecognition>()
  const displayCache = new Map<string, ClassicalDisplayFields>()

  const language = computed<ClassicalMetadataLanguage>(() => settings.classicalMetadataLanguage || 'en')

  function bumpGeneration() {
    recognitionCache.clear()
    displayCache.clear()
    evidenceGeneration.value += 1
  }

  evidenceListeners.add(bumpGeneration)

  let fullCatalogStarted = false
  let fullReady: Promise<void> | undefined

  function startFullCatalogUpgrade(bootstrapRaw?: CompiledClassicalCatalog['raw']) {
    if (fullCatalogStarted || compiled.value?.isFull) return
    fullCatalogStarted = true
    fullReady = loadClassicalFullCatalog(bootstrapRaw).then(full => {
      if (full) {
        full.engine.review = r => applyEdits(r, review.value.entries[r.source.id], full.dictionary)
        compiled.value = full
        bumpGeneration()
      }
    })
  }

  // Opening the home screen only needs original titles. Load the full dictionary
  // for search, statistics and smart playlists, not on store construction.
  const bootstrap = loadClassicalBootstrapCatalog().then(result => {
    if (result && !compiled.value) {
      compiled.value = result
      bumpGeneration()
    }
    return result
  })
  async function ensureLoaded() {
    loading.value = true
    const seed = await bootstrap
    startFullCatalogUpgrade(seed?.raw)
    await fullReady
    loading.value = false
    return compiled.value
  }

  function cacheSet<V>(map: Map<string, V>, key: string, val: V) {
    if (map.size >= MAX_CACHE_ENTRIES) {
      const oldest = map.keys().next().value
      if (oldest) map.delete(oldest)
    }
    map.set(key, val)
  }

  function recognizeTrack(track: TrackInfo | null | undefined, description = ''): RecordingRecognition | null {
    // Establish reactive dependencies so Vue computeds re-run when catalog or evidence updates.
    void evidenceGeneration.value
    const cat = compiled.value
    if (!track || !cat) return null
    const bvid = extractTrackBvid(track)
    const observed = bvid ? getObservedBiliEvidence(bvid) : null
    const source = basicSourceFromTrack(track, description, observed)
    const cacheKey = `${source.id}|${source.partTitle}|${source.parentTitle}|${source.partCatalogue}|${source.artistCredit}|${source.description.slice(0, 64)}`
    const hit = recognitionCache.get(cacheKey)
    if (hit) return hit
    const rec = cat.engine.recognize(source)
    cacheSet(recognitionCache, cacheKey, rec)
    return rec
  }

  function rawDisplayForTrack(track: TrackInfo | null | undefined, description = ''): ClassicalDisplayFields | null {
    void evidenceGeneration.value
    if (!track) return null
    const bvid = extractTrackBvid(track)
    const observed = bvid ? getObservedBiliEvidence(bvid) : null
    const source = basicSourceFromTrack(track, description, observed)
    const cacheKey = `${compiled.value ? 'c' : 'n'}|${source.id}|${source.partTitle}|${source.parentTitle}|${source.partCatalogue}|${source.artistCredit}`
    const hit = displayCache.get(cacheKey)
    if (hit) return hit

    const rec = recognizeTrack(track, description)
    const fields = rec
      ? ClassicalDisplayNormalizer.normalizeMatchingSource(source.partTitle || track.title, rec)
      : ClassicalDisplayNormalizer.normalize(source.partTitle || track.title, null, source.parentTitle || null)
    cacheSet(displayCache, cacheKey, fields)
    return fields
  }

  function originalDisplayFields(rawTitle: string): ClassicalDisplayFields {
    const clean = (rawTitle || '').trim()
    return {
      headline: clean,
      catalogue: null,
      performer: null,
      recordingDate: null,
      movementNote: null,
      rawTitle: clean,
      level: 'ORIGINAL',
      composer: null,
      note: null,
    }
  }

  /**
   * Foreground display helper: faithfully preserves the original track title without rewriting.
   * Background recognition (`recognizeTrack`, `rawDisplayForTrack`, `matchesQuery`) remains active
   * for smart playlists, listening stats, cross-version aggregation, and multilingual search.
   */
  function displayForTrack(
    track: TrackInfo | null | undefined,
    _opts?: { description?: string; language?: ClassicalMetadataLanguage },
  ): ClassicalDisplayFields {
    if (!track) return originalDisplayFields('')
    return originalDisplayFields(track.title || '')
  }

  /**
   * Foreground display helper for raw titles (feed items, search results, Bili parts).
   */
  function displayForTitle(
    rawTitle: string,
    _opts?: {
      parentTitle?: string | null
      partIndex?: number | null
      partCatalogue?: string
      description?: string
      artistCredit?: string
      language?: ClassicalMetadataLanguage
    },
  ): ClassicalDisplayFields {
    return originalDisplayFields(rawTitle)
  }

  // Weak keys release search text with the list. One input compiles once even
  // when the list is longer than the bounded recognition/display caches.
  const searchTexts = new WeakMap<TrackInfo, { signature: string; text: string }>()
  let lastPlan: { query: string; catalog: typeof compiled.value; match: (text: string) => boolean } | undefined
  function queryMatcher(query: string) {
    if (!fullCatalogStarted && !loading.value) void ensureLoaded()
    const catalog = compiled.value
    if (!lastPlan || lastPlan.query !== query || lastPlan.catalog !== catalog) {
      lastPlan = { query, catalog, match: compileTrackQuery(query, catalog) }
    }
    return lastPlan.match
  }

  function matchesQuery(
    query: string,
    track: TrackInfo | null | undefined,
    extraTexts: Array<string | null | undefined> = [],
  ): boolean {
    if (!query.trim()) return true
    if (!track) return false
    const match = queryMatcher(query)
    const p = track.syncPayload
    const signature = JSON.stringify([evidenceGeneration.value, track.id, track.source, track.title,
      track.album, track.artist, p?.album, p?.submissionTitle, p?.page, p?.partNumber,
      p?.bvid, p?.audioId, p?.audio_id, p?.avid, p?.aid, p?.cid, p?.subAudioId, p?.sub_audio_id, ...extraTexts])
    const cached = searchTexts.get(track)
    if (cached?.signature === signature) return match(cached.text)
    const text = trackSearchText(track, rawDisplayForTrack(track), extraTexts)
    searchTexts.set(track, { signature, text })
    return match(text)
  }

  function matchesText(
    query: string,
    texts: Array<string | null | undefined>,
  ): boolean {
    if (!query.trim()) return true
    const dummyTrack: TrackInfo = {
      id: '',
      title: texts.filter(Boolean).join(' '),
      artist: '',
      album: '',
      durationMs: 0,
      coverUrl: '',
      audioUrl: '',
    }
    return queryMatcher(query)(trackSearchText(dummyTrack, null, texts))
  }

  function expandExploreQueries(
    query: string,
    maxQueries = 3,
    platform?: ExploreSearchPlatform,
  ): string[] {
    return expandExploreClassicalQueries(query, compiled.value, maxQueries, platform)
  }

  function buildExploreSearchPlan(query: string): ExploreClassicalSearchPlan {
    return buildExploreClassicalSearchPlan(query, compiled.value)
  }

  function reviewTextForSourceId(sourceId: string): string {
    const entry = review.value.entries[sourceId]
    if (!entry) return ''
    const dict = compiled.value?.dictionary
    const parts: string[] = []
    if (Array.isArray(entry.p)) {
      for (const id of entry.p) {
        if (id.startsWith('review:')) parts.push(id.slice(7))
        else {
          const p = dict?.performer(id)
          if (p) parts.push(p.name)
        }
      }
    }
    if (Array.isArray(entry.c)) {
      for (const id of entry.c) {
        if (id.startsWith('review:')) parts.push(id.slice(7))
        else {
          const c = dict?.composer(id)
          if (c) parts.push(c.name)
        }
      }
    }
    if (Array.isArray(entry.w)) {
      for (const id of entry.w) {
        const w = dict?.work(id)
        if (w) parts.push(w.name)
      }
    }
    return parts.join(' ')
  }

  function searchObservedBiliParts(query: string, limit = 12): Array<{
    bvid: string
    cid: number
    page: number
    partTitle: string
    parentTitle: string
    uploader: string
    durationMs: number
    reviewText: string
  }> {
    const trimmed = query.trim()
    if (!trimmed) return []
    const match = queryMatcher(trimmed)
    const out: Array<{
      bvid: string
      cid: number
      page: number
      partTitle: string
      parentTitle: string
      uploader: string
      durationMs: number
      reviewText: string
    }> = []
    for (const ev of observedBiliMap.values()) {
      const pages = ev.pages
      if (!pages || pages.length <= 1) continue
      const parentTitle = ev.title || ev.bvid
      const uploader = ev.uploader || 'Bilibili'
      for (const p of pages) {
        const partTitle = (p.part || '').trim()
        if (!partTitle) continue
        const sourceId = `bilibili:${ev.bvid}:${p.cid}`
        const reviewText = reviewTextForSourceId(sourceId)
        const text = trackSearchText(
          {
            id: `bilibili:${ev.bvid}`,
            title: partTitle,
            artist: uploader,
            album: `Bilibili|${p.cid}|${ev.bvid}|${parentTitle}`,
            durationMs: (p.duration || 0) * 1000,
            coverUrl: '',
            audioUrl: '',
            source: 'bilibili',
          },
          null,
          [parentTitle, reviewText],
        )
        if (match(text)) {
          out.push({
            bvid: ev.bvid,
            cid: p.cid,
            page: p.page,
            partTitle,
            parentTitle,
            uploader,
            durationMs: (p.duration || 0) * 1000,
            reviewText,
          })
          if (out.length >= limit) return out
        }
      }
    }
    return out
  }

  return {
    review,
    saveReview,
    compiled,
    loading,
    evidenceGeneration,
    language,
    ensureLoaded,
    recognizeTrack,
    rawDisplayForTrack,
    displayForTrack,
    displayForTitle,
    matchesQuery,
    matchesText,
    expandExploreQueries,
    buildExploreSearchPlan,
    searchObservedBiliParts,
    clearObservedBiliPages,
    observeBiliSourceInfo,
    observeBiliVideoPages,
    getObservedBiliEvidence,
  }
})
