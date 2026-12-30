package moe.ouom.neriplayer.ui.viewmodel.tab

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource

enum class SourceReachability {
    UNKNOWN,
    OK,
    UNREACHABLE,
}

data class SourceAvailabilityRecord(
    val searchStatus: SourceReachability = SourceReachability.UNKNOWN,
    val playbackStatus: SourceReachability = SourceReachability.UNKNOWN,
    val consecutiveNetworkFailures: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val lastSuccessAtMs: Long? = null,
    val lastFailureAtMs: Long? = null,
)

/**
 * Pure, testable tracker for per-source reachability based only on real request outcomes.
 * Never probes VPN/IP/geo state and never treats auth/login failures as network failures.
 */
object SourceAvailabilityTracker {
    private const val FAILURE_THRESHOLD = 2
    private const val BASE_COOLDOWN_MS = 60_000L
    private const val MAX_COOLDOWN_MS = 5 * 60_000L

    private val authErrorRegex = Regex(
        """(?i)(not logged in|login|expired|unauthorized|auth|cookie|session|forbidden|401|403|qq_expired)""",
    )
    private val networkErrorRegex = Regex(
        """(?i)(timeout|timed out|dns|resolve|connect|connection|network|socket|unreachable|ssl|tls|handshake|broken pipe|reset by peer)""",
    )

    private val records = ConcurrentHashMap<ClassicalAggregateSource, SourceAvailabilityRecord>()

    fun isLikelyNetworkFailure(error: Throwable): Boolean {
        val message = error.message.orEmpty()
        if (authErrorRegex.containsMatchIn(message)) return false
        var cur: Throwable? = error
        while (cur != null) {
            when (cur) {
                is SocketTimeoutException,
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is SocketException,
                is SSLException,
                -> return true
                is IOException -> {
                    if (authErrorRegex.containsMatchIn(cur.message.orEmpty())) return false
                    if (networkErrorRegex.containsMatchIn(cur.message.orEmpty())) return true
                }
            }
            cur = cur.cause
        }
        return networkErrorRegex.containsMatchIn(message)
    }

    fun computeCooldownMs(consecutiveFailures: Int): Long {
        if (consecutiveFailures < FAILURE_THRESHOLD) return 0L
        val exp = (consecutiveFailures - FAILURE_THRESHOLD).coerceAtMost(3)
        return (BASE_COOLDOWN_MS shl exp).coerceAtMost(MAX_COOLDOWN_MS)
    }

    fun get(source: ClassicalAggregateSource): SourceAvailabilityRecord =
        records[source] ?: SourceAvailabilityRecord()

    fun isInCooldown(source: ClassicalAggregateSource, nowMs: Long = System.currentTimeMillis()): Boolean =
        get(source).cooldownUntilMs > nowMs

    fun recordSearchSuccess(source: ClassicalAggregateSource, nowMs: Long = System.currentTimeMillis()) {
        records.compute(source) { _, prev ->
            (prev ?: SourceAvailabilityRecord()).copy(
                searchStatus = SourceReachability.OK,
                consecutiveNetworkFailures = 0,
                cooldownUntilMs = 0L,
                lastSuccessAtMs = nowMs,
            )
        }
    }

    fun recordSearchFailure(
        source: ClassicalAggregateSource,
        error: Throwable,
        nowMs: Long = System.currentTimeMillis(),
    ): SourceAvailabilityRecord {
        if (!isLikelyNetworkFailure(error)) return get(source)
        return records.compute(source) { _, prev ->
            val current = prev ?: SourceAvailabilityRecord()
            val failures = current.consecutiveNetworkFailures + 1
            val cooldownMs = computeCooldownMs(failures)
            current.copy(
                searchStatus = if (cooldownMs > 0L) SourceReachability.UNREACHABLE else current.searchStatus,
                consecutiveNetworkFailures = failures,
                cooldownUntilMs = if (cooldownMs > 0L) nowMs + cooldownMs else current.cooldownUntilMs,
                lastFailureAtMs = nowMs,
            )
        }!!
    }

    fun recordPlaybackOutcome(source: ClassicalAggregateSource, ok: Boolean, nowMs: Long = System.currentTimeMillis()) {
        records.compute(source) { _, prev ->
            val current = prev ?: SourceAvailabilityRecord()
            current.copy(
                playbackStatus = if (ok) SourceReachability.OK else SourceReachability.UNREACHABLE,
                lastSuccessAtMs = if (ok) nowMs else current.lastSuccessAtMs,
            )
        }
    }

    fun reset(source: ClassicalAggregateSource) {
        records.computeIfPresent(source) { _, prev ->
            prev.copy(
                searchStatus = if (prev.searchStatus == SourceReachability.UNREACHABLE) SourceReachability.UNKNOWN else prev.searchStatus,
                consecutiveNetworkFailures = 0,
                cooldownUntilMs = 0L,
            )
        }
    }

    fun resetAll() {
        ClassicalAggregateSource.entries.forEach(::reset)
    }

    internal fun clearForTests() {
        records.clear()
    }
}
