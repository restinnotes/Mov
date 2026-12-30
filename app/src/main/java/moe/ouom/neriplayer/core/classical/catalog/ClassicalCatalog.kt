package moe.ouom.neriplayer.core.classical.catalog

import android.content.Context
import moe.ouom.neriplayer.core.demo.MovDemoStub
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.classical.ClassicalLowPower
import moe.ouom.neriplayer.data.model.SongItem
import org.json.JSONObject

// Read old evidence as-is. Only a complete single-page match can override a saved row.
internal fun JSONObject.singleBiliTitle(cid: String?): String? {
    val parts = optJSONObject("parts") ?: return null
    if (parts.length() != 1 || (!cid.isNullOrBlank() && !parts.has(cid))) return null
    return str("title")
}

internal data class CachedBiliPage(
    val cid: Long,
    val page: Int,
    val part: String,
    val durationSec: Int,
)

internal data class CachedBiliSubmission(
    val bvid: String,
    val aid: Long,
    val title: String,
    val uploader: String,
    val coverUrl: String,
    val pages: List<CachedBiliPage>,
)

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

    fun shrinkMemory() {
        runCatching { writableDatabase.rawQuery("PRAGMA shrink_memory", null).use {} }
    }

    fun listKeys(namespace: String, prefix: String, limit: Int = 96): List<String> =
        readableDatabase
            .rawQuery(
                "SELECT DISTINCT k FROM kv WHERE ns=? AND k LIKE ? LIMIT ?",
                arrayOf(namespace, "$prefix%", limit.toString()),
            )
            .use { c ->
                val out = ArrayList<String>()
                while (c.moveToNext()) out += c.getString(0)
                out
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

    fun trimMemory() {
        aliasCache.clear()
        composerCache.clear()
        performerCache.clear()
        workCache.clear()
        recordingCache.clear()
        publishedSetCache.clear()
        runCatching { db.rawQuery("PRAGMA shrink_memory", null).use {} }
    }
}

private class Runtime(private val app: Context) {
    val reviews = ReviewStore(app)
    val db = PrivateCatalogDb(app)
    val transport = StaticHttpsTransport()
    @Volatile private var offlineCatalogDb: OfflineCatalogDb? = null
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

    fun dictionary(): Dictionary = seedInfo.second

    fun trimMemory() {
        sources.clear()
        results.clearMemory()
        offlineCatalogDb?.trimMemory()
        db.shrinkMemory()
    }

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
            runCatching {
                sqlDb.rawQuery("PRAGMA cache_size = -1024", null).use {}
                sqlDb.rawQuery("PRAGMA mmap_size = 0", null).use {}
            }
            val offlineDb = OfflineCatalogDb(sqlDb, BloomFilter.read(bloomBytes))
            offlineCatalogDb = offlineDb
            ("full-db:" + bloomSha) to offlineDb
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
     * Returns true if the stored evidence changed.
     */
    fun remember(info: BiliClient.VideoBasicInfo): Boolean {
        if (info.bvid.isBlank() || info.aid <= 0L) return false
        val data =
            JSONObject()
                .put("v", 2)
                .put("bvid", info.bvid)
                .put("aid", info.aid)
                .put("title", info.title.take(1024))
                .put("up", info.ownerName.take(256))
                .put("cover", info.coverUrl.replace("http://", "https://").take(512))
                .put("desc", info.desc.take(16384))
                .put("seasonTitle", info.ugcSeason?.title.orEmpty().take(1024))
        val parts = JSONObject()
        val positions = JSONObject()
        val durations = JSONObject()
        info.pages.take(1000).forEachIndexed { index, p ->
            parts.put(p.cid.toString(), p.part.take(512))
            positions.put(p.cid.toString(), p.page.takeIf { it > 0 } ?: (index + 1))
            if (p.durationSec > 0) durations.put(p.cid.toString(), p.durationSec)
        }
        data.put("parts", parts).put("positions", positions).put("durations", durations)
        data.put("first", info.pages.firstOrNull()?.cid?.toString().orEmpty())
        val bvidKey = "bilibili:" + info.bvid
        val aidKey = "bilibili:" + info.aid
        val blob = data.toString().toByteArray()
        val serialized = String(blob, Charsets.UTF_8)
        var changed = false
        synchronized(sources) {
            for (key in listOf(bvidKey, aidKey)) {
                val old = sources[key]?.toString()
                if (old == null || old != serialized) {
                    val saved = db.read("bili-evidence", key)
                    if (saved == null || !saved.contentEquals(blob)) {
                        db.write("bili-evidence", key, blob)
                        changed = true
                    }
                    sources[key] = data
                }
            }
        }
        return changed
    }

