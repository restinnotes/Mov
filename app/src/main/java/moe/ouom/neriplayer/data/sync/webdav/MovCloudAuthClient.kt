package moe.ouom.neriplayer.data.sync.webdav

import android.os.Build
import moe.ouom.neriplayer.core.di.AppContainer
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress

const val MOV_CLOUD_USER_AGENT = "Mov-Sync/1.0 (Android)"

data class MovCloudAuthResult(
    val account: String,
    val displayName: String,
    val token: String,
    val serverUrl: String,
    val basePath: String,
    val keyId: String?
)

private const val MOV_CLOUD_CUSTOM_HOST = "sync.restinnotes.me"
private const val MOV_CLOUD_WORKERS_HOST = "mov-cloud-sync.restinnotes.workers.dev"

object MovCloudAuthClient {
    private val ipv4PreferredDns = Dns { hostname ->
        val all = Dns.SYSTEM.lookup(hostname)
        if (hostname.equals(MOV_CLOUD_CUSTOM_HOST, ignoreCase = true) ||
            hostname.equals(MOV_CLOUD_WORKERS_HOST, ignoreCase = true)
        ) {
            val v4 = all.filterIsInstance<Inet4Address>()
            val others = all.filter { it !is Inet4Address }
            if (v4.isNotEmpty()) v4 + others else all
        } else {
            all
        }
    }

    internal val client by lazy {
        AppContainer.sharedOkHttpClient.newBuilder()
            .followRedirects(false)
            .dns(ipv4PreferredDns)
            .addInterceptor { chain ->
                val original = chain.request()
                if (!original.url.host.equals(MOV_CLOUD_WORKERS_HOST, ignoreCase = true)) {
                    return@addInterceptor chain.proceed(original)
                }
                val customReq = original.newBuilder()
                    .url(original.url.newBuilder().host(MOV_CLOUD_CUSTOM_HOST).build())
                    .build()
                try {
                    chain.proceed(customReq)
                } catch (_: IOException) {
                    chain.proceed(original)
                }
            }
            .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun authenticate(
        isRegister: Boolean,
        username: String,
        password: String
    ): Result<MovCloudAuthResult> = runCatching {
        val endpoint = if (isRegister) "/v1/auth/register" else "/v1/auth/login"
        val deviceModel = runCatching { Build.MODEL?.trim() }.getOrNull().orEmpty()
        val deviceLabel = if (deviceModel.isNotBlank()) "Mov. Android ($deviceModel)" else "Mov. Android"
        val payload = JSONObject()
            .put("username", username.trim())
            .put("password", password)
            .put("deviceName", deviceLabel)
            .put("platform", "android")
            .toString()

        val request = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL$endpoint")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (_: IOException) {
            throw IOException("无法连接云同步服务，请检查网络或代理设置")
        }
        response.use { response ->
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
            val serverUrl = MOV_CLOUD_SERVER_URL
            val basePath = "dav"
            MovCloudAuthResult(
                account = account,
                displayName = displayName,
                token = token,
                serverUrl = serverUrl,
                basePath = basePath,
                keyId = if (obj.isNull("keyId")) null else obj.getString("keyId")
            )
        }
    }

    fun logout(serverUrl: String, username: String, token: String) {
        if (username.isBlank() || token.isBlank()) return
        runCatching {
            val base = canonicalSyncOrigin(serverUrl).takeIf { it == MOV_CLOUD_SERVER_URL } ?: return
            val request = Request.Builder()
                .url("$base/v1/auth/logout")
                .header("User-Agent", MOV_CLOUD_USER_AGENT)
                .header("Authorization", Credentials.basic(username, token))
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            client.newCall(request).execute().close()
        }
    }
}
