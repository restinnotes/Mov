package moe.ouom.neriplayer.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.data.sync.webdav.MOV_CLOUD_SERVER_URL
import moe.ouom.neriplayer.data.sync.webdav.MovAccountBindingClient
import moe.ouom.neriplayer.data.sync.webdav.MovAuthorizedDevice
import moe.ouom.neriplayer.data.sync.webdav.MovBoundProvider
import moe.ouom.neriplayer.data.sync.webdav.MovCloudProviderMeta
import moe.ouom.neriplayer.data.sync.webdav.MovCredentialVaultStore
import moe.ouom.neriplayer.data.sync.webdav.MovEnvelope
import moe.ouom.neriplayer.data.sync.webdav.WebDavStorage
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.util.platform.LanguageManager

data class MovAccountBindingUiState(
    val isMovLoggedIn: Boolean = false,
    val account: String = "",
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val cloudKeyId: String? = null,
    val hasLocalRecoveryCode: Boolean = false,
    val hasMasterRecoveryCode: Boolean = false,
    val legacyKeyMismatch: Boolean = false,
    val currentDeviceTrusted: Boolean = false,
    val requireDeviceApproval: Boolean = false,
    val syncEnabled: Boolean = false,
    val autoRestoreEnabled: Boolean = true,
    val autoRefreshEnabled: Boolean = true,
    val providerSyncEnabled: Map<MovBoundProvider, Boolean> = MovBoundProvider.entries.associateWith { true },
    val cloudProviders: Map<MovBoundProvider, MovCloudProviderMeta> = emptyMap(),
    val devices: List<MovAuthorizedDevice> = emptyList(),
    val deviceCount: Int = 0,
    val trustedDeviceCount: Int = 0,
    val pendingRequestCode: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val needsUnlock: Boolean
        get() = isMovLoggedIn && cloudKeyId != null && (!hasLocalRecoveryCode || !currentDeviceTrusted)

    val pendingApprovalCount: Int
        get() = devices.count { it.pendingApproval != null && !it.isCurrent }
}

class MovAccountBindingViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(MovAccountBindingUiState())
    val uiState: StateFlow<MovAccountBindingUiState> = _uiState.asStateFlow()

    private var approvalPollJob: Job? = null

    fun refresh(context: Context) {
        if (MovDemoStub.enabled) {
            MovDemoStub.movAccountState(context)?.let { _uiState.value = it }
            return
        }
        val appContext = context.applicationContext
        viewModelScope.launch {
            val (loggedIn, account) = withContext(Dispatchers.IO) {
                val storage = WebDavStorage(appContext)
                val ok = storage.isConfigured() && storage.getServerUrl() == MOV_CLOUD_SERVER_URL
                ok to storage.getUsername()?.trim()?.lowercase().orEmpty()
            }
            if (!loggedIn || account.isBlank()) {
                approvalPollJob?.cancel()
                _uiState.value = MovAccountBindingUiState(isMovLoggedIn = false)
                return@launch
            }

            val store = MovCredentialVaultStore(appContext)
            val masterCode = withContext(Dispatchers.IO) { MovAccountBindingClient.masterRecoveryCode(appContext) }
            val localCode = withContext(Dispatchers.IO) {
                MovAccountBindingClient.resolveEffectiveRecoveryCode(appContext, account)
            }
            val providerToggles = withContext(Dispatchers.IO) {
                MovBoundProvider.entries.associateWith { store.isProviderEnabled(account, it) }
            }
            _uiState.value = _uiState.value.copy(
                isMovLoggedIn = true,
                account = account,
                isLoading = true,
                hasLocalRecoveryCode = localCode != null,
                hasMasterRecoveryCode = masterCode != null,
                syncEnabled = withContext(Dispatchers.IO) { store.isSyncEnabled(account) },
                autoRestoreEnabled = withContext(Dispatchers.IO) { store.isAutoRestoreEnabled(account) },
                autoRefreshEnabled = withContext(Dispatchers.IO) { store.isAutoRefreshEnabled(account) },
                providerSyncEnabled = providerToggles
            )

            val vaultResult = MovAccountBindingClient.fetchVaultSnapshot(appContext)
            val devicesResult = MovAccountBindingClient.fetchDevices(appContext)
            var snapshot = vaultResult.getOrNull()
            var devices = devicesResult.getOrNull().orEmpty()

            // Auto-unlock this device using the single master E2EE recovery code when it matches the cloud vault.
            if (snapshot != null && masterCode != null && snapshot.keyId != null && !snapshot.currentDeviceTrusted) {
                val matchesMaster = runCatching { MovEnvelope.keyId(masterCode) == snapshot.keyId }.getOrDefault(false)
                if (matchesMaster) {
                    val autoUnlock = MovAccountBindingClient.unlockWithRecoveryCode(appContext, "", requireDeviceApproval = false)
                    if (autoUnlock.isSuccess) {
                        snapshot = MovAccountBindingClient.fetchVaultSnapshot(appContext).getOrNull() ?: snapshot
                        devices = MovAccountBindingClient.fetchDevices(appContext).getOrNull() ?: devices
                    }
                }
            }

            if (snapshot != null) {
                val effectiveCode = withContext(Dispatchers.IO) {
                    MovAccountBindingClient.resolveEffectiveRecoveryCode(appContext, account, snapshot.keyId)
                }
                val legacyMismatch = snapshot.keyId != null && effectiveCode == null && masterCode != null
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    cloudKeyId = snapshot.keyId,
                    hasLocalRecoveryCode = effectiveCode != null,
                    hasMasterRecoveryCode = masterCode != null,
                    legacyKeyMismatch = legacyMismatch,
                    currentDeviceTrusted = snapshot.currentDeviceTrusted,
                    requireDeviceApproval = snapshot.requireDeviceApproval,
                    syncEnabled = withContext(Dispatchers.IO) { store.isSyncEnabled(account) },
                    cloudProviders = snapshot.providers,
                    devices = devices,
                    deviceCount = maxOf(snapshot.deviceCount, devices.size),
                    trustedDeviceCount = snapshot.trustedDeviceCount,
                    errorMessage = null
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = vaultResult.exceptionOrNull()?.message
                )
            }
        }
    }

    fun localRecoveryCode(context: Context): String? {
        val account = _uiState.value.account
        if (account.isBlank()) return null
        return MovCredentialVaultStore(context.applicationContext).recoveryCode(account)
    }

    private fun lctx(context: Context): Context = LanguageManager.applyLanguage(context.applicationContext)

    private fun joinProviders(ctx: Context, providers: List<MovBoundProvider>): String =
        providers.joinToString(ctx.getString(R.string.mov_bind_list_sep)) { it.displayLabel(ctx) }

    fun enableWithMasterKey(context: Context, onDone: () -> Unit = {}) {
        val ctx = lctx(context)
        if (MovDemoStub.enabled) {
            _uiState.value = _uiState.value.copy(
                syncEnabled = true,
                hasLocalRecoveryCode = true,
                hasMasterRecoveryCode = true,
                currentDeviceTrusted = true,
                statusMessage = ctx.getString(R.string.mov_bind_demo_enabled_master)
            )
            onDone()
            return
        }
        val appContext = context.applicationContext
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val unlockRes = MovAccountBindingClient.unlockWithRecoveryCode(appContext, "", requireDeviceApproval = false)
            if (unlockRes.isFailure) {
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorMessage = unlockRes.exceptionOrNull()?.message ?: ctx.getString(R.string.mov_bind_enable_failed)
                )
                return@launch
            }
            val uploadRes = MovAccountBindingClient.uploadEnabledProviders(appContext)
            val restoreRes = MovAccountBindingClient.restoreFromCloud(appContext, overwriteExisting = false)
            val uploaded = uploadRes.getOrNull().orEmpty()
            val restored = restoreRes.getOrNull()?.restored.orEmpty()
            val msg = buildList {
                if (uploaded.isNotEmpty()) add(ctx.getString(R.string.mov_bind_uploaded_items, joinProviders(ctx, uploaded)))
                if (restored.isNotEmpty()) add(ctx.getString(R.string.mov_bind_restored_items, joinProviders(ctx, restored)))
            }.joinToString(ctx.getString(R.string.mov_bind_clause_sep)).ifEmpty { ctx.getString(R.string.mov_bind_enabled_msg) }
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = msg,
                errorMessage = uploadRes.exceptionOrNull()?.message ?: restoreRes.exceptionOrNull()?.message
            )
            refresh(appContext)
            onDone()
        }
    }

    fun initializeVaultAndUpload(
        context: Context,
        generatedCode: String,
        requireApproval: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val unlockRes = MovAccountBindingClient.unlockWithRecoveryCode(appContext, generatedCode, requireApproval)
            if (unlockRes.isFailure) {
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorMessage = unlockRes.exceptionOrNull()?.message ?: ctx.getString(R.string.mov_bind_init_failed)
                )
                return@launch
            }
            val uploadRes = MovAccountBindingClient.uploadEnabledProviders(appContext)
            val uploaded = uploadRes.getOrNull().orEmpty()
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = if (uploaded.isNotEmpty()) {
                    ctx.getString(R.string.mov_bind_synced_items, joinProviders(ctx, uploaded))
                } else {
                    ctx.getString(R.string.mov_bind_vault_ready)
                },
                errorMessage = uploadRes.exceptionOrNull()?.message
            )
            refresh(appContext)
            onDone()
        }
    }

    fun unlockWithCode(context: Context, codeInput: String, onUnlocked: () -> Unit = {}) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val res = MovAccountBindingClient.unlockWithRecoveryCode(appContext, codeInput)
            if (res.isFailure) {
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorMessage = res.exceptionOrNull()?.message ?: ctx.getString(R.string.mov_bind_code_mismatch)
                )
                return@launch
            }
            val autoRestore = _uiState.value.autoRestoreEnabled
            if (autoRestore) {
                val restoreRes = MovAccountBindingClient.restoreFromCloud(appContext, overwriteExisting = false)
                val summary = restoreRes.getOrNull()
                val msg = if (summary != null && summary.restored.isNotEmpty()) {
                    ctx.getString(R.string.mov_bind_vault_unlocked_restored, joinProviders(ctx, summary.restored))
                } else {
                    ctx.getString(R.string.mov_bind_vault_unlocked)
                }
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    pendingRequestCode = null,
                    statusMessage = msg
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    pendingRequestCode = null,
                    statusMessage = ctx.getString(R.string.mov_bind_vault_unlocked)
                )
            }
            approvalPollJob?.cancel()
            refresh(appContext)
            onUnlocked()
        }
    }

    fun startDeviceApprovalRequest(context: Context) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val res = MovAccountBindingClient.requestDeviceApproval(appContext)
            if (res.isFailure) {
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    errorMessage = res.exceptionOrNull()?.message ?: ctx.getString(R.string.mov_bind_approval_req_failed)
                )
                return@launch
            }
            val req = res.getOrThrow()
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                pendingRequestCode = req.verifyCode,
                statusMessage = ctx.getString(R.string.mov_bind_approval_req_sent, req.verifyCode)
            )
            approvalPollJob?.cancel()
            approvalPollJob = viewModelScope.launch {
                repeat(120) {
                    delay(2500)
                    if (!isActive) return@launch
                    val poll = MovAccountBindingClient.pollAndCompleteDeviceApproval(appContext).getOrNull()
                        ?: return@repeat
                    when (poll.status) {
                        "approved" -> {
                            val restore = MovAccountBindingClient.restoreFromCloud(appContext, overwriteExisting = false).getOrNull()
                            val msg = if (restore != null && restore.restored.isNotEmpty()) {
                                ctx.getString(R.string.mov_bind_approval_done_restored, joinProviders(ctx, restore.restored))
                            } else {
                                ctx.getString(R.string.mov_bind_approval_done)
                            }
                            _uiState.value = _uiState.value.copy(pendingRequestCode = null, statusMessage = msg)
                            refresh(appContext)
                            return@launch
                        }
                        "rejected" -> {
                            _uiState.value = _uiState.value.copy(
                                pendingRequestCode = null,
                                errorMessage = ctx.getString(R.string.mov_bind_approval_rejected)
                            )
                            return@launch
                        }
                    }
                }
            }
        }
    }

    fun approveDevice(context: Context, device: MovAuthorizedDevice) {
        val ctx = lctx(context)
        if (MovDemoStub.enabled) {
            _uiState.value = _uiState.value.copy(
                devices = _uiState.value.devices.map {
                    if (it.id == device.id) it.copy(credTrusted = true, pendingApproval = null) else it
                },
                statusMessage = ctx.getString(R.string.mov_bind_approved_device, device.deviceName)
            )
            return
        }
        val appContext = context.applicationContext
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null)
            val res = MovAccountBindingClient.approvePendingDevice(appContext, device)
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = if (res.isSuccess) ctx.getString(R.string.mov_bind_approved_device, device.deviceName) else null,
                errorMessage = res.exceptionOrNull()?.message
            )
            refresh(appContext)
        }
    }

    fun rejectDevice(context: Context, device: MovAuthorizedDevice) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null)
            val res = MovAccountBindingClient.rejectPendingDevice(appContext, device.id)
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = if (res.isSuccess) ctx.getString(R.string.mov_bind_rejected_device, device.deviceName) else null,
                errorMessage = res.exceptionOrNull()?.message
            )
            refresh(appContext)
        }
    }

    fun revokeDevice(context: Context, device: MovAuthorizedDevice) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null)
            val res = MovAccountBindingClient.revokeDevice(appContext, device.id)
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = if (res.isSuccess) ctx.getString(R.string.mov_bind_revoked_device, device.deviceName) else null,
                errorMessage = res.exceptionOrNull()?.message
            )
            refresh(appContext)
        }
    }

    fun toggleSyncEnabled(context: Context, enabled: Boolean) {
        if (MovDemoStub.enabled) {
            _uiState.value = _uiState.value.copy(syncEnabled = enabled)
            return
        }
        val account = _uiState.value.account
        if (account.isBlank()) return
        val store = MovCredentialVaultStore(context.applicationContext)
        store.setSyncEnabled(account, enabled)
        _uiState.value = _uiState.value.copy(syncEnabled = enabled)
    }

    fun toggleRequireDeviceApproval(context: Context, require: Boolean) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null)
            val res = MovAccountBindingClient.updateRequireDeviceApproval(appContext, require)
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                requireDeviceApproval = if (res.isSuccess) require else _uiState.value.requireDeviceApproval,
                errorMessage = res.exceptionOrNull()?.message
            )
        }
    }

    fun toggleAutoRestore(context: Context, enabled: Boolean) {
        val account = _uiState.value.account
        if (account.isBlank()) return
        MovCredentialVaultStore(context.applicationContext).setAutoRestoreEnabled(account, enabled)
        _uiState.value = _uiState.value.copy(autoRestoreEnabled = enabled)
    }

    fun toggleAutoRefresh(context: Context, enabled: Boolean) {
        val account = _uiState.value.account
        if (account.isBlank()) return
        MovCredentialVaultStore(context.applicationContext).setAutoRefreshEnabled(account, enabled)
        _uiState.value = _uiState.value.copy(autoRefreshEnabled = enabled)
    }

    fun toggleProviderSync(context: Context, provider: MovBoundProvider, enabled: Boolean) {
        if (MovDemoStub.enabled) {
            _uiState.value = _uiState.value.copy(
                providerSyncEnabled = _uiState.value.providerSyncEnabled + (provider to enabled)
            )
            return
        }
        val appContext = context.applicationContext
        val ctx = lctx(context)
        val account = _uiState.value.account
        if (account.isBlank()) return
        MovCredentialVaultStore(appContext).setProviderEnabled(account, provider, enabled)
        _uiState.value = _uiState.value.copy(
            providerSyncEnabled = _uiState.value.providerSyncEnabled + (provider to enabled)
        )
        if (_uiState.value.hasLocalRecoveryCode && _uiState.value.currentDeviceTrusted && _uiState.value.syncEnabled) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null)
                if (enabled) {
                    val up = MovAccountBindingClient.uploadProvider(appContext, provider)
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        statusMessage = if (up.isSuccess) ctx.getString(R.string.mov_bind_synced_items, provider.displayLabel(ctx)) else null,
                        errorMessage = up.exceptionOrNull()?.message
                    )
                } else {
                    val del = MovAccountBindingClient.deleteCloudProvider(appContext, provider)
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        statusMessage = if (del.isSuccess) ctx.getString(R.string.mov_bind_stopped_removed_provider, provider.displayLabel(ctx)) else null,
                        errorMessage = del.exceptionOrNull()?.message
                    )
                }
                refresh(appContext)
            }
        }
    }

    fun syncNow(context: Context) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val uploadRes = MovAccountBindingClient.uploadEnabledProviders(appContext)
            val restoreRes = MovAccountBindingClient.restoreFromCloud(appContext, overwriteExisting = false)
            val uploaded = uploadRes.getOrNull().orEmpty()
            val restored = restoreRes.getOrNull()?.restored.orEmpty()
            val message = buildList {
                if (uploaded.isNotEmpty()) add(ctx.getString(R.string.mov_bind_uploaded_encrypted_items, joinProviders(ctx, uploaded)))
                if (restored.isNotEmpty()) add(ctx.getString(R.string.mov_bind_restored_items, joinProviders(ctx, restored)))
                if (isEmpty()) add(ctx.getString(R.string.mov_bind_up_to_date))
            }.joinToString(ctx.getString(R.string.mov_bind_clause_sep))
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = message,
                errorMessage = uploadRes.exceptionOrNull()?.message ?: restoreRes.exceptionOrNull()?.message
            )
            refresh(appContext)
        }
    }

    fun restoreAll(context: Context, overwrite: Boolean = true) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val res = MovAccountBindingClient.restoreFromCloud(appContext, overwriteExisting = overwrite)
            val summary = res.getOrNull()
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = summary?.let {
                    when {
                        it.restored.isNotEmpty() -> ctx.getString(R.string.mov_bind_restored_items, joinProviders(ctx, it.restored))
                        it.failed.isNotEmpty() -> ctx.getString(R.string.mov_bind_partial_expired)
                        else -> ctx.getString(R.string.mov_bind_nothing_to_restore)
                    }
                },
                errorMessage = res.exceptionOrNull()?.message
                    ?: summary?.failed?.entries?.firstOrNull()?.let { "${it.key.displayLabel(ctx)}: ${it.value}" }
            )
            refresh(appContext)
        }
    }

    fun deleteAllCloudCredentials(context: Context) {
        val appContext = context.applicationContext
        val ctx = lctx(context)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, errorMessage = null, statusMessage = null)
            val res = MovAccountBindingClient.deleteAllCloudCredentials(appContext)
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                statusMessage = if (res.isSuccess) ctx.getString(R.string.mov_bind_deleted_all_cloud) else null,
                errorMessage = res.exceptionOrNull()?.message
            )
            refresh(appContext)
        }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(statusMessage = null, errorMessage = null)
    }

    override fun onCleared() {
        approvalPollJob?.cancel()
        super.onCleared()
    }
}
