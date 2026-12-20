package moe.ouom.neriplayer.core.classical.playlists

import moe.ouom.neriplayer.core.classical.catalog.*
import org.junit.Assert.*
import org.junit.Test

class SmartPlaylistProjectionTest {
    private val source = PlayableSource("aid#cid", "BV123", "演奏选集", "勃拉姆斯第二钢琴协奏曲", uploader = "施纳贝尔")
    private val composer = Composer("b", "Brahms", "Romantic")
    private val work = Work("83", "Piano Concerto No. 2", "b")
    private val arranger = Performer("a", "Horowitz", setOf("arranger"))

    @Test fun lectureNonclassicalAndUnknownNeverBecomePlaylistCandidatesEvenWithNamedCredits() {
        for (k in listOf(ContentKind.LECTURE, ContentKind.NON_CLASSICAL, ContentKind.UNKNOWN)) {
            val rec = RecordingRecognition(k, source, composer, listOf(work), listOf(arranger))
            assertNull(toPlaylistTrack("item", "source#1", 1, rec))
        }
    }

    @Test fun ambiguousNamesArrangersUploaderAndComposerDoNotLeakIntoPerformers() {
        val r = RecordingRecognition(ContentKind.PERFORMANCE, source, composer, listOf(work),
            unknownOrchestra = true, candidates = listOf("Rubinstein"), arrangers = listOf(arranger))
        val t = toPlaylistTrack("item", "realSource", 3, r)!!
        assertTrue(t.performers.isEmpty())
        assertEquals("realSource", t.key)
        assertEquals("BV123", t.group)
        assertEquals("Romantic", t.works.single().period)
        assertEquals(3, t.order)
        assertNull(t.officialPartIndex)
        assertEquals(4, toPlaylistTrack("item", "a#99", 0, r.copy(source=source.copy(partIndex=4)))!!.officialPartIndex)
        assertNull(toPlaylistTrack("item", "a#99", 0, r.copy(source=source.copy(partIndex=0)))!!.officialPartIndex)
    }

    @Test fun confirmedConductorNotUnknownOrchestraIsAvailableAsPerformerRule() {
        val conductor = Performer("m", "Mengelberg", setOf("conductor"))
        val r = RecordingRecognition(ContentKind.PERFORMANCE, source, composer, listOf(work),
            listOf(conductor), PerformanceCluster("live1940"), unknownOrchestra = true)
        val t = toPlaylistTrack("item", "source#1", 0, r)!!
        assertEquals(listOf(Topic("m", "Mengelberg")), t.performers)
        assertEquals("live1940", t.cluster)
    }

    @Test fun differentConfirmedPianistsOnChopinOp22CanBeComparedWithoutGuessingTakeDates() {
        val w = Work("chopin:22", "Grande polonaise brillante", "chopin", "piano")
        fun record(person: String, id: String, parent: String = "Chopin Op. 22", part: String = "") =
            toPlaylistTrack(id, id, 0, RecordingRecognition(ContentKind.PERFORMANCE,
                source.copy(id = id, groupId = id, parentTitle = parent, partTitle = part), works = listOf(w),
                performers = listOf(Performer(person, person, setOf("pianist")))))!!
        val one = record("Horowitz", "a")
        val copy = record("Horowitz", "b")
        val other = record("Rubinstein", "c")
        val workRule = Rule(RuleKind.COMPARE, w.id)
        fun generate(vararg r: PlaylistTrack<String>) = SmartPlaylistRules(r.toList(), ListeningEvidence()).generate(workRule)
        assertEquals(null, one.cluster)
        assertEquals(listOf("a", "c"), generate(one, copy, other).tracks)
        assertTrue(generate(one, copy).tracks.isEmpty())
        assertTrue(generate(one, record("Rubinstein", "c", part = "four hands")).tracks.isEmpty())
        // If the same artist made two verifiably distinct takes we don't drop either.
        assertEquals(3, generate(one.copy(cluster = "take1"), copy.copy(cluster = "take2"), other).recordingCount)
    }

    @Test fun soloistsNotAssumedExclusiveInChamberMusicOrWhenNamesAreAmbiguous() {
        val p = Performer("p", "Pianist", setOf("pianist"))
        val original = RecordingRecognition(ContentKind.PERFORMANCE, source, works = listOf(work.copy(genre = "chamber")), performers = listOf(p))
        assertNull(toPlaylistTrack("i", "i", 0, original)!!.exclusiveSoloistId)
        val solo = original.copy(works = listOf(work.copy(genre = "piano")))
        assertNull(toPlaylistTrack("i", "i", 0, solo.copy(candidates = listOf("other")))!!.exclusiveSoloistId)
        assertNull(toPlaylistTrack("i", "i", 0, solo.copy(performers = listOf(p, p.copy(id="second"))))!!.exclusiveSoloistId)
    }
}
