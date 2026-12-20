package moe.ouom.neriplayer.core.classical.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.BuildConfig
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.data.model.SongItem
import org.json.JSONObject

internal class PrivateCatalogDb(context: Context, name: String = "classical_cache.db") :
    SQLiteOpenHelper(context, name, null, 1), BytesKv {
    override fun onCreate(db: SQLiteDatabase) {
        // Keep each field below Android CursorWindow size, even for a large singleton shard.
        db.execSQL(
            "CREATE TABLE kv(ns TEXT NOT NULL,k TEXT NOT NULL,i INTEGER NOT NULL,v BLOB NOT NULL,PRIMARY KEY(ns,k,i)) WITHOUT ROWID"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unknown classical cache schema: " + oldVersion + " -> " + newVersion)
    }

    override fun read(namespace: String, key: String): ByteArray? =
        readableDatabase
            .query("kv", arrayOf("v"), "ns=? AND k=?", arrayOf(namespace, key), null, null, "i")
            .use { c ->
                if (!c.moveToFirst()) null
                else {
                    val first = c.getBlob(0)
                    if (!c.moveToNext()) first
                    else
                        java.io
                            .ByteArrayOutputStream(first.size * 2)
                            .also { out ->
                                out.write(first)
                                do {
                                    out.write(c.getBlob(0))
                                } while (c.moveToNext())
                            }
                            .toByteArray()
                }
            }

    override fun write(namespace: String, key: String, value: ByteArray) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("kv", "ns=? AND k=?", arrayOf(namespace, key))
            var offset = 0
            var part = 0
            do {
                val end = minOf(offset + 192 * 1024, value.size)
                val bytes =
                    if (offset == 0 && end == value.size) value else value.copyOfRange(offset, end)
                db.execSQL(
                    "INSERT INTO kv(ns,k,i,v) VALUES(?,?,?,?)",
                    arrayOf(namespace, key, part++, bytes),
                )
                offset = end
            } while (offset < value.size)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

private class StaticHttpsTransport : FileTransport {
    override fun get(absolute: String, limit: Int): ByteArray {
        val c = URL(absolute).openConnection() as HttpURLConnection
        return try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 3500
            c.readTimeout = 5000
            // Shard hashes refer to the gzip bytes, not an HTTP Content-Encoding decoding of them.
            c.setRequestProperty("Accept-Encoding", "identity")
            if (c.responseCode != HttpURLConnection.HTTP_OK)
                throw java.io.IOException("Catalogue HTTP " + c.responseCode)
            if (c.contentLengthLong > limit)
                throw java.io.IOException("Catalogue exceeds declared size")
            c.inputStream.use { it.readLimited(limit) }
        } finally {
            c.disconnect()
        }
    }
}

/** Read-only full offline classical catalog backed by prebuilt SQLite + Bloom filter in APK assets. */
private class OfflineCatalogDb(
    private val db: SQLiteDatabase,
    private val filter: BloomFilter,
) : Dictionary {
    private val aliasCache = Lru<String, List<AliasRef>>(1024)
    private val composerCache = Lru<String, Composer>(512)
    private val performerCache = Lru<String, Performer>(1024)
    private val workCache = Lru<String, Work>(1024)
    private val recordingCache = Lru<String, List<HistoricalRecording>>(256)
    private val publishedSetCache = Lru<Pair<String, String>, List<PublishedSet>>(128)

    override fun possible(key: String): Boolean = filter.contains(key)

    override fun alias(key: String): List<AliasRef> {
        if (!filter.contains(key)) return emptyList()
        aliasCache[key]?.let { return it }
        val out = ArrayList<AliasRef>()
        db.rawQuery("SELECT kind,id FROM alias WHERE k=?", arrayOf(key)).use { c ->
            while (c.moveToNext()) out += AliasRef(c.getString(1), c.getString(0))
        }
        aliasCache[key] = out
        return out
    }

    override fun composer(id: String): Composer? {
        composerCache[id]?.let { return it }
        val res = db.rawQuery("SELECT data FROM composer WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) composerOf(JSONObject(c.getString(0))) else null
        }
        if (res != null) composerCache[id] = res
        return res
    }

    override fun performer(id: String): Performer? {
        performerCache[id]?.let { return it }
        val res = db.rawQuery("SELECT data FROM performer WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) performerOf(JSONObject(c.getString(0))) else null
        }
        if (res != null) performerCache[id] = res
        return res
    }

    override fun work(id: String): Work? {
        workCache[id]?.let { return it }
        val res = db.rawQuery("SELECT data FROM work WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) workOf(JSONObject(c.getString(0))) else null
        }
        if (res != null) workCache[id] = res
        return res
    }

    override fun publishedSets(genre: String, catalogue: String): List<PublishedSet> {
        val k = genre to catalogue
        publishedSetCache[k]?.let { return it }
        val out = ArrayList<PublishedSet>()
        db.rawQuery(
            "SELECT work_id,count FROM published_set WHERE genre=? AND cat=?",
            arrayOf(genre, catalogue),
        ).use { c ->
            while (c.moveToNext()) {
                val w = work(c.getString(0)) ?: continue
                out += PublishedSet(w, c.getInt(1))
            }
        }
        publishedSetCache[k] = out
        return out
    }

    override fun recordings(workId: String): List<HistoricalRecording> {
        recordingCache[workId]?.let { return it }
        val out = ArrayList<HistoricalRecording>()
        db.rawQuery("SELECT data FROM recording WHERE work_id=?", arrayOf(workId)).use { c ->
            while (c.moveToNext()) recordingOf(JSONObject(c.getString(0)))?.let(out::add)
        }
        recordingCache[workId] = out
        return out
    }
}

private class Runtime(private val app: Context) {
    val db = PrivateCatalogDb(app)
    val transport = StaticHttpsTransport()
    private val seedInfo: Pair<String, Dictionary> by lazy {
        loadFullOfflineDb() ?: run {
            // Android AAPT2 decompresses and strips .gz from assets/, so package plain files (APK ZIP compresses them).
            val blob = asset("bootstrap.json")
            CatalogKeys.sha256(blob) to Bootstrap(blob, asset("bloom.bin"))
        }
    }
    private val sources = Lru<String, JSONObject>(32)
    private val results = RecognitionIndex(db)
    @Volatile private var store: CatalogStore? = null

    private fun asset(name: String, limit: Int = 1_000_000) =
        app.assets.open("classical/v1/" + name).use { it.readLimited(limit) }

    private fun loadFullOfflineDb(): Pair<String, Dictionary>? =
        try {
            val bloomBytes = asset("catalog_bloom.bin", limit = 8 * 1024 * 1024)
            val bloomSha = CatalogKeys.sha256(bloomBytes)
            val dir = app.noBackupFilesDir ?: app.filesDir
            val dbName = "classical_catalog_${bloomSha.take(12)}.db"
            val target = File(dir, dbName)
            if (!target.isFile || target.length() == 0L) {
                val tmp = File(dir, "$dbName.tmp")
                app.assets.open("classical/v1/catalog.db").use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw IOException("Cannot finalize offline catalog DB")
                }
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("classical_catalog_") && f.name != dbName && !f.name.startsWith("$dbName-")) {
                        f.delete()
                    }
                }
            }
            val sqlDb = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY)
            ("full-db:" + bloomSha) to OfflineCatalogDb(sqlDb, BloomFilter.read(bloomBytes))
        } catch (_: Exception) {
            null
        }

    @Synchronized
    fun storeFor(base: String): CatalogStore? {
        if (base.isEmpty()) return null
        return store?.takeIf { it.base == base }
            ?: CatalogStore(base, db, transport).also { store = it }
    }

    /**
     * Cache evidence observed by the existing /view call; never issue an extra Bilibili request.
     */
    fun remember(info: BiliClient.VideoBasicInfo) {
        if (info.bvid.isBlank() || info.aid <= 0L) return
        val data =
            JSONObject()
                .put("title", info.title.take(1024))
                .put("up", info.ownerName.take(256))
                .put("desc", info.desc.take(16384))
                .put("seasonTitle", info.ugcSeason?.title.orEmpty().take(1024))
        val parts = JSONObject()
        val positions = JSONObject()
        info.pages.take(1000).forEach { p ->
            parts.put(p.cid.toString(), p.part.take(512))
            if (p.page > 0) positions.put(p.cid.toString(), p.page)
        }
        data.put("parts", parts).put("positions", positions)
        data.put("first", info.pages.firstOrNull()?.cid?.toString().orEmpty())
        val key = "bilibili:" + info.bvid
        val blob = data.toString().toByteArray()
        synchronized(sources) {
            val old = sources[key]?.toString()
            if (old == null || old != String(blob, Charsets.UTF_8)) {
                val saved = db.read("bili-evidence", key)
                if (saved == null || !saved.contentEquals(blob))
                    db.write("bili-evidence", key, blob)
                sources[key] = data
            }
        }
    }

    fun hasBiliEvidence(bvid: String): Boolean =
        db.read("bili-evidence", "bilibili:$bvid") != null

    fun source(song: SongItem, description: String): PlayableSource {
        val base = basicSource(song, description)
        if (!base.groupId.startsWith("bilibili:")) return base
        val raw =
            sources[base.groupId]
                ?: db.read("bili-evidence", base.groupId)?.let {
                    JSONObject(String(it, Charsets.UTF_8)).also { obj ->
                        sources[base.groupId] = obj
                    }
                }
                ?: return base
        val cid = song.biliPlaybackCidOrNull()?.toString() ?: raw.str("first")
        return base.copy(
            parentTitle = listOf(raw.str("title") ?: base.parentTitle, raw.str("seasonTitle").orEmpty())
                .filter { it.isNotBlank() }.distinct().joinToString("\n").take(1024),
            partTitle = cid?.let { raw.optJSONObject("parts")?.str(it) } ?: base.partTitle,
            description = description.ifBlank { raw.str("desc").orEmpty() },
            uploader = raw.str("up").orEmpty(),
            partIndex = cid?.let { raw.optJSONObject("positions")?.optInt(it) }?.takeIf { it > 0 },
        )
    }

    fun fallback(source: PlayableSource) =
        RecognitionEngine(seedInfo.second)
            .recognize(source)
            .copy(catalogueIssues = setOf("private-cache-unavailable"))

    fun recognize(source: PlayableSource, base: String, network: Boolean): RecordingRecognition {
        val s = storeFor(base)
        val (seedVersion, seed) = seedInfo
        // The dictionary can stay byte-identical across a rules fix. Re-evaluate existing listening rows.
        fun version() = "title-rules-5|" + seedVersion + "|" + base + "|" + (s?.stamp() ?: "local")
        val before = version()
        if (!network)
            results.find(source, before)?.let {
                return it
            }
        val dict = SessionDictionary(seed, s, network)
        val r =
            RecognitionEngine(dict).recognize(source).copy(catalogueIssues = dict.issues.toSet())
        // A concurrent refresh or filling a shard may have changed what is knowable half way
        // through.
        if (before == version()) results.put(r, before)
        return r
    }
}

