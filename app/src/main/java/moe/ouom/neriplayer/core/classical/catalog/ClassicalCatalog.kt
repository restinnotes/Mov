package moe.ouom.neriplayer.core.classical.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.net.HttpURLConnection
import java.net.URL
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

private class Runtime(private val app: Context) {
    val db = PrivateCatalogDb(app)
    val transport = StaticHttpsTransport()
    private val seedInfo by lazy {
        // Android AAPT2 decompresses and strips .gz from assets/, so package plain files (APK ZIP compresses them).
        val blob = asset("bootstrap.json")
        CatalogKeys.sha256(blob) to Bootstrap(blob, asset("bloom.bin"))
    }
    private val sources = Lru<String, JSONObject>(32)
    private val results = RecognitionIndex(db)
    @Volatile private var store: CatalogStore? = null

    private fun asset(name: String) =
        app.assets.open("classical/v1/" + name).use { it.readLimited(1_000_000) }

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
                .put("desc", info.desc.take(4096))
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
            parentTitle = raw.str("title") ?: base.parentTitle,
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
        fun version() = "title-rules-3|" + seedVersion + "|" + base + "|" + (s?.stamp() ?: "local")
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
