@file:Suppress("DEPRECATION")

package moe.ouom.neriplayer.data.sync.webdav

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.qq.QqMusic
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.data.auth.youtube.YouTubeAuthBundle
import moe.ouom.neriplayer.util.platform.LanguageManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.KeyPair
import java.util.Base64

enum class MovBoundProvider(val apiKey: String, val label: String) {
    BILIBILI("bilibili", "Bilibili"),
    NETEASE("netease", "NetEase"),
    QQ("qq", "QQ Music"),
    YOUTUBE("youtube", "YouTube Music");

    fun displayLabel(context: Context): String {
        val localized = LanguageManager.applyLanguage(context)
        return when (this) {
            BILIBILI -> localized.getString(R.string.platform_bilibili)
            NETEASE -> localized.getString(R.string.platform_netease)
            QQ -> localized.getString(R.string.qq_source)
            YOUTUBE -> "YouTube Music"
        }
    }

    companion object {
        fun fromApiKey(raw: String): MovBoundProvider? = entries.firstOrNull { it.apiKey == raw }
    }
}

data class MovCloudProviderMeta(
    val provider: MovBoundProvider,
    val revision: Int,
    val etag: String,
    val updatedAt: Long,
    val updatedBy: String = "",
    val sealed: String? = null
)

data class MovCredentialVaultSnapshot(
    val keyId: String?,
    val requireDeviceApproval: Boolean,
    val currentDeviceTrusted: Boolean,
    val canReadSecrets: Boolean,
    val deviceCount: Int,
    val trustedDeviceCount: Int,
    val providers: Map<MovBoundProvider, MovCloudProviderMeta>
)

data class MovPendingDeviceApproval(
    val verifyCode: String,
    val publicKey: String,
    val createdAt: Long,
    val expiresAt: Long
)

data class MovAuthorizedDevice(
    val id: String,
    val deviceName: String,
    val platform: String,
    val createdAt: Long,
    val lastUsedAt: Long,
    val isCurrent: Boolean,
    val credTrusted: Boolean,
    val pendingApproval: MovPendingDeviceApproval?
)

data class MovDeviceApprovalRequestResult(
    val sessionId: String,
    val verifyCode: String,
    val expiresAt: Long,
    val keyId: String
)

data class MovDeviceApprovalStatus(
    val status: String,
    val verifyCode: String?,
    val expiresAt: Long,
    val currentDeviceTrusted: Boolean,
    val keyId: String?,
    val approverPublicKey: String?,
    val wrappedKey: String?
)

data class MovCredentialRestoreSummary(
    val restored: List<MovBoundProvider>,
    val skipped: List<MovBoundProvider>,
    val failed: Map<MovBoundProvider, String>
)

class MovCredentialVaultStore(private val context: Context) {
    private val prefs: SharedPreferences = openEncryptedPrefs()

    private fun openEncryptedPrefs(): SharedPreferences {
        return runCatching { createPrefs() }.getOrElse { error ->
            NPLogger.w("MovAccountBinding", "Failed to open credential vault prefs, recreating.", error)
            runCatching { context.deleteSharedPreferences(PREFS_NAME) }
            createPrefs()
        }
    }

    private fun createPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun codeKey(account: String) = "cred_code_${account.trim().lowercase()}"
    private fun providerKey(account: String, provider: MovBoundProvider) =
        "provider_sync_${account.trim().lowercase()}_${provider.apiKey}"

    fun recoveryCode(account: String): String? {
        if (account.isBlank()) return null
        return prefs.getString(codeKey(account), null)?.takeIf { it.isNotBlank() }
    }

    fun saveRecoveryCode(account: String, code: String) {
        val normalized = MovEnvelope.normalize(code)
        MovEnvelope.keyId(normalized)
        prefs.edit(commit = true) { putString(codeKey(account), normalized) }
    }

    fun clearRecoveryCode(account: String) {
        if (account.isBlank()) return
        prefs.edit(commit = true) { remove(codeKey(account)) }
    }

    fun isSyncEnabled(account: String): Boolean {
        if (account.isBlank()) return false
        return prefs.getBoolean("sync_enabled_${account.trim().lowercase()}", false)
    }

