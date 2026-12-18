package moe.ouom.neriplayer.core.classical.manuscript

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

internal val manuscriptEditionRevision = MutableStateFlow(0L)

/**
 * No backup/sync, no plaintext preferences or logs. The secret and recipient are sealed together.
 */
internal class ManuscriptStorage(context: Context) : DraftCache {
    private val root = File(context.applicationContext.noBackupFilesDir, "mov_manuscript_v1")
    private val secret = File(root, "provider")
    private val alias = "moe.ouom.mov.manuscript.byok.v1"

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey? {
        (store().getKey(alias, null) as? SecretKey)?.let {
            return it
        }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            alias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }
            .generateKey()
    }

    private fun atomic(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val holder = AtomicFile(file)
        val out = holder.startWrite()
        try {
            out.write(bytes)
            holder.finishWrite(out)
        } catch (t: Throwable) {
            holder.failWrite(out)
            throw t
        }
    }

    private fun bytes(file: File, limit: Int): ByteArray? =
        if (!file.exists() || file.length() > limit) null
        else AtomicFile(file).openRead().use { it.readBytes() }

    fun settings(): ProviderConfig? {
        val b = bytes(secret, 8192) ?: return null
        require(b.size > 28)
        val sk = requireNotNull(key(false))
        val c =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, b.copyOfRange(0, 12)))
            }
        val j = JSONObject(c.doFinal(b, 12, b.size - 12).toString(Charsets.UTF_8))
        return ProviderConfig(j.getString("base"), j.getString("model"), j.getString("key"))
    }

    fun save(config: ProviderConfig) {
        requireNotNull(config.endpoint())
        val c =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, requireNotNull(key(true)))
            }
        require(c.iv.size == 12)
        val plain =
            JSONObject()
                .put("base", config.base)
                .put("model", config.model)
                .put("key", config.key)
                .toString()
                .toByteArray()
        try {
            atomic(secret, c.iv + c.doFinal(plain))
        } finally {
            plain.fill(0)
        }
    }

    fun clearKey() {
        AtomicFile(secret).delete()
        store().deleteEntry(alias)
    }

    private fun dataFile(category: String, name: String) = File(File(root, category), digest(name))

    private fun read(category: String, name: String) =
        bytes(dataFile(category, name), 1_048_576)?.toString(Charsets.UTF_8)

    private fun write(category: String, name: String, value: String) {
        val file = dataFile(category, name)
        val data = value.toByteArray()
        require(data.size <= 1_048_576)
        atomic(file, data)
        file.parentFile
            ?.listFiles()
            ?.filter { it.name.matches(Regex("[a-f0-9]{64}")) }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(64)
            ?.forEach { AtomicFile(it).delete() }
    }

    override fun get(id: String): String? = read("draft", id)

    override fun put(id: String, content: String) = write("draft", id, content)

    fun language(): TitleLanguage =
        runCatching {
                TitleLanguage.valueOf(
                    bytes(File(root, "language"), 32)?.toString(Charsets.UTF_8).orEmpty()
                )
            }
            .getOrDefault(TitleLanguage.EN)

    fun setLanguage(lang: TitleLanguage) {
        atomic(File(root, "language"), lang.name.toByteArray())
        manuscriptEditionRevision.update { it + 1 }
    }

    fun applied(bv: String, signature: String? = null): Edition? =
        runCatching {
                Edition.decode(JSONObject(read("edition", bv) ?: return null)).takeIf {
                    it.bv == bv && (signature == null || it.signature == signature)
                }
            }
            .getOrNull()

    fun apply(e: ManuscriptEvidence, r: ManuscriptResult): Edition =
        synchronized(lock) {
            val edition = mergeEdition(applied(e.source.bv, e.source.signature), e, r)
            write("edition", edition.bv, edition.json().toString())
            manuscriptEditionRevision.update { it + 1 }
            edition
        }

    fun removeEdition(bv: String) {
        synchronized(lock) {
            AtomicFile(dataFile("edition", bv)).delete()
            manuscriptEditionRevision.update { it + 1 }
        }
    }

    private companion object {
        val lock = Any()
    }
}

