// 动态取色编排器（单一来源：共用 useCoverPalette / paletteExtractor 的 24 色相桶结果）
//
// - 流光背景、纯色底、Logo、侧栏、底栏、播放页、队列、评论与弹层全部消费同一份封面主色种子
// - 黑白/极低饱和古典老录音封面保持纯净炭灰 + 银白，不退回暖金也不拉出偏色
// - 仅在无播放内容或用户关闭动态取色时回退至静态品牌/预设主题色

import { createLogger } from '@/utils/logger'
import {
  normalizeProxiedCoverUrl,
  normalizeCoverUrlForDisplay,
} from '@/utils/bilibiliCover'
import { loadCoverPaletteCached, peekCoverPaletteCached } from '@/composables/useCoverPalette'
import { applyThemeVars, clearDynamicThemeColor, beginSmoothThemeTransition } from '@/utils/themeColor'

const log = createLogger('dynamic-color')

type RGB = [number, number, number]

interface CachedSeedEntry {
  seed: RGB
  isMonochrome: boolean
}

const SEED_CACHE_LIMIT = 256
const SEED_CACHE_STORAGE_KEY = 'mov.cover-seed-cache.v3'
const seedCache = new Map<string, CachedSeedEntry>()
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
        && item[1]
        && Array.isArray(item[1].seed)
        && item[1].seed.length === 3
        && item[1].seed.every((v: unknown) => typeof v === 'number' && Number.isFinite(v))
      ) {
        seedCache.set(item[0], {
          seed: [item[1].seed[0], item[1].seed[1], item[1].seed[2]],
          isMonochrome: Boolean(item[1].isMonochrome),
        })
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

function cacheSeed(key: string, entry: CachedSeedEntry, persist = true) {
  seedCache.delete(key)
  seedCache.set(key, entry)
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
 * 由封面主色种子生成完整 M3 角色集（对齐 Android MaterialKolor）：
 * - 黑白/低饱和封面走纯净银灰/炭黑 Monochrome（绝不拉出偏色或退回暖金）
 * - 彩色封面走 M3 TonalSpot 饱和度区间
 */
function buildDynamicVars(seed: RGB, isMonochrome: boolean, dark: boolean): Record<string, string> {
  const [h, rawS] = rgbToHsl(seed[0], seed[1], seed[2])
  const isNeutralCover = isMonochrome || rawS < 0.08
  const s = isNeutralCover ? clamp(rawS * 0.3, 0, 0.025) : clamp(rawS, 0.28, 0.66)
  const secS = isNeutralCover ? 0 : clamp(s * 0.36, 0.12, 0.24)
  const tertS = isNeutralCover ? 0 : clamp(s * 0.65, 0.22, 0.48)
  const th = h + 1 / 6

  if (dark) {
    return {
      '--md-primary': rgbStr(hslToRgb(h, s, isNeutralCover ? 0.86 : 0.80)),
      '--md-on-primary': rgbStr(hslToRgb(h, isNeutralCover ? 0 : Math.min(s, 0.55), isNeutralCover ? 0.11 : 0.18)),
      '--md-primary-container': rgbStr(hslToRgb(h, isNeutralCover ? 0 : Math.min(s, 0.52), isNeutralCover ? 0.25 : 0.30)),
      '--md-on-primary-container': rgbStr(hslToRgb(h, isNeutralCover ? 0 : Math.min(s, 0.48), 0.90)),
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
  // 浅色模式下黄/绿/青色相明度视觉偏亮，压低 L 以保证白色 --md-on-primary 达标 WCAG AA
  const hNorm = ((h % 1) + 1) % 1
  const brightHueRange = hNorm >= 0.10 && hNorm <= 0.46
  const lightPrimaryL = isNeutralCover ? 0.22 : (brightHueRange ? 0.31 : 0.38)
  return {
    '--md-primary': rgbStr(hslToRgb(h, s, lightPrimaryL)),
    '--md-on-primary': 'rgb(255, 255, 255)',
    '--md-primary-container': rgbStr(hslToRgb(h, isNeutralCover ? 0 : Math.min(s, 0.50), 0.90)),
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

let activeToken = 0
let isActive = false
let lastEntry: CachedSeedEntry | null = null

export function isDynamicColorActive(): boolean {
  return isActive
}

function commitEntry(entry: CachedSeedEntry, isDark: boolean) {
  const { seed, isMonochrome } = entry
  const vars = buildDynamicVars(seed, isMonochrome, isDark)
  const effectiveSeedStr = isMonochrome ? '128, 128, 128' : `${seed[0]}, ${seed[1]}, ${seed[2]}`
  applyThemeVars(vars, effectiveSeedStr, isDark)
  const darkRoles = isDark ? vars : buildDynamicVars(seed, isMonochrome, true)
  for (const key of ['primary', 'primary-container', 'on-primary']) {
    document.documentElement.style.setProperty('--mov-cover-' + key, darkRoles['--md-' + key])
  }
  document.documentElement.style.setProperty('--mov-dynamic-gold', vars['--md-primary'])
  document.documentElement.style.setProperty('--mov-dynamic-gold-ink', vars['--md-on-primary'])
  // 无论彩色还是黑白老唱片封面，全站统一跟随封面色调（黑白即为纯净炭灰 + 银白，不退回暖金）
  document.documentElement.classList.add('mov-dynamic-active')
  lastEntry = entry
  isActive = true
}

export function reapplyDynamicColorForTheme(isDark: boolean): boolean {
  if (!isActive || !lastEntry) return false
  commitEntry(lastEntry, isDark)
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

  // 先看内存调色板缓存，再看持久化种子缓存，命中即同步切换
  const memPalette = peekCoverPaletteCached(rawUrl)
  if (memPalette) {
    const entry: CachedSeedEntry = {
      seed: memPalette.seedColor,
      isMonochrome: memPalette.isMonochrome,
    }
    cacheSeed(displayUrl, entry)
    beginSmoothThemeTransition()
    commitEntry(entry, isDark)
    return true
  }

  const cachedEntry = seedCache.get(displayUrl)
  if (cachedEntry) {
    cacheSeed(displayUrl, cachedEntry)
    beginSmoothThemeTransition()
    commitEntry(cachedEntry, isDark)
    return true
  }

  const palette = await loadCoverPaletteCached(rawUrl)
  if (token !== activeToken) return false
  if (!palette) {
    clearDynamicColor(isDark)
    return false
  }

  const entry: CachedSeedEntry = {
    seed: palette.seedColor,
    isMonochrome: palette.isMonochrome,
  }
  cacheSeed(displayUrl, entry)
  beginSmoothThemeTransition()
  commitEntry(entry, isDark)

  log.info('动态取色已应用:', {
    seed: entry.seed,
    isMonochrome: entry.isMonochrome,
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
  lastEntry = null
  beginSmoothThemeTransition()
  clearDynamicThemeColor(isDark)
}
