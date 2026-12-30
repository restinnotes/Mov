import { readonly, ref } from 'vue'
import { useSettingsStore } from '@/stores/settings'

const INTERACTIVE_SELECTOR = 'button, a, input, select, textarea, [role="button"], [contenteditable]'
const DBLCLICK_HINT_DELAY_MS = 320

const hintRequested = ref(false)
let pendingHintTimer: ReturnType<typeof setTimeout> | null = null

export const trackClickHintRequested = readonly(hintRequested)

export function clearTrackClickHintRequest() {
  if (pendingHintTimer !== null) {
    clearTimeout(pendingHintTimer)
    pendingHintTimer = null
  }
  hintRequested.value = false
}

function scheduleTrackClickHint() {
  if (pendingHintTimer !== null) clearTimeout(pendingHintTimer)
  pendingHintTimer = setTimeout(() => {
    pendingHintTimer = null
    hintRequested.value = true
  }, DBLCLICK_HINT_DELAY_MS)
}

function isNestedInteractive(event: MouseEvent): boolean {
  if (!(event.target instanceof Element)) return false
  const hit = event.target.closest(INTERACTIVE_SELECTOR)
  return Boolean(hit && hit !== event.currentTarget)
}

function currentClickMode(): 'double' | 'single' {
  try {
    return useSettingsStore().trackClickMode
  } catch {
    return 'double'
  }
}

/** A row takes focus on click. Its own controls retain their native gestures. */
export function trackRowBindings(activate: () => void, selecting = false) {
  return {
    tabindex: 0,
    'data-track-row': '',
    onClick(event: MouseEvent) {
      // Existing playlist handlers toggle the checkbox while in selection mode.
      if (selecting) {
        if (event.detail <= 1) activate()
        return
      }
      if (event.button !== 0 || isNestedInteractive(event)) return
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return

      if (currentClickMode() === 'single') {
        if (event.detail <= 1) activate()
        return
      }
      if (event.detail === 1) {
        scheduleTrackClickHint()
      }
    },
    onDblclick(event: MouseEvent) {
      if (pendingHintTimer !== null) {
        clearTimeout(pendingHintTimer)
        pendingHintTimer = null
      }
      if (selecting || event.button !== 0 || isNestedInteractive(event)) return
      if (currentClickMode() === 'single') return
      activate()
    },
    onKeydown(event: KeyboardEvent) {
      if (event.target !== event.currentTarget || event.key !== 'Enter' || event.repeat) return
      event.preventDefault()
      activate()
    },
  }
}
