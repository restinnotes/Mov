package moe.ouom.neriplayer.data.sync.webdav

import java.io.IOException
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val MOV_CLOUD_SERVER_URL = "https://mov-cloud-sync.restinnotes.workers.dev"

internal fun canonicalSyncOrigin(value: String): String {
    val url = value.trim().trimEnd('/')
    return when {
        url.equals("https://sync.restinnotes.me", ignoreCase = true) ||
            url.equals(MOV_CLOUD_SERVER_URL, ignoreCase = true) -> MOV_CLOUD_SERVER_URL
        else -> url
    }
}

internal fun movLocaleText(zh: String, en: String): String =
    if (java.util.Locale.getDefault().language.equals("zh", ignoreCase = true)) zh else en

internal class MovKeyException : IOException(
    movLocaleText(
        "请在「加密与恢复」中输入这个账号的恢复码。无法解密时不会覆盖云端数据。",
        "Enter this account's recovery code in Encryption & Recovery. Cloud data will not be overwritten while locked."
    )
)

/** MOV1 | SHA-256(key) | nonce | AES-GCM ciphertext and tag. */
internal object MovEnvelope {
    private val magic = "MOV1".toByteArray()
    private val random = SecureRandom()
    private const val NONCE_OFFSET = 36
    private const val DATA_OFFSET = NONCE_OFFSET + 12
    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    fun generate() = hex(randomBytes(32))
    fun normalize(input: String) = input.filterNot { it.isWhitespace() || it == '-' }.lowercase()
    private fun decode(code: String): ByteArray {
        if (!Regex("[0-9a-f]{64}").matches(code)) throw MovKeyException()
        return ByteArray(32) { code.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    fun keyId(code: String) = hex(digest(decode(code)))
    fun sealed(bytes: ByteArray) = bytes.size >= magic.size && magic.indices.all { bytes[it] == magic[it] }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, user: String, purpose: String): Cipher {
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD("mov:$purpose:1:${user.lowercase()}".toByteArray())
        }
    }

    fun seal(bytes: ByteArray, user: String, code: String, playback: Boolean = false): ByteArray =
        sealWithPurpose(bytes, user, code, if (playback) "playback" else "sync")

    fun sealWithPurpose(bytes: ByteArray, user: String, code: String, purpose: String): ByteArray {
        val key = decode(code)
        val nonce = randomBytes(12)
        val cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, user, purpose)
        return magic + digest(key) + nonce + cipher.doFinal(bytes)
    }

    fun open(bytes: ByteArray, user: String, code: String?, playback: Boolean = false): ByteArray =
        openWithPurpose(bytes, user, code, if (playback) "playback" else "sync")

    fun openWithPurpose(bytes: ByteArray, user: String, code: String?, purpose: String): ByteArray {
        if (code == null || !sealed(bytes) || bytes.size < DATA_OFFSET + 16) throw MovKeyException()
        val key = decode(code)
        if (!MessageDigest.isEqual(digest(key), bytes.copyOfRange(magic.size, NONCE_OFFSET))) throw MovKeyException()
        val nonce = bytes.copyOfRange(NONCE_OFFSET, DATA_OFFSET)
        return try {
            cipher(Cipher.DECRYPT_MODE, key, nonce, user, purpose).doFinal(bytes, DATA_OFFSET, bytes.size - DATA_OFFSET)
        } catch (_: GeneralSecurityException) {
            throw MovKeyException()
        }
    }

    private fun p256Params(): ECParameterSpec {
        val params = AlgorithmParameters.getInstance("EC")
        params.init(ECGenParameterSpec("secp256r1"))
        return params.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun toFixed32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32 - raw.size) + raw
        }
    }

    fun generateEcdhKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        return kpg.generateKeyPair()
    }

    fun exportUncompressedPublicKey(publicKey: PublicKey): String {
        val ec = publicKey as ECPublicKey
        val point = ec.w
        val raw = byteArrayOf(0x04) + toFixed32(point.affineX) + toFixed32(point.affineY)
        return Base64.getEncoder().encodeToString(raw)
    }

    private fun importUncompressedPublicKey(base64: String): PublicKey {
        val raw = Base64.getDecoder().decode(base64.trim())
        if (raw.size != 65 || raw[0] != 0x04.toByte()) {
            throw MovKeyException()
        }
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        val spec = ECPublicKeySpec(ECPoint(x, y), p256Params())
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    private fun deriveDeviceWrapKey(privateKey: PrivateKey, peerPublicKey: PublicKey, info: ByteArray): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        val sharedSecret = agreement.generateSecret()
        return digest(sharedSecret + info)
    }

    /** End-to-end wraps the 32-byte credential key for a pending device using ephemeral ECDH P-256 + AES-256-GCM. */
    fun wrapKeyForDevice(account: String, recoveryCodeHex: String, targetPublicKeyBase64: String): Pair<String, String> {
        val rawKey = decode(normalize(recoveryCodeHex))
        val targetPub = importUncompressedPublicKey(targetPublicKeyBase64)
        val ephemeral = generateEcdhKeyPair()
        val info = "mov:device-approve:1:${account.lowercase()}".toByteArray()
        val wrapKey = deriveDeviceWrapKey(ephemeral.private, targetPub, info)
        val iv = randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrapKey, "AES"), GCMParameterSpec(128, iv))
            updateAAD(info)
        }
        val wrapped = iv + cipher.doFinal(rawKey)
        return exportUncompressedPublicKey(ephemeral.public) to Base64.getEncoder().encodeToString(wrapped)
    }

    /** Unwraps the 32-byte credential key sent by an existing trusted device. */
    fun unwrapKeyFromApprover(
        account: String,
        privateKey: PrivateKey,
        approverPublicKeyBase64: String,
        wrappedKeyBase64: String
    ): String {
        val approverPub = importUncompressedPublicKey(approverPublicKeyBase64)
        val wrapped = Base64.getDecoder().decode(wrappedKeyBase64.trim())
        if (wrapped.size < 28) throw MovKeyException()
        val info = "mov:device-approve:1:${account.lowercase()}".toByteArray()
        val wrapKey = deriveDeviceWrapKey(privateKey, approverPub, info)
        val iv = wrapped.copyOfRange(0, 12)
        val plain = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(wrapKey, "AES"), GCMParameterSpec(128, iv))
                updateAAD(info)
            }.doFinal(wrapped, 12, wrapped.size - 12)
        } catch (_: GeneralSecurityException) {
            throw MovKeyException()
        }
        if (plain.size != 32) throw MovKeyException()
        return hex(plain)
    }
}
