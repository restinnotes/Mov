package moe.ouom.neriplayer.core.classical.playlists

import kotlinx.coroutines.*
import moe.ouom.neriplayer.core.classical.catalog.*
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.SourceMeasure
import org.junit.Assert.*
import org.junit.Test

class HistoryTopicsTest {
    private val beethoven = Composer("lvb", "贝多芬")
    private val brahms = Composer("jb", "勃拉姆斯")
    private val conductor = Performer("wf", "富特文格勒", setOf("conductor"))
    private val pianist = Performer("as", "施纳贝尔", setOf("pianist"))
    private fun result(id: String, composer: Composer? = beethoven, group: String = id, page: Int? = null,
        workId: String? = "111", cluster: String? = null, performers: List<Performer> = listOf(pianist)) =
        RecordingRecognition(ContentKind.PERFORMANCE,
            PlayableSource(id, group, "选集", id, uploader = "上传者", partIndex = page),
            composer, listOfNotNull(workId?.let { Work(it, "作品 $it", composer?.id.orEmpty()) }),
            performers, cluster?.let(::PerformanceCluster))
    private fun heard(key: String, ms: Long = 60_000L, plays: Int = 1) = SourceMeasure(key, key, ms, plays)

    @Test fun rankingUsesTheShownMetricAndDuplicateSnapshotsAreNotNewListens() {
        val ev = mapOf("a" to result("a"), "b" to result("b", brahms, workId="98", performers=listOf(conductor)))
        val src = listOf(heard("b", 90, 8), heard("a", 110, 2), heard("b", 30, 2))
        fun selected(count: Boolean) = historyTopics(src,ev,count).filter { it.dimension == ListeningDimension.COMPOSER }
        assertEquals(listOf("lvb","jb"), selected(false).map { it.entityId })
        assertEquals(listOf("jb","lvb"), selected(true).map { it.entityId })
        assertEquals(90L, selected(true).first().milliseconds)
        assertEquals(8L, selected(true).first().plays)
        assertEquals(listOf("b"), selected(true).first().sourceKeys)
    }

    @Test fun exactlyThreeFacetsNoUploaderOrAmbiguousWorksEvenWithLongListening() {
        val good = result("yes")
        val multi = result("multi").copy(works=listOf(Work("a","A","lvb"), Work("b","B","lvb")))
        val evidence = mapOf("yes" to good, "multi" to multi,
            "lecture" to good.copy(kind=ContentKind.LECTURE), "other" to good.copy(kind=ContentKind.NON_CLASSICAL),
            "guess" to result("guess", composer=null, workId=null, performers=emptyList()).copy(candidates=listOf("unknown")))
        val topics = historyTopics(evidence.keys.map { heard(it) } + heard("no-catalog", 900_000L), evidence, false)
        assertEquals(setOf("COMPOSER:lvb","PERFORMER:as","WORK:111"), topics.map { it.key }.toSet())
        assertEquals(60_000L, topics.single { it.dimension == ListeningDimension.WORK }.milliseconds)
        assertEquals(120_000L, topics.single { it.dimension == ListeningDimension.PERFORMER }.milliseconds)
        assertFalse(topics.any { it.name == "上传者" })
    }

    @Test fun knownMirrorsDontFillPlaylistButEveryActualListenCountsAndPartOrderSurvives() {
        val ev = mapOf("p2" to result("p2",group="B",page=2,cluster="live"),
            "p1" to result("p1",group="B",page=1,cluster="live"),
            "other" to result("other",group="Y",page=1,cluster="live"),
            "version2" to result("version2",group="Z",cluster="studio"))
        val subject = historyTopics(listOf(heard("other",900),heard("p2",200),heard("p1",100),heard("version2",80)),
            ev,false).single { it.dimension == ListeningDimension.WORK }
        assertEquals(listOf("p1","p2","version2"), subject.sourceKeys)
        assertEquals(1280L,subject.milliseconds)
        assertEquals(setOf("other","p1","p2","version2"),subject.allHeardKeys)
    }

