package moe.ouom.neriplayer.core.classical

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MovPerfDiagnosticsTest {
    private val events = mutableListOf<String>()
    private var clockMs = 1_000L

    @Before
    fun setUp() {
        events.clear()
        clockMs = 1_000L
        MovPerfDiagnostics.configureForTests(
            enabled = true,
            clockMsProvider = { clockMs },
            sink = { events += it }
        )
    }

    @After
    fun tearDown() {
        MovPerfDiagnostics.configureForTests(enabled = null)
    }

    @Test
    fun disabledByDefaultEmitsNothing() {
        MovPerfDiagnostics.configureForTests(
            enabled = false,
            clockMsProvider = { clockMs },
            sink = { events += it }
        )
        assertEquals(-1L, MovPerfDiagnostics.captureElapsedMsIfEnabled())
        MovPerfDiagnostics.onAppCreateStart()
        MovPerfDiagnostics.onFirstFrameRendered()
        MovPerfDiagnostics.onPlaybackIntent(1L, "bili", 0L, "LOCAL")
        MovPerfDiagnostics.onPrefetchCompleted("k1", 1024L)
        MovPerfDiagnostics.onTrimMemory(20, false)
        assertTrue(events.isEmpty())
    }

    @Test
    fun recordsStartupAndGranularTtfaSubStagesWithFirstWriteWinsResolutionPath() {
        MovPerfDiagnostics.onAppCreateStart()
        clockMs += 245L
        MovPerfDiagnostics.onFirstFrameRendered()
        // Repeated call should be ignored
        clockMs += 50L
        MovPerfDiagnostics.onFirstFrameRendered()

        val intentAt = MovPerfDiagnostics.captureElapsedMsIfEnabled()
        clockMs += 5L
        MovPerfDiagnostics.onPlaybackIntent(
            requestToken = 7L,
            source = "bili",
            resumePositionMs = 0L,
            commandSource = "LOCAL",
            intentElapsedMs = intentAt
        )
        clockMs += 115L
        MovPerfDiagnostics.onUrlResolved(7L, "bili", "prefetch_hit")
        // Second resolution for same token (fallback hook) must not overwrite prefetch_hit
        clockMs += 10L
        MovPerfDiagnostics.onUrlResolved(7L, "bili", "network")
        clockMs += 12L
        MovPerfDiagnostics.onMainThreadMountEntered(7L)
        clockMs += 8L
        MovPerfDiagnostics.onMediaPrepared(7L)
        clockMs += 140L
        MovPerfDiagnostics.onPlaybackReady(7L)
        clockMs += 40L
        MovPerfDiagnostics.onFirstAudioPlaying(7L)
        clockMs += 60L
        MovPerfDiagnostics.onFirstAudioProgressAdvanced(7L)

        // Mid-track rebuffer after first audio
        clockMs += 5_000L
        MovPerfDiagnostics.onPlaybackBuffering(7L)
        clockMs += 420L
        MovPerfDiagnostics.onPlaybackReady(7L)

        assertTrue(events.any { it == "event=first_frame_rendered appCreateToFirstFrameMs=245" })
        assertEquals(1, events.count { it.startsWith("event=first_frame_rendered") })
        assertEquals(1, events.count { it.startsWith("event=ttfa_url_resolved") })
        assertTrue(
            events.any {
                it.startsWith("event=ttfa_intent token=7 source=bili resumePosMs=0 cmd=LOCAL ") &&
                    it.contains("totalPreMs=5")
            }
        )
        assertTrue(
            events.any {
                it == "event=ttfa_media_prepared token=7 sinceIntentMs=150 resolveToPrepareMs=30 " +
                    "mainDispatchMs=22 prepareCallMs=8"
            }
        )
        assertTrue(
            events.any {
                it == "event=ttfa_first_audio token=7 source=bili path=prefetch_hit " +
                    "ttfaMs=330 clickToAudioMs=330 preIntentMs=0 resolveMs=120 retries=0 " +
                    "mainDispatchMs=22 prepareCallMs=8 prepareToReadyMs=140 prepareToAudioMs=180"
            }
        )
        assertTrue(
            events.any {
                it == "event=ttfa_audio_advanced token=7 source=bili path=prefetch_hit " +
                    "totalToAdvanceMs=390 clickToAdvanceMs=390 preIntentMs=0 playingToAdvanceMs=60"
            }
        )
        assertTrue(
            events.any {
                it == "event=playback_rebuffer_end token=7 source=bili durationMs=420 " +
                    "trackRebufferCount=1 sessionRebufferCount=1 sessionRebufferMs=420"
            }
        )
    }

    @Test
    fun tracksProgressiveSearchTtfrClickPreWaitAndManualSeekWithoutFalseRebuffer() {
        MovPerfDiagnostics.onSearchStarted(11L, "single", "bilibili")
        clockMs += 25L
        MovPerfDiagnostics.onSearchCatalogReady(11L, "bilibili", 25L)
        clockMs += 400L
        MovPerfDiagnostics.onSearchFirstResult(11L, "bilibili", itemCount = 20, variantIndex = 0)
        clockMs += 1_200L
        MovPerfDiagnostics.onSearchCompleted(11L, "single", "bilibili", itemCount = 45, expandedCount = 2, outcome = "ok")

        assertTrue(
            events.any {
                it == "event=search_perf req=11 mode=single source=bilibili catalogMs=25 " +
                    "ttfrMs=425 fullMs=1625 items=45 expanded=2 outcome=ok detail=none"
            }
        )

        MovPerfDiagnostics.markPlaybackClickStart()
        clockMs += 180L
        val intentAt = MovPerfDiagnostics.captureElapsedMsIfEnabled()
        MovPerfDiagnostics.onPlaybackIntent(9L, "bili", 0L, "LOCAL", intentElapsedMs = intentAt)
        clockMs += 100L
        MovPerfDiagnostics.onUrlResolved(9L, "bili", "network")
        MovPerfDiagnostics.onMainThreadMountEntered(9L)
        MovPerfDiagnostics.onMediaPrepared(9L)
        clockMs += 200L
        MovPerfDiagnostics.onPlaybackReady(9L)
        MovPerfDiagnostics.onFirstAudioPlaying(9L)

        // Manual seek buffering must emit seek_perf and NOT emit a false playback_rebuffer_end
        clockMs += 1_000L
        MovPerfDiagnostics.onSeekStarted(9L, "bili", fromMs = 1_000L, targetMs = 90_000L, urlRefresh = false)
        MovPerfDiagnostics.onPlaybackBuffering(9L)
        clockMs += 250L
        MovPerfDiagnostics.onPlaybackReady(9L)

        assertTrue(events.any { it.contains("event=ttfa_first_audio") && it.contains("preIntentMs=180") && it.contains("clickToAudioMs=480") })
        assertTrue(events.any { it == "event=seek_perf token=9 source=bili seekMs=250 jumpMs=89000 urlRefresh=false outcome=ok" })
        assertTrue(events.none { it.startsWith("event=playback_rebuffer_") })
    }

    @Test
    fun tracksPrefetchPendingAndSettledVsOverallHitRatesAccurately() {
        MovPerfDiagnostics.onPrefetchCompleted("songA", 1_572_864L)
        MovPerfDiagnostics.onPrefetchConsumed("songA")
        MovPerfDiagnostics.onPrefetchCompleted("songB", 1_572_864L)
        MovPerfDiagnostics.onPrefetchConsumed("songB")
        MovPerfDiagnostics.onPrefetchCompleted("songC", 1_572_864L)
        MovPerfDiagnostics.onPrefetchCompleted("songD", 1_572_864L)

        // Four completed, two consumed, two still pending -> settled=100% but overall=50%
        val afterFour = events.last()
        assertTrue(
            afterFour.contains("completed=4 consumed=2 wasted=0 pending=2") &&
                afterFour.contains("settledHitRatePct=100 overallHitRatePct=50") &&
                afterFour.contains("totalBytes=6291456 consumedBytes=3145728 wastedBytes=0")
        )

        // Cancelling a pending prefetch moves it from pending to wasted with wastedBytes accounted
        MovPerfDiagnostics.onPrefetchCancelled("songC", "replace_target")
        val afterCancel = events.last()
        assertTrue(
            afterCancel.contains("action=cancelled_replace_target") &&
                afterCancel.contains("completed=4 consumed=2 wasted=1 pending=1") &&
                afterCancel.contains("settledHitRatePct=66 overallHitRatePct=50") &&
                afterCancel.contains("wastedBytes=1572864")
        )
    }

    @Test
    fun tracksCacheLookupsPauseDriftAndPlaylistOpen() {
        MovPerfDiagnostics.onPartitionCacheLookup(hit = true)
        MovPerfDiagnostics.onPartitionCacheLookup(hit = false)
        MovPerfDiagnostics.onCoverColorLookup(hit = true)
        MovPerfDiagnostics.onPausePositionSync(120_000L, 720_000L, "notification_pause")
        MovPerfDiagnostics.onTrimMemory(level = 20, clearedImageAndColorCaches = false)
        MovPerfDiagnostics.onPlaylistOpenTiming(42L, 12L, 38L, 850, coldRepoInit = true)

        assertTrue(
            events.any {
                it == "event=cache_lookup cache=bili_partition hit=false hits=1 misses=1 hitRatePct=50"
            }
        )
        assertTrue(
            events.any {
                it == "event=pause_position_sync uiPosMs=120000 actualPosMs=720000 " +
                    "driftMs=600000 reason=notification_pause"
            }
        )
        assertTrue(
            events.any {
                it == "event=trim_memory level=20 clearedImageAndColor=false totalTrimEvents=1 totalImageClears=0"
            }
        )
        assertTrue(
            events.any {
                it == "event=playlist_open playlistId=42 initWaitMs=12 totalMs=38 tracks=850 coldInit=true"
            }
        )
    }
}
