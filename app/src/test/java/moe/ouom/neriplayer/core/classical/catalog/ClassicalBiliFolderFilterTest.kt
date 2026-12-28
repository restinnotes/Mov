package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalBiliFolderFilterTest {
    @Test
    fun preservesClassicalAndMusicFolders() {
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("交响（演出、录音）"))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("古典钢琴历史录音"))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("巴赫与贝多芬"))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("Classical Piano Recitals"))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("我的音乐收藏"))
    }

    @Test
    fun excludesClearlyNonClassicalFoldersByTitle() {
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("美食菜谱与做饭"))
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("Python编程与算法教程"))
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("原神与黑神话攻略"))
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("鬼畜搞笑沙雕日常"))
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("数码装机评测"))
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("健身运动减脂"))
    }

    @Test
    fun entertainmentSeriesCanStillBeRescuedByClassicalEvidence() {
        for (title in listOf("道道子和理理美", "道理公寓", "星空读书会", "《是，首相》与《是，大臣》", "易拉罐盘点v圈典中典歌曲")) {
            assertTrue(title, ClassicalBiliFolderFilter.isObviouslyNonClassical(title))
        }
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("音乐读书会"))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("星空读书会", listOf("Brahms Op. 118")))
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("阿图尔·施纳贝尔遗产保全录"))
    }

    @Test
    fun neutralFolderIsExcludedOnlyWhenCachedVideosHaveZeroClassicalSignal() {
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("默认收藏夹"))
        val randomVideos = listOf(
            "十分钟学会红烧肉",
            "2026年手机对比评测",
            "猫咪迷惑行为大赏",
            "周末露营Vlog",
            "家居收纳技巧",
            "电影一口气看完",
        )
        assertTrue(ClassicalBiliFolderFilter.isObviouslyNonClassical("默认收藏夹", randomVideos))
        val mixedVideos = randomVideos.dropLast(1) + "Edwin Fischer - Beethoven Piano Sonata No. 32 Op. 111"
        assertFalse(ClassicalBiliFolderFilter.isObviouslyNonClassical("默认收藏夹", mixedVideos))
    }
}
