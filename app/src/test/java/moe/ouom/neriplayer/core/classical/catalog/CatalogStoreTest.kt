package moe.ouom.neriplayer.core.classical.catalog

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CatalogStoreTest {
    private class Memory : BytesKv {
        val data = mutableMapOf<Pair<String, String>, ByteArray>()

        override fun read(namespace: String, key: String) = data[namespace to key]

        override fun write(namespace: String, key: String, value: ByteArray) {
            data[namespace to key] = value
        }
    }

    private fun gz(b: ByteArray) =
        ByteArrayOutputStream()
            .also { out -> GZIPOutputStream(out).use { it.write(b) } }
            .toByteArray()

    private fun json(raw: String) = gz(raw.toByteArray())

    private fun filter(key: String): ByteArray {
        val bits = 1024
        val a = ByteBuffer.allocate(12 + bits / 8).putInt(0x4d564231).putInt(bits).putInt(7).array()
        val h = ByteBuffer.wrap(CatalogKeys.digest(key))
        val h1 = h.int.toLong() and 0xffffffffL
        val h2 = (h.int.toLong() and 0xffffffffL) or 1
        repeat(7) {
            val bit = ((h1 + it * h2) % bits).toInt()
            val ix = 12 + bit / 8
            a[ix] = (a[ix].toInt() or (1 shl (bit % 8))).toByte()
        }
        return gz(a)
    }

    private fun fixture(name: String): MutableMap<String, ByteArray> {
        val id = "mb:rare"
        val key = "rarepianist"
        val files =
            mutableMapOf(
                "core/composers.json.gz" to json("{}"),
                "core/bloom.bin.gz" to filter(key),
                "shards/alias/" + CatalogKeys.bucket(key) + ".json.gz" to
                    json("""{"rarepianist":[{"id":"mb:rare","kind":"performer"}]}"""),
                "shards/performer/" + CatalogKeys.bucket(id) + ".json.gz" to
                    json("""{"mb:rare":{"id":"mb:rare","name":"$name","roles":["PIANIST"]}}"""),
            )
        val meta = JSONObject()
        val canonical =
            files
                .toSortedMap()
                .map { (k, v) ->
                    val sha = CatalogKeys.sha256(v)
                    val plain = CatalogKeys.sha256(inflate(v))
                    meta.put(
                        k,
                        JSONObject()
                            .put("bytes", v.size)
                            .put("sha256", sha)
                            .put("plain_sha256", plain),
                    )
                    "\"$k\":{\"bytes\":" +
                        v.size +
                        ",\"plain_sha256\":\"" +
                        plain +
                        "\",\"sha256\":\"" +
                        sha +
                        "\"}"
                }
                .joinToString(",", "{", "}")
        files["manifest.json"] =
            JSONObject()
                .put("schema", 1)
                .put("normalization", "mov1")
                .put("revision", CatalogKeys.sha256(canonical.toByteArray()))
                .put("files", meta)
                .toString()
                .toByteArray()
        return files
    }

    @Test
    fun pythonV1GoldenProbesAndArchiveHeaders() {
        val vectors =
            mapOf(
                "瑪莎·阿格麗希" to Triple("玛莎阿格丽希", "a7", "27"),
                "Bronisław Huberman" to Triple("bronisławhuberman", "1d", "1d"),
                "Frédéric Chopin" to Triple("fredericchopin", "91", "11"),
                "wd:Q255|Op. 111" to Triple("wdq255op111", "41", "01"),
            )
        for ((raw, triple) in vectors) {
            val key = CatalogKeys.normalize(raw)
            assertEquals(triple.first, key)
            assertEquals(triple.second, CatalogKeys.bucket(key))
            assertEquals(triple.third, CatalogKeys.bucket(key, true))
        }
        val raw = ByteBuffer.allocate(140).putInt(0x4d564231).putInt(1024).putInt(7).array()
        for (bit in listOf(686, 21, 380, 739, 74, 433, 792)) {
            val i = 12 + bit / 8
            raw[i] = (raw[i].toInt() or (1 shl (bit % 8))).toByte()
        }
        assertTrue(BloomFilter.read(raw).contains("玛莎阿格丽希"))
        assertFalse(BloomFilter.read(raw).contains("turner"))
        assertThrows(IllegalArgumentException::class.java) { BloomFilter.read(raw.copyOf(17)) }
    }

    @Test
    fun falsePositivesAreMeasuredNotAssumedAndDoNotConfirmAnEntity() {
        val seed = bootstrapFixture()
        val samples =
            listOf(
                "编辑视频",
                "显卡评测",
                "超级足球联赛",
                "北欧旅行",
                "黑神话竞速",
                "机器视觉",
                "铁路模型",
                "买菜",
                "攀岩",
                "铁人三项",
                "高性能散热风扇",
                "网络架构",
            )
        val probes = (samples + List(1000) { "nonentity" + it }).map(CatalogKeys::normalize)
        assertTrue(probes.count { !seed.possible(it) } * 100 >= 93 * probes.size)
        assertTrue(probes.all { seed.alias(it).isEmpty() })
        assertTrue(bootstrapFixture().possible("franzschubert"))
        val seedBytes = catalogAssets().listFiles()!!
            .filter { it.name == "bootstrap.json" || it.name == "bloom.bin" }
            .sumOf { it.length() }
        assertTrue(seedBytes < 1_000_000)
    }

    @Test
    fun coldMissThenHotAndProcessRestartStayOffline() {
        val disk = Memory()
        val wire = fixture("Cold performer")
        val requests = mutableListOf<String>()
        val base = "https://catalog.example"
        val transport = FileTransport { url, _ ->
            val path = url.substringAfter("/v1/")
            requests += path
            wire.getValue(path)
        }
        val store = CatalogStore(base, disk, transport)
        val cold = SessionDictionary(bootstrapFixture(), store, false)
        assertFalse(cold.possible("rarepianist"))
        assertTrue(requests.isEmpty())
        val warm = SessionDictionary(bootstrapFixture(), store, true)
        assertEquals("mb:rare", warm.alias("rarepianist").single().id)
        assertEquals("Cold performer", warm.performer("mb:rare")?.name)
        assertFalse(warm.possible("notarealperson"))
        assertEquals(4, requests.size)
        val after =
            SessionDictionary(
                bootstrapFixture(),
                CatalogStore(base, disk, FileTransport { _, _ -> error("offline fetched") }),
                false,
            )
        assertTrue(after.possible("rarepianist"))
        assertEquals("mb:rare", after.alias("rarepianist").single().id)
        assertEquals("Cold performer", after.performer("mb:rare")?.name)
        assertEquals(4, requests.size)
    }

    @Test
    fun corruptionDoesNotPoisonCacheOrAuthorizeFalseData() {
        val disk = Memory()
        val files = fixture("Good")
        var corrupt = true
        var n = 0
        val store =
            CatalogStore(
                "https://test.example",
                disk,
                FileTransport { u, _ ->
                    val key = u.substringAfter("/v1/")
                    if (key.startsWith("shards/performer")) {
                        n++
                        if (corrupt) json("{}") else files.getValue(key)
                    } else files.getValue(key)
                },
            )
        assertNull(SessionDictionary(bootstrapFixture(), store, true).performer("mb:rare"))
        corrupt = false
        assertEquals(
            "Good",
            SessionDictionary(bootstrapFixture(), store, true).performer("mb:rare")?.name,
        )
        assertEquals(2, n)
    }

    @Test
    fun originAndRevisionNamespaceNeverMix() {
        val disk = Memory()
        var current = fixture("Alpha")
        val transport = FileTransport { url, _ -> current.getValue(url.substringAfter("/v1/")) }
        val store = CatalogStore("https://one.example", disk, transport)
        assertEquals(
            "Alpha",
            SessionDictionary(bootstrapFixture(), store, true).performer("mb:rare")?.name,
        )
        val other =
            SessionDictionary(
                bootstrapFixture(),
                CatalogStore("https://two.example", disk, transport),
                false,
            )
        assertNull(other.performer("mb:rare"))
        current = fixture("Beta")
        store.manifest(true, refresh = true)
        assertNull(SessionDictionary(bootstrapFixture(), store, false).performer("mb:rare"))
        assertEquals(
            "Beta",
            SessionDictionary(bootstrapFixture(), store, true).performer("mb:rare")?.name,
        )
    }

    @Test
    fun noImplicitRedirectsCredentialsOrUnboundedInflationInputs() {
        assertEquals(
            "https://catalog.example/path",
            canonicalBase(" https://catalog.example/path/ "),
        )
        listOf(
                "http://unsafe.test",
                "https://user@example.org",
                "https://foo.test/a/../c",
                "https://foo.test?k=x",
            )
            .forEach { u ->
                assertThrows(IllegalArgumentException::class.java) { canonicalBase(u) }
            }
        assertThrows(IllegalArgumentException::class.java) { inflate(gz(ByteArray(2048)), 1024) }
    }
}