    fun readRawBiliEvidence(key: String): JSONObject? {
        if (!key.startsWith("bilibili:")) return null
        return synchronized(sources) { sources[key] }
            ?: db.read("bili-evidence", key)?.let { bytes ->
                try {
                    JSONObject(String(bytes, Charsets.UTF_8)).also { obj ->
                        synchronized(sources) { sources[key] = obj }
                    }
                } catch (_: org.json.JSONException) {
                    null
                }
            }
    }

    fun readCachedSubmission(groupId: String): CachedBiliSubmission? {
        val raw = readRawBiliEvidence(groupId) ?: return null
        val bvid = raw.str("bvid").orEmpty()
        val aid = raw.optLong("aid", 0L)
        if (bvid.isBlank() || aid <= 0L) return null
        val title = raw.str("title").orEmpty()
        val uploader = raw.str("up").orEmpty()
        val cover = raw.str("cover").orEmpty()
        val partsObj = raw.optJSONObject("parts") ?: return null
        val positionsObj = raw.optJSONObject("positions")
        val durationsObj = raw.optJSONObject("durations")
        val pages = mutableListOf<CachedBiliPage>()
        val keys = partsObj.keys()
        while (keys.hasNext()) {
            val cidKey = keys.next()
            val cid = cidKey.toLongOrNull()?.takeIf { it > 0L } ?: continue
            val part = raw.singleBiliTitle(cidKey) ?: partsObj.str(cidKey).orEmpty()
            val page = positionsObj?.optInt(cidKey, 0)?.takeIf { it > 0 } ?: 0
            val dur = durationsObj?.optInt(cidKey, 0)?.coerceAtLeast(0) ?: 0
            pages += CachedBiliPage(cid = cid, page = page, part = part, durationSec = dur)
        }
        if (pages.isEmpty()) return null
        val ordered = pages.sortedWith(
            compareBy<CachedBiliPage>(
                { if (it.page > 0) it.page else Int.MAX_VALUE },
                { moe.ouom.neriplayer.core.classical.playlists.inferNaturalPartOrder(it.part) ?: Int.MAX_VALUE },
                { it.cid }
            )
        )
        return CachedBiliSubmission(
            bvid = bvid,
            aid = aid,
            title = title,
            uploader = uploader,
            coverUrl = cover,
            pages = ordered,
        )
    }

