package moe.ouom.neriplayer.core.classical.listening

import java.io.File
import java.time.ZoneOffset
import moe.ouom.neriplayer.core.classical.catalog.*
import org.junit.Assert.*
import org.junit.Test

/** Regression across the PR2→PR3 boundary, using the actual packaged dictionary, no fabricated recognition result. */
class ClassicalListeningCatalogIntegrationTest {
    @Test fun parentPartAndReuploadResolveWithoutVotingTwiceOrTreatingTheUploaderAsThePerformer() {
        val seedDir = listOf(File("src/main/assets/classical/v1"),File("app/src/main/assets/classical/v1")).first { it.isDirectory }
        val dictionary = Bootstrap(File(seedDir,"bootstrap.json.gz").readBytes(), File(seedDir,"bloom.bin.gz").readBytes())
        val engine = RecognitionEngine(dictionary)
        fun parse(key: String, group: String, parent: String, part: String, note: String = "") =
            engine.recognize(PlayableSource(key,group,parent,part,"霍洛维茨",note))
        // The shared matrix below is a regression fixture, not an assertion about the historical original.
        val p = parse("a","BV-1","Carl Friedberg 演奏选集","勃拉姆斯第二钢琴协奏曲","matrix: AB-124-1")
        val copy = parse("b","YT-2","","Carl Friedberg 勃拉姆斯第二钢琴协奏曲","matrix: AB-124-1")
        val unknown = parse("c","BV-2","","第五交响曲")
        val lecture = parse("d","BV-3","","魏因加特纳的勃拉姆斯第三交响曲分析")
        val day=1_765_152_000_000L
        val evidence = mapOf("a" to p,"b" to copy,"c" to unknown,"d" to lecture)
        val tracks = evidence.keys.map { SourceMeasure(it, "原稿 $it",60_000L,1) }
        val profile=buildClassicalListeningProfile(tracks,tracks.map{DayMeasure(it.key,day,it.ms)},evidence,day+3_600_000L,ZoneOffset.UTC)
        assertEquals(4,profile.listenedMsBySource.size)
        assertEquals(listOf(120_000L),profile.listenedMsByRecording.values.toList())
        assertEquals(setOf("local:friedberg"),profile.performerScores.keys)
        assertEquals(setOf("local:brahms-op83"),profile.workScores.keys)
        val groups=classicalListeningRows(tracks,evidence,ListeningDimension.RECORDING)
        assertEquals(3,groups.size);assertEquals(2,groups.first().sources.size)
        assertFalse(groups.any { "霍洛维茨" in it.performers })
    }
}
