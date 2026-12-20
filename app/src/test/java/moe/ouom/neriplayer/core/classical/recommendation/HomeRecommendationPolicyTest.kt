package moe.ouom.neriplayer.core.classical.recommendation

import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.classical.catalog.*
import moe.ouom.neriplayer.core.classical.listening.ClassicalListeningProfile
import org.junit.Assert.*
import org.junit.Test

class HomeRecommendationPolicyTest {
    private fun row(key: String, work: String = key, group: String = key, version: String? = key,
                    performer: String = "p", genre: String = "sonata", local: Boolean = true,
                    kind: ContentKind = ContentKind.PERFORMANCE): HomeFact =
        HomeFact(key, local, RecordingRecognition(kind, PlayableSource(key,group,key,key,"up"),
            Composer("c", "作曲家","Romantic"), listOf(Work(work,work,"c",genre)),
            listOf(Performer(performer,performer,setOf("pianist"))), version?.let(::PerformanceCluster)))
    private val profile = ClassicalListeningProfile(
        listenedMsByRecording = mapOf(("old" to "same") to 100_000L),
        workScores = mapOf("same" to 3.0), performerScores = mapOf("p" to 2.0),
        genreScores = mapOf("sonata" to 1.0), periodScores = mapOf("Romantic" to 1.0))
    @Test fun rendersThreeIndependentlySupportedReasons() {
        val ranked = rankForHome(listOf(row("alternate","same"), row("artist"), row("genre",performer="q")), profile)
        assertEquals(ReasonKind.entries.toList(), ranked.map { it.first().reason.kind })
        assertTrue(ranked[1][0].reason.label.contains("p"))
        assertTrue(ranked[2][0].reason.label.contains("奏鸣曲"))
    }
    @Test fun periodWithoutGenreHasRealEvidence() {
        val r = rankForHome(listOf(row("period", performer="q",genre="other")), profile)
        assertTrue(r.single().single().reason.label.contains("浪漫主义"))
    }
    @Test fun emptyHistoryIsNotAnExcuseToPromoteArchivesOrPopularWorks() {
        assertTrue(rankForHome(listOf(row("x")), ClassicalListeningProfile()).isEmpty())
        assertTrue(rankForHome(emptyList(), profile).isEmpty())
    }
    @Test fun lecturesAmbiguousAlbumsAndNonclassicalHaveNoCards() {
        val single = row("x")
        val album = single.copy(recognition=single.recognition.copy(works=listOf(Work("a","a","c"),Work("b","b","c"))))
        assertTrue(rankForHome(listOf(album, row("讲",kind=ContentKind.LECTURE),
            row("up",kind=ContentKind.NON_CLASSICAL), row("?",kind=ContentKind.UNKNOWN)), profile).isEmpty())
    }
    @Test fun sourceDeduplicationAndOrderedLocalChoice() = runBlocking {
        val ranked = rankForHome(listOf(row("r","same",version="new",local=false),row("l","same",version="new"),
            row("other","same",version="newer")),profile)
        assertEquals(2,ranked.size)
        assertEquals("l",ranked.single { it.size==2 }.first().fact.key)
        val checked = mutableListOf<String>()
        val picked = chooseVerifiedHomePage(ranked,0,verify={ checked+=it.fact.key; it.fact.key.takeUnless { k->k=="l" } })
        assertEquals(setOf("r","other"),picked.map { it.second }.toSet())
        assertTrue(checked.indexOf("l") < checked.indexOf("r"))
    }
    @Test fun unknownIdentityAndReuploadsDoNotBecomeAlternatePerformances() {
        assertTrue(rankForHome(listOf(row("uncertain","same",version=null),
            row("copy","same",version="old")), profile).isEmpty())
    }
    @Test fun incompleteSameRecordingDoesNotGetAnotherVotePerPart() {
        val ranks=rankForHome(listOf(row("p1","w","video",null),row("p2","w","video",null),
            row("p3","w","another",null)),profile)
        assertEquals(2, ranks.size)
    }
    @Test fun aMultiVersionUploadDoesNotMergeDifferentPianistsOrRecordingYears() {
        val a = row("p1", "op22", "comparison-bv", version=null)
        val b = row("p2", "op22", "comparison-bv", version=null, performer="q")
        val dated = a.copy(key="p3", recognition = a.recognition.copy(years=listOf(YearEvidence(1947, YearKind.RECORDING))))
        val dated2 = a.copy(key="p4", recognition = a.recognition.copy(years=listOf(YearEvidence(1950, YearKind.RECORDING))))
        assertEquals(4,rankForHome(listOf(a,b,dated,dated2),profile).size)
        val noCast=a.copy(recognition=a.recognition.copy(performers=emptyList()))
        assertEquals(2,rankForHome(listOf(noCast,noCast.copy(key="uncredited-version-2")),profile).size)
    }
    @Test fun rawListeningAndConfirmedClusterBothDisqualifyFrequentlyHeard() {
        val p=profile.copy(listenedMsBySource=mapOf("x" to 30_000L),
            listenedMsByRecording=profile.listenedMsByRecording+ (("new" to "same") to 50_000L))
        assertTrue(rankForHome(listOf(row("x"),row("otherUpload","same",version="new")),p).isEmpty())
    }
    @Test fun stopsAfterFiveAndNextBatchChangesWithoutRandomness() = runBlocking {
        val r=rankForHome((1..13).map { row("item$it") },profile)
        suspend fun page(n:Int)=chooseVerifiedHomePage(r,n,verify={ it.fact.key }).map { it.second }
        assertEquals(5,page(0).size); assertEquals(page(0),page(0))
        assertTrue(page(0).intersect(page(1).toSet()).isEmpty())
        assertEquals(5,page(Int.MAX_VALUE).size)
    }
    @Test fun noProofMeansNoCardAndNetworkBudgetIsHard() = runBlocking {
        val r=rankForHome((1..30).map { row("r$it",local=false) },profile)
        var count=0
        assertTrue(chooseVerifiedHomePage<String>(r,0,verify={ count++; null }).isEmpty())
        assertEquals(6,count)
        val fallback=chooseVerifiedHomePage(r+rankForHome(listOf(row("local")),profile),0,
            verify={ if(it.fact.local) it.fact.key else null },maxRemote=0)
        assertEquals("local",fallback.single().second)
    }
    @Test fun sparseProofsProduceNoFiller() = runBlocking {
        val accepted = chooseVerifiedHomePage(rankForHome(listOf(row("a"),row("b"),row("c")),profile),0,
            verify={ it.fact.key.takeIf { k -> k=="a" } })
        assertEquals(1, accepted.size)
    }
    @Test fun unconfirmedUploaderCannotGeneratePerformerReason() {
        val onlyUploader = row("x",performer="q",genre="unheard")
        val profile=ClassicalListeningProfile(performerScores=mapOf("up" to 10.0))
        assertTrue(rankForHome(listOf(onlyUploader),profile).isEmpty())
    }
    @Test fun descriptionEnrichmentPreservesValidRecommendationWhileBlockingHeardOrNonPerformance() {
        val bare = row("bili-1", work = "w1", version = null, performer = "p1").recognition
        val enriched = bare.copy(performers = bare.performers + Performer("orch", "BRSO", setOf("orchestra")))
        assertTrue(stillMatchesHomeRecommendation(bare, enriched, profile))
        val becameLecture = bare.copy(kind = ContentKind.LECTURE)
        assertFalse(stillMatchesHomeRecommendation(bare, becameLecture, profile))
        val heardCluster = bare.copy(performanceCluster = PerformanceCluster("heard-v"))
        val heardProfile = profile.copy(listenedMsByRecording = mapOf(("heard-v" to "w1") to 60_000L))
        assertFalse(stillMatchesHomeRecommendation(bare, heardCluster, heardProfile))
    }
}
