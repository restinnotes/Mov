package moe.ouom.neriplayer.core.api.qq

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QqProtocolTest {
    @Test fun libraryCombinesCreatedAndSavedPlaylistsByRemoteId() {
        val data = JSONObject("""{"v_playlist":[
            {"tid":"142","dirName":"Quartets","songNum":32},
            {"dissid":142,"title":"Duplicate"},
            {"dissId":"189","dissname":"Piano","song_cnt":5},
            {"tid":0,"title":"Unavailable"}
        ]}""")
        val page = QqProtocol.page(data, QqKind.MINE, 1)
        assertEquals(listOf("142", "189"), page.collections.map { it.key })
        assertEquals(listOf("Quartets", "Piano"), page.collections.map { it.title })
        assertEquals(listOf(32, 5), page.collections.map { it.count })
        assertFalse(page.more)
    }

    @Test fun favoriteLookupUsesProviderProfileInsteadOfPlainAccountId() {
        assertNull(QqProtocol.profileUin(qqJson("uin" to 100)))
        assertEquals("abc", QqProtocol.profileUin(qqJson("info" to qqJson("encrypt_uin" to "abc"))))
    }

    @Test fun existingWebSessionRequiresConfirmationButNewScanIsDetected() {
        val login = QqWebLogin()
        val prior = "uin=123; qqmusic_key=prior"
        assertEquals(prior, login.candidate(prior, null))
        assertNull(login.candidate(prior, prior))
        assertEquals(prior, login.candidate(prior, null, manual = true))
        val replacement = "uin=123; qqmusic_key=replacement"
        assertEquals(replacement, login.candidate(replacement, null))
        assertNull(login.candidate(replacement, prior))
    }

    @Test fun webLoginWaitsForCompleteSessionAndCanRetry() {
        val login = QqWebLogin()
        assertNull(login.candidate(null, null))
        assertNull(login.candidate("uin=123", "qqmusic_key=incomplete"))
        val raw = "uin=o00123; qm_keyst=abc"
        assertEquals(raw, login.candidate(null, raw))
        assertNull(login.candidate(raw, raw))
        assertNull(login.candidate("$raw; counter=2", null))
        assertEquals(raw, login.candidate(raw, null, manual = true))
        val next = "wxuin=456; wxkey=W_Xnext"
        assertEquals(next, login.candidate(raw, next))
        assertNull(login.candidate(raw, next))
    }

    @Test fun signsExactBytes() {
        assertEquals("zzcf8e26805gyafigxmxjehoe02mvsjjgtwzw6f1a05f9", QqProtocol.sign("{}"))
    }

    @Test fun credentialsKeepOnlyProviderFields() {
        val v = QqProtocol.credential("uin=o000123; qm_keyst=x=y; unrelated=no; refresh_key=renew", 100)
        assertEquals("123", v.getString("str_musicid"))
        assertEquals("x=y", v.getString("musickey"))
        assertFalse(v.has("unrelated"))
        val refresh = QqProtocol.refreshParams(v)
        assertEquals("renew", refresh.getString("refresh_key"))
        assertEquals(2, refresh.getInt("loginMode"))
        assertFalse(refresh.has("saved"))
        assertTrue(runCatching { QqProtocol.credential("uin=123") }.isFailure)
    }

    @Test fun preservesDiscOrderAndAccess() {
        val raw = JSONObject("""{"mid":"test","name":"<em>Op.</em> 9","index_cd":1,"index_album":4,
            "interval":72,"pay":{"pay_play":1},"singer":[{"name":"Karajan"}],"album":{"mid":"A","name":"Box"}}""")
        val track = requireNotNull(QqProtocol.track(raw))
        assertEquals(2,track.disc)
        assertEquals(4,track.number)
        val first = track.copy(disc = 1, number = 8)
        val second = track.copy(number = 1)
        assertEquals(listOf(first,second,track),QqProtocol.orderedAlbum(listOf(track,second,first)))
        assertEquals("vip",track.song.qqAccess)
        assertEquals("Op. 9",track.song.name)
        assertEquals(72000L,track.song.durationMs)
        assertEquals("test",track.song.audioId)
        raw.remove("pay")
        assertEquals("unavailable",QqProtocol.track(raw.put("fnote",4009))?.song?.qqAccess)
    }

    @Test fun albumSearchUsesMidAndYear() {
        val data = JSONObject("""{"meta":{"nextpage":2},"body":{"item_album":[
            {"albummid":"abc","id":5,"publish_date":"1963-01-02","name":"Live"}]}}""")
        val page = QqProtocol.page(data,QqKind.ALBUM,1)
        assertEquals("abc",page.collections.single().key)
        assertEquals("1963",page.collections.single().year)
        assertTrue(page.more)
    }

    @Test fun acceptsOnlyFullClearStreams() {
        val base = "https://dl.stream.qqmusic.qq.com/"
        val name = "M500abc.mp3"
        fun url(path: String) = QqProtocol.fullUrl(qqJson("purl" to path,"result" to 0), name, base)
        assertEquals(base + name, url(name))
        assertNull(url("RS02abc.mp3"))
        assertNull(url("M500abc.mgg"))
        assertNull(url("$name?preview=1"))
        assertNull(url("https://other.example/$name"))
    }
}
