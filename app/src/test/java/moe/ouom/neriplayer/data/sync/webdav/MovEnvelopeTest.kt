package moe.ouom.neriplayer.data.sync.webdav

import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.annualBuckets
import moe.ouom.neriplayer.ui.screen.tab.settings.about.androidBuildNumber
import org.junit.Assert.*
import org.junit.Test

class MovEnvelopeTest {
    private val key = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"

    @Test fun matchesNodeCryptoVector() {
        val vector = Base64.getDecoder().decode(
            "TU9WMWMNzSlmxDNmkRJUSLuyW0/0EqSccy2yyKvBuFgb1xDdCQkJCQkJCQkJCQkJ231kV+gm0ZaLyF3fEhFSkTw+jedT"
        )
        assertEquals("hello", MovEnvelope.open(vector, "Alice", key).decodeToString())
        assertEquals(key, MovEnvelope.normalize(key.uppercase().chunked(8).joinToString(" - ")))
    }

    @Test fun randomizedAndAuthenticated() {
        val plain = ByteArray(4096) { it.toByte() }
        val encoded = MovEnvelope.seal(plain, "Alice", key, playback = true)
        assertTrue(MovEnvelope.sealed(encoded))
        assertFalse(MovEnvelope.sealed(plain))
        assertFalse(encoded.contentEquals(MovEnvelope.seal(plain, "Alice", key, playback = true)))
        assertArrayEquals(plain, MovEnvelope.open(encoded, "alice", key, playback = true))
        fun rejected(block: () -> Unit) {
            assertTrue(runCatching(block).exceptionOrNull() is MovKeyException)
        }
        rejected { MovEnvelope.open(encoded, "alice", null, playback = true) }
        rejected { MovEnvelope.open(encoded, "alice", key) }
        rejected { MovEnvelope.open(encoded, "alice", MovEnvelope.generate(), playback = true) }
        rejected { MovEnvelope.open(encoded, "bob", key, playback = true) }
        rejected { MovEnvelope.open(encoded.copyOf(63), "alice", key, playback = true) }
        for (i in listOf(0, 4, 36, 48, encoded.lastIndex)) {
            val altered = encoded.copyOf()
            altered[i] = (altered[i].toInt() xor 1).toByte()
            rejected { MovEnvelope.open(altered, "alice", key, playback = true) }
        }
    }

    @Test fun onlyOldOfficialServerIsMigrated() {
        assertEquals(MOV_CLOUD_SERVER_URL, canonicalSyncOrigin(" https://Sync.Restinnotes.me/ "))
        for (custom in listOf("https://sync.restinnotes.me.private", "https://sync.restinnotes.me/dav",
            "https://custom/?q=sync.restinnotes.me", "http://sync.restinnotes.me", "https://sync.restinnotes.me@private")) {
            assertEquals(custom, canonicalSyncOrigin(custom))
        }
    }

    @Test fun singaporeBuildDate() {
        assertEquals(202701010000L, androidBuildNumber(Instant.parse("2026-12-31T16:00:59Z").toEpochMilli()))
    }

    @Test fun annualReportUsesCalendarYearAndDeduplicatesSnapshots() {
        val newYear = Instant.parse("2026-12-31T16:00:00Z").toEpochMilli()
        val sample = PlaybackStatBucket(
            dayStartAt = newYear, id = 1, name = "private", artist = "", album = "", coverUrl = null,
            durationMs = 100000, totalListenMs = 85000, playCount = 1, lastPlayedAt = newYear,
            firstPlayedAt = newYear, mediaUri = null, localFilePath = null, localFileName = null,
            customName = null, customArtist = null, customCoverUrl = null, identityKey = "one"
        )
        val list = listOf(sample, sample.copy(totalListenMs = 123), sample.copy(dayStartAt = newYear - 1),
            sample.copy(dayStartAt = newYear + 86400000))
        assertEquals(listOf(sample), annualBuckets(list, 2027, ZoneId.of("Asia/Singapore"), newYear))
    }

    @Test fun credentialPurposeIsIsolatedAndDeviceApprovalWrapsKeyEndToEnd() {
        val credKey = MovEnvelope.generate()
        val secretPayload = """{"v":1,"provider":"qq","payload":{"raw":{"str_musicid":"123"}}}""".toByteArray()
        val sealed = MovEnvelope.sealWithPurpose(secretPayload, "Alice", credKey, "credentials")
        assertArrayEquals(secretPayload, MovEnvelope.openWithPurpose(sealed, "alice", credKey, "credentials"))
        assertTrue(runCatching { MovEnvelope.open(sealed, "alice", credKey, playback = false) }.exceptionOrNull() is MovKeyException)
        assertTrue(runCatching { MovEnvelope.open(sealed, "alice", credKey, playback = true) }.exceptionOrNull() is MovKeyException)

        val requester = MovEnvelope.generateEcdhKeyPair()
        val requesterPub = MovEnvelope.exportUncompressedPublicKey(requester.public)
        val (approverPub, wrapped) = MovEnvelope.wrapKeyForDevice("Alice", credKey, requesterPub)
        val unwrapped = MovEnvelope.unwrapKeyFromApprover("alice", requester.private, approverPub, wrapped)
        assertEquals(credKey, unwrapped)
        assertTrue(
            runCatching { MovEnvelope.unwrapKeyFromApprover("bob", requester.private, approverPub, wrapped) }
                .exceptionOrNull() is MovKeyException
        )
    }
}
