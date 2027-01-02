// Reactive Desktop Classical Catalog facade mirroring Android ClassicalCatalog.
// - Lazily loads /classical/bootstrap.json once (offline, zero extra network calls).
// - Passively records observed Bilibili video info / pages (exact parity with observedBiliSource).
// - Projects normalized & localized ClassicalDisplayFields for any TrackInfo or raw title.

import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { tr } from '@/i18n/translate'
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
  singleBiliTitleFromEvidence,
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

const MAX_OBSERVED_BILI = 160
const MAX_PERSISTED_BILI_PAGES = 128
const OBSERVED_BILI_STORAGE_KEY = 'mov.observed-bili-pages.v1'
const MAX_CACHE_ENTRIES = 512

// Module-level observed Bili evidence map so non-store helpers (like biliParts.ts) can
// passively record already-fetched video metadata without circular Pinia imports.
const observedBiliMap = new Map<string, ObservedBiliEvidence>()
const evidenceListeners = new Set<() => void>()
export type ObservedBiliDetailListener = (bvid: string, evidence: ObservedBiliEvidence) => void
const observedDetailListeners = new Set<ObservedBiliDetailListener>()

export function registerObservedBiliListener(listener: ObservedBiliDetailListener): () => void {
  observedDetailListeners.add(listener)
  return () => observedDetailListeners.delete(listener)
}

function isPersistableObservedBili(entry: ObservedBiliEvidence | null | undefined): boolean {
  if (!entry || typeof entry.bvid !== 'string' || !Array.isArray(entry.pages)) return false
  if (entry.pages.length > 1) return true
  return entry.pages.length === 1 && Boolean(entry.title?.trim())
}

try {
  const raw = localStorage.getItem(OBSERVED_BILI_STORAGE_KEY)
  if (raw) {
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed)) {
      for (const entry of parsed.slice(-MAX_PERSISTED_BILI_PAGES)) {
        if (isPersistableObservedBili(entry)) {
          observedBiliMap.set(entry.bvid, entry)
        }
      }
    }
  }
} catch { /* Leave damaged storage untouched. */ }

function persistObservedBiliPages() {
  try {
    const persistable = Array.from(observedBiliMap.values())
      .filter(isPersistableObservedBili)
      .slice(-MAX_PERSISTED_BILI_PAGES)
      .map(entry => ({
        bvid: entry.bvid,
        ...(entry.aid ? { aid: entry.aid } : {}),
        ...(entry.title ? { title: entry.title } : {}),
        ...(entry.uploader ? { uploader: entry.uploader } : {}),
        pages: entry.pages,
      }))
    localStorage.setItem(OBSERVED_BILI_STORAGE_KEY, JSON.stringify(persistable))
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
  if (isPersistableObservedBili(next)) {
    persistObservedBiliPages()
  }
  for (const fn of evidenceListeners) fn()
  for (const fn of observedDetailListeners) {
    try { fn(canonical, next) } catch { /* ignore */ }
  }
}

export function observeBiliSourceInfo(info: {
  bvid?: string | null
  avid?: number | null
  title?: string | null
  owner?: string | null
  desc?: string | null
  pages?: BiliVideoPageItem[]
}): void {
  if (!info.bvid) return
  const normalizedPages = info.pages?.length
    ? info.pages.map(p => ({
      page: p.page,
      cid: p.cid,
      part: (p.originalPart || '').trim() || p.part,
      duration: p.duration,
    }))
    : undefined
  touchObserved(info.bvid, prev => ({
    bvid: canonicalBilibiliBvid(info.bvid!) || info.bvid!,
    aid: info.avid || prev?.aid,
    title: info.title?.trim() || prev?.title,
    uploader: info.owner?.trim() || prev?.uploader,
    description: info.desc ?? prev?.description,
    pages: normalizedPages ?? prev?.pages,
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
    pages: pages.map(p => ({
      page: p.page,
      cid: p.cid,
      part: (p.originalPart || '').trim() || p.part,
      duration: p.duration,
    })),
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
    if (readReview().revision !== next.revision - 1) throw Error(tr('review.revision_changed', 'Review history has changed; please refresh and retry'))
    localStorage.setItem(storageKey, JSON.stringify(next))
    review.value = next
    bumpGeneration()
  }

  function setDemoReviewEntries(entries: ReviewState['entries']) {
    review.value = { revision: 0, entries }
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

  function singleBiliTitleForTrack(track: TrackInfo | null | undefined): string | null {
    void evidenceGeneration.value
    if (!track) return null
    const bvid = extractTrackBvid(track)
    if (!bvid) return null
    return singleBiliTitleFromEvidence(track, getObservedBiliEvidence(bvid))
  }

  function displayTitleForTrack(track: TrackInfo | null | undefined): string {
    if (!track) return ''
    const repaired = singleBiliTitleForTrack(track)
    if (repaired) return repaired
    const raw = (track.title || '').trim()
    const album = typeof track.album === 'string' ? track.album : ''
    const parts = album.split('|')
    if (
      parts.length >= 5
      && parts[0].trim().toLowerCase() === 'bilibili'
      && (!parts[1].trim() || parts[1].trim() === '0')
      && /^\d+$/.test(parts[parts.length - 1].trim())
    ) {
      const rootCid = parts[parts.length - 1].trim()
      if (raw.endsWith(`|${rootCid}`)) {
        return raw.slice(0, -(rootCid.length + 1)).trim()
      }
    }
    return raw
  }

  /**
   * Foreground display helper: faithfully preserves the original track title without rewriting,
   * while repairing legacy single-P Bilibili rows whose stored title is the raw pagelist filename.
   * Background recognition (`recognizeTrack`, `rawDisplayForTrack`, `matchesQuery`) remains active
   * for smart playlists, listening stats, cross-version aggregation, and multilingual search.
   */
  function displayForTrack(
    track: TrackInfo | null | undefined,
    _opts?: { description?: string; language?: ClassicalMetadataLanguage },
  ): ClassicalDisplayFields {
    if (!track) return originalDisplayFields('')
    return originalDisplayFields(displayTitleForTrack(track))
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

  return {
    review,
    saveReview,
    setDemoReviewEntries,
    compiled,
    loading,
    evidenceGeneration,
    language,
    ensureLoaded,
    recognizeTrack,
    rawDisplayForTrack,
    singleBiliTitleForTrack,
    displayTitleForTrack,
    displayForTrack,
    displayForTitle,
    matchesQuery,
    matchesText,
    expandExploreQueries,
    buildExploreSearchPlan,
    clearObservedBiliPages,
    observeBiliSourceInfo,
    observeBiliVideoPages,
    getObservedBiliEvidence,
  }
})
