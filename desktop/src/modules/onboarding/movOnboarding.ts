export const MOV_ONBOARDING_DONE_KEY = 'mov:onboarding:v1:done'

export interface DesktopOnboardingCheckInput {
  completed: boolean
  hasMovCloud: boolean
  hasAnyPlatformAuth: boolean
  hasPlayHistory: boolean
}

export function shouldShowDesktopOnboarding(input: DesktopOnboardingCheckInput): boolean {
  if (input.completed) return false
  if (input.hasMovCloud || input.hasAnyPlatformAuth || input.hasPlayHistory) return false
  return true
}

export function isDesktopOnboardingDone(storage: Pick<Storage, 'getItem'> | null = typeof localStorage !== 'undefined' ? localStorage : null): boolean {
  try {
    return storage?.getItem(MOV_ONBOARDING_DONE_KEY) === '1'
  } catch {
    return false
  }
}

export function markDesktopOnboardingDone(storage: Pick<Storage, 'setItem'> | null = typeof localStorage !== 'undefined' ? localStorage : null): void {
  try {
    storage?.setItem(MOV_ONBOARDING_DONE_KEY, '1')
  } catch {
    // Ignore storage quota or privacy-mode errors.
  }
}

export function generateMovRecoveryCode(): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(32)), n => n.toString(16).padStart(2, '0'))
    .join('')
    .match(/.{8}/g)!
    .join('-')
}
