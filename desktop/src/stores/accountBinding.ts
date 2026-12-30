import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { useAuthStore, AUTH_CHANGED_EVENT } from './auth'
import { useToastStore } from './toast'
import { createLogger } from '@/utils/logger'

const log = createLogger('account-binding')

export type CredProvider = 'bilibili' | 'netease' | 'qq' | 'youtube'

export const CRED_PROVIDERS: Array<{ key: CredProvider; label: string }> = [
  { key: 'bilibili', label: '哔哩哔哩' },
  { key: 'netease', label: '网易云音乐' },
  { key: 'qq', label: 'QQ 音乐' },
  { key: 'youtube', label: 'YouTube' },
]

export interface CloudProviderMeta {
  provider: CredProvider
  revision: number
  etag: string
  updatedAt: number
  updatedBy: string
  hasSealed: boolean
}

export interface PendingDeviceApproval {
  verifyCode: string
  publicKey: string
  createdAt: number
  expiresAt: number
}

export interface AuthorizedDevice {
  id: string
  deviceName: string
  platform: string
  createdAt: number
  lastUsedAt: number
  isCurrent: boolean
  credTrusted: boolean
  pendingApproval: PendingDeviceApproval | null
}

export interface ApprovalRequestResult {
  sessionId: string
  verifyCode: string
  expiresAt: number
  keyId: string
}

export interface ApprovalPollResult {
  status: 'none' | 'pending' | 'approved' | 'rejected'
  verifyCode: string | null
  expiresAt: number
  currentDeviceTrusted: boolean
  keyId: string | null
}

export interface RestoreSummary {
  restored: CredProvider[]
  skipped: CredProvider[]
  failed: Record<string, string>
}

export interface AccountBindingStatusSnapshot {
  account: string
  keyId: string | null
  requireDeviceApproval: boolean
  currentDeviceTrusted: boolean
  canReadSecrets: boolean
  deviceCount: number
  trustedDeviceCount: number
  providers: CloudProviderMeta[]
  currentSessionId: string | null
  devices: AuthorizedDevice[]
  hasLocalRecoveryCode: boolean
  hasMasterRecoveryCode?: boolean
  legacyKeyMismatch?: boolean
  localKeyMatchesCloud: boolean
  syncEnabled: boolean
  autoSyncOptedOut?: boolean
  providerToggles: Record<CredProvider, boolean>
  localLoggedIn: Record<CredProvider, boolean>
}

export function generateRecoveryCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32))
  return Array.from(bytes, b => b.toString(16).padStart(2, '0'))
    .join('')
    .match(/.{8}/g)!
    .join('-')
}

function defaultProviderMap(value: boolean): Record<CredProvider, boolean> {
  return { bilibili: value, netease: value, qq: value, youtube: value }
}

