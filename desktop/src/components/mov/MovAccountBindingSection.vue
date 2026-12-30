<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { writeText } from '@tauri-apps/plugin-clipboard-manager'
import {
  CRED_PROVIDERS,
  credProviderLabel,
  generateRecoveryCode,
  useAccountBindingStore,
  type ApprovalRequestResult,
  type AuthorizedDevice,
  type CredProvider,
} from '@/stores/accountBinding'
import { useSyncStore } from '@/stores/sync'
import { useSettingsStore } from '@/stores/settings'
import { useToastStore } from '@/stores/toast'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const emit = defineEmits<{
  requestUpgrade: []
  requestUnlock: []
  requestViewRecovery: []
}>()

const { t } = useI18n()
const syncStore = useSyncStore()
const settings = useSettingsStore()
const binding = useAccountBindingStore()
const toast = useToastStore()
const visibleCredProviders = computed(() =>
  CRED_PROVIDERS
    .filter(item => settings.isSourceEnabled(item.key))
    .map(item => ({ key: item.key, label: credProviderLabel(item.key) })),
)

// 初次设置弹窗
const setupDialogOpen = ref(false)
const generatedCode = ref('')
const savedCodeConfirmed = ref(false)

// 解锁弹窗（旧设备确认 / 输入恢复码）
const unlockDialogOpen = ref(false)
const unlockTab = ref<'approve' | 'code'>('approve')
const recoveryInput = ref('')
const approvalRequest = ref<ApprovalRequestResult | null>(null)
const approvalState = ref<'idle' | 'waiting' | 'rejected' | 'expired' | 'error'>('idle')
const approvalError = ref('')
let pollTimer: number | null = null

// 设备管理弹窗
const devicesDialogOpen = ref(false)

// 清空确认弹窗
const clearDialogOpen = ref(false)

const mainChecked = computed(() => binding.isUnlocked && binding.syncEnabled)

const encryptionTag = computed(() => {
  const { authMode, vault } = syncStore.webdav
  if (authMode === 'e2ee-v2' && (vault === 'on' || vault === 'pending')) {
    return t('settings.e2ee_tag_on')
  }
  if (vault === 'on') return t('settings.e2ee_tag_v1')
  if (vault === 'locked') return t('settings.e2ee_tag_locked')
  if (vault === 'pending') return t('settings.e2ee_tag_on')
  return t('settings.e2ee_tag_off')
})

const devicesSummaryDesc = computed(() => {
  const countPart = binding.deviceCount > 0
    ? t('account_binding.devices_count_short', { count: binding.deviceCount })
    : t('account_binding.devices_manage_short')
  return `${countPart} · ${encryptionTag.value}`
})

const statusDesc = computed(() => {
  if (binding.loading && !binding.loaded) return t('account_binding.status_loading')
  if (!binding.hasMasterRecoveryCode && !binding.isUnlocked) {
    return t('account_binding.status_need_e2ee')
  }
  if (binding.legacyKeyMismatch) {
    return t('account_binding.status_legacy_mismatch')
  }
  if (!binding.hasCloudVault) {
    return t('account_binding.status_ready')
  }
  if (!binding.syncEnabled) {
    return t('account_binding.status_paused')
  }
  const syncedCount = binding.providers.length
  return syncedCount > 0
    ? t('account_binding.status_synced_count', { count: syncedCount })
    : t('account_binding.status_enabled_empty')
})

function formatVerifyCode(code: string | null | undefined): string {
  const digits = String(code ?? '').replace(/\D/g, '')
  if (digits.length === 6) return `${digits.slice(0, 3)} ${digits.slice(3)}`
  return code ?? ''
}

function formatTime(ms: number): string {
  if (!ms) return ''
  return new Date(ms).toLocaleString()
}

function platformIcon(platform: string): string {
  switch (platform) {
    case 'android':
      return 'smartphone'
    case 'desktop':
      return 'computer'
    case 'web':
      return 'language'
    default:
      return 'devices'
  }
}