    @Test fun unknownPerformancesRemainSeparateEvenIfTitlesMatch() {
        val ev = mapOf("A" to result("A"), "B" to result("B"))
        assertEquals(listOf("A","B"),historyTopics(ev.keys.map { heard(it) },ev,false).first().sourceKeys)
    }

    @Test fun filteringDatesOrClearingHistoryDropsOldSources() {
        val ev = mapOf("A" to result("A"), "B" to result("B",brahms))
        assertEquals(listOf("A"),historyTopics(listOf(heard("A")),ev,false).first().sourceKeys)
        assertTrue(historyTopics(emptyList(),ev,false).isEmpty())
        assertTrue(historyTopics(listOf(heard("A",0,0)),ev,false).isEmpty())
    }

    @Test fun tagsHaveRealHistoryAndDoNotBecomeAFixedNumberOfRecordingCards() {
        val ev = (1..6).associate { i -> i.toString() to result("$i", Composer("c$i","C$i"), workId="$i") }
        val all = historyTopics(ev.keys.map { heard(it,it.toLong()) },ev,false)
        val tags = historyDiscoveryTags(all).groupBy { it.dimension }
        assertEquals(listOf("c6","c5"),tags.getValue(ListeningDimension.COMPOSER).map { it.entityId })
        assertEquals(listOf("as"),tags.getValue(ListeningDimension.PERFORMER).map { it.entityId })
        assertEquals(listOf("6","5"),tags.getValue(ListeningDimension.WORK).map { it.entityId })
    }

    @Test fun savesRealDistinctTracksAndNeverOverwritesSameName() = runBlocking {
        val db = mutableMapOf("existing" to listOf(99))
        val r = HistoryPlaylistSaver().save(listOf(HistorySaveRequest("1"," EXISTING ", listOf(1)),
            HistorySaveRequest("2","作品",listOf(1,2)),HistorySaveRequest("3","作品",listOf(3)),
            HistorySaveRequest("2","重复键",listOf(7)),HistorySaveRequest("broken","空",emptyList())),10,
            occupied={ name -> db.keys.any { it.equals(name.trim(),true) } }) { n,s -> db[n]=s; n }
        assertEquals(mapOf("2" to "作品"),r.saved); assertEquals(setOf("1","3"),r.skipped)
        assertEquals(setOf("broken"),r.failed); assertEquals(listOf(99),db["existing"])
        assertEquals(listOf(1,2),db["作品"])
        assertEquals(mapOf("2" to 2), r.savedTrackCounts)
    }

    @Test fun aDoubleTapOrConcurrentSingleAndBatchCreateOnlyOnePlaylist() = runBlocking {
        val gate=CompletableDeferred<Unit>(); val started=CompletableDeferred<Unit>()
        val saved=mutableListOf<String>(); val saver=HistoryPlaylistSaver()
        suspend fun run(ids:List<String>) = saver.save(ids.map { HistorySaveRequest(it,it,listOf(1)) },10,saved::contains) { n,_ ->
            started.complete(Unit); gate.await(); saved += n; n
        }
        val a=async { run(listOf("舒伯特")) }; started.await()
        val b=async { run(listOf("舒伯特","肖邦")) }; yield(); gate.complete(Unit)
        assertEquals(setOf("舒伯特"),a.await().saved.keys)
        assertEquals(setOf("舒伯特"),b.await().skipped); assertEquals(listOf("舒伯特","肖邦"),saved)
    }

    @Test fun storageFailureDoesntSwallowOtherSavesAndFailedItemCanBeRetried() = runBlocking {
        val saved=mutableListOf<String>(); var fail=true; val saver=HistoryPlaylistSaver()
        val req=listOf("A","B","C").map { HistorySaveRequest(it,it,listOf(1)) }
        suspend fun run() = saver.save(req,10,saved::contains) { n,_ ->
            if (n=="B" && fail) error("disk"); saved+=n; n
        }
        val first=run(); assertEquals(setOf("B"),first.failed); assertEquals(listOf("A","C"),saved)
        fail=false; val retry=run(); assertEquals(setOf("A","C"),retry.skipped); assertEquals(setOf("B"),retry.saved.keys)
    }

