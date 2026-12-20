package moe.ouom.neriplayer.core.classical.catalog

import java.io.File
import org.junit.Assert.*
import org.junit.Test

internal fun catalogAssets(): File =
    listOf(File("src/main/assets/classical/v1"), File("app/src/main/assets/classical/v1")).first {
        File(it, "bootstrap.json.gz").isFile
    }

internal fun bootstrapFixture(): Bootstrap =
    catalogAssets().let {
        Bootstrap(File(it, "bootstrap.json.gz").readBytes(), File(it, "bloom.bin.gz").readBytes())
    }

class CatalogRegressionTest {
    private val seed = bootstrapFixture()
    private val engine = RecognitionEngine(seed)

    private fun analyze(
        part: String,
        parent: String = "",
        desc: String = "",
        uploader: String = "",
        id: String = "bilibili:post:part",
    ) =
        engine.recognize(
            PlayableSource(id, id.substringBeforeLast(':'), parent, part, uploader, desc)
        )

    private fun RecordingRecognition.cast() = performers.map { it.id }.toSet()

    @Test
    fun noUploaderAttributionAndOriginalLabelsSurvive() {
        val r = analyze("贝多芬 Op.111", "贝多芬全集", "", uploader = "Artur Schnabel")
        assertEquals(emptySet<String>(), r.cast())
        assertEquals("Artur Schnabel", r.source.uploader)
        assertEquals("贝多芬 Op.111", r.source.partTitle)
        assertEquals("贝多芬全集", r.source.parentTitle)
        assertEquals("wd:Q255", r.composer?.id)
    }

    @Test
    fun nonPerformanceGatePrecedesMatching() {
        for (x in
            listOf(
                "贝多芬 Op.111 分析",
                "古典讲解",
                "布鲁克纳 主导动机",
                "肖邦：为什么是败笔",
                "采访 Schnabel",
                "钢琴教学",
            )) assertEquals(x, ContentKind.LECTURE, analyze(x).kind)
        for (x in listOf("肖邦 装机评测", "莫扎特 读书会", "贝多芬 政剧剪辑", "钢琴 v圈")) assertEquals(
            x,
            ContentKind.NON_CLASSICAL,
            analyze(x).kind,
        )
        assertEquals(ContentKind.UNKNOWN, analyze("P1").kind)
    }

    @Test
    fun longestSpanMasksRealOverlappingCompetitors() {
        val distractors =
            mapOf(
                "特纳" to "test:turner",
                "洛维" to "test:loewe",
                "塞尔" to "local:szell",
                "泰特" to "local:tate",
            )
        val dictionary =
            object : Dictionary by seed {
                override fun possible(key: String) = key in distractors || seed.possible(key)

                override fun alias(key: String) =
                    distractors[key]?.let { listOf(AliasRef(it, "performer")) } ?: seed.alias(key)

                override fun performer(id: String) =
                    seed.performer(id) ?: Performer(id, id, setOf("performer"))
            }
        for ((text, wanted) in
            listOf(
                "汉斯·施密特-伊塞尔施泰特" to "local:schmidt-isserstedt",
                "魏因加特纳" to "local:weingartner",
                "霍洛维茨" to "local:horowitz",
            )) {
            val r =
                RecognitionEngine(dictionary)
                    .recognize(PlayableSource("1", "1", "", "贝多芬 Op.111 $text"))
            assertEquals(text, setOf(wanted), r.cast())
        }
        // Demonstrate the competitors really would match outside the long name.
        assertEquals(
            setOf("test:loewe"),
            RecognitionEngine(dictionary)
                .recognize(PlayableSource("1", "1", "", "贝多芬 Op.111 洛维"))
                .cast(),
        )
    }

    @Test
    fun translingualAndTypoEvidence() {
        for (name in listOf("玛塔·阿格里奇", "瑪莎·阿格麗希", "Martha Argerich")) assertEquals(
            setOf("local:argerich"),
            analyze("肖邦 Op.22 $name").cast(),
        )
        assertEquals("local:cimarosa", analyze("祈马罗萨 钢琴奏鸣曲").composer?.id)
        assertNull(analyze("祈马罗萨").composer)
    }

    @Test
    fun noAutomaticOccupationBasedComposerOverride() {
        for ((name, id) in
            listOf(
                "Schnabel" to "schnabel",
                "Carl Friedberg" to "friedberg",
                "Bodanzky" to "bodanzky",
                "Hausegger" to "hausegger",
                "Arrau" to "arrau",
                "Klemperer" to "klemperer",
                "Walter" to "walter",
                "Arthur Rubinstein" to "arthur-rubinstein",
                "Friedman" to "friedman",
                "Mengelberg" to "mengelberg",
            )) {
            val r = analyze("$name 贝多芬 Op.111")
            assertEquals(name, "wd:Q255", r.composer?.id)
            assertEquals(name, setOf("local:" + id), r.cast())
        }
        for (name in
            listOf(
                "Jeanne Bovet",
                "Mieczysław Horszowski",
                "Ferdinand Grossmann",
                "Bronisław Huberman",
            )) assertEquals(name, 1, analyze("$name 演奏选集").performers.size)
        assertNull(analyze("Carl Friedberg 演奏选集").composer)
    }

