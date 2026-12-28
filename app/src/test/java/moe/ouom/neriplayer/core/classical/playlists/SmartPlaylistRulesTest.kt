package moe.ouom.neriplayer.core.classical.playlists

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SmartPlaylistRulesTest {
    private val composer = Topic("b", "勃拉姆斯")
    private val first = Topic("cf", "Carl Friedberg")
    private val second = Topic("ha", "Horszowski")
    private val work = PlaylistWork(Topic("83", "第二钢琴协奏曲"), "concerto", "Romantic")
    private val other = PlaylistWork(Topic("15", "第一钢琴协奏曲"), "concerto", "Romantic")

    private fun row(id: String = "part1", cluster: String? = "one", group: String = "edition",
                    artist: Topic? = first, opus: List<PlaylistWork> = listOf(work), order: Int = 1) =
        PlaylistTrack(id, id, group, cluster, composer, listOfNotNull(artist), opus, order)
    private val library = listOf(row("part2", order = 2), row("dup", group = "repost"),
        row(), row(), row("other", "two", "new", second))

    @Test fun composerPreservesEditionPartsButNotRepostsAndSourcesAreUnique() {
        val result = SmartPlaylistRules(library, ListeningEvidence()).generate(Rule(RuleKind.COMPOSER, "b"))
        assertEquals(listOf("part1", "part2", "other"), result.tracks)
        assertEquals(2, result.recordingCount)
    }

    @Test fun workComparisonRequiresTwoConfirmedDistinctPerformancesAndSingleWork() {
        val weak = listOf(row(), row("dup", group = "repost"), row("unknown", null),
            row("anthology", "two", opus = listOf(work, other)))
        val engine = SmartPlaylistRules(weak, ListeningEvidence())
        assertTrue(engine.topics(RuleKind.COMPARE).isEmpty())
        assertTrue(engine.generate(Rule(RuleKind.COMPARE, "83")).tracks.isEmpty())
        val good = SmartPlaylistRules(weak + row("other", "two", "new", second), ListeningEvidence())
        assertEquals(listOf(work.topic), good.topics(RuleKind.COMPARE))
        assertEquals(listOf("part1", "other"), good.generate(Rule(RuleKind.COMPARE, "83")).tracks.sortedDescending())
    }

    @Test fun distinguishPerfGroupsEvenIfComposerAndWorkMatch() {
        assertEquals(listOf("other"), SmartPlaylistRules(library, ListeningEvidence())
            .generate(Rule(RuleKind.PERFORMER, "ha")).tracks)
        assertEquals(listOf(first, second), SmartPlaylistRules(library, ListeningEvidence()).topics(RuleKind.PERFORMER))
    }

    @Test fun heardReuploadExcludesWholePerformanceFromPerformerUnheardNotOtherPerformances() {
        val engine = SmartPlaylistRules(library, ListeningEvidence(sources = mapOf("dup" to 1L, "other" to 0L)))
        assertTrue(engine.generate(Rule(RuleKind.PERFORMER, "cf", true)).tracks.isEmpty())
        assertEquals(2, engine.generate(Rule(RuleKind.PERFORMER, "cf")).tracks.size)
        assertEquals(listOf("other"), engine.generate(Rule(RuleKind.PERFORMER, "ha", true)).tracks)
    }

    @Test fun heardRecordingAbsentOriginalSourceStillExcluded() {
        val history = ListeningEvidence(recordings = mapOf(("two" to "83") to 30_000L))
        assertTrue(SmartPlaylistRules(library, history).generate(Rule(RuleKind.PERFORMER, "ha", true)).tracks.isEmpty())
        // Listening to a different work at the same event is not proof of having heard this one.
        val otherHistory = ListeningEvidence(recordings = mapOf(("two" to "15") to 30_000L))
        assertEquals(1, SmartPlaylistRules(library, otherHistory).generate(Rule(RuleKind.PERFORMER, "ha", true)).tracks.size)
    }

    @Test fun allPerformerRolesUseOnlyConfirmedRecognitionNotTitlesOrUploader() {
        val conductor = Topic("wg", "魏因加特纳")
        val ensemble = Topic("qt", "弦乐四重奏团")
        val credited = row().copy(performers = listOf(conductor, ensemble))
        val engine = SmartPlaylistRules(listOf(credited, row("uploaded-by-cf", artist = null)), ListeningEvidence())
        assertEquals(1, engine.generate(Rule(RuleKind.PERFORMER, "wg")).recordingCount)
        assertEquals(1, engine.generate(Rule(RuleKind.PERFORMER, "qt")).recordingCount)
        assertTrue(engine.generate(Rule(RuleKind.PERFORMER, "cf")).tracks.isEmpty())
        assertTrue(engine.generate(Rule(RuleKind.PERFORMER, "b")).tracks.isEmpty())
    }

    @Test fun discoveryRequiresActualAffinityAndUnheardPerformanceAndRanksScoresBeforeName() {
        val history = ListeningEvidence(works = mapOf("15" to 4.0), performers = mapOf("cf" to 2.0),
            periods = mapOf("Romantic" to 0.5), sources = mapOf("part1" to 4_000L))
        val input = library + row("concerto1", "three", "z", second, listOf(other))
        val result = SmartPlaylistRules(input, history).generate(Rule(RuleKind.DISCOVER))
        assertEquals(listOf("concerto1", "other"), result.tracks)
        assertTrue(SmartPlaylistRules(input, ListeningEvidence()).generate(Rule(RuleKind.DISCOVER)).tracks.isEmpty())
    }

    @Test fun listDoesNotDependOnHashMapOrInputIterationAndCannotBePaddedByDuplicates() {
        val history = ListeningEvidence(genres = mapOf("concerto" to 3.0))
        val rule = Rule(RuleKind.DISCOVER)
        val firstResult = SmartPlaylistRules(library, history).generate(rule)
        assertEquals(firstResult, SmartPlaylistRules(library.reversed(), history).generate(rule))
        assertEquals(2, firstResult.recordingCount)
    }

    @Test fun unknownPerformancesMustNotBeSilentlyDeduplicatedOrTreatedAsAlternateVersions() {
        val rows = listOf(row("a", null), row("b", null))
        val e = SmartPlaylistRules(rows, ListeningEvidence())
        assertEquals(2, e.generate(Rule(RuleKind.COMPOSER, "b")).recordingCount)
        assertTrue(e.topics(RuleKind.COMPARE).isEmpty())
    }

    @Test fun invalidCatalogTargetOrAbsentEvidenceProducesNoAssumedFavorite() {
        val r = row().copy(composer = null, performers = emptyList(), works = emptyList())
        val e = SmartPlaylistRules(listOf(r), ListeningEvidence(composers = mapOf("b" to 5.0)))
        assertTrue(e.generate(Rule(RuleKind.DISCOVER)).tracks.isEmpty())
        for (kind in RuleKind.entries) assertTrue(e.generate(Rule(kind)).tracks.isEmpty())
    }

    @Test fun previewNeverWritesAndSaveUsesSingleCanonicalMutationNotOneAddPerTrack() = runBlocking {
        var writes = 0
        val save: suspend (String, List<String>) -> String = { name, tracks ->
            writes++; assertEquals(listOf("part1", "part2", "other"), tracks); name
        }
        val engine = SmartPlaylistRules(library, ListeningEvidence())
        assertNull(saveSmartPlaylist("none", engine.generate(Rule(RuleKind.COMPARE, "wrong")), save))
        val preview = engine.generate(Rule(RuleKind.COMPARE, "83"))
        assertNull(saveSmartPlaylist(" \t ", preview, save))
        assertEquals(0, writes)
        assertEquals("版本对比", saveSmartPlaylist(" 版本对比 ", preview, save))
        assertEquals(1, writes)
    }

    @Test fun localPlaylistMayContainKnownProviderIdsButNeverInfersIdOnlySongsOrDisabledYoutube() {
        assertTrue(savedProviderTrack("netease", "28433", true))
        assertTrue(savedProviderTrack("youtubeMusic", "AbcDef_-012", true))
        assertFalse(savedProviderTrack("youtubeMusic", "AbcDef_-012", false))
        assertFalse(savedProviderTrack("netease", "0", true))
        assertFalse(savedProviderTrack("netease", "-4", true))
        assertFalse(savedProviderTrack("netease", "podcast:28433", true))
        assertFalse(savedProviderTrack("youtubeMusic", "https://example.org/media", true))
        assertFalse(savedProviderTrack(null, "28433", true))
        assertFalse(savedProviderTrack("local", "28433", true))
    }

    @Test fun publishedPageOrderWinsOverDownloadOrderAndResolvedRootDoesNotDuplicateP1() {
        val inputs = listOf(
            row("P2-downloaded-first", order = 0).copy(officialPartIndex = 2),
            row("unknown-order", order = 1), row("root-as-P1", order = 2).copy(officialPartIndex = 1),
            row("P1-again", order = 3).copy(officialPartIndex = 1),
            row("P3", order = 4).copy(officialPartIndex = 3))
        assertEquals(listOf("root-as-P1", "unknown-order", "P2-downloaded-first", "P3"),
            SmartPlaylistRules(inputs, ListeningEvidence()).generate(Rule(RuleKind.COMPOSER,"b")).tracks)
    }

    @Test fun exactSameConfirmedPageIsOneSourceEvenWithoutAHistoricalPerformanceId() {
        val root = row("root", cluster = null, order = 0).copy(officialPartIndex = 1)
        val p1 = row("uid-for-p1", cluster = null, order = 1).copy(officialPartIndex = 1)
        val e = SmartPlaylistRules(listOf(root, p1), ListeningEvidence(sources = mapOf("uid-for-p1" to 35_000)))
        assertEquals(listOf("root"), e.generate(Rule(RuleKind.COMPOSER, "b")).tracks)
        assertTrue(e.generate(Rule(RuleKind.PERFORMER, "cf", true)).tracks.isEmpty())
        assertTrue(e.topics(RuleKind.COMPARE).isEmpty())
    }

    @Test fun storedPagesAlsoKeepOfficialOrderWithoutAnyAssumedTake() {
        val p2 = row("a-first-in-cache", null, order = 0).copy(officialPartIndex = 2)
        val p1 = row("z-later-in-cache", null, order = 1).copy(officialPartIndex = 1)
        val e = SmartPlaylistRules(listOf(p2,p1), ListeningEvidence())
        assertEquals(listOf(p1.key,p2.key), e.generate(Rule(RuleKind.COMPOSER,"b")).tracks)
        assertTrue(e.topics(RuleKind.COMPARE).isEmpty())
    }

    @Test fun sameSubmissionPartsStayTogetherInPartOrderEvenWhenWorksDiffer() {
        val p3 = row("bv1-p3", cluster = null, group = "bilibili:BV1", opus = listOf(other), order = 0).copy(officialPartIndex = 3)
        val p1 = row("bv1-p1", cluster = null, group = "bilibili:BV1", opus = listOf(work), order = 1).copy(officialPartIndex = 1)
        val p2 = row("bv1-p2", cluster = null, group = "bilibili:BV1", opus = emptyList(), order = 2).copy(officialPartIndex = 2)
        val otherVideo = row("bv2-p1", cluster = null, group = "bilibili:BV2", opus = listOf(other), order = 3).copy(officialPartIndex = 1)
        val e = SmartPlaylistRules(listOf(p3, otherVideo, p1, p2), ListeningEvidence())
        val tracks = e.generate(Rule(RuleKind.COMPOSER, "b")).tracks
        val bv1Indices = listOf("bv1-p1", "bv1-p2", "bv1-p3").map(tracks::indexOf)
        assertEquals(listOf(bv1Indices.first(), bv1Indices.first() + 1, bv1Indices.first() + 2), bv1Indices)
    }
}