    @Test fun longPerformerNamesAreSavedIntactAndLegacyShortNamesAreStillRecognised() = runBlocking {
        val limit = moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH
        val name = "Edwin Fischer"
        val legacy = "Edwi…scher"
        assertEquals(name, historyPlaylistName(name, limit))
        assertTrue(legacy in historyPlaylistNames(name, limit))
        val request = listOf(HistorySaveRequest("ef", name, listOf(1, 2)))
        val result = HistoryPlaylistSaver().save(request, limit, { it == legacy }) { _, _ -> error("duplicate") }
        assertEquals(setOf("ef"), result.skipped)
    }

    @Test fun longWorkNamesKeepTheCatalogueEndAndStayWithinTheRepositoryLimit() {
        val a=historyPlaylistName(" Bruckner Symphony No. 7 ",10)
        val b=historyPlaylistName("Bruckner Symphony No. 8",10)
        assertNotEquals(a,b); assertTrue(a.endsWith("7")); assertTrue(a.length<=10)
        val unicode=historyPlaylistName("abc🎼long🌹name",10)
        assertEquals(unicode,unicode.toByteArray().toString(Charsets.UTF_8))
    }

    @Test fun cancellationIsNotReportedAsCompletedOrFailed() = runBlocking {
        try {
            HistoryPlaylistSaver().save(listOf(HistorySaveRequest("x","X",listOf(1))),10,{false}) { _,_ -> throw CancellationException() }
            fail("cancel was swallowed")
        } catch (_: CancellationException) {}
    }