    fun enrichSong(song: SongItem): SongItem {
        val base = basicSource(song)
        if (!base.groupId.startsWith("bilibili:")) return song
        val raw = readRawBiliEvidence(base.groupId) ?: return song
        val bvid = raw.str("bvid")?.takeIf { it.isNotBlank() } ?: song.biliBvidOrNull()
        val aid = raw.optLong("aid", 0L).takeIf { it > 0L } ?: song.id
        val cid = song.biliPlaybackCidOrNull() ?: raw.str("first")?.toLongOrNull()?.takeIf { it > 0L }
        val cidKey = cid?.toString()
        val rawTitle = raw.str("title").orEmpty()
        val rawPart = cidKey?.let { raw.optJSONObject("parts")?.str(it) }.orEmpty()
        val rawUploader = raw.str("up").orEmpty()
        val rawCover = raw.str("cover").orEmpty()
        val rawDurationSec = cidKey?.let { raw.optJSONObject("durations")?.optInt(it, 0) } ?: 0
        val explicitCid = song.biliCidOrNull()
        val resolvedRootCid = if (explicitCid == null) cid else null
        val singleTitle = raw.singleBiliTitle(cidKey)
        val fullName = singleTitle ?: rawPart.ifBlank { rawTitle.ifBlank { song.name } }
        val upgradedAlbum = buildBiliSongAlbum(
            cid = explicitCid,
            bvid = bvid,
            videoTitle = rawTitle.ifBlank { song.biliVideoTitleOrNull() },
            resolvedRootCid = resolvedRootCid,
        )
        return song.copy(
            name = fullName,
            originalName = if (singleTitle != null && song.originalName != null) singleTitle else song.originalName,
            artist = rawUploader.ifBlank { song.artist },
            album = upgradedAlbum,
            durationMs = if (song.durationMs > 0L) song.durationMs else rawDurationSec * 1000L,
            coverUrl = song.coverUrl?.takeIf { it.isNotBlank() } ?: rawCover.takeIf { it.isNotBlank() },
            channelId = "bilibili",
            audioId = aid.takeIf { it > 0L }?.toString() ?: song.audioId,
            subAudioId = explicitCid?.toString() ?: song.subAudioId,
        )
    }

    fun hasFreshBiliEvidence(key: String): Boolean {
        val raw = readRawBiliEvidence(key) ?: return false
        if (raw.optInt("v", 0) < 2) return false
        val positions = raw.optJSONObject("positions") ?: return false
        val parts = raw.optJSONObject("parts") ?: return false
        return parts.length() > 0 && parts.keys().asSequence().all { positions.optInt(it) > 0 }
    }

