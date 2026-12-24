package moe.ouom.neriplayer.data.sync.webdav

import android.os.Build
import moe.ouom.neriplayer.core.di.AppContainer
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

const val MOV_CLOUD_SERVER_URL = "https://sync.restinnotes.me"
const val MOV_CLOUD_USER_AGENT = "Mov-Sync/1.0 (Android)"

data class MovCloudAuthResult(
    val account: String,
    val displayName: String,
    val token: String,
    val serverUrl: String,
    val basePath: String
)

object MovCloudAuthClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun authenticate(
        isRegister: Boolean,
        username: String,
        password: String
    ): Result<MovCloudAuthResult> = runCatching {
        val endpoint = if (isRegister) "/v1/auth/register" else "/v1/auth/login"
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        val payload = JSONObject()
            .put("username", username.trim())
            .put("password", password)
            .put("deviceName", "Mov. Android ($deviceName)")
            .toString()

        val request = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL$endpoint")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        AppContainer.sharedOkHttpClient.newCall(request).execute().use { response ->
            val rawBody = response.body.string()
            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (!response.isSuccessful) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "请求失败 (HTTP ${response.code})"
                throw IOException(msg)
            }
            val obj = json ?: throw IOException("服务器响应格式异常")
            val account = obj.optString("account").ifBlank {
                obj.optString("username").ifBlank { username.trim().lowercase() }
            }
            val displayName = obj.optString("username").ifBlank { account }
            val token = obj.optString("token").takeIf { it.isNotBlank() }
                ?: throw IOException("服务器未返回同步令牌")
            val serverUrl = obj.optString("serverUrl").ifBlank { MOV_CLOUD_SERVER_URL }
            val basePath = obj.optString("basePath").ifBlank { "dav" }
            MovCloudAuthResult(
                account = account,
                displayName = displayName,
                token = token,
                serverUrl = serverUrl,
                basePath = basePath
            )
        }
    }

    fun logout(serverUrl: String, username: String, token: String) {
        if (username.isBlank() || token.isBlank()) return
        runCatching {
            val base = serverUrl.trim().trimEnd('/').ifBlank { MOV_CLOUD_SERVER_URL }
            val request = Request.Builder()
                .url("$base/v1/auth/logout")
                .header("User-Agent", MOV_CLOUD_USER_AGENT)
                .header("Authorization", Credentials.basic(username, token))
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            AppContainer.sharedOkHttpClient.newCall(request).execute().close()
        }
    }
}
