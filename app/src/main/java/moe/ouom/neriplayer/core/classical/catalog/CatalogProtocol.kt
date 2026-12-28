package moe.ouom.neriplayer.core.classical.catalog

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject

internal object CatalogKeys {
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val marks = Regex("\\p{M}+")

    fun normalize(raw: String): String {
        val s =
            marks
                .replace(Normalizer.normalize(raw, Normalizer.Form.NFKD), "")
                .lowercase(Locale.ROOT)
        return punctuation.replace(
            buildString(s.length) {
                var i = 0
                while (i < s.length) {
                    val cp = s.codePointAt(i)
                    appendCodePoint(CatalogFold.convert(cp))
                    i += Character.charCount(cp)
                }
            },
            "",
        )
    }

    private val sha1 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-1") }

    fun digest(key: String): ByteArray =
        checkNotNull(sha1.get()).digest(key.toByteArray(Charsets.UTF_8))

    fun hex(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            val alphabet = "0123456789abcdef"
            for (byte in bytes) {
                val n = byte.toInt() and 255
                append(alphabet[n ushr 4])
                append(alphabet[n and 15])
            }
        }

    fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun bucket(id: String, work: Boolean = false): String {
        val n = digest(id)[0].toInt() and if (work) 63 else 255
        return hex(byteArrayOf(n.toByte()))
    }
}

internal class BloomFilter
private constructor(private val bits: Int, private val k: Int, private val bytes: ByteArray) {
    fun contains(key: String): Boolean {
        val a = ByteBuffer.wrap(CatalogKeys.digest(key))
        val h1 = a.int.toLong() and 0xffffffffL
        val h2 = (a.int.toLong() and 0xffffffffL) or 1
        repeat(k) { i ->
            val p = ((h1 + i.toLong() * h2) % bits).toInt()
            if (bytes[12 + (p ushr 3)].toInt() and (1 shl (p and 7)) == 0) return false
        }
        return true
    }

    companion object {
        fun read(bytes: ByteArray): BloomFilter {
            val b = ByteBuffer.wrap(bytes)
            require(b.remaining() >= 12 && b.int == 0x4d564231)
            val size = b.int
            val k = b.int
            require(size > 0 && k in 1..32 && (size.toLong() + 7) / 8 == b.remaining().toLong())
            return BloomFilter(size, k, bytes)
        }
    }
}

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(minOf(limit, 8192))
    val block = ByteArray(8192)
    while (true) {
        val n = read(block)
        if (n == -1) break
        require(out.size().toLong() + n <= limit) { "Catalogue file exceeds size limit" }
        out.write(block, 0, n)
    }
    return out.toByteArray()
}

internal fun inflate(bytes: ByteArray, limit: Int = 8 * 1024 * 1024): ByteArray =
    GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readLimited(limit) }

internal fun maybeInflate(bytes: ByteArray, limit: Int = 8 * 1024 * 1024): ByteArray =
    if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
        inflate(bytes, limit)
    else bytes

internal fun JSONObject.str(key: String) =
    optString(key).takeUnless { it.isBlank() || it == "null" }

internal fun JSONObject.year(key: String): Int? = optInt(key, -1).takeIf { it in 1..2999 }

internal fun JSONArray?.texts(): List<String> =
    if (this == null) emptyList()
    else (0 until length()).mapNotNull { (opt(it) as? String)?.takeIf(String::isNotBlank) }

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun refs(obj: JSONObject?, key: String) =
    obj?.optJSONArray(key).objects().mapNotNull {
        val id = it.str("id") ?: return@mapNotNull null
        val kind = it.str("kind") ?: return@mapNotNull null
        AliasRef(id, kind)
    }

internal fun composerOf(obj: JSONObject): Composer? {
    return Composer(obj.str("id") ?: return null, obj.str("name") ?: return null, obj.str("period"))
}

internal fun performerOf(obj: JSONObject): Performer? {
    return Performer(
        obj.str("id") ?: return null,
        obj.str("name") ?: return null,
        obj.optJSONArray("roles").texts().map { it.lowercase(Locale.ROOT) }.toSet(),
        obj.year("birth"),
        obj.year("death"),
        obj.optBoolean("credit_only", false),
    )
}

internal fun workOf(obj: JSONObject): Work? {
    return Work(
        obj.str("id") ?: return null,
        obj.str("name") ?: return null,
        obj.str("composer_id") ?: return null,
        obj.str("genre"),
        obj.str("period"),
        obj.str("solo_role"),
        obj.str("catalog"),
    )
}

internal fun recordingOf(obj: JSONObject): HistoricalRecording? {
    return HistoricalRecording(
        obj.str("id") ?: return null,
        obj.str("work_id") ?: return null,
        obj.optJSONArray("performer_ids").texts().toSet(),
        obj.year("year"),
        obj.str("orchestra_id"),
        obj.optJSONArray("source_ids").texts().toSet(),
        obj.optJSONArray("reference_codes").texts().toSet(),
        obj.str("date_begin"),
        obj.str("date_end"),
    )
}
