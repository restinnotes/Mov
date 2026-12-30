import { onActivated, onDeactivated, onScopeDispose, readonly, ref, watch, type Ref } from 'vue'

const STORAGE_PREFIX = 'mov_coach_hint_v1_'

// Capture initial query flags once before createWebHistory() route pushes drop search params.
const INITIAL_SEARCH = typeof window !== 'undefined' ? window.location.search : ''

function isDemoStubMode(): boolean {
  if (import.meta.env.VITE_MOV_DEMO_STUB === 'true') return true
  if (!import.meta.env.DEV || typeof window === 'undefined') return false
  try {
    return new URLSearchParams(window.location.search).get('demoStub') === '1'
      || new URLSearchParams(INITIAL_SEARCH).get('demoStub') === '1'
  } catch {
    return false
  }
}

function isDemoHintsEnabled(): boolean {
  if (!import.meta.env.DEV || typeof window === 'undefined') return false
  try {
    return new URLSearchParams(window.location.search).get('demoHints') === '1'
      || new URLSearchParams(INITIAL_SEARCH).get('demoHints') === '1'
  } catch {
    return false
  }
}

export function resetDesktopCoachHints(): void {
  try {
    if (typeof localStorage === 'undefined') return
    const toRemove: string[] = []
    for (let i = 0; i < localStorage.length; i++) {
      const k = localStorage.key(i)
      if (k && k.startsWith(STORAGE_PREFIX)) toRemove.push(k)
    }
    for (const k of toRemove) localStorage.removeItem(k)
  } catch {
    // Ignore storage errors in restricted environments.
  }
}

function hasShown(storageKey: string): boolean {
  try {
    return typeof localStorage !== 'undefined' && localStorage.getItem(storageKey) === '1'
  } catch {
    return false
  }
}

function markShown(storageKey: string): void {
  try {
    if (typeof localStorage !== 'undefined') {
      localStorage.setItem(storageKey, '1')
    }
  } catch {
    // Ignore storage errors in restricted environments.
  }
}

/**
 * PlayerGestureGuide-style one-shot contextual hint.
 * Shows once when `active` becomes true (after next paint), persists in
 * localStorage, and dismisses non-blockingly on the first pointerdown or timeout.
 */
export function useMovCoachHint(
  key: string,
  active: Ref<boolean> | (() => boolean),
  durationMs = 4800,
  dismissOnOutsidePointer = true,
) {
  const storageKey = `${STORAGE_PREFIX}${key}`
  const visible = ref(false)
  let rafId = 0
  let timer: ReturnType<typeof setTimeout> | null = null
  let listening = false

  function isActive(): boolean {
    return typeof active === 'function' ? active() : active.value
  }

  function cleanupListeners() {
    if (rafId) {
      cancelAnimationFrame(rafId)
      rafId = 0
    }
    if (timer !== null) {
      clearTimeout(timer)
      timer = null
    }
    if (listening && typeof window !== 'undefined') {
      window.removeEventListener('pointerdown', onPointerDown, true)
      listening = false
    }
  }

  function dismiss() {
    cleanupListeners()
    visible.value = false
  }

  function onPointerDown() {
    dismiss()
  }

  function tryShow() {
    if (!isActive()) {
      dismiss()
      return
    }
    if (visible.value || rafId || (isDemoStubMode() && !isDemoHintsEnabled()) || hasShown(storageKey)) return
    if (typeof window === 'undefined') return

    rafId = requestAnimationFrame(() => {
      rafId = 0
      if (!isActive() || hasShown(storageKey)) return
      visible.value = true
      markShown(storageKey)
      if (dismissOnOutsidePointer) {
        window.addEventListener('pointerdown', onPointerDown, true)
        listening = true
      }
      timer = setTimeout(dismiss, durationMs)
    })
  }

  watch(
    isActive,
    (nowActive) => {
      if (!nowActive) {
        dismiss()
        return
      }
      tryShow()
    },
    { immediate: true },
  )

  onActivated(tryShow)
  onDeactivated(dismiss)
  onScopeDispose(cleanupListeners)

  return {
    visible: readonly(visible),
    dismiss,
  }
}
