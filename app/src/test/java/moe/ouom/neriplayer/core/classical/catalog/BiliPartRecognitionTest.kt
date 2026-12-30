package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliPartRecognitionTest {
    @Test fun numberedPiecesFollowTheirOwnOpusAndDoNotBorrowAnotherComposer() {
        val seed = bootstrapFixture()
        // The full on-device DB also lists Frescobaldi's "Capriccio in G".
        val dict = object : Dictionary by seed {
            override fun possible(key: String) = key == "capriccioing" || seed.possible(key)
            override fun alias(key: String) = if (key == "capriccioing") listOf(AliasRef("cap", "work")) else seed.alias(key)
            override fun work(id: String) = if (id == "cap") Work(id, "Capriccio in G", "gf") else seed.work(id)
            override fun composer(id: String) = if (id == "gf") Composer("gf", "Girolamo Frescobaldi") else seed.composer(id)
        }
        val engine = RecognitionEngine(dict)
        val parent = "Kempff-Brahms: Fantasias (Seven Piano Pieces), Op. 116; Four Piano Pieces, Op119"
        val titles = mapOf(
            1 to "Fantasias (Seven Piano Pieces), Op. 116  No. 1, Capriccio in D Minor",
            2 to "No. 2, Intermezzo in A Minor",
            3 to "No. 3, Capriccio in G Minor",
            4 to "No. 4, Intermezzo in E Major",
            5 to "No. 5, Intermezzo in E Minor",
            6 to "No. 6, Intermezzo in E Major",
            7 to "No. 7, Capriccio in D Minor",
            8 to "Four Piano Pieces, Op. 119 No. 1, Intermezzo in B Minor",
            9 to "No. 2, Intermezzo in E Minor",
            10 to "No. 3, Intermezzo in C Major",
            11 to "No. 4, Rhapsody in E-Flat Major",
        )
        for ((index, title) in titles) {
            val mark = biliPartCatalogue(title, index) { titles }
            val rec = engine.recognize(PlayableSource("bv:$index", "bv", parent, title, partIndex = index, partCatalogue = mark))
            assertEquals(title, listOf(if (index < 8) "local:brahms-op116" else "local:brahms-op119"), rec.works.map { it.id })
            assertEquals("wd:Q7294", rec.composer?.id)
            assertTrue(rec.performers.any { it.id == "local:kempff" })
            assertEquals(title, rec.source.partTitle)
        }
        assertEquals("", biliPartCatalogue(titles.getValue(3), 3) { titles - 2 })
        assertEquals("", biliPartCatalogue("No. 3, Op. 118", 3) { titles })
        assertTrue(engine.recognize(PlayableSource("x", "x", "", titles.getValue(3))).composers.isEmpty())
        assertTrue(engine.recognize(PlayableSource("x", "x", parent, titles.getValue(3))).works.isEmpty())
        assertEquals((116..119).map { "local:brahms-op$it" },
            engine.recognize(PlayableSource("r", "r", "", "Brahms Op. 116–119")).works.map { it.id })
    }

    @Test fun mixedNumberingKeepsCommonCreditsAndTheSelectedHeaderWithoutColon() {
        val description = """
            Berlin Philharmonic / Wilhelm Furtwängler
            第1乐章 Allegro
            Recorded 1952
            【P1】 海顿第九十四交响曲
            小提琴: Other Guest
            [P2] 贝多芬第三交响曲 富特文格勒
            Edwin Fischer, piano
            P3 不属于第二分P的人名
            分P4 莫扎特
            05. 舒伯特
        """.trimIndent()
        val p2 = biliDescriptionCredits(description, 2)
        assertTrue(p2.contains("Berlin Philharmonic / Wilhelm Furtwängler"))
        assertTrue(p2.contains("Recorded 1952"))
        assertTrue(p2.contains("贝多芬第三交响曲 富特文格勒"))
        assertTrue(p2.contains("Edwin Fischer, piano"))
        assertFalse(p2.contains("Other Guest"))
        assertFalse(p2.contains("不属于第二分P"))
        assertEquals(
            biliDescriptionCredits(description, null),
            biliDescriptionCredits(description, 99),
        )
        assertFalse(biliDescriptionCredits(description, null).contains("Edwin Fischer"))
        assertTrue(biliDescriptionCredits(description, null).contains("Berlin Philharmonic"))
        assertTrue(biliDescriptionCredits(description, 5).contains("舒伯特"))
    }

    @Test fun discAndPartHeadingsAndLateCredits() {
        val description = (List(80) { "notes" } + listOf(
            "Edwin Fischer, piano",
            "CD1 Mozart",
            "Disc 2 Bach",
            "Part 3 Brahms",
        )).joinToString("\n")
        assertTrue(biliDescriptionCredits(description, 2).contains("Edwin Fischer"))
        assertTrue(biliDescriptionCredits(description, 2).contains("Bach"))
        assertFalse(biliDescriptionCredits(description, 2).contains("Mozart"))
        assertTrue(biliDescriptionCredits(description, 3).contains("Brahms"))
        assertTrue(biliDescriptionCredits("第1乐章: Allegro\nEdwin Fischer, piano", null).contains("Edwin Fischer"))
    }

    @Test fun numberedTracksInheritTheSeasonHeadingAndPlainCreditsReachRecognition() {
        val engine = RecognitionEngine(bootstrapFixture())
        for (part in listOf("01", "02", "CD1", "Disc 2", "Track 03", "Part 1", "P3", "I.", "IV.")) {
            // Catalog cache joins the video's title and ugc_season.title with a newline.
            val result = engine.recognize(PlayableSource(
                id = "bili:part", groupId = "bili", parentTitle = "手头的录音\nBeethoven Op.21",
                partTitle = part, description = "Berlin Philharmonic / Furtwangler\n[P1] Allegro",
                partIndex = 1,
            ))
            assertEquals(part, "local:beethoven-op21", result.works.single().id)
            assertTrue(part, result.performers.any { it.id == "local:furtwangler" })
        }
    }

    @Test fun proseBiographyDoesNotLeakUnrelatedPerformersFromDescription() {
        val desc = """
            Cello – Paul Szabo
            Composed By – Ludwig van Beethoven
            Violin [Violon I] – Sándor Végh
            Végh Quartet (1940-1980)

            维格四重奏（Végh Quartet）是20世纪最具传奇色彩的弦乐四重奏组合之一，由匈牙利小提琴家山多尔·维格于1940年创立。师从小提琴学派奠基人胡拜伊，并受科达伊指导作曲。大提琴家保罗·萨博作为卡萨尔斯弟子，影响包括伊莎贝尔·福斯特。相较于意大利四重奏或阿尔班·贝尔格四重奏，维格四重奏更像灵魂的苦修。
            Carl Friedberg was a German pianist. His students included Malcolm Frager, Bruce Hungerford, and Nina Simone.
        """.trimIndent()
        val credits = biliDescriptionCredits(desc, 13)
        assertTrue(credits.contains("Végh Quartet"))
        assertTrue(credits.contains("Cello – Paul Szabo"))
        assertFalse(credits.contains("意大利四重奏"))
        assertFalse(credits.contains("阿尔班·贝尔格四重奏"))
        assertFalse(credits.contains("Nina Simone"))
        assertFalse(credits.contains("Malcolm Frager"))
    }

    @Test fun nonCollectionParentSharesSinglePerformerAndRubinsteinRecordingsResolve() {
        val engine = RecognitionEngine(bootstrapFixture())
        val nikolayeva = engine.recognize(PlayableSource(
            id = "bili:nik:5", groupId = "bili:nik",
            parentTitle = "【尼古拉耶娃】巴赫 - 六首帕蒂塔，法国序曲（1980）",
            partTitle = "BWV 830", partIndex = 5,
        ))
        assertEquals("local:bach", nikolayeva.composer?.id)
        assertTrue(nikolayeva.performers.any { it.id == "local:nikolayeva" })

        val kempff = engine.recognize(PlayableSource(
            id = "bili:kempff:1", groupId = "bili:kempff",
            parentTitle = "Kempff-Brahms: Fantasias (Seven Piano Pieces), Op. 116; Four Piano Pieces, Op119",
            partTitle = "Four Piano Pieces, Op. 119 No. 1, Intermezzo in B Minor", partIndex = 1,
        ))
        assertTrue(kempff.performers.any { it.id == "local:kempff" })

        val rubinstein = engine.recognize(PlayableSource(
            id = "bili:rub:8", groupId = "bili:rub",
            parentTitle = "鲁宾斯坦 RCA专辑全集 142CD 加封面重做 Rubinstein Complete RCA Abum Collection",
            partTitle = "CD8 The Early Recordings 1931-1939", partIndex = 8,
        ))
        assertEquals(listOf("local:arthur-rubinstein"), rubinstein.performers.map { it.id })

        for ((title, expectedId) in listOf(
            "K.570 Kapell" to "local:kapell",
            "K.331 L.-Levy" to "local:lazare-levy",
            "K.311 Zecchi" to "local:zecchi",
            "K.576 Valmalète" to "local:valmalete",
            "K.545 S. Neuhaus" to "local:stanislav-neuhaus",
            "Das Lied von der Erde 1951.3.28 VSO" to "local:vienna-symphony",
        )) {
            val r = engine.recognize(PlayableSource("bili:t:$title", "bili:t", "", title))
            assertTrue("$title -> ${r.performers}", r.performers.any { it.id == expectedId })
        }

        assertEquals(ContentKind.LECTURE, engine.recognize(PlayableSource("l:1", "l:1", "", "西贝柳斯第五交响曲聆听指南")).kind)
        val volume = engine.recognize(PlayableSource("l:2", "l:2", "", "【版本挑选】巴赫全集 Vol.5——室内乐作品(BWV1014-1040)"))
        assertEquals(ContentKind.PERFORMANCE, volume.kind)
        assertEquals("local:bach", volume.composer?.id)
        assertEquals(ContentKind.LECTURE, engine.recognize(PlayableSource("l:3", "l:3", "", "【版本挑选】巴赫室内乐唱片推荐")).kind)
    }

    @Test fun mahlersConcertmasterDoesNotMisattributeBeethovenOp131ToMahler() {
        val seed = bootstrapFixture()
        val dict = object : Dictionary by seed {
            override fun possible(key: String) =
                key in setOf("stringquartetno14", "wdq255op131", "pianosonatano29", "pianosonatainbflatmajorop106", "wdq255op106", "localmendelssohnop106") ||
                    seed.possible(key)
            override fun alias(key: String) = when (key) {
                "stringquartetno14", "wdq255op131" -> listOf(AliasRef("local:beethoven-op131", "work"))
                "pianosonatano29", "wdq255op106" -> listOf(AliasRef("local:beethoven-op106", "work"))
                "pianosonatainbflatmajorop106", "localmendelssohnop106" -> listOf(AliasRef("oo:mendelssohn-op106", "work"))
                else -> seed.alias(key)
            }
            override fun work(id: String) = when (id) {
                "local:beethoven-op131" -> Work(id, "String Quartet no. 14 in C sharp minor, op. 131", "wd:Q255", "chamber", catalogue = "Op.131")
                "local:beethoven-op106" -> Work(id, "Piano Sonata no. 29 in B flat major, op. 106", "wd:Q255", "sonata", catalogue = "Op.106")
                "oo:mendelssohn-op106" -> Work(id, "Piano Sonata in B flat major, op. 106", "local:mendelssohn", "sonata", catalogue = "Op.106")
                else -> seed.work(id)
            }
        }
        val engine = RecognitionEngine(dict)
        val parent = "[Biddulph] Mahler's Concertmaster Arnold Rosé and the Rosé String Quartet"
        val part = "String Quartet in C-Sharp Minor, Op. 131 - I Adagio non troppo e molto espressiv"

        val parentRec = engine.recognize(PlayableSource("bili:av98871065", "bili:av98871065", "", parent))
        assertFalse("Mahler's Concertmaster must not be treated as composer Mahler", parentRec.composer?.id == "local:mahler")

        val partRec = engine.recognize(PlayableSource("bili:av98871065:10", "bili:av98871065", parent, part, partIndex = 10))
        assertEquals("wd:Q255", partRec.composer?.id)
        assertEquals(listOf("local:beethoven-op131"), partRec.works.map { it.id })

        // Cross-composer collision for unnumbered Piano Sonata in B-flat major, Op. 106 must NOT guess.
        val ambiguous = engine.recognize(PlayableSource("bili:ambig", "bili:ambig", "", "Piano Sonata in B-flat Major, Op. 106"))
        assertTrue("Ambiguous unnumbered opus should not guess a composer: ${ambiguous.works}", ambiguous.works.isEmpty())
    }

    @Test fun movementMarkingsLikeMenuettoAndAdieuNeverMisattributeBeethovenSonataToElgar() {
        val seed = bootstrapFixture()
        val dict = object : Dictionary by seed {
            override fun possible(key: String) =
                key in setOf("menuetto", "minuetto", "adieu", "arietta", "andantino", "trio") ||
                    seed.possible(key)
            override fun alias(key: String) = when (key) {
                "menuetto" -> listOf(AliasRef("oo:elgar-menuetto", "work"))
                "adieu" -> listOf(AliasRef("oo:elgar-adieu", "work"))
                "minuetto" -> listOf(AliasRef("oo:granados-minuetto", "work"))
                "arietta" -> listOf(AliasRef("oo:pachelbel-arietta", "work"))
                "andantino" -> listOf(AliasRef("oo:busoni-andantino", "work"))
                "trio" -> listOf(AliasRef("oo:satie-trio", "work"))
                else -> seed.alias(key)
            }
            override fun work(id: String) = when (id) {
                "oo:elgar-menuetto" -> Work(id, "Menuetto, for orchestra", "local:elgar", "orchestral")
                "oo:elgar-adieu" -> Work(id, "Adieu", "local:elgar", "piano")
                "oo:granados-minuetto" -> Work(id, "Minuetto", "local:granados", "piano")
                "oo:pachelbel-arietta" -> Work(id, "Arietta", "local:pachelbel", "organ")
                "oo:busoni-andantino" -> Work(id, "Andantino", "local:busoni", "chamber")
                "oo:satie-trio" -> Work(id, "Trio", "local:satie", "chamber")
                else -> seed.work(id)
            }
            override fun composer(id: String) = when (id) {
                "local:elgar" -> Composer(id, "Edward Elgar")
                "local:granados" -> Composer(id, "Enrique Granados")
                "local:pachelbel" -> Composer(id, "Johann Pachelbel")
                "local:busoni" -> Composer(id, "Ferruccio Busoni")
                "local:satie" -> Composer(id, "Erik Satie")
                else -> seed.composer(id)
            }
        }
        val engine = RecognitionEngine(dict)
        val samples = listOf(
            "Piano Sonata No. 1, Op. 2 No. 1: III. Menuetto. Allegretto",
            "III. Menuetto - Trio",
            "Piano Sonata No. 18, Op. 31 No. 3: III. Menuetto. Moderato e grazioso",
            "II. Arietta: Adagio molto semplice e cantabile",
            "Sonata No. 26: II. Abwesenheit (Adieu)",
            "III. Minuetto",
            "II. Andantino"
        )
        for (title in samples) {
            val rec = engine.recognize(PlayableSource("local:$title", "local:$title", "", title))
            assertFalse("'$title' must not be misattributed to Elgar: ${rec.composer}", rec.composer?.id == "local:elgar")
            assertTrue("'$title' must not invent a composer from a movement marking: ${rec.works}", rec.works.isEmpty())
        }
    }
}
