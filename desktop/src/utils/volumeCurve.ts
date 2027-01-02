/**
 * 音量条手感曲线（人耳感知映射）
 *
 * 后端与 settings.volume 仍保存线性振幅增益 0..=1，保持兼容性；
 * UI 滑条使用二次幂曲线映射：
 *   gain = slider^2, slider = sqrt(gain)
 * - 滑条 50% -> 振幅 0.25 (-12 dB)，接近人耳感知的「一半响度」
 * - 低音量区 (0%~20%) 更细腻，高音量区过渡自然
 * - 0% 精确静音，100% 精确为 1.0 (0 dB 原声)
 */

export function sliderToGain(slider: number): number {
  const s = Number.isFinite(slider) ? Math.max(0, Math.min(1, slider)) : 1
  return s * s
}

export function gainToSlider(gain: number): number {
  const g = Number.isFinite(gain) ? Math.max(0, Math.min(1, gain)) : 1
  return Math.sqrt(g)
}

export function gainToSliderPct(gain: number): number {
  return Math.round(gainToSlider(gain) * 100)
}

export function sliderPctToGain(pct: number): number {
  return sliderToGain(pct / 100)
}

export function linearGainToDb(gain: number): number {
  if (!Number.isFinite(gain) || gain <= 1e-6) return -120
  return 20 * Math.log10(gain)
}

export function dbToLinearGain(db: number): number {
  if (!Number.isFinite(db)) return 1
  return Math.pow(10, db / 20)
}

export function formatGainDb(gain: number): string {
  const db = linearGainToDb(gain)
  if (Math.abs(db) < 0.05) return '0.0 dB'
  return `${db > 0 ? '+' : ''}${db.toFixed(1)} dB`
}
