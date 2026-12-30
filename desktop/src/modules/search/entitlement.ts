// Conservative track playback entitlement classification for aggregate search.
// Only folds tracks that are CONFIRMED unplayable or VIP-gated without confirmed membership.
// Unknown / failed entitlement checks keep tracks visible in the main list.

export type QqEntitlementStatus = 'anonymous' | 'expired' | 'none' | 'vip' | 'svip' | 'unknown'
export type NeteaseEntitlementStatus = 'anonymous' | 'none' | 'vip' | 'unknown'

export interface SearchEntitlements {
  qq: QqEntitlementStatus
  netease: NeteaseEntitlementStatus
}

export type TrackPlayability = 'playable' | 'restricted' | 'unknown'

export function hasPaywallFlag(item: { source?: string; fee?: number | null }): boolean {
  const source = (item.source || '').toLowerCase()
  const fee = typeof item.fee === 'number' && Number.isFinite(item.fee) ? item.fee : null
  if (source === 'qq') return fee === 1 || fee === 2
  if (source === 'netease') return fee === 1 || fee === 4
  return false
}

export function playabilitySortOrder(
  item: { source?: string; fee?: number | null },
  playability: TrackPlayability,
): number {
  if (playability === 'restricted') return 2
  if (playability === 'unknown' && hasPaywallFlag(item)) return 1
  return 0
}

export const UNKNOWN_ENTITLEMENTS: SearchEntitlements = {
  qq: 'unknown',
  netease: 'unknown',
}

export function classifyTrackPlayability(
  item: { source?: string; fee?: number | null },
  entitlements: SearchEntitlements,
): TrackPlayability {
  const source = (item.source || '').toLowerCase()
  const fee = typeof item.fee === 'number' && Number.isFinite(item.fee) ? item.fee : null

  if (source === 'qq') {
    if (fee === 2) return 'restricted'
    if (fee === 1) {
      if (entitlements.qq === 'vip' || entitlements.qq === 'svip') return 'playable'
      if (entitlements.qq === 'anonymous' || entitlements.qq === 'expired' || entitlements.qq === 'none') {
        return 'restricted'
      }
      return 'unknown'
    }
    return fee === 0 ? 'playable' : 'unknown'
  }

  if (source === 'netease') {
    // A logged-in listener may own a paid album independently of membership.
    if (fee === 4) return entitlements.netease === 'anonymous' ? 'restricted' : 'unknown'
    if (fee === 1) {
      if (entitlements.netease === 'vip') return 'playable'
      if (entitlements.netease === 'anonymous' || entitlements.netease === 'none') {
        return 'restricted'
      }
      return 'unknown'
    }
    return fee === 0 || fee === 8 ? 'playable' : 'unknown'
  }

  // Bilibili / YouTube public search items do not carry paywall entitlement flags at search time.
  return 'playable'
}
