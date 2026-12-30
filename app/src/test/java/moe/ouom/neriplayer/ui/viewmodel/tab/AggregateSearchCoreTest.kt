package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchExpansion
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import moe.ouom.neriplayer.core.api.qq.QqProtocol
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException

class AggregateSearchCoreTest {

    @Test
    fun `incomplete account responses do not imply non membership`() {
        assertEquals(QqEntitlementStatus.UNKNOWN, QqProtocol.parseVipEntitlement(JSONObject("""{"svip":0}""")))
        assertEquals(QqEntitlementStatus.UNKNOWN, QqProtocol.parseVipEntitlement(JSONObject("""{"identity":{}}""")))
        assertEquals(QqEntitlementStatus.NONE, QqProtocol.parseVipEntitlement(JSONObject("""{"identity":{"vip":0}}""")))
        assertEquals(NeteaseEntitlementStatus.UNKNOWN, parseNeteaseEntitlementJson(JSONObject("""{"code":200,"profile":{}}""")))
        assertEquals(NeteaseEntitlementStatus.UNKNOWN, parseNeteaseEntitlementJson(JSONObject("""{"code":200}""")))
        assertEquals(NeteaseEntitlementStatus.ANONYMOUS, parseNeteaseEntitlementJson(JSONObject("""{"code":200,"account":null}""")))
        assertEquals(NeteaseEntitlementStatus.VIP, parseNeteaseEntitlementJson(JSONObject("""{"code":200,"profile":{"vipType":11}}""")))
    }

    @Test
    fun `entitlement classification folds only confirmed restricted songs`() {
        val qqVip = SongItem(id = 1L, name = "A", artist = "B", album = "", albumId = 0L, durationMs = 1L, coverUrl = null, channelId = "qq", qqAccess = "vip")
        val qqDead = qqVip.copy(qqAccess = "unavailable")
        val neVip = qqVip.copy(channelId = "netease", qqAccess = null, neteaseFee = 1)
        val nePaid = neVip.copy(neteaseFee = 4)
        val bili = qqVip.copy(channelId = "bilibili", qqAccess = null)

        assertEquals(TrackPlayability.RESTRICTED, classifySongPlayability(qqVip, SearchEntitlements(qq = QqEntitlementStatus.NONE)))
        assertEquals(TrackPlayability.PLAYABLE, classifySongPlayability(qqVip, SearchEntitlements(qq = QqEntitlementStatus.VIP)))
        assertEquals(TrackPlayability.UNKNOWN, classifySongPlayability(qqVip, SearchEntitlements(qq = QqEntitlementStatus.UNKNOWN)))
        assertEquals(TrackPlayability.RESTRICTED, classifySongPlayability(qqDead, SearchEntitlements(qq = QqEntitlementStatus.SVIP)))
        assertEquals(TrackPlayability.RESTRICTED, classifySongPlayability(neVip, SearchEntitlements(netease = NeteaseEntitlementStatus.ANONYMOUS)))
        assertEquals(TrackPlayability.PLAYABLE, classifySongPlayability(neVip, SearchEntitlements(netease = NeteaseEntitlementStatus.VIP)))
        assertEquals(TrackPlayability.RESTRICTED, classifySongPlayability(nePaid, SearchEntitlements(netease = NeteaseEntitlementStatus.ANONYMOUS)))
        for (status in listOf(NeteaseEntitlementStatus.VIP, NeteaseEntitlementStatus.NONE, NeteaseEntitlementStatus.UNKNOWN)) {
            assertEquals(TrackPlayability.UNKNOWN, classifySongPlayability(nePaid, SearchEntitlements(netease = status)))
        }
        assertEquals(TrackPlayability.PLAYABLE, classifySongPlayability(bili, SearchEntitlements(qq = QqEntitlementStatus.NONE, netease = NeteaseEntitlementStatus.NONE)))
    }

    @Test
    fun `source availability ignores auth failures and backs off after two network failures`() {
        SourceAvailabilityTracker.clearForTests()
        val src = ClassicalAggregateSource.YOUTUBE

        SourceAvailabilityTracker.recordSearchFailure(src, IOException("YouTube not logged in"), 1_000L)
        assertFalse(SourceAvailabilityTracker.isInCooldown(src, 1_000L))

        SourceAvailabilityTracker.recordSearchFailure(src, SocketTimeoutException("timed out"), 2_000L)
        assertFalse(SourceAvailabilityTracker.isInCooldown(src, 2_000L))

        SourceAvailabilityTracker.recordSearchFailure(src, SocketTimeoutException("timed out"), 3_000L)
        assertTrue(SourceAvailabilityTracker.isInCooldown(src, 3_000L))
        assertFalse(SourceAvailabilityTracker.isInCooldown(src, 63_000L))

        SourceAvailabilityTracker.reset(src)
        assertFalse(SourceAvailabilityTracker.isInCooldown(src, 3_000L))
    }

    @Test
    fun `classical query expansion fixes unspaced chinese movement orchestra collision and duplicates`() {
        val sym7 = ClassicalSearchExpansion.buildPlan("贝多芬第七交响曲", null)
        assertTrue(sym7.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.YOUTUBE).any { it.contains("Beethoven") && it.contains("Symphony No. 7") })

        val sym1m2 = ClassicalSearchExpansion.buildPlan("贝多芬第一交响曲第二乐章", null)
        assertTrue(sym1m2.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.BILIBILI).any { it.contains("第二乐章") })
        assertTrue(sym1m2.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.YOUTUBE).any { it.contains("Movement 2") })

        val beeth9 = ClassicalSearchExpansion.buildPlan("Beethoven Symphony No. 9", null)
        assertFalse(beeth9.allVariants.any { it.contains("Vienna", ignoreCase = true) })

        val rach3 = ClassicalSearchExpansion.buildPlan("拉赫玛尼诺夫 拉三", null)
        assertFalse(rach3.allVariants.any { Regex("(?i)Rachmaninoff\\s+Rachmaninoff").containsMatchIn(it) })

        val richter = ClassicalSearchExpansion.buildPlan("里希特", null)
        assertTrue(richter.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.YOUTUBE).contains("Richter"))
        assertFalse(richter.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.YOUTUBE).contains("Sviatoslav Richter"))

        val lipatti = ClassicalSearchExpansion.buildPlan("李帕蒂 肖邦圆舞曲", null)
        assertTrue(lipatti.queriesFor(moe.ouom.neriplayer.core.classical.catalog.ClassicalSearchPlatform.YOUTUBE).any { it.contains("Lipatti") && it.contains("Chopin") && it.contains("Waltz") })
    }
}
