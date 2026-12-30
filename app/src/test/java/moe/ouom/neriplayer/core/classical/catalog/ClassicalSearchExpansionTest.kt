package moe.ouom.neriplayer.core.classical.catalog

import java.io.File
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.ExploreSearchResult
import moe.ouom.neriplayer.ui.viewmodel.tab.mergeClassicalVariantResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalSearchExpansionTest {

    private val bootstrapDict: Dictionary by lazy {
        val assetDir = listOf(
            File("src/main/assets/classical/v1"),
            File("app/src/main/assets/classical/v1"),
        ).first { it.isDirectory }
        Bootstrap(
            File(assetDir, "bootstrap.json").readBytes(),
            File(assetDir, "bloom.bin").readBytes(),
        )
    }

    @Test
    fun `schumann op13 and all its aliases map to the same multilingual bundle`() {
        val inputs = listOf("舒曼op13", "舒曼 op13", "舒曼 交响练习曲", "交响练习曲", "Schumann Symphonic Etudes", "Études symphoniques")
        for (q in inputs) {
            val plan = ClassicalSearchExpansion.buildPlan(q, bootstrapDict)
            assertTrue("Expected classical plan for $q", plan.isClassical)
            assertTrue("Bili missing zh title for $q: ${plan.byPlatform}",
                plan.queriesFor(ClassicalSearchPlatform.BILIBILI).any { it.contains("交响练习曲") })
            assertTrue("YT missing Symphonic Etudes for $q: ${plan.byPlatform}",
                plan.queriesFor(ClassicalSearchPlatform.YOUTUBE).any { it.contains("Symphonic Etudes") })
            assertTrue("YT missing Op. 13 or Etudes symphoniques for $q: ${plan.byPlatform}",
                plan.queriesFor(ClassicalSearchPlatform.YOUTUBE).any { it.contains("Etudes symphoniques") || it.contains("Op. 13") })
        }
    }

    @Test
    fun `composer scoped work disambiguation never grafts wrong composer`() {
        val rach = ClassicalSearchExpansion.buildPlan("拉赫玛尼诺夫 第三钢琴协奏曲", bootstrapDict)
        assertTrue(rach.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Rachmaninoff Piano Concerto No. 3"))
        assertTrue(rach.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Rachmaninoff Op. 30"))
        assertFalse("Must never contain Bartok BB127", rach.allVariants.any { it.contains("BB") || it.contains("127") })

        val mahler = ClassicalSearchExpansion.buildPlan("马勒 第九交响曲", bootstrapDict)
        assertTrue(mahler.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Mahler Symphony No. 9"))
        assertFalse("Must never contain Beethoven Op.125", mahler.allVariants.any { it.contains("125") || it.contains("Choral") })

        val debussyMoon = ClassicalSearchExpansion.buildPlan("德彪西 月光", bootstrapDict)
        assertTrue(debussyMoon.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Debussy Clair de lune"))
        assertFalse(debussyMoon.allVariants.any { it.contains("Beethoven") || it.contains("27") })

        val beetMoon = ClassicalSearchExpansion.buildPlan("贝多芬 月光", bootstrapDict)
        assertTrue(beetMoon.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Beethoven Moonlight Sonata"))
    }

    @Test
    fun `chinese shorthands and dual-role conductors expand cleanly`() {
        val furt = ClassicalSearchExpansion.buildPlan("富特文格勒 贝九", bootstrapDict)
        assertEquals(
            listOf("富特文格勒 贝九", "富特文格勒 贝多芬 第九交响曲", "Furtwangler Beethoven Symphony No. 9"),
            furt.queriesFor(ClassicalSearchPlatform.BILIBILI),
        )
        assertTrue(furt.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Furtwangler Beethoven Symphony No. 9"))

        val shost = ClassicalSearchExpansion.buildPlan("肖斯塔科维奇 op47", bootstrapDict)
        assertTrue(shost.queriesFor(ClassicalSearchPlatform.BILIBILI).contains("肖斯塔科维奇 第五交响曲"))
        assertFalse("Should use short surname, not full patronymic", shost.allVariants.any { it.contains("德米特里") })

        val bach = ClassicalSearchExpansion.buildPlan("巴赫bwv1004", bootstrapDict)
        assertTrue(bach.queriesFor(ClassicalSearchPlatform.BILIBILI).contains("巴赫 恰空"))
        assertFalse("Should use 巴赫 not 巴哈", bach.allVariants.any { it.contains("巴哈") })

        val liszt = ClassicalSearchExpansion.buildPlan("李斯特 b小调奏鸣曲", bootstrapDict)
        assertTrue(liszt.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Liszt Piano Sonata in B minor"))
        assertTrue(liszt.queriesFor(ClassicalSearchPlatform.YOUTUBE).contains("Liszt S. 178"))
    }

    @Test
    fun `non classical query produces zero extra variants`() {
        val plan = ClassicalSearchExpansion.buildPlan("周杰伦 晴天", bootstrapDict)
        assertFalse(plan.isClassical)
        assertEquals(listOf("周杰伦 晴天"), plan.queriesFor(ClassicalSearchPlatform.BILIBILI))
        assertEquals(listOf("周杰伦 晴天"), plan.queriesFor(ClassicalSearchPlatform.YOUTUBE))
    }

    @Test
    fun `mergeClassicalVariantResults boosts cross-variant consensus and demotes unrelated noise`() {
        val plan = ClassicalSearchExpansion.buildPlan("舒曼op13", bootstrapDict)
        fun song(id: Long, title: String, artist: String = "up") = ExploreSearchResult.Song(
            SongItem(
                id = id,
                name = title,
                artist = artist,
                album = "",
                albumId = 0L,
                durationMs = 180_000L,
                coverUrl = null,
                channelId = "bilibili",
                audioId = id.toString(),
            )
        )
        val consensus = song(1L, "舒曼 交响练习曲 Op.13 肯普夫")
        val primaryOnly = song(2L, "舒曼op13 现场")
        val expandedRelevant = song(3L, "Schumann Symphonic Etudes - Richter")
        val expandedNoise = song(4L, "某流行歌曲翻唱合集")

        val merged = mergeClassicalVariantResults(
            variantLists = listOf(
                listOf(primaryOnly, consensus),
                listOf(expandedNoise, consensus, expandedRelevant),
            ),
            plan = plan,
        )
        assertEquals(4, merged.size)
        assertEquals(consensus.stableKey, merged[0].stableKey)
        assertEquals(expandedNoise.stableKey, merged.last().stableKey)
    }

    @Test
    fun `qq platform produces multilingual classical expansion variants`() {
        val plan = ClassicalSearchExpansion.buildPlan("富特文格勒 贝九", bootstrapDict)
        assertTrue(plan.isClassical)
        val qqQueries = plan.queriesFor(ClassicalSearchPlatform.QQ)
        assertTrue("Expected multiple QQ variants, got $qqQueries", qqQueries.size >= 2)
        assertEquals("富特文格勒 贝九", qqQueries.first())
        assertTrue(
            "Expected canonical Chinese or English variant in $qqQueries",
            qqQueries.any { it.contains("第九交响曲") || it.contains("Symphony No. 9", ignoreCase = true) }
        )
    }

    @Test
    fun `surname-first translations, multi-performers and english youtube queries stay conservative`() {
        val bartok = ClassicalSearchExpansion.buildPlan("vegh quartet bartok", bootstrapDict)
        assertEquals(listOf("vegh quartet bartok", "维格四重奏 巴托克"), bartok.queriesFor(ClassicalSearchPlatform.BILIBILI))
        assertEquals(listOf("vegh quartet bartok"), bartok.queriesFor(ClassicalSearchPlatform.YOUTUBE))
        assertFalse(bartok.composerKeys.contains("贝拉"))

        val fricsay = ClassicalSearchExpansion.buildPlan("fricsay mozart", bootstrapDict)
        assertTrue(fricsay.queriesFor(ClassicalSearchPlatform.BILIBILI).contains("弗里乔伊 莫扎特"))
        assertFalse(fricsay.allVariants.any { it.contains("费伦茨") })

        val szigeti = ClassicalSearchExpansion.buildPlan("szigeti bach", bootstrapDict)
        assertTrue(szigeti.queriesFor(ClassicalSearchPlatform.BILIBILI).contains("西盖蒂 巴赫"))
        assertFalse(szigeti.allVariants.any { it.contains("约瑟夫") })

        val duo = ClassicalSearchExpansion.buildPlan("oistrakh richter", bootstrapDict)
        assertTrue(duo.allVariants.all { it.contains("richter", ignoreCase = true) })

        val goldberg = ClassicalSearchExpansion.buildPlan("gould goldberg", bootstrapDict)
        assertTrue(goldberg.allVariants.all { it.contains("goldberg", ignoreCase = true) })
    }

    @Test
    fun `mergeClassicalVariantResults strongly prioritizes original query over expanded-only double hits`() {
        val plan = ClassicalSearchExpansion.buildPlan("vegh quartet bartok", bootstrapDict)
        fun song(id: Long, title: String) = ExploreSearchResult.Song(
            SongItem(
                id = id,
                name = title,
                artist = "up",
                album = "",
                albumId = 0L,
                durationMs = 180_000L,
                coverUrl = null,
                channelId = "bilibili",
                audioId = id.toString(),
            )
        )
        val origTop = song(1L, "【Végh Quartet】巴托克：弦乐四重奏全集")
        val origNoise = song(2L, "完全无关的游戏视频")
        val expandedDouble = song(3L, "维格四重奏 巴托克弦乐四重奏全集")

        val merged = mergeClassicalVariantResults(
            variantLists = listOf(
                listOf(origTop, origNoise),
                listOf(expandedDouble),
                listOf(expandedDouble),
            ),
            plan = plan,
            originalVariantIdx = 0,
        )
        assertEquals(origTop.stableKey, merged[0].stableKey)
        assertEquals(expandedDouble.stableKey, merged[1].stableKey)
        assertEquals(origNoise.stableKey, merged.last().stableKey)
    }
}