    @Test
    fun arrangerIsNotPerformer() {
        val carmen = analyze("马祖耶夫演奏比才-霍洛维茨 卡门主题变奏曲")
        assertEquals("local:bizet", carmen.composer?.id)
        assertEquals(setOf("local:matsuev"), carmen.cast())
        assertEquals("local:horowitz", carmen.arrangers.single().id)
        val liszt = analyze("Sofronitsky 舒伯特-李斯特")
        assertEquals(setOf("local:sofronitsky"), liszt.cast())
        assertEquals("local:schubert", liszt.composer?.id)
        assertEquals("local:liszt", liszt.arrangers.single().id)
    }

    @Test
    fun shortNamesAndLifespansStayUncertainWithoutEvidence() {
        assertTrue(analyze("肖邦 Op.22 奥特").candidates.contains("奥特"))
        assertFalse("local:ott" in analyze("肖邦 Op.22 奥特").cast())
        assertTrue("local:ott" in analyze("奥特 萨洛宁 贝多芬 钢琴协奏曲").cast())
        assertTrue(analyze("肖邦 Op.22 鲁宾斯坦").performers.isEmpty())
        val r = analyze("肖邦 Op.22 鲁宾斯坦 rec.1938")
        assertEquals(setOf("local:arthur-rubinstein"), r.cast())
        assertFalse("local:arthur-rubinstein" in analyze("肖邦 Op.22 鲁宾斯坦 2016再版").cast())
    }

    @Test
    fun expandsCatalogueRunsInComposerScope() {
        assertEquals(
            listOf("local:mozart-k387", "local:mozart-k421", "local:mozart-k458"),
            analyze("莫扎特 K.387 421 458").works.map { it.id },
        )
        assertEquals(
            listOf("local:beethoven-op130", "local:beethoven-op133"),
            analyze("贝多芬 Op.130 & Op.133").works.map { it.id },
        )
        assertEquals("local:schumann-op54", analyze("舒曼 作品54").works.single().id)
        assertEquals("local:schubert-d817", analyze("舒伯特 D817").works.single().id)
        assertTrue(analyze("第五交响曲").works.isEmpty())
        assertTrue(analyze("斯卡拉蒂奏鸣曲").works.isEmpty())
        assertTrue(analyze("莫扎特 Op.111").works.isEmpty())
    }

    @Test
    fun chronologySeparatesWorkRecordingAndTransfer() {
        val years = analyze("Arrau 贝多芬 Op.111 (1821-1822) rec.1938 R.11-01-1936live (2016)").years
        assertTrue(YearEvidence(1821, YearKind.COMPOSITION) in years)
        assertTrue(YearEvidence(1822, YearKind.COMPOSITION) in years)
        assertTrue(YearEvidence(1938, YearKind.RECORDING) in years)
        assertTrue(YearEvidence(1936, YearKind.RECORDING) in years)
        assertTrue(YearEvidence(2016, YearKind.REISSUE) in years)
        assertEquals(listOf(YearEvidence(1944, YearKind.UNRESOLVED)), analyze("1944").years)
    }

    @Test
    fun joinedParentPartDescriptionDoNotGuessMissingOrchestra() {
        val r = analyze("Brahms Symphony No.3", "魏因加特纳全集", desc = "录音: rec.1938")
        assertEquals(setOf("local:weingartner"), r.cast())
        assertEquals("local:brahms-op90", r.works.single().id)
        assertTrue(r.unknownOrchestra)
        val other = analyze("Brahms Symphony No.3", "全集", "作曲家简介中有人提到 Horowitz")
        assertTrue(other.performers.isEmpty())
    }

    @Test
    fun sameYearAndCastAloneAreNotSufficientToMerge() {
        val p = analyze("勃拉姆斯第二钢琴协奏曲", "Carl Friedberg 演奏选集")
        val q = analyze("Carl Friedberg 指定勃拉姆斯第二钢琴协奏曲")
        assertEquals(p.works.single().id, q.works.single().id)
        assertNull(p.performanceCluster)
        assertNull(q.performanceCluster)
        val r = analyze("勃拉姆斯第二钢琴协奏曲", "Carl Friedberg 演奏选集", "matrix: AB-124-1")
        val s =
            analyze("Carl Friedberg 勃拉姆斯第二钢琴协奏曲", desc = "matrix: AB-124-1", id = "youtube:copy:p1")
        assertNotNull(r.performanceCluster)
        assertEquals(r.performanceCluster, s.performanceCluster)
        val a = analyze("霍洛维茨 肖邦 Op.22", desc = "matrix: AB-124-1")
        val b = analyze("Arthur Rubinstein 肖邦 Op.22", desc = "matrix: AB-124-1")
        assertNotEquals(a.performanceCluster, b.performanceCluster)
        assertNotEquals(a.cast(), b.cast())
    }