internal fun basicSource(song: SongItem, description: String = ""): PlayableSource {
    val isBili = song.channelId.equals("bilibili", true) || song.album.startsWith("Bilibili", true)
    val recordingTitle = song.originalName?.takeIf { it.isNotBlank() } ?: song.name
    if (isBili) {
        val group =
            "bilibili:" +
                (song.biliBvidOrNull()
                    ?: song.audioId?.takeIf { it.isNotBlank() }
                    ?: song.id.toString())
        val part = song.biliPlaybackCidOrNull()
        return PlayableSource(
            group + (part?.let { ":" + it } ?: ""),
            group,
            song.biliVideoTitleOrNull().orEmpty(),
            recordingTitle,
            uploader =
                if (song.biliCidOrNull() == null) (song.originalArtist ?: song.artist) else "",
            description = description,
        )
    }
    val provider =
        song.channelId?.takeIf { it.isNotBlank() }
            ?: if (
                !song.localFilePath.isNullOrBlank() ||
                    song.mediaUri?.startsWith("file:") == true ||
                    song.mediaUri?.startsWith("content:") == true
            )
                "local"
            else "audio"
    val id =
        (song.sourceStableKey?.takeIf { it.isNotBlank() }
            ?: song.mediaUri?.takeIf { it.isNotBlank() }
            ?: song.localFilePath?.takeIf { it.isNotBlank() }
            ?: song.audioId?.takeIf { it.isNotBlank() }
            ?: song.id.toString())
    val group = provider + ":" + id
    // Video channel names are not performer credits. A local audio tag/Netease track artist is
    // useful evidence.
    val artist =
        if (
            provider.equals("local", true) ||
                provider.equals("netease", true) ||
                !song.neteaseArtists.isNullOrEmpty()
        )
            song.originalArtist?.takeIf { it.isNotBlank() } ?: song.artist
        else ""
    return PlayableSource(
        group + (song.subAudioId?.let { ":" + it } ?: ""),
        group,
        // A local album tag can supply the missing parent of "Symphony No. 3".
        // A user playlist, file path or channel name is not an album credit.
        if (provider.equals("local", true)) song.album.take(512) else "",
        recordingTitle,
        description = description,
        artistCredit = artist,
    )
}

