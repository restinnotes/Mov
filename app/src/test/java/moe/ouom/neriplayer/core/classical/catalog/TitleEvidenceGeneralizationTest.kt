package moe.ouom.neriplayer.core.classical.catalog

import moe.ouom.neriplayer.core.classical.listening.*
import org.junit.Assert.*
import org.junit.Test

class TitleEvidenceGeneralizationTest {
    private val seed = bootstrapFixture()

    private fun title(part: String, parent: String = "", dict: Dictionary = seed) =
        RecognitionEngine(dict).recognize(PlayableSource("post:part", "post", parent, part,
            uploader = "Toscanini"))

    @Test fun aRealParentHelpsButUploaderOrAnUnscopedComposerListDoesNot() {
        assertTrue(title("Symphony No. 3").works.isEmpty())
        val sourced = title("Symphony No. 3", "【Pristine】Furtwangler 富特文格勒指挥勃拉姆斯交响曲集 Brahms Symphony")
        assertEquals("local:brahms-op90", sourced.works.single().id)
        assertEquals(listOf("local:furtwangler"), sourced.performers.map { it.id })
        val many = title("Symphony No.3", "全集：Brahms & Sibelius")
        assertTrue(many.works.isEmpty())
        assertTrue(many.composers.isEmpty())
        assertTrue(title("Brahms & Sibelius, Symphony No.3").works.isEmpty())
        assertTrue(title("Piano Sonata No. 31 in C major, Op. 110").works.isEmpty())
        assertTrue(title("Mozart: BWV1052").works.isEmpty())
    }

    @Test fun cataloguesKeepSubdivisionsAndUncertainty() {
        assertEquals("local:beethoven-op21", title("Beethoven Op.21").works.single().id)
        for (text in listOf("Beethoven Op.2 / 1", "Beethoven Op. 2 No. 1")) {
            assertEquals(text, "local:beethoven-op2sub1", title(text).works.single().id)
        }
        assertTrue(title("Beethoven Op.18").works.isEmpty())
        val onlyOne = object : Dictionary by seed {
            override fun alias(key: String): List<AliasRef> =
                if (key == CatalogKeys.normalize("wd:Q255|Op2")) seed.alias(key).take(1) else seed.alias(key)
        }
        assertTrue(title("Beethoven Op.2", dict = onlyOne).works.isEmpty())
        assertTrue(title("Op.110").works.isEmpty())
    }

    @Test fun previouslyUnknownWorksDependOnPrintedComposerAndNumberRatherThanPresetTitles() {
        val id = "fixture:composer"
        val key = "fixturecomposer"
        val injected = object : Dictionary by seed {
            override fun possible(key: String) = key == "fixturecomposer" || seed.possible(key)
            override fun alias(key: String) = if (key == "fixturecomposer") listOf(AliasRef(id,"composer")) else seed.alias(key)
            override fun composer(id: String) = if (id == "fixture:composer") Composer(id, "Fixture Composer") else seed.composer(id)
        }
        fun w(s: String) = title(s, dict = injected).works
        val en = w("Fixture Composer Symphony n. 6").single()
        assertEquals(id, en.composerId)
        assertTrue(en.id.startsWith("title:"))
        assertEquals(en.id, w("Fixture Composer 第六交響曲").single().id)
        assertEquals("Op. 57 No. 2", w("Fixture Composer Op.57 No.2").single().catalogue)
        assertTrue(w("Fixture Composer 交響曲").isEmpty())
        assertTrue(w("Symphony No. 6").isEmpty())
        assertFalse(seed.possible(key) && seed.alias(key).isNotEmpty())
    }

    @Test fun corroboratedCollectionAndExplicitlyNamedSoloPerformerAreNotUniversalShortcuts() {
        assertEquals(4, title("夜曲十首（Op. 9/15/27/55）").works.size)
        assertTrue(title("夜曲八首（Op. 9/15/27/55）").works.isEmpty())
        assertTrue(title("夜曲四首 Op.9").works.isEmpty())
        assertTrue(title("夜曲十首（Op. 9/15/27/55）Beethoven").composers.none { it.id == "wd:Q1268" })
        assertTrue(title("BWV806 English Suite No.1 (A. Vedernikov)").performers.any { it.id == "local:vedernikov" })
        val nonSolo = title("Bach Brandenburg Concerto No. 5 (A. Vedernikov) BWV1050")
        assertFalse(nonSolo.performers.any { "vedernikov" in it.id })
        assertFalse(title("Bach BWV 806, conductor A. Vedernikov").performers.any { "vedernikov" in it.id })
    }

    @Test fun homonymousComposerAliasIsNotTwoConfirmedComposers() {
        val collision = object : Dictionary by seed {
            override fun possible(key: String) = key == "samecomposer" || seed.possible(key)
            override fun alias(key: String) = if (key == "samecomposer")
                listOf(AliasRef("wd:Q255", "composer"), AliasRef("local:sibelius", "composer")) else seed.alias(key)
        }
        val r = title("Same Composer Symphony No. 3", dict = collision)
        assertTrue(r.composers.isEmpty())
        assertTrue(r.works.isEmpty())
    }

    @Test fun multiComposerProgramPersistsWithoutDoublingMeasuredTime() {
        val r = title("【萨洛宁】西贝柳斯：第五交响曲，格里格：钢琴协奏曲（奥特）【巴伐利亚广播交响乐团】2015")
        assertEquals(setOf("local:sibelius","local:grieg"),r.composers.map { it.id }.toSet())
        assertNull(r.composer)
        val backing = mutableMapOf<Pair<String,String>,ByteArray>()
        val kv = object : BytesKv {
            override fun read(namespace: String, key: String) = backing[namespace to key]
            override fun write(namespace: String, key: String, value: ByteArray) { backing[namespace to key] = value }
        }
        RecognitionIndex(kv).put(r,"v")
        val cached = requireNotNull(RecognitionIndex(kv).find(r.source,"v"))
        assertEquals(r,cached)
        val src = listOf(SourceMeasure(r.source.id,r.source.partTitle,60_000,2))
        val rows = classicalListeningRows(src, mapOf(r.source.id to cached), ListeningDimension.COMPOSER)
        assertEquals(60_000L, rows.sumOf { it.ms })
        assertEquals(2L, rows.sumOf { it.plays })
        assertTrue(rows.single().label!!.contains(" / "))
        val works = classicalListeningRows(src, mapOf(r.source.id to cached), ListeningDimension.WORK)
        assertEquals(Unlabelled.MULTIPLE_WORKS,works.single().unlabelled)
        assertEquals(60_000L,works.single().ms)
    }
}
