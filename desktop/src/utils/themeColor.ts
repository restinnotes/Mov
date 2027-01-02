// 主题色管理：点击色块实时切换全局 CSS 变量
// 色值参考 Material Theme Builder (material-foundation/material-color-utilities) 生成

export interface ThemeColorScheme {
  key: string
  seed: string
  dark: Record<string, string>
  light: Record<string, string>
}

// 预设主题色：light palette 使用 M3 标准淡色调
export const THEME_COLORS: ThemeColorScheme[] = [
  {
    key: 'gold',
    seed: '255, 188, 131',
    dark: {
      '--md-primary': 'rgb(255, 188, 131)',
      '--md-on-primary': 'rgb(53, 31, 12)',
      '--md-primary-container': 'rgb(92, 54, 18)',
      '--md-on-primary-container': 'rgb(255, 224, 194)',
      '--md-secondary': 'rgb(219, 194, 170)',
      '--md-secondary-container': 'rgb(74, 58, 44)',
      '--md-tertiary': 'rgb(198, 204, 152)',
      '--md-tertiary-container': 'rgb(64, 68, 32)',
      '--md-inverse-primary': 'rgb(154, 91, 34)',
    },
    light: {
      '--md-primary': 'rgb(154, 91, 34)',
      '--md-on-primary': 'rgb(255, 250, 245)',
      '--md-primary-container': 'rgb(255, 224, 194)',
      '--md-on-primary-container': 'rgb(53, 31, 12)',
      '--md-secondary': 'rgb(112, 89, 68)',
      '--md-secondary-container': 'rgb(246, 226, 208)',
      '--md-tertiary': 'rgb(88, 95, 48)',
      '--md-tertiary-container': 'rgb(230, 236, 190)',
      '--md-inverse-primary': 'rgb(255, 188, 131)',
    },
  },
  {
    key: 'purple',
    seed: '103, 80, 164',
    dark: {
      '--md-primary': 'rgb(208, 188, 255)',
      '--md-on-primary': 'rgb(56, 30, 114)',
      '--md-primary-container': 'rgb(79, 55, 139)',
      '--md-on-primary-container': 'rgb(234, 221, 255)',
      '--md-secondary': 'rgb(204, 194, 220)',
      '--md-secondary-container': 'rgb(74, 68, 88)',
      '--md-tertiary': 'rgb(239, 184, 200)',
      '--md-tertiary-container': 'rgb(99, 59, 72)',
      '--md-inverse-primary': 'rgb(103, 80, 164)',
    },
    light: {
      '--md-primary': 'rgb(101, 78, 163)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(233, 221, 255)',
      '--md-on-primary-container': 'rgb(34, 0, 94)',
      '--md-secondary': 'rgb(96, 90, 113)',
      '--md-secondary-container': 'rgb(231, 222, 248)',
      '--md-tertiary': 'rgb(124, 82, 96)',
      '--md-tertiary-container': 'rgb(255, 217, 227)',
      '--md-inverse-primary': 'rgb(208, 188, 255)',
    },
  },
  {
    key: 'teal',
    seed: '0, 150, 136',
    dark: {
      '--md-primary': 'rgb(129, 212, 200)',
      '--md-on-primary': 'rgb(0, 55, 49)',
      '--md-primary-container': 'rgb(0, 80, 72)',
      '--md-on-primary-container': 'rgb(158, 241, 228)',
      '--md-secondary': 'rgb(177, 204, 198)',
      '--md-secondary-container': 'rgb(52, 75, 70)',
      '--md-tertiary': 'rgb(172, 202, 230)',
      '--md-tertiary-container': 'rgb(42, 73, 100)',
      '--md-inverse-primary': 'rgb(0, 107, 96)',
    },
    light: {
      '--md-primary': 'rgb(0, 107, 96)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(220, 245, 239)',
      '--md-on-primary-container': 'rgb(0, 32, 28)',
      '--md-secondary': 'rgb(75, 99, 94)',
      '--md-secondary-container': 'rgb(224, 241, 236)',
      '--md-tertiary': 'rgb(66, 97, 125)',
      '--md-tertiary-container': 'rgb(222, 237, 253)',
      '--md-inverse-primary': 'rgb(129, 212, 200)',
    },
  },
  {
    key: 'blue',
    seed: '25, 118, 210',
    dark: {
      '--md-primary': 'rgb(165, 200, 255)',
      '--md-on-primary': 'rgb(0, 48, 95)',
      '--md-primary-container': 'rgb(0, 70, 134)',
      '--md-on-primary-container': 'rgb(212, 228, 255)',
      '--md-secondary': 'rgb(188, 199, 220)',
      '--md-secondary-container': 'rgb(58, 70, 88)',
      '--md-tertiary': 'rgb(218, 189, 226)',
      '--md-tertiary-container': 'rgb(75, 60, 82)',
      '--md-inverse-primary': 'rgb(0, 95, 175)',
    },
    light: {
      '--md-primary': 'rgb(0, 95, 175)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(219, 232, 255)',
      '--md-on-primary-container': 'rgb(0, 28, 57)',
      '--md-secondary': 'rgb(84, 94, 113)',
      '--md-secondary-container': 'rgb(227, 234, 248)',
      '--md-tertiary': 'rgb(108, 84, 116)',
      '--md-tertiary-container': 'rgb(241, 227, 249)',
      '--md-inverse-primary': 'rgb(165, 200, 255)',
    },
  },
  {
    key: 'rose',
    seed: '194, 24, 91',
    dark: {
      '--md-primary': 'rgb(255, 177, 195)',
      '--md-on-primary': 'rgb(102, 0, 43)',
      '--md-primary-container': 'rgb(136, 14, 62)',
      '--md-on-primary-container': 'rgb(255, 217, 224)',
      '--md-secondary': 'rgb(228, 189, 197)',
      '--md-secondary-container': 'rgb(80, 60, 66)',
      '--md-tertiary': 'rgb(239, 190, 146)',
      '--md-tertiary-container': 'rgb(89, 61, 36)',
      '--md-inverse-primary': 'rgb(174, 28, 76)',
    },
    light: {
      '--md-primary': 'rgb(174, 28, 76)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(255, 226, 233)',
      '--md-on-primary-container': 'rgb(62, 0, 22)',
      '--md-secondary': 'rgb(117, 84, 93)',
      '--md-secondary-container': 'rgb(246, 226, 233)',
      '--md-tertiary': 'rgb(122, 86, 58)',
      '--md-tertiary-container': 'rgb(248, 230, 213)',
      '--md-inverse-primary': 'rgb(255, 177, 195)',
    },
  },
  {
    key: 'olive',
    seed: '128, 128, 0',
    dark: {
      '--md-primary': 'rgb(201, 204, 120)',
      '--md-on-primary': 'rgb(50, 52, 0)',
      '--md-primary-container': 'rgb(72, 75, 0)',
      '--md-on-primary-container': 'rgb(230, 233, 144)',
      '--md-secondary': 'rgb(198, 200, 167)',
      '--md-secondary-container': 'rgb(68, 70, 43)',
      '--md-tertiary': 'rgb(163, 210, 193)',
      '--md-tertiary-container': 'rgb(37, 80, 65)',
      '--md-inverse-primary': 'rgb(96, 99, 0)',
    },
    light: {
      '--md-primary': 'rgb(92, 95, 0)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(236, 239, 196)',
      '--md-on-primary-container': 'rgb(28, 29, 0)',
      '--md-secondary': 'rgb(96, 97, 66)',
      '--md-secondary-container': 'rgb(234, 236, 211)',
      '--md-tertiary': 'rgb(62, 104, 87)',
      '--md-tertiary-container': 'rgb(224, 243, 231)',
      '--md-inverse-primary': 'rgb(201, 204, 120)',
    },
  },
  {
    key: 'brown',
    seed: '141, 110, 99',
    dark: {
      '--md-primary': 'rgb(236, 189, 170)',
      '--md-on-primary': 'rgb(68, 33, 18)',
      '--md-primary-container': 'rgb(94, 55, 38)',
      '--md-on-primary-container': 'rgb(255, 220, 205)',
      '--md-secondary': 'rgb(224, 192, 178)',
      '--md-secondary-container': 'rgb(77, 59, 49)',
      '--md-tertiary': 'rgb(203, 202, 152)',
      '--md-tertiary-container': 'rgb(69, 70, 29)',
      '--md-inverse-primary': 'rgb(121, 78, 59)',
    },
    light: {
      '--md-primary': 'rgb(121, 78, 59)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(255, 233, 222)',
      '--md-on-primary-container': 'rgb(44, 14, 0)',
      '--md-secondary': 'rgb(110, 82, 71)',
      '--md-secondary-container': 'rgb(246, 228, 218)',
      '--md-tertiary': 'rgb(96, 97, 51)',
      '--md-tertiary-container': 'rgb(237, 239, 199)',
      '--md-inverse-primary': 'rgb(236, 189, 170)',
    },
  },
  {
    key: 'orange',
    seed: '230, 126, 34',
    dark: {
      '--md-primary': 'rgb(255, 184, 92)',
      '--md-on-primary': 'rgb(72, 41, 0)',
      '--md-primary-container': 'rgb(103, 60, 0)',
      '--md-on-primary-container': 'rgb(255, 222, 178)',
      '--md-secondary': 'rgb(220, 196, 163)',
      '--md-secondary-container': 'rgb(78, 63, 37)',
      '--md-tertiary': 'rgb(184, 206, 168)',
      '--md-tertiary-container': 'rgb(52, 77, 39)',
      '--md-inverse-primary': 'rgb(135, 81, 0)',
    },
    light: {
      '--md-primary': 'rgb(135, 81, 0)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(255, 233, 207)',
      '--md-on-primary-container': 'rgb(43, 22, 0)',
      '--md-secondary': 'rgb(110, 87, 60)',
      '--md-secondary-container': 'rgb(245, 230, 209)',
      '--md-tertiary': 'rgb(78, 102, 61)',
      '--md-tertiary-container': 'rgb(227, 240, 210)',
      '--md-inverse-primary': 'rgb(255, 184, 92)',
    },
  },
  {
    key: 'green',
    seed: '76, 175, 80',
    dark: {
      '--md-primary': 'rgb(130, 216, 126)',
      '--md-on-primary': 'rgb(0, 57, 10)',
      '--md-primary-container': 'rgb(0, 82, 18)',
      '--md-on-primary-container': 'rgb(157, 244, 152)',
      '--md-secondary': 'rgb(185, 203, 179)',
      '--md-secondary-container': 'rgb(55, 74, 50)',
      '--md-tertiary': 'rgb(160, 206, 211)',
      '--md-tertiary-container': 'rgb(31, 77, 81)',
      '--md-inverse-primary': 'rgb(16, 109, 32)',
    },
    light: {
      '--md-primary': 'rgb(16, 109, 32)',
      '--md-on-primary': 'rgb(255, 255, 255)',
      '--md-primary-container': 'rgb(222, 244, 216)',
      '--md-on-primary-container': 'rgb(0, 33, 4)',
      '--md-secondary': 'rgb(82, 99, 76)',
      '--md-secondary-container': 'rgb(226, 240, 219)',
      '--md-tertiary': 'rgb(56, 101, 106)',
      '--md-tertiary-container': 'rgb(221, 240, 242)',
      '--md-inverse-primary': 'rgb(130, 216, 126)',
    },
  },
]

