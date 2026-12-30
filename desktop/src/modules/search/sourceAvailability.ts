// Lightweight runtime source availability tracker (NO VPN / IP / Geo detection).
// Records only the outcome of Mov.'s own real search/playback requests:
// - Auth / login / verification errors NEVER count as network failures.
// - After 2 consecutive network failures, pauses auto-requests briefly (60s -> 120s -> 300s).
// - Resets immediately on network change, explicit tab click, source re-enable, or manual retry.

export type SourceAvailabilityStatus = 'unknown' | 'ok' | 'unreachable'
export type PlaybackAvailabilityStatus = 'unknown' | 'ok' | 'failed'

export interface SourceAvailabilityRecord {
  searchStatus: SourceAvailabilityStatus
  playbackStatus: PlaybackAvailabilityStatus
  consecutiveNetworkFailures: number
  cooldownUntil: number
  lastSuccessAt: number | null
  lastFailureAt: number | null
}

const FAILURE_THRESHOLD = 2
const BASE_COOLDOWN_MS = 60_000
const MAX_COOLDOWN_MS = 5 * 60_000

const NETWORK_ERROR_RE =
  /timeout|timed out|dns|resolve|connect|connection|network|socket|unreachable|econn|enotfound|ehostunreach|ssl|tls|handshake|broken pipe|reset by peer|failed to fetch|os error 10060|os error 10061|os error 10051|os error 11001|os error 10054|error sending request/i

const AUTH_ERROR_RE =
  /not logged in|login|expired|unauthorized|auth|cookie|session|forbidden|401|403|qq_expired|bili_radar_login_required/i

export function isLikelyNetworkFailure(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err ?? '')
  if (!msg.trim()) return false
  if (AUTH_ERROR_RE.test(msg)) return false
  return NETWORK_ERROR_RE.test(msg)
}

export function createInitialAvailability(): SourceAvailabilityRecord {
  return {
    searchStatus: 'unknown',
    playbackStatus: 'unknown',
    consecutiveNetworkFailures: 0,
    cooldownUntil: 0,
    lastSuccessAt: null,
    lastFailureAt: null,
  }
}

export function computeCooldownMs(consecutiveFailures: number): number {
  if (consecutiveFailures < FAILURE_THRESHOLD) return 0
  const exponent = Math.min(consecutiveFailures - FAILURE_THRESHOLD, 3)
  return Math.min(BASE_COOLDOWN_MS * (2 ** exponent), MAX_COOLDOWN_MS)
}

export function recordSearchSuccess(
  record: SourceAvailabilityRecord,
  now = Date.now(),
): SourceAvailabilityRecord {
  return {
    ...record,
    searchStatus: 'ok',
    consecutiveNetworkFailures: 0,
    cooldownUntil: 0,
    lastSuccessAt: now,
  }
}

export function recordSearchFailure(
  record: SourceAvailabilityRecord,
  err: unknown,
  now = Date.now(),
): SourceAvailabilityRecord {
  if (!isLikelyNetworkFailure(err)) {
    return record
  }
  const failures = record.consecutiveNetworkFailures + 1
  const cooldownMs = computeCooldownMs(failures)
  return {
    ...record,
    searchStatus: cooldownMs > 0 ? 'unreachable' : record.searchStatus,
    consecutiveNetworkFailures: failures,
    cooldownUntil: cooldownMs > 0 ? now + cooldownMs : record.cooldownUntil,
    lastFailureAt: now,
  }
}

export function isSourceInCooldown(
  record: SourceAvailabilityRecord | undefined,
  now = Date.now(),
): boolean {
  return Boolean(record && record.cooldownUntil > now)
}

export function resetSourceAvailability(
  record: SourceAvailabilityRecord,
): SourceAvailabilityRecord {
  return {
    ...record,
    searchStatus: record.searchStatus === 'unreachable' ? 'unknown' : record.searchStatus,
    consecutiveNetworkFailures: 0,
    cooldownUntil: 0,
  }
}

export function recordPlaybackOutcome(
  record: SourceAvailabilityRecord,
  ok: boolean,
  now = Date.now(),
): SourceAvailabilityRecord {
  return {
    ...record,
    playbackStatus: ok ? 'ok' : 'failed',
    ...(ok ? { lastSuccessAt: now } : {}),
  }
}
