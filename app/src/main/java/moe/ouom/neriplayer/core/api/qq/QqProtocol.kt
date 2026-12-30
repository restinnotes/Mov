package moe.ouom.neriplayer.core.api.qq

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.platform.youtube.stableYouTubeMusicId
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

internal enum class QqKind(val type: Int, val field: String) {
    SONG(0, "item_song"), ALBUM(2, "item_album"), SINGER(1, "singer"), PLAYLIST(3, "item_songlist"), MINE(-1, "v_playlist")
}

internal data class QqCollection(
    val key: String, val id: String, val title: String, val artist: String,
    val cover: String, val year: String, val count: Int, val kind: QqKind = QqKind.ALBUM
)

internal data class QqSingerRef(val mid: String, val name: String)

internal data class QqTrack(
    val song: SongItem,
    val disc: Int,
    val number: Int,
    val date: String,
    val singers: List<QqSingerRef> = emptyList()
)
internal data class QqPage(
    val tracks: List<QqTrack> = emptyList(), val collections: List<QqCollection> = emptyList(),
    val more: Boolean = false
)

internal fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k).trim()
private fun JSONObject.clean(k: String) = text(k).replace("<em>", "").replace("</em>", "").replace("&amp;", "&")
internal fun qqJson(vararg fields: Pair<String, Any>) = JSONObject().apply { fields.forEach { put(it.first, it.second) } }

/** Only new, complete QQ Music sessions should trigger automatic sign-in. */
internal class QqWebLogin {
    private val seen = mutableSetOf<String>()

    fun candidate(home: String?, api: String?, manual: Boolean = false): String? {
        // Each host can see different cookies. Never mix an ID from one with a key from another.
        for (raw in listOfNotNull(home, api).distinct()) {
            val credential = try {
                QqProtocol.credential(raw)
            } catch (_: IllegalArgumentException) {
                continue
            }
            val key = credential.text("musickey")
            if (!seen.add(key) && !manual) continue
            return raw
        }
        return null
    }
}

internal object QqProtocol {
    private val mask = intArrayOf(89,39,179,150,218,82,58,252,177,52,186,123,120,64,242,133,143,161,121,179)

    fun sign(body: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(body.toByteArray())
        val hex = digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        fun part(vararg indices: Int) = indices.map { hex[it] }.joinToString("")
        val mixed = ByteArray(20) { (digest[it].toInt() xor mask[it]).toByte() }
        val middle = Base64.getEncoder().encodeToString(mixed).filter(Char::isLetterOrDigit)
        return ("zzc" + part(23,14,6,36,16,7,19) + middle + part(16,1,32,12,19,27,8,5)).lowercase()
    }

    fun credential(raw: String, now: Long = System.currentTimeMillis()): JSONObject {
        val input = if (raw.trimStart().startsWith("{")) JSONObject(raw) else JSONObject().apply {
            raw.split(';').filter { '=' in it }.forEach { put(it.substringBefore('=').trim(), it.substringAfter('=').trim()) }
        }
        fun first(vararg keys: String) = keys.map(input::text).firstOrNull { it.isNotEmpty() }.orEmpty()
        val id = first("musicid","str_musicid","wxuin","uin").trimStart('o','0')
        val key = first("musickey","qqmusic_key","qm_keyst","wxkey")
        require((id.toLongOrNull() ?: 0) > 0 && key.isNotBlank() && key.all { it.code in 33..126 && it != ';' })
        val type = first("login_type","tmeLoginType","loginType").toIntOrNull() ?: if (key.startsWith("W_X")) 1 else 2
        return qqJson("musicid" to id.toLong(), "str_musicid" to id, "musickey" to key, "saved" to now, "login_type" to type).apply {
            first("encryptUin","encrypt_uin","euin").takeIf { it.isNotBlank() }?.let { put("encryptUin",it) }
            first("expired_at","expired_in").toLongOrNull()?.let { put("expired_in", it) }
            for (k in listOf("openid","access_token","unionid","refresh_key","refresh_token")) {
                if (input.text(k).isNotBlank()) put(k, input.get(k))
            }
        }
    }

