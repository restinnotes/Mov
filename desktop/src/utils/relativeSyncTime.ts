import { ref } from 'vue'
import { t } from '@/i18n'

/**
 * Shared reactive wall-clock timestamp ticking every 30 s so relative sync
 * labels ("刚刚" -> "1 分钟前" -> "3 分钟前") update automatically while a
 * view stays mounted.
 */
const nowTick = ref(Date.now())

if (typeof window !== 'undefined') {
  window.setInterval(() => {
    nowTick.value = Date.now()
  }, 30_000)
}

export function formatRelativeSyncTime(ms: number): string {
  if (!ms || !Number.isFinite(ms)) return ''
  const diff = Math.max(0, nowTick.value - ms)
  if (diff < 60_000) return t('time.just_now')
  const minutes = Math.floor(diff / 60_000)
  if (minutes < 60) return t('time.minutes_ago', { n: minutes })
  const hours = Math.floor(diff / 3_600_000)
  if (hours < 24) return t('time.hours_ago', { n: hours })
  const days = Math.floor(diff / 86_400_000)
  return t('time.days_ago', { n: days })
}

export function formatExactSyncTime(ms: number): string {
  if (!ms || !Number.isFinite(ms)) return ''
  return new Date(ms).toLocaleString()
}
