package moe.ouom.neriplayer.ui.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.atomic.AtomicLong
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.data.traffic.hasLikelyInternetAccess

private const val TAG = "NERI-OfflineMode"
private const val NETWORK_STATE_SETTLE_RECHECK_MS = 300L

internal fun shouldApplyOfflineModeUpdate(
    lifecycleState: Lifecycle.State,
    nextOffline: Boolean,
    deferOfflineTransition: Boolean = false
): Boolean {
    if (!nextOffline) return true
    if (deferOfflineTransition) return false
    return lifecycleState.isAtLeast(Lifecycle.State.STARTED)
}

@Composable
fun rememberOfflineModeState(): State<Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val appContext = remember(context) { context.applicationContext }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val offlineState = remember(appContext) {
        mutableStateOf(!appContext.hasLikelyInternetAccess())
    }

    DisposableEffect(appContext, lifecycleOwner) {
        val connectivityManager = appContext.getSystemService(ConnectivityManager::class.java)
        if (connectivityManager == null) {
            offlineState.value = true
            onDispose { }
        } else {
            val lifecycle = lifecycleOwner.lifecycle
            val evaluationGeneration = AtomicLong(0L)
            var disposed = false

            fun applyOfflineStateOnMainThread(
                generation: Long,
                nextOffline: Boolean,
                reason: String,
                deferOfflineTransition: Boolean
            ) {
                if (disposed || generation != evaluationGeneration.get()) return
                if (
                    !shouldApplyOfflineModeUpdate(
                        lifecycleState = lifecycle.currentState,
                        nextOffline = nextOffline,
                        deferOfflineTransition = deferOfflineTransition
                    )
                ) {
                    return
                }
                val previous = offlineState.value
                if (previous != nextOffline) {
                    NPLogger.d(TAG, "offlineMode changed: $previous -> $nextOffline (reason=$reason)")
                    offlineState.value = nextOffline
                }
            }

            fun updateOfflineState(
                reason: String,
                callbackNetwork: Network? = null,
                callbackCapabilities: NetworkCapabilities? = null,
                deferOfflineTransition: Boolean = false
            ) {
                val generation = evaluationGeneration.incrementAndGet()
                val nextOffline = !connectivityManager.hasLikelyInternetAccess(
                    callbackNetwork = callbackNetwork,
                    callbackCapabilities = callbackCapabilities
                )
                if (disposed) return

                if (Looper.myLooper() == Looper.getMainLooper()) {
                    applyOfflineStateOnMainThread(
                        generation = generation,
                        nextOffline = nextOffline,
                        reason = reason,
                        deferOfflineTransition = deferOfflineTransition
                    )
                } else {
                    mainHandler.post {
                        applyOfflineStateOnMainThread(
                            generation = generation,
                            nextOffline = nextOffline,
                            reason = reason,
                            deferOfflineTransition = deferOfflineTransition
                        )
                    }
                }
            }

            val settleRecheckRunnable = Runnable {
                if (!disposed) {
                    updateOfflineState(reason = "settle_recheck")
                }
            }

            fun updateOfflineStateAfterSettled(
                reason: String,
                callbackNetwork: Network? = null,
                callbackCapabilities: NetworkCapabilities? = null,
                deferOfflineTransition: Boolean = false
            ) {
                updateOfflineState(
                    reason = reason,
                    callbackNetwork = callbackNetwork,
                    callbackCapabilities = callbackCapabilities,
                    deferOfflineTransition = deferOfflineTransition
                )
                mainHandler.removeCallbacks(settleRecheckRunnable)
                mainHandler.postDelayed(settleRecheckRunnable, NETWORK_STATE_SETTLE_RECHECK_MS)
            }

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    updateOfflineStateAfterSettled(
                        reason = "network_available",
                        callbackNetwork = network
                    )
                }

                override fun onLost(network: Network) {
                    updateOfflineStateAfterSettled(reason = "network_lost")
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    updateOfflineStateAfterSettled(
                        reason = "network_capabilities_changed",
                        callbackNetwork = network,
                        callbackCapabilities = networkCapabilities
                    )
                }

                override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                    updateOfflineStateAfterSettled(
                        reason = if (blocked) "network_blocked" else "network_unblocked",
                        callbackNetwork = network
                    )
                }
            }

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        updateOfflineStateAfterSettled(
                            reason = "lifecycle_start",
                            deferOfflineTransition = true
                        )
                    }

                    Lifecycle.Event.ON_RESUME -> {
                        updateOfflineStateAfterSettled(
                            reason = "lifecycle_resume",
                            deferOfflineTransition = true
                        )
                    }

                    else -> Unit
                }
            }

            lifecycle.addObserver(lifecycleObserver)
            updateOfflineState(reason = "initial")
            val registered = runCatching {
                connectivityManager.registerDefaultNetworkCallback(callback)
                true
            }.getOrDefault(false)

            onDispose {
                disposed = true
                mainHandler.removeCallbacks(settleRecheckRunnable)
                lifecycle.removeObserver(lifecycleObserver)
                if (registered) {
                    runCatching {
                        connectivityManager.unregisterNetworkCallback(callback)
                    }
                }
            }
        }
    }

    return offlineState
}
