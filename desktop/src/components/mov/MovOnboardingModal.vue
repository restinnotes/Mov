<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { invoke } from '@tauri-apps/api/core'
import { useAuthStore } from '@/stores/auth'
import { useSyncStore } from '@/stores/sync'
import { useAccountBindingStore } from '@/stores/accountBinding'
import { useOpenStatsStore } from '@/stores/openStats'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import { markDesktopOnboardingDone } from '@/modules/onboarding/movOnboarding'

const { t } = useI18n()
const ws = useMovWorkspaceStore()
const auth = useAuthStore()
const syncStore = useSyncStore()
const accountBinding = useAccountBindingStore()
const openStats = useOpenStatsStore()
const toast = useToastStore()

const TOTAL_STEPS = 2
const step = ref(0)
const openStatsDraft = ref(openStats.hasExplicitChoice ? openStats.enabled : true)
const showOpenStatsInfo = ref(false)

// QQ 音乐状态
const qqId = ref('')
const qqBusy = ref(false)
const qqConnected = computed(() => Boolean(qqId.value) && qqId.value !== 'expired')

async function refreshQqStatus() {
  try {
    qqId.value = await invoke<string>('qq_account', { action: 'status', input: null })
  } catch {
    qqId.value = ''
  }
}

async function loginQq() {
  if (qqBusy.value) return
  qqBusy.value = true
  try {
    qqId.value = await invoke<string>('login_qq')
    if (qqId.value && qqId.value !== 'expired') {
      toast.success(t('onboarding.qq_connected_toast'))
    }
  } catch {
    // User closed login window or cancelled
  } finally {
    qqBusy.value = false
  }
}

// Mov. 云同步内联注册 / 登录
const showCloudForm = ref(false)
const cloudMode = ref<'register' | 'login'>('register')
const cloudUsername = ref('')
const cloudPassword = ref('')
const cloudPasswordConfirm = ref('')
const cloudSyncLibrary = ref(true)
const cloudSyncPlatforms = ref(true)
const cloudSubmitting = ref(false)
const legacyUnlockCode = ref('')
const legacyUnlocking = ref(false)

function openCloudForm(mode: 'register' | 'login') {
  syncStore.dialogError = null
  cloudMode.value = mode
  cloudUsername.value = ''
  cloudPassword.value = ''
  cloudPasswordConfirm.value = ''
  cloudSyncLibrary.value = true
  cloudSyncPlatforms.value = true
  showCloudForm.value = true
}

async function onTogglePlatformBinding(event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  if (checked && !accountBinding.hasCloudVault && accountBinding.hasMasterRecoveryCode) {
    await accountBinding.enableWithMasterKey(false)
  } else {
    await accountBinding.setSyncEnabled(checked)
  }
}

async function submitLegacyUnlock() {
  const code = legacyUnlockCode.value.trim()
  if (!code || legacyUnlocking.value) return
  legacyUnlocking.value = true
  const ok = await syncStore.setKey(code, false)
  legacyUnlocking.value = false
  if (ok) {
    legacyUnlockCode.value = ''
    void accountBinding.autoSyncWithMasterKey(false)
    void accountBinding.refreshStatus()
  }
}

const canSubmitCloud = computed(() => {
  if (cloudSubmitting.value) return false
  if (!cloudUsername.value.trim()) return false
  if (cloudMode.value === 'register') {
    if (cloudPassword.value.length < 8) return false
    if (cloudPassword.value !== cloudPasswordConfirm.value) return false
    return true
  }
  return cloudPassword.value.length >= 6
})