    fun refreshParams(auth: JSONObject) = JSONObject(auth.toString()).apply {
        remove("saved")
        remove("login_type")
        remove("expired")
        remove("encryptUin")
        if (auth.optInt("login_type") == 1) {
            remove("musicid")
            remove("access_token")
            remove("expired_in")
        } else {
            remove("str_musicid")
            remove("unionid")
        }
        put("loginMode", 2)
    }

    fun track(v: JSONObject): QqTrack? {
        val mid = v.text("mid").ifEmpty { return null }
        val album = v.optJSONObject("album") ?: JSONObject()
        val pay = v.optJSONObject("pay")
        val access = when {
            pay?.optInt("pay_play") == 1 || pay?.optInt("pay_month") == 1 -> "vip"
            v.optInt("fnote") == 4009 || v.optJSONObject("action")?.optInt("msgid") == 23 -> "unavailable"
            else -> null
        }
        val singerRefs = v.optJSONArray("singer")?.objects().orEmpty().mapNotNull { s ->
            val smid = s.text("mid")
            val sname = s.clean("name")
            if (smid.isNotEmpty() && sname.isNotEmpty()) QqSingerRef(smid, sname) else null
        }
        val song = SongItem(
            id = stableYouTubeMusicId("qq|$mid|"), channelId = "qq", audioId = mid,
            name = v.clean("name"), artist = v.optJSONArray("singer")?.objects().orEmpty().joinToString(" / ") { it.clean("name") },
            album = album.clean("name"), albumId = album.optLong("id"), durationMs = v.optLong("interval") * 1000,
            coverUrl = album.text("mid").takeIf { it.isNotEmpty() }?.let { "https://y.gtimg.cn/music/photo_new/T002R500x500M000$it.jpg" },
            qqAccess = access
        )
        return QqTrack(song, v.optInt("index_cd") + 1, v.optInt("index_album"), v.text("time_public"), singerRefs)
    }

    fun profileUin(profile: JSONObject): String? =
        listOfNotNull(profile, profile.optJSONObject("info"), profile.optJSONObject("userInfo"))
            .firstNotNullOfOrNull { user ->
                listOf("encryptUin", "encrypt_uin", "euin").firstNotNullOfOrNull { key ->
                    user.text(key).takeIf { it.isNotBlank() }
                }
            }

    fun parseVipEntitlement(data: JSONObject): moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus {
        val svip = data.optInt("svip", 0) == 1 || data.optBoolean("svip", false)
        if (svip) return moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.SVIP
        val identity = data.optJSONObject("identity")
            ?: return moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.UNKNOWN
        val vipKeys = listOf("vip", "HugeVip", "SuperGreenVip", "ExpVip", "GroupVipFlag")
        val isVip = vipKeys.any { k ->
            identity.optInt(k, 0) == 1 || identity.optBoolean(k, false)
        }
        if (isVip) return moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.VIP
        val explicitNonVip = listOf("vip", "HugeVip", "SuperGreenVip").any { k ->
            identity.has(k) && (identity.optInt(k, -1) == 0 || identity.opt(k) == false)
        }
        return if (explicitNonVip) {
            moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.NONE
        } else {
            moe.ouom.neriplayer.ui.viewmodel.tab.QqEntitlementStatus.UNKNOWN
        }
    }