    fun source(base: PlayableSource, raw: JSONObject, cid: String?, singleTitle: String?): PlayableSource {
        val canonicalGroup = raw.str("bvid")?.let { "bilibili:$it" } ?: base.groupId
        val canonicalId = canonicalGroup + (cid?.takeIf { it.isNotBlank() }?.let { ":$it" } ?: "")
        val index = cid?.let { raw.optJSONObject("positions")?.optInt(it) }?.takeIf { it > 0 }
        val partTitle = singleTitle ?: cid?.let { raw.optJSONObject("parts")?.str(it) } ?: base.partTitle
        return base.copy(
            id = canonicalId,
            groupId = canonicalGroup,
            parentTitle = listOf(raw.str("title") ?: base.parentTitle, raw.str("seasonTitle").orEmpty())
                .filter { it.isNotBlank() }.distinct().joinToString("\n").take(1024),
            partTitle = partTitle,
            description = base.description.ifBlank { raw.str("desc").orEmpty() },
            uploader = raw.str("up").orEmpty(),
            partIndex = index,
            partCatalogue = if (index == null) "" else biliPartCatalogue(partTitle, index) {
                val positions = raw.optJSONObject("positions")
                val parts = raw.optJSONObject("parts")
                positions?.keys()?.asSequence()?.associate { key ->
                    positions.optInt(key) to parts?.str(key).orEmpty()
                }.orEmpty()
            },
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
        fun version() = "title-rules-15|" + seedVersion + "|" + base + "|" + (s?.stamp() ?: "local")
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

private val legacySplitBiliPartArtist = Regex(
    """(?i)^(?:\d{1,3}\.\s+\S|(?:no|nr)\.?\s*\d{1,3}(?:\s*[,.:–—-]|\s+\S)|[IVX]{1,5}\.\s+\S|第[一二三四五六七八九十\d]+[乐樂]章)"""
)

internal fun basicSource(song: SongItem, description: String = ""): PlayableSource {
    val isBili = song.channelId.equals("bilibili", true) || song.album.startsWith("Bilibili", true)
    val baseRecordingTitle = song.originalName?.takeIf { it.isNotBlank() } ?: song.name
    if (isBili) {
        val rawArtist = (song.originalArtist ?: song.artist).trim()
        val hasExplicitCid = song.biliCidOrNull() != null
        val recordingTitle = if (
            hasExplicitCid &&
            rawArtist.isNotEmpty() &&
            !baseRecordingTitle.contains(rawArtist, ignoreCase = true) &&
            legacySplitBiliPartArtist.containsMatchIn(rawArtist)
        ) {
            "$baseRecordingTitle - $rawArtist"
        } else {
            baseRecordingTitle
        }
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
            uploader = if (!hasExplicitCid) rawArtist else "",
            description = description,
        )
    }
    val recordingTitle = baseRecordingTitle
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

    // Key only recognition inputs, retaining the exact Bilibili part CID in source.id.
    // Cover/lyrics changes should neither invalidate the cache nor keep those large fields alive.
    private data class DisplayKey(val source: PlayableSource, val evidenceGeneration: Long)
    private val displayCache = Lru<DisplayKey, ClassicalDisplayFields>(192)

    /** Read only a memory entry in the current evidence generation. No Runtime or SQLite. */
    fun cachedDisplayFields(song: SongItem, description: String = ""): ClassicalDisplayFields? =
        cachedDisplayFields(basicSource(song, description))

    private fun cachedDisplayFields(source: PlayableSource): ClassicalDisplayFields? {
        val generation = listeningEvidenceGeneration()
        val fields = displayCache[DisplayKey(source, generation)]
        return fields.takeIf { generation == listeningEvidenceGeneration() }
    }

    /** First frame: project the printed title directly when the memory cache has no result. */
    fun displayFields(song: SongItem, description: String = ""): ClassicalDisplayFields {
        val source = basicSource(song, description)
        return cachedDisplayFields(source) ?: ClassicalDisplayNormalizer.normalize(
            rawTitle = source.partTitle,
            parentTitle = source.parentTitle,
        )
    }

    private const val PREF = "mov_local_classical_catalog"
    @Volatile private var cached: Runtime? = null

    /** Release transient recognition/catalog caches and SQLite page caches when UI is backgrounded. */
    fun trimMemory() {
        displayCache.clear()
        cached?.trimMemory()
    }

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
        val preferences = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (preferences.getString("public_origin", "").orEmpty() != canonical) {
            preferences.edit().putString("public_origin", canonical).apply()
            evidenceGenFlow.update { it + 1L }
        }
        return true
    }

    suspend fun refreshDirectory(context: Context): Boolean =
        withContext(Dispatchers.IO) {
            if (!enabled) false
            else
                try {
                    val store = runtime(context).storeFor(baseUrl(context))
                    val before = store?.stamp()
                    val refreshed = store?.manifest(true, refresh = true) != null
                    if (refreshed && before != store?.stamp()) evidenceGenFlow.update { it + 1L }
                    refreshed
                } catch (_: android.database.SQLException) {
                    false
                }
        }

    private sealed interface BackfillTarget {
        val cacheKey: String
        data class ByBvid(val bvid: String) : BackfillTarget {
            override val cacheKey: String get() = "bilibili:$bvid"
        }
        data class ByAid(val aid: Long) : BackfillTarget {
            override val cacheKey: String get() = "bilibili:$aid"
        }
    }

    private fun SongItem.backfillTargetOrNull(): BackfillTarget? {
        val isBili = channelId.equals("bilibili", true) || album.startsWith("Bilibili", true)
        if (!isBili) return null
        biliBvidOrNull()?.let { return BackfillTarget.ByBvid(it) }
        val aid = audioId?.trim()?.toLongOrNull()?.takeIf { it > 0L }
            ?: id.takeIf { it > 0L }
            ?: return null
        return BackfillTarget.ByAid(aid)
    }

    internal fun observedBiliSource(context: Context, info: BiliClient.VideoBasicInfo) {
        // Called by the real source-read path on Dispatchers.IO. Cache problems must not break
        // playback.
        if (enabled)
            try {
                if (runtime(context).remember(info)) {
                    evidenceGenFlow.update { it + 1L }
                }
            } catch (_: android.database.SQLException) {}
    }

    private val backfillMutex = Mutex()
    private val evidenceGenFlow = MutableStateFlow(0L)
    internal val evidenceGenerationFlow: StateFlow<Long> = evidenceGenFlow.asStateFlow()
    internal fun listeningEvidenceGeneration(): Long = evidenceGenFlow.value

    // Keep listening corrections out of the player, display cache and search.
    internal suspend fun recognizeListening(context: Context, song: SongItem): RecordingRecognition =
        withContext(Dispatchers.IO) {
            val raw = recognize(context, song)
            if (!enabled) return@withContext raw
            val rt = runtime(context)
            rt.reviews.apply(raw, rt.dictionary())
        }

    internal suspend fun searchObservedBiliParts(
        context: Context,
        query: String,
        limit: Int = 12,
    ): List<moe.ouom.neriplayer.ui.viewmodel.tab.LocalPartHit> = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext emptyList()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        try {
            val rt = runtime(context)
            val privateDb = rt.db as? PrivateCatalogDb ?: return@withContext emptyList()
            val keys = privateDb.listKeys("bili-evidence", "bilibili:BV", 96)
            if (keys.isEmpty()) return@withContext emptyList()
            val dict = rt.dictionary()
            val plan = ClassicalSearchExpansion.buildPlan(trimmed, dict)
            val tokens = trimmed.split(Regex("""[\s,，、；;：:·•/\\|()（）\[\]【】《》「」]+"""))
                .map(CatalogKeys::normalize)
                .filter { it.length >= 2 }
            val keyGroups = buildList {
                val origKey = CatalogKeys.normalize(trimmed)
                if (origKey.length >= 2) add(setOf(origKey))
                if (plan.composerKeys.isNotEmpty()) add(plan.composerKeys.toSet())
                if (plan.workKeys.isNotEmpty()) add(plan.workKeys.toSet())
                if (plan.performerKeys.isNotEmpty()) add(plan.performerKeys.toSet())
            }
            val hits = ArrayList<moe.ouom.neriplayer.ui.viewmodel.tab.LocalPartHit>()
            for (groupKey in keys) {
                val sub = rt.readCachedSubmission(groupKey) ?: continue
                if (sub.pages.size <= 1) continue
                for (p in sub.pages) {
                    val partTitle = p.part.trim()
                    if (partTitle.isEmpty()) continue
                    val song = moe.ouom.neriplayer.data.model.SongItem(
                        id = sub.aid,
                        name = partTitle,
                        artist = sub.uploader.ifBlank { "Bilibili" },
                        album = moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum(
                            cid = p.cid,
                            bvid = sub.bvid,
                            videoTitle = sub.title,
                            resolvedRootCid = null,
                        ),
                        albumId = sub.aid,
                        durationMs = p.durationSec.toLong() * 1000L,
                        coverUrl = sub.coverUrl.ifBlank { null },
                        channelId = "bilibili",
                        audioId = sub.aid.toString(),
                        subAudioId = p.cid.toString(),
                        mediaUri = "bilibili:${sub.bvid}?cid=${p.cid}",
                    )
                    // Include user-confirmed AI review edits for this specific recording only.
                    val rawRec = runCatching { rt.recognize(basicSource(song), baseUrl(context), false) }.getOrNull()
                    val reviewed = if (rawRec != null) runCatching { rt.reviews.apply(rawRec, dict) }.getOrNull() else null
                    val reviewText = if (reviewed != null) {
                        (reviewed.performers.map { it.name } + reviewed.composers.map { it.name } + reviewed.works.map { it.name })
                            .joinToString(" ")
                    } else ""
                    val hay = CatalogKeys.normalize("$partTitle ${sub.title} ${sub.uploader} $reviewText")
                    val origMatch = CatalogKeys.normalize(trimmed).let { it.length >= 2 && hay.contains(it) }
                    val tokenMatch = tokens.isNotEmpty() && tokens.all { hay.contains(it) }
                    val semanticMatch = keyGroups.size >= 2 && keyGroups.drop(1).all { g -> g.any { hay.contains(it) } }
                    if (origMatch || tokenMatch || semanticMatch) {
                        hits += moe.ouom.neriplayer.ui.viewmodel.tab.LocalPartHit(
                            song = song,
                            bvid = sub.bvid,
                            cid = p.cid,
                            page = if (p.page > 0) p.page else 1,
                            parentTitle = sub.title,
                            reviewText = reviewText,
                        )
                        if (hits.size >= limit) return@withContext hits
                    }
                }
            }
            hits
        } catch (_: android.database.SQLException) {
            emptyList()
        }
    }