function stopApprovalPoll() {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

async function copyCode(text: string) {
  try {
    await writeText(text)
    toast.success(t('settings.recovery_copied'))
  } catch {
    try {
      await navigator.clipboard.writeText(text)
      toast.success(t('settings.recovery_copied'))
    } catch {
      toast.error(t('account_binding.copy_manual_error'))
    }
  }
}

function handleMainToggle(event: Event) {
  const input = event.target as HTMLInputElement
  const wantEnable = input.checked
  input.checked = mainChecked.value

  if (wantEnable) {
    if (binding.legacyKeyMismatch) {
      openLegacyUnlockDialog()
    } else if (!binding.hasMasterRecoveryCode) {
      if (syncStore.webdav.vault === 'locked') {
        emit('requestUnlock')
      } else {
        emit('requestUpgrade')
      }
    } else if (!binding.isUnlocked) {
      void binding.enableWithMasterKey(false)
    } else {
      void binding.setSyncEnabled(true)
    }
  } else {
    void binding.setSyncEnabled(false)
  }
}

function openLegacyUnlockDialog() {
  recoveryInput.value = ''
  unlockTab.value = 'code'
  unlockDialogOpen.value = true
}

function openSetupDialog() {
  generatedCode.value = generateRecoveryCode()
  savedCodeConfirmed.value = false
  setupDialogOpen.value = true
}

async function confirmSetup() {
  if (!savedCodeConfirmed.value || !generatedCode.value) return
  const ok = await binding.unlock(generatedCode.value, true)
  if (ok) {
    setupDialogOpen.value = false
    generatedCode.value = ''
  }
}

function openUnlockDialog() {
  recoveryInput.value = ''
  approvalError.value = ''
  approvalRequest.value = null
  approvalState.value = 'idle'
  unlockTab.value = 'approve'
  unlockDialogOpen.value = true
  void startDeviceApproval()
}

function closeUnlockDialog() {
  stopApprovalPoll()
  unlockDialogOpen.value = false
  approvalRequest.value = null
  approvalState.value = 'idle'
  approvalError.value = ''
  recoveryInput.value = ''
}

async function startDeviceApproval() {
  stopApprovalPoll()
  approvalError.value = ''
  approvalState.value = 'waiting'
  const res = await binding.requestApproval()
  if (!res) {
    approvalState.value = 'error'
    approvalError.value = t('account_binding.approval_start_failed')
    return
  }
  approvalRequest.value = res
  pollTimer = window.setInterval(() => {
    void pollOnce()
  }, 2500)
}

async function pollOnce() {
  if (!unlockDialogOpen.value || unlockTab.value !== 'approve') return
  try {
    const res = await binding.pollApproval()
    if (!res) return
    if (res.status === 'approved') {
      stopApprovalPoll()
      unlockDialogOpen.value = false
      toast.success(t('account_binding.approval_unlocked_toast'))
    } else if (res.status === 'rejected') {
      stopApprovalPoll()
      approvalState.value = 'rejected'
    } else if (res.status === 'none') {
      stopApprovalPoll()
      approvalState.value = 'expired'
    }
  } catch (e: any) {
    stopApprovalPoll()
    approvalState.value = 'error'
    approvalError.value = String(e)
  }
}

async function confirmCodeUnlock() {
  if (!recoveryInput.value.trim()) return
  const ok = await binding.unlock(recoveryInput.value.trim(), binding.requireDeviceApproval)
  if (ok) {
    closeUnlockDialog()
  }
}

function openDevicesDialog() {
  devicesDialogOpen.value = true
  void binding.refreshStatus()
}

async function handleApproveDevice(device: AuthorizedDevice) {
  if (!device.pendingApproval) return
  await binding.approveDevice(device.id, device.pendingApproval.publicKey)
}

async function handleClearAll() {
  const ok = await binding.deleteAll()
  if (ok) {
    clearDialogOpen.value = false
  }
}

function providerStatusText(key: CredProvider): string {
  const local = binding.localLoggedIn[key]
  const cloud = binding.providerMetaMap[key]
  const parts: string[] = [local ? t('account_binding.local_signed_in') : t('account_binding.local_signed_out')]
  if (cloud) {
    parts.push(t('account_binding.cloud_rev', { rev: cloud.revision }))
  } else {
    parts.push(t('account_binding.cloud_none'))
  }
  return parts.join(' · ')
}

onMounted(() => {
  if (syncStore.isMovCloudConnected) {
    void binding.refreshStatus()
  }
})

watch(
  () => [syncStore.isMovCloudConnected, syncStore.webdav.username],
  ([connected]) => {
    if (connected) {
      void binding.refreshStatus()
    } else {
      stopApprovalPoll()
      binding.reset()
    }
  },
)

onBeforeUnmount(() => {
  stopApprovalPoll()
})
</script>

<template>
  <template v-if="syncStore.isMovCloudConnected">
    <!-- 主开关：同步平台登录态 -->
    <div class="cred-card">
      <div class="cred-icon-wrap">
        <span class="material-symbols-rounded">key</span>
      </div>
      <div class="cred-info">
        <div class="cred-title">{{ t('account_binding.title') }}</div>
        <div class="cred-desc">{{ statusDesc }}</div>
        <div v-if="binding.legacyKeyMismatch || (!mainChecked && binding.providers.length > 0)" class="cred-inline-actions">
          <button v-if="binding.legacyKeyMismatch" class="cred-chip primary" type="button" :disabled="binding.busy" @click="openLegacyUnlockDialog">
            {{ t('account_binding.enter_legacy_code') }}
          </button>
          <button class="cred-chip danger" type="button" :disabled="binding.busy" @click="clearDialogOpen = true">
            {{ binding.legacyKeyMismatch ? t('account_binding.clear_use_master') : t('account_binding.clear_cloud_short') }}
          </button>
        </div>
      </div>
      <label class="cred-switch" :aria-label="t('account_binding.title')">
        <input
          type="checkbox"
          :checked="mainChecked"
          :disabled="binding.busy"
          @change="handleMainToggle"
        />
        <span class="track"><span class="thumb"></span></span>
      </label>
    </div>

    <!-- 4 平台开关 + 同步/恢复/清空按钮 -->
    <div v-if="mainChecked" class="cred-card cred-panel">
      <div class="cred-provider-grid">
        <div
          v-for="item in visibleCredProviders"
          :key="item.key"
          class="cred-provider-row"
        >
          <MovSourceMark :source="item.key" :size="18" colored />
          <div class="cred-provider-copy">
            <span class="cred-provider-name">{{ item.label }}</span>
            <span class="cred-provider-meta">{{ providerStatusText(item.key) }}</span>
          </div>
          <label class="cred-switch sm" :aria-label="t('account_binding.sync_provider_aria', { label: item.label })">
            <input
              type="checkbox"
              :checked="binding.providerToggles[item.key]"
              :disabled="binding.busy"
              @change="binding.setProviderEnabled(item.key, ($event.target as HTMLInputElement).checked)"
            />
            <span class="track"><span class="thumb"></span></span>
          </label>
        </div>
      </div>
      <div class="cred-toolbar">
        <button
          class="cred-chip primary"
          type="button"
          :disabled="binding.busy"
          @click="binding.syncNow()"
        >
          <span class="material-symbols-rounded">cloud_upload</span>
          <span>{{ t('settings.sync_now') }}</span>
        </button>
        <button
          class="cred-chip"
          type="button"
          :disabled="binding.busy || binding.providers.length === 0"
          @click="binding.restore(false)"
        >
          <span class="material-symbols-rounded">cloud_download</span>
          <span>{{ t('account_binding.restore_from_cloud') }}</span>
        </button>
        <button
          v-if="binding.providers.length > 0"
          class="cred-chip"
          type="button"
          :disabled="binding.busy"
          @click="binding.restore(true)"
        >
          <span>{{ t('account_binding.overwrite_restore') }}</span>
        </button>
        <button
          v-if="binding.providers.length > 0"
          class="cred-chip danger"
          style="margin-left: auto"
          type="button"
          :disabled="binding.busy"
          @click="clearDialogOpen = true"
        >
          <span>{{ t('account_binding.clear_cloud_short') }}</span>
        </button>
      </div>
    </div>

    <!-- 已登录设备（合并加密状态与恢复码入口） -->
    <div class="cred-card clickable" @click="openDevicesDialog">
      <div class="cred-icon-wrap">
        <span class="material-symbols-rounded">verified</span>
      </div>
      <div class="cred-info">
        <div class="cred-title">{{ t('account_binding.devices_title') }}</div>
        <div class="cred-desc">{{ devicesSummaryDesc }}</div>
      </div>
      <div style="display:flex;gap:6px;flex-shrink:0" @click.stop>
        <button
          v-if="syncStore.webdav.vault === 'off'"
          class="cred-chip"
          type="button"
          :disabled="syncStore.isSyncing"
          @click="emit('requestUpgrade')"
        >{{ t('settings.e2ee_enable') }}</button>
        <button
          v-if="syncStore.webdav.vault === 'locked'"
          class="cred-chip primary"
          type="button"
          :disabled="syncStore.isSyncing"
          @click="emit('requestUnlock')"
        >{{ t('settings.e2ee_enter_recovery') }}</button>
        <button
          v-if="syncStore.webdav.authMode !== 'e2ee-v2' && syncStore.webdav.vault === 'on'"
          class="cred-chip"
          type="button"
          :disabled="syncStore.isSyncing"
          @click="emit('requestUpgrade')"
        >{{ t('settings.e2ee_bind_password') }}</button>
        <button
          v-if="syncStore.webdav.vault === 'on' || syncStore.webdav.vault === 'pending'"
          class="cred-chip"
          type="button"
          :disabled="syncStore.isSyncing"
          @click="emit('requestViewRecovery')"
        >{{ t('settings.e2ee_view_recovery') }}</button>
        <button class="cred-chip" type="button" @click="openDevicesDialog">{{ t('account_binding.manage') }}</button>
      </div>
    </div>

    <!-- 弹窗：首次生成凭据恢复码 -->
    <Teleport to="body">
      <div v-if="setupDialogOpen" class="cred-overlay" @click.self="setupDialogOpen = false">
        <section class="cred-dialog" role="dialog" aria-modal="true" :aria-label="t('account_binding.setup_title')">
          <h3>{{ t('account_binding.setup_title') }}</h3>
          <p class="cred-dialog-desc">
            {{ t('account_binding.setup_desc') }}
          </p>
          <div class="cred-code-box">
            <code>{{ generatedCode }}</code>
            <button class="cred-chip" type="button" @click="copyCode(generatedCode)">{{ t('settings.copy') }}</button>
          </div>
          <label class="cred-checkbox">
            <input type="checkbox" v-model="savedCodeConfirmed" />
            <span>{{ t('account_binding.setup_confirm') }}</span>
          </label>
          <div class="cred-dialog-actions">
            <button class="cred-btn" type="button" @click="setupDialogOpen = false">{{ t('settings.cancel') }}</button>
            <button
              class="cred-btn primary"
              type="button"
              :disabled="!savedCodeConfirmed || binding.busy"
              @click="confirmSetup"
            >
              {{ t('account_binding.setup_submit') }}
            </button>
          </div>
        </section>
      </div>

      <!-- 弹窗：解锁本机（双标签） -->
      <div v-if="unlockDialogOpen" class="cred-overlay" @click.self="closeUnlockDialog">
        <section class="cred-dialog" role="dialog" aria-modal="true" :aria-label="t('account_binding.unlock_title')">
          <h3>{{ t('account_binding.unlock_title') }}</h3>
          <div class="cred-tabs">
            <button
              type="button"
              :class="{ active: unlockTab === 'approve' }"
              @click="unlockTab = 'approve'; if (!approvalRequest) startDeviceApproval()"
            >
              {{ t('account_binding.tab_approve') }}
            </button>
            <button
              type="button"
              :class="{ active: unlockTab === 'code' }"
              @click="unlockTab = 'code'; stopApprovalPoll()"
            >
              {{ t('settings.e2ee_enter_recovery') }}
            </button>
          </div>

          <template v-if="unlockTab === 'approve'">
            <p class="cred-dialog-desc">
              {{ t('account_binding.approve_desc') }}
            </p>
            <div v-if="approvalRequest && approvalState === 'waiting'" class="cred-verify-box">
              <div class="cred-verify-code">{{ formatVerifyCode(approvalRequest.verifyCode) }}</div>
              <div class="cred-verify-hint">{{ t('account_binding.approve_waiting') }}</div>
            </div>
            <div v-else-if="approvalState === 'rejected'" class="cred-alert error">
              {{ t('account_binding.approve_rejected') }}
            </div>
            <div v-else-if="approvalState === 'expired'" class="cred-alert">
              {{ t('account_binding.approve_expired') }}
            </div>
            <div v-else-if="approvalState === 'error'" class="cred-alert error">
              {{ approvalError || t('account_binding.request_failed') }}
            </div>
            <div class="cred-dialog-actions">
              <button class="cred-btn" type="button" @click="closeUnlockDialog">{{ t('settings.cancel') }}</button>
              <button
                class="cred-btn primary"
                type="button"
                :disabled="binding.busy"
                @click="startDeviceApproval"
              >
                {{ t('account_binding.request_new_code') }}
              </button>
            </div>
          </template>

          <template v-else>
            <p class="cred-dialog-desc">
              {{ t('account_binding.code_desc') }}
            </p>
            <input
              v-model="recoveryInput"
              class="cred-input"
              type="password"
              autocomplete="off"
              :placeholder="t('settings.key_restore_placeholder')"
              @keydown.enter="confirmCodeUnlock"
            />
            <div class="cred-dialog-actions">
              <button class="cred-btn" type="button" @click="closeUnlockDialog">{{ t('settings.cancel') }}</button>
              <button
                class="cred-btn primary"
                type="button"
                :disabled="!recoveryInput.trim() || binding.busy"
                @click="confirmCodeUnlock"
              >
                {{ t('onboarding.unlock') }}
              </button>
            </div>
          </template>
        </section>
      </div>

      <!-- 弹窗：已授权设备管理 -->
      <div v-if="devicesDialogOpen" class="cred-overlay" @click.self="devicesDialogOpen = false">
        <section class="cred-dialog wide" role="dialog" aria-modal="true" :aria-label="t('account_binding.authorized_devices')">
          <div class="cred-dialog-head">
            <h3>{{ t('account_binding.authorized_devices') }}</h3>
            <button class="cred-chip" type="button" :disabled="binding.loading" @click="binding.refreshStatus()">
              {{ t('account_binding.refresh') }}
            </button>
          </div>
          <div v-if="binding.devices.length === 0" class="cred-dialog-desc">{{ t('account_binding.no_devices') }}</div>
          <div v-else class="cred-device-list">
            <div v-for="device in binding.devices" :key="device.id" class="cred-device-item">
              <div class="cred-device-main">
                <span class="material-symbols-rounded cred-device-icon">{{ platformIcon(device.platform) }}</span>
                <div class="cred-device-copy">
                  <div class="cred-device-name">
                    <span>{{ device.deviceName }}</span>
                    <span v-if="device.isCurrent" class="cred-badge">{{ t('account_binding.current_device') }}</span>
                    <span v-if="device.credTrusted" class="cred-badge trusted">{{ t('account_binding.trusted') }}</span>
                  </div>
                  <div class="cred-device-meta">
                    {{ t('account_binding.last_active', { time: formatTime(device.lastUsedAt) || t('time.just_now') }) }}
                  </div>
                </div>
                <button
                  v-if="!device.isCurrent"
                  class="cred-chip danger"
                  type="button"
                  :disabled="binding.busy"
                  @click="binding.revokeDevice(device.id)"
                >
                  {{ t('account_binding.revoke') }}
                </button>
              </div>

              <div v-if="device.pendingApproval && !device.isCurrent" class="cred-pending-bar">
                <div>
                  <div class="cred-pending-label">{{ t('account_binding.pending_code') }}</div>
                  <div class="cred-pending-code">{{ formatVerifyCode(device.pendingApproval.verifyCode) }}</div>
                </div>
                <div class="cred-pending-actions">
                  <button
                    class="cred-chip"
                    type="button"
                    :disabled="binding.busy"
                    @click="binding.rejectDevice(device.id)"
                  >
                    {{ t('account_binding.reject') }}
                  </button>
                  <button
                    class="cred-chip primary"
                    type="button"
                    :disabled="binding.busy || !binding.isUnlocked"
                    @click="handleApproveDevice(device)"
                  >
                    {{ t('account_binding.confirm_approve') }}
                  </button>
                </div>
              </div>
            </div>
          </div>
          <div class="cred-dialog-actions">
            <button class="cred-btn primary" type="button" @click="devicesDialogOpen = false">{{ t('bili_parts.done') }}</button>
          </div>
        </section>
      </div>

      <!-- 弹窗：清空云端凭据确认 -->
      <div v-if="clearDialogOpen" class="cred-overlay" @click.self="clearDialogOpen = false">
        <section class="cred-dialog" role="alertdialog" aria-modal="true" :aria-label="t('account_binding.clear_title')">
          <h3>{{ t('account_binding.clear_confirm_title') }}</h3>
          <p class="cred-dialog-desc">
            {{ t('account_binding.clear_confirm_desc') }}
          </p>
          <div class="cred-dialog-actions">
            <button class="cred-btn" type="button" @click="clearDialogOpen = false">{{ t('settings.cancel') }}</button>
            <button
              class="cred-btn danger"
              type="button"
              :disabled="binding.busy"
              @click="handleClearAll"
            >
              {{ t('account_binding.clear_confirm_btn') }}
            </button>
          </div>
        </section>
      </div>
    </Teleport>
  </template>
</template>

<style scoped lang="scss">
.cred-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  margin-left: 54px;
  margin-bottom: 8px;
  border-radius: var(--radius-lg, 14px);
  background: var(--md-surface-container-low, var(--mov-surface));
  border: 1px solid var(--mov-line, transparent);
  transition: background 150ms ease;

  &.clickable {
    cursor: pointer;
    &:hover {
      background: var(--md-surface-container-high, var(--mov-hover));
    }
  }
}

