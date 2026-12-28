package moe.ouom.neriplayer.core.api.bili

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class BiliSpeculativeAudioTest {
    private val stored = BiliPlaybackIds("BV1xxxxxxxxx", 101L)

    @Test
    fun `starts playurl before view completes and reuses the confirmed result`() = runTest {
        val requested = CompletableDeferred<BiliPlaybackIds>()
        val calls = mutableListOf<BiliPlaybackIds>()
        val result = resolveBiliAudioStreams(
            storedIds = stored,
            speculationScope = backgroundScope,
            resolveConfirmedIds = {
                assertEquals(stored, requested.await())
                stored
            },
            fetchStreams = { ids ->
                calls += ids
                requested.complete(ids)
                "audio of ${ids.cid}"
            }
        )

        assertEquals("audio of 101", result)
        assertEquals(listOf(stored), calls)
    }

    @Test
    fun `no saved pair keeps requests sequential`() = runTest {
        val events = mutableListOf<String>()
        val result = resolveBiliAudioStreams(
            storedIds = null,
            speculationScope = backgroundScope,
            resolveConfirmedIds = {
                events += "view"
                stored
            },
            fetchStreams = {
                events += "playurl"
                it.cid
            }
        )

        assertEquals(101L, result)
        assertEquals(listOf("view", "playurl"), events)
    }

    @Test
    fun `different part or video does not wait for an obsolete blocking request`() = runTest {
        for (confirmed in listOf(stored.copy(cid = 102L), stored.copy(bvid = "BV1yyyyyyyyy"))) {
            val started = CompletableDeferred<Unit>()
            val finishObsoleteRequest = CompletableDeferred<Unit>()
            val obsoleteFinished = CompletableDeferred<Unit>()
            val calls = mutableListOf<BiliPlaybackIds>()
            try {
                val result = resolveBiliAudioStreams(
                    storedIds = stored,
                    speculationScope = backgroundScope,
                    resolveConfirmedIds = {
                        started.await()
                        confirmed
                    },
                    fetchStreams = { ids ->
                        calls += ids
                        if (ids == stored) {
                            try {
                                withContext(NonCancellable) {
                                    started.complete(Unit)
                                    finishObsoleteRequest.await()
                                }
                            } finally {
                                obsoleteFinished.complete(Unit)
                            }
                        }
                        ids
                    }
                )

                assertEquals(confirmed, result)
                assertEquals(listOf(stored, confirmed), calls)
                assertFalse(obsoleteFinished.isCompleted)
            } finally {
                finishObsoleteRequest.complete(Unit)
            }
            obsoleteFinished.await()
        }
    }

    @Test
    fun `a speculative error does not replace the confirmed part`() = runTest {
        val fetched = CompletableDeferred<Unit>()
        val confirmed = stored.copy(cid = 102L)
        val result = resolveBiliAudioStreams(
            storedIds = stored,
            speculationScope = backgroundScope,
            resolveConfirmedIds = {
                fetched.await()
                confirmed
            },
            fetchStreams = { ids ->
                if (ids == stored) {
                    fetched.complete(Unit)
                    throw IOException("obsolete playurl failed")
                }
                ids.cid
            }
        )

        assertEquals(102L, result)
    }

    @Test
    fun `a confirmed playurl error reaches the existing retry path once`() = runTest {
        val failure = IOException("confirmed playurl failed")
        val calls = mutableListOf<BiliPlaybackIds>()
        val result = runCatching {
            resolveBiliAudioStreams(
                storedIds = stored,
                speculationScope = backgroundScope,
                resolveConfirmedIds = { stored },
                fetchStreams = { ids ->
                    calls += ids
                    throw failure
                }
            )
        }

        assertSame(failure, result.exceptionOrNull())
        assertEquals(listOf(stored), calls)
    }

    @Test
    fun `missing video details discard the speculative request`() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val result = resolveBiliAudioStreams<String>(
            storedIds = stored,
            speculationScope = backgroundScope,
            resolveConfirmedIds = {
                started.await()
                null
            },
            fetchStreams = {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
        )

        assertNull(result)
        stopped.await()
    }

    @Test
    fun `cancelling the playback caller also cancels its speculative request`() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val caller = launch {
            resolveBiliAudioStreams<String>(
                storedIds = stored,
                speculationScope = backgroundScope,
                resolveConfirmedIds = { awaitCancellation() },
                fetchStreams = {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                }
            )
        }

        started.await()
        caller.cancelAndJoin()
        stopped.await()
    }
}
