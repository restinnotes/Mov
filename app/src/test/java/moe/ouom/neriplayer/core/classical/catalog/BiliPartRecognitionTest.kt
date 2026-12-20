package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliPartRecognitionTest {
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
        assertEquals(ContentKind.LECTURE, engine.recognize(PlayableSource("l:2", "l:2", "", "【版本挑选】巴赫全集 Vol.5——室内乐作品(BWV1014-1040)")).kind)
    }
}
