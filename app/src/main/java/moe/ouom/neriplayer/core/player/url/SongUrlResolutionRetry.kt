package moe.ouom.neriplayer.core.player.url

import kotlinx.coroutines.delay
import moe.ouom.neriplayer.core.player.model.SongUrlResult

internal const val SONG_URL_RESOLUTION_RETRY_COUNT = 5
// YouTube 内部自带多 client/locale/NewPipe 回退与两轮 attempt，外层再套 5 次会把不可播等待放大成几分钟转圈
internal const val YOUTUBE_SONG_URL_RESOLUTION_RETRY_COUNT = 1
private const val SONG_URL_RESOLUTION_RETRY_DELAY_MS = 250L

internal fun resolveSongUrlRetryCount(isYouTubeTrack: Boolean): Int {
    return if (isYouTubeTrack) {
        YOUTUBE_SONG_URL_RESOLUTION_RETRY_COUNT
    } else {
        SONG_URL_RESOLUTION_RETRY_COUNT
    }
}

internal suspend fun retrySongUrlResolution(
    retryCount: Int = SONG_URL_RESOLUTION_RETRY_COUNT,
    shouldRetry: (SongUrlResult) -> Boolean = { it is SongUrlResult.Failure },
    delayBeforeRetry: suspend (retryNumber: Int) -> Unit = { retryNumber ->
        delay(SONG_URL_RESOLUTION_RETRY_DELAY_MS * retryNumber)
    },
    resolveAttempt: suspend (attempt: Int) -> SongUrlResult
): SongUrlResult {
    require(retryCount >= 0) { "retryCount must not be negative" }

    var result = resolveAttempt(0)
    repeat(retryCount) { retryIndex ->
        if (!shouldRetry(result)) return result
        val retryNumber = retryIndex + 1
        delayBeforeRetry(retryNumber)
        result = resolveAttempt(retryNumber)
    }
    return result
}

internal suspend fun resolveSongUrlOrWaitForAuthoritativeStream(
    shouldWaitForAuthoritativeStream: () -> Boolean,
    resolve: suspend () -> SongUrlResult
): SongUrlResult {
    if (shouldWaitForAuthoritativeStream()) {
        return SongUrlResult.WaitingForAuthoritativeStream
    }

    val result = resolve()
    return if (shouldWaitForAuthoritativeStream()) {
        SongUrlResult.WaitingForAuthoritativeStream
    } else {
        result
    }
}
