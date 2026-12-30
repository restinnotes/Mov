// Native owns the pending document queue, including events delivered before Vue mounts.
// Never take file paths from a notification payload or request a new filesystem scope.
export interface OpenFileBatch<T> {
  tracks: T[]
  skipped: { path: string; reason: string }[]
}

export function queueWithOpenFiles<T extends { id: string }>(queue: T[], tracks: T[]) {
  const unique = new Map(tracks.map(track => [track.id, track]))
  const first = unique.keys().next()
  if (first.done) return null
  // Preserve the old queue and put this selection together, in Finder's order.
  return { queue: [...queue.filter(track => !unique.has(track.id)), ...unique.values()], firstId: first.value }
}

interface MacDesktopHooks<T> {
  listen: (name: string, callback: () => void) => Promise<() => void>
  take: () => Promise<OpenFileBatch<T>>
  opened: (batch: OpenFileBatch<T>) => void
  settings: () => void
  help: () => void
  flush: () => Promise<void>
  completeQuit: () => Promise<void>
  failed: (which: 'listen' | 'open') => void
}

export function connectMacDesktop<T>(hooks: MacDesktopHooks<T>) {
  let disposed = false
  let ready = false
  let requested = false
  let reading = false
  let quitting = false
  let listenerErrorReported = false
  const stops: (() => void)[] = []

  async function readFiles() {
    requested = true
    if (!ready || reading || disposed || quitting) return
    reading = true
    const batch: OpenFileBatch<T> = { tracks: [], skipped: [] }
    let failed = false
    do {
      requested = false
      try {
        const next = await hooks.take()
        batch.tracks.push(...next.tracks)
        batch.skipped.push(...next.skipped)
      } catch { failed = true }
    } while (requested && !disposed && !quitting)
    reading = false
    if (failed && !disposed && !quitting) hooks.failed('open')
    if (!disposed && !quitting && (batch.tracks.length || batch.skipped.length)) hooks.opened(batch)
  }

  async function quit() {
    if (quitting || disposed) return
    quitting = true
    // The native app also has a bounded fallback for an unresponsive webview.
    try { await hooks.flush() } catch { /* Always acknowledge quit. */ }
    finally { await hooks.completeQuit().catch(() => {}) }
  }

  async function on(name: string, callback: () => void) {
    try {
      const stop = await hooks.listen(name, callback)
      if (disposed) stop()
      else stops.push(stop)
    } catch {
      if (!disposed && !listenerErrorReported) hooks.failed('listen')
      listenerErrorReported = true
    }
  }
  const openListener = on('native:open-files', readFiles)
  void on('native:settings', hooks.settings)
  void on('native:help', hooks.help)
  void on('native:quit-requested', quit)

  return {
    async playerReady() {
      // Subscribe first, THEN drain even if no JS event was observed (cold launch).
      await openListener
      ready = true
      await readFiles()
    },
    dispose() {
      disposed = true
      for (const stop of stops.splice(0)) stop()
    },
  }
}
