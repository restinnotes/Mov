import { computed, ref, watch, type Ref } from 'vue'
import { extractPalette, type PaletteResult } from '@/utils/paletteExtractor'
import {
  normalizeCoverUrlForDisplay,
  normalizeProxiedCoverUrl,
  peekCoverImage,
  resolveCoverImage,
} from '@/utils/bilibiliCover'
import { darkenAccentBgForDarkSurface } from '@/modules/playback/nowPlayingVisual'

const PALETTE_SAMPLE_SIZE = 160
const PALETTE_CACHE_LIMIT = 96

export type ShaderColors = [number[], number[], number[], number[], number[]]

export function createDefaultShaderColors(): ShaderColors {
  return [
    [0.07, 0.27, 0.42, 1],
    [0.35, 0.24, 0.20, 1],
    [0.34, 0.12, 0.26, 1],
    [0.17, 0.14, 0.34, 1],
    [0.18, 0.34, 0.36, 1],
  ]
}

const paletteCache = new Map<string, PaletteResult>()

function putCachedPalette(key: string, palette: PaletteResult) {
  paletteCache.delete(key)
  paletteCache.set(key, palette)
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

function loadCoverPalette(src: string): Promise<PaletteResult | null> {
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
        resolve(extractPalette(imageData, 16, true))
      } catch {
        resolve(null)
      }
    }
    img.onerror = () => resolve(null)
    img.src = src
  })
}

export function peekCoverPaletteCached(rawUrl: string): PaletteResult | null {
  const proxiedUrl = normalizeProxiedCoverUrl(rawUrl)
  const displayUrl = proxiedUrl || normalizeCoverUrlForDisplay(rawUrl)
  if (!displayUrl) return null
  const cached = paletteCache.get(displayUrl)
  if (cached) {
    putCachedPalette(displayUrl, cached)
    return cached
  }
  return null
}

const pendingPaletteLoads = new Map<string, Promise<PaletteResult | null>>()

export async function loadCoverPaletteCached(rawUrl: string): Promise<PaletteResult | null> {
  const proxiedUrl = normalizeProxiedCoverUrl(rawUrl)
  const displayUrl = proxiedUrl || normalizeCoverUrlForDisplay(rawUrl)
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
    const palette = await loadCoverPalette(dataSrc)
    if (palette) {
      putCachedPalette(displayUrl, palette)
    }
    return palette
  })().finally(() => {
    pendingPaletteLoads.delete(displayUrl)
  })

  pendingPaletteLoads.set(displayUrl, task)
  return task
}

export function useCoverPalette(rawCoverUrl: Ref<string>) {
  const paletteResult = ref<PaletteResult | null>(null)
  const shaderColors = ref<ShaderColors>(createDefaultShaderColors())
  let requestToken = 0

  const solidAccentBg = computed(() => {
    const bg = paletteResult.value?.accentBg
    if (!bg) return 'var(--mov-base, rgb(22, 22, 22))'
    return darkenAccentBgForDarkSurface(bg)
  })

  function applyPalette(palette: PaletteResult | null) {
    paletteResult.value = palette
    shaderColors.value = palette ? toShaderColors(palette) : createDefaultShaderColors()
  }

  watch(rawCoverUrl, async (rawUrl) => {
    const token = ++requestToken
    if (!rawUrl) {
      applyPalette(null)
      return
    }

    const cached = peekCoverPaletteCached(rawUrl)
    if (cached) {
      applyPalette(cached)
      return
    }

    const palette = await loadCoverPaletteCached(rawUrl)
    if (token !== requestToken) return
    applyPalette(palette)
  }, { immediate: true })

  return {
    paletteResult,
    shaderColors,
    solidAccentBg,
  }
}
