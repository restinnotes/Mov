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
    val keyId: String?,
    val authMode: String = "legacy",
    val recoveryCode: String? = null
)

private const val MOV_CLOUD_CUSTOM_HOST = "sync.restinnotes.me"
private const val MOV_CLOUD_WORKERS_HOST = "mov-cloud-sync.restinnotes.workers.dev"
private const val MOV_UPDATE_CUSTOM_HOST = "mov.restinnotes.me"

object MovCloudAuthClient {
    private val ipv4PreferredDns = Dns { hostname ->
        val all = Dns.SYSTEM.lookup(hostname)
        if (hostname.equals(MOV_CLOUD_CUSTOM_HOST, ignoreCase = true) ||
            hostname.equals(MOV_CLOUD_WORKERS_HOST, ignoreCase = true) ||
            hostname.equals(MOV_UPDATE_CUSTOM_HOST, ignoreCase = true)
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

    private fun postJson(endpoint: String, payload: JSONObject, bearerOrBasicAuth: String? = null): JSONObject {
        val builder = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL$endpoint")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .post(payload.toString().toRequestBody(jsonMediaType))
        if (!bearerOrBasicAuth.isNullOrBlank()) {
            builder.header("Authorization", bearerOrBasicAuth)
        }
        val response = try {
            client.newCall(builder.build()).execute()
        } catch (_: IOException) {
            throw IOException(movLocaleText("无法连接云同步服务，请检查网络或代理设置", "Unable to reach cloud sync service; check your network or proxy settings"))
        }
        return response.use { res ->
            val rawBody = res.body.string()
            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (!res.isSuccessful) {
                if (res.code == 404 && endpoint == "/v1/auth/upgrade-e2ee") {
                    throw IOException(
                        movLocaleText(
                            "云同步服务端暂未支持在线开启加密，请等待服务端更新后再试",
                            "Cloud sync server does not support online encryption upgrade yet. Please try again after server update."
                        )
                    )
                }
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: movLocaleText("请求失败 (HTTP ${res.code})", "Request failed (HTTP ${res.code})")
                throw IOException(msg)
            }
            json ?: throw IOException(movLocaleText("服务器响应格式异常", "Unexpected server response format"))
        }
    }

    fun authenticate(
        isRegister: Boolean,
        username: String,
        password: String,
        encrypt: Boolean = true,
        existingRecoveryCode: String? = null
    ): Result<MovCloudAuthResult> = runCatching {
        val trimmedUser = username.trim()
        val normalizedUser = trimmedUser.lowercase()
        val deviceModel = runCatching { Build.MODEL?.trim() }.getOrNull().orEmpty()
        val deviceLabel = if (deviceModel.isNotBlank()) "Mov. Android ($deviceModel)" else "Mov. Android"

        if (isRegister) {
            if (!encrypt) {
                val payload = JSONObject()
                    .put("username", trimmedUser)
                    .put("password", password)
                    .put("deviceName", deviceLabel)
                    .put("platform", "android")
                val obj = postJson("/v1/auth/register", payload)
                return@runCatching parseAuthResult(obj, trimmedUser, "legacy", null)
            }

            MovPasswordE2ee.validatePasswordForE2ee(trimmedUser, password)?.let { throw IOException(it) }
            val kdfParams = MovKdfParams()
            val kdfSalt = MovPasswordE2ee.randomKdfSaltHex()
            val dekHex = existingRecoveryCode?.let(MovEnvelope::normalize)?.takeIf { it.isNotBlank() }
                ?: MovEnvelope.generate()
            val dekKeyId = MovEnvelope.keyId(dekHex)
            val derived = MovPasswordE2ee.deriveKeys(normalizedUser, password, kdfSalt, kdfParams)
            val wrappedDek = try {
                MovPasswordE2ee.wrapDek(normalizedUser, derived.encKey, dekHex)
            } finally {
                derived.clear()
            }
            val payload = JSONObject()
                .put("username", trimmedUser)
                .put("authMode", MovPasswordE2ee.AUTH_MODE)
                .put("authKey", derived.authKeyHex)
                .put("kdfAlg", MovPasswordE2ee.KDF_ALG)
                .put(
                    "kdfParams",
                    JSONObject()
                        .put("m", kdfParams.m)
                        .put("t", kdfParams.t)
                        .put("p", kdfParams.p)
                )
                .put("kdfSalt", kdfSalt)
                .put("dekKeyId", dekKeyId)
                .put("wrappedDek", wrappedDek)
                .put("deviceName", deviceLabel)
                .put("platform", "android")
            val obj = postJson("/v1/auth/register", payload)
            return@runCatching parseAuthResult(obj, trimmedUser, MovPasswordE2ee.AUTH_MODE, dekHex)
        }

        // Login: query prelogin first to choose e2ee-v2 vs legacy seamlessly.
        val pre = postJson("/v1/auth/prelogin", JSONObject().put("username", trimmedUser))
        val preMode = pre.optString("authMode", "legacy")
        if (preMode == MovPasswordE2ee.AUTH_MODE) {
            val kdfAlg = pre.optString("kdfAlg", "")
            if (kdfAlg != MovPasswordE2ee.KDF_ALG) {
                throw IOException(movLocaleText("不支持的密钥派生算法，请升级 Mov.", "Unsupported key derivation algorithm; please update Mov."))
            }
            val paramsObj = pre.optJSONObject("kdfParams") ?: throw IOException(movLocaleText("服务器返回的密钥派生参数无效", "Invalid key derivation parameters from server"))
            val kdfParams = MovPasswordE2ee.validateKdfParams(
                MovKdfParams(
                    m = paramsObj.optInt("m", 0),
                    t = paramsObj.optInt("t", 0),
                    p = paramsObj.optInt("p", 0)
                )
            )
            val kdfSalt = pre.optString("kdfSalt", "").takeIf { it.length == 32 }
                ?: throw IOException(movLocaleText("服务器返回的密钥盐值无效", "Invalid key salt from server"))
            val derived = MovPasswordE2ee.deriveKeys(normalizedUser, password, kdfSalt, kdfParams)
            val obj = try {
                val payload = JSONObject()
                    .put("username", trimmedUser)
                    .put("authKey", derived.authKeyHex)
                    .put("deviceName", deviceLabel)
                    .put("platform", "android")
                postJson("/v1/auth/login", payload)
            } catch (e: Throwable) {
                derived.clear()
                throw e
            }
            val account = obj.optString("account").ifBlank { normalizedUser }
            val dekKeyId = obj.optString("dekKeyId", "").takeIf { it.length == 64 }
                ?: run { derived.clear(); throw IOException(movLocaleText("服务器未返回数据密钥指纹", "Server did not return a data key fingerprint")) }
            val wrappedDek = obj.optString("wrappedDek", "").takeIf { it.isNotBlank() }
                ?: run { derived.clear(); throw IOException(movLocaleText("服务器未返回数据密钥", "Server did not return a data key")) }
            val snapshotKeyId = if (obj.isNull("keyId")) null else obj.getString("keyId")
            if (snapshotKeyId != null && !snapshotKeyId.equals(dekKeyId, ignoreCase = true)) {
                derived.clear()
                throw IOException(movLocaleText("云端数据密钥与加密快照指纹不一致，已停止登录", "Cloud data key does not match encrypted snapshot fingerprint; sign-in stopped"))
            }
            val dekHex = try {
                MovPasswordE2ee.unwrapDek(account, derived.encKey, wrappedDek, dekKeyId)
            } finally {
                derived.clear()
            }
            return@runCatching parseAuthResult(obj, trimmedUser, MovPasswordE2ee.AUTH_MODE, dekHex)
        }

        val payload = JSONObject()
            .put("username", trimmedUser)
            .put("password", password)
            .put("deviceName", deviceLabel)
            .put("platform", "android")
        val obj = postJson("/v1/auth/login", payload)
        parseAuthResult(obj, trimmedUser, "legacy", null)
    }

    private fun fetchMeKeyInfo(username: String, token: String): Pair<String?, String?> {
        val req = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL/v1/auth/me")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .header("Authorization", Credentials.basic(username, token))
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null to null
                val obj = JSONObject(res.body.string())
                val keyId = obj.optString("keyId").takeIf { it.length == 64 }
                val credKeyId = obj.optString("credKeyId").takeIf { it.length == 64 }
                keyId to credKeyId
            }
        }.getOrDefault(null to null)
    }

