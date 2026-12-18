package moe.ouom.neriplayer.core.classical.manuscript

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.parseBiliPartChapters
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

internal fun BiliClient.VideoBasicInfo.manuscriptSource() =
    ManuscriptSource(
        bvid,
        title,
        desc,
        pages.map { ManuscriptPart(it.page, it.cid, it.part, it.durationSec) },
    )

internal class NotPublic : IOException()

internal data class PublicPacket(val evidence: ManuscriptEvidence, val commentsAccessible: Boolean)

internal fun interface PublicFetch {
    suspend fun get(path: String, params: Map<String, String>): JSONObject
}

private val biliHttp =
    OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()
private val publicFetch = PublicFetch { path, params ->
    val url =
        ("https://api.bilibili.com/" + path)
            .toHttpUrl()
            .newBuilder()
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
    suspendCancellableCoroutine<JSONObject> { cont ->
        val call = biliHttp.newCall(Request.Builder().url(url).get().build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    cont.resumeWithException(NotPublic())

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val data =
                            response.use { r ->
                                if (!r.isSuccessful) throw NotPublic()
                                val stream = r.body.source()
                                if (stream.request(2_097_153L)) throw NotPublic()
                                val j = JSONObject(stream.readUtf8())
                                if (j.optInt("code", -1) != 0) throw NotPublic()
                                j.getJSONObject("data")
                            }
                        cont.resume(data)
                    } catch (_: Exception) {
                        cont.resumeWithException(NotPublic())
                    }
                }
            }
        )
    }
}

private suspend fun optionalData(block: suspend () -> JSONObject): JSONObject? =
    try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

/**
 * Never reuse the signed-in Bili client to decide what is public, even if its UI can open a private
 * BV.
 */
internal suspend fun publicEvidence(
    bv: String,
    preferredCid: Long?,
    range: IntRange?,
    comments: Boolean,
    pasted: String,
    fetch: PublicFetch = publicFetch,
): PublicPacket {
    val j = fetch.get("x/web-interface/view", mapOf("bvid" to bv))
    val aid = j.optLong("aid")
    if (j.optString("bvid") != bv || aid <= 0) throw NotPublic()
    val pages = j.optJSONArray("pages") ?: throw NotPublic()
    val descV2 = j.optJSONArray("desc_v2")
    val desc =
        if (descV2 != null && descV2.length() > 0)
            (0 until descV2.length())
                .mapNotNull { descV2.optJSONObject(it)?.optString("raw_text") }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        else j.optString("desc")
    val basic =
        ManuscriptSource(
            bv,
            j.getString("title"),
            desc,
            (0 until pages.length()).map { i ->
                val p = pages.getJSONObject(i)
                ManuscriptPart(
                    p.getInt("page"),
                    p.getLong("cid"),
                    p.optString("part"),
                    p.optInt("duration"),
                )
            },
        )
    collectEvidence(basic, range) // reject an oversized range before optional lookups
    val reply =
        if (comments)
            optionalData {
                fetch.get(
                    "x/v2/reply/main",
                    mapOf("type" to "1", "oid" to aid.toString(), "mode" to "3", "next" to "0"),
                )
            }
        else null
    val bodies =
        buildList {
                fun message(r: JSONObject?) {
                    r?.optJSONObject("content")
                        ?.optString("message")
                        ?.takeIf(String::isNotBlank)
                        ?.let { add(it) }
                }
                fun list(a: JSONArray?) {
                    if (a != null)
                        for (i in 0 until minOf(a.length(), 20)) message(a.optJSONObject(i))
                }
                message(reply?.optJSONObject("upper")?.optJSONObject("top"))
                list(reply?.optJSONArray("top_replies"))
                list(reply?.optJSONArray("replies"))
            }
            .distinct()
    // One current-part player lookup, not 200 lookups for a box. Official timelines still win per
    // CID at playback.
    val focus = basic.parts.singleOrNull { it.cid == preferredCid } ?: basic.parts.singleOrNull()
    val cues =
        focus
            ?.takeIf { range == null || it.page in range }
            ?.let { p ->
                optionalData {
                        fetch.get(
                            "x/player/v2",
                            mapOf("aid" to aid.toString(), "cid" to p.cid.toString()),
                        )
                    }
                    ?.let { data ->
                        runCatching {
                                parseBiliPartChapters(data, aid, p.cid, p.page).chapters.map {
                                    OfficialCue(p.cid, it.startSeconds.toInt(), it.label)
                                }
                            }
                            .getOrNull()
                    }
            }
            .orEmpty()
    return PublicPacket(
        collectEvidence(basic, range, bodies, pasted, cues),
        !comments || reply != null,
    )
}

/**
 * The same entry called by the Organize-once button. Fail before *any* public or model request
 * without explicit usable credentials; a saved edition is read separately, entirely offline.
 */
internal suspend fun organizePublicManuscript(
    config: ProviderConfig?,
    bv: String,
    cid: Long?,
    range: IntRange?,
    comments: Boolean,
    pasted: String,
    cache: DraftCache,
    completion: Completion = ManuscriptHttp(),
    fetch: PublicFetch = publicFetch,
): Pair<PublicPacket, Draft> {
    val conf = config?.takeIf { it.endpoint() != null } ?: throw ProviderFailure(0)
    val packet = publicEvidence(bv, cid, range, comments, pasted, fetch)
    return packet to organize(conf, packet.evidence, cache, completion)
}