/**
 * Local-only unless both an HTTPS catalogue is configured and this particular operation requests
 * it. No dependency on the sync Room database, no worker, poll, media lookup or AI endpoint.
 */
object ClassicalCatalog {
    val enabled: Boolean
        get() = BuildConfig.CLASSICAL_LOW_POWER && ClassicalLowPower.enabled

    private const val PREF = "mov_local_classical_catalog"
    @Volatile private var cached: Runtime? = null

    private fun runtime(context: Context): Runtime =
        cached
            ?: synchronized(this) {
                cached ?: Runtime(context.applicationContext).also { cached = it }
            }

    fun baseUrl(context: Context): String =
        if (!enabled) ""
        else
            context
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString("public_origin", "")
                .orEmpty()

    fun configureBaseUrl(context: Context, url: String): Boolean {
        if (!enabled) return false
        val canonical =
            try {
                canonicalBase(url)
            } catch (_: Exception) {
                return false
            }
        context
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString("public_origin", canonical)
            .apply()
        return true
    }

    suspend fun refreshDirectory(context: Context): Boolean =
        withContext(Dispatchers.IO) {
            if (!enabled) false
            else
                try {
                    runtime(context).storeFor(baseUrl(context))?.manifest(true, refresh = true) !=
                        null
                } catch (_: android.database.SQLException) {
                    false
                }
        }

