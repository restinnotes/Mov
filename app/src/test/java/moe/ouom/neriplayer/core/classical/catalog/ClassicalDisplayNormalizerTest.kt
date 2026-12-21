package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.*
import org.junit.Test

class ClassicalDisplayNormalizerTest {
    private fun source(title: String, parent: String = "", index: Int = 1) =
        PlayableSource("bili:test:$index", "bili:test", parent, title, partIndex = index)

    @Test fun recommendationPrefixDoesNotReject32CatalogueIdentifiedParts() {
        val engine = RecognitionEngine(bootstrapFixture())
        val parent = "【版本挑选】巴赫全集 Vol.3 Part.5——键盘作品：奏鸣曲、协奏曲、变奏曲和其他 (BWV963-994)"
        for ((index, bwv) in (963..994).withIndex()) {
            val title = if (bwv == 966) "BWV966 Sonata (S. Richter)" else "BWV$bwv"
            val result = engine.recognize(source(title, parent, index + 1))
            assertEquals(title, ContentKind.PERFORMANCE, result.kind)
            assertEquals(title, "local:bach", result.composer?.id)
            assertEquals(title, title, result.source.partTitle)
        }
        assertEquals(ContentKind.LECTURE, engine.recognize(source("Part1", parent)).kind)
        assertEquals(ContentKind.LECTURE, engine.recognize(source("教学 即兴演奏 勃二钢协片段")).kind)
        assertEquals(ContentKind.LECTURE, engine.recognize(source("BWV966 Sonata", "巴赫作品赏析")).kind)
        assertNotEquals(ContentKind.LECTURE, engine.recognize(source("Bach BWV966", "版本推荐")).kind)
        assertNotEquals(ContentKind.LECTURE, engine.recognize(source("演奏实录：巴赫", "唱片推荐")).kind)
    }

    @Test fun dateAndTempoWordsCannotBecomeWorkAliases() {
        val seed = bootstrapFixture()
        val dict = object : Dictionary by seed {
            override fun possible(key: String) = key in setOf("august", "un") || seed.possible(key)
            override fun alias(key: String) = if (key in setOf("august", "un")) {
                listOf(AliasRef(key, "work"))
            } else seed.alias(key)
            override fun work(id: String) = if (id in setOf("august", "un")) {
                Work(id, id.replaceFirstChar(Char::uppercaseChar), "local:ives")
            } else seed.work(id)
            override fun composer(id: String) = if (id == "local:ives") Composer(id, "Charles Ives") else seed.composer(id)
        }
        val engine = RecognitionEngine(dict)
        assertTrue(engine.recognize(source("August 2, 1949")).works.isEmpty())
        assertTrue(engine.recognize(source("1st mvt. - Un poco sostenuto - Allegro")).works.isEmpty())
        assertEquals("august", engine.recognize(source("Charles Ives: August")).works.single().id)
    }

    @Test fun adjacentMovementsInheritOnlyAContiguousCatalogue() {
        val pages = mapOf(4 to "Beethoven Piano Sonata No. 32, Op. 111 – 1st mvt.",
            5 to "2nd mvt. Arietta", 6 to "III. Allegro")
        assertEquals("Op. 111", biliPartCatalogue(pages.getValue(5), 5) { pages })
        assertEquals("Op. 111", biliPartCatalogue(pages.getValue(6), 6) { pages })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages - 5 })
        assertEquals("", biliPartCatalogue("I. New work", 6) { pages })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages + (5 to "II. Op. 109") })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages + (5 to "第一乐章 Allegro") })
        assertEquals("BWV 966", biliPartCatalogue("第二乐章", 2) { mapOf(1 to "BWV 966 Sonata") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Bach BWV963-994") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Brahms Op. 116/117/118") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Beethoven Op. 111 – II. Arietta") })
        assertEquals("Op. 109", biliPartCatalogue("II. Prestissimo", 7) {
            pages + (6 to "I. Beethoven Op. 109")
        })
        assertEquals("Op. 116 No. 1", biliPartCatalogue("II.", 2) { mapOf(1 to "I. Brahms Op. 116 No. 1") })
    }

    @Test fun fischerRetainsDistinctDatesAndUncertaintyWithoutInferredCredit() {
        val may = "Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20"
        val july = "Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28"
        val paper = "纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)"
        val a = ClassicalDisplayNormalizer.normalize(may)
        val b = ClassicalDisplayNormalizer.normalize(july)
        assertEquals("Op. 111", a.catalogue)
        assertEquals("1954.5.18-20", a.recordingDate)
        assertEquals("1954.7.28", b.recordingDate)
        assertNotEquals(a, b)
        assertEquals("1923(1909?)", ClassicalDisplayNormalizer.normalize(paper).recordingDate)
        assertEquals("1931-1939", ClassicalDisplayNormalizer.normalize("Historical Recording 1931-1939").recordingDate)
        assertNull(a.performer)
        assertEquals(may, a.rawTitle)
        val foreign = RecordingRecognition(ContentKind.PERFORMANCE, source(july),
            performers = listOf(Performer("p", "Edwin Fischer", emptySet())))
        assertNull(ClassicalDisplayNormalizer.normalize(may, foreign).performer)
        val parent = foreign.copy(source = source(may, "Edwin Fischer 1948"))
        assertNull(ClassicalDisplayNormalizer.normalize(may, parent).performer)
        val printed = "$may (Edwin Fischer)"
        assertEquals("Edwin Fischer", ClassicalDisplayNormalizer.normalize(
            printed, foreign.copy(source = source(printed)),
        ).performer)
    }

    @Test fun filenamesAndFallbackRetainRawTextWithoutMadeUpMetadata() {
        val file = "4th mvt. - Allegro con brio.wav"
        val result = ClassicalDisplayNormalizer.normalize(file)
        assertEquals(file, result.rawTitle)
        assertEquals("4th mvt. - Allegro con brio", result.headline)
        assertEquals(result.headline, result.movementNote)
        assertEquals(ClassicalDisplayLevel.TITLE, result.level)

        for (label in listOf("cd35", "Part1", "视频", "rec0924_1407.m4a", "教学 即兴演奏 勃二钢协片段",
            "Carl Friedberg 演奏选集 20:04", "Carl Friedberg 演奏选集 34:28")) {
            val fields = ClassicalDisplayNormalizer.normalize(label)
            assertEquals(label, fields.rawTitle)
            assertNull(label, fields.catalogue)
            assertNull(label, fields.performer)
            assertNull(label, fields.recordingDate)
            assertEquals(label.removeSuffix(".m4a"), fields.headline)
        }
        assertNotEquals(
            ClassicalDisplayNormalizer.normalize("Carl Friedberg 演奏选集 20:04"),
            ClassicalDisplayNormalizer.normalize("Carl Friedberg 演奏选集 34:28"),
        )
        assertNull(ClassicalDisplayNormalizer.normalize("Piano Sonata, Op. 110 remastered 2024").recordingDate)
    }
}
