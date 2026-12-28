package moe.ouom.neriplayer.core.classical.playlists

import java.io.File
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.classical.catalog.*
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.classical.listening.SourceMeasure
import org.junit.Assert.*
import org.junit.Test

/** Production asset + recognizer → measured history → browse labels and actual playlist payload.
 * The matrix is intentionally a synthetic equality witness, not a historical attribution. */
class HistoryPlaylistCatalogFlowTest {
    @Test fun realCatalogueCreditsAndNotUploadersProduceRealPartReferences() = runBlocking {
        val dir = listOf("src/main/assets/classical/v1", "app/src/main/assets/classical/v1").map(::File).first { it.isDirectory }
        val engine = RecognitionEngine(Bootstrap(File(dir, "bootstrap.json").readBytes(), File(dir, "bloom.bin").readBytes()))
        fun source(k: String, group: String, parent: String, part: String, page: Int?, matrix: String = "") =
            engine.recognize(PlayableSource(k, group, parent, part, uploader = "霍洛维茨", description = matrix, partIndex = page))
        val parent = "Carl Friedberg 演奏选集"; val part = "勃拉姆斯第二钢琴协奏曲"; val matrix = "matrix: AB-124-1"
        val evidence = listOf(
            source("p2", "BV-set", parent, part, 2, matrix), source("p1", "BV-set", parent, part, 1, matrix),
            source("mirror", "other", "", "Carl Friedberg $part", null, matrix),
            source("vague", "u", "", "第五交响曲", null), source("lecture", "l", "", "魏因加特纳的勃拉姆斯第三交响曲分析", null)
        ).associateBy { it.source.id }
        val topics = historyTopics(evidence.keys.map { SourceMeasure(it, it, 60_000, 1) }, evidence, false)
        assertEquals(setOf(ListeningDimension.COMPOSER, ListeningDimension.PERFORMER, ListeningDimension.WORK),
            topics.map { it.dimension }.toSet())
        val performer = topics.single { it.dimension == ListeningDimension.PERFORMER }
        assertEquals("local:friedberg", performer.entityId)
        assertEquals(listOf("p1","p2"), performer.sourceKeys)
        assertEquals(180_000L, performer.milliseconds)
        assertFalse(historyDiscoveryTags(topics).any { it.name == "霍洛维茨" })
        val result = HistoryPlaylistSaver().save(topics.map { HistorySaveRequest(it.key, it.name, it.sourceKeys) },
            maxNameLength = 10, occupied = { false }) { title, references ->
                assertEquals(listOf("p1","p2"), references)
                title
            }
        assertEquals(3, result.saved.size)
        assertTrue(result.skipped.isEmpty())
        assertTrue(result.failed.isEmpty())
    }
}
