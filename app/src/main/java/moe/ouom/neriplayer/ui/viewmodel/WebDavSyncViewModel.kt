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
import moe.ouom.neriplayer.data.sync.DEFAULT_SYNC_AUTO_ENABLED
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovCloudAuthClient
import moe.ouom.neriplayer.data.sync.webdav.WebDavApiClient
import moe.ouom.neriplayer.data.sync.webdav.WebDavAuthException
import moe.ouom.neriplayer.data.sync.webdav.WebDavStorage
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncInProgressException
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncManager
import moe.ouom.neriplayer.data.sync.webdav.WebDavSyncWorker
import moe.ouom.neriplayer.data.sync.model.SyncResult

class WebDavSyncViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(WebDavSyncUiState())
    val uiState: StateFlow<WebDavSyncUiState> = _uiState

    private var storage: WebDavStorage? = null
    private var syncManager: WebDavSyncManager? = null

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            if (storage == null) {
                storage = WebDavStorage(appContext)
                syncManager = WebDavSyncManager.getInstance(appContext)
            }
            loadConfiguration()
        }
    }

    private fun loadConfiguration() {
        val store = storage ?: return
        _uiState.value = _uiState.value.copy(
            isConfigured = store.isConfigured(),
            autoSyncEnabled = store.isAutoSyncEnabled(),
            serverUrl = store.getServerUrl().orEmpty(),
            basePath = store.getBasePath(),
            username = store.getUsername().orEmpty(),
            lastSyncTime = store.getLastSyncTime()
        )
    }

    fun authenticateMovCloud(
        context: Context,
        isRegister: Boolean,
        username: String,
        password: String
    ) {
        val appContext = context.applicationContext
        val trimmedUser = username.trim()
        if (trimmedUser.isBlank() || password.length < 6) {
            _uiState.value = _uiState.value.copy(
                errorMessage = "请输入用户名和至少 6 位密码"
            )
            return
        }

        _uiState.value = _uiState.value.copy(isValidating = true, errorMessage = null, successMessage = null)

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                MovCloudAuthClient.authenticate(
                    isRegister = isRegister,
                    username = trimmedUser,
                    password = password
                )
            }

            if (result.isSuccess) {
                val auth = result.getOrThrow()
                storage?.saveConfiguration(
                    serverUrl = auth.serverUrl,
                    username = auth.account,
                    password = auth.token,
                    basePath = auth.basePath
                )
                storage?.setAutoSyncEnabled(true)
                WebDavSyncWorker.schedulePeriodicSync(appContext)
                _uiState.value = _uiState.value.copy(
                    isConfigured = true,
                    isValidating = false,
                    autoSyncEnabled = true,
                    serverUrl = auth.serverUrl,
                    basePath = auth.basePath,
                    username = auth.account,
                    successMessage = if (isRegister) "注册成功，正在同步云端数据…" else "登录成功，正在同步云端数据…"
                )
                performSync(appContext)
            } else {
                _uiState.value = _uiState.value.copy(
                    isValidating = false,
                    errorMessage = result.exceptionOrNull()?.message ?: "登录失败，请稍后重试"
                )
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
        val normalizedServerUrl = serverUrl.trim()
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
        _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, syncResult = null)

        viewModelScope.launch {
            val manager = syncManager ?: return@launch
            val result = manager.performSync()
            if (result.isSuccess) {
                val syncResult = result.getOrNull()!!
                val lastSyncTime = storage?.getLastSyncTime() ?: _uiState.value.lastSyncTime
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    syncResult = syncResult,
                    lastSyncTime = lastSyncTime,
                    successMessage = syncResult.message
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
                if (error is WebDavAuthException) {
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
        if (serverUrl.contains("sync.restinnotes.me")) {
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
    val isValidating: Boolean = false,
    val isSyncing: Boolean = false,
    val autoSyncEnabled: Boolean = DEFAULT_SYNC_AUTO_ENABLED,
    val serverUrl: String = "",
    val basePath: String = "",
    val username: String = "",
    val lastSyncTime: Long = 0L,
    val syncResult: SyncResult? = null,
    val successMessage: String? = null,
    val errorMessage: String? = null
) {
    val isMovCloud: Boolean
        get() = isConfigured && serverUrl.contains("sync.restinnotes.me", ignoreCase = true)
}
