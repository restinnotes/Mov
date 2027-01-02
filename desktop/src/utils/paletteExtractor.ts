/**
 * 调色板提取器：精确对齐 Android CoverArtColorCache.kt 的 24 色相桶聚合、
 * 黑白/低饱和防偏粉保护与 HSL 短弧桥接算法，输出 5 角色流光色板。
 */

type RGB = [number, number, number] // 0-255

interface AnalyzedSwatch {
  rgb: RGB
  h: number
  s: number
  l: number
  chroma: number
  area: number
  bin: number
}

export interface PaletteResult {
  /** 5 个 shader 角色色 (Base, Accent, Light, Dark, Bridge) */
  shaderColors: [RGB, RGB, RGB, RGB, RGB]
  lightOffset: number
  saturateOffset: number
  /** 底色 RGB (AccentBackdrop) */
  accentBg: RGB
  /** 24 色相桶聚合主色种子（供前景动态强调色与背景共用单一来源） */
  seedColor: RGB
  /** 主色 */
  primaryColor: RGB
  /** 是否为黑白/极低饱和中性封面 */
  isMonochrome: boolean
  // 兼容旧接口
  dominant: RGB
  lightVibrant: RGB
  muted: RGB
  darkMuted: RGB
}

const HUE_BIN_COUNT = 24
const CHROMATIC_MIN_CHROMA = 0.10
const CHROMATIC_MIN_SATURATION = 0.15
const MONOCHROME_CHROMATIC_AREA_THRESHOLD = 0.06
const FALLBACK_COLOR: RGB = [128, 128, 128]

function wrapHue(h: number): number {
  return ((h % 360) + 360) % 360
}

function clamp(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v))
}

function hueDistanceDegrees(h1: number, h2: number): number {
  const diff = Math.abs(h1 - h2) % 360
  return Math.min(diff, 360 - diff)
}

function lerpHueShortest(h1: number, h2: number, t: number): number {
  const diff = (((h2 - h1) % 360) + 540) % 360 - 180
  return wrapHue(h1 + diff * clamp(t, 0, 1))
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rf = r / 255
  const gf = g / 255
  const bf = b / 255
  const maxVal = Math.max(rf, gf, bf)
  const minVal = Math.min(rf, gf, bf)
  const l = (maxVal + minVal) * 0.5
  const d = maxVal - minVal
  if (d <= 1e-6) return [0, 0, l]
  const s = l > 0.5 ? d / (2 - maxVal - minVal) : d / (maxVal + minVal)
  let h = 0
  if (maxVal === rf) h = ((gf - bf) / d + (gf < bf ? 6 : 0)) * 60
  else if (maxVal === gf) h = ((bf - rf) / d + 2) * 60
  else h = ((rf - gf) / d + 4) * 60
  return [wrapHue(h), clamp(s, 0, 1), clamp(l, 0, 1)]
}

function hslToRgb(h: number, s: number, l: number): RGB {
  const hn = wrapHue(h) / 360
  const sc = clamp(s, 0, 1)
  const lc = clamp(l, 0, 1)
  if (sc <= 1e-5) {
    const v = Math.round(lc * 255)
    return [v, v, v]
  }
  const q = lc < 0.5 ? lc * (1 + sc) : lc + sc - lc * sc
  const p = 2 * lc - q
  const hue2rgb = (tRaw: number): number => {
    let t = tRaw
    if (t < 0) t += 1
    if (t > 1) t -= 1
    if (t < 1 / 6) return p + (q - p) * 6 * t
    if (t < 0.5) return q
    if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6
    return p
  }
  return [
    Math.round(clamp(hue2rgb(hn + 1 / 3), 0, 1) * 255),
    Math.round(clamp(hue2rgb(hn), 0, 1) * 255),
    Math.round(clamp(hue2rgb(hn - 1 / 3), 0, 1) * 255),
  ]
}

function colorLuma(c: RGB): number {
  return 0.2126 * (c[0] / 255) + 0.7152 * (c[1] / 255) + 0.0722 * (c[2] / 255)
}

function blendRgb(c1: RGB, c2: RGB, ratio: number): RGB {
  const f = clamp(ratio, 0, 1)
  const inv = 1 - f
  return [
    Math.round(c1[0] * inv + c2[0] * f),
    Math.round(c1[1] * inv + c2[1] * f),
    Math.round(c1[2] * inv + c2[2] * f),
  ]
}