async function submitCloudAuth() {
  const u = cloudUsername.value.trim()
  const p = cloudPassword.value
  if (!u || !canSubmitCloud.value) return
  if (cloudMode.value === 'register' && p !== cloudPasswordConfirm.value) {
    syncStore.dialogError = t('settings.mov_cloud_password_mismatch')
    return
  }
  cloudSubmitting.value = true
  const ok = await syncStore.movCloudAuth(
    cloudMode.value,
    u,
    p,
    cloudSyncLibrary.value,
    undefined,
    {
      autoSync: cloudSyncLibrary.value,
      syncPlatformCreds: cloudSyncPlatforms.value,
      encrypt: true,
    },
  )
  cloudSubmitting.value = false
  if (ok) {
    showCloudForm.value = false
    void accountBinding.refreshStatus()
  }
}

const platforms = computed(() => [
  {
    key: 'bilibili',
    title: t('common.bilibili'),
    connected: auth.bilibili.loggedIn,
    expired: false,
    status: auth.bilibili.loggedIn
      ? (auth.bilibili.nickname ? t('onboarding.connected_with_name', { name: auth.bilibili.nickname }) : t('onboarding.connected'))
      : auth.loggingIn === 'bilibili' ? t('onboarding.signing_in') : '',
    busy: auth.loggingIn === 'bilibili',
    action: () => void auth.loginBilibili(),
  },
  {
    key: 'netease',
    title: t('source.netease'),
    connected: auth.netease.loggedIn,
    expired: false,
    status: auth.netease.loggedIn
      ? (auth.netease.nickname ? t('onboarding.connected_with_name', { name: auth.netease.nickname }) : t('onboarding.connected'))
      : auth.loggingIn === 'netease' ? t('onboarding.signing_in') : '',
    busy: auth.loggingIn === 'netease',
    action: () => void auth.loginNetease(),
  },
  {
    key: 'qq',
    title: t('qq.source'),
    connected: qqConnected.value,
    expired: qqId.value === 'expired',
    status: qqId.value === 'expired'
      ? t('onboarding.expired')
      : qqConnected.value ? t('onboarding.connected_with_name', { name: qqId.value }) : qqBusy.value ? t('onboarding.signing_in') : '',
    busy: qqBusy.value,
    action: () => void loginQq(),
  },
])

function finish(commitOpenStats = true) {
  if (commitOpenStats) {
    openStats.setEnabled(openStatsDraft.value)
  }
  markDesktopOnboardingDone()
  ws.showOnboardingModal = false
  showCloudForm.value = false
}

function nextStep() {
  if (step.value < TOTAL_STEPS - 1) {
    step.value += 1
  } else {
    finish(true)
  }
}

function prevStep() {
  if (step.value > 0) step.value -= 1
}

function onKeydown(e: KeyboardEvent) {
  if (!ws.showOnboardingModal) return
  if (e.key === 'Escape') {
    e.preventDefault()
    if (showOpenStatsInfo.value) {
      showOpenStatsInfo.value = false
    } else if (showCloudForm.value) {
      showCloudForm.value = false
    } else {
      finish(false)
    }
  }
}

watch(() => ws.showOnboardingModal, (open) => {
  if (open) {
    step.value = 0
    showCloudForm.value = false
    showOpenStatsInfo.value = false
    openStatsDraft.value = openStats.hasExplicitChoice ? openStats.enabled : true
    syncStore.dialogError = null
    void refreshQqStatus()
    if (syncStore.isMovCloudConnected) void accountBinding.refreshStatus()
  }
})

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  if (ws.showOnboardingModal) void refreshQqStatus()
})

onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <Teleport to="body">
    <Transition name="fade">
      <div
        v-if="ws.showOnboardingModal"
        class="mov-modal-backdrop mov-onboard-backdrop"
        role="dialog"
        aria-modal="true"
        :aria-label="t('onboarding.dialog_label')"
      >
        <div class="mov-onboard-card">
          <!-- Top header -->
          <header class="onboard-head">
            <div class="onboard-brand">
              <span class="mov-brand-glyph" style="width: 24px; height: 24px" aria-hidden="true" />
              <span class="brand-name">Mov.</span>
              <span class="step-pill">{{ step + 1 }} / {{ TOTAL_STEPS }}</span>
            </div>
            <button type="button" class="skip-btn" @click="finish(false)">{{ t('onboarding.skip') }}</button>
          </header>

          <!-- 2-segment thin progress -->
          <div class="onboard-progress" aria-hidden="true">
            <span v-for="idx in TOTAL_STEPS" :key="idx" :class="{ active: idx - 1 <= step }" />
          </div>

          <!-- Body -->
          <div class="onboard-body mov-scroll">
            <!-- Step 1: Connect Music Platforms -->
            <section v-if="step === 0" class="step-pane">
              <h2 class="step-title">{{ t('onboarding.step1_title') }}</h2>
              <p class="step-sub">
                {{ t('onboarding.step1_sub') }}
              </p>

              <div class="platform-list">
                <div
                  v-for="p in platforms"
                  :key="p.key"
                  class="platform-row"
                  :class="{ connected: p.connected }"
                >
                  <div class="platform-icon">
                    <MovSourceMark :source="p.key" :size="22" colored />
                  </div>
                  <div class="platform-title-line">
                    <strong>{{ p.title }}</strong>
                    <span
                      v-if="p.status"
                      class="status-tag"
                      :class="{ on: p.connected, expired: p.expired }"
                    >
                      {{ p.status }}
                    </span>
                  </div>
                  <button
                    type="button"
                    class="row-action"
                    :class="{ connected: p.connected }"
                    :disabled="p.busy"
                    @click="p.action()"
                  >
                    {{ p.busy ? t('onboarding.signing_in') : p.connected ? t('onboarding.reconnect') : t('onboarding.connect') }}
                  </button>
                </div>
              </div>

              <button type="button" class="jump-account-link" @click="step = 1">
                {{ t('onboarding.have_mov_account') }}
              </button>
            </section>

            <!-- Step 2: Mov. Account + Open Stats -->
            <section v-else class="step-pane">
              <h2 class="step-title">{{ t('onboarding.step2_title') }}</h2>
              <p class="step-sub">
                {{ t('onboarding.step2_sub') }}
              </p>

              <!-- Mov. Cloud Card -->
              <div class="feature-card" :class="{ connected: syncStore.isMovCloudConnected }">
                <template v-if="syncStore.isMovCloudConnected">
                  <div class="feature-head">
                    <div class="feature-icon accent">
                      <span class="material-symbols-rounded">cloud_done</span>
                    </div>
                    <div class="feature-meta">
                      <strong>{{ t('onboarding.signed_in_account', { name: syncStore.webdav.username || t('settings.mov_cloud_account_default') }) }}</strong>
                    </div>
                  </div>
                  <div v-if="syncStore.webdav.vault === 'locked'" class="recovery-box">
                    <p class="recovery-hint">
                      {{ t('onboarding.legacy_unlock_hint') }}
                    </p>
                    <div class="recovery-row">
                      <input
                        v-model="legacyUnlockCode"
                        type="password"
                        class="recovery-code"
                        :placeholder="t('onboarding.enter_recovery_placeholder')"
                        autocomplete="off"
                        @keyup.enter="submitLegacyUnlock"
                      />
                      <button type="button" class="copy-btn" :disabled="!legacyUnlockCode.trim() || legacyUnlocking" @click="submitLegacyUnlock">
                        {{ legacyUnlocking ? t('onboarding.unlocking') : t('onboarding.unlock') }}
                      </button>
                    </div>
                  </div>
                  <div class="connected-toggles">
                    <label class="toggle-line">
                      <span>{{ t('onboarding.sync_library_toggle') }}</span>
                      <input type="checkbox" v-model="syncStore.webdav.autoSync" />
                    </label>
                    <label class="toggle-line">
                      <span>{{ t('onboarding.sync_platforms_toggle') }}</span>
                      <input
                        type="checkbox"
                        :checked="accountBinding.syncEnabled"
                        :disabled="accountBinding.busy || (!accountBinding.hasMasterRecoveryCode && !accountBinding.hasCloudVault)"
                        @change="onTogglePlatformBinding"
                      />
                    </label>
                    <p v-if="!accountBinding.hasMasterRecoveryCode && !accountBinding.hasCloudVault && syncStore.webdav.vault !== 'locked'" class="recovery-hint">
                      {{ t('onboarding.legacy_unencrypted_hint') }}
                    </p>
                  </div>
                </template>

                <template v-else-if="!showCloudForm">
                  <div class="cloud-cta-row">
                    <button type="button" class="btn-primary" @click="openCloudForm('register')">
                      {{ t('onboarding.register_btn') }}
                    </button>
                    <button type="button" class="btn-outline" @click="openCloudForm('login')">
                      {{ t('settings.mov_cloud_login_tab') }}
                    </button>
                  </div>
                </template>

                <!-- Inline Mov. Cloud Register / Login Form -->
                <div v-else class="cloud-form">
                  <div class="mode-tabs">
                    <button
                      type="button"
                      :class="{ active: cloudMode === 'register' }"
                      @click="cloudMode = 'register'; syncStore.dialogError = null"
                    >
                      {{ t('onboarding.register_btn') }}
                    </button>
                    <button
                      type="button"
                      :class="{ active: cloudMode === 'login' }"
                      @click="cloudMode = 'login'; syncStore.dialogError = null"
                    >
                      {{ t('settings.mov_cloud_login_tab') }}
                    </button>
                  </div>

                  <div class="form-grid">
                    <input
                      v-model="cloudUsername"
                      type="text"
                      :placeholder="t('settings.username_or_email')"
                      autocomplete="username"
                      @keyup.enter="submitCloudAuth"
                    />
                    <input
                      v-model="cloudPassword"
                      type="password"
                      :placeholder="cloudMode === 'register' ? t('settings.password_register_placeholder') : t('settings.password')"
                      :autocomplete="cloudMode === 'register' ? 'new-password' : 'current-password'"
                      @keyup.enter="submitCloudAuth"
                    />
                    <input
                      v-if="cloudMode === 'register'"
                      v-model="cloudPasswordConfirm"
                      type="password"
                      :placeholder="t('settings.confirm_password')"
                      autocomplete="new-password"
                      @keyup.enter="submitCloudAuth"
                    />
                  </div>

                  <div class="sync-option-group">
                    <label class="check-line">
                      <input type="checkbox" v-model="cloudSyncLibrary" />
                      <span>{{ t('settings.mov_cloud_sync_library_opt') }}</span>
                    </label>
                    <label class="check-line">
                      <input type="checkbox" v-model="cloudSyncPlatforms" />
                      <span>{{ t('settings.mov_cloud_sync_platforms_opt') }}</span>
                    </label>
                  </div>

                  <p class="recovery-hint">
                    <template v-if="cloudMode === 'register'">
                      {{ t('onboarding.register_hint') }}
                    </template>
                    <template v-else>
                      {{ t('onboarding.login_hint') }}
                    </template>
                  </p>

                  <p v-if="syncStore.dialogError" class="form-error">{{ syncStore.dialogError }}</p>

                  <div class="form-actions">
                    <button type="button" class="btn-outline sm" @click="showCloudForm = false">{{ t('onboarding.collapse') }}</button>
                    <button
                      type="button"
                      class="btn-primary sm"
                      :disabled="!canSubmitCloud"
                      @click="submitCloudAuth"
                    >
                      {{ cloudSubmitting ? t('onboarding.processing') : cloudMode === 'register' ? t('settings.register_and_sync') : t('settings.login_and_sync') }}
                    </button>
                  </div>
                </div>
              </div>

              <p class="proxy-hint">
                {{ t('onboarding.proxy_hint') }}
              </p>

              <!-- Compact Single-Row Open Stats Toggle -->
              <div class="feature-card compact-row">
                <div class="feature-head">
                  <div class="feature-icon">
                    <span class="material-symbols-rounded">bar_chart</span>
                  </div>
                  <div class="feature-meta">
                    <div class="open-stats-title-row">
                      <strong>{{ t('onboarding.open_stats_title') }}</strong>
                      <button
                        type="button"
                        class="info-btn"
                        :aria-label="t('onboarding.open_stats_info_label')"
                        :title="t('onboarding.open_stats_info_label')"
                        @click.stop="showOpenStatsInfo = true"
                      >
                        <span class="material-symbols-rounded">info</span>
                      </button>
                    </div>
                    <span class="meta-sub">{{ t('onboarding.open_stats_desc') }}</span>
                  </div>
                  <label class="mov-switch" :aria-label="t('onboarding.open_stats_aria')">
                    <input
                      type="checkbox"
                      v-model="openStatsDraft"
                      :disabled="openStats.busy"
                    />
                    <span class="track"><span class="thumb" /></span>
                  </label>
                </div>
              </div>
            </section>
          </div>

          <!-- Footer navigation -->
          <footer class="onboard-foot">
            <button v-if="step > 0" type="button" class="btn-outline" @click="prevStep">{{ t('onboarding.prev') }}</button>
            <span v-else />
            <button type="button" class="btn-primary foot-next" @click="nextStep">
              {{ step === TOTAL_STEPS - 1 ? t('onboarding.start_mov') : t('onboarding.next') }}
            </button>
          </footer>
        </div>

        <div
          v-if="showOpenStatsInfo"
          class="open-stats-info-backdrop"
          role="dialog"
          aria-modal="true"
          :aria-label="t('onboarding.open_stats_info_title')"
          @click.self="showOpenStatsInfo = false"
        >
          <div class="open-stats-info-dialog">
            <h3>{{ t('onboarding.open_stats_info_title') }}</h3>
            <p class="open-stats-info-body">{{ t('onboarding.open_stats_info_body') }}</p>
            <div class="open-stats-info-foot">
              <button type="button" class="btn-primary sm" @click="showOpenStatsInfo = false">
                {{ t('common.close') }}
              </button>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped lang="scss">
