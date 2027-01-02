import { invoke } from '@tauri-apps/api/core'

let perfEnabledCache: boolean | null = null
let perfCheckPromise: Promise<boolean> | null = null
let pendingClickStartedAt = 0

function isTauriRuntime(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window
}

export async function isPerfEnabled(): Promise<boolean> {
  if (!isTauriRuntime()) return false
  if (perfEnabledCache !== null) return perfEnabledCache
  if (!perfCheckPromise) {
    perfCheckPromise = invoke<boolean>('is_perf_enabled')
      .then((enabled) => {
        perfEnabledCache = Boolean(enabled)
        return perfEnabledCache
      })
      .catch(() => {
        perfEnabledCache = false
        return false
      })
  }
  return perfCheckPromise
}

export function emitPerfEvent(event: string, fields: Record<string, unknown>): void {
  if (!isTauriRuntime()) return
  if (perfEnabledCache === false) return
  if (perfEnabledCache === true) {
    void invoke('record_perf_event', { event, fields }).catch(() => {})
    return
  }
  void isPerfEnabled().then((enabled) => {
    if (enabled) {
      void invoke('record_perf_event', { event, fields }).catch(() => {})
    }
  })
}

export function markPlaybackClickStart(): void {
  pendingClickStartedAt = performance.now()
}

export function consumePlaybackClickWaitMs(nowMs = performance.now()): number {
  if (pendingClickStartedAt <= 0) return 0
  const delta = nowMs - pendingClickStartedAt
  pendingClickStartedAt = 0
  if (delta < 0 || delta > 15_000) return 0
  return Math.round(delta)
}

export function classifySearchErrorOutcome(err: unknown): string {
  const msg = err instanceof Error ? err.message : String(err ?? '')
  if (msg.includes('-412') || msg.includes('412') || /risk|风控/i.test(msg)) return 'rate_limited'
  if (/timeout|timed out|deadline/i.test(msg)) return 'timeout'
  return 'error'
}