// 非 ripple 路径的平滑过渡计时器：连点时重置，防止过渡类被上一次的定时器提前摘除
let smoothTransitionTimer: number | undefined

/**
 * 非 ripple 路径的主题平滑过渡：在改 CSS 变量 / 深浅色类之前调用，
 * 给根元素加 theme-switching（global.scss 中让颜色类属性过渡 300ms），
 * 350ms 后移除。ripple（View Transition）期间由 theme-ripple-active
 * 统一禁用颜色过渡以防圆外提前变色，此处跳过避免冲突
 */
export function beginSmoothThemeTransition() {
  const root = document.documentElement
  if (root.classList.contains('theme-ripple-active')) return
  root.classList.add('theme-switching')
  if (smoothTransitionTimer !== undefined) window.clearTimeout(smoothTransitionTimer)
  smoothTransitionTimer = window.setTimeout(() => {
    document.documentElement.classList.remove('theme-switching')
    smoothTransitionTimer = undefined
  }, 350)
}

/** ripple 启动前取消平滑过渡，避免两套过渡机制在同一帧竞争 */
export function cancelSmoothThemeTransition() {
  if (smoothTransitionTimer !== undefined) {
    window.clearTimeout(smoothTransitionTimer)
    smoothTransitionTimer = undefined
  }
  document.documentElement.classList.remove('theme-switching')
}