    @Test fun workTopicsDisambiguateDisplayAndPlaylistNamesUsingComposerSurname() {
        val ev = mapOf(
            "a" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("a", "a", "", "Brahms Symphony No. 3"),
                Composer("jb", "Johannes Brahms"),
                listOf(Work("local:brahms-op90", "Symphony No. 3", "jb")),
            ),
            "b" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("b", "b", "", "Beethoven Symphony No. 3"),
                Composer("lvb", "Ludwig van Beethoven"),
                listOf(Work("local:beethoven-op55", "Symphony No. 3", "lvb")),
            ),
        )
        val works = historyTopics(listOf(heard("a", 200), heard("b", 100)), ev, false)
            .filter { it.dimension == ListeningDimension.WORK }
        assertEquals(listOf("Brahms · Symphony No. 3", "Beethoven · Symphony No. 3"), works.map { it.displayLabel() })
        assertEquals(listOf("Brahms - Symphony No. 3", "Beethoven - Symphony No. 3"), works.map { it.playlistTitle() })
        assertEquals(listOf("Brahms Symphony No. 3", "Beethoven Symphony No. 3"), works.map { it.searchQuery() })
    }

    @Test fun sameSubmissionPartsStayContiguousInOfficialPartOrderAcrossDifferentWorksAndListenTimes() {
        val ev = mapOf(
            "bv1:p3" to result("bv1:p3", group = "bilibili:BV1", page = 3, workId = "op131"),
            "bv1:p1" to result("bv1:p1", group = "bilibili:BV1", page = 1, workId = "op127"),
            "bv1:p2" to result("bv1:p2", group = "bilibili:BV1", page = 2, workId = "op130"),
            "bv2:p1" to result("bv2:p1", group = "bilibili:BV2", page = 1, workId = "op132"),
        )
        // Listening duration order is p3 (900) > bv2 (500) > p1 (200) > p2 (100).
        // Within the Beethoven smart playlist, BV1's parts must stay together in 分P order: p1, p2, p3.
        val src = listOf(
            heard("bv1:p3", 900),
            heard("bv2:p1", 500),
            heard("bv1:p1", 200),
            heard("bv1:p2", 100),
        )
        val composerTopic = historyTopics(src, ev, byCount = false)
            .single { it.dimension == ListeningDimension.COMPOSER }
        assertEquals(listOf("bv1:p1", "bv1:p2", "bv1:p3", "bv2:p1"), composerTopic.sourceKeys)
    }

    @Test fun naturalMovementOrderFallbackWorksWhenPartIndexIsAbsent() {
        val ev = mapOf(
            "m4" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("m4", "bilibili:BV4", "Brahms 4", "Symphony No. 4 In E Minor, Op.98- IV- Allegro"),
                brahms, listOf(Work("op98", "Symphony No. 4", "jb")), listOf(conductor),
            ),
            "m2" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("m2", "bilibili:BV4", "Brahms 4", "Symphony No. 4 In E Minor, Op.98- II- Andante"),
                brahms, listOf(Work("op98", "Symphony No. 4", "jb")), listOf(conductor),
            ),
            "m1" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("m1", "bilibili:BV4", "Brahms 4", "Symphony No. 4 In E Minor, Op.98- I- Allegro"),
                brahms, listOf(Work("op98", "Symphony No. 4", "jb")), listOf(conductor),
            ),
        )
        val topic = historyTopics(
            listOf(heard("m4", 500), heard("m2", 300), heard("m1", 100)),
            ev, byCount = false,
        ).single { it.dimension == ListeningDimension.WORK }
        assertEquals(listOf("m1", "m2", "m4"), topic.sourceKeys)
    }

    @Test fun performerPlaylistAggregatesByComposerAndKeepsSameWorkMovementsAdjacentAcrossUploads() {
        val bach = Composer("jsb", "Johann Sebastian Bach")
        val fischer = Performer("ef", "Edwin Fischer", setOf("pianist"))
        val ev = mapOf(
            "op111-m2" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("op111-m2", "bilibili:BV_B", "Beethoven Op. 111", "II. Arietta: Adagio molto semplice e cantabile"),
                beethoven, listOf(Work("op111", "Piano Sonata No. 32", "lvb")), listOf(fischer),
            ),
            "bach-wtc" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("bach-wtc", "bilibili:BV_C", "Bach WTC", "Prelude and Fugue in C major, BWV 846"),
                bach, listOf(Work("bwv846", "Well-Tempered Clavier", "jsb")), listOf(fischer),
            ),
            "op111-m1" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("op111-m1", "bilibili:BV_A", "Beethoven Op. 111", "I. Maestoso - Allegro con brio"),
                beethoven, listOf(Work("op111", "Piano Sonata No. 32", "lvb")), listOf(fischer),
            ),
            "op110" to RecordingRecognition(
                ContentKind.PERFORMANCE,
                PlayableSource("op110", "bilibili:BV_D", "Beethoven Op. 110", "Piano Sonata No. 31 in A-flat major"),
                beethoven, listOf(Work("op110", "Piano Sonata No. 31", "lvb")), listOf(fischer),
            ),
        )
        // Listening counts: op111-m2 (5), bach-wtc (4), op111-m1 (2), op110 (1).
        // Beethoven total = 8 plays > Bach = 4 plays; inside Beethoven, Op.111 (7) > Op.110 (1),
        // and Op.111's two movements sit adjacent in I -> II order even across separate uploads.
        val topic = historyTopics(
            listOf(
                heard("op111-m2", 500, plays = 5),
                heard("bach-wtc", 400, plays = 4),
                heard("op111-m1", 200, plays = 2),
                heard("op110", 100, plays = 1),
            ),
            ev, byCount = true,
        ).single { it.dimension == ListeningDimension.PERFORMER }
        assertEquals(listOf("op111-m1", "op111-m2", "op110", "bach-wtc"), topic.sourceKeys)
    }

    @Test fun composerThenSubmissionPreservesPublishedPagesEvenWhenAWorkReturns() {
        val group = "bilibili:BV1"
        val records = listOf(
            result("32b", group = group, page = 4, workId = "111"),
            result("brahms", brahms, group = group, page = 2, workId = "116"),
            result("31", group = group, page = 3, workId = "110"),
            result("32a", group = group, page = 1, workId = "111"),
            result("other31", group = "bilibili:BV2", page = 2, workId = "110"),
            result("other32", group = "bilibili:BV2", page = 1, workId = "111"),
        )
        val expected = listOf("32a", "31", "32b", "other32", "other31", "brahms")
        val evidence = records.associateBy { it.source.id }
        val topic = historyTopics(evidence.keys.map { heard(it) }, evidence, byCount = true)
            .single { it.dimension == ListeningDimension.PERFORMER }
        assertEquals(expected, topic.sourceKeys)
        val expanded = orderPlaylistTracks(ListeningDimension.PERFORMER, records, { it },
            { it.source.id }, { it.source.partTitle })
        assertEquals(expected, expanded.map { it.source.id })
    }

    @Test fun onlyMultiPartBiliHistoryMissingPageNumbersNeedsOrderBackfill() {
        val group = "bilibili:BV1w7421f7Vo"
        val songs = (1L..3L).map { cid ->
            cid.toString() to moe.ouom.neriplayer.data.model.SongItem(
                999L, "test", "", "Bilibili|$cid|BV1w7421f7Vo", 0L, 60000L, null,
                channelId = "bilibili", subAudioId = cid.toString())
        }
        val records = songs.associate { it.first to result(it.first, group = group, page = it.first.toInt()) }
        assertTrue(missingSubmissionOrder(songs, records).isEmpty())
        val missing = records + ("1" to result("1", group = group))
        assertTrue(missingSubmissionOrder(songs.take(1), missing).isEmpty())
        assertEquals(listOf(songs.first().second), missingSubmissionOrder(songs, missing))
    }

    @Test fun fischerBeethovenUsesPublishedPageNotListenCountDateOrCid() {
        // BV1w7421f7Vo P14–20. The two Op.111 recordings follow both Op.110 recordings.
        val group = "bilibili:BV1w7421f7Vo"
        val ids = listOf("1560828549", "1562114397", "1564523198", "1625676337", "1559304885", "1562132210", "1562143537")
        val works = listOf("109", "109", "110", "110", "111", "111", "77")
        val mixed = listOf(5, 3, 4, 0, 6, 1, 2).map { i ->
            result(ids[i], group = group, page = 14 + i, workId = works[i])
        }
        val sources = mixed.mapIndexed { i, r -> heard(r.source.id, plays = 10 - i) }
        val topics = historyTopics(sources, mixed.associateBy { it.source.id }, byCount = true)
        assertEquals(ids, topics.single { it.dimension == ListeningDimension.PERFORMER }.sourceKeys)
        assertEquals(ids, topics.single { it.dimension == ListeningDimension.COMPOSER }.sourceKeys)
        assertEquals(ids.slice(4..5), topics.single { it.key == "WORK:111" }.sourceKeys)
    }

    @Test fun wholeSubmissionExpansionIncludesSinglePerformerVideoAndSkipsAnthologies() {
        val fischer = Performer("ef", "Edwin Fischer", setOf("pianist"))
        val arrau = Performer("ca", "Claudio Arrau", setOf("pianist"))
        val soloVideo = listOf(
            result("p1", group = "bilibili:BV1", page = 1, workId = "op111", performers = listOf(fischer)),
            result("p2", group = "bilibili:BV1", page = 2, workId = "op111", performers = listOf(fischer)),
            result("p3", group = "bilibili:BV1", page = 3, workId = "op110", performers = listOf(fischer)),
        )
        assertTrue(shouldExpandWholeSubmission(ListeningDimension.PERFORMER, "ef", soloVideo))
        assertTrue(shouldExpandWholeSubmission(ListeningDimension.COMPOSER, "lvb", soloVideo))
        assertFalse(shouldExpandWholeSubmission(ListeningDimension.WORK, "op111", soloVideo))

        val anthology = listOf(
            result("a1", group = "bilibili:BV2", page = 1, workId = "op111", performers = listOf(fischer)),
            result("a2", group = "bilibili:BV2", page = 2, workId = "op111", performers = listOf(arrau)),
        )
        assertFalse(shouldExpandWholeSubmission(ListeningDimension.PERFORMER, "ef", anthology))

        val singleWorkVideo = listOf(
            result("w1", group = "bilibili:BV3", page = 1, workId = "op111", performers = listOf(fischer)),
            result("w2", group = "bilibili:BV3", page = 2, workId = "op111", performers = listOf(fischer)),
        )
        assertTrue(shouldExpandWholeSubmission(ListeningDimension.WORK, "op111", singleWorkVideo))
    }
}
