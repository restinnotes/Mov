@file:Suppress("DEPRECATION")

package moe.ouom.neriplayer.data.sync.webdav

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import moe.ouom.neriplayer.data.config.WebDavSyncConfigSnapshot
import moe.ouom.neriplayer.core.logging.NPLogger
import moe.ouom.neriplayer.data.sync.DEFAULT_SYNC_AUTO_ENABLED

enum class SyncIssue {
    NETWORK, AUTH, RECOVERY, FAILED, PENDING;

    companion object {
        internal fun from(error: Throwable) = when (error) {
            is WebDavAuthException -> AUTH
            is MovKeyException -> RECOVERY
            is java.net.UnknownHostException, is java.net.SocketException,
            is java.net.SocketTimeoutException, is javax.net.ssl.SSLException,
            is java.io.InterruptedIOException -> NETWORK
            else -> FAILED
        }
    }
}

class WebDavStorage(private val context: Context) {
    private val encryptedPrefs: SharedPreferences = openEncryptedPrefsWithRecovery()

    companion object {
        private const val PREFS_NAME = "webdav_secure_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_BASE_PATH = "base_path"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_SYNC_ISSUE = "last_sync_issue"
        private const val KEY_SYNC_ISSUE_TIME = "last_sync_issue_time"
        private const val KEY_LAST_SYNC_TIME = "last_sync_time"
        private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
        private const val KEY_LAST_REMOTE_FINGERPRINT = "last_remote_fingerprint"
    }

    init {
        val previous = encryptedPrefs.getString(KEY_SERVER_URL, null)
        if (previous != null && previous != MOV_CLOUD_SERVER_URL && canonicalSyncOrigin(previous) == MOV_CLOUD_SERVER_URL) {
            encryptedPrefs.edit { putString(KEY_SERVER_URL, MOV_CLOUD_SERVER_URL) }
        }
    }

    internal fun recoveryCode(): String? = encryptedPrefs.getString("mov.recovery", null)
    internal fun authMode(): String = encryptedPrefs.getString("mov.authMode", "legacy") ?: "legacy"
    internal fun requiredKeyId(): String? = encryptedPrefs.getString("mov.required", null)
    internal fun isHandoffEnabled() = encryptedPrefs.getBoolean("mov.handoff", false)
    internal fun isLocked() = encryptedPrefs.getBoolean("mov.locked", true)

    internal fun setAuthMode(mode: String) {
        encryptedPrefs.edit { putString("mov.authMode", mode) }
    }

    internal fun setHandoffEnabled(enabled: Boolean) {
        encryptedPrefs.edit { putBoolean("mov.handoff", enabled) }
        MovPlayback.configurationChanged()
    }

    internal fun setRecoveryCode(code: String) {
        val id = MovEnvelope.keyId(code)
        if (requiredKeyId()?.let { it != id } == true) throw MovKeyException()
        encryptedPrefs.edit(commit = true) {
            putString("mov.recovery", code)
            putBoolean("mov.locked", true)
        }
        MovPlayback.configurationChanged()
    }

    internal fun lockForRecovery() {
        encryptedPrefs.edit { putBoolean("mov.locked", true) }
        MovPlayback.configurationChanged()
    }

    internal fun verifiedSnapshot(code: String?) {
        if (code != recoveryCode()) return
        encryptedPrefs.edit {
            putBoolean("mov.locked", false)
            putString("mov.required", code?.let(MovEnvelope::keyId))
        }
        MovPlayback.configurationChanged()
    }