    internal suspend fun review(context: Context) = withContext(Dispatchers.IO) {
        val store = runtime(context).reviews
        val version = store.revision
        if (MovDemoStub.enabled) {
            val records = MovDemoStub.reviewRecords(context)
            val dictionary = runtime(context).dictionary()
            return@withContext reviewBatch(records.map { store.apply(it, dictionary) }, version) to store.canUndo
        }
        val repo = moe.ouom.neriplayer.core.di.AppContainer.playbackStatsRepo
        val songs = moe.ouom.neriplayer.core.classical.listening.listeningSources(
            repo.statsFlow.value, repo.dailyStatsFlow.value,
        ).toSortedMap()
        reviewBatch(songs.values.map { recognizeListening(context, it) }, version) to store.canUndo
    }

    internal suspend fun preview(context: Context, batch: ReviewBatch, reply: String) =
        withContext(Dispatchers.IO) { reviewPreview(batch, reply, runtime(context).dictionary()) }

    internal suspend fun submit(context: Context, batch: ReviewBatch, rows: List<ReviewChange>?, undo: Boolean) =
        withContext(Dispatchers.IO) {
            val store = runtime(context).reviews
            if (undo) store.undo(batch.revision) else store.save(batch, requireNotNull(rows))
            evidenceGenFlow.update { it + 1L }
        }

