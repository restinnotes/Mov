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

    @Test fun rfc9106Section53Argon2idVector() {
        val password = ByteArray(32) { 0x01 }
        val salt = ByteArray(16) { 0x02 }
        val secret = ByteArray(8) { 0x03 }
        val ad = ByteArray(12) { 0x04 }
        fun toHex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        val h0 = MovPasswordE2ee.argon2H0(password, salt, secret, ad, 32, 3, 4, 32)
        assertEquals(
            "2889de487eb42ae500c0007ed9252f1069eadec40d5765b485de6dc2437a67b8546a2f0acc1a0882db8fcf74714b472e94df421a5da1112ffa11434370a1e997",
            toHex(h0)
        )
        val tag = MovPasswordE2ee.argon2idRaw(password, salt, secret, ad, 32, 3, 4, 32)
        assertEquals(
            "0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659",
            toHex(tag)
        )
    }

    @Test fun rfc5869Case1HkdfSha256Vector() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = "000102030405060708090a0b0c".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val info = "f0f1f2f3f4f5f6f7f8f9".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val prk = MovPasswordE2ee.hkdfExtract(salt, ikm)
        val okm = MovPasswordE2ee.hkdfExpand(prk, info, 42)
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            okm.joinToString("") { "%02x".format(it) }
        )
    }

    @Test fun matchesRustPasswordE2eeVectorAndWrapsDekSafely() {
        val keys = MovPasswordE2ee.deriveKeys(
            "Alice",
            "MovClassical!2026",
            "00112233445566778899aabbccddeeff",
            MovKdfParams()
        )
        assertEquals(
            "d90f0e791505f2fc137441528ed0d1df39d589abd8f748d821ed5a64be0471bd",
            keys.authKeyHex
        )
        assertEquals(
            "7bfa098bebbfabb79e9b6f2837cd430fd175cd4446ab8b2f5010b8fcd8e3bee6",
            keys.encKey.joinToString("") { "%02x".format(it) }
        )

        val dek = "42".repeat(32)
        val keyId = MovEnvelope.keyId(dek)
        val wrapped = MovPasswordE2ee.wrapDek("Alice", keys.encKey, dek)
        assertEquals(dek, MovPasswordE2ee.unwrapDek("alice", keys.encKey, wrapped, keyId))
        assertTrue(runCatching { MovPasswordE2ee.unwrapDek("bob", keys.encKey, wrapped, keyId) }.isFailure)
        assertTrue(runCatching { MovPasswordE2ee.unwrapDek("alice", keys.encKey, wrapped, "00".repeat(32)) }.isFailure)
        val altered = Base64.getDecoder().decode(wrapped)
        altered[30] = (altered[30].toInt() xor 1).toByte()
        assertTrue(
            runCatching {
                MovPasswordE2ee.unwrapDek("alice", keys.encKey, Base64.getEncoder().encodeToString(altered), keyId)
            }.isFailure
        )
        assertNotNull(MovPasswordE2ee.validatePasswordForE2ee("alice", "1234567"))
        assertNotNull(MovPasswordE2ee.validatePasswordForE2ee("alice", "12345678"))
        assertNotNull(MovPasswordE2ee.validatePasswordForE2ee("alice", "alice"))
        assertNull(MovPasswordE2ee.validatePasswordForE2ee("alice", "goodpass99"))
    }
}
