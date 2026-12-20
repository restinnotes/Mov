package moe.ouom.neriplayer.core.classical.listening

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import moe.ouom.neriplayer.core.classical.catalog.*
import org.junit.Assert.*
import org.junit.Test

class ClassicalListeningTest {
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 11, 3) // crosses the fall DST transition
    private fun date(daysAgo: Long = 0) = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
    private val now = date() + 3_600_000L
    private val composer = Composer("comp:b", "勃拉姆斯", "Romantic")
    private val work = Work("work:15", "第一钢琴协奏曲", composer.id, "Concerto", "Romantic")
    private val performer = Performer("perf:f", "Carl Friedberg", setOf("pianist"))
    private val second = Performer("perf:s", "Artur Schnabel", setOf("pianist"))
    private fun rec(key: String = "p", group: String = "BV-A", cluster: String? = "concert-1") =
        RecordingRecognition(kind = ContentKind.PERFORMANCE,
            source = PlayableSource(key, group, "Carl Friedberg 演奏选集", "Brahms Op.15", uploader = "阿图尔_施纳贝尔"),
            composer = composer, works = listOf(work), performers = listOf(performer), performanceCluster = cluster?.let(::PerformanceCluster))
    private fun total(id: String, minutes: Int, plays: Int = 1) = SourceMeasure(id, "分 P $id", minutes * 60_000L, plays)
    private fun profile(s: List<SourceMeasure>, d: List<DayMeasure>, e: Map<String, RecordingRecognition>) =
        buildClassicalListeningProfile(s, d, e, now, zone)
    private fun day(id: String, daysAgo: Long, min: Int) = DayMeasure(id, date(daysAgo), min * 60_000L)

    @Test fun tenPartsAreOnePreferenceUnitButTheirRealListeningTimeIsNotLost() {
        val ids = (1..10).map { "part$it" }
        val full = profile(listOf(total("x", 10)), listOf(day("x",0,10)), mapOf("x" to rec("x")))
        val split = profile(ids.map { total(it, 1) }, ids.map { day(it, 0, 1) }, ids.associateWith { rec(it) })
        assertEquals(full.workScores, split.workScores)
        assertEquals(full.performerScores, split.performerScores)
        assertEquals(mapOf(("concert-1" to work.id) to 600_000L), split.listenedMsByRecording)
        assertEquals(10, split.listenedMsBySource.size)
    }
    @Test fun shortcutsQueueEntriesSeekingAndPlayCountAloneAreNotPreferences() {
        val e = mapOf("x" to rec())
        val skipped = profile(listOf(total("x", 0, 200)), listOf(day("x", 0,0)), e)
        assertTrue(skipped.workScores.isEmpty())
        assertTrue(skipped.listenedMsBySource.isEmpty())
        val a = profile(listOf(total("x", 1, 900)), listOf(day("x", 0,1)), e)
        val b = profile(listOf(total("x", 1, 0)), listOf(day("x", 0,1)), e)
        assertEquals(b, a)
    }
    @Test fun retainedDaysAreNotAddedToLifetimeAndDuplicateSnapshotsAreNotNewDays() {
        val e = mapOf("x" to rec())
        val a = profile(listOf(total("x", 12)), listOf(day("x", 1, 5), day("x", 1, 7)), e)
        val b = profile(listOf(total("x", 12)), listOf(day("x", 1, 7)), e)
        assertEquals(a, b); assertEquals(720_000L, a.listenedMsBySource["x"])
    }
    @Test fun twoActualDatesCanOutrankTheSameMinutesOnOneDateEvenAcrossDst() {
        val src = listOf(total("x", 10)); val e = mapOf("x" to rec())
        val two = profile(src, listOf(day("x", 0, 5), day("x", 2,5)), e)
        val once = profile(src, listOf(day("x", 0, 10)), e)
        assertTrue(two.workScores.getValue(work.id) > once.workScores.getValue(work.id))
        assertEquals(49L, (date()-date(2))/3_600_000L) // 01–03 Nov includes the repeated clock hour
        assertEquals(49L, (date(1)-date(3))/3_600_000L)
    }
    @Test fun oneMillisecondOverMidnightDoesNotBuyARepeatBonus() {
        val src = listOf(total("x", 1)); val e = mapOf("x" to rec())
        val a = profile(src, listOf(DayMeasure("x",date(1),1),DayMeasure("x",date(),59_999)),e)
        val b = profile(src, listOf(day("x",0,1)),e)
        assertTrue(abs(a.workScores.getValue(work.id)-b.workScores.getValue(work.id)) < 0.00001)
    }
    @Test fun newListeningBeatsOldListeningAndUndatedHistoryDoesNotMasqueradeAsRecent() {
        val s = listOf(total("x", 15)); val e = mapOf("x" to rec())
        fun score(d: List<DayMeasure>) = profile(s,d,e).workScores.getValue(work.id)
        assertTrue(score(listOf(day("x",0,15))) > score(listOf(day("x",60,15))))
        assertTrue(score(listOf(day("x",60,15))) > score(emptyList()))
        assertEquals(score(emptyList()),score(listOf(day("x",-1,15))),0.0)
    }
    @Test fun onlyBucketsIsLegitimateAndStaleTooLargeBucketsDoNotDoubleCount() {
        val e = mapOf("x" to rec())
        val baseline = profile(listOf(total("x",5)),listOf(day("x",0,5)),e)
        assertEquals(baseline,profile(emptyList(),listOf(day("x",0,5)),e))
        assertEquals(baseline,profile(listOf(total("x",5)),listOf(day("x",0,10)),e))
    }
    @Test fun unknownLectureAndNonClassicalRemainHeardButCannotRecommendNamedEntities() {
        for (kind in listOf(ContentKind.UNKNOWN,ContentKind.LECTURE,ContentKind.NON_CLASSICAL)) {
            val bad = rec().copy(kind=kind,candidates=listOf("阿图尔_施纳贝尔"),arrangers=listOf(second))
            val p = profile(listOf(total("p",5)),listOf(day("p",0,5)),mapOf("p" to bad))
            assertEquals(300_000L,p.listenedMsBySource["p"]); assertTrue(p.composerScores.isEmpty())
            assertTrue(p.workScores.isEmpty()); assertTrue(p.performerScores.isEmpty()); assertTrue(p.listenedMsByRecording.isEmpty())
        }
    }
    @Test fun playlistWithMultipleWorksAndNoTimestampsCannotAttributeWholeRecordToEveryWork() {
        val multi=rec().copy(works=listOf(work,work.copy(id="work:83")),performanceCluster=PerformanceCluster("ambiguous"))
        val e=mapOf("p" to multi); val s=listOf(total("p",20))
        val p=profile(s,listOf(day("p",0,20)),e)
        assertTrue(p.workScores.isEmpty()); assertTrue(p.listenedMsByRecording.isEmpty())
        assertEquals(setOf(performer.id),p.performerScores.keys)
        assertEquals(Unlabelled.MULTIPLE_WORKS,classicalListeningRows(s,e,ListeningDimension.WORK).single().unlabelled)
    }
    @Test fun partialCreditsAreNotPromotedAndMultiplePerformersShareOnePreference() {
        val duo=rec().copy(performers=listOf(performer,second),arrangers=listOf(performer.copy(id="arranger")),
            candidates=listOf("candidate"))
        val s=listOf(total("p",10)); val e=mapOf("p" to duo)
        val p=profile(s,listOf(day("p",0,10)),e)
        assertEquals(setOf(performer.id,second.id),p.performerScores.keys)
        assertEquals(p.workScores.getValue(work.id),p.performerScores.values.sum(),1e-9)
        val rows=classicalListeningRows(s,e,ListeningDimension.PERFORMER)
        assertEquals(listOf(600_000L,600_000L),rows.map { it.ms })
        assertFalse(rows.any { it.label=="阿图尔_施纳贝尔" })
        assertEquals(setOf(composer.id),p.composerScores.keys);assertEquals(setOf("Concerto"),p.genreScores.keys)
        assertEquals(setOf("Romantic"),p.periodScores.keys)
    }
    @Test fun samePerformanceReuploadCollapsesButDifferentInterpretationAndDifferentWorkDoNot() {
        val e=mapOf("p1" to rec("p1"),"repost" to rec("repost","other BV"),
            "b" to rec("b",cluster="concert-2").copy(performers=listOf(second)),
            "c" to rec("c").copy(works=listOf(work.copy(id="work:83"))))
        val s=e.keys.map { total(it,4) }
        val rows=classicalListeningRows(s,e,ListeningDimension.RECORDING)
        assertEquals(3,rows.size); val repeated=rows.single { it.sources.size==2 }
        assertEquals(setOf("p1","repost"),repeated.sources.map { it.key }.toSet()); assertEquals(480_000L,repeated.ms)
        assertEquals(listOf(performer.name),repeated.performers);assertFalse(repeated.performers.contains("阿图尔_施纳贝尔"))
        assertEquals(3,profile(s,emptyList(),e).listenedMsByRecording.size)
    }
    @Test fun unconfirmedReuploadsAreSeparateRecordingsEvenWhenTitlesAreIdentical() {
        val e=mapOf("x" to rec("x",cluster=null),"y" to rec("y",cluster=null))
        val split=listOf(total("x",2),total("y",3))
        val p=profile(split,listOf(day("x",0,2),day("y",0,3)),e)
        val whole=profile(listOf(total("x",5)),listOf(day("x",0,5)),e)
        assertTrue(p.listenedMsByRecording.isEmpty());assertEquals(whole.performerScores,p.performerScores)
        assertEquals(2,classicalListeningRows(split,e,ListeningDimension.RECORDING).size)
    }
    @Test fun sortChangesOnlyMetricAndUnknownsNeverTurnIntoUploaders() {
        val s=listOf(total("a",20,1),total("b",4,8),total("opaque",1,1))
        val e=mapOf("a" to rec("a"),"b" to rec("b","elsewhere","other").copy(performers=listOf(second)))
        val byTime=classicalListeningRows(s,e,ListeningDimension.PERFORMER)
        val byCount=classicalListeningRows(s,e,ListeningDimension.PERFORMER,true)
        assertEquals(listOf(performer.name,second.name,null),byTime.map { it.label })
        assertEquals(second.name,byCount.first().label);assertEquals(Unlabelled.UNKNOWN,byTime.last().unlabelled)
        assertEquals(1_500_000L,byTime.sumOf { it.ms })
        val other=classicalListeningRows(listOf(total("a",1)),mapOf("a" to rec().copy(kind=ContentKind.LECTURE)),ListeningDimension.COMPOSER)
        assertEquals(Unlabelled.NON_PERFORMANCE,other.single().unlabelled)
    }
    @Test fun recognitionOrInputIterationOrderDoesNotAlterScoresAndSortTiesAreStable() {
        val e=mapOf("a" to rec("a"),"b" to rec("b","alt","two").copy(performers=listOf(second)))
        val s=listOf(total("a",10),total("b",10));val d=listOf(day("a",0,10),day("b",1,10))
        assertEquals(profile(s,d,e),profile(s.reversed(),d.reversed(),e))
        assertEquals(classicalListeningRows(s,e,ListeningDimension.RECORDING),classicalListeningRows(s.reversed(),e,ListeningDimension.RECORDING))
    }
    @Test fun travelKeepsDistinctBucketDurationsButNotTwoRevisitsOnOneLocalDate() {
        val start=date(1)
        val two=profile(emptyList(),listOf(DayMeasure("p",start,30_000L),DayMeasure("p",start+3_600_000L,30_000L)),mapOf("p" to rec()))
        val one=profile(emptyList(),listOf(DayMeasure("p",start,60_000L)),mapOf("p" to rec()))
        assertEquals(one,two)
    }
    @Test fun soloRoleEvidenceRequiresOneCreditedHolderAConfirmedWorkAndPositiveListening() {
        val e=mapOf("solo-a" to rec(), "solo-b" to rec().copy(performers=listOf(second)),
            "duo" to rec().copy(performers=listOf(performer,second)),
            "multi" to rec().copy(works=listOf(work,work.copy(id="other"))))
        val duoOnly=profile(listOf(total("duo",5),total("multi",2),total("solo-a",0)),emptyList(),e)
        assertTrue(duoOnly.heardSoloRolesByWork.isEmpty())
        val p=profile(e.keys.map{total(it,1)},emptyList(),e)
        assertEquals(mapOf(work.id to mapOf("pianist" to setOf(performer.id,second.id))),p.heardSoloRolesByWork)
    }
    @Test fun staleSyncSnapshotsUseOneSourceRowAndUnlabelledRecordingHasAnHonestFallback() {
        val rows=classicalListeningRows(listOf(total("p",2,1),total("p",5,3)),mapOf("p" to rec()),ListeningDimension.RECORDING)
        assertEquals(1,rows.size);assertEquals(1,rows.single().sources.size)
        assertEquals(300_000L,rows.single().ms);assertEquals(3L,rows.single().plays)
        val blank=classicalListeningRows(listOf(SourceMeasure("x","",5)),emptyMap(),ListeningDimension.RECORDING)
        assertNull(blank.single().label)
    }
}