    private fun clearStaleCloudCredentialVault(token: String): Boolean {
        val req = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL/v1/credentials")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        return runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    fun upgradeToE2ee(
        username: String,
        token: String,
        currentPassword: String,
        existingDekHex: String?,
        legacyCredDekHex: String? = null
    ): Result<String> = runCatching {
        val normalizedUser = username.trim().lowercase()
        MovPasswordE2ee.validatePasswordForE2ee(normalizedUser, currentPassword)?.let { throw IOException(it) }
        val (remoteKeyId, remoteCredKeyId) = fetchMeKeyInfo(normalizedUser, token)
        val normalizedExisting = existingDekHex?.let(MovEnvelope::normalize)?.takeIf { it.isNotBlank() }
        val normalizedLegacyCred = legacyCredDekHex?.let(MovEnvelope::normalize)?.takeIf { it.isNotBlank() }
        val reusableLegacyCred = normalizedLegacyCred?.takeIf { credHex ->
            remoteKeyId == null && (remoteCredKeyId == null || runCatching { MovEnvelope.keyId(credHex) == remoteCredKeyId }.getOrDefault(false))
        }
        val dekHex = normalizedExisting ?: reusableLegacyCred ?: MovEnvelope.generate()
        val dekKeyId = MovEnvelope.keyId(dekHex)
        val needsStaleCredReset = remoteKeyId == null && remoteCredKeyId != null && dekKeyId != remoteCredKeyId
        val kdfParams = MovKdfParams()
        val kdfSalt = MovPasswordE2ee.randomKdfSaltHex()
        val derived = MovPasswordE2ee.deriveKeys(normalizedUser, currentPassword, kdfSalt, kdfParams)
        val wrappedDek = try {
            MovPasswordE2ee.wrapDek(normalizedUser, derived.encKey, dekHex)
        } finally {
            derived.clear()
        }
        val payload = JSONObject()
            .put("currentPassword", currentPassword)
            .put("authKey", derived.authKeyHex)
            .put("kdfAlg", MovPasswordE2ee.KDF_ALG)
            .put(
                "kdfParams",
                JSONObject()
                    .put("m", kdfParams.m)
                    .put("t", kdfParams.t)
                    .put("p", kdfParams.p)
            )
            .put("kdfSalt", kdfSalt)
            .put("dekKeyId", dekKeyId)
            .put("wrappedDek", wrappedDek)
            .put("resetStaleCredentialVault", needsStaleCredReset)
        val authHeader = Credentials.basic(normalizedUser, token)
        try {
            postJson("/v1/auth/upgrade-e2ee", payload, authHeader)
        } catch (err: IOException) {
            if (needsStaleCredReset && err.message?.contains("凭据库") == true && clearStaleCloudCredentialVault(token)) {
                postJson("/v1/auth/upgrade-e2ee", payload, authHeader)
            } else {
                throw err
            }
        }
        dekHex
    }

    private fun parseAuthResult(
        obj: JSONObject,
        fallbackUser: String,
        fallbackAuthMode: String,
        recoveryCode: String?
    ): MovCloudAuthResult {
        val account = obj.optString("account").ifBlank {
            obj.optString("username").ifBlank { fallbackUser.trim().lowercase() }
        }
        val displayName = obj.optString("username").ifBlank { account }
        val token = obj.optString("token").takeIf { it.isNotBlank() }
            ?: throw IOException(movLocaleText("服务器未返回同步令牌", "Server did not return a sync token"))
        val keyId = if (obj.isNull("keyId")) null else obj.getString("keyId")
        val authMode = obj.optString("authMode", fallbackAuthMode).ifBlank { fallbackAuthMode }
        return MovCloudAuthResult(
            account = account,
            displayName = displayName,
            token = token,
            serverUrl = MOV_CLOUD_SERVER_URL,
            basePath = "dav",
            keyId = keyId,
            authMode = authMode,
            recoveryCode = recoveryCode
        )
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