.mov-onboard-backdrop {
  position: fixed;
  inset: 0;
  z-index: 3600;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(14, 12, 10, 0.72);
  -webkit-backdrop-filter: blur(8px);
  backdrop-filter: blur(8px);
}

.jump-account-link {
  margin-top: 10px;
  padding: 4px 2px;
  border: 0;
  background: none;
  color: var(--mov-gold);
  font-size: 12.5px;
  text-align: left;
  cursor: pointer;

  &:hover {
    text-decoration: underline;
  }
}

.mov-onboard-card {
  width: min(560px, 94vw);
  max-height: min(640px, 88vh);
  display: flex;
  flex-direction: column;
  border-radius: 22px;
  background: var(--mov-base);
  color: var(--mov-text);
  border: 1px solid var(--mov-line);
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.42);
  overflow: hidden;
}

.onboard-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 24px 12px;
}

.onboard-brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-name {
  font-family: var(--mov-serif);
  font-size: 20px;
  font-weight: 600;
  letter-spacing: 0.01em;
}

.step-pill {
  font-size: 12px;
  color: var(--mov-sub);
  background: var(--mov-surface);
  padding: 3px 10px;
  border-radius: 999px;
}

.skip-btn {
  border: 0;
  background: transparent;
  color: var(--mov-sub);
  font-size: 13px;
  padding: 6px 10px;
  border-radius: 8px;
  cursor: pointer;

  &:hover {
    color: var(--mov-text);
    background: var(--mov-hover);
  }
}