function buildMonochromePalette(subtleHue: number, subtleSat: number, isDark: boolean): {
  shaderColors: [RGB, RGB, RGB, RGB, RGB]
  lightOffset: number
  saturateOffset: number
} {
  const sat = clamp(subtleSat, 0, 0.055)
  if (isDark) {
    return {
      shaderColors: [
        hslToRgb(subtleHue, sat, 0.21),
        hslToRgb(subtleHue, sat * 0.85, 0.32),
        hslToRgb(subtleHue, sat * 0.70, 0.44),
        hslToRgb(subtleHue, sat * 0.60, 0.09),
        hslToRgb(subtleHue, sat * 0.80, 0.26),
      ],
      lightOffset: 0.0,
      saturateOffset: 0.0,
    }
  }
  return {
    shaderColors: [
      hslToRgb(subtleHue, sat, 0.89),
      hslToRgb(subtleHue, sat * 0.85, 0.83),
      hslToRgb(subtleHue, sat * 0.70, 0.94),
      hslToRgb(subtleHue, sat * 0.55, 0.95),
      hslToRgb(subtleHue, sat * 0.80, 0.86),
    ],
    lightOffset: 0.02,
    saturateOffset: 0.0,
  }
}

function buildChromaticPalette(
  primary: AnalyzedSwatch,
  vividPrimary: AnalyzedSwatch,
  secondary: AnalyzedSwatch | null,
  isDark: boolean,
): {
  shaderColors: [RGB, RGB, RGB, RGB, RGB]
  lightOffset: number
  saturateOffset: number
} {
  const pH = primary.h
  const pS = primary.s
  const vH = vividPrimary.h
  const vS = vividPrimary.s

  // Base: 暗色沉稳丝绒 / 浅色清透水彩底晕
  const c0 = hslToRgb(
    pH,
    clamp(pS * (isDark ? 0.92 : 0.62), isDark ? 0.32 : 0.18, isDark ? 0.68 : 0.42),
    isDark ? clamp(primary.l * 0.35 + 0.16, 0.20, 0.32) : 0.86,
  )
  // Accent: 主光云（最有视觉识别度的流光主团）
  const c1 = hslToRgb(
    vH,
    clamp(vS * (isDark ? 1.05 : 0.72), isDark ? 0.46 : 0.24, isDark ? 0.82 : 0.52),
    isDark ? clamp(vividPrimary.l * 0.35 + 0.24, 0.34, 0.48) : 0.80,
  )
  // Light: 第二主题色（或同系 +24° 柔和邻近亮光），避免撞色发脏
  const c2 = secondary
    ? hslToRgb(
      secondary.h,
      clamp(secondary.s * (isDark ? 0.92 : 0.64), isDark ? 0.34 : 0.18, isDark ? 0.72 : 0.44),
      isDark ? clamp(secondary.l * 0.35 + 0.28, 0.40, 0.54) : 0.87,
    )
    : hslToRgb(
      wrapHue(pH + 24),
      clamp(vS * (isDark ? 0.90 : 0.60), isDark ? 0.38 : 0.20, isDark ? 0.74 : 0.44),
      isDark ? 0.46 : 0.88,
    )
  // Dark / Paper Base: 暗色深邃基底 / 浅色温润纸感亮底
  const c3 = hslToRgb(
    wrapHue(pH - 12),
    clamp(pS * (isDark ? 0.78 : 0.36), isDark ? 0.28 : 0.08, isDark ? 0.58 : 0.24),
    isDark ? 0.10 : 0.94,
  )
  // Bridge: 在 HSL 空间短弧过渡（若互补色距 > 125° 则取 -26° 邻近色，杜绝 sRGB 混出泥灰）
  const bridgeHue = secondary && hueDistanceDegrees(pH, secondary.h) <= 125
    ? lerpHueShortest(pH, secondary.h, 0.45)
    : wrapHue(pH - 26)
  const c4 = hslToRgb(
    bridgeHue,
    clamp(pS * (isDark ? 0.88 : 0.58), isDark ? 0.36 : 0.18, isDark ? 0.72 : 0.40),
    isDark ? 0.30 : 0.83,
  )

  const luma = colorLuma(c0)
  const lightOffset = clamp(isDark ? -0.04 + 0.08 * (luma - 0.35) : 0.02, -0.08, 0.08)
  const saturateOffset = isDark ? 0.18 : 0.06

  return {
    shaderColors: [c0, c1, c2, c3, c4],
    lightOffset,
    saturateOffset,
  }
}

