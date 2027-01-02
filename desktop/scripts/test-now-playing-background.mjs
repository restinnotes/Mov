import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'

async function importTs(relPath) {
  const sourceUrl = new URL(relPath, import.meta.url)
  const source = await readFile(sourceUrl, 'utf8')
  const compiled = ts.transpileModule(source, {
    compilerOptions: {
      module: ts.ModuleKind.ES2022,
      target: ts.ScriptTarget.ES2022,
    },
  }).outputText
  const moduleUrl = `data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`
  return import(moduleUrl)
}

const { shouldShowDynamicBackground } = await importTs('../src/utils/nowPlayingBackground.ts')
const {
  normalizeNowPlayingBackgroundMode,
  isHyperBackgroundMode,
  targetFpsForBackgroundMode,
  resolveCoverBlurRadiusPx,
} = await importTs('../src/modules/playback/nowPlayingVisual.ts')
const { extractPalette } = await importTs('../src/utils/paletteExtractor.ts')

const palette = {
  shaderColors: [],
  lightOffset: 0,
  saturateOffset: 0,
  accentBg: [18, 18, 18],
  primaryColor: [18, 18, 18],
  dominant: [18, 18, 18],
  lightVibrant: [18, 18, 18],
  muted: [18, 18, 18],
  darkMuted: [18, 18, 18],
}

assert.equal(shouldShowDynamicBackground(false, true, palette), false)
assert.equal(shouldShowDynamicBackground(true, false, palette), false)
assert.equal(shouldShowDynamicBackground(true, true, null), false)
assert.equal(shouldShowDynamicBackground(true, true, palette), true)

// 默认值应为纯色强调（solid_accent），旧封面模糊开关可平滑迁移
assert.equal(normalizeNowPlayingBackgroundMode(undefined, false), 'solid_accent')
assert.equal(normalizeNowPlayingBackgroundMode(undefined, true), 'cover_blur')
assert.equal(normalizeNowPlayingBackgroundMode('HYPER_FULL', false), 'hyper_full')
assert.equal(isHyperBackgroundMode('solid_accent'), false)
assert.equal(isHyperBackgroundMode('hyper_balanced'), true)
assert.equal(targetFpsForBackgroundMode('hyper_balanced'), 24)
assert.equal(targetFpsForBackgroundMode('hyper_full'), 60)
assert.equal(targetFpsForBackgroundMode('solid_accent'), 0)

// 模糊半径：旧版 1.5 默认值兜底到柔和值，120 正常映射到 CSS 像素
assert.equal(resolveCoverBlurRadiusPx(0), 0)
assert.equal(resolveCoverBlurRadiusPx(1.5), 65)
assert.equal(resolveCoverBlurRadiusPx(120), 78)

function makeImageData(width, height, fillFn) {
  const data = new Uint8ClampedArray(width * height * 4)
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const idx = (y * width + x) * 4
      const [r, g, b] = fillFn(x, y)
      data[idx] = r
      data[idx + 1] = g
      data[idx + 2] = b
      data[idx + 3] = 255
    }
  }
  return { data, width, height }
}

// 1) 纯黑白灰阶封面：严禁染粉，saturateOffset === 0 且 5 个角色保持低色差中性灰阶
const monoPalette = extractPalette(makeImageData(40, 40, (x, y) => {
  const v = ((x + y) % 2 === 0) ? 38 : 212
  return [v, v, v]
}), 16, true)
assert.equal(monoPalette.isMonochrome, true)
assert.equal(monoPalette.saturateOffset, 0)
for (const [r, g, b] of monoPalette.shaderColors) {
  assert.ok(Math.max(r, g, b) - Math.min(r, g, b) <= 10, `mono color drifted: ${r},${g},${b}`)
}

// 2) 大面积蓝色主体 + 4% 侧边红条：主色应选蓝色而不是被小红条劫持
const bachLikePalette = extractPalette(makeImageData(100, 100, (x) => {
  if (x < 4) return [233, 17, 12] // 4% red edge
  if (x < 56) return [42, 92, 168] // 52% blue body
  if (x < 72) return [64, 118, 192] // 16% lighter blue
  return [238, 232, 220] // neutral cream panel
}), 16, true)
assert.equal(bachLikePalette.isMonochrome, false)
const [pr, pg, pb] = bachLikePalette.primaryColor
assert.ok(pb > pr && pb > pg, `expected blue primary, got ${pr},${pg},${pb}`)

console.log('now playing background tests passed')