.onboard-progress {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
  padding: 0 24px 16px;

  span {
    height: 3px;
    border-radius: 999px;
    background: var(--mov-line);
    transition: background 0.2s ease;

    &.active {
      background: var(--mov-gold);
    }
  }
}

.onboard-body {
  flex: 1 1 auto;
  min-height: 0;
  padding: 4px 24px 20px;
}

.step-pane {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.step-title {
  margin: 0;
  font-family: var(--mov-serif);
  font-size: 24px;
  font-weight: 600;
  line-height: 1.3;
}

.step-sub {
  margin: -2px 0 4px;
  font-size: 13.5px;
  color: var(--mov-sub);
  line-height: 1.55;
}

.proxy-hint {
  margin: -4px 4px 0;
  font-size: 12px;
  color: var(--mov-sub);
  line-height: 1.45;
}

.platform-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.platform-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 14px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  transition: border-color 0.15s ease, background 0.15s ease;

  &.connected {
    border-color: color-mix(in srgb, var(--mov-gold) 40%, transparent);
    background: color-mix(in srgb, var(--mov-gold) 8%, var(--mov-surface));
  }
}

.platform-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--mov-rail-bg);
  display: grid;
  place-items: center;
  flex: none;
}

.platform-title-line {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;

  strong {
    font-size: 14.5px;
    font-weight: 600;
    white-space: nowrap;
  }
}

