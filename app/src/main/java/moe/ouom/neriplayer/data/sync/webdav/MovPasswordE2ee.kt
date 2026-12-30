package moe.ouom.neriplayer.data.sync.webdav

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class MovKdfParams(
    val m: Int = MovPasswordE2ee.DEFAULT_KDF_M,
    val t: Int = MovPasswordE2ee.DEFAULT_KDF_T,
    val p: Int = MovPasswordE2ee.DEFAULT_KDF_P
)

data class MovDerivedKeys(
    val authKeyHex: String,
    val encKey: ByteArray
) {
    fun clear() {
        encKey.fill(0)
    }
}

/**
 * Zero-dependency RFC 9106 Argon2id (v=0x13, type=2) + RFC 5869 HKDF-SHA256
 * + AES-256-GCM DEK wrap/unwrap ("MOVK").
 * Verified against RFC 9106 Section 5.3, RFC 5869 Case 1, and Desktop Rust vectors.
 */
internal object MovPasswordE2ee {
    const val AUTH_MODE = "e2ee-v2"
    const val KDF_ALG = "argon2id-v1"
    const val DEFAULT_KDF_M = 19456
    const val DEFAULT_KDF_T = 2
    const val DEFAULT_KDF_P = 1

    private const val MIN_KDF_M = 16384
    private const val MAX_KDF_M = 262144
    private const val MIN_KDF_T = 2
    private const val MAX_KDF_T = 10
    private const val MIN_KDF_P = 1
    private const val MAX_KDF_P = 4

    private const val ARGON2_VERSION = 0x13
    private const val ARGON2_TYPE_ID = 2
    private const val BLOCK_WORDS = 128 // 1024 bytes = 128 Long
    private const val SYNC_POINTS = 4

    private val WRAPPED_MAGIC = "MOVK".toByteArray(Charsets.US_ASCII)
    private const val WRAPPED_DEK_BYTES = 4 + 12 + 32 + 16
    private val random = SecureRandom()

    private val WEAK_PASSWORDS = setOf(
        "12345678", "123456789", "1234567890", "87654321", "88888888",
        "00000000", "11111111", "password", "password1", "password123",
        "qwertyui", "qwerty123", "abcdefgh", "iloveyou", "admin123"
    )

    private val BLAKE2B_IV = longArrayOf(
        0x6a09e667f3bcc908L,
        -0x4498517a7b3558c5L, // 0xbb67ae8584caa73b
        0x3c6ef372fe94f82bL,
        -0x5ab00ac5a0e2c90fL, // 0xa54ff53a5f1d36f1
        0x510e527fade682d1L,
        -0x64fa9773d4c193e1L, // 0x9b05688c2b3e6c1f
        0x1f83d9abfb41bd6bL,
        0x5be0cd19137e2179L
    )