/** 获取色块的展示色 */
export function getSwatchColor(key: string): string {
  const scheme = THEME_COLORS.find(c => c.key === key)
  return scheme?.dark['--md-primary'] || 'rgb(255, 188, 131)'
}

// 深浅色模式下会通过行内样式更新的 surface/outline 变量列表（杜绝 global.scss 紫色残留）
const SURFACE_PROPS = [
  '--md-surface', '--md-background', '--md-surface-dim',
  '--md-surface-container', '--md-surface-container-low',
  '--md-surface-container-high', '--md-surface-container-highest',
  '--md-surface-container-lowest', '--md-surface-bright',
  '--md-surface-variant', '--md-on-surface-variant',
  '--md-outline', '--md-outline-variant',
  '--md-on-secondary', '--md-on-secondary-container',
  '--md-on-tertiary', '--md-on-tertiary-container',
] as const

function mixChannel(base: number, accent: number, ratio: number): number {
  return Math.max(0, Math.min(255, Math.round(base * (1 - ratio) + accent * ratio)))
}

function mixNeutral(base: number, r: number, g: number, b: number, ratio: number): string {
  return `rgb(${mixChannel(base, r, ratio)}, ${mixChannel(base, g, ratio)}, ${mixChannel(base, b, ratio)})`
}