function computeAccentBg(base: RGB, isDark: boolean): RGB {
  const [h, s, l] = rgbToHsl(base[0], base[1], base[2])
  const chroma = (Math.max(base[0], base[1], base[2]) - Math.min(base[0], base[1], base[2])) / 255
  const isNeutral = chroma < 0.06 || s < 0.08
  const targetS = isNeutral
    ? Math.min(s * 0.35, 0.03)
    : (isDark ? Math.min(s * 0.42, 0.34) : Math.min(s * 0.32, 0.24))
  const targetL = isDark
    ? (isNeutral ? 0.14 : clamp(l, 0.16, 0.24))
    : 0.91
  const adjusted = hslToRgb(h, targetS, targetL)
  const neutral: RGB = isDark ? [18, 18, 18] : [247, 243, 237]
  return blendRgb(adjusted, neutral, isDark ? 0.20 : 0.34)
}

/**
 * 主入口：按 5-bit 量化统计像素分布，再用 24 色相桶聚合主色相族（对齐 Android CoverArtColorCache）。
 */
export function extractPalette(
  imageData: { data: Uint8ClampedArray | number[]; width: number; height: number },
  _maxColors = 16,
  isDark = true,
): PaletteResult {
  const { data, width, height } = imageData
  const buckets = new Map<number, { r: number; g: number; b: number; count: number }>()
  let totalPixels = 0

  const count = width * height
  for (let i = 0; i < count; i++) {
    const idx = i * 4
    const alpha = data[idx + 3] ?? 255
    if (alpha < 128) continue
    const r = data[idx]
    const g = data[idx + 1]
    const b = data[idx + 2]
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

  if (totalPixels === 0) {
    const mono = buildMonochromePalette(215, 0.01, isDark)
    const bg = computeAccentBg(FALLBACK_COLOR, isDark)
    return {
      shaderColors: mono.shaderColors,
      lightOffset: mono.lightOffset,
      saturateOffset: mono.saturateOffset,
      accentBg: bg,
      seedColor: FALLBACK_COLOR,
      primaryColor: mono.shaderColors[0],
      isMonochrome: true,
      dominant: mono.shaderColors[0],
      lightVibrant: mono.shaderColors[1],
      muted: mono.shaderColors[2],
      darkMuted: mono.shaderColors[3],
    }
  }

  const analyzed: AnalyzedSwatch[] = []
  for (const b of buckets.values()) {
    const rgb: RGB = [
      Math.round(b.r / b.count),
      Math.round(b.g / b.count),
      Math.round(b.b / b.count),
    ]
    const [h, s, l] = rgbToHsl(rgb[0], rgb[1], rgb[2])
    const chroma = (Math.max(rgb[0], rgb[1], rgb[2]) - Math.min(rgb[0], rgb[1], rgb[2])) / 255
    const bin = ((Math.floor(h / (360 / HUE_BIN_COUNT)) % HUE_BIN_COUNT) + HUE_BIN_COUNT) % HUE_BIN_COUNT
    analyzed.push({ rgb, h, s, l, chroma, area: b.count / totalPixels, bin })
  }

  const chromatic = analyzed.filter(
    sw => sw.chroma >= CHROMATIC_MIN_CHROMA && sw.s >= CHROMATIC_MIN_SATURATION && sw.l >= 0.08 && sw.l <= 0.92,
  )
  const chromaticArea = chromatic.reduce((acc, sw) => acc + sw.area, 0)

  // 黑白 / 极低饱和老唱片封面：保持克制炭灰/暖银阶，严禁强行染粉或硬塞色相
  if (chromatic.length === 0 || chromaticArea < MONOCHROME_CHROMATIC_AREA_THRESHOLD) {
    const subtle = analyzed
      .filter(sw => sw.l >= 0.14 && sw.l <= 0.84 && sw.chroma >= 0.02)
      .sort((a, b) => b.area - a.area)[0]
    const subtleHue = subtle?.h ?? 215
    const subtleSat = clamp((subtle?.s ?? 0) * 0.45, 0, 0.055)
    const neutralSeed = hslToRgb(subtleHue, Math.min(subtleSat, 0.03), 0.50)
    const mono = buildMonochromePalette(subtleHue, subtleSat, isDark)
    return {
      shaderColors: mono.shaderColors,
      lightOffset: mono.lightOffset,
      saturateOffset: mono.saturateOffset,
      accentBg: computeAccentBg(neutralSeed, isDark),
      seedColor: neutralSeed,
      primaryColor: mono.shaderColors[0],
      isMonochrome: true,
      dominant: mono.shaderColors[0],
      lightVibrant: mono.shaderColors[1],
      muted: mono.shaderColors[2],
      darkMuted: mono.shaderColors[3],
    }
  }

  // 24 色相桶聚合面积，防止摄影渐变主色被拆散后输给 3% 边角红条/黄标
  const binArea = new Float64Array(HUE_BIN_COUNT)
  for (const sw of chromatic) binArea[sw.bin] += sw.area
  const smoothedShare = new Float64Array(HUE_BIN_COUNT)
  for (let i = 0; i < HUE_BIN_COUNT; i++) {
    const prev = binArea[(i - 1 + HUE_BIN_COUNT) % HUE_BIN_COUNT]
    const next = binArea[(i + 1) % HUE_BIN_COUNT]
    smoothedShare[i] = (prev * 0.5 + binArea[i] + next * 0.5) / chromaticArea
  }

  const swatchScore = (sw: AnalyzedSwatch): number => {
    const familyShare = clamp(smoothedShare[sw.bin], 0, 1)
    const midtone = clamp(1 - Math.abs(sw.l - 0.46) * 1.55, 0.12, 1)
    const sat = 0.35 + 0.65 * Math.min(sw.s, 0.88)
    const smallClusterPenalty = familyShare < 0.10 ? 0.28 : (familyShare < 0.16 ? 0.58 : 1)
    return (0.60 * familyShare + 0.22 * sat + 0.18 * midtone) * smallClusterPenalty
  }

  let primary = chromatic[0]
  let bestScore = -1
  for (const sw of chromatic) {
    const score = swatchScore(sw)
    if (score > bestScore) {
      bestScore = score
      primary = sw
    }
  }

  const primaryFamily = chromatic.filter(sw => hueDistanceDegrees(sw.h, primary.h) <= 26)
  let seedSwatch = primary
  let bestSeedScore = -1
  for (const sw of primaryFamily) {
    const cleanMid = clamp(1 - Math.abs(sw.l - 0.48) * 1.8, 0.1, 1)
    const cleanSat = clamp(sw.s, 0.20, 0.85)
    const score = 0.45 * (sw.area / chromaticArea) + 0.35 * cleanMid + 0.20 * cleanSat
    if (score > bestSeedScore) {
      bestSeedScore = score
      seedSwatch = sw
    }
  }

  const secondaryCandidates = chromatic.filter(
    sw => hueDistanceDegrees(sw.h, primary.h) >= 32 && smoothedShare[sw.bin] >= 0.12,
  )
  let secondary: AnalyzedSwatch | null = null
  let bestSecScore = -1
  for (const sw of secondaryCandidates) {
    const familyShare = clamp(smoothedShare[sw.bin], 0, 1)
    const midtone = clamp(1 - Math.abs(sw.l - 0.50) * 1.4, 0.15, 1)
    const score = 0.55 * familyShare + 0.25 * Math.min(sw.s, 0.85) + 0.20 * midtone
    if (score > bestSecScore) {
      bestSecScore = score
      secondary = sw
    }
  }

  let vividPrimary = primary
  let bestVividScore = -1
  for (const sw of primaryFamily) {
    const vividness = sw.s * clamp(1 - Math.abs(sw.l - 0.48) * 1.5, 0.15, 1)
    const score = vividness * (0.4 + sw.area / chromaticArea)
    if (score > bestVividScore) {
      bestVividScore = score
      vividPrimary = sw
    }
  }

  const built = buildChromaticPalette(primary, vividPrimary, secondary, isDark)
  return {
    shaderColors: built.shaderColors,
    lightOffset: built.lightOffset,
    saturateOffset: built.saturateOffset,
    accentBg: computeAccentBg(seedSwatch.rgb, isDark),
    seedColor: seedSwatch.rgb,
    primaryColor: built.shaderColors[0],
    isMonochrome: false,
    dominant: built.shaderColors[0],
    lightVibrant: built.shaderColors[1],
    muted: built.shaderColors[2],
    darkMuted: built.shaderColors[3],
  }
}
