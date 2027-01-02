import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useSettingsStore } from '@/stores/settings'

/**
 * 响应式解析当前应用是否处于深色模式（同步跟随 settings.darkMode 与系统 prefers-color-scheme）。
 */
export function useResolvedDarkTheme() {
  const settings = useSettingsStore()
  const systemDark = ref(
    typeof window !== 'undefined' && typeof window.matchMedia === 'function'
      ? window.matchMedia('(prefers-color-scheme: dark)').matches
      : true,
  )

  let mql: MediaQueryList | null = null
  const onChange = (event: MediaQueryListEvent) => {
    systemDark.value = event.matches
  }

  onMounted(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return
    mql = window.matchMedia('(prefers-color-scheme: dark)')
    systemDark.value = mql.matches
    mql.addEventListener('change', onChange)
  })

  onBeforeUnmount(() => {
    mql?.removeEventListener('change', onChange)
    mql = null
  })

  const isDark = computed(() => {
    if (settings.darkMode === 'dark') return true
    if (settings.darkMode === 'light') return false
    return systemDark.value
  })

  return { isDark }
}