    internal fun observedBiliSource(context: Context, info: BiliClient.VideoBasicInfo) {
        // Called by the real source-read path on Dispatchers.IO. Cache problems must not break
        // playback.
        if (enabled)
            try {
                runtime(context).remember(info)
            } catch (_: android.database.SQLException) {}
    }

    private val backfillMutex = Mutex()
    private val backfillGeneration = AtomicLong()
    internal fun listeningEvidenceGeneration(): Long = backfillGeneration.get()

    /**
     * Explicit user-initiated evidence backfill. No startup task or periodic work calls this.
     * Returns the number of newly persisted videos. Call existing recognition again afterwards.
     */
    suspend fun backfillBiliEvidence(
        context: Context,
        songs: Iterable<SongItem>,
        client: BiliClient,
        limit: Int = 20,
    ): Int = withContext(Dispatchers.IO) {
        if (!enabled || limit <= 0) return@withContext 0
        backfillMutex.withLock {
            val catalog = runtime(context)
            val missing = songs.asSequence().mapNotNull { it.biliBvidOrNull() }.distinct()
                .filterNot(catalog::hasBiliEvidence).take(limit.coerceAtMost(50)).toList()
            var saved = 0
            for ((index, bvid) in missing.withIndex()) {
                if (index > 0) delay(500)
                try {
                    val info = client.getVideoBasicInfoByBvid(bvid)
                    if (info.bvid == bvid && info.aid > 0L) {
                        catalog.remember(info)
                        saved++
                        backfillGeneration.incrementAndGet()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // An unavailable video does not abort the remaining explicit requests.
                }
            }
            saved
        }
    }

    suspend fun recognize(
        context: Context,
        song: SongItem,
        description: String = "",
        allowNetwork: Boolean = false,
    ): RecordingRecognition =
        withContext(Dispatchers.IO) {
            if (!enabled)
                return@withContext RecordingRecognition(
                    ContentKind.UNKNOWN,
                    basicSource(song, description),
                )
            val rt = runtime(context)
            try {
                val source = rt.source(song, description)
                rt.recognize(source, baseUrl(context), allowNetwork)
            } catch (_: android.database.SQLException) {
                rt.fallback(basicSource(song, description))
            } catch (_: org.json.JSONException) {
                rt.fallback(basicSource(song, description))
            }
        }
}