    private fun openEncryptedPrefsWithRecovery(): SharedPreferences {
        return runCatching {
            createEncryptedPrefs()
        }.getOrElse { error ->
            NPLogger.w(
                "NERI-WebDavStorage",
                "Failed to open WebDAV secure prefs, clearing storage and recreating.",
                error
            )
            clearEncryptedStorage()
            createEncryptedPrefs()
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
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

    private fun clearEncryptedStorage() {
        runCatching {
            context.deleteSharedPreferences(PREFS_NAME)
        }.onFailure { error ->
            NPLogger.w(
                "NERI-WebDavStorage",
                "Failed to delete corrupted WebDAV secure prefs file.",
                error
            )
        }
    }

    fun saveConfiguration(
        serverUrl: String,
        username: String,
        password: String,
        basePath: String,
        recovery: String? = null,
        requiredId: String? = null,
        handoff: Boolean = false,
        authMode: String = "legacy"
    ) {
        encryptedPrefs.edit(commit = true) {
            clear()
            putString("mov.recovery", recovery)
            putString("mov.required", requiredId)
            putString("mov.authMode", authMode)
            putBoolean("mov.handoff", handoff)
            putString(KEY_SERVER_URL, normalizeServerUrl(serverUrl))
            putString(KEY_BASE_PATH, normalizeBasePath(basePath))
            putString(KEY_USERNAME, username)
            putString(KEY_PASSWORD, password)
        }
        MovPlayback.configurationChanged()
    }

    fun getServerUrl(): String? = encryptedPrefs.getString(KEY_SERVER_URL, null)

    fun getBasePath(): String = encryptedPrefs.getString(KEY_BASE_PATH, null).orEmpty()

    fun getUsername(): String? = encryptedPrefs.getString(KEY_USERNAME, null)

    fun getPassword(): String? = encryptedPrefs.getString(KEY_PASSWORD, null)

    fun getRemoteFileUrl(): String? {
        val serverUrl = getServerUrl()?.takeIf { it.isNotBlank() } ?: return null
        return WebDavApiClient.buildRemoteFileUrl(serverUrl, getBasePath())
    }

    fun saveLastSyncTime(timestamp: Long) {
        encryptedPrefs.edit {
            putLong(KEY_LAST_SYNC_TIME, timestamp)
            remove(KEY_SYNC_ISSUE)
            remove(KEY_SYNC_ISSUE_TIME)
        }
    }

    fun recordIssue(issue: SyncIssue) {
        encryptedPrefs.edit {
            putString(KEY_SYNC_ISSUE, issue.name)
            putLong(KEY_SYNC_ISSUE_TIME, System.currentTimeMillis())
        }
    }

    fun lastIssue(): SyncIssue? {
        val name = encryptedPrefs.getString(KEY_SYNC_ISSUE, null)
        return SyncIssue.entries.find { it.name == name }
    }

    fun issueTime() = encryptedPrefs.getLong(KEY_SYNC_ISSUE_TIME, 0L)

    fun getLastSyncTime(): Long = encryptedPrefs.getLong(KEY_LAST_SYNC_TIME, 0L)

    fun setAutoSyncEnabled(enabled: Boolean) {
        encryptedPrefs.edit { putBoolean(KEY_AUTO_SYNC_ENABLED, enabled) }
        MovPlayback.configurationChanged()
    }

    fun isAutoSyncEnabled(): Boolean =
        encryptedPrefs.getBoolean(KEY_AUTO_SYNC_ENABLED, DEFAULT_SYNC_AUTO_ENABLED)

    fun saveLastRemoteFingerprint(fingerprint: String) {
        encryptedPrefs.edit { putString(KEY_LAST_REMOTE_FINGERPRINT, fingerprint) }
    }

    fun getLastRemoteFingerprint(): String? =
        encryptedPrefs.getString(KEY_LAST_REMOTE_FINGERPRINT, null)

    fun isConfigured(): Boolean {
        return !getServerUrl().isNullOrBlank() &&
            !getUsername().isNullOrBlank() &&
            !getPassword().isNullOrBlank()
    }

    fun clearAll() {
        encryptedPrefs.edit { clear() }
        MovPlayback.configurationChanged()
    }

    fun snapshot(): WebDavSyncConfigSnapshot {
        return WebDavSyncConfigSnapshot(
            serverUrl = getServerUrl().orEmpty(),
            basePath = getBasePath(),
            username = getUsername().orEmpty(),
            password = getPassword().orEmpty(),
            autoSyncEnabled = isAutoSyncEnabled()
        )
    }

    fun restore(snapshot: WebDavSyncConfigSnapshot) {
        encryptedPrefs.edit {
            clear()

            val normalizedServerUrl = normalizeServerUrl(snapshot.serverUrl)
            val normalizedBasePath = normalizeBasePath(snapshot.basePath)
            if (normalizedServerUrl.isNotBlank()) putString(KEY_SERVER_URL, normalizedServerUrl)
            if (normalizedBasePath.isNotBlank()) putString(KEY_BASE_PATH, normalizedBasePath)
            if (snapshot.username.isNotBlank()) putString(KEY_USERNAME, snapshot.username)
            if (snapshot.password.isNotBlank()) putString(KEY_PASSWORD, snapshot.password)
            putBoolean(KEY_AUTO_SYNC_ENABLED, snapshot.autoSyncEnabled)
        }
        MovPlayback.configurationChanged()
    }

    private fun normalizeServerUrl(serverUrl: String): String = canonicalSyncOrigin(serverUrl)

    private fun normalizeBasePath(basePath: String): String = basePath.trim().trim('/')

}
