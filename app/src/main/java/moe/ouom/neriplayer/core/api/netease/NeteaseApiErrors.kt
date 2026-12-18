package moe.ouom.neriplayer.core.api.netease

import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/** 业务码不是 200 时抛出，避免把风控、限流当成“没有结果” */
open class NeteaseApiException(
    val code: Int,
    val serverMessage: String?
) : IOException(
    "NetEase API returned code=$code" + serverMessage?.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()
)

/** 网关按出口 IP 信誉拦截（典型是 -462 / -460） */
class NeteaseRiskControlException(
    code: Int,
    serverMessage: String?
) : NeteaseApiException(code, serverMessage)

/** 限流/验证业务码 */
class NeteaseThrottledException(
    code: Int,
    serverMessage: String?
) : NeteaseApiException(code, serverMessage)

private val NETEASE_RISK_CONTROL_CODES = setOf(-462, -461, -460, -449, -448, -447, -446, -445, -444)
private val NETEASE_THROTTLED_CODES = setOf(405, 406, 408, 415, 416)
private const val NETEASE_SUCCESS_CODE = 200
private const val NETEASE_WEB_SEARCH_LOGIN_REQUIRED_CODE = 50000005

fun neteaseApiFailureOrNull(root: JSONObject): NeteaseApiException? {
    if (!root.has("code")) return null
    val code = root.optInt("code", Int.MIN_VALUE)
    if (code == NETEASE_SUCCESS_CODE) return null
    val data = root.optJSONObject("data")
    val message = root.optNonBlankString("message")
        ?: root.optNonBlankString("msg")
        ?: data?.optNonBlankString("blockText")?.trim()
    return when (code) {
        in NETEASE_RISK_CONTROL_CODES -> NeteaseRiskControlException(code, message)
        in NETEASE_THROTTLED_CODES -> NeteaseThrottledException(code, message)
        else -> NeteaseApiException(code, message)
    }
}

@Throws(IOException::class)
fun decodeNeteaseAbroadSearchResponse(raw: String): String {
    val root = try {
        JSONObject(raw)
    } catch (_: JSONException) {
        return raw
    }
    if (neteaseApiFailureOrNull(root) != null) return raw
    val encrypted = root.opt("result") as? String ?: return raw
    if (!root.optBoolean("abroad", false) && !encrypted.looksLikeHexPayload()) return raw
    val decrypted = NeteaseAbroadCipher.decryptSearchResult(encrypted)
    val result = try {
        JSONObject(decrypted)
    } catch (error: JSONException) {
        throw IOException("NetEase abroad search result is not a JSON object", error)
    }
    return root.put("result", result).toString()
}

internal fun isNeteaseWebSearchLoginRequired(response: String): Boolean = try {
    JSONObject(response).optInt("code") == NETEASE_WEB_SEARCH_LOGIN_REQUIRED_CODE
} catch (_: JSONException) {
    false
}

private fun String.looksLikeHexPayload(): Boolean =
    length >= 128 && length % 128 == 0 && all { Character.digit(it, 16) >= 0 }

private fun JSONObject.optNonBlankString(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf(String::isNotBlank)