internal data class SavedRow(
    val id: String,
    val page: Int?,
    val cid: Long?,
    val kind: ItemKind,
    val quote: String,
    val en: String,
    val zh: String,
    val second: Int?,
) {
    fun title(l: TitleLanguage) =
        when (l) {
            TitleLanguage.EN -> en
            TitleLanguage.ZH -> zh
            TitleLanguage.ORIGINAL -> quote
        }
}

internal data class Edition(
    val bv: String,
    val signature: String,
    val rows: List<SavedRow>,
    val credits: List<Credited>,
    val singleCid: Long?,
) {
    fun header(id: String, lang: TitleLanguage): String? =
        if (lang == TitleLanguage.ORIGINAL) null else rows.singleOrNull { it.id == id }?.title(lang)

    fun titleForCid(cid: Long, lang: TitleLanguage): String? {
        if (lang == TitleLanguage.ORIGINAL) return null
        return rows
            .singleOrNull { it.cid == cid && it.page != null && it.id == "p" + it.page }
            ?.title(lang) ?: header("t", lang).takeIf { cid == singleCid }
    }

    fun chapters(cid: Long, lang: TitleLanguage) =
        rows
            .filter { it.cid == cid && it.second != null }
            .groupBy { it.second!! }
            .toSortedMap()
            .mapNotNull { (s, titles) ->
                titles.map { it.title(lang) }.distinct().singleOrNull()?.let { s to it }
            }

    fun json() =
        JSONObject()
            .put("bv", bv)
            .put("signature", signature)
            .put("singleCid", singleCid ?: -1L)
            .put(
                "rows",
                JSONArray().also { a ->
                    rows.forEach {
                        a.put(
                            JSONArray()
                                .put(it.id)
                                .put(it.page ?: -1)
                                .put(it.cid ?: -1L)
                                .put(it.kind.name)
                                .put(it.quote)
                                .put(it.en)
                                .put(it.zh)
                                .put(it.second ?: -1)
                        )
                    }
                },
            )
            .put(
                "credits",
                JSONArray().also { a ->
                    credits.forEach {
                        a.put(
                            JSONArray()
                                .put(it.sourceId)
                                .put(it.page ?: -1)
                                .put(it.role)
                                .put(it.name)
                                .put(it.evidence)
                        )
                    }
                },
            )

    companion object {
        fun decode(j: JSONObject): Edition {
            val rows = j.getJSONArray("rows")
            val credits = j.getJSONArray("credits")
            return Edition(
                j.getString("bv"),
                j.getString("signature"),
                List(rows.length()) { i ->
                    val a = rows.getJSONArray(i)
                    SavedRow(
                        a.getString(0),
                        a.getInt(1).takeIf { it > 0 },
                        a.getLong(2).takeIf { it > 0 },
                        ItemKind.valueOf(a.getString(3)),
                        a.getString(4),
                        a.getString(5),
                        a.getString(6),
                        a.getInt(7).takeIf { it >= 0 },
                    )
                },
                List(credits.length()) { i ->
                    val a = credits.getJSONArray(i)
                    Credited(
                        a.getString(0),
                        a.getInt(1).takeIf { it > 0 },
                        a.getString(2),
                        a.getString(3),
                        a.getString(4),
                    )
                },
                j.optLong("singleCid", -1).takeIf { it > 0 },
            )
        }
    }
}

internal fun mergeEdition(old: Edition?, e: ManuscriptEvidence, r: ManuscriptResult): Edition {
    val pages = e.selected.map { it.page }.toSet()
    val previous = old?.takeIf { it.bv == e.source.bv && it.signature == e.source.signature }
    val coords =
        e.selected.associate {
            it.cid to
                derivedChapters(r, e, it.cid, TitleLanguage.ORIGINAL).map { p -> p.first }.toSet()
        }
    val newRows =
        r.rows.map {
            SavedRow(
                it.id,
                it.page,
                it.cid,
                it.kind,
                it.quote,
                it.en,
                it.zh,
                it.second?.takeIf { s -> s in coords[it.cid].orEmpty() },
            )
        }
    return Edition(
        e.source.bv,
        e.source.signature,
        previous?.rows.orEmpty().filter { it.page != null && it.page !in pages } + newRows,
        previous?.credits.orEmpty().filter { it.page != null && it.page !in pages } + r.credits,
        e.source.parts.singleOrNull()?.cid,
    )
}
