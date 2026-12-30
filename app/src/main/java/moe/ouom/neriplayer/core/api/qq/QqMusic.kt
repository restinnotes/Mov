package moe.ouom.neriplayer.core.api.qq

import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.player.model.PlaybackAudioInfo
import moe.ouom.neriplayer.core.player.model.PlaybackAudioSource
import moe.ouom.neriplayer.core.player.model.deriveCodecLabel
import moe.ouom.neriplayer.util.network.awaitResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal object QqMusic {
    private val lock = Mutex()
    private val accountChanges = MutableStateFlow(0)
    val accountRevision = accountChanges.asStateFlow()
    @Volatile
    private var entitlementCache: Triple<String, moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus, Long>? = null
    private const val ENTITLEMENT_TTL_MS = 10 * 60 * 1000L

    fun invalidateEntitlementCache() {
        entitlementCache = null
    }

    suspend fun vipEntitlement(force: Boolean = false): moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus =
        withContext(Dispatchers.IO) {
            val auth = runCatching { session() }.getOrElse {
                return@withContext moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.UNKNOWN
            } ?: run {
                entitlementCache = null
                return@withContext moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.ANONYMOUS
            }
            if (auth.optBoolean("expired")) {
                entitlementCache = null
                return@withContext moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.EXPIRED
            }
            val uin = auth.text("str_musicid")
            val now = System.currentTimeMillis()
            if (!force) {
                entitlementCache?.let { (cachedUin, status, at) ->
                    if (cachedUin == uin && now - at < ENTITLEMENT_TTL_MS) return@withContext status
                }
            }
            val status = try {
                val data = rpc("VipLogin.VipLoginInter", "vip_login_base", JSONObject(), auth)
                QqProtocol.parseVipEntitlement(data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                if (e.message == "qq_expired") moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.EXPIRED
                else moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.UNKNOWN
            } catch (_: Exception) {
                return@withContext moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.UNKNOWN
            }
            entitlementCache = Triple(uin, status, now)
            status
        }
    private val prefs by lazy {
        val app = AppContainer.applicationContext
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(app, "qq_session", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    private fun save(value: JSONObject?) {
        check(prefs.edit().putString("auth", value?.toString()).commit())
    }
    fun exportRawCredentialJson(): String? {
        val raw = prefs.getString("auth", null)?.takeIf { it.isNotBlank() } ?: return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return if (json.optBoolean("expired") || json.text("musickey").isBlank()) null else json.toString()
    }
    suspend fun setAccount(raw: String?): String = withContext(Dispatchers.IO) {
        val auth = raw?.let { QqProtocol.credential(it) }
        lock.withLock {
            if (auth != null) verify(auth)
            save(auth)
            entitlementCache = null
            accountChanges.value++
            auth?.text("str_musicid").orEmpty()
        }
    }

    private suspend fun rpc(module: String, method: String, params: JSONObject, auth: JSONObject? = null): JSONObject {
        val comm = qqJson("ct" to 19, "cv" to 2201, "format" to "json", "uin" to "0")
        val request = Request.Builder().header("Referer", "https://y.qq.com/").header("User-Agent","Mozilla/5.0")
        if (auth != null && !auth.optBoolean("expired")) {
            val id = auth.text("str_musicid")
            val key = auth.text("musickey")
            comm.put("uin", id).put("authst", key).put("tmeLoginType", auth.optInt("login_type"))
            request.header("Cookie","uin=$id; qqmusic_key=$key; qm_keyst=$key")
        }
        val body = qqJson("comm" to comm, "req_0" to qqJson("module" to module, "method" to method, "param" to params)).toString()
        val url = "https://u.y.qq.com/cgi-bin/musics.fcg?sign=${QqProtocol.sign(body)}&_=${System.currentTimeMillis()}"
        val call = request.url(url).post(body.toRequestBody("application/json".toMediaType())).build()
        return AppContainer.sharedOkHttpClient.newCall(call).awaitResponse { response ->
            check(response.isSuccessful)
            val root = JSONObject(response.body.string())
            val req = root.getJSONObject("req_0")
            if (auth != null && req.optInt("code") in setOf(1000,104400,104401)) error("qq_expired")
            check(root.getInt("code") == 0 && req.getInt("code") == 0) { "QQ $method (${req.optInt("code")})" }
            req.getJSONObject("data")
        }
    }

    private suspend fun session(rejected: JSONObject? = null): JSONObject? = withContext(Dispatchers.IO) {
        lock.withLock {
            val old = prefs.getString("auth", null)?.let(::JSONObject) ?: return@withLock null
            val age = System.currentTimeMillis() - old.optLong("saved")
            if (old.optBoolean("expired") || (rejected == null && age < 60 * 3600000L) ||
                (rejected != null && old.text("musickey") != rejected.text("musickey"))) return@withLock old
            if (old.text("refresh_key").isNotEmpty()) {
                try {
                    val result = rpc("music.login.LoginServer","Login",QqProtocol.refreshParams(old),old)
                    if (result.text("musickey").isNotEmpty()) {
                        val merged = JSONObject(old.toString())
                        result.keys().forEach { k -> if (result.text(k).isNotBlank()) merged.put(k, result.get(k)) }
                        val fresh = QqProtocol.credential(merged.toString())
                        if (fresh.text("str_musicid") == old.text("str_musicid")) {
                            save(fresh)
                            return@withLock fresh
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Keep the previous key on transient failures. */ }
            }
            if (rejected != null || age >= 72 * 3600000L) save(old.put("expired", true))
            old
        }
    }

    private suspend fun verify(auth: JSONObject) {
        val profile = rpc("music.UserInfo.userInfoServer", "GetLoginUserInfo", JSONObject(), auth)
        check(profile.optInt("code") == 0) { "qq_expired" }
        if (auth.text("encryptUin").isBlank()) {
            QqProtocol.profileUin(profile)?.let { auth.put("encryptUin", it) }
        }
    }

    private suspend fun checkedSession(): JSONObject? {
        val auth = session() ?: return null
        if (auth.optBoolean("expired")) return auth
        return try {
            verify(auth)
            auth
        } catch (e: IllegalStateException) {
            if (e.message == "qq_expired") session(auth) else throw e
        }
    }

    suspend fun account(): String = checkedSession()?.let { if (it.optBoolean("expired")) "expired" else it.text("str_musicid") }.orEmpty()

    suspend fun browse(kind: QqKind, query: String, page: Int): QqPage = withContext(Dispatchers.IO) {
        val data = if (kind == QqKind.MINE) {
            val auth = checkedSession()?.takeUnless { it.optBoolean("expired") } ?: error("qq_expired")
            val created = rpc("music.musicasset.PlaylistBaseRead", "GetPlaylistByUin", qqJson("uin" to auth.text("str_musicid")), auth)
            val lists = created.getJSONArray("v_playlist")
            val euin = auth.text("encryptUin")
            if (euin.isNotBlank()) {
                var offset = 0
                do {
                    val saved = rpc("music.musicasset.PlaylistFavRead", "CgiGetPlaylistFavInfo",
                        qqJson("uin" to euin, "offset" to offset, "size" to 50), auth)
                    val batch = saved.getJSONArray("v_list").objects()
                    batch.forEach { lists.put(it) }
                    offset += batch.size
                } while (batch.isNotEmpty() && saved.optInt("hasmore") == 1 && offset < 10000)
            }
            created
        } else {
            rpc("music.search.SearchCgiService", "DoSearchForQQMusicMobile", qqJson(
                "query" to query, "search_type" to kind.type, "page_num" to page, "num_per_page" to 20,
                "highlight" to false, "grp" to true, "searchid" to System.currentTimeMillis().toString()))
        }
        QqProtocol.page(data, kind, page)
    }

    suspend fun tracks(id: String, album: Boolean): List<QqTrack> = withContext(Dispatchers.IO) {
        val rows = mutableListOf<QqTrack>()
        var offset = 0
        val auth = if (album) null else session()
        while (true) {
            val data = if (album) {
                val param = qqJson("begin" to offset, "num" to 100)
                id.toLongOrNull()?.let { param.put("albumId", it) } ?: param.put("albumMid",id)
                rpc("music.musichallAlbum.AlbumSongList","GetAlbumSongList",param)
            } else {
                rpc("music.srfDissInfo.DissInfo","CgiGetDiss",qqJson("disstid" to id.toLong(),
                    "song_begin" to offset, "song_num" to 100, "orderlist" to true),auth)
            }
            val batch = data.getJSONArray(if (album) "songList" else "songlist")
            rows += batch.objects().mapNotNull { QqProtocol.track(if (album) it.getJSONObject("songInfo") else it) }
            offset += batch.length()
            if (offset >= data.optInt(if (album) "totalNum" else "total_song_num") && !data.optBoolean("hasmore")) break
            check(batch.length() > 0 && offset < 100000)
        }
        if (album) QqProtocol.orderedAlbum(rows) else rows
    }

    suspend fun singerSongs(singerMid: String, page: Int, pageSize: Int = 40): QqPage = withContext(Dispatchers.IO) {
        val begin = ((page - 1).coerceAtLeast(0)) * pageSize
        val data = rpc(
            "music.musichallSong.SongListInter",
            "GetSingerSongList",
            qqJson("singerMid" to singerMid, "begin" to begin, "num" to pageSize, "order" to 1)
        )
        val batch = data.optJSONArray("songList")?.objects().orEmpty()
        val tracks = batch.mapNotNull { it.optJSONObject("songInfo")?.let(QqProtocol::track) }
        val total = data.optInt("totalNum")
        QqPage(tracks = tracks, more = batch.isNotEmpty() && begin + batch.size < total)
    }

    suspend fun singerAlbums(singerMid: String, page: Int, pageSize: Int = 30): QqPage = withContext(Dispatchers.IO) {
        val begin = ((page - 1).coerceAtLeast(0)) * pageSize
        val data = rpc(
            "music.musichallAlbum.AlbumListServer",
            "GetAlbumList",
            qqJson("singerMid" to singerMid, "begin" to begin, "num" to pageSize, "order" to 0)
        )
        QqProtocol.singerAlbumPage(data, begin)
    }

    suspend fun resolveSingers(songMid: String): List<QqSingerRef> = withContext(Dispatchers.IO) {
        val info = rpc("music.pf_song_detail_svr", "get_song_detail_yqq", qqJson("song_mid" to songMid))
            .optJSONObject("track_info") ?: return@withContext emptyList()
        QqProtocol.track(info)?.singers.orEmpty()
    }

    data class Playback(val url: String?, val message: Int = R.string.qq_unavailable, val audio: PlaybackAudioInfo? = null)

    private fun audioInfo(filename: String): PlaybackAudioInfo {
        val (mime, kbps) = when (filename.take(4)) {
            "F000" -> "audio/flac" to null
            "M800" -> "audio/mpeg" to 320
            "M500" -> "audio/mpeg" to 128
            else -> "audio/mp4" to 96
        }
        val label = kbps?.let { "$it kbps" } ?: "FLAC"
        return PlaybackAudioInfo(PlaybackAudioSource.QQ, qualityKey = label, qualityLabel = label,
            codecLabel = deriveCodecLabel(mime), mimeType = mime, bitrateKbps = kbps)
    }

    suspend fun resolve(mid: String): Playback = withContext(Dispatchers.IO) {
        val info = rpc("music.pf_song_detail_svr","get_song_detail_yqq",qqJson("song_mid" to mid)).getJSONObject("track_info")
        val media = info.optJSONObject("file")?.text("media_mid").orEmpty().ifBlank { mid }
        var message = if (QqProtocol.track(info)?.song?.qqAccess == "vip") R.string.qq_vip else R.string.qq_unavailable
        var auth = session()
        for (attempt in 0..1) {
            val user = auth?.takeUnless { it.optBoolean("expired") }
            val names = buildList {
                if (user != null) {
                    add("F000$media.flac")
                    add("M800$media.mp3")
                }
                add("M500$media.mp3")
                add("C400$media.m4a")
            }
            val data = try {
                rpc("vkey.GetVkeyServer","CgiGetVkey",qqJson(
                "guid" to "10000", "songmid" to JSONArray(names.map { mid }),
                "songtype" to JSONArray(names.map { info.optInt("type") }), "filename" to JSONArray(names),
                "uin" to (user?.text("str_musicid") ?: "0"), "loginflag" to (if (user == null) 0 else 1),
                "platform" to "20"),user)
            } catch (e: IllegalStateException) {
                if (e.message != "qq_expired" || attempt != 0 || user == null) throw e
                auth = session(user)
                continue
            }
            val sip = data.optJSONArray("sip") ?: JSONArray()
            val base = (0 until sip.length()).map { sip.optString(it) }.firstOrNull { it.startsWith("https://") }
                ?: "https://dl.stream.qqmusic.qq.com/"
            val entries = data.getJSONArray("midurlinfo").objects().filter { it.text("songmid") == mid }
            for (name in names) for (item in entries) {
                if (item.optInt("pneed") == 1 || item.optInt("pneedbuy") == 1) message = R.string.qq_vip
                if (item.text("opi30surl").isNotEmpty() || item.text("purl").startsWith("RS02")) message = R.string.qq_preview
                QqProtocol.fullUrl(item,name,base)?.let { return@withContext Playback(it, audio = audioInfo(name)) }
            }
            if (attempt == 0 && user != null && entries.any { it.optInt("result") in setOf(1000,104400,104401) }) {
                auth = session(user)
            } else break
        }
        Playback(null, if (auth?.optBoolean("expired") == true) R.string.qq_expired else message)
    }

    private val songIdCache = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > 32
    }

    suspend fun resolveSongId(songMid: String): Long = withContext(Dispatchers.IO) {
        val mid = songMid.trim()
        require(mid.isNotEmpty()) {
            moe.ouom.neriplayer.data.sync.webdav.movLocaleText("无效的 QQ 音乐歌曲 MID", "Invalid QQ Music track MID")
        }
        lock.withLock { songIdCache[mid] }?.let { return@withContext it }
        val info = rpc("music.pf_song_detail_svr", "get_song_detail_yqq", qqJson("song_mid" to mid))
            .optJSONObject("track_info")
            ?: error(moe.ouom.neriplayer.data.sync.webdav.movLocaleText("未找到 QQ 音乐歌曲信息", "QQ Music track details not found"))
        val id = info.optLong("id", 0L)
        check(id > 0L) {
            moe.ouom.neriplayer.data.sync.webdav.movLocaleText("未获取到 QQ 音乐歌曲数字 ID", "Could not resolve numeric QQ Music track ID")
        }
        lock.withLock { songIdCache[mid] = id }
        id
    }

    suspend fun getSongComments(
        songMid: String,
        featured: Boolean,
        page: Int,
        pageSize: Int = 20,
        cursor: String = ""
    ): moe.ouom.neriplayer.core.classical.source.SourceCommentPage = withContext(Dispatchers.IO) {
        val songId = resolveSongId(songMid)
        if (featured) {
            val url = "https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg" +
                "?biztype=1&topid=$songId&cmd=8&pagenum=0&pagesize=25&domain=qq.com&ct=24&cv=10101010"
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val raw = AppContainer.sharedOkHttpClient.newCall(req).awaitResponse { response ->
                check(response.isSuccessful) {
                    moe.ouom.neriplayer.data.sync.webdav.movLocaleText(
                        "QQ 音乐热评请求失败 (${response.code})",
                        "Failed to load QQ Music top comments (${response.code})"
                    )
                }
                response.body.string()
            }
            moe.ouom.neriplayer.core.classical.source.parseQqH5HotCommentsPage(raw)
        } else {
            val data = rpc(
                "music.globalComment.CommentReadServer",
                "GetNewCommentList",
                qqJson(
                    "BizType" to 1,
                    "BizId" to songId.toString(),
                    "LastCommentSeqNo" to (if (page > 1) cursor else ""),
                    "PageSize" to pageSize.coerceIn(1, 30),
                    "PageNum" to (page - 1).coerceAtLeast(0),
                    "WithHot" to 0
                )
            )
            moe.ouom.neriplayer.core.classical.source.parseQqNewCommentsPage(data, page)
        }
    }

    suspend fun sendSongComment(
        songMid: String,
        message: String,
        rootCommentId: String? = null,
        parentCommentId: String? = null
    ): moe.ouom.neriplayer.core.api.bili.BiliClient.BiliRichComment = withContext(Dispatchers.IO) {
        val trimmed = message.trim()
        require(trimmed.isNotEmpty()) {
            moe.ouom.neriplayer.data.sync.webdav.movLocaleText("评论内容不能为空", "Comment cannot be empty")
        }
        val auth = checkedSession()?.takeUnless { it.optBoolean("expired") }
            ?: error(moe.ouom.neriplayer.core.classical.source.mapQqSendError(1000, ""))
        val songId = resolveSongId(songMid)
        val params = qqJson(
            "BizType" to 1,
            "BizId" to songId.toString(),
            "Content" to trimmed
        )
        if (!rootCommentId.isNullOrBlank()) params.put("RootCommentId", rootCommentId)
        if (!parentCommentId.isNullOrBlank()) params.put("ParentCommentId", parentCommentId)
        val data = try {
            rpc("music.globalComment.CommentWriteServer", "AddComment", params, auth)
        } catch (e: IllegalStateException) {
            val msg = e.message.orEmpty()
            if (msg == "qq_expired") {
                throw java.io.IOException(moe.ouom.neriplayer.core.classical.source.mapQqSendError(1000, ""))
            }
            val code = Regex("\\((\\d+)\\)").find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
            throw java.io.IOException(moe.ouom.neriplayer.core.classical.source.mapQqSendError(code, msg))
        }
        val newId = data.text("CmId").ifBlank { data.text("CommentId") }
            .ifBlank { "local-${System.currentTimeMillis()}" }
        moe.ouom.neriplayer.core.api.bili.BiliClient.BiliRichComment(
            rpid = newId,
            parent = parentCommentId ?: "0",
            root = rootCommentId ?: newId,
            userMid = 0L,
            userName = moe.ouom.neriplayer.data.sync.webdav.movLocaleText("我", "Me"),
            avatarUrl = "",
            message = trimmed,
            likeCount = 0L,
            replyCount = 0,
            ctimeSec = System.currentTimeMillis() / 1000L
        )
    }
}
