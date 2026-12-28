package moe.ouom.neriplayer.ui.network

import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineModeStatePolicyTest {
    @Test
    fun `background lifecycle ignores offline transition caused by background restriction`() {
        assertFalse(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.CREATED,
                nextOffline = true
            )
        )
    }

    @Test
    fun `foreground lifecycle applies offline transition immediately`() {
        assertTrue(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.STARTED,
                nextOffline = true
            )
        )
        assertTrue(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.RESUMED,
                nextOffline = true
            )
        )
    }

    @Test
    fun `online recovery always applies regardless of lifecycle or defer flag`() {
        assertTrue(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.CREATED,
                nextOffline = false,
                deferOfflineTransition = true
            )
        )
        assertTrue(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.STARTED,
                nextOffline = false,
                deferOfflineTransition = true
            )
        )
    }

    @Test
    fun `deferred foreground recheck waits for settle window before entering offline mode`() {
        assertFalse(
            shouldApplyOfflineModeUpdate(
                lifecycleState = Lifecycle.State.RESUMED,
                nextOffline = true,
                deferOfflineTransition = true
            )
        )
    }
}
