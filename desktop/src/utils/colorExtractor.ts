// 动态取色编排器（对齐 Android CoverArtColorCache + MaterialKolor TonalSpot）
//
// - 采样 96×96 + 64 项 LRU 缓存（对齐 Android CoverArtColorCache）
// - 种子提取顺序对齐 Android Palette：vibrant -> muted -> dominant -> 中性灰 (#808080)
// - 黑白/低饱和古典老录音封面保持克制中性色，避免拉出偏红/泥褐的高饱和色偏
// - 一次性输出完整 M3 角色（含 secondary/tertiary/surface-variant/outline），不残留硬编码紫色

import { createLogger } from '@/utils/logger'
import {
  resolveCoverImage,
  peekCoverImage,
  normalizeProxiedCoverUrl,
  normalizeCoverUrlForDisplay,
} from '@/utils/bilibiliCover'
import { applyThemeVars, clearDynamicThemeColor, beginSmoothThemeTransition } from '@/utils/themeColor'

const log = createLogger('dynamic-color')

type RGB = [number, number, number]

// 采样尺寸与 LRU 容量对齐 Android CoverArtColorCache（持久化 256 条种子，重启零 IPC/零解码）
const SAMPLE_SIZE = 96
const SEED_CACHE_LIMIT = 256
const SEED_CACHE_STORAGE_KEY = 'mov.cover-seed-cache.v1'
const NEUTRAL_FALLBACK_SEED: RGB = [128, 128, 128]
const seedCache = new Map<string, RGB>()
let seedPersistTimer: ReturnType<typeof setTimeout> | null = null

function hydrateSeedCache() {
  if (typeof localStorage === 'undefined') return
  try {
    const raw = localStorage.getItem(SEED_CACHE_STORAGE_KEY)
    if (!raw) return
    const entries = JSON.parse(raw)
    if (!Array.isArray(entries)) return
    for (const item of entries.slice(-SEED_CACHE_LIMIT)) {
      if (
        Array.isArray(item)
        && typeof item[0] === 'string'
        && Array.isArray(item[1])
        && item[1].length === 3
        && item[1].every((v: unknown) => typeof v === 'number' && Number.isFinite(v))
      ) {
        seedCache.set(item[0], [item[1][0], item[1][1], item[1][2]])
      }
    }
  } catch { /* ignore corrupted cache */ }
}

function schedulePersistSeedCache() {
  if (typeof localStorage === 'undefined') return
  if (seedPersistTimer !== null) return
  seedPersistTimer = setTimeout(() => {
    seedPersistTimer = null
    try {
      localStorage.setItem(SEED_CACHE_STORAGE_KEY, JSON.stringify(Array.from(seedCache.entries())))
    } catch { /* ignore quota error */ }
  }, 1500)
}

hydrateSeedCache()

function cacheSeed(key: string, seed: RGB, persist = true) {
  seedCache.delete(key)
  seedCache.set(key, seed)
  while (seedCache.size > SEED_CACHE_LIMIT) {
    const oldest = seedCache.keys().next().value
    if (oldest !== undefined) seedCache.delete(oldest)
    else break
  }
  if (persist) schedulePersistSeedCache()
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const nr = r / 255, ng = g / 255, nb = b / 255
  const max = Math.max(nr, ng, nb)
  const min = Math.min(nr, ng, nb)
  const l = (max + min) / 2
  if (max === min) return [0, 0, l]
  const d = max - min
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min)
  let h = 0
  if (max === nr) h = ((ng - nb) / d + (ng < nb ? 6 : 0)) / 6
  else if (max === ng) h = ((nb - nr) / d + 2) / 6
  else h = ((nr - ng) / d + 4) / 6
  return [h, s, l]
}

