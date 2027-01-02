// Native Linux open-files bridge: Rust owns the pending inbox from cold-launch argv,
// .desktop %U launches, single-instance handoff, and drag-and-drop events.
export interface LinuxOpenFileBatch<T> {
  tracks: T[]
  skipped: { path: string; reason: string }[]
}

export interface LinuxDesktopHooks<T> {
  listen: (name: string, callback: () => void) => Promise<() => void>
  take: () => Promise<LinuxOpenFileBatch<T>>
  opened: (batch: LinuxOpenFileBatch<T>) => void
  failed: (which: 'listen' | 'open') => void
}

export function connectLinuxDesktop<T>(hooks: LinuxDesktopHooks<T>) {
  let disposed = false
  let ready = false
  let requested = false
  let reading = false
  let listenerErrorReported = false
  let stopOpenListener: (() => void) | null = null

  async function readFiles() {
    requested = true
    if (!ready || reading || disposed) return
    reading = true
    const batch: LinuxOpenFileBatch<T> = { tracks: [], skipped: [] }
    let failed = false
    do {
      requested = false
      try {
        const next = await hooks.take()
        batch.tracks.push(...next.tracks)
        batch.skipped.push(...next.skipped)
      } catch {
        failed = true
      }
    } while (requested && !disposed)
    reading = false
    if (failed && !disposed) hooks.failed('open')
    if (!disposed && (batch.tracks.length || batch.skipped.length)) hooks.opened(batch)
  }

  const openListener = (async () => {
    try {
      const stop = await hooks.listen('native:open-files', readFiles)
      if (disposed) stop()
      else stopOpenListener = stop
    } catch {
      if (!disposed && !listenerErrorReported) hooks.failed('listen')
      listenerErrorReported = true
    }
  })()

  return {
    async playerReady() {
      // Subscribe first, THEN drain even if no event arrived (cold CLI / file-manager launch).
      await openListener
      ready = true
      await readFiles()
    },
    dispose() {
      disposed = true
      stopOpenListener?.()
      stopOpenListener = null
    },
  }
}