.cred-panel {
  flex-direction: column;
  align-items: stretch;
  gap: 12px;
}

.cred-icon-wrap {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md, 10px);
  background: var(--md-surface-container-high, var(--mov-surface));
  color: var(--md-on-surface-variant, var(--mov-sub));
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;

  &.danger {
    color: var(--md-error, #ffb4ab);
    background: color-mix(in srgb, var(--md-error, #ffb4ab) 12%, transparent);
  }
}

.cred-info {
  flex: 1;
  min-width: 0;
}

.cred-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
  color: var(--md-on-surface, var(--mov-text));
}

.cred-desc {
  font-size: 12px;
  color: var(--md-on-surface-variant, var(--mov-sub));
  margin-top: 2px;
  line-height: 1.45;
}

.cred-inline-actions {
  margin-top: 8px;
  display: flex;
  gap: 8px;
}

.cred-provider-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.cred-provider-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--md-surface-container, var(--mov-side-bg));
  border: 1px solid var(--mov-line, transparent);
}

.cred-provider-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cred-provider-name {
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface, var(--mov-text));
}

.cred-provider-meta {
  font-size: 11px;
  color: var(--md-on-surface-variant, var(--mov-sub));
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cred-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.cred-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
  font-family: inherit;
  background: var(--md-surface-container-highest, var(--mov-surface));
  color: var(--md-on-surface-variant, var(--mov-low));
  border: 1px solid var(--md-outline-variant, var(--mov-line));
  cursor: pointer;
  white-space: nowrap;
  transition: opacity 150ms ease, background 150ms ease;

  .material-symbols-rounded {
    font-size: 15px;
  }

  &:hover:not(:disabled) {
    background: var(--md-surface-variant, var(--mov-hover));
  }

  &.primary {
    background: var(--md-primary, var(--mov-gold));
    color: var(--md-on-primary, var(--mov-gold-ink));
    border-color: transparent;

    &:hover:not(:disabled) {
      opacity: 0.9;
    }
  }

  &.danger {
    color: var(--md-error, #ffb4ab);
    border-color: color-mix(in srgb, var(--md-error, #ffb4ab) 40%, transparent);

    &:hover:not(:disabled) {
      background: color-mix(in srgb, var(--md-error, #ffb4ab) 12%, transparent);
    }
  }

  &:disabled {
    opacity: 0.48;
    cursor: not-allowed;
  }
}

.cred-badge {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  background: var(--md-surface-container-highest, var(--mov-surface));
  color: var(--md-on-surface-variant, var(--mov-sub));

  &.trusted {
    background: color-mix(in srgb, var(--md-primary, var(--mov-gold)) 16%, transparent);
    color: var(--md-primary, var(--mov-gold));
  }

  &.pending {
    background: color-mix(in srgb, var(--mov-gold, #ffbc83) 22%, transparent);
    color: var(--mov-gold, #ffbc83);
  }
}

.cred-switch {
  position: relative;
  flex-shrink: 0;
  cursor: pointer;

  input {
    display: none;
  }

  .track {
    display: flex;
    align-items: center;
    width: 52px;
    height: 32px;
    border-radius: 16px;
    background: var(--md-surface-container-highest);
    border: 2px solid var(--md-outline);
    position: relative;
    transition: background 200ms ease, border-color 200ms ease;
  }

  .thumb {
    position: absolute;
    width: 16px;
    height: 16px;
    border-radius: 50%;
    background: var(--md-outline);
    top: 50%;
    left: 6px;
    transform: translateY(-50%);
    transition: left 200ms ease, width 200ms ease, height 200ms ease, background 200ms ease;
  }

  input:checked + .track {
    background: var(--md-primary, var(--mov-gold));
    border-color: var(--md-primary, var(--mov-gold));

    .thumb {
      left: 22px;
      width: 24px;
      height: 24px;
      background: var(--md-on-primary, var(--mov-gold-ink));
    }
  }

  &.sm {
    .track {
      width: 40px;
      height: 24px;
      border-radius: 12px;
    }

    .thumb {
      width: 12px;
      height: 12px;
      left: 4px;
    }

    input:checked + .track .thumb {
      left: 18px;
      width: 16px;
      height: 16px;
    }
  }
}

.cred-overlay {
  position: fixed;
  inset: 0;
  z-index: 10000;
  background: rgba(0, 0, 0, 0.52);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: center;
  justify-content: center;
}

.cred-dialog {
  width: min(420px, 92vw);
  max-height: 84vh;
  overflow: auto;
  padding: 22px 24px;
  border-radius: var(--radius-xl, 20px);
  background: var(--md-surface-container-high, var(--mov-surface));
  color: var(--md-on-surface, var(--mov-text));
  border: 1px solid var(--mov-line, transparent);
  box-shadow: 0 12px 36px rgba(0, 0, 0, 0.28);

  &.wide {
    width: min(520px, 92vw);
  }

  h3 {
    margin: 0 0 12px;
    font-size: 17px;
    font-weight: 600;
  }
}

.cred-dialog-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;

  h3 {
    margin: 0;
  }
}

.cred-dialog-desc {
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.5;
  color: var(--md-on-surface-variant, var(--mov-sub));
}

.cred-code-box {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border-radius: 10px;
  background: var(--md-surface, var(--mov-base));
  border: 1px solid var(--mov-line, transparent);
  margin-bottom: 12px;

  code {
    flex: 1;
    user-select: text;
    overflow-wrap: anywhere;
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 12px;
    line-height: 1.5;
  }
}

.cred-checkbox {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  cursor: pointer;
}

.cred-tabs {
  display: flex;
  gap: 6px;
  padding: 4px;
  border-radius: 999px;
  background: var(--md-surface, var(--mov-base));
  margin-bottom: 14px;

  button {
    flex: 1;
    border: 0;
    padding: 7px 10px;
    border-radius: 999px;
    font-size: 12px;
    font-weight: 500;
    font-family: inherit;
    background: transparent;
    color: var(--md-on-surface-variant, var(--mov-sub));
    cursor: pointer;

    &.active {
      background: var(--md-primary, var(--mov-gold));
      color: var(--md-on-primary, var(--mov-gold-ink));
    }
  }
}

.cred-verify-box {
  text-align: center;
  padding: 18px 14px;
  border-radius: 12px;
  background: var(--md-surface, var(--mov-base));
  border: 1px solid var(--mov-line, transparent);
  margin-bottom: 10px;
}

.cred-verify-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 28px;
  font-weight: 700;
  letter-spacing: 3px;
  color: var(--md-primary, var(--mov-gold));
}

.cred-verify-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--md-on-surface-variant, var(--mov-sub));
}

.cred-alert {
  padding: 10px 12px;
  border-radius: 10px;
  font-size: 12px;
  background: var(--md-surface, var(--mov-base));
  color: var(--md-on-surface-variant, var(--mov-sub));

  &.error {
    color: var(--md-error, #ffb4ab);
  }
}

.cred-input {
  width: 100%;
  box-sizing: border-box;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--md-outline-variant, var(--mov-line));
  background: var(--md-surface, var(--mov-base));
  color: var(--md-on-surface, var(--mov-text));
  font-size: 13px;
  font-family: inherit;
  outline: none;

  &:focus {
    border-color: var(--md-primary, var(--mov-gold));
  }
}

.cred-device-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.cred-device-item {
  padding: 12px;
  border-radius: 12px;
  background: var(--md-surface-container, var(--mov-base));
  border: 1px solid var(--mov-line, transparent);
}

.cred-device-main {
  display: flex;
  align-items: center;
  gap: 10px;
}

.cred-device-icon {
  font-size: 20px;
  color: var(--md-on-surface-variant, var(--mov-sub));
}

.cred-device-copy {
  flex: 1;
  min-width: 0;
}

.cred-device-name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
}

.cred-device-meta {
  font-size: 11px;
  color: var(--md-on-surface-variant, var(--mov-sub));
  margin-top: 2px;
}

.cred-pending-bar {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--mov-line, rgba(255, 255, 255, 0.08));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.cred-pending-label {
  font-size: 11px;
  color: var(--md-on-surface-variant, var(--mov-sub));
}

.cred-pending-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 18px;
  font-weight: 700;
  letter-spacing: 2px;
  color: var(--md-primary, var(--mov-gold));
}

.cred-pending-actions {
  display: flex;
  gap: 6px;
}

.cred-dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 18px;
}

.cred-btn {
  padding: 8px 18px;
  border-radius: 999px;
  border: 0;
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  background: transparent;
  color: var(--md-on-surface, var(--mov-text));
  cursor: pointer;

  &:hover:not(:disabled) {
    background: var(--md-surface-container-highest, var(--mov-hover));
  }

  &.primary {
    background: var(--md-primary, var(--mov-gold));
    color: var(--md-on-primary, var(--mov-gold-ink));

    &:hover:not(:disabled) {
      opacity: 0.9;
    }
  }

  &.danger {
    background: var(--md-error, #ba1a1a);
    color: var(--md-on-error, #fff);

    &:hover:not(:disabled) {
      opacity: 0.9;
    }
  }

  &:disabled {
    opacity: 0.48;
    cursor: not-allowed;
  }
}

@media (max-width: 640px) {
  .cred-card {
    margin-left: 20px;
  }

  .cred-provider-grid {
    grid-template-columns: 1fr;
  }
}
</style>