function hslToRgb(h: number, s: number, l: number): RGB {
  const hNorm = ((h % 1) + 1) % 1
  if (s <= 0.001) {
    const v = Math.round(l * 255)
    return [v, v, v]
  }
  const hue2rgb = (p: number, q: number, t: number) => {
    if (t < 0) t += 1
    if (t > 1) t -= 1
    if (t < 1 / 6) return p + (q - p) * 6 * t
    if (t < 1 / 2) return q
    if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6
    return p
  }
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s
  const p = 2 * l - q
  return [
    Math.round(hue2rgb(p, q, hNorm + 1 / 3) * 255),
    Math.round(hue2rgb(p, q, hNorm) * 255),
    Math.round(hue2rgb(p, q, hNorm - 1 / 3) * 255),
  ]
}

function rgbStr(rgb: RGB): string {
  return `rgb(${rgb[0]}, ${rgb[1]}, ${rgb[2]})`
}

const clamp = (v: number, min: number, max: number) => Math.min(max, Math.max(min, v))

/**
 * 对齐 Android Palette.from(bitmap).clearFilters().generate() 的选种逻辑：
 * 量化直方图 -> 按 vibrant -> muted -> dominant -> #808080 选出主色种子。
 */
function extractAndroidStyleSeed(imageData: ImageData): RGB {
  const data = imageData.data
  // 5-bit/channel 量化（与 Android ColorCutQuantizer 一致）
  const buckets = new Map<number, { r: number; g: number; b: number; count: number }>()
  let totalPixels = 0

  for (let i = 0; i < data.length; i += 4) {
    if (data[i + 3] < 128) continue
    const r = data[i], g = data[i + 1], b = data[i + 2]
    const key = ((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3)
    const entry = buckets.get(key)
    if (entry) {
      entry.r += r
      entry.g += g
      entry.b += b
      entry.count += 1
    } else {
      buckets.set(key, { r, g, b, count: 1 })
    }
    totalPixels += 1
  }

  if (totalPixels === 0) return NEUTRAL_FALLBACK_SEED

  let maxPop = 1
  const swatches: Array<{ rgb: RGB; hsl: [number, number, number]; pop: number }> = []
  for (const b of buckets.values()) {
    if (b.count > maxPop) maxPop = b.count
    const rgb: RGB = [Math.round(b.r / b.count), Math.round(b.g / b.count), Math.round(b.b / b.count)]
    swatches.push({ rgb, hsl: rgbToHsl(rgb[0], rgb[1], rgb[2]), pop: b.count })
  }

  const pickTarget = (minSat: number, targetSat: number, maxSat: number, minLum: number, targetLum: number, maxLum: number): RGB | null => {
    let best: RGB | null = null
    let bestScore = -1
    for (const sw of swatches) {
      const [, s, l] = sw.hsl
      if (s < minSat || s > maxSat || l < minLum || l > maxLum) continue
      const satScore = 0.24 * (1 - Math.abs(s - targetSat))
      const lumScore = 0.52 * (1 - Math.abs(l - targetLum))
      const popScore = 0.24 * (sw.pop / maxPop)
      const score = satScore + lumScore + popScore
      if (score > bestScore) {
        bestScore = score
        best = sw.rgb
      }
    }
    return best
  }

  // Android Palette Target.VIBRANT -> Target.MUTED -> dominant -> neutral fallback
  const vibrant = pickTarget(0.35, 1.0, 1.0, 0.30, 0.50, 0.70)
  if (vibrant) return vibrant

  const muted = pickTarget(0.12, 0.30, 0.40, 0.30, 0.50, 0.70)
  if (muted) return muted

  let dominant: RGB = NEUTRAL_FALLBACK_SEED
  let bestPop = 0
  for (const sw of swatches) {
    if (sw.pop > bestPop) {
      bestPop = sw.pop
      dominant = sw.rgb
    }
  }
  return dominant
}

/**
 * 由封面主色种子生成完整 M3 TonalSpot 角色集（对齐 Android MaterialKolor）：
 * - 对黑白/极低饱和历史唱片封面保留低色度中性调，不再强行拉高饱和度造成偏粉/偏褐。
 * - 同时生成 on-secondary / on-tertiary / outline / surface-variant，彻底消除紫色残留。
 */
function buildDynamicVars(seed: RGB, dark: boolean): Record<string, string> {
  const [h, rawS] = rgbToHsl(seed[0], seed[1], seed[2])
  // 黑白/灰阶封面（rawS < 0.14）保持克制中性色；彩色封面走 M3 TonalSpot 饱和度区间
  const isNeutralCover = rawS < 0.14
  const s = isNeutralCover ? clamp(rawS * 0.65, 0.03, 0.10) : clamp(rawS, 0.28, 0.66)
  const secS = isNeutralCover ? clamp(s * 0.7, 0.02, 0.08) : clamp(s * 0.36, 0.12, 0.24)
  const tertS = isNeutralCover ? clamp(s * 0.85, 0.03, 0.10) : clamp(s * 0.65, 0.22, 0.48)
  const th = h + 1 / 6

  if (dark) {
    return {
      '--md-primary': rgbStr(hslToRgb(h, s, 0.80)),
      '--md-on-primary': rgbStr(hslToRgb(h, Math.min(s, 0.55), 0.18)),
      '--md-primary-container': rgbStr(hslToRgb(h, Math.min(s, 0.52), 0.30)),
      '--md-on-primary-container': rgbStr(hslToRgb(h, Math.min(s, 0.48), 0.90)),
      '--md-secondary': rgbStr(hslToRgb(h, secS, 0.78)),
      '--md-on-secondary': rgbStr(hslToRgb(h, secS, 0.20)),
      '--md-secondary-container': rgbStr(hslToRgb(h, secS, 0.28)),
      '--md-on-secondary-container': rgbStr(hslToRgb(h, secS, 0.90)),
      '--md-tertiary': rgbStr(hslToRgb(th, tertS, 0.80)),
      '--md-on-tertiary': rgbStr(hslToRgb(th, tertS, 0.20)),
      '--md-tertiary-container': rgbStr(hslToRgb(th, tertS, 0.30)),
      '--md-on-tertiary-container': rgbStr(hslToRgb(th, tertS, 0.90)),
      '--md-inverse-primary': rgbStr(hslToRgb(h, s, 0.44)),
    }
  }
  return {
    '--md-primary': rgbStr(hslToRgb(h, s, 0.40)),
    '--md-on-primary': 'rgb(255, 255, 255)',
    '--md-primary-container': rgbStr(hslToRgb(h, Math.min(s, 0.50), 0.90)),
    '--md-on-primary-container': rgbStr(hslToRgb(h, s, 0.14)),
    '--md-secondary': rgbStr(hslToRgb(h, secS, 0.40)),
    '--md-on-secondary': 'rgb(255, 255, 255)',
    '--md-secondary-container': rgbStr(hslToRgb(h, secS, 0.90)),
    '--md-on-secondary-container': rgbStr(hslToRgb(h, secS, 0.14)),
    '--md-tertiary': rgbStr(hslToRgb(th, tertS, 0.40)),
    '--md-on-tertiary': 'rgb(255, 255, 255)',
    '--md-tertiary-container': rgbStr(hslToRgb(th, tertS, 0.90)),
    '--md-on-tertiary-container': rgbStr(hslToRgb(th, tertS, 0.14)),
    '--md-inverse-primary': rgbStr(hslToRgb(h, s, 0.80)),
  }
}

/** 载入封面并采样为 ImageData；跨域用 data URL 已绕过，其余走 anonymous CORS */
function loadImageData(src: string): Promise<ImageData | null> {
  return new Promise((resolve) => {
    const img = new Image()
    if (!src.startsWith('data:') && !src.startsWith('blob:')) {
      img.crossOrigin = 'anonymous'
    }
    img.referrerPolicy = 'no-referrer'
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = SAMPLE_SIZE
        canvas.height = SAMPLE_SIZE
        const ctx = canvas.getContext('2d', { willReadFrequently: true })
        if (!ctx) throw new Error('Canvas 2D context is unavailable')
        ctx.drawImage(img, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
        resolve(ctx.getImageData(0, 0, SAMPLE_SIZE, SAMPLE_SIZE))
      } catch (error) {
        log.warn('封面像素读取失败:', error)
        resolve(null)
      }
    }
    img.onerror = () => {
      log.warn('封面图片加载失败')
      resolve(null)
    }
    img.src = src
  })
}