/**
 * 应用一套颜色令牌到 :root 行内样式（深浅色均基于中性灰按种子微调，对齐 Android MaterialKolor）。
 * 彻底替换 surface / surface-variant / outline / on-secondary 等角色，不残留硬编码紫色。
 */
export function applyThemeVars(vars: Record<string, string>, seed: string, dark: boolean) {
  const root = document.documentElement.style

  for (const prop of SURFACE_PROPS) {
    root.removeProperty(prop)
  }

  for (const [prop, value] of Object.entries(vars)) {
    root.setProperty(prop, value)
  }
  root.setProperty('--md-seed', seed)

  const seedMatch = seed.match(/(\d+),\s*(\d+),\s*(\d+)/)
  const primaryMatch = vars['--md-primary']?.match(/rgb\((\d+),\s*(\d+),\s*(\d+)\)/)
  const [sr, sg, sb] = seedMatch
    ? seedMatch.slice(1).map(Number)
    : (primaryMatch ? primaryMatch.slice(1).map(Number) : [128, 128, 128])

  if (dark) {
    root.setProperty('--md-surface', mixNeutral(19, sr, sg, sb, 0.035))
    root.setProperty('--md-background', mixNeutral(19, sr, sg, sb, 0.035))
    root.setProperty('--md-surface-dim', mixNeutral(17, sr, sg, sb, 0.035))
    root.setProperty('--md-surface-container-lowest', mixNeutral(14, sr, sg, sb, 0.03))
    root.setProperty('--md-surface-container-low', mixNeutral(26, sr, sg, sb, 0.04))
    root.setProperty('--md-surface-container', mixNeutral(31, sr, sg, sb, 0.045))
    root.setProperty('--md-surface-container-high', mixNeutral(41, sr, sg, sb, 0.05))
    root.setProperty('--md-surface-container-highest', mixNeutral(52, sr, sg, sb, 0.055))
    root.setProperty('--md-surface-bright', mixNeutral(58, sr, sg, sb, 0.05))
    root.setProperty('--md-surface-variant', mixNeutral(68, sr, sg, sb, 0.06))
    root.setProperty('--md-on-surface-variant', mixNeutral(198, sr, sg, sb, 0.08))
    root.setProperty('--md-outline', mixNeutral(142, sr, sg, sb, 0.07))
    root.setProperty('--md-outline-variant', mixNeutral(68, sr, sg, sb, 0.07))
    // 同步更新 Mov. 壳层中性底色与边框（无循环依赖；黑白种子自动纯中性灰）
    const isMono = Math.max(sr, sg, sb) - Math.min(sr, sg, sb) <= 14
    const tint = isMono ? 0 : 1
    root.setProperty('--mov-base', mixNeutral(20, sr, sg, sb, 0.035 * tint))
    root.setProperty('--mov-rail-bg', mixNeutral(27, sr, sg, sb, 0.04 * tint))
    root.setProperty('--mov-side-bg', mixNeutral(29, sr, sg, sb, 0.04 * tint))
    root.setProperty('--mov-surface', mixNeutral(34, sr, sg, sb, 0.045 * tint))
    root.setProperty('--mov-footer-bg', mixNeutral(36, sr, sg, sb, 0.045 * tint))
    root.setProperty('--mov-text', mixNeutral(238, sr, sg, sb, isMono ? 0 : 0.04))
    root.setProperty('--mov-low', mixNeutral(212, sr, sg, sb, isMono ? 0 : 0.05))
    root.setProperty('--mov-sub', mixNeutral(164, sr, sg, sb, isMono ? 0 : 0.05))
    root.setProperty('--mov-line', isMono ? 'rgba(255, 255, 255, 0.095)' : `rgba(${mixChannel(230, sr, 0.16)}, ${mixChannel(230, sg, 0.16)}, ${mixChannel(230, sb, 0.16)}, 0.095)`)
    root.setProperty('--mov-hover', 'rgba(255, 255, 255, 0.048)')
    root.setProperty('--mov-accent', vars['--md-primary'])
    root.setProperty('--mov-accent-ink', vars['--md-on-primary'])
    if (!vars['--md-on-secondary-container']) {
      root.setProperty('--md-on-secondary-container', mixNeutral(232, sr, sg, sb, 0.14))
    }
    if (!vars['--md-on-tertiary-container']) {
      root.setProperty('--md-on-tertiary-container', mixNeutral(235, sr, sg, sb, 0.12))
    }
  } else {
    root.setProperty('--md-surface', mixNeutral(251, sr, sg, sb, 0.025))
    root.setProperty('--md-background', mixNeutral(251, sr, sg, sb, 0.025))
    root.setProperty('--md-surface-dim', mixNeutral(220, sr, sg, sb, 0.035))
    root.setProperty('--md-surface-container-lowest', 'rgb(255, 255, 255)')
    root.setProperty('--md-surface-container-low', mixNeutral(245, sr, sg, sb, 0.03))
    root.setProperty('--md-surface-container', mixNeutral(240, sr, sg, sb, 0.035))
    root.setProperty('--md-surface-container-high', mixNeutral(234, sr, sg, sb, 0.04))
    root.setProperty('--md-surface-container-highest', mixNeutral(228, sr, sg, sb, 0.045))
    root.setProperty('--md-surface-bright', mixNeutral(252, sr, sg, sb, 0.02))
    root.setProperty('--md-surface-variant', mixNeutral(226, sr, sg, sb, 0.05))
    root.setProperty('--md-on-surface-variant', mixNeutral(72, sr, sg, sb, 0.08))
    root.setProperty('--md-outline', mixNeutral(118, sr, sg, sb, 0.07))
    root.setProperty('--md-outline-variant', mixNeutral(198, sr, sg, sb, 0.07))
    const isMono = Math.max(sr, sg, sb) - Math.min(sr, sg, sb) <= 14
    const tint = isMono ? 0 : 1
    root.setProperty('--mov-base', mixNeutral(247, sr, sg, sb, 0.025 * tint))
    root.setProperty('--mov-rail-bg', mixNeutral(239, sr, sg, sb, 0.03 * tint))
    root.setProperty('--mov-side-bg', mixNeutral(242, sr, sg, sb, 0.028 * tint))
    root.setProperty('--mov-surface', mixNeutral(235, sr, sg, sb, 0.035 * tint))
    root.setProperty('--mov-footer-bg', mixNeutral(233, sr, sg, sb, 0.038 * tint))
    root.setProperty('--mov-text', mixNeutral(28, sr, sg, sb, isMono ? 0 : 0.06))
    root.setProperty('--mov-low', mixNeutral(64, sr, sg, sb, isMono ? 0 : 0.06))
    root.setProperty('--mov-sub', mixNeutral(108, sr, sg, sb, isMono ? 0 : 0.05))
    root.setProperty('--mov-line', isMono ? 'rgba(0, 0, 0, 0.11)' : `rgba(${mixChannel(42, sr, 0.18)}, ${mixChannel(42, sg, 0.18)}, ${mixChannel(42, sb, 0.18)}, 0.11)`)
    root.setProperty('--mov-hover', 'rgba(0, 0, 0, 0.05)')
    root.setProperty('--mov-accent', vars['--md-primary'])
    root.setProperty('--mov-accent-ink', vars['--md-on-primary'])
    if (!vars['--md-on-secondary-container']) {
      root.setProperty('--md-on-secondary-container', mixNeutral(28, sr, sg, sb, 0.18))
    }
    if (!vars['--md-on-tertiary-container']) {
      root.setProperty('--md-on-tertiary-container', mixNeutral(28, sr, sg, sb, 0.16))
    }
  }
}