    @Test
    fun incompatibleSourceOrMultiWorkDoesNotInheritArbitraryParentWork() {
        val r = analyze("舒曼作品54", "贝多芬 Op.111")
        assertEquals(listOf("local:schumann-op54"), r.works.map { it.id })
        assertNull(analyze("贝多芬 Op.130 & Op.133", desc = "matrix: AB-124-1").performanceCluster)
    }
}

class AdditionalRecognitionTest {
    private val seed = bootstrapFixture()

    private fun source(part: String, parent: String = "", desc: String = "", index: Int? = null) =
        PlayableSource("x:1", "x", parent, part, description = desc, partIndex = index)

    @Test
    fun noCrossPartEnrichmentInAnAnthology() {
        val r =
            RecognitionEngine(seed)
                .recognize(
                    source(
                        "贝多芬 Op.111",
                        "Argerich / Horowitz / Arrau 演奏合集",
                        "P1: 钢琴：Argerich\nP2: 钢琴：Horowitz",
                        2,
                    )
                )
        assertEquals(listOf("local:horowitz"), r.performers.map { it.id })
        assertTrue(
            RecognitionEngine(seed)
                .recognize(source("贝多芬 Op.111", "历代录音", "P1: 钢琴：Argerich\nP2: 钢琴：Horowitz"))
                .performers
                .isEmpty()
        )
    }

    @Test
    fun genericGenreOrDualRoleDoesNotInventAComposerOrAWork() {
        val r = RecognitionEngine(seed).recognize(source("Arrau Op.111"))
        assertNull(r.composer)
        assertTrue(r.works.isEmpty())
        assertTrue(RecognitionEngine(seed).recognize(source("舒曼 钢琴协奏曲")).works.isEmpty())
        val composed = RecognitionEngine(seed).recognize(source("作曲：Arrau 钢琴奏鸣曲"))
        assertEquals("local:arrau", composed.composer?.id)
    }

    @Test
    fun untypedLabelCreditNotAPerformer() {
        val dictionary =
            object : Dictionary by seed {
                override fun possible(key: String) = key == "anonymouslabel" || seed.possible(key)

                override fun alias(key: String) =
                    if (key == "anonymouslabel") listOf(AliasRef("mb:test", "performer"))
                    else seed.alias(key)

                override fun performer(id: String) =
                    if (id == "mb:test")
                        Performer(id, "Anonymous Label", emptySet(), creditOnly = true)
                    else seed.performer(id)
            }
        val r = RecognitionEngine(dictionary).recognize(source("Anonymous Label 贝多芬 Op.111"))
        assertTrue(r.performers.isEmpty())
        assertEquals(listOf("Anonymous Label"), r.candidates)
    }

    @Test
    fun sameWorkDifferentArtistAndConflictDoNotReuseAnArchiveReference() {
        val eng = RecognitionEngine(seed)
        val known = eng.recognize(source("Carl Friedberg 勃拉姆斯第二钢琴协奏曲", desc = "原始演出档案号：CF#001"))
        assertEquals("ref:local:friedberg-toledo-19511102-brahms83", known.performanceCluster?.id)
        val conflict = eng.recognize(source("Arrau 勃拉姆斯第二钢琴协奏曲 rec.1960", desc = "原始演出档案号：CF#001"))
        assertNull(conflict.performanceCluster)
        val weak = eng.recognize(source("Carl Friedberg 勃拉姆斯第二钢琴协奏曲 rec.1951"))
        assertNull(weak.performanceCluster)
    }
}

class WorkDisambiguationTest {
    @Test
    fun sameOpusWithSeveralWorksNeedsTheNumberNotJustOneCachedCandidate() {
        val b = bootstrapFixture()
        val items =
            (1..4).map { Work("w" + it, "String Quartet, Op. 18 No. " + it, "wd:Q255", "chamber") }
        fun eng(missing: Boolean): RecognitionEngine =
            RecognitionEngine(
                object : Dictionary by b {
                    override fun possible(key: String) = key == "wdq255op18" || b.possible(key)

                    override fun alias(key: String) =
                        if (key == "wdq255op18") items.map { AliasRef(it.id, "work") }
                        else b.alias(key)

                    override fun work(id: String) =
                        items.find { it.id == id && !(missing && id == "w2") } ?: b.work(id)
                }
            )
        fun result(e: RecognitionEngine, text: String) =
            e.recognize(PlayableSource("x", "x", "", text))
        assertTrue(result(eng(false), "Beethoven Op.18").works.isEmpty())
        assertEquals(listOf("w3"), result(eng(false), "Beethoven Op.18 No.3").works.map { it.id })
        assertTrue(result(eng(true), "Beethoven Op.18 No.3").works.isEmpty())
    }
}
