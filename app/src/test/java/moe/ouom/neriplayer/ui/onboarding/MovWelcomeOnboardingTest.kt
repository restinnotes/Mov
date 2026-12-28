package moe.ouom.neriplayer.ui.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovWelcomeOnboardingTest {

    @Test
    fun `fresh install with no cloud platforms or history shows Mov welcome onboarding`() {
        assertTrue(
            shouldShowMovWelcomeOnboarding(
                completed = false,
                hasMovCloud = false,
                hasAnyPlatformAuth = false,
                hasPlayHistory = false
            )
        )
    }

    @Test
    fun `completed onboarding never auto shows again`() {
        assertFalse(
            shouldShowMovWelcomeOnboarding(
                completed = true,
                hasMovCloud = false,
                hasAnyPlatformAuth = false,
                hasPlayHistory = false
            )
        )
    }

    @Test
    fun `existing active user upgrading is not interrupted by first-run onboarding`() {
        assertFalse(
            shouldShowMovWelcomeOnboarding(
                completed = false,
                hasMovCloud = true,
                hasAnyPlatformAuth = false,
                hasPlayHistory = false
            )
        )
        assertFalse(
            shouldShowMovWelcomeOnboarding(
                completed = false,
                hasMovCloud = false,
                hasAnyPlatformAuth = true,
                hasPlayHistory = false
            )
        )
        assertFalse(
            shouldShowMovWelcomeOnboarding(
                completed = false,
                hasMovCloud = false,
                hasAnyPlatformAuth = false,
                hasPlayHistory = true
            )
        )
    }
}
