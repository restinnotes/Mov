package moe.ouom.neriplayer.core.classical.catalog

import java.io.IOException
import java.net.URI
import java.util.LinkedHashMap
import org.json.JSONObject

internal class Lru<K, V>(
    private val maxEntries: Int,
    private val maxWeight: Int = Int.MAX_VALUE,
    private val weight: (V) -> Int = { 1 },
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var total = 0L

    @Synchronized operator fun get(k: K): V? = map[k]

    @Synchronized
    operator fun set(k: K, v: V) {
        map.remove(k)?.let { total -= weight(it) }
        val valueWeight = weight(v)
        if (valueWeight > maxWeight) return
        map[k] = v
        total += valueWeight
        val iter = map.entries.iterator()
        while ((total > maxWeight || map.size > maxEntries) && iter.hasNext()) {
            total -= weight(iter.next().value)
            iter.remove()
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
        total = 0
    }
}

internal interface BytesKv {
    fun read(namespace: String, key: String): ByteArray?

    fun write(namespace: String, key: String, value: ByteArray)
}

internal fun interface FileTransport {
    fun get(absolute: String, limit: Int): ByteArray
}

internal class CatalogManifest(
    val revision: String,
    val sizes: Map<String, Pair<Long, String>>,
    val plainDigests: Map<String, String>,
) {
    companion object {
        private val hash = Regex("[0-9a-f]{64}")

        fun parse(b: ByteArray): CatalogManifest {
            val doc = JSONObject(String(b, Charsets.UTF_8))
            require(doc.getInt("schema") == 1 && doc.getString("normalization") == "mov1")
            val revision = doc.getString("revision")
            require(hash.matches(revision))
            val files = doc.getJSONObject("files")
            require(files.length() in 2..3000)
            val meta =
                files.keys().asSequence().associateWith {
                    val item = files.getJSONObject(it)
                    val size = item.getLong("bytes")
                    val sha = item.getString("sha256")
                    require(size > 0L && hash.matches(sha))
                    size to sha
                }
            require("core/composers.json.gz" in meta && "core/bloom.bin.gz" in meta)
            // Cover all metadata in the revision. PR1 v1 publishes bytes, sha256 and optional
            // plain_sha256; older snapshots omit the last field.
            val pathChars = Regex("[a-zA-Z0-9_.\\-/]+")
            val plain = mutableMapOf<String, String>()
            val canonical =
                meta.keys.sorted().joinToString(",", "{", "}") { path ->
                    require(pathChars.matches(path))
                    val obj = files.getJSONObject(path)
                    obj.str("plain_sha256")?.let { digest ->
                        require(hash.matches(digest))
                        plain[path] = digest
                    }
                    val fields =
                        obj.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { k ->
                            require(k.matches(Regex("[a-z][a-z0-9_]*")))
                            val v = obj.get(k)
                            val value =
                                when (v) {
                                    is String -> JSONObject.quote(v)
                                    is Number,
                                    is Boolean -> v.toString()
                                    else ->
                                        throw IllegalArgumentException(
                                            "Unsupported v1 file descriptor"
                                        )
                                }
                            "\"" + k + "\":" + value
                        }
                    "\"" + path + "\":" + fields
                }
            require(CatalogKeys.sha256(canonical.toByteArray()) == revision)
            return CatalogManifest(revision, meta, plain)
        }
    }
}

internal fun canonicalBase(raw: String): String {
    if (raw.isBlank()) return ""
    val base = URI(raw.trim().trimEnd('/'))
    require(
        base.scheme == "https" &&
            !base.host.isNullOrBlank() &&
            base.rawUserInfo == null &&
            base.rawQuery == null &&
            base.rawFragment == null &&
            !base.path.split('/').any { it == ".." || it == "." }
    )
    return base.toASCIIString()
}

/**
 * One namespace per origin/revision. Same path under a new catalogue cannot use the old blob. Calls
 * run on Dispatchers.IO; synchronized per client coalesces duplicate first fetches. No clock/timer.
 */
internal class CatalogStore(
    base: String,
    private val disk: BytesKv,
    private val transport: FileTransport,
) {
    val base = canonicalBase(base)
    private val origin = CatalogKeys.sha256(this.base.toByteArray())
    @Volatile private var active: CatalogManifest? = null

    private data class Parsed(val json: JSONObject, val bytes: Int)

    private val parsed = Lru<String, Parsed>(24, 2 * 1024 * 1024) { it.bytes }
    private var bloom: BloomFilter? = null
    @Volatile
    var generation: Long = disk.read(origin, "epoch")?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0
        private set

    fun stamp(): String =
        (active?.revision ?: manifest(false)?.revision ?: "no-manifest") + ":" + generation

    private fun advance() {
        generation++
        disk.write(origin, "epoch", generation.toString().toByteArray())
    }

    @Synchronized
    fun manifest(online: Boolean, refresh: Boolean = false): CatalogManifest? {
        if (base.isEmpty()) return null
        if (!refresh) {
            active?.let {
                return it
            }
            disk
                .read(origin, "manifest")
                ?.let { b -> recover { CatalogManifest.parse(b) } }
                ?.let {
                    active = it
                    return it
                }
        }
        if (!online) return active
        return recover {
            val b = transport.get("$base/v1/manifest.json", 1024 * 1024)
            val next = CatalogManifest.parse(b)
            if (next.revision != active?.revision) {
                parsed.clear()
                bloom = null
                advance()
            }
            disk.write(origin, "manifest", b)
            active = next
            next
        }
    }

    /** null means unavailable, not an empty shard. Never persist failures. */
    @Synchronized
    fun readFile(manifest: CatalogManifest, path: String, online: Boolean): ByteArray? {
        val meta = manifest.sizes[path] ?: return null
        if (meta.first > MAX_FILE) return null
        val ns = origin + ":" + manifest.revision
        val cached = disk.read(ns, path)
        if (
            cached != null &&
                cached.size.toLong() == meta.first &&
                CatalogKeys.sha256(cached) == meta.second
        )
            return cached
        if (!online) return null
        return recover {
            val b = transport.get("$base/v1/$path", meta.first.toInt())
            require(b.size.toLong() == meta.first && CatalogKeys.sha256(b) == meta.second)
            // Check gzip as well: reject truncation and expansion bombs before durable storage.
            val raw = inflate(b)
            manifest.plainDigests[path]?.let { require(CatalogKeys.sha256(raw) == it) }
            disk.write(ns, path, b)
            advance()
            b
        }
    }

    @Synchronized
    fun filter(m: CatalogManifest, online: Boolean): BloomFilter? {
        if (m.revision != active?.revision) return null
        return bloom
            ?: readFile(m, "core/bloom.bin.gz", online)
                ?.let { recover { BloomFilter.read(inflate(it)) } }
                ?.also { bloom = it }
    }

    @Synchronized
    fun json(m: CatalogManifest, path: String, online: Boolean): JSONObject? {
        val key = m.revision + ":" + path
        parsed[key]?.let {
            return it.json
        }
        return readFile(m, path, online)?.let { bytes ->
            recover {
                val raw = inflate(bytes)
                val doc = JSONObject(String(raw, Charsets.UTF_8))
                parsed[key] = Parsed(doc, raw.size)
                doc
            }
        }
    }

    companion object {
        const val MAX_FILE = 4L * 1024 * 1024

        private inline fun <T> recover(block: () -> T): T? =
            try {
                block()
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: org.json.JSONException) {
                null
            }
    }
}

/**
 * APK's small lexical bootstrap is a coherent, usable dictionary even before a host has been
 * selected.
 */
internal class Bootstrap(blob: ByteArray, filterBlob: ByteArray) : Dictionary {
    private val doc = JSONObject(String(maybeInflate(blob), Charsets.UTF_8))
    private val filter = BloomFilter.read(maybeInflate(filterBlob))
    private val aliases = doc.getJSONObject("alias")
    private val composers = doc.getJSONObject("composer")
    private val performers = doc.getJSONObject("performer")
    private val works = doc.getJSONObject("work")

    // Materialized only when an uncredited heading explicitly lists several complete opus sets.
    private val sets by lazy {
        works.keys().asSequence().mapNotNull { key ->
            val row = works.getJSONObject(key)
            val count = row.optInt("member_count")
            if (count <= 0) return@mapNotNull null
            val cat = row.str("catalog") ?: return@mapNotNull null
            val work = workOf(row) ?: return@mapNotNull null
            if (work.genre == null) return@mapNotNull null
            (work.genre to CatalogKeys.normalize(cat)) to PublishedSet(work, count)
        }.groupBy({ it.first }, { it.second })
    }
    override fun publishedSets(genre: String, catalogue: String): List<PublishedSet> =
        sets[genre to catalogue].orEmpty()

    override fun possible(key: String) = filter.contains(key)

    override fun alias(key: String) = refs(aliases, key)

    override fun composer(id: String) = composers.optJSONObject(id)?.let(::composerOf)

    override fun performer(id: String) = performers.optJSONObject(id)?.let(::performerOf)

    override fun work(id: String) = works.optJSONObject(id)?.let(::workOf)

    override fun recordings(workId: String) =
        doc.optJSONObject("recording")?.optJSONArray(workId).objects().mapNotNull(::recordingOf)
}

internal class SessionDictionary(
    private val seed: Dictionary,
    private val store: CatalogStore?,
    private val online: Boolean,
) : Dictionary {
    private val manifest by lazy(LazyThreadSafetyMode.NONE) { store?.manifest(online) }
    private val filter by
        lazy(LazyThreadSafetyMode.NONE) { manifest?.let { store?.filter(it, online) } }
    private val aliasMemo = HashMap<String, List<AliasRef>>()
    // Guard worst-case input: untrusted descriptions must not fan out across hundreds of shards.
    private val allowedPaths = mutableSetOf<String>()
    val issues = linkedSetOf<String>()
    private val deadline = System.nanoTime() + 8_000_000_000L

    private fun json(path: String): JSONObject? {
        val m = manifest ?: return null
        if (path !in m.sizes) return null
        if ((m.sizes[path]?.first ?: 0) > CatalogStore.MAX_FILE) {
            issues += "shard-size-limit"
            return null
        }
        val budget =
            path !in allowedPaths && (allowedPaths.size >= 18 || System.nanoTime() > deadline)
        if (!budget) allowedPaths += path
        return store?.json(m, path, online && !budget).also { result ->
            if (result == null)
                issues +=
                    when {
                        !online -> "offline-shard"
                        budget -> "lookup-budget"
                        else -> "unavailable-shard"
                    }
        }
    }

    override fun publishedSets(genre: String, catalogue: String): List<PublishedSet> =
        seed.publishedSets(genre, catalogue)

    override fun possible(key: String): Boolean {
        val f = filter
        if (store != null && f == null)
            issues += if (online) "manifest-or-filter-unavailable" else "offline-bootstrap"
        return seed.possible(key) || f?.contains(key) == true
    }

    override fun alias(key: String): List<AliasRef> =
        aliasMemo.getOrPut(key) {
            val local = if (seed.possible(key)) seed.alias(key) else emptyList()
            // Overlay may add a homonym to an existing bootstrap alias: union, never silently
            // discard it.
            if (filter?.contains(key) != true) local
            else
                (local + refs(json("shards/alias/" + CatalogKeys.bucket(key) + ".json.gz"), key))
                    .distinct()
        }

    override fun composer(id: String): Composer? =
        seed.composer(id)
            ?: json("core/composers.json.gz")?.optJSONObject(id)?.let(::composerOf)
            ?: json("shards/composer/" + CatalogKeys.bucket(id) + ".json.gz")
                ?.optJSONObject(id)
                ?.let(::composerOf)

    override fun performer(id: String) =
        seed.performer(id)
            ?: json("shards/performer/" + CatalogKeys.bucket(id) + ".json.gz")
                ?.optJSONObject(id)
                ?.let(::performerOf)

    override fun work(id: String) =
        seed.work(id)
            ?: json("shards/work/" + CatalogKeys.bucket(id, true) + ".json.gz")
                ?.optJSONObject(id)
                ?.let(::workOf)

    override fun recordings(workId: String) =
        (seed.recordings(workId) +
                json("shards/recording/" + CatalogKeys.bucket(workId) + ".json.gz")
                    ?.optJSONArray(workId)
                    .objects()
                    .mapNotNull(::recordingOf))
            .distinctBy { it.id }
}