let activeToken = 0
let isActive = false
let lastSeed: RGB | null = null

export function isDynamicColorActive(): boolean {
  return isActive
}

function commitSeed(seed: RGB, isDark: boolean) {
  const vars = buildDynamicVars(seed, isDark)
  applyThemeVars(vars, `${seed[0]}, ${seed[1]}, ${seed[2]}`, isDark)
  const darkRoles = isDark ? vars : buildDynamicVars(seed, true)
  for (const key of ['primary', 'primary-container', 'on-primary']) {
    document.documentElement.style.setProperty('--mov-cover-' + key, darkRoles['--md-' + key])
  }
  document.documentElement.style.setProperty('--mov-dynamic-gold', vars['--md-primary'])
  document.documentElement.style.setProperty('--mov-dynamic-gold-ink', vars['--md-on-primary'])
  const [, rawS] = rgbToHsl(seed[0], seed[1], seed[2])
  document.documentElement.classList.toggle('mov-dynamic-active', rawS >= 0.14)
  lastSeed = seed
  isActive = true
}

export function reapplyDynamicColorForTheme(isDark: boolean): boolean {
  if (!isActive || !lastSeed) return false
  commitSeed(lastSeed, isDark)
  return true
}

export async function applyDynamicColorFromCover(rawUrl: string, isDark: boolean): Promise<boolean> {
  const token = ++activeToken
  const started = performance.now()

  const proxiedUrl = normalizeProxiedCoverUrl(rawUrl)
  const displayUrl = proxiedUrl || normalizeCoverUrlForDisplay(rawUrl)
  if (!displayUrl) {
    clearDynamicColor(isDark)
    return false
  }

  // 命中 64 项种子 LRU 缓存时直接同步切换，免去重复解码
  const cachedSeed = seedCache.get(displayUrl)
  if (cachedSeed) {
    cacheSeed(displayUrl, cachedSeed)
    beginSmoothThemeTransition()
    commitSeed(cachedSeed, isDark)
    return true
  }

  let dataSrc = proxiedUrl ? peekCoverImage(proxiedUrl) : ''
  if (proxiedUrl && !dataSrc) {
    try {
      dataSrc = await resolveCoverImage(proxiedUrl)
    } catch (error) {
      log.warn('代理封面解析失败，回退原始地址:', error)
      dataSrc = displayUrl
    }
  }
  if (!dataSrc) dataSrc = displayUrl
  if (token !== activeToken) return false

  const imageData = await loadImageData(dataSrc)
  if (!imageData) {
    if (token === activeToken) clearDynamicColor(isDark)
    return false
  }
  if (token !== activeToken) return false

  const seed = extractAndroidStyleSeed(imageData)
  cacheSeed(displayUrl, seed)
  beginSmoothThemeTransition()
  commitSeed(seed, isDark)

  log.info('动态取色已应用:', {
    seed,
    isDark,
    elapsedMs: Math.round(performance.now() - started),
  })
  return true
}

export function clearDynamicColor(isDark?: boolean): void {
  activeToken++
  document.documentElement.classList.remove('mov-dynamic-active')
  if (!isActive) return
  isActive = false
  for (const key of ['primary', 'primary-container', 'on-primary']) {
    document.documentElement.style.removeProperty('--mov-cover-' + key)
  }
  document.documentElement.style.removeProperty('--mov-dynamic-gold')
  document.documentElement.style.removeProperty('--mov-dynamic-gold-ink')
  lastSeed = null
  beginSmoothThemeTransition()
  clearDynamicThemeColor(isDark)
}
