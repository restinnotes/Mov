export type CoverAspectMode = 'square' | 'platform'

export const COVER_ASPECT_OVERRIDES_STORAGE = 'mov:cover-aspect-overrides-v1'
export const LEGACY_COVER_FULL_KEYS_STORAGE = 'mov:cover-full-keys-v1'

export function normalizeCoverAspectMode(value: unknown): CoverAspectMode {
  return value === 'platform' ? 'platform' : 'square'
}

export function loadCoverAspectOverrides(storage: Pick<Storage, 'getItem'> | null = typeof localStorage !== 'undefined' ? localStorage : null): Record<string, CoverAspectMode> {
  const overrides: Record<string, CoverAspectMode> = {}
  if (!storage) return overrides
  try {
    const legacyRaw = storage.getItem(LEGACY_COVER_FULL_KEYS_STORAGE)
    if (legacyRaw) {
      const legacyParsed = JSON.parse(legacyRaw)
      if (Array.isArray(legacyParsed)) {
        for (const item of legacyParsed) {
          if (typeof item === 'string' && item.length > 0) {
            overrides[item] = 'platform'
          }
        }
      }
    }
  } catch { /* ignore */ }
  try {
    const raw = storage.getItem(COVER_ASPECT_OVERRIDES_STORAGE)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        for (const [key, val] of Object.entries(parsed)) {
          if (key && (val === 'square' || val === 'platform')) {
            overrides[key] = val
          }
        }
      }
    }
  } catch { /* ignore */ }
  return overrides
}

export function saveCoverAspectOverrides(
  overrides: Record<string, CoverAspectMode>,
  storage: Pick<Storage, 'setItem'> | null = typeof localStorage !== 'undefined' ? localStorage : null,
): void {
  if (!storage) return
  try {
    storage.setItem(COVER_ASPECT_OVERRIDES_STORAGE, JSON.stringify(overrides))
  } catch { /* ignore */ }
}

export function resolveEffectiveCoverFullMode(
  globalMode: CoverAspectMode,
  trackKey: string | null,
  overrides: Readonly<Record<string, CoverAspectMode>>,
): boolean {
  if (trackKey && trackKey in overrides) {
    return overrides[trackKey] === 'platform'
  }
  return globalMode === 'platform'
}

export function updateCoverAspectOverride(
  overrides: Readonly<Record<string, CoverAspectMode>>,
  trackKey: string,
  wantFull: boolean,
  globalMode: CoverAspectMode,
): Record<string, CoverAspectMode> {
  const next: Record<string, CoverAspectMode> = { ...overrides }
  const desiredMode: CoverAspectMode = wantFull ? 'platform' : 'square'
  if (desiredMode === globalMode) {
    delete next[trackKey]
  } else {
    next[trackKey] = desiredMode
  }
  return next
}
