package moe.ouom.neriplayer.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.data.sync.DEFAULT_SYNC_AUTO_ENABLED
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import moe.ouom.neriplayer.data.sync.webdav.MovCredentialVaultStore
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.data.sync.webdav.MovKeyException
import moe.ouom.neriplayer.data.sync.webdav.MovPlayback
import moe.ouom.neriplayer.data.sync.webdav.canonicalSyncOrigin
import moe.ouom.neriplayer.data.sync.webdav.WebDavApiClient
import moe.ouom.neriplayer.data.sync.webdav.WebDavAuthException
import moe.ouom.neriplayer.data.sync.webdav.SyncIssue
import moe.ouom.neriplayer.data.sync.webdav.WebDavStorage
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncInProgressException
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncManager
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncWorker
import moe.ouom.neriplayer.data.sync.model.SyncResult
import moe.ouom.neriplayer.util.platform.LanguageManager

class WebDavSyncViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(WebDavSyncUiState())
    val uiState: StateFlow<WebDavSyncUiState> = _uiState

    private var storage: WebDavStorage? = null
    private var syncManager: WebDavSyncManager? = null

    private var observingProgress = false

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            if (observingProgress) {
                loadConfiguration()
                return@launch
            }
            observingProgress = true
            val manager = withContext(Dispatchers.IO) {
                storage = WebDavStorage(appContext)
                WebDavSyncManager.getInstance(appContext)
            }
            syncManager = manager
            manager.progress.collect { progress ->
                loadConfiguration()
                if (progress.running) clearMessages()
                _uiState.value = _uiState.value.copy(isSyncing = progress.running)
            }
        }
    }

    private fun loadConfiguration() {
        if (MovDemoStub.enabled) {
            _uiState.value = _uiState.value.copy(
                isConfigured = true,
                authMode = "e2ee-v2",
                handoff = true,
                hasRecovery = true,
                locked = false,
                requiresRecovery = false,
                autoSyncEnabled = true,
                serverUrl = MOV_CLOUD_SERVER_URL,
                basePath = "dav",
                username = "mov_demo",
                syncIssue = null,
                issueTime = 0L,
                lastSyncTime = System.currentTimeMillis() - 120_000L
            )
            return
        }
        val store = storage ?: return
        _uiState.value = _uiState.value.copy(
            isConfigured = store.isConfigured(),
            authMode = store.authMode(),
            handoff = store.isHandoffEnabled(),
            hasRecovery = store.recoveryCode() != null,
            locked = store.isLocked(),
            requiresRecovery = store.requiredKeyId() != null && store.recoveryCode() == null,
            autoSyncEnabled = store.isAutoSyncEnabled(),
            serverUrl = store.getServerUrl().orEmpty(),
            basePath = store.getBasePath(),
            username = store.getUsername().orEmpty(),
            syncIssue = store.lastIssue(),
            issueTime = store.issueTime(),
            lastSyncTime = store.getLastSyncTime()
        )
    }

    fun authenticateMovCloud(
        context: Context,
        isRegister: Boolean,
        username: String,
        password: String,
        handoff: Boolean,
        autoSync: Boolean,
        newRecovery: String? = null,
        syncPlatformCredentials: Boolean = true,
        encrypt: Boolean = true
    ) {
        val appContext = context.applicationContext
        val lctx = LanguageManager.applyLanguage(appContext)
        val trimmedUser = username.trim()
        val minPasswordLen = if (isRegister && encrypt) 8 else 6
        if (trimmedUser.isBlank() || password.length < minPasswordLen) {
            _uiState.value = _uiState.value.copy(
                errorMessage = lctx.getString(
                    if (isRegister && encrypt) R.string.mov_cloud_err_user_pw_8 else R.string.mov_cloud_err_user_pw_6
                )
            )
            return
        }

        _uiState.value = _uiState.value.copy(isValidating = true, errorMessage = null, successMessage = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                MovCloudAuthClient.authenticate(
                    isRegister = isRegister,
                    username = trimmedUser,
                    password = password,
                    encrypt = encrypt,
                    existingRecoveryCode = newRecovery
                )
            }

            if (result.isSuccess) {
                val auth = result.getOrThrow()
                val effectiveRecovery = auth.recoveryCode ?: newRecovery.takeIf { isRegister && auth.keyId == null }
                val effectivePlatformSync = syncPlatformCredentials && (effectiveRecovery != null || !isRegister)
                storage?.saveConfiguration(
                    serverUrl = auth.serverUrl,
                    username = auth.account,
                    password = auth.token,
                    basePath = auth.basePath,
                    handoff = handoff && autoSync,
                    requiredId = auth.keyId,
                    recovery = effectiveRecovery,
                    authMode = auth.authMode
                )
                withContext(Dispatchers.IO) {
                    val credStore = moe.ouom.neriplayer.data.sync.webdav.MovCredentialVaultStore(appContext)
                    credStore.setSyncEnabled(auth.account, effectivePlatformSync)
                    credStore.setAutoRestoreEnabled(auth.account, effectivePlatformSync)
                }
                toggleAutoSync(appContext, autoSync)
                loadConfiguration()
                _uiState.value = _uiState.value.copy(
                    isConfigured = true,
                    authMode = auth.authMode,
                    isValidating = false,
                    autoSyncEnabled = autoSync,
                    serverUrl = auth.serverUrl,
                    basePath = auth.basePath,
                    username = auth.account,
                    successMessage = lctx.getString(
                        when {
                            !autoSync && !effectivePlatformSync -> R.string.mov_cloud_msg_signed_in_manual
                            _uiState.value.requiresRecovery -> R.string.mov_cloud_msg_signed_in_unlock
                            isRegister -> R.string.mov_cloud_msg_registered_syncing
                            else -> R.string.mov_cloud_msg_logged_in_syncing
                        }
                    )
                )
                if (autoSync && !_uiState.value.requiresRecovery) performSync(appContext)
                if (effectivePlatformSync && !_uiState.value.requiresRecovery && storage?.recoveryCode() != null) {
                    viewModelScope.launch(Dispatchers.IO) {
                        moe.ouom.neriplayer.data.sync.webdav.MovAccountBindingClient
                            .autoSyncWithMasterKey(appContext, enableIfNoCloudVault = isRegister)
                    }
                }
            } else {
                _uiState.value = _uiState.value.copy(
                    isValidating = false,
                    errorMessage = result.exceptionOrNull()?.message ?: lctx.getString(R.string.mov_cloud_err_login_failed)
                )
            }
        }
    }

    fun upgradeToPasswordE2ee(
        context: Context,
        currentPassword: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val appContext = context.applicationContext
        val lctx = LanguageManager.applyLanguage(appContext)
        val store = storage ?: return onResult(false, lctx.getString(R.string.mov_cloud_err_storage_uninit))
        val account = store.getUsername().orEmpty()
        val token = store.getPassword().orEmpty()
        if (!_uiState.value.isMovCloud || account.isBlank() || token.isBlank()) {
            return onResult(false, lctx.getString(R.string.mov_bind_err_login_first))
        }
        if (store.requiredKeyId() != null && store.recoveryCode() == null) {
            return onResult(false, lctx.getString(R.string.mov_cloud_err_unlock_before_bind))
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isValidating = true, errorMessage = null, successMessage = null)
            val credStore = withContext(Dispatchers.IO) { MovCredentialVaultStore(appContext) }
            val legacyCredCode = withContext(Dispatchers.IO) { credStore.recoveryCode(account) }
            val res = withContext(Dispatchers.IO) {
                MovCloudAuthClient.upgradeToE2ee(
                    username = account,
                    token = token,
                    currentPassword = currentPassword,
                    existingDekHex = store.recoveryCode(),
                    legacyCredDekHex = legacyCredCode
                )
            }
            if (res.isSuccess) {
                val dekHex = res.getOrThrow()
                if (store.recoveryCode() == null) {
                    store.setRecoveryCode(dekHex)
                }
                if (legacyCredCode != null && !legacyCredCode.equals(dekHex, ignoreCase = true)) {
                    withContext(Dispatchers.IO) { credStore.clearRecoveryCode(account) }
                }
                store.setAuthMode(moe.ouom.neriplayer.data.sync.webdav.MovPasswordE2ee.AUTH_MODE)
                loadConfiguration()
                _uiState.value = _uiState.value.copy(
                    isValidating = false,
                    authMode = moe.ouom.neriplayer.data.sync.webdav.MovPasswordE2ee.AUTH_MODE,
                    successMessage = lctx.getString(R.string.mov_cloud_msg_e2ee_upgraded)
                )
                performSync(appContext)
                viewModelScope.launch(Dispatchers.IO) {
                    moe.ouom.neriplayer.data.sync.webdav.MovAccountBindingClient
                        .autoSyncWithMasterKey(appContext, enableIfNoCloudVault = true)
                }
                onResult(true, null)
            } else {
                val msg = res.exceptionOrNull()?.message ?: lctx.getString(R.string.mov_cloud_err_upgrade_failed)
                _uiState.value = _uiState.value.copy(isValidating = false, errorMessage = msg)
                onResult(false, msg)
            }
        }
    }

    fun validateAndSaveConfiguration(
        context: Context,
        serverUrl: String,
        username: String,
        password: String,
        basePath: String
    ) {
        val appContext = context.applicationContext
        val normalizedServerUrl = canonicalSyncOrigin(serverUrl)
        val normalizedUsername = username.trim()
        val normalizedBasePath = basePath.trim()
        if (normalizedServerUrl.isBlank() || normalizedUsername.isBlank() || password.isBlank()) {
            _uiState.value = _uiState.value.copy(
                errorMessage = appContext.getString(R.string.webdav_required_fields)
            )
            return
        }

        _uiState.value = _uiState.value.copy(isValidating = true, errorMessage = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                WebDavApiClient(appContext, normalizedUsername, password)
                    .validateConnection(normalizedServerUrl, normalizedBasePath)
            }

            if (result.isSuccess) {
                storage?.saveConfiguration(
                    serverUrl = normalizedServerUrl,
                    username = normalizedUsername,
                    password = password,
                    basePath = normalizedBasePath
                )
                loadConfiguration()
                _uiState.value = _uiState.value.copy(
                    isConfigured = true,
                    isValidating = false,
                    serverUrl = normalizedServerUrl,
                    basePath = normalizedBasePath,
                    username = normalizedUsername,
                    successMessage = appContext.getString(R.string.webdav_validate_success)
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isValidating = false,
                    errorMessage = appContext.getString(
                        R.string.webdav_validate_failed,
                        result.exceptionOrNull()?.message
                            ?: appContext.getString(R.string.webdav_sync_failed_message)
                    )
                )
            }
        }
    }

    fun performSync(context: Context) {
        val appContext = context.applicationContext
        val manager = syncManager ?: return
        if (_uiState.value.isSyncing) return
        _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, successMessage = null, syncResult = null)

        viewModelScope.launch {
            if (_uiState.value.isMovCloud) {
                MovPlayback.refresh(force = true)
            }
            val result = manager.performSync()
            loadConfiguration()
            if (_uiState.value.isMovCloud) {
                MovPlayback.refresh(force = true)
            }
            if (result.isSuccess) {
                val syncResult = result.getOrNull()!!
                val lastSyncTime = storage?.getLastSyncTime() ?: _uiState.value.lastSyncTime
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    syncResult = syncResult,
                    lastSyncTime = lastSyncTime,
                    successMessage = syncResult.message.takeUnless { _uiState.value.syncIssue == SyncIssue.PENDING }
                )
                if (_uiState.value.autoSyncEnabled) {
                    WebDavSyncWorker.schedulePeriodicSync(appContext)
                }
            } else {
                val error = result.exceptionOrNull()
                if (error is WebDavSyncInProgressException) {
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        successMessage = error.message
                    )
                    return@launch
                }
                if (error is MovKeyException) {
                    _uiState.value = _uiState.value.copy(isSyncing = false, requiresRecovery = true, errorMessage = error.message)
                } else if (error is WebDavAuthException) {
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        errorMessage = appContext.getString(R.string.webdav_auth_failed)
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        errorMessage = appContext.getString(
                            R.string.webdav_sync_failed,
                            error?.message ?: appContext.getString(R.string.webdav_sync_failed_message)
                        )
                    )
                }
            }
        }
    }

    fun toggleHandoff(enabled: Boolean) {
        storage?.setHandoffEnabled(enabled)
        loadConfiguration()
    }

    fun recoveryCode() = storage?.recoveryCode()

    fun setRecovery(context: Context, value: String): Boolean {
        val store = storage ?: return false
        if (!_uiState.value.isMovCloud || _uiState.value.isSyncing) return false
        try {
            store.setRecoveryCode(MovEnvelope.normalize(value))
        } catch (_: MovKeyException) {
            return false
        }
        loadConfiguration()
        performSync(context)
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            moe.ouom.neriplayer.data.sync.webdav.MovAccountBindingClient
                .autoSyncWithMasterKey(appContext, enableIfNoCloudVault = false)
        }
        return true
    }

    fun toggleAutoSync(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        storage?.setAutoSyncEnabled(enabled)
        _uiState.value = _uiState.value.copy(autoSyncEnabled = enabled)
        if (enabled) {
            WebDavSyncWorker.schedulePeriodicSync(appContext)
        } else {
            WebDavSyncWorker.cancelAllSync(appContext)
        }
    }

    fun clearConfiguration(context: Context) {
        val appContext = context.applicationContext
        val serverUrl = storage?.getServerUrl().orEmpty()
        val username = storage?.getUsername().orEmpty()
        val token = storage?.getPassword().orEmpty()
        if (serverUrl == MOV_CLOUD_SERVER_URL) {
            viewModelScope.launch(Dispatchers.IO) {
                MovCloudAuthClient.logout(serverUrl, username, token)
            }
        }
        storage?.clearAll()
        WebDavSyncWorker.cancelAllSync(appContext)
        _uiState.value = WebDavSyncUiState()
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(successMessage = null, errorMessage = null)
    }
}

data class WebDavSyncUiState(
    val isConfigured: Boolean = false,
    val authMode: String = "legacy",
    val handoff: Boolean = false,
    val hasRecovery: Boolean = false,
    val locked: Boolean = true,
    val requiresRecovery: Boolean = false,
    val isValidating: Boolean = false,
    val isSyncing: Boolean = false,
    val autoSyncEnabled: Boolean = DEFAULT_SYNC_AUTO_ENABLED,
    val serverUrl: String = "",
    val basePath: String = "",
    val username: String = "",
    val lastSyncTime: Long = 0L,
    val syncIssue: SyncIssue? = null,
    val issueTime: Long = 0L,
    val syncResult: SyncResult? = null,
    val successMessage: String? = null,
    val errorMessage: String? = null
) {
    val isMovCloud: Boolean
        get() = isConfigured && serverUrl == MOV_CLOUD_SERVER_URL
}