    fun setSyncEnabled(account: String, enabled: Boolean) {
        if (account.isBlank()) return
        prefs.edit { putBoolean("sync_enabled_${account.trim().lowercase()}", enabled) }
    }

    fun isAutoRestoreEnabled(account: String): Boolean {
        if (account.isBlank()) return true
        return prefs.getBoolean("auto_restore_${account.trim().lowercase()}", true)
    }

    fun setAutoRestoreEnabled(account: String, enabled: Boolean) {
        if (account.isBlank()) return
        prefs.edit { putBoolean("auto_restore_${account.trim().lowercase()}", enabled) }
    }

    fun isAutoRefreshEnabled(account: String): Boolean {
        if (account.isBlank()) return true
        return prefs.getBoolean("auto_refresh_${account.trim().lowercase()}", true)
    }

    fun setAutoRefreshEnabled(account: String, enabled: Boolean) {
        if (account.isBlank()) return
        prefs.edit { putBoolean("auto_refresh_${account.trim().lowercase()}", enabled) }
    }

    fun isProviderEnabled(account: String, provider: MovBoundProvider): Boolean {
        if (account.isBlank()) return false
        val defaultEnabled = provider != MovBoundProvider.YOUTUBE
        return prefs.getBoolean(providerKey(account, provider), defaultEnabled)
    }

    fun setProviderEnabled(account: String, provider: MovBoundProvider, enabled: Boolean) {
        if (account.isBlank()) return
        prefs.edit { putBoolean(providerKey(account, provider), enabled) }
    }

    fun clearAccountState(account: String) {
        if (account.isBlank()) return
        val lower = account.trim().lowercase()
        prefs.edit(commit = true) {
            remove(codeKey(lower))
            remove("sync_enabled_$lower")
            MovBoundProvider.entries.forEach { remove(providerKey(lower, it)) }
        }
    }

    companion object {
        private const val PREFS_NAME = "mov_credential_vault_prefs"
    }
}

object MovAccountBindingClient {
    private const val CREDENTIAL_PURPOSE = "credentials"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client by lazy { MovCloudAuthClient.client }

    @Volatile
    private var pendingApprovalKeyPair: KeyPair? = null

    private fun authCredentials(context: Context): Pair<String, String>? {
        val storage = WebDavStorage(context.applicationContext)
        if (!storage.isConfigured() || storage.getServerUrl() != MOV_CLOUD_SERVER_URL) return null
        val account = storage.getUsername()?.trim()?.lowercase().orEmpty()
        val token = storage.getPassword()?.trim().orEmpty()
        if (account.isBlank() || token.isBlank()) return null
        return account to token
    }

