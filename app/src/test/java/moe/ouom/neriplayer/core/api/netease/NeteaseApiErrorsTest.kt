package moe.ouom.neriplayer.core.api.netease

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseApiErrorsTest {

    @Test
    fun `risk control and throttling codes are classified properly`() {
        val risk = neteaseApiFailureOrNull(
            JSONObject("""{"code":-462,"data":{"blockText":"请完成安全验证"}}""")
        )
        assertTrue(risk is NeteaseRiskControlException)
        assertEquals(-462, risk?.code)
        assertEquals("请完成安全验证", risk?.serverMessage)

        val throttled = neteaseApiFailureOrNull(JSONObject("""{"code":405,"message":"操作频繁"}"""))
        assertTrue(throttled is NeteaseThrottledException)
        assertEquals(405, throttled?.code)
    }

    @Test
    fun `abroad search results are decrypted in place`() {
        val raw = """{"result":"${NeteaseAbroadCipherTest.ABROAD_CIPHER}","code":200,"abroad":true}"""
        val decoded = JSONObject(decodeNeteaseAbroadSearchResponse(raw))
        assertEquals(200, decoded.getInt("code"))
        assertEquals("晴天", decoded.getJSONObject("result").getJSONArray("songs").getJSONObject(0).getString("name"))
    }

    @Test
    fun `detects 50000005 web search login requirement`() {
        assertTrue(isNeteaseWebSearchLoginRequired("""{"code":50000005}"""))
        assertNull(neteaseApiFailureOrNull(JSONObject("""{"code":200}""")))
    }
}