    suspend fun countMissingBiliEvidence(context: Context, songs: Iterable<SongItem>): Int =
        withContext(Dispatchers.IO) {
            if (!enabled) return@withContext 0
            try {
                val catalog = runtime(context)
                songs.asSequence()
                    .mapNotNull { it.backfillTargetOrNull() }
                    .distinctBy { it.cacheKey }
                    .count { !catalog.hasFreshBiliEvidence(it.cacheKey) }
            } catch (_: android.database.SQLException) {
                0
            }
        }

    /**
     * Explicit user-initiated evidence backfill. No startup task or periodic work calls this.
     * Returns the number of newly persisted videos. Existing listening surfaces refresh reactively.
     */
    suspend fun backfillBiliEvidence(
        context: Context,
        songs: Iterable<SongItem>,
        client: BiliClient,
        limit: Int = 200,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        if (!enabled || limit <= 0) return@withContext 0
        backfillMutex.withLock {
            val catalog = runtime(context)
            val missing = songs.asSequence()
                .mapNotNull { it.backfillTargetOrNull() }
                .distinctBy { it.cacheKey }
                .filterNot { catalog.hasFreshBiliEvidence(it.cacheKey) }
                .take(limit.coerceAtMost(300))
                .toList()
            if (missing.isEmpty()) return@withLock 0
            var saved = 0
            var dirtySinceEmit = false
            onProgress(0, missing.size)
            for ((index, target) in missing.withIndex()) {
                if (index > 0) delay(250)
                try {
                    val info = when (target) {
                        is BackfillTarget.ByBvid -> client.getVideoBasicInfoByBvid(target.bvid)
                        is BackfillTarget.ByAid -> client.getVideoBasicInfoByAvid(target.aid)
                    }
                    if (info.bvid.isNotBlank() && info.aid > 0L) {
                        if (catalog.remember(info)) {
                            dirtySinceEmit = true
                        }
                        saved++
                        if (saved % 5 == 0 && dirtySinceEmit) {
                            evidenceGenFlow.update { it + 1L }
                            dirtySinceEmit = false
                        }
                    }
                } catch (e: CancellationException) {
                    if (dirtySinceEmit) evidenceGenFlow.update { it + 1L }
                    throw e
                } catch (_: Exception) {
                    // An unavailable video does not abort the remaining explicit requests.
                }
                onProgress(index + 1, missing.size)
            }
            if (dirtySinceEmit) {
                evidenceGenFlow.update { it + 1L }
            }
            saved
        }
    }

