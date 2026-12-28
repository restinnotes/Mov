export interface Checkpoint {
  status: 'playing' | 'paused' | 'ended'
  positionMs: number
  speed: number
  updatedAt: number
}

export function estimatePlayback(state: Checkpoint, durationMs: number, now: number) {
  const age = Math.max(0, now - state.updatedAt)
  const live = state.status === 'playing' && age < 90_000
  const position = Math.round(state.positionMs + (live ? age * state.speed : 0))
  const positionMs = durationMs > 0 ? Math.min(durationMs, position) : position
  return { live, positionMs, resumeMs: Math.max(0, positionMs - (live ? 3000 : 0)) }
}
