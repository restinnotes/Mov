package moe.ouom.neriplayer.core.classical.recommendation

import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.classical.catalog.*
import moe.ouom.neriplayer.core.classical.listening.*
import org.junit.Assert.*
import org.junit.Test

/** Synthetic library/history snapshots, not discographic claims. Exercises the same APK dictionary,
 * recognition engine, listening-profile builder and verified queue selector used by the home shelf. */
class HomeRecommendationCatalogIntegrationTest {
    private val assets = listOf(File("src/main/assets/classical/v1"), File("app/src/main/assets/classical/v1"))
        .first { File(it,"bootstrap.json.gz").isFile }
    private val engine = RecognitionEngine(Bootstrap(File(assets,"bootstrap.json.gz").readBytes(),
        File(assets,"bloom.bin.gz").readBytes()))
    private fun fact(id:String, title:String, uploader:String="", description:String="") =
        HomeFact(id, true, engine.recognize(PlayableSource(id,id,"",title,uploader,description)))

    @Test fun rawTitlesAndRealListenDurationDetermineRecommendationsNotUploaderOrFolderNames() = runBlocking {
        val played = fact("heard","霍洛维茨 肖邦 Op.22")
        val profile = buildClassicalListeningProfile(listOf(SourceMeasure(played.key,"listen",120_000L)),
            emptyList(),mapOf(played.key to played.recognition), 2_000_000_000_000L,ZoneOffset.UTC)
        val candidates = listOf(
            fact("other-cast","Arthur Rubinstein 肖邦 Op.22"),
            fact("new-work","霍洛维茨 贝多芬 Op.111"),
            fact("style","舒伯特 D817",uploader="霍洛维茨"),
            fact("lecture","肖邦 Op.22 钢琴教学"),
            fact("rip","霍洛维茨 肖邦 Op.22"), fact("non","装机评测"),
            fact("catalogue-only","没有播放条目的唱片目录")
        )
        val ranks = rankForHome(candidates,profile)
        val chosen = chooseVerifiedHomePage(ranks,0,verify={ it.fact.key })
        assertEquals(mapOf("other-cast" to ReasonKind.ALTERNATE,"new-work" to ReasonKind.PERFORMER,
            "style" to ReasonKind.STYLE),chosen.associate { it.second to it.first.reason.kind })
        val denied = chooseVerifiedHomePage<String>(ranks,0,verify={ null })
        assertTrue(denied.isEmpty())
    }
    @Test fun unknownGenreAndDateDoNotAccessSortedMapsWithNull() {
        val a=fact("other","莫扎特 K.421")
        val w=a.recognition.works.single()
        val unknown=a.copy(recognition=a.recognition.copy(composer=null,works=listOf(w.copy(genre=null,period=null))))
        val p=ClassicalListeningProfile(periodScores=sortedMapOf("Romantic" to 2.0),genreScores=sortedMapOf("concerto" to 4.0))
        assertTrue(rankForHome(listOf(unknown),p).isEmpty())
    }
    @Test fun quartetDuetAndMultiplePerformersDoNotProveDifferentSoloists() {
        val a=fact("heard","霍洛维茨 肖邦 Op.22")
        val p=buildClassicalListeningProfile(listOf(SourceMeasure(a.key,"",120_000L)),emptyList(),
            mapOf(a.key to a.recognition),2_000_000_000_000L,ZoneOffset.UTC)
        val duet=fact("duet","Arthur Rubinstein 肖邦 Op.22 四手联弹")
        assertTrue(rankForHome(listOf(duet),p).isEmpty())
    }
}
