package moe.ouom.neriplayer.core.classical.catalog

import java.io.File
import java.sql.DriverManager

fun main(args: Array<String>) {
    Class.forName("org.sqlite.JDBC")
    val sqlite = DriverManager.getConnection("jdbc:sqlite:" + args[0])
    sqlite.createStatement().use {
        it.execute("CREATE TABLE IF NOT EXISTS kv(ns TEXT,k TEXT,v BLOB, PRIMARY KEY(ns,k))")
    }
    val disk =
        object : BytesKv {
            override fun read(namespace: String, key: String) =
                sqlite.prepareStatement("SELECT v FROM kv WHERE ns=? AND k=?").use { p ->
                    p.setString(1, namespace)
                    p.setString(2, key)
                    p.executeQuery().use { if (it.next()) it.getBytes(1) else null }
                }

            override fun write(namespace: String, key: String, value: ByteArray) {
                sqlite.prepareStatement("INSERT OR REPLACE INTO kv VALUES(?,?,?)").use {
                    it.setString(1, namespace)
                    it.setString(2, key)
                    it.setBytes(3, value)
                    it.executeUpdate()
                }
            }
        }
    val site = File(args[1])
    val fetched = mutableListOf<String>()
    val store =
        CatalogStore(
            "https://catalog.example",
            disk,
            FileTransport { url, _ ->
                val path = url.substringAfter("/v1/")
                fetched += path
                File(site, path).readBytes()
            },
        )
    val base = bootstrapFixture()
    val source = PlayableSource("a", "a", "", "Beethoven Piano Concerto Op.73")
    val start = System.nanoTime()
    val res = RecognitionEngine(SessionDictionary(base, store, true)).recognize(source)
    require(res.works.single().name.contains("Emperor"))
    val initialMs = (System.nanoTime() - start) / 1e6
    val stamp = store.stamp()
    val index = RecognitionIndex(disk)
    index.put(res, stamp)
    val refuse =
        CatalogStore(
            "https://catalog.example",
            disk,
            FileTransport { _, _ -> error("offline network attempted") },
        )
    val diskResult = RecognitionEngine(SessionDictionary(base, refuse, false)).recognize(source)
    require(diskResult.works == res.works)
    fun timings(n: Int, action: () -> Unit): String {
        repeat(64) { action() }
        val data =
            LongArray(n) {
                    val t = System.nanoTime()
                    action()
                    System.nanoTime() - t
                }
                .sorted()
        return String.format(
            java.util.Locale.ROOT,
            "p50 %.4f ms / p95 %.4f ms",
            data[n / 2] / 1e6,
            data[95 * n / 100] / 1e6,
        )
    }
    println(
        "Real OpenOpus: " +
            res.works.single() +
            " cold " +
            initialMs +
            " ms; compressed files " +
            fetched.distinct().size +
            ": " +
            fetched.distinct()
    )
    println("Host LRU " + timings(3000) { check(index.find(source, stamp) == res) })
    println(
        "Host SQLite decoded index (fresh LRU, open connection) " +
            timings(500) { check(RecognitionIndex(disk).find(source, stamp) == res) }
    )
    val negatives = File(args[2]).readLines().filter { it.isNotBlank() }
    val bloom = store.filter(store.manifest(false)!!, false)!!
    println(
        "Builder negatives: " +
            negatives.count { !bloom.contains(CatalogKeys.normalize(it)) } +
            "/" +
            negatives.size +
            " rejected by full OpenOpus Bloom"
    )
    sqlite.close()
}
