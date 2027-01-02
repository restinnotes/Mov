import { computed, ref, unref, watch, type Ref } from 'vue'
import { extractPalette, type PaletteResult } from '@/utils/paletteExtractor'
import {
  normalizeCoverUrlForDisplay,
  normalizeProxiedCoverUrl,
  peekCoverImage,
  resolveCoverImage,
} from '@/utils/bilibiliCover'
import { resolveAccentBgForSurface } from '@/modules/playback/nowPlayingVisual'

const PALETTE_SAMPLE_SIZE = 160
const PALETTE_CACHE_LIMIT = 96

export type ShaderColors = [number[], number[], number[], number[], number[]]

interface DualPaletteEntry {
  dark: PaletteResult
  light: PaletteResult
}

export function createDefaultShaderColors(isDark = true): ShaderColors {
  if (!isDark) {
    return [
      [0.91, 0.87, 0.82, 1],
      [0.86, 0.80, 0.74, 1],
      [0.94, 0.91, 0.87, 1],
      [0.96, 0.94, 0.92, 1],
      [0.89, 0.85, 0.80, 1],
    ]
  }
  return [
    [0.07, 0.27, 0.42, 1],
    [0.35, 0.24, 0.20, 1],
    [0.34, 0.12, 0.26, 1],
    [0.17, 0.14, 0.34, 1],
    [0.18, 0.34, 0.36, 1],
  ]
}

const paletteCache = new Map<string, DualPaletteEntry>()

function putCachedPalette(key: string, entry: DualPaletteEntry) {
  paletteCache.delete(key)
  paletteCache.set(key, entry)
  while (paletteCache.size > PALETTE_CACHE_LIMIT) {
    const oldest = paletteCache.keys().next().value
    if (oldest !== undefined) paletteCache.delete(oldest)
    else break
  }
}

function toShaderColors(palette: PaletteResult): ShaderColors {
  return palette.shaderColors.map(
    (c) => [c[0] / 255, c[1] / 255, c[2] / 255, 1],
  ) as ShaderColors
}

function loadCoverDualPalette(src: string): Promise<DualPaletteEntry | null> {
  return new Promise((resolve) => {
    const img = new Image()
    if (!src.startsWith('data:') && !src.startsWith('blob:')) {
      img.crossOrigin = 'anonymous'
    }
    img.referrerPolicy = 'no-referrer'
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = PALETTE_SAMPLE_SIZE
        canvas.height = PALETTE_SAMPLE_SIZE
        const ctx = canvas.getContext('2d', { willReadFrequently: true })
        if (!ctx) {
          resolve(null)
          return
        }
        ctx.drawImage(img, 0, 0, PALETTE_SAMPLE_SIZE, PALETTE_SAMPLE_SIZE)
        const imageData = ctx.getImageData(0, 0, PALETTE_SAMPLE_SIZE, PALETTE_SAMPLE_SIZE)
        resolve({
          dark: extractPalette(imageData, 16, true),
          light: extractPalette(imageData, 16, false),
        })
      } catch {
        resolve(null)
      }
    }
    img.onerror = () => resolve(null)
    img.src = src
  })
}

function resolveDisplayUrl(rawUrl: string): { proxiedUrl: string; displayUrl: string } {
  const proxiedUrl = normalizeProxiedCoverUrl(rawUrl)
  const displayUrl = proxiedUrl || normalizeCoverUrlForDisplay(rawUrl)
  return { proxiedUrl, displayUrl }
}

function peekDualPaletteCached(rawUrl: string): DualPaletteEntry | null {
  const { displayUrl } = resolveDisplayUrl(rawUrl)
  if (!displayUrl) return null
  const cached = paletteCache.get(displayUrl)
  if (cached) {
    putCachedPalette(displayUrl, cached)
    return cached
  }
  return null
}

const pendingPaletteLoads = new Map<string, Promise<DualPaletteEntry | null>>()

async function loadDualPaletteCached(rawUrl: string): Promise<DualPaletteEntry | null> {
  const { proxiedUrl, displayUrl } = resolveDisplayUrl(rawUrl)
  if (!displayUrl) return null

  const cached = paletteCache.get(displayUrl)
  if (cached) {
    putCachedPalette(displayUrl, cached)
    return cached
  }

  const inflight = pendingPaletteLoads.get(displayUrl)
  if (inflight) return inflight

  const task = (async () => {
    let dataSrc = proxiedUrl ? peekCoverImage(proxiedUrl) : ''
    if (proxiedUrl && !dataSrc) {
      try {
        dataSrc = await resolveCoverImage(proxiedUrl)
      } catch {
        dataSrc = displayUrl
      }
    }
    if (!dataSrc) dataSrc = displayUrl
    const entry = await loadCoverDualPalette(dataSrc)
    if (entry) {
      putCachedPalette(displayUrl, entry)
    }
    return entry
  })().finally(() => {
    pendingPaletteLoads.delete(displayUrl)
  })

  pendingPaletteLoads.set(displayUrl, task)
  return task
}

export function peekCoverPaletteCached(rawUrl: string, isDark = true): PaletteResult | null {
  const entry = peekDualPaletteCached(rawUrl)
  return entry ? (isDark ? entry.dark : entry.light) : null
}

export async function loadCoverPaletteCached(rawUrl: string, isDark = true): Promise<PaletteResult | null> {
  const entry = await loadDualPaletteCached(rawUrl)
  return entry ? (isDark ? entry.dark : entry.light) : null
}

export function useCoverPalette(rawCoverUrl: Ref<string>, isDarkRef?: Ref<boolean> | boolean) {
  const dualEntry = ref<DualPaletteEntry | null>(null)
  let requestToken = 0

  const isDark = computed(() => (isDarkRef === undefined ? true : Boolean(unref(isDarkRef))))

  const paletteResult = computed<PaletteResult | null>(() => {
    if (!dualEntry.value) return null
    return isDark.value ? dualEntry.value.dark : dualEntry.value.light
  })

  const shaderColors = computed<ShaderColors>(() =>
    paletteResult.value ? toShaderColors(paletteResult.value) : createDefaultShaderColors(isDark.value),
  )

  const solidAccentBg = computed(() => {
    const bg = paletteResult.value?.accentBg
    if (!bg) return isDark.value ? 'var(--mov-base, rgb(22, 22, 22))' : 'var(--mov-base, rgb(247, 243, 237))'
    return resolveAccentBgForSurface(bg, isDark.value)
  })

  watch(rawCoverUrl, async (rawUrl) => {
    const token = ++requestToken
    if (!rawUrl) {
      dualEntry.value = null
      return
    }

    const cached = peekDualPaletteCached(rawUrl)
    if (cached) {
      dualEntry.value = cached
      return
    }

    const entry = await loadDualPaletteCached(rawUrl)
    if (token !== requestToken) return
    dualEntry.value = entry
  }, { immediate: true })

  return {
    paletteResult,
    shaderColors,
    solidAccentBg,
  }
}
