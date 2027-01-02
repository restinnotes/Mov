export type NowPlayingBackgroundMode =
  | 'solid_accent'
  | 'cover_blur'
  | 'hyper_balanced'
  | 'hyper_full'

export const NOW_PLAYING_BACKGROUND_MODES: readonly NowPlayingBackgroundMode[] = [
  'solid_accent',
  'cover_blur',
  'hyper_balanced',
  'hyper_full',
] as const

export function isHyperBackgroundMode(mode: NowPlayingBackgroundMode): boolean {
  return mode === 'hyper_balanced' || mode === 'hyper_full'
}

export function isCoverBlurBackgroundMode(mode: NowPlayingBackgroundMode): boolean {
  return mode === 'cover_blur'
}

/** 目标帧率上限；非流光模式返回 0 表示静态渲染。 */
export function targetFpsForBackgroundMode(mode: NowPlayingBackgroundMode): number {
  switch (mode) {
    case 'hyper_balanced':
      return 24
    case 'hyper_full':
      return 60
    case 'solid_accent':
    case 'cover_blur':
      return 0
  }
}

/** 目标帧间隔（毫秒）；非流光模式返回 0 表示静态渲染。 */
export function targetFrameIntervalMsForBackgroundMode(mode: NowPlayingBackgroundMode): number {
  switch (mode) {
    case 'hyper_balanced':
      return 41.6667
    case 'hyper_full':
      return 16.6667
    case 'solid_accent':
    case 'cover_blur':
      return 0
  }
}

export function normalizeNowPlayingBackgroundMode(
  raw: unknown,
  legacyCoverBlurEnabled = false,
): NowPlayingBackgroundMode {
  if (typeof raw === 'string') {
    const normalized = raw.trim().toLowerCase()
    if (
      normalized === 'solid_accent'
      || normalized === 'cover_blur'
      || normalized === 'hyper_balanced'
      || normalized === 'hyper_full'
    ) {
      return normalized
    }
  }
  return legacyCoverBlurEnabled ? 'cover_blur' : 'solid_accent'
}

/** 将封面模糊滑块值（0..500）换算为桌面 CSS blur 像素，兼顾旧版默认 1.5 的柔和兜底。 */
export function resolveCoverBlurRadiusPx(configuredAmount: number): number {
  if (!Number.isFinite(configuredAmount) || configuredAmount <= 0) return 0
  const effective = configuredAmount <= 12 ? 100 : configuredAmount
  return Math.min(140, Math.round(effective * 0.65))
}

/** 将封面底色压暗到适合白字阅读的区间（对齐 Android Solid Accent Backdrop）。 */
export function darkenAccentBgForDarkSurface(bg: readonly [number, number, number]): string {
  const [r, g, b] = bg
  const luma = (r * 0.299 + g * 0.587 + b * 0.114) / 255
  if (luma <= 0.30) {
    return `rgb(${r}, ${g}, ${b})`
  }
  const t = Math.min(1, (luma - 0.30) / 0.45)
  const mix = 0.36 + t * 0.46
  return `rgb(${Math.round(r * (1 - mix) + 18 * mix)}, ${Math.round(g * (1 - mix) + 18 * mix)}, ${Math.round(b * (1 - mix) + 18 * mix)})`
}

/** 将封面底色提亮并柔化到适合深色文字阅读的暖纸浅底区间。 */
export function lightenAccentBgForLightSurface(bg: readonly [number, number, number]): string {
  const [r, g, b] = bg
  const luma = (r * 0.299 + g * 0.587 + b * 0.114) / 255
  if (luma >= 0.88) {
    return `rgb(${r}, ${g}, ${b})`
  }
  const t = Math.min(1, (0.88 - luma) / 0.65)
  const mix = 0.56 + t * 0.34
  return `rgb(${Math.round(r * (1 - mix) + 247 * mix)}, ${Math.round(g * (1 - mix) + 243 * mix)}, ${Math.round(b * (1 - mix) + 237 * mix)})`
}

export function resolveAccentBgForSurface(
  bg: readonly [number, number, number],
  isDark: boolean,
): string {
  return isDark ? darkenAccentBgForDarkSurface(bg) : lightenAccentBgForLightSurface(bg)
}