export const useAccountBindingStore = defineStore('accountBinding', () => {
  const loaded = ref(false)
  const loading = ref(false)
  const busy = ref(false)
  const error = ref<string | null>(null)
  const demoMode = ref(false)

  const account = ref('')
  const keyId = ref<string | null>(null)
  const requireDeviceApproval = ref(true)
  const currentDeviceTrusted = ref(false)
  const canReadSecrets = ref(false)
  const deviceCount = ref(0)
  const trustedDeviceCount = ref(0)
  const providers = ref<CloudProviderMeta[]>([])
  const currentSessionId = ref<string | null>(null)
  const devices = ref<AuthorizedDevice[]>([])
  const hasLocalRecoveryCode = ref(false)
  const hasMasterRecoveryCode = ref(false)
  const legacyKeyMismatch = ref(false)
  const localKeyMatchesCloud = ref(false)
  const syncEnabled = ref(false)
  const autoSyncOptedOut = ref(false)
  const providerToggles = ref<Record<CredProvider, boolean>>(defaultProviderMap(true))
  const localLoggedIn = ref<Record<CredProvider, boolean>>(defaultProviderMap(false))

  const hasCloudVault = computed(() => Boolean(keyId.value))
  const isUnlocked = computed(
    () =>
      hasCloudVault.value &&
      hasLocalRecoveryCode.value &&
      localKeyMatchesCloud.value &&
      currentDeviceTrusted.value,
  )
  const pendingApprovalDevices = computed(() =>
    devices.value.filter(d => !d.isCurrent && Boolean(d.pendingApproval)),
  )
  const providerMetaMap = computed(() => {
    const map: Partial<Record<CredProvider, CloudProviderMeta>> = {}
    for (const item of providers.value) {
      map[item.provider] = item
    }
    return map
  })

  function applySnapshot(snap: AccountBindingStatusSnapshot) {
    account.value = snap.account ?? ''
    keyId.value = snap.keyId ?? null
    requireDeviceApproval.value = snap.requireDeviceApproval !== false
    currentDeviceTrusted.value = snap.currentDeviceTrusted === true
    canReadSecrets.value = snap.canReadSecrets === true
    deviceCount.value = snap.deviceCount ?? 0
    trustedDeviceCount.value = snap.trustedDeviceCount ?? 0
    providers.value = Array.isArray(snap.providers) ? snap.providers : []
    currentSessionId.value = snap.currentSessionId ?? null
    devices.value = Array.isArray(snap.devices) ? snap.devices : []
    hasLocalRecoveryCode.value = snap.hasLocalRecoveryCode === true
    hasMasterRecoveryCode.value = snap.hasMasterRecoveryCode ?? snap.hasLocalRecoveryCode === true
    legacyKeyMismatch.value = snap.legacyKeyMismatch === true
    localKeyMatchesCloud.value = snap.localKeyMatchesCloud === true
    syncEnabled.value = snap.syncEnabled === true
    autoSyncOptedOut.value = snap.autoSyncOptedOut === true
    providerToggles.value = {
      ...defaultProviderMap(true),
      ...(snap.providerToggles ?? {}),
    }
    localLoggedIn.value = {
      ...defaultProviderMap(false),
      ...(snap.localLoggedIn ?? {}),
    }
    loaded.value = true
  }

  function applyDemoState(snap: AccountBindingStatusSnapshot) {
    demoMode.value = true
    error.value = null
    applySnapshot(snap)
  }

  function reset() {
    demoMode.value = false
    loaded.value = false
    error.value = null
    account.value = ''
    keyId.value = null
    requireDeviceApproval.value = true
    currentDeviceTrusted.value = false
    canReadSecrets.value = false
    deviceCount.value = 0
    trustedDeviceCount.value = 0
    providers.value = []
    currentSessionId.value = null
    devices.value = []
    hasLocalRecoveryCode.value = false
    hasMasterRecoveryCode.value = false
    legacyKeyMismatch.value = false
    localKeyMatchesCloud.value = false
    syncEnabled.value = false
    autoSyncOptedOut.value = false
    providerToggles.value = defaultProviderMap(true)
    localLoggedIn.value = defaultProviderMap(false)
  }

  async function refreshStatus(): Promise<boolean> {
    if (demoMode.value) return true
    loading.value = true
    error.value = null
    try {
      const snap = await invoke<AccountBindingStatusSnapshot>('mov_cred_status')
      applySnapshot(snap)
      return true
    } catch (e: any) {
      error.value = String(e)
      log.warn('mov_cred_status failed:', e)
      return false
    } finally {
      loading.value = false
    }
  }

  async function unlock(recoveryCode: string, requireApproval = false): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      keyId.value = keyId.value || 'demo-key-id'
      hasLocalRecoveryCode.value = true
      hasMasterRecoveryCode.value = true
      legacyKeyMismatch.value = false
      localKeyMatchesCloud.value = true
      currentDeviceTrusted.value = true
      canReadSecrets.value = true
      syncEnabled.value = true
      toast.success('已开启平台登录态加密同步')
      return true
    }
    busy.value = true
    error.value = null
    try {
      await invoke('mov_cred_unlock', {
        recoveryCode,
        requireDeviceApproval: requireApproval,
      })
      await refreshStatus()
      return true
    } catch (e: any) {
      const msg = String(e)
      error.value = msg
      toast.error(msg)
      return false
    } finally {
      busy.value = false
    }
  }

  async function enableWithMasterKey(silent = false): Promise<boolean> {
    const toast = useToastStore()
    const ok = await unlock('', false)
    if (!ok) return false
    if (demoMode.value) return true
    try {
      const uploadedRes = await invoke<{ uploaded: CredProvider[] }>('mov_cred_sync_now')
      const restoredRes = await invoke<RestoreSummary>('mov_cred_restore', { overwriteExisting: false })
      if ((restoredRes.restored?.length ?? 0) > 0) {
        const auth = useAuthStore()
        await auth.checkStatus()
        for (const p of restoredRes.restored) {
          if (p !== 'qq') {
            window.dispatchEvent(new CustomEvent(AUTH_CHANGED_EVENT, { detail: { platform: p } }))
          }
        }
      }
      await refreshStatus()
      if (!silent) {
        const up = uploadedRes.uploaded?.length ?? 0
        const down = restoredRes.restored?.length ?? 0
        if (up > 0 || down > 0) {
          const parts: string[] = []
          if (up > 0) parts.push(`已上传 ${up} 个平台`)
          if (down > 0) parts.push(`已恢复 ${down} 个平台`)
          toast.success(`平台登录态已同步（${parts.join('，')}）`)
        } else {
          toast.success('已开启平台登录态加密同步')
        }
      }
    } catch (e: any) {
      if (!silent) toast.error(String(e))
    }
    return true
  }

  async function autoSyncWithMasterKey(autoEnableIfNoCloudVault = false): Promise<void> {
    if (demoMode.value) return
    const ok = await refreshStatus()
    if (!ok || autoSyncOptedOut.value || !hasMasterRecoveryCode.value || legacyKeyMismatch.value) return
    const anyLocal = Object.values(localLoggedIn.value).some(Boolean)
    if (hasCloudVault.value) {
      // Cloud already has platform credentials encrypted with this master recovery code -> restore silently!
      try {
        const res = await invoke<RestoreSummary>('mov_cred_restore', { overwriteExisting: false })
        if ((res.restored?.length ?? 0) > 0) {
          const auth = useAuthStore()
          await auth.checkStatus()
          for (const p of res.restored) {
            if (p !== 'qq') {
              window.dispatchEvent(new CustomEvent(AUTH_CHANGED_EVENT, { detail: { platform: p } }))
            }
          }
          useToastStore().success(`已自动恢复 ${res.restored.length} 个平台登录`)
        }
        await refreshStatus()
      } catch (e) {
        log.warn('autoSyncWithMasterKey restore skipped:', e)
      }
    } else if (autoEnableIfNoCloudVault && anyLocal) {
      await enableWithMasterKey(true)
    }
  }

  async function setSyncEnabled(enabled: boolean): Promise<boolean> {
    if (demoMode.value) {
      syncEnabled.value = enabled
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_set_sync_enabled', { enabled })
      syncEnabled.value = enabled
      autoSyncOptedOut.value = !enabled
      return true
    } catch (e: any) {
      useToastStore().error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function setProviderEnabled(provider: CredProvider, enabled: boolean): Promise<boolean> {
    if (demoMode.value) {
      providerToggles.value = { ...providerToggles.value, [provider]: enabled }
      return true
    }
    try {
      await invoke('mov_cred_set_provider_enabled', { provider, enabled })
      providerToggles.value = { ...providerToggles.value, [provider]: enabled }
      return true
    } catch (e: any) {
      useToastStore().error(String(e))
      return false
    }
  }

  async function setRequireApproval(requireApproval: boolean): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      requireDeviceApproval.value = requireApproval
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_set_require_approval', {
        requireDeviceApproval: requireApproval,
      })
      requireDeviceApproval.value = requireApproval
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function syncNow(): Promise<CredProvider[]> {
    const toast = useToastStore()
    if (demoMode.value) {
      const uploaded = CRED_PROVIDERS.filter(
        p => providerToggles.value[p.key] && localLoggedIn.value[p.key],
      ).map(p => p.key)
      toast.success(uploaded.length ? `已同步 ${uploaded.length} 个平台凭据` : '没有可上传的平台登录')
      return uploaded
    }
    busy.value = true
    try {
      const res = await invoke<{ uploaded: CredProvider[] }>('mov_cred_sync_now')
      const uploaded = res.uploaded ?? []
      await refreshStatus()
      if (uploaded.length > 0) {
        toast.success(`已加密上传 ${uploaded.length} 个平台凭据`)
      } else {
        toast.show('当前没有已登录且开启同步的平台', 'info')
      }
      return uploaded
    } catch (e: any) {
      toast.error(String(e))
      return []
    } finally {
      busy.value = false
    }
  }

  async function restore(overwriteExisting = false): Promise<RestoreSummary | null> {
    const toast = useToastStore()
    const auth = useAuthStore()
    if (demoMode.value) {
      toast.success('已从云端恢复 4 个平台登录')
      return { restored: ['bilibili', 'netease', 'qq', 'youtube'], skipped: [], failed: {} }
    }
    busy.value = true
    try {
      const res = await invoke<RestoreSummary>('mov_cred_restore', {
        overwriteExisting,
      })
      if (res.restored.length > 0) {
        await auth.checkStatus()
        for (const p of res.restored) {
          if (p !== 'qq') {
            window.dispatchEvent(new CustomEvent(AUTH_CHANGED_EVENT, { detail: { platform: p } }))
          }
        }
      }
      await refreshStatus()
      const failedCount = Object.keys(res.failed || {}).length
      if (res.restored.length > 0) {
        toast.success(
          failedCount > 0
            ? `已恢复 ${res.restored.length} 个平台，${failedCount} 个失败`
            : `已恢复 ${res.restored.length} 个平台登录`,
        )
      } else if (failedCount > 0) {
        toast.error(`恢复失败：${Object.values(res.failed)[0]}`)
      } else if (res.skipped.length > 0) {
        toast.show('本机已有对应平台登录，未覆盖', 'info')
      } else {
        toast.show('云端暂无可恢复的平台凭据', 'info')
      }
      return res
    } catch (e: any) {
      toast.error(String(e))
      return null
    } finally {
      busy.value = false
    }
  }

  async function deleteProvider(provider: CredProvider): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      providers.value = providers.value.filter(p => p.provider !== provider)
      toast.success('已移除云端凭据')
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_delete_provider', { provider })
      await refreshStatus()
      toast.success('已删除该平台云端凭据')
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function deleteAll(): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      keyId.value = null
      providers.value = []
      hasLocalRecoveryCode.value = false
      syncEnabled.value = false
      currentDeviceTrusted.value = false
      toast.success('已清空云端凭据')
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_delete_all')
      await refreshStatus()
      toast.success('已清空云端凭据并重置本机密钥')
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function requestApproval(): Promise<ApprovalRequestResult | null> {
    const toast = useToastStore()
    if (demoMode.value) {
      return {
        sessionId: 'demo-session',
        verifyCode: '482917',
        expiresAt: Date.now() + 600_000,
        keyId: keyId.value || 'demo-key-id',
      }
    }
    busy.value = true
    try {
      return await invoke<ApprovalRequestResult>('mov_cred_request_approval')
    } catch (e: any) {
      toast.error(String(e))
      return null
    } finally {
      busy.value = false
    }
  }

  async function pollApproval(): Promise<ApprovalPollResult | null> {
    if (demoMode.value) {
      return {
        status: 'pending',
        verifyCode: '482917',
        expiresAt: Date.now() + 600_000,
        currentDeviceTrusted: false,
        keyId: keyId.value,
      }
    }
    try {
      const res = await invoke<ApprovalPollResult>('mov_cred_poll_approval')
      if (res.status === 'approved') {
        await refreshStatus()
      }
      return res
    } catch (e: any) {
      log.warn('mov_cred_poll_approval failed:', e)
      throw e
    }
  }

  async function approveDevice(sessionId: string, targetPublicKey: string): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      devices.value = devices.value.map(d =>
        d.id === sessionId ? { ...d, credTrusted: true, pendingApproval: null } : d,
      )
      trustedDeviceCount.value = devices.value.filter(d => d.credTrusted).length
      toast.success('已确认新设备授权')
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_approve_device', { sessionId, targetPublicKey })
      await refreshStatus()
      toast.success('已确认新设备授权')
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function rejectDevice(sessionId: string): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      devices.value = devices.value.map(d =>
        d.id === sessionId ? { ...d, pendingApproval: null } : d,
      )
      toast.show('已拒绝设备请求', 'info')
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_reject_device', { sessionId })
      await refreshStatus()
      toast.show('已拒绝设备请求', 'info')
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  async function revokeDevice(sessionId: string): Promise<boolean> {
    const toast = useToastStore()
    if (demoMode.value) {
      devices.value = devices.value.filter(d => d.id !== sessionId)
      deviceCount.value = devices.value.length
      trustedDeviceCount.value = devices.value.filter(d => d.credTrusted).length
      toast.success('已撤销该设备')
      return true
    }
    busy.value = true
    try {
      await invoke('mov_cred_revoke_device', { sessionId })
      await refreshStatus()
      toast.success('已撤销该设备')
      return true
    } catch (e: any) {
      toast.error(String(e))
      return false
    } finally {
      busy.value = false
    }
  }

  return {
    loaded,
    loading,
    busy,
    error,
    account,
    keyId,
    requireDeviceApproval,
    currentDeviceTrusted,
    canReadSecrets,
    deviceCount,
    trustedDeviceCount,
    providers,
    currentSessionId,
    devices,
    hasLocalRecoveryCode,
    hasMasterRecoveryCode,
    legacyKeyMismatch,
    localKeyMatchesCloud,
    syncEnabled,
    providerToggles,
    localLoggedIn,
    hasCloudVault,
    isUnlocked,
    pendingApprovalDevices,
    providerMetaMap,
    applyDemoState,
    reset,
    refreshStatus,
    unlock,
    enableWithMasterKey,
    autoSyncWithMasterKey,
    setSyncEnabled,
    setProviderEnabled,
    setRequireApproval,
    syncNow,
    restore,
    deleteProvider,
    deleteAll,
    requestApproval,
    pollApproval,
    approveDevice,
    rejectDevice,
    revokeDevice,
  }
})
