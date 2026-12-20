package moe.ouom.neriplayer.core.classical.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineCatalogueAndroidTest {
    @Test
    fun crossCursorWindowBlobAndSourceResultsSurviveARealSqliteReopen() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "catalog-test-" + UUID.randomUUID() + ".db"
        try {
            val big = ByteArray(3_000_000) { (it % 251).toByte() }
            val input =
                PlayableSource(
                    "recording:unit:1",
                    "recording:unit",
                    "魏因加特纳全集",
                    "Brahms Symphony No.3",
                )
            val seed =
                Bootstrap(
                    ctx.assets.open("classical/v1/bootstrap.json.gz").use { it.readBytes() },
                    ctx.assets.open("classical/v1/bloom.bin.gz").use { it.readBytes() },
                )
            val result = RecognitionEngine(seed).recognize(input)
            PrivateCatalogDb(ctx, name).use { db ->
                db.write("case", "large", big)
                RecognitionIndex(db).put(result, "v1")
            }
            PrivateCatalogDb(ctx, name).use { db ->
                assertArrayEquals(big, db.read("case", "large"))
                val index = RecognitionIndex(db)
                assertEquals(result, index.find(input, "v1"))
                assertNull(index.find(input.copy(partTitle = "Op.111"), "v1"))
                assertNull(index.find(input, "v2"))
            }
        } finally {
            ctx.deleteDatabase(name)
        }
    }
}