    internal suspend fun cachedSingleBiliTitle(context: Context, groupId: String, cid: Long?): String? =
        withContext(Dispatchers.IO) {
            try {
                runtime(context).readRawBiliEvidence(groupId)?.singleBiliTitle(cid?.toString())
            } catch (_: android.database.SQLException) {
                null
            }
        }

    internal suspend fun readCachedBiliSubmission(
        context: Context,
        groupId: String,
    ): CachedBiliSubmission? =
        withContext(Dispatchers.IO) {
            if (!enabled) return@withContext null
            try {
                runtime(context).readCachedSubmission(groupId)
            } catch (_: android.database.SQLException) {
                null
            } catch (_: org.json.JSONException) {
                null
            }
        }

    internal suspend fun enrichSongWithBiliEvidence(
        context: Context,
        song: SongItem,
    ): SongItem =
        withContext(Dispatchers.IO) {
            if (!enabled) return@withContext song
            try {
                runtime(context).enrichSong(song)
            } catch (_: android.database.SQLException) {
                song
            } catch (_: org.json.JSONException) {
                song
            }
        }

    suspend fun buildSearchPlan(
        context: Context,
        rawQuery: String,
    ): ClassicalSearchPlan =
        withContext(Dispatchers.IO) {
            val dict = if (enabled) {
                runCatching { runtime(context).dictionary() }.getOrNull()
            } else null
            ClassicalSearchExpansion.buildPlan(rawQuery, dict)
        }

    suspend fun recognize(
        context: Context,
        song: SongItem,
        description: String = "",
        allowNetwork: Boolean = false,
    ): RecordingRecognition =
        withContext(Dispatchers.IO) {
            val base = basicSource(song, description)
            if (!enabled) return@withContext RecordingRecognition(ContentKind.UNKNOWN, base)
            // Sample before any evidence read, not after it: a racing update invalidates this run.
            val generation = listeningEvidenceGeneration()
            val rt = runtime(context)
            val singleTitle: String?
            val result = try {
                val raw = rt.readRawBiliEvidence(base.groupId)
                val cid = song.biliPlaybackCidOrNull()?.toString() ?: raw?.str("first")
                singleTitle = raw?.singleBiliTitle(cid)
                val source = if (raw == null) base else rt.source(base, raw, cid, singleTitle)
                rt.recognize(source, baseUrl(context), allowNetwork)
            } catch (_: android.database.SQLException) {
                return@withContext rt.fallback(base)
            } catch (_: org.json.JSONException) {
                return@withContext rt.fallback(base)
            }
            if (!allowNetwork && generation == listeningEvidenceGeneration()) {
                val effectiveRawTitle = if (singleTitle != null || song.biliCidOrNull() != null) {
                    result.source.partTitle.ifBlank { base.partTitle }
                } else {
                    base.partTitle
                }
                val display = ClassicalDisplayNormalizer.normalizeMatchingSource(
                    rawTitle = effectiveRawTitle,
                    recognition = result,
                )
                // The key also prevents an update during projection from leaking old evidence
                // into a new generation, even if an old computation finishes afterwards.
                if (generation == listeningEvidenceGeneration()) {
                    displayCache[DisplayKey(base, generation)] = display
                }
            }
            result
        }
}