    private fun executeJson(
        token: String,
        method: String,
        path: String,
        body: JSONObject? = null
    ): JSONObject {
        val builder = Request.Builder()
            .url("$MOV_CLOUD_SERVER_URL$path")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .header("Authorization", "Bearer $token")
        val requestBody = body?.toString()?.toRequestBody(jsonMediaType)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PUT" -> builder.put(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "PATCH" -> builder.patch(requestBody ?: "{}".toRequestBody(jsonMediaType))
            "DELETE" -> if (requestBody != null) builder.delete(requestBody) else builder.delete()
            else -> throw IllegalArgumentException("Unsupported method $method")
        }
        client.newCall(builder.build()).execute().use { response ->
            val raw = response.body.string()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (!response.isSuccessful) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: movLocaleText("请求失败 (HTTP ${response.code})", "Request failed (HTTP ${response.code})")
                throw IOException(msg)
            }
            return json ?: JSONObject()
        }
    }

    private fun localized(context: Context): Context = LanguageManager.applyLanguage(context.applicationContext)

    suspend fun fetchVaultSnapshot(context: Context): Result<MovCredentialVaultSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val lctx = localized(context)
            val (_, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
            val json = executeJson(token, "GET", "/v1/credentials")
            val providers = linkedMapOf<MovBoundProvider, MovCloudProviderMeta>()
            val arr = json.optJSONArray("providers")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val provider = MovBoundProvider.fromApiKey(item.optString("provider")) ?: continue
                    providers[provider] = MovCloudProviderMeta(
                        provider = provider,
                        revision = item.optInt("revision", 1),
                        etag = item.optString("etag", ""),
                        updatedAt = item.optLong("updatedAt", 0L),
                        updatedBy = item.optString("updatedBy", ""),
                        sealed = if (item.isNull("sealed")) null else item.optString("sealed").takeIf { it.isNotBlank() }
                    )
                }
            }
            MovCredentialVaultSnapshot(
                keyId = if (json.isNull("keyId")) null else json.optString("keyId").takeIf { it.isNotBlank() },
                requireDeviceApproval = json.optBoolean("requireDeviceApproval", true),
                currentDeviceTrusted = json.optBoolean("currentDeviceTrusted", false),
                canReadSecrets = json.optBoolean("canReadSecrets", false),
                deviceCount = json.optInt("deviceCount", 0),
                trustedDeviceCount = json.optInt("trustedDeviceCount", 0),
                providers = providers
            )
        }
    }

    fun masterRecoveryCode(context: Context): String? {
        return WebDavStorage(context.applicationContext).recoveryCode()?.takeIf { it.isNotBlank() }
    }

    fun resolveEffectiveRecoveryCode(
        context: Context,
        account: String,
        cloudKeyId: String? = null
    ): String? {
        val master = masterRecoveryCode(context)
        val legacy = MovCredentialVaultStore(context.applicationContext).recoveryCode(account)
        return if (cloudKeyId != null) {
            when {
                master != null && runCatching { MovEnvelope.keyId(master) == cloudKeyId }.getOrDefault(false) -> master
                legacy != null && runCatching { MovEnvelope.keyId(legacy) == cloudKeyId }.getOrDefault(false) -> legacy
                else -> null
            }
        } else {
            master ?: legacy
        }
    }

    suspend fun unlockWithRecoveryCode(
        context: Context,
        recoveryCodeInput: String = "",
        requireDeviceApproval: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val lctx = localized(context)
            val (account, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
            val trimmed = recoveryCodeInput.trim()
            val isCustom = trimmed.isNotEmpty()
            val normalized = if (isCustom) {
                MovEnvelope.normalize(trimmed)
            } else {
                masterRecoveryCode(context)?.let(MovEnvelope::normalize)
                    ?: throw IOException(lctx.getString(R.string.mov_bind_err_enable_e2ee_first))
            }
            val keyId = MovEnvelope.keyId(normalized)
            executeJson(
                token,
                "POST",
                "/v1/credentials/unlock",
                JSONObject()
                    .put("keyId", keyId)
                    .put("requireDeviceApproval", requireDeviceApproval)
            )
            val store = MovCredentialVaultStore(context.applicationContext)
            if (isCustom) {
                store.saveRecoveryCode(account, normalized)
            }
            store.setSyncEnabled(account, true)
            pendingApprovalKeyPair = null
            keyId
        }
    }

    suspend fun autoSyncWithMasterKey(
        context: Context,
        enableIfNoCloudVault: Boolean
    ): Result<Pair<List<MovBoundProvider>, List<MovBoundProvider>>> = withContext(Dispatchers.IO) {
        runCatching {
            val (account, token) = authCredentials(context) ?: return@runCatching (emptyList<MovBoundProvider>() to emptyList())
            val store = MovCredentialVaultStore(context.applicationContext)
            if (!store.isAutoRestoreEnabled(account)) {
                return@runCatching (emptyList<MovBoundProvider>() to emptyList())
            }
            val master = masterRecoveryCode(context) ?: return@runCatching (emptyList<MovBoundProvider>() to emptyList())
            val masterKeyId = MovEnvelope.keyId(master)
            val snapshot = fetchVaultSnapshot(context).getOrThrow()
            if (snapshot.keyId != null && snapshot.keyId != masterKeyId) {
                throw IOException(localized(context).getString(R.string.mov_bind_err_legacy_vault))
            }
            val hasAnyLocal = MovBoundProvider.entries.any { exportLocalCredentialPayload(it) != null }
            if (snapshot.keyId == null && (!enableIfNoCloudVault || !hasAnyLocal)) {
                return@runCatching (emptyList<MovBoundProvider>() to emptyList())
            }
            if (snapshot.keyId == null || !snapshot.currentDeviceTrusted) {
                executeJson(
                    token,
                    "POST",
                    "/v1/credentials/unlock",
                    JSONObject()
                        .put("keyId", masterKeyId)
                        .put("requireDeviceApproval", false)
                )
            }
            store.setSyncEnabled(account, true)
            val restored = if (snapshot.providers.isNotEmpty()) {
                restoreFromCloud(context, overwriteExisting = false).getOrNull()?.restored.orEmpty()
            } else {
                emptyList()
            }
            val uploaded = if (hasAnyLocal) {
                uploadEnabledProviders(context).getOrNull().orEmpty()
            } else {
                emptyList()
            }
            uploaded to restored
        }
    }

    suspend fun updateRequireDeviceApproval(context: Context, require: Boolean): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
                executeJson(
                    token,
                    "PATCH",
                    "/v1/credentials/settings",
                    JSONObject().put("requireDeviceApproval", require)
                )
                require
            }
        }

    suspend fun fetchDevices(context: Context): Result<List<MovAuthorizedDevice>> = withContext(Dispatchers.IO) {
        runCatching {
            val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
            val json = executeJson(token, "GET", "/v1/devices")
            val arr = json.optJSONArray("devices") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val pendingObj = obj.optJSONObject("pendingApproval")
                    val pending = pendingObj?.let {
                        val code = it.optString("verifyCode")
                        val pub = it.optString("publicKey")
                        if (code.isNotBlank() && pub.isNotBlank()) {
                            MovPendingDeviceApproval(
                                verifyCode = code,
                                publicKey = pub,
                                createdAt = it.optLong("createdAt", 0L),
                                expiresAt = it.optLong("expiresAt", 0L)
                            )
                        } else null
                    }
                    add(
                        MovAuthorizedDevice(
                            id = obj.optString("id"),
                            deviceName = obj.optString("deviceName", "Mov."),
                            platform = obj.optString("platform", "unknown"),
                            createdAt = obj.optLong("createdAt", 0L),
                            lastUsedAt = obj.optLong("lastUsedAt", 0L),
                            isCurrent = obj.optBoolean("isCurrent", false),
                            credTrusted = obj.optBoolean("credTrusted", false),
                            pendingApproval = pending
                        )
                    )
                }
            }
        }
    }

    suspend fun revokeDevice(context: Context, sessionId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
            val res = executeJson(token, "DELETE", "/v1/devices/$sessionId")
            res.optBoolean("revoked", false)
        }
    }

    suspend fun requestDeviceApproval(context: Context): Result<MovDeviceApprovalRequestResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
                val pair = MovEnvelope.generateEcdhKeyPair()
                pendingApprovalKeyPair = pair
                val pubBase64 = MovEnvelope.exportUncompressedPublicKey(pair.public)
                val res = executeJson(
                    token,
                    "POST",
                    "/v1/devices/approval-request",
                    JSONObject().put("publicKey", pubBase64)
                )
                MovDeviceApprovalRequestResult(
                    sessionId = res.optString("sessionId"),
                    verifyCode = res.optString("verifyCode"),
                    expiresAt = res.optLong("expiresAt", 0L),
                    keyId = res.optString("keyId")
                )
            }
        }

    suspend fun pollAndCompleteDeviceApproval(context: Context): Result<MovDeviceApprovalStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val lctx = localized(context)
                val (account, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
                val res = executeJson(token, "GET", "/v1/devices/approval-status")
                val status = MovDeviceApprovalStatus(
                    status = res.optString("status", "none"),
                    verifyCode = if (res.isNull("verifyCode")) null else res.optString("verifyCode"),
                    expiresAt = res.optLong("expiresAt", 0L),
                    currentDeviceTrusted = res.optBoolean("currentDeviceTrusted", false),
                    keyId = if (res.isNull("keyId")) null else res.optString("keyId"),
                    approverPublicKey = if (res.isNull("approverPublicKey")) null else res.optString("approverPublicKey"),
                    wrappedKey = if (res.isNull("wrappedKey")) null else res.optString("wrappedKey")
                )
                if (status.status == "approved" && !status.approverPublicKey.isNullOrBlank() && !status.wrappedKey.isNullOrBlank()) {
                    val pair = pendingApprovalKeyPair ?: throw IOException(lctx.getString(R.string.mov_bind_err_temp_key_reset))
                    val recovered = MovEnvelope.unwrapKeyFromApprover(
                        account = account,
                        privateKey = pair.private,
                        approverPublicKeyBase64 = status.approverPublicKey,
                        wrappedKeyBase64 = status.wrappedKey
                    )
                    if (!status.keyId.isNullOrBlank() && MovEnvelope.keyId(recovered) != status.keyId) {
                        throw MovKeyException()
                    }
                    val store = MovCredentialVaultStore(context.applicationContext)
                    store.saveRecoveryCode(account, recovered)
                    store.setSyncEnabled(account, true)
                    pendingApprovalKeyPair = null
                    runCatching { executeJson(token, "POST", "/v1/devices/approval-ack") }
                }
                status
            }
        }

    suspend fun approvePendingDevice(
        context: Context,
        device: MovAuthorizedDevice
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val lctx = localized(context)
            val (account, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
            val pending = device.pendingApproval ?: throw IOException(lctx.getString(R.string.mov_bind_err_no_pending_req))
            val store = MovCredentialVaultStore(context.applicationContext)
            val code = store.recoveryCode(account) ?: throw IOException(lctx.getString(R.string.mov_bind_err_no_local_code))
            val (approverPub, wrappedKey) = MovEnvelope.wrapKeyForDevice(account, code, pending.publicKey)
            executeJson(
                token,
                "POST",
                "/v1/devices/${device.id}/approve",
                JSONObject()
                    .put("approverPublicKey", approverPub)
                    .put("wrappedKey", wrappedKey)
            )
            Unit
        }
    }

    suspend fun rejectPendingDevice(context: Context, sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
            executeJson(
                token,
                "POST",
                "/v1/devices/$sessionId/approve",
                JSONObject().put("reject", true)
            )
            Unit
        }
    }

    internal fun exportLocalCredentialPayload(provider: MovBoundProvider): JSONObject? {
        val now = System.currentTimeMillis()
        val deviceModel = runCatching { Build.MODEL?.trim() }.getOrNull().orEmpty()
        val sourceDevice = if (deviceModel.isNotBlank()) "Mov. Android ($deviceModel)" else "Mov. Android"
        return when (provider) {
            MovBoundProvider.BILIBILI -> {
                val cookies = AppContainer.biliCookieRepo.getCookiesOnce()
                if (cookies["SESSDATA"].isNullOrBlank()) return null
                val health = AppContainer.biliCookieRepo.getAuthHealthOnce()
                JSONObject()
                    .put("v", 1)
                    .put("provider", provider.apiKey)
                    .put("updatedAt", now)
                    .put("savedAt", health.savedAt.takeIf { it > 0L } ?: now)
                    .put("sourceDevice", sourceDevice)
                    .put("accountLabel", cookies["DedeUserID"].orEmpty())
                    .put(
                        "payload",
                        JSONObject().put(
                            "cookies",
                            JSONObject().apply { cookies.forEach { (k, v) -> put(k, v) } }
                        ).put("savedAt", health.savedAt.takeIf { it > 0L } ?: now)
                    )
            }

            MovBoundProvider.NETEASE -> {
                val cookies = AppContainer.neteaseCookieRepo.getCookiesOnce()
                if (cookies["MUSIC_U"].isNullOrBlank()) return null
                val health = AppContainer.neteaseCookieRepo.getAuthHealthOnce()
                JSONObject()
                    .put("v", 1)
                    .put("provider", provider.apiKey)
                    .put("updatedAt", now)
                    .put("savedAt", health.savedAt.takeIf { it > 0L } ?: now)
                    .put("sourceDevice", sourceDevice)
                    .put("accountLabel", movLocaleText("网易云账号", "NetEase Account"))
                    .put(
                        "payload",
                        JSONObject().put(
                            "cookies",
                            JSONObject().apply { cookies.forEach { (k, v) -> put(k, v) } }
                        ).put("savedAt", health.savedAt.takeIf { it > 0L } ?: now)
                    )
            }

            MovBoundProvider.QQ -> {
                val rawStr = QqMusic.exportRawCredentialJson() ?: return null
                val rawObj = runCatching { JSONObject(rawStr) }.getOrNull() ?: return null
                val uin = rawObj.optString("str_musicid").ifBlank { rawObj.optString("musicid") }
                if (uin.isBlank() || rawObj.optString("musickey").isBlank()) return null
                JSONObject()
                    .put("v", 1)
                    .put("provider", provider.apiKey)
                    .put("updatedAt", now)
                    .put("savedAt", rawObj.optLong("saved", now))
                    .put("sourceDevice", sourceDevice)
                    .put("accountLabel", uin)
                    .put("payload", JSONObject().put("raw", rawObj))
            }

            MovBoundProvider.YOUTUBE -> {
                val bundle = AppContainer.youtubeAuthRepo.getAuthOnce().normalized()
                if (!bundle.hasEffectiveAuth()) return null
                val payload = JSONObject(bundle.toJson())
                JSONObject()
                    .put("v", 1)
                    .put("provider", provider.apiKey)
                    .put("updatedAt", now)
                    .put("savedAt", bundle.savedAt.takeIf { it > 0L } ?: now)
                    .put("sourceDevice", sourceDevice)
                    .put("accountLabel", "YouTube Music")
                    .put("payload", payload)
            }
        }
    }

    internal suspend fun importLocalCredentialPayload(provider: MovBoundProvider, envelope: JSONObject): Boolean {
        val payload = envelope.optJSONObject("payload") ?: return false
        return when (provider) {
            MovBoundProvider.BILIBILI -> {
                val cookiesObj = payload.optJSONObject("cookies") ?: return false
                val cookies = linkedMapOf<String, String>()
                val keys = cookiesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = cookiesObj.optString(k, "")
                    if (k.isNotBlank() && v.isNotBlank()) cookies[k] = v
                }
                if (cookies["SESSDATA"].isNullOrBlank()) return false
                val savedAt = payload.optLong("savedAt", envelope.optLong("savedAt", System.currentTimeMillis()))
                AppContainer.biliCookieRepo.saveCookies(cookies, savedAt = savedAt)
                AppContainer.biliCookieRepo.refreshHealth()
                true
            }

            MovBoundProvider.NETEASE -> {
                val cookiesObj = payload.optJSONObject("cookies") ?: return false
                val cookies = linkedMapOf<String, String>()
                val keys = cookiesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = cookiesObj.optString(k, "")
                    if (k.isNotBlank() && v.isNotBlank()) cookies[k] = v
                }
                if (cookies["MUSIC_U"].isNullOrBlank()) return false
                val savedAt = payload.optLong("savedAt", envelope.optLong("savedAt", System.currentTimeMillis()))
                val saved = AppContainer.neteaseCookieRepo.saveCookies(cookies, savedAt = savedAt)
                if (saved) AppContainer.neteaseCookieRepo.refreshHealth()
                saved
            }

            MovBoundProvider.QQ -> {
                val rawObj = payload.optJSONObject("raw") ?: return false
                val id = QqMusic.setAccount(rawObj.toString())
                id.isNotBlank()
            }

            MovBoundProvider.YOUTUBE -> {
                val bundle = YouTubeAuthBundle.fromJson(payload.toString())
                if (!bundle.hasEffectiveAuth()) return false
                AppContainer.youtubeAuthRepo.saveAuth(bundle)
                AppContainer.youtubeAuthRepo.refreshHealth()
                true
            }
        }
    }

    suspend fun uploadProvider(context: Context, provider: MovBoundProvider): Result<MovCloudProviderMeta> =
        withContext(Dispatchers.IO) {
            runCatching {
                val lctx = localized(context)
                val (account, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
                val snapshot = fetchVaultSnapshot(context).getOrThrow()
                val code = resolveEffectiveRecoveryCode(context, account, snapshot.keyId)
                    ?: throw IOException(lctx.getString(R.string.mov_bind_err_enable_e2ee_first))
                if (snapshot.keyId == null || !snapshot.currentDeviceTrusted) {
                    executeJson(
                        token,
                        "POST",
                        "/v1/credentials/unlock",
                        JSONObject()
                            .put("keyId", MovEnvelope.keyId(code))
                            .put("requireDeviceApproval", false)
                    )
                }
                val envelopeJson = exportLocalCredentialPayload(provider)
                    ?: throw IOException(lctx.getString(R.string.mov_bind_err_provider_not_logged_in, provider.displayLabel(lctx)))
                val sealedBytes = MovEnvelope.sealWithPurpose(
                    bytes = envelopeJson.toString().toByteArray(Charsets.UTF_8),
                    user = account,
                    code = code,
                    purpose = CREDENTIAL_PURPOSE
                )
                val sealedBase64 = Base64.getEncoder().encodeToString(sealedBytes)
                val res = executeJson(
                    token,
                    "PUT",
                    "/v1/credentials/${provider.apiKey}",
                    JSONObject().put("sealed", sealedBase64)
                )
                MovCloudProviderMeta(
                    provider = provider,
                    revision = res.optInt("revision", 1),
                    etag = res.optString("etag", ""),
                    updatedAt = res.optLong("updatedAt", System.currentTimeMillis()),
                    sealed = sealedBase64
                )
            }
        }

    suspend fun uploadEnabledProviders(context: Context): Result<List<MovBoundProvider>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (account, _) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
                val store = MovCredentialVaultStore(context.applicationContext)
                val uploaded = mutableListOf<MovBoundProvider>()
                for (provider in MovBoundProvider.entries) {
                    if (!store.isProviderEnabled(account, provider)) continue
                    if (exportLocalCredentialPayload(provider) == null) continue
                    uploadProvider(context, provider).getOrThrow()
                    uploaded += provider
                }
                uploaded
            }
        }

    suspend fun restoreFromCloud(
        context: Context,
        overwriteExisting: Boolean = false
    ): Result<MovCredentialRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val lctx = localized(context)
            val (account, token) = authCredentials(context) ?: throw IOException(lctx.getString(R.string.mov_bind_err_login_first))
            val store = MovCredentialVaultStore(context.applicationContext)
            var snapshot = fetchVaultSnapshot(context).getOrThrow()
            val code = resolveEffectiveRecoveryCode(context, account, snapshot.keyId)
                ?: throw IOException(lctx.getString(R.string.mov_bind_err_enter_master_code))
            if (!snapshot.canReadSecrets) {
                executeJson(
                    token,
                    "POST",
                    "/v1/credentials/unlock",
                    JSONObject()
                        .put("keyId", MovEnvelope.keyId(code))
                        .put("requireDeviceApproval", false)
                )
                snapshot = fetchVaultSnapshot(context).getOrThrow()
            }
            if (!snapshot.canReadSecrets) {
                throw IOException(lctx.getString(R.string.mov_bind_err_vault_not_unlocked))
            }
            val restored = mutableListOf<MovBoundProvider>()
            val skipped = mutableListOf<MovBoundProvider>()
            val failed = linkedMapOf<MovBoundProvider, String>()
            for ((provider, meta) in snapshot.providers) {
                if (!store.isProviderEnabled(account, provider)) {
                    skipped += provider
                    continue
                }
                if (!overwriteExisting && exportLocalCredentialPayload(provider) != null) {
                    skipped += provider
                    continue
                }
                val sealedStr = meta.sealed ?: continue
                runCatching {
                    val bytes = Base64.getDecoder().decode(sealedStr)
                    val plain = MovEnvelope.openWithPurpose(bytes, account, code, CREDENTIAL_PURPOSE)
                    val json = JSONObject(plain.decodeToString())
                    val ok = importLocalCredentialPayload(provider, json)
                    if (ok) restored += provider else failed[provider] = lctx.getString(R.string.mov_bind_err_cred_invalid)
                }.onFailure { err ->
                    failed[provider] = err.message ?: lctx.getString(R.string.mov_bind_err_restore_failed)
                }
            }
            MovCredentialRestoreSummary(restored = restored, skipped = skipped, failed = failed)
        }
    }

    suspend fun deleteCloudProvider(context: Context, provider: MovBoundProvider): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (_, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
                val res = executeJson(token, "DELETE", "/v1/credentials/${provider.apiKey}")
                res.optBoolean("deleted", false)
            }
        }

    suspend fun deleteAllCloudCredentials(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (account, token) = authCredentials(context) ?: throw IOException(localized(context).getString(R.string.mov_bind_err_login_first))
            executeJson(token, "DELETE", "/v1/credentials")
            MovCredentialVaultStore(context.applicationContext).clearAccountState(account)
            pendingApprovalKeyPair = null
        }
    }
}