    fun page(data: JSONObject, kind: QqKind, page: Int): QqPage {
        val meta = data.optJSONObject("meta")
        check((meta?.optInt("is_filter") ?: 0) >= 0)
        val values = (if (kind == QqKind.MINE) data else data.getJSONObject("body")).getJSONArray(kind.field).objects()
        val next = meta?.optInt("nextpage") ?: -1
        val more = next != -1 && values.isNotEmpty() && (values.size >= 20 || next > page)
        if (kind == QqKind.SONG) return QqPage(tracks = values.mapNotNull(::track), more = more)
        if (kind == QqKind.SINGER) {
            return QqPage(collections = values.mapNotNull { v ->
                val mid = v.text("singerMID")
                if (mid.isEmpty()) return@mapNotNull null
                val pic = v.text("singerPic").replaceFirst("http://", "https://")
                    .ifEmpty { "https://y.gtimg.cn/music/photo_new/T001R300x300M000$mid.jpg" }
                val songs = v.optInt("songNum")
                val albums = v.optInt("albumNum")
                val meta = listOfNotNull(
                    songs.takeIf { it > 0 }?.let {
                        moe.ouom.neriplayer.data.sync.webdav.movLocaleText("$it 首", "$it tracks")
                    },
                    albums.takeIf { it > 0 }?.let {
                        moe.ouom.neriplayer.data.sync.webdav.movLocaleText("$it 专辑", "$it albums")
                    }
                ).joinToString(" · ").ifEmpty { v.clean("subtitle") }
                QqCollection(
                    key = mid,
                    id = v.text("singerID"),
                    title = v.clean("singerName"),
                    artist = meta,
                    cover = pic,
                    year = "",
                    count = albums,
                    kind = QqKind.SINGER
                )
            }.distinctBy { it.key }, more = more)
        }
        val album = kind == QqKind.ALBUM
        val mine = kind == QqKind.MINE
        return QqPage(collections = values.mapNotNull { v ->
            if (mine) {
                fun alias(key: String, vararg keys: String) {
                    if (v.text(key).isBlank()) keys.firstOrNull { v.text(it).isNotEmpty() }?.let { v.put(key, v.get(it)) }
                }
                alias("tid", "dissid", "dissId")
                alias("title", "dirName", "name", "dissname")
                alias("picurl", "picUrl", "cover", "logo")
                alias("songnum", "songNum", "song_cnt")
                alias("nick", "nickname")
            }
            val id = v.text("id")
            val key = v.text(if (album) "albummid" else if (mine) "tid" else "dissid").ifEmpty { id }
            if (key.isEmpty() || key == "0") return@mapNotNull null
            QqCollection(key, id, v.clean(if (album) "name" else if (mine) "title" else "dissname"),
                v.clean(if (album) "singer" else if (mine) "nick" else "nickname"),
                v.text(if (album) "pic" else if (mine) "picurl" else "logo").replaceFirst("http://","https://"),
                v.text(if (album) "publish_date" else "createtime").take(4),
                v.optInt(if (album) "song_num" else "songnum"),
                kind = kind)
        }.distinctBy { it.key }, more = more)
    }

    fun singerAlbumPage(data: JSONObject, begin: Int): QqPage {
        val list = data.optJSONArray("albumList")?.objects().orEmpty()
        val total = data.optInt("total")
        val collections = list.mapNotNull { v ->
            val mid = v.text("albumMid")
            if (mid.isEmpty()) return@mapNotNull null
            QqCollection(
                key = mid,
                id = v.text("albumID"),
                title = v.clean("albumName"),
                artist = v.clean("singerName"),
                cover = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                year = v.text("publishDate").take(4),
                count = v.optInt("totalNum"),
                kind = QqKind.ALBUM
            )
        }
        return QqPage(collections = collections, more = list.isNotEmpty() && begin + list.size < total)
    }

    fun orderedAlbum(tracks: List<QqTrack>) = tracks.sortedWith(
        compareBy<QqTrack> { it.disc }.thenBy { if (it.number > 0) it.number else Int.MAX_VALUE }
    )

    fun fullUrl(item: JSONObject, expected: String, base: String): String? {
        val path = item.text("purl")
        if (item.optInt("result", -1) != 0 || item.optBoolean("is_preview") || item.optInt("is_preview") == 1 ||
            item.text("ekey").isNotEmpty() || path.isBlank() || "preview" in path || "trial" in path) return null
        val url = base.toHttpUrlOrNull()?.resolve(path) ?: return null
        if (!url.isHttps || !(url.host.endsWith(".qq.com") || url.host.endsWith(".qqmusic.com"))) return null
        return url.takeIf { it.pathSegments.last() == expected }?.toString()
    }
}
