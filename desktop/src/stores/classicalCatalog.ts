// Reactive Desktop Classical Catalog facade mirroring Android ClassicalCatalog.
// - Lazily loads /classical/bootstrap.json once (offline, zero extra network calls).
// - Passively records observed Bilibili video info / pages (exact parity with observedBiliSource).
// - Projects normalized & localized ClassicalDisplayFields for any TrackInfo or raw title.

import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import type { TrackInfo } from './player'
import { useSettingsStore } from './settings'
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
  expandExploreClassicalQueries,
  matchesClassicalTrackQuery,
} from '@/modules/classical/classicalSearch'
import type {
  ClassicalDisplayFields,
  ClassicalMetadataLanguage,
  RecordingRecognition,
} from '@/modules/classical/types'

const MAX_OBSERVED_BILI = 96
const MAX_CACHE_ENTRIES = 512

// Module-level observed Bili evidence map so non-store helpers (like biliParts.ts) can
// passively record already-fetched video metadata without circular Pinia imports.
const observedBiliMap = new Map<string, ObservedBiliEvidence>()
const evidenceListeners = new Set<() => void>()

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

  function startFullCatalogUpgrade(bootstrapRaw?: CompiledClassicalCatalog['raw']) {
    if (fullCatalogStarted || compiled.value?.isFull) return
    fullCatalogStarted = true
    void loadClassicalFullCatalog(bootstrapRaw).then(full => {
      if (full) {
        compiled.value = full
        bumpGeneration()
      }
    })
  }

  function ensureLoaded(): Promise<CompiledClassicalCatalog | null> {
    if (compiled.value) {
      startFullCatalogUpgrade(compiled.value.raw)
      return Promise.resolve(compiled.value)
    }
    loading.value = true
    return loadClassicalBootstrapCatalog().then(result => {
      loading.value = false
      if (result && !compiled.value) {
        compiled.value = result
        bumpGeneration()
      }
      startFullCatalogUpgrade(result?.raw)
      return result
    })
  }

  // Trigger lazy load on store creation (non-blocking, local static asset).
  void ensureLoaded()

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

  /**
   * Normalized & localized ClassicalDisplayFields for a TrackInfo.
   * Reactively updates when bootstrap.json finishes loading, Bili evidence arrives,
   * or the user switches Classical Metadata Language (EN/ZH).
   */
  function displayForTrack(
    track: TrackInfo | null | undefined,
    opts?: { description?: string; language?: ClassicalMetadataLanguage },
  ): ClassicalDisplayFields {
    if (!track) {
      return {
        headline: '',
        catalogue: null,
        performer: null,
        recordingDate: null,
        movementNote: null,
        rawTitle: '',
        level: 'ORIGINAL',
        composer: null,
        note: null,
      }
    }
    const raw = rawDisplayForTrack(track, opts?.description || '')!
    return ClassicalDisplayNormalizer.localized(raw, opts?.language ?? language.value)
  }

  /**
   * Normalized & localized ClassicalDisplayFields for a raw title (e.g. feed item, search result, or Bili part).
   */
  function displayForTitle(
    rawTitle: string,
    opts?: {
      parentTitle?: string | null
      partIndex?: number | null
      partCatalogue?: string
      description?: string
      artistCredit?: string
      language?: ClassicalMetadataLanguage
    },
  ): ClassicalDisplayFields {
    void evidenceGeneration.value
    const cat = compiled.value
    const parent = opts?.parentTitle ?? ''
    const partCat = opts?.partCatalogue ?? ''
    const desc = opts?.description ?? ''
    const artistCredit = opts?.artistCredit ?? ''
    const cacheKey = `t|${cat ? 'c' : 'n'}|${rawTitle}|${parent}|${opts?.partIndex ?? ''}|${partCat}|${artistCredit}`
    let raw = displayCache.get(cacheKey)
    if (!raw) {
      if (cat) {
        const rec = cat.engine.recognize({
          id: `title:${rawTitle}`,
          groupId: `title:${parent || rawTitle}`,
          parentTitle: parent,
          partTitle: rawTitle,
          uploader: '',
          description: desc,
          artistCredit,
          partIndex: opts?.partIndex ?? null,
          partCatalogue: partCat,
        })
        raw = ClassicalDisplayNormalizer.normalizeMatchingSource(rawTitle, rec)
      } else {
        raw = ClassicalDisplayNormalizer.normalize(rawTitle, null, parent || null)
      }
      cacheSet(displayCache, cacheKey, raw)
    }
    return ClassicalDisplayNormalizer.localized(raw, opts?.language ?? language.value)
  }

  function matchesQuery(
    query: string,
    track: TrackInfo | null | undefined,
    extraTexts: Array<string | null | undefined> = [],
  ): boolean {
    if (!query.trim()) return true
    if (!track) return false
    const display = rawDisplayForTrack(track)
    return matchesClassicalTrackQuery(query, track, display, compiled.value, extraTexts)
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
    return matchesClassicalTrackQuery(query, dummyTrack, null, compiled.value, texts)
  }

  function expandExploreQueries(query: string, maxQueries = 3): string[] {
    return expandExploreClassicalQueries(query, compiled.value, maxQueries)
  }

  return {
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
    observeBiliSourceInfo,
    observeBiliVideoPages,
    getObservedBiliEvidence,
  }
})
