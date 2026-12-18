package moe.ouom.neriplayer.core.api.netease

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseRealIpResolverTest {

    @Test
    fun `auto cn mode yields valid ipv4 and rotates cleanly`() {
        val resolver = NeteaseRealIpResolver()
        resolver.updateConfig(NeteaseRealIpMode.AUTO_CN)
        val first = resolver.resolveHeaderIpOrNull()
        assertNotNull(first)
        assertTrue(NeteaseRealIpResolver.isValidIpLiteral(first!!))
        assertEquals(first, resolver.resolveHeaderIpOrNull())

        val rotated = resolver.rotateSessionIp()
        assertNotNull(rotated)
        assertTrue(NeteaseRealIpResolver.isValidIpLiteral(rotated!!))
    }

    @Test
    fun `disabled mode omits header and custom mode validates input`() {
        val resolver = NeteaseRealIpResolver()
        resolver.updateConfig(NeteaseRealIpMode.DISABLED)
        assertNull(resolver.resolveHeaderIpOrNull())

        resolver.updateConfig(NeteaseRealIpMode.CUSTOM, "114.80.166.240")
        assertEquals("114.80.166.240", resolver.resolveHeaderIpOrNull())

        resolver.updateConfig(NeteaseRealIpMode.CUSTOM, "bad\nheader")
        assertNull(resolver.resolveHeaderIpOrNull())
    }
}
