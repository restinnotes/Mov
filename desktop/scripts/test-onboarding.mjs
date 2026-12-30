import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import {
  MOV_ONBOARDING_DONE_KEY,
  shouldShowDesktopOnboarding,
  isDesktopOnboardingDone,
  markDesktopOnboardingDone,
} from '../src/modules/onboarding/movOnboarding.ts'

describe('movOnboarding', () => {
  it('shows onboarding on fresh install with no cloud, platforms, or history', () => {
    assert.equal(
      shouldShowDesktopOnboarding({
        completed: false,
        hasMovCloud: false,
        hasAnyPlatformAuth: false,
        hasPlayHistory: false,
      }),
      true,
    )
  })

  it('does not auto-show once completed', () => {
    assert.equal(
      shouldShowDesktopOnboarding({
        completed: true,
        hasMovCloud: false,
        hasAnyPlatformAuth: false,
        hasPlayHistory: false,
      }),
      false,
    )
  })

  it('replays onboarding once for existing active users upgrading to v2', () => {
    assert.equal(
      shouldShowDesktopOnboarding({
        completed: false,
        hasMovCloud: true,
        hasAnyPlatformAuth: false,
        hasPlayHistory: false,
      }),
      true,
    )
    assert.equal(
      shouldShowDesktopOnboarding({
        completed: false,
        hasMovCloud: false,
        hasAnyPlatformAuth: true,
        hasPlayHistory: false,
      }),
      true,
    )
    assert.equal(
      shouldShowDesktopOnboarding({
        completed: false,
        hasMovCloud: false,
        hasAnyPlatformAuth: false,
        hasPlayHistory: true,
      }),
      true,
    )
  })

  it('persists completion flag via storage adapter', () => {
    const map = new Map()
    const storage = {
      getItem: (k) => (map.has(k) ? map.get(k) : null),
      setItem: (k, v) => map.set(k, String(v)),
    }
    assert.equal(isDesktopOnboardingDone(storage), false)
    markDesktopOnboardingDone(storage)
    assert.equal(map.get(MOV_ONBOARDING_DONE_KEY), '1')
    assert.equal(isDesktopOnboardingDone(storage), true)
  })
})