.status-tag {
  font-size: 12px;
  color: var(--mov-sub);
  background: var(--mov-rail-bg);
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;

  &.on {
    color: var(--mov-gold);
    background: var(--mov-tint);
  }

  &.expired {
    color: var(--md-error);
  }
}

.row-action {
  flex: none;
  border: 1px solid var(--mov-line);
  background: var(--mov-rail-bg);
  color: var(--mov-text);
  padding: 7px 14px;
  border-radius: 10px;
  font-size: 13px;
  cursor: pointer;

  &:hover:not(:disabled) {
    border-color: var(--mov-gold);
    color: var(--mov-gold);
  }

  &.connected {
    border-color: color-mix(in srgb, var(--mov-gold) 35%, transparent);
    color: var(--mov-gold);
  }

  &:disabled {
    opacity: 0.55;
    cursor: default;
  }
}

.feature-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 15px 16px;
  border-radius: 16px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);

  &.connected {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    background: color-mix(in srgb, var(--mov-gold) 7%, var(--mov-surface));
  }

  &.compact-row {
    padding: 13px 16px;
  }
}

.feature-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.feature-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--mov-rail-bg);
  color: var(--mov-gold);
  display: grid;
  place-items: center;
  flex: none;

  &.accent {
    background: var(--mov-tint);
  }
}

.feature-meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;

  strong {
    font-size: 14.5px;
    font-weight: 600;
  }
}

.meta-sub {
  font-size: 12.5px;
  color: var(--mov-sub);
  line-height: 1.4;
}

.cloud-cta-row {
  display: flex;
  gap: 10px;

  button {
    flex: 1;
  }
}

.connected-toggles {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 2px;
}

.toggle-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  color: var(--mov-low);
  cursor: pointer;

  input {
    accent-color: var(--mov-gold);
    width: 16px;
    height: 16px;
  }
}

.cloud-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sync-option-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.check-line.muted {
  opacity: 0.6;
}

.mode-tabs {
  display: flex;
  gap: 8px;

  button {
    border: 1px solid var(--mov-line);
    background: var(--mov-rail-bg);
    color: var(--mov-sub);
    font-size: 12.5px;
    padding: 6px 12px;
    border-radius: 999px;
    cursor: pointer;

    &.active {
      background: var(--mov-tint);
      border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
      color: var(--mov-gold);
      font-weight: 600;
    }
  }
}

.form-grid {
  display: flex;
  flex-direction: column;
  gap: 8px;

  input {
    width: 100%;
    box-sizing: border-box;
    padding: 9px 12px;
    border-radius: 10px;
    border: 1px solid var(--mov-line);
    background: var(--mov-rail-bg);
    color: var(--mov-text);
    font-size: 13.5px;
    outline: none;

    &:focus {
      border-color: var(--mov-gold);
    }
  }
}