/**
 * 仅视觉应用主题色 CSS 变量（不持久化）
 * @param isDark 直接传入避免 classList 读取导致强制 reflow
 */
export function applyThemeColorVisual(key: string, isDark?: boolean) {
  const scheme = THEME_COLORS.find(c => c.key === key)
  if (!scheme) return

  // 直接使用传入的 isDark，避免在 startViewTransition 回调内
  // 读取 classList（写后读会触发强制 reflow，是卡顿的主因）
  const dark = isDark ?? !document.documentElement.classList.contains('light-theme')
  const vars = dark ? scheme.dark : scheme.light
  applyThemeVars(vars, scheme.seed, dark)
}

/** 应用主题色到 CSS 变量（含持久化）。非 ripple 路径，套 300ms 平滑过渡 */
export function applyThemeColor(key: string, isDark?: boolean, persist = true) {
  beginSmoothThemeTransition()
  applyThemeColorVisual(key, isDark)
  if (persist) localStorage.setItem('theme-color', key)
}

/**
 * 带圆形扩散动画的主题色切换
 * 参考 Android 端 pending state 模式：先切换视觉 -> 异步持久化
 */
export async function switchThemeColorWithRipple(key: string, x: number, y: number, persist = true) {
  if (!(document as any).startViewTransition) {
    applyThemeColor(key, undefined, persist)
    return
  }

  const maxRadius = Math.hypot(
    Math.max(x, window.innerWidth - x),
    Math.max(y, window.innerHeight - y),
  )

  // 预计算当前 dark/light 状态，避免 transition 回调中读 classList
  const isDark = !document.documentElement.classList.contains('light-theme')
  // ripple 与平滑过渡互斥：清掉可能残留的 theme-switching
  const root = document.documentElement
  cancelSmoothThemeTransition()
  root.classList.add('theme-ripple-active')
  root.style.setProperty('--theme-ripple-x', `${x}px`)
  root.style.setProperty('--theme-ripple-y', `${y}px`)
  root.style.setProperty('--theme-ripple-r', '0px')

  const transition = (document as any).startViewTransition(() => {
    // 仅做视觉切换，不含 localStorage 写入
    applyThemeColorVisual(key, isDark)
  })

  // 异步持久化，不阻塞动画关键路径
  if (persist) queueMicrotask(() => localStorage.setItem('theme-color', key))

  try {
    await transition.ready
    root.style.setProperty('--theme-ripple-r', `${maxRadius}px`)
    const anim = root.animate(
      {
        clipPath: [
          `circle(0px at ${x}px ${y}px)`,
          `circle(${maxRadius}px at ${x}px ${y}px)`,
        ],
      },
      {
        duration: 240,
        easing: 'cubic-bezier(0.2, 0, 0, 1)',
        pseudoElement: '::view-transition-new(root)',
      },
    )
    await Promise.race([
      anim.finished.catch(() => {}),
      new Promise<void>(resolve => setTimeout(resolve, 260)),
    ])
    await transition.finished.catch(() => {})
  } catch {
    // 中断无影响
  } finally {
    root.classList.remove('theme-ripple-active')
    root.style.removeProperty('--theme-ripple-x')
    root.style.removeProperty('--theme-ripple-y')
    root.style.removeProperty('--theme-ripple-r')
  }
}

/** 获取已保存的主题色 */
export function getSavedThemeColor(): string {
  return localStorage.getItem('theme-color') || 'gold'
}

/** 关闭动态取色时恢复到已保存的预设主题色（仅视觉，不持久化） */
export function clearDynamicThemeColor(isDark?: boolean) {
  applyThemeColorVisual(getSavedThemeColor(), isDark)
}
