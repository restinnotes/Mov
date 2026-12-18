package moe.ouom.neriplayer.core.api.bili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class BiliPlaybackIds(val bvid: String, val cid: Long)

/**
 * Overlap playurl with view only for a saved BV/CID pair. View stays authoritative:
 * nothing from a different video or part is returned, even if its playurl finishes first.
 */
internal suspend fun <T : Any> resolveBiliAudioStreams(
    storedIds: BiliPlaybackIds?,
    speculationScope: CoroutineScope,
    resolveConfirmedIds: suspend () -> BiliPlaybackIds?,
    fetchStreams: suspend (BiliPlaybackIds) -> T
): T? {
    currentCoroutineContext().ensureActive()
    // OkHttp's blocking request may still be draining after cancellation. Keep it on the
    // player IO scope so discarding a speculative result never delays the correct part.
    val speculative = storedIds?.let { ids ->
        speculationScope.async {
            try {
                Result.success(fetchStreams(ids))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    try {
        val confirmed = resolveConfirmedIds() ?: return null
        currentCoroutineContext().ensureActive()
        if (speculative != null && confirmed == storedIds) {
            // A confirmed failure goes through the player's existing retry path.
            return speculative.await().getOrThrow()
        }
        speculative?.cancel()
        return fetchStreams(confirmed)
    } finally {
        speculative?.cancel()
    }
}