.check-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--mov-low);
  line-height: 1.4;
  cursor: pointer;

  input {
    accent-color: var(--mov-gold);
  }
}

.recovery-box {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--mov-rail-bg);
  border: 1px solid var(--mov-line);
}

.recovery-hint {
  margin: 0;
  font-size: 12px;
  color: var(--mov-sub);
  line-height: 1.4;
}

.recovery-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.recovery-code {
  flex: 1;
  min-width: 0;
  font-size: 11.5px;
  line-height: 1.45;
  word-break: break-all;
  color: var(--mov-gold);
  background: var(--mov-base);
  padding: 6px 8px;
  border-radius: 8px;
}

.copy-btn {
  flex: none;
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-text);
  font-size: 12px;
  padding: 6px 10px;
  border-radius: 8px;
  cursor: pointer;

  &:hover {
    border-color: var(--mov-gold);
    color: var(--mov-gold);
  }
}

.form-error {
  margin: 0;
  font-size: 12.5px;
  color: var(--md-error);
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.mov-switch {
  position: relative;
  display: inline-flex;
  align-items: center;
  flex: none;
  cursor: pointer;

  input {
    position: absolute;
    opacity: 0;
    width: 0;
    height: 0;
  }

  .track {
    width: 42px;
    height: 24px;
    border-radius: 999px;
    background: var(--mov-rail-bg);
    border: 1px solid var(--mov-line);
    padding: 2px;
    display: flex;
    align-items: center;
    transition: background 0.18s ease, border-color 0.18s ease;
  }

  .thumb {
    width: 18px;
    height: 18px;
    border-radius: 50%;
    background: var(--mov-sub);
    transition: transform 0.18s ease, background 0.18s ease;
  }

  input:checked + .track {
    background: var(--mov-gold);
    border-color: var(--mov-gold);

    .thumb {
      transform: translateX(18px);
      background: var(--mov-gold-ink);
    }
  }
}

.onboard-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 24px 18px;
  border-top: 1px solid var(--mov-line);
}

.btn-primary,
.btn-outline {
  border-radius: 12px;
  padding: 9px 18px;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  transition: opacity 0.15s ease, background 0.15s ease, border-color 0.15s ease;

  &.sm {
    padding: 7px 14px;
    font-size: 13px;
  }

  &:disabled {
    opacity: 0.45;
    cursor: default;
  }
}

.btn-primary {
  border: 0;
  background: var(--mov-gold);
  color: var(--mov-gold-ink);

  &:hover:not(:disabled) {
    opacity: 0.92;
  }
}

.btn-outline {
  border: 1px solid var(--mov-line);
  background: transparent;
  color: var(--mov-text);

  &:hover:not(:disabled) {
    background: var(--mov-hover);
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
  }
}

.foot-next {
  min-width: 128px;
}

.open-stats-title-row {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.info-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--mov-sub);
  cursor: pointer;
  transition: color 0.15s ease, background 0.15s ease;

  &:hover {
    color: var(--mov-text);
    background: var(--mov-hover);
  }

  .material-symbols-rounded {
    font-size: 16px;
  }
}

.open-stats-info-backdrop {
  position: fixed;
  inset: 0;
  z-index: 3700;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(0, 0, 0, 0.45);
}

.open-stats-info-dialog {
  width: min(460px, 92vw);
  max-height: 80vh;
  overflow: auto;
  padding: 22px 24px;
  border-radius: 18px;
  border: 1px solid var(--mov-line);
  background: var(--mov-card, var(--md-surface-container-high));
  color: var(--mov-text);
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.35);

  h3 {
    margin: 0 0 12px;
    font-size: 16.5px;
    font-weight: 600;
  }
}

.open-stats-info-body {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--mov-sub);
  white-space: pre-line;
}

.open-stats-info-foot {
  display: flex;
  justify-content: flex-end;
  margin-top: 18px;
}
</style>