    private val BLAKE2B_SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
    )

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun unhex(hex: String): ByteArray {
        val clean = hex.trim().lowercase()
        if (clean.length % 2 != 0 || !Regex("[0-9a-f]*").matches(clean)) {
            throw IllegalArgumentException(movLocaleText("密钥参数格式无效", "Invalid key parameter format"))
        }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun randomKdfSaltHex(): String = ByteArray(16).also(random::nextBytes).let(::hex)

    fun validateKdfParams(params: MovKdfParams): MovKdfParams {
        val rangeMsg = movLocaleText("服务器返回的密钥派生参数超出安全范围", "Key derivation parameters from the server are out of the safe range")
        require(params.m in MIN_KDF_M..MAX_KDF_M) { rangeMsg }
        require(params.t in MIN_KDF_T..MAX_KDF_T) { rangeMsg }
        require(params.p in MIN_KDF_P..MAX_KDF_P) { rangeMsg }
        return params
    }

    fun validatePasswordForE2ee(username: String, password: String): String? {
        if (password.length < 8) return movLocaleText("密码长度至少需要 8 位（用于本地端到端加密）", "Password must be at least 8 characters (for local end-to-end encryption)")
        if (password.toByteArray(Charsets.UTF_8).size > 128) return movLocaleText("密码长度不能超过 128 字节", "Password cannot exceed 128 bytes")
        val lower = password.lowercase()
        if (lower == username.trim().lowercase()) return movLocaleText("密码不能与用户名相同", "Password cannot be the same as your username")
        if (lower in WEAK_PASSWORDS) return movLocaleText("密码过于常见，请换一个更复杂的密码", "Password is too common; please choose a stronger one")
        if (password.all { it == password[0] }) return movLocaleText("密码不能全部使用相同字符", "Password cannot consist of a single repeated character")
        return null
    }

    // ------------------------------------------------------------------------
    // BLAKE2b (RFC 7693, unkeyed, 1..64 bytes)
    // ------------------------------------------------------------------------

    private fun readLeLong(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xffL) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xffL) shl 24) or
            ((bytes[offset + 4].toLong() and 0xffL) shl 32) or
            ((bytes[offset + 5].toLong() and 0xffL) shl 40) or
            ((bytes[offset + 6].toLong() and 0xffL) shl 48) or
            ((bytes[offset + 7].toLong() and 0xffL) shl 56)

    private fun writeLeLong(value: Long, out: ByteArray, offset: Int) {
        for (i in 0 until 8) {
            out[offset + i] = (value ushr (i * 8)).toByte()
        }
    }

    private fun b2G(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
        v[a] = v[a] + v[b] + x
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
        v[c] = v[c] + v[d]
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
        v[a] = v[a] + v[b] + y
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
        v[c] = v[c] + v[d]
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
    }

    private fun blake2bCompress(h: LongArray, block: ByteArray, t0: Long, last: Boolean) {
        val m = LongArray(16)
        for (i in 0 until 16) m[i] = readLeLong(block, i * 8)
        val v = LongArray(16)
        System.arraycopy(h, 0, v, 0, 8)
        System.arraycopy(BLAKE2B_IV, 0, v, 8, 8)
        v[12] = v[12] xor t0
        if (last) v[14] = v[14].inv()
        for (s in BLAKE2B_SIGMA) {
            b2G(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
            b2G(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            b2G(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
            b2G(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            b2G(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
            b2G(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            b2G(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
            b2G(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
    }

    private fun blake2b(input: ByteArray, outLen: Int): ByteArray {
        val h = BLAKE2B_IV.copyOf()
        h[0] = h[0] xor (0x01010000L or outLen.toLong())
        val buf = ByteArray(128)
        var offset = 0
        var total = 0L
        while (input.size - offset > 128) {
            System.arraycopy(input, offset, buf, 0, 128)
            offset += 128
            total += 128L
            blake2bCompress(h, buf, total, last = false)
        }
        val rem = input.size - offset
        buf.fill(0)
        if (rem > 0) System.arraycopy(input, offset, buf, 0, rem)
        total += rem.toLong()
        blake2bCompress(h, buf, total, last = true)
        val out = ByteArray(outLen)
        for (i in 0 until outLen) {
            out[i] = (h[i / 8] ushr ((i % 8) * 8)).toByte()
        }
        return out
    }

    // ------------------------------------------------------------------------
    // Argon2id (RFC 9106 v=0x13, type=2)
    // ------------------------------------------------------------------------

    private fun blake2bLong(input: ByteArray, outLen: Int): ByteArray {
        val prefixed = ByteArray(4 + input.size)
        prefixed[0] = (outLen and 0xff).toByte()
        prefixed[1] = ((outLen ushr 8) and 0xff).toByte()
        prefixed[2] = ((outLen ushr 16) and 0xff).toByte()
        prefixed[3] = ((outLen ushr 24) and 0xff).toByte()
        System.arraycopy(input, 0, prefixed, 4, input.size)

        if (outLen <= 64) return blake2b(prefixed, outLen)

        val out = ByteArray(outLen)
        var v = blake2b(prefixed, 64)
        System.arraycopy(v, 0, out, 0, 32)
        val r = (outLen + 31) / 32 - 2
        for (i in 1 until r) {
            v = blake2b(v, 64)
            System.arraycopy(v, 0, out, i * 32, 32)
        }
        val last = blake2b(v, outLen - 32 * r)
        System.arraycopy(last, 0, out, 32 * r, last.size)
        return out
    }

    internal fun argon2H0(
        password: ByteArray,
        salt: ByteArray,
        secret: ByteArray,
        ad: ByteArray,
        memoryKiB: Int,
        passes: Int,
        lanes: Int,
        tagLen: Int
    ): ByteArray {
        val buf = ByteBuffer.allocate(40 + password.size + salt.size + secret.size + ad.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(lanes)
        buf.putInt(tagLen)
        buf.putInt(memoryKiB)
        buf.putInt(passes)
        buf.putInt(ARGON2_VERSION)
        buf.putInt(ARGON2_TYPE_ID)
        buf.putInt(password.size)
        buf.put(password)
        buf.putInt(salt.size)
        buf.put(salt)
        buf.putInt(secret.size)
        buf.put(secret)
        buf.putInt(ad.size)
        buf.put(ad)
        val arr = buf.array()
        val digest = blake2b(arr, 64)
        arr.fill(0)
        return digest
    }

    private fun fBlaMka(x: Long, y: Long): Long {
        val xl = x and 0xffffffffL
        val yl = y and 0xffffffffL
        return x + y + ((xl * yl) shl 1)
    }

    private fun gb(v: LongArray, a: Int, b: Int, c: Int, d: Int) {
        v[a] = fBlaMka(v[a], v[b])
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
        v[c] = fBlaMka(v[c], v[d])
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
        v[a] = fBlaMka(v[a], v[b])
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
        v[c] = fBlaMka(v[c], v[d])
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
    }

    private fun roundP(
        v: LongArray,
        i0: Int, i1: Int, i2: Int, i3: Int,
        i4: Int, i5: Int, i6: Int, i7: Int,
        i8: Int, i9: Int, i10: Int, i11: Int,
        i12: Int, i13: Int, i14: Int, i15: Int
    ) {
        gb(v, i0, i4, i8, i12)
        gb(v, i1, i5, i9, i13)
        gb(v, i2, i6, i10, i14)
        gb(v, i3, i7, i11, i15)
        gb(v, i0, i5, i10, i15)
        gb(v, i1, i6, i11, i12)
        gb(v, i2, i7, i8, i13)
        gb(v, i3, i4, i9, i14)
    }

    private fun fillBlock(
        prev: LongArray,
        ref: LongArray,
        next: LongArray,
        r: LongArray,
        z: LongArray,
        withXor: Boolean
    ) {
        for (i in 0 until BLOCK_WORDS) {
            val x = prev[i] xor ref[i]
            r[i] = x
            z[i] = x
        }
        for (i in 0 until 8) {
            val b = 16 * i
            roundP(
                z,
                b, b + 1, b + 2, b + 3, b + 4, b + 5, b + 6, b + 7,
                b + 8, b + 9, b + 10, b + 11, b + 12, b + 13, b + 14, b + 15
            )
        }
        for (i in 0 until 8) {
            val c = 2 * i
            roundP(
                z,
                c, c + 1, c + 16, c + 17, c + 32, c + 33, c + 48, c + 49,
                c + 64, c + 65, c + 80, c + 81, c + 96, c + 97, c + 112, c + 113
            )
        }
        if (withXor) {
            for (i in 0 until BLOCK_WORDS) next[i] = next[i] xor r[i] xor z[i]
        } else {
            for (i in 0 until BLOCK_WORDS) next[i] = r[i] xor z[i]
        }
    }

    private fun nextAddresses(
        zero: LongArray,
        input: LongArray,
        addr: LongArray,
        tmp: LongArray,
        r: LongArray,
        z: LongArray
    ) {
        input[6] = input[6] + 1L
        fillBlock(zero, input, tmp, r, z, withXor = false)
        fillBlock(zero, tmp, addr, r, z, withXor = false)
    }

    private fun indexAlpha(
        pass: Int,
        slice: Int,
        idx: Int,
        segmentLen: Int,
        laneLen: Int,
        pseudoRandLow: Long,
        sameLane: Boolean
    ): Int {
        val refAreaSize = if (pass == 0) {
            if (slice == 0) idx - 1
            else if (sameLane) slice * segmentLen + idx - 1
            else slice * segmentLen - if (idx == 0) 1 else 0
        } else {
            if (sameLane) laneLen - segmentLen + idx - 1
            else laneLen - segmentLen - if (idx == 0) 1 else 0
        }
        val rel = (pseudoRandLow * pseudoRandLow) ushr 32
        val z = refAreaSize.toLong() - 1L - ((refAreaSize.toLong() * rel) ushr 32)
        val startPos = if (pass != 0 && slice != SYNC_POINTS - 1) (slice + 1) * segmentLen else 0
        return (startPos + z.toInt()) % laneLen
    }

    internal fun argon2idRaw(
        password: ByteArray,
        salt: ByteArray,
        secret: ByteArray,
        ad: ByteArray,
        memoryKiB: Int,
        passes: Int,
        lanes: Int,
        tagLen: Int = 32
    ): ByteArray {
        val segmentLen = memoryKiB / (lanes * SYNC_POINTS)
        val laneLen = segmentLen * SYNC_POINTS
        val memBlocks = laneLen * lanes

        val h0 = argon2H0(password, salt, secret, ad, memoryKiB, passes, lanes, tagLen)
        val memory = Array(memBlocks) { LongArray(BLOCK_WORDS) }
        val initIn = ByteArray(72)
        System.arraycopy(h0, 0, initIn, 0, 64)

        for (lane in 0 until lanes) {
            initIn[68] = (lane and 0xff).toByte()
            initIn[69] = ((lane ushr 8) and 0xff).toByte()
            initIn[70] = ((lane ushr 16) and 0xff).toByte()
            initIn[71] = ((lane ushr 24) and 0xff).toByte()

            initIn[64] = 0; initIn[65] = 0; initIn[66] = 0; initIn[67] = 0
            val b0 = blake2bLong(initIn, 1024)
            for (i in 0 until BLOCK_WORDS) memory[lane * laneLen][i] = readLeLong(b0, i * 8)

            initIn[64] = 1
            val b1 = blake2bLong(initIn, 1024)
            for (i in 0 until BLOCK_WORDS) memory[lane * laneLen + 1][i] = readLeLong(b1, i * 8)
        }

        val zero = LongArray(BLOCK_WORDS)
        val input = LongArray(BLOCK_WORDS)
        val addr = LongArray(BLOCK_WORDS)
        val tmp = LongArray(BLOCK_WORDS)
        val r = LongArray(BLOCK_WORDS)
        val z = LongArray(BLOCK_WORDS)

        for (pass in 0 until passes) {
            for (slice in 0 until SYNC_POINTS) {
                val dataIndependent = pass == 0 && slice < 2
                for (lane in 0 until lanes) {
                    if (dataIndependent) {
                        input.fill(0)
                        input[0] = pass.toLong()
                        input[1] = lane.toLong()
                        input[2] = slice.toLong()
                        input[3] = memBlocks.toLong()
                        input[4] = passes.toLong()
                        input[5] = ARGON2_TYPE_ID.toLong()
                    }
                    val startIdx = if (pass == 0 && slice == 0) 2 else 0
                    var currOffset = lane * laneLen + slice * segmentLen + startIdx
                    var prevOffset = if (currOffset % laneLen == 0) currOffset + laneLen - 1 else currOffset - 1
                    for (idx in startIdx until segmentLen) {
                        if (currOffset % laneLen == 1) prevOffset = currOffset - 1
                        val pseudoRand = if (dataIndependent) {
                            if (idx % BLOCK_WORDS == 0) nextAddresses(zero, input, addr, tmp, r, z)
                            addr[idx % BLOCK_WORDS]
                        } else {
                            memory[prevOffset][0]
                        }
                        val refLane = if (pass == 0 && slice == 0) lane else (((pseudoRand ushr 32) and 0xffffffffL) % lanes.toLong()).toInt()
                        val refIdx = indexAlpha(
                            pass, slice, idx, segmentLen, laneLen, pseudoRand and 0xffffffffL, refLane == lane
                        )
                        fillBlock(memory[prevOffset], memory[refLane * laneLen + refIdx], memory[currOffset], r, z, pass > 0)
                        prevOffset = currOffset
                        currOffset += 1
                    }
                }
            }
        }

        val finalBlk = memory[laneLen - 1].copyOf()
        for (lane in 1 until lanes) {
            val last = memory[lane * laneLen + laneLen - 1]
            for (i in 0 until BLOCK_WORDS) finalBlk[i] = finalBlk[i] xor last[i]
        }
        val finalBytes = ByteArray(1024)
        for (i in 0 until BLOCK_WORDS) writeLeLong(finalBlk[i], finalBytes, i * 8)
        val tag = blake2bLong(finalBytes, tagLen)

        for (blk in memory) blk.fill(0)
        finalBlk.fill(0)
        finalBytes.fill(0)
        h0.fill(0)
        return tag
    }

    // ------------------------------------------------------------------------
    // HKDF-SHA256 (RFC 5869) + MOVK DEK wrap/unwrap
    // ------------------------------------------------------------------------

    private fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        for (part in parts) mac.update(part)
        return mac.doFinal()
    }

    internal fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray = hmacSha256(salt, ikm)

    internal fun hkdfExpand(prk: ByteArray, info: ByteArray, outLen: Int): ByteArray {
        val out = ByteArray(outLen)
        var prev = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outLen) {
            prev = hmacSha256(prk, prev, info, byteArrayOf(counter.toByte()))
            val take = minOf(prev.size, outLen - offset)
            System.arraycopy(prev, 0, out, offset, take)
            offset += take
            counter += 1
        }
        return out
    }

    fun deriveKeys(
        normalizedAccount: String,
        password: String,
        kdfSaltHex: String,
        params: MovKdfParams = MovKdfParams()
    ): MovDerivedKeys {
        val checked = validateKdfParams(params)
        val salt = unhex(kdfSaltHex)
        require(salt.size == 16) { movLocaleText("密钥盐值长度无效", "Invalid key salt length") }
        val pwBytes = password.toByteArray(Charsets.UTF_8)
        val masterKey = argon2idRaw(
            pwBytes, salt, ByteArray(0), ByteArray(0), checked.m, checked.t, checked.p, 32
        )
        pwBytes.fill(0)
        val hkdfSalt = "mov:e2ee:v2:${normalizedAccount.trim().lowercase()}".toByteArray(Charsets.UTF_8)
        val prk = hkdfExtract(hkdfSalt, masterKey)
        masterKey.fill(0)
        val encKey = hkdfExpand(prk, "mov:enc-key:v2".toByteArray(Charsets.UTF_8), 32)
        val authKey = hkdfExpand(prk, "mov:auth-key:v2".toByteArray(Charsets.UTF_8), 32)
        prk.fill(0)
        val authKeyHex = hex(authKey)
        authKey.fill(0)
        return MovDerivedKeys(authKeyHex = authKeyHex, encKey = encKey)
    }

    private fun wrapAad(normalizedAccount: String): ByteArray =
        "mov:dek-wrap:pw:v2:${normalizedAccount.trim().lowercase()}".toByteArray(Charsets.UTF_8)

    fun wrapDek(normalizedAccount: String, encKey: ByteArray, dekHex: String): String {
        val dek = unhex(dekHex)
        require(dek.size == 32) { movLocaleText("数据密钥长度无效", "Invalid data key length") }
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(wrapAad(normalizedAccount))
        }
        val ct = cipher.doFinal(dek)
        dek.fill(0)
        val out = WRAPPED_MAGIC + nonce + ct
        return Base64.getEncoder().encodeToString(out)
    }

    fun unwrapDek(
        normalizedAccount: String,
        encKey: ByteArray,
        wrappedDekB64: String,
        expectedKeyId: String
    ): String {
        val raw = try {
            Base64.getDecoder().decode(wrappedDekB64.trim())
        } catch (_: IllegalArgumentException) {
            throw MovKeyException()
        }
        if (raw.size != WRAPPED_DEK_BYTES || !WRAPPED_MAGIC.indices.all { raw[it] == WRAPPED_MAGIC[it] }) {
            throw MovKeyException()
        }
        val nonce = raw.copyOfRange(4, 16)
        val plain = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(wrapAad(normalizedAccount))
            }.doFinal(raw, 16, raw.size - 16)
        } catch (_: GeneralSecurityException) {
            throw java.io.IOException(movLocaleText("账号密码不正确或数据密钥已损坏", "Incorrect password or corrupted data key"))
        }
        if (plain.size != 32) throw MovKeyException()
        val actualId = hex(MessageDigest.getInstance("SHA-256").digest(plain))
        if (!actualId.equals(expectedKeyId.trim(), ignoreCase = true)) {
            plain.fill(0)
            throw java.io.IOException(movLocaleText("云端数据密钥指纹不匹配，已停止登录", "Cloud data key fingerprint mismatch; sign-in stopped"))
        }
        val dekHex = hex(plain)
        plain.fill(0)
        return dekHex
    }
}
