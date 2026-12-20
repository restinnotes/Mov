package moe.ouom.neriplayer.core.classical.playlists

import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import moe.ouom.neriplayer.core.classical.catalog.Bootstrap
import moe.ouom.neriplayer.core.classical.catalog.PlayableSource
import moe.ouom.neriplayer.core.classical.catalog.RecognitionEngine
import moe.ouom.neriplayer.core.classical.listening.DayMeasure
import moe.ouom.neriplayer.core.classical.listening.SourceMeasure
import moe.ouom.neriplayer.core.classical.listening.buildClassicalListeningProfile
import org.junit.Assert.*
import org.junit.Test

/** PR2's actual packaged dictionary + PR3's real listening profile feed the PR4 rule entry point. */
class SmartPlaylistPipelineTest {
    @Test fun chopinUploadsBecomeAComparisonAndUnheardDiscoveryWithoutPromotingTheUploaderOrLecture() {
        val assets = listOf(File("src/main/assets/classical/v1"), File("app/src/main/assets/classical/v1"))
            .first { File(it, "bootstrap.json.gz").isFile }
        val catalog = RecognitionEngine(Bootstrap(File(assets, "bootstrap.json.gz").readBytes(),
            File(assets, "bloom.bin.gz").readBytes()))
        val evidence = listOf(
            "hz" to "Vladimir Horowitz 肖邦 Op.22",
            "rb" to "Arthur Rubinstein 肖邦 Op.22",
            "talk" to "肖邦 Op.22 演奏讲解"
        ).associate { (id, title) -> id to catalog.recognize(
            PlayableSource(id, "BV-$id", "", title, uploader = "Artur Schnabel")
        ) }
        val date = LocalDate.of(2026, 10, 3).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val profile = buildClassicalListeningProfile(
            listOf(SourceMeasure("hz", evidence.getValue("hz").source.partTitle, 80_000)),
            listOf(DayMeasure("hz", date, 80_000)), evidence, date + 100_000, ZoneOffset.UTC)
        val rows = evidence.entries.mapIndexedNotNull { i, (id, r) -> toPlaylistTrack(id, id, i, r) }
        val rules = SmartPlaylistRules(rows, ListeningEvidence(profile.listenedMsBySource,
            profile.listenedMsByRecording, profile.composerScores, profile.performerScores, profile.workScores,
            profile.genreScores, profile.periodScores))
        assertEquals(2, rows.size)
        assertEquals(setOf("Vladimir Horowitz", "Arthur Rubinstein"), rules.topics(RuleKind.PERFORMER).map { it.name }.toSet())
        val work = rules.topics(RuleKind.COMPARE).single()
        assertEquals(setOf("hz", "rb"), rules.generate(Rule(RuleKind.COMPARE, work.id)).tracks.toSet())
        assertEquals(listOf("rb"), rules.generate(Rule(RuleKind.DISCOVER)).tracks)
        assertTrue(rules.generate(Rule(RuleKind.PERFORMER, "local:horowitz", unheard = true)).tracks.isEmpty())
    }
}
