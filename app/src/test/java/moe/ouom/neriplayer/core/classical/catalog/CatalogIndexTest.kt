package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.*
import org.junit.Test

class CatalogIndexTest {
    @Test
    fun warmReadDoesNotReadDiskAndRestartUsesPersistedResultWithoutNetwork() {
        val rows = mutableMapOf<Pair<String, String>, ByteArray>()
        var reads = 0
        val kv =
            object : BytesKv {
                override fun read(namespace: String, key: String): ByteArray? {
                    reads++
                    return rows[namespace to key]
                }

                override fun write(namespace: String, key: String, value: ByteArray) {
                    rows[namespace to key] = value
                }
            }
        val input =
            PlayableSource(
                "fixture:1:2",
                "fixture:1",
                "Carl Friedberg 演奏选集",
                "勃拉姆斯第二钢琴协奏曲",
                "Anonymous",
                "原始演出档案号：CF#001",
                partIndex = 2,
            )
        val r = RecognitionEngine(bootstrapFixture()).recognize(input)
        val index = RecognitionIndex(kv)
        index.put(r, "v1:revA:42")
        val readsBefore = reads
        repeat(100) { assertEquals(r, index.find(input, "v1:revA:42")) }
        assertEquals(readsBefore, reads)
        val second = RecognitionIndex(kv)
        assertEquals(r, second.find(input, "v1:revA:42"))
        assertEquals(readsBefore + 1, reads)
        assertNull(second.find(input, "v1:revB:0"))
        assertNull(second.find(input.copy(description = ""), "v1:revA:42"))
        assertNull(second.find(input.copy(partIndex = 3), "v1:revA:42"))
        val revised = r.copy(source = input.copy(partTitle = "unknown"), performanceCluster = null)
        second.put(revised, "v1:revB:1")
        assertEquals(1, rows.size)
    }

    @Test
    fun lruBoundsDecodedSizeAsWellAsEntryCount() {
        val cache = Lru<String, String>(4, 7, String::length)
        cache["a"] = "123"
        cache["b"] = "456"
        assertEquals("123", cache["a"])
        cache["c"] = "78"
        assertNull(cache["b"])
        assertEquals("123", cache["a"])
        cache["x"] = "a".repeat(8)
        assertNull(cache["x"])
        assertEquals("78", cache["c"])
    }
}
