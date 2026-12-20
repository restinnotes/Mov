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
}
