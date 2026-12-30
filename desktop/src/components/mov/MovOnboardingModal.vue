<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { useAuthStore } from '@/stores/auth'
import { useSyncStore } from '@/stores/sync'
import { useAccountBindingStore } from '@/stores/accountBinding'
import { useOpenStatsStore } from '@/stores/openStats'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import { generateMovRecoveryCode, markDesktopOnboardingDone } from '@/modules/onboarding/movOnboarding'

const ws = useMovWorkspaceStore()
const auth = useAuthStore()
const syncStore = useSyncStore()
const accountBinding = useAccountBindingStore()
const openStats = useOpenStatsStore()
const toast = useToastStore()

const TOTAL_STEPS = 2
const step = ref(0)
const openStatsDraft = ref(openStats.hasExplicitChoice ? openStats.enabled : true)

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
      toast.success('QQ 音乐已连接')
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
const cloudEncrypt = ref(true)
const cloudSyncLibrary = ref(true)
const cloudSyncPlatforms = ref(true)
const recoveryCode = ref('')
const savedCode = ref(false)
const cloudSubmitting = ref(false)

function openCloudForm(mode: 'register' | 'login') {
  syncStore.dialogError = null
  cloudMode.value = mode
  cloudUsername.value = ''
  cloudPassword.value = ''
  cloudPasswordConfirm.value = ''
  cloudEncrypt.value = mode === 'register'
  cloudSyncLibrary.value = true
  cloudSyncPlatforms.value = true
  recoveryCode.value = generateMovRecoveryCode()
  savedCode.value = false
  showCloudForm.value = true
}

watch(cloudEncrypt, (enabled) => {
  if (cloudMode.value === 'register' && !enabled) {
    cloudSyncPlatforms.value = false
  }
})

async function onTogglePlatformBinding(event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  if (checked && !accountBinding.hasCloudVault && accountBinding.hasMasterRecoveryCode) {
    await accountBinding.enableWithMasterKey(false)
  } else {
    await accountBinding.setSyncEnabled(checked)
  }
}

function copyRecoveryCode() {
  if (!recoveryCode.value) return
  void navigator.clipboard?.writeText(recoveryCode.value).then(() => {
    toast.success('已复制恢复码')
  }).catch(() => {})
}

const canSubmitCloud = computed(() => {
  if (cloudSubmitting.value) return false
  if (!cloudUsername.value.trim() || cloudPassword.value.length < 6) return false
  if (cloudMode.value === 'register') {
    if (cloudPassword.value !== cloudPasswordConfirm.value) return false
    if (cloudEncrypt.value && !savedCode.value) return false
  }
  return true
})

async function submitCloudAuth() {
  const u = cloudUsername.value.trim()
  const p = cloudPassword.value
  if (!u || p.length < 6) return
  if (cloudMode.value === 'register' && p !== cloudPasswordConfirm.value) {
    syncStore.dialogError = '两次输入的密码不一致'
    return
  }
  if (cloudMode.value === 'register' && cloudEncrypt.value && !savedCode.value) return
  cloudSubmitting.value = true
  const ok = await syncStore.movCloudAuth(
    cloudMode.value,
    u,
    p,
    cloudSyncLibrary.value,
    cloudMode.value === 'register' && cloudEncrypt.value ? recoveryCode.value : undefined,
    {
      autoSync: cloudSyncLibrary.value,
      syncPlatformCreds: cloudSyncPlatforms.value && (cloudMode.value !== 'register' || cloudEncrypt.value),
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
    title: '哔哩哔哩',
    connected: auth.bilibili.loggedIn,
    expired: false,
    status: auth.bilibili.loggedIn
      ? (auth.bilibili.nickname ? `已连接 · ${auth.bilibili.nickname}` : '已连接')
      : auth.loggingIn === 'bilibili' ? '登录中…' : '',
    busy: auth.loggingIn === 'bilibili',
    action: () => void auth.loginBilibili(),
  },
  {
    key: 'netease',
    title: '网易云音乐',
    connected: auth.netease.loggedIn,
    expired: false,
    status: auth.netease.loggedIn
      ? (auth.netease.nickname ? `已连接 · ${auth.netease.nickname}` : '已连接')
      : auth.loggingIn === 'netease' ? '登录中…' : '',
    busy: auth.loggingIn === 'netease',
    action: () => void auth.loginNetease(),
  },
  {
    key: 'qq',
    title: 'QQ 音乐',
    connected: qqConnected.value,
    expired: qqId.value === 'expired',
    status: qqId.value === 'expired'
      ? '已过期'
      : qqConnected.value ? `已连接 · ${qqId.value}` : qqBusy.value ? '登录中…' : '',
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
    if (showCloudForm.value) {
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
        aria-label="Mov. 新手引导"
      >
        <div class="mov-onboard-card">
          <!-- Top header -->
          <header class="onboard-head">
            <div class="onboard-brand">
              <span class="mov-brand-glyph" style="width: 24px; height: 24px" aria-hidden="true" />
              <span class="brand-name">Mov.</span>
              <span class="step-pill">{{ step + 1 }} / {{ TOTAL_STEPS }}</span>
            </div>
            <button type="button" class="skip-btn" @click="finish(false)">跳过</button>
          </header>

          <!-- 2-segment thin progress -->
          <div class="onboard-progress" aria-hidden="true">
            <span v-for="idx in TOTAL_STEPS" :key="idx" :class="{ active: idx - 1 <= step }" />
          </div>

          <!-- Body -->
          <div class="onboard-body mov-scroll">
            <!-- Step 1: Connect Music Platforms -->
            <section v-if="step === 0" class="step-pane">
              <h2 class="step-title">连接音乐平台</h2>
              <p class="step-sub">
                跳过也能听本地和公开录音。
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
                    {{ p.busy ? '登录中…' : p.connected ? '重新连接' : '连接' }}
                  </button>
                </div>
              </div>

              <button type="button" class="jump-account-link" @click="step = 1">
                已有 Mov. 账号？直接登录 →
              </button>
            </section>

            <!-- Step 2: Mov. Account + Open Stats -->
            <section v-else class="step-pane">
              <h2 class="step-title">Mov. 账号</h2>
              <p class="step-sub">
                在手机和电脑间端到端加密同步歌单、听歌记录与平台登录态，两项均可单独开关。
              </p>

              <!-- Mov. Cloud Card -->
              <div class="feature-card" :class="{ connected: syncStore.isMovCloudConnected }">
                <template v-if="syncStore.isMovCloudConnected">
                  <div class="feature-head">
                    <div class="feature-icon accent">
                      <span class="material-symbols-rounded">cloud_done</span>
                    </div>
                    <div class="feature-meta">
                      <strong>已登录 · {{ syncStore.webdav.username || 'Mov. 账号' }}</strong>
                    </div>
                  </div>
                  <div class="connected-toggles">
                    <label class="toggle-line">
                      <span>同步歌单、听歌记录与跨设备续听</span>
                      <input type="checkbox" v-model="syncStore.webdav.autoSync" />
                    </label>
                    <label class="toggle-line">
                      <span>同步平台登录态（端到端加密）</span>
                      <input
                        type="checkbox"
                        :checked="accountBinding.syncEnabled"
                        :disabled="accountBinding.busy || (!accountBinding.hasMasterRecoveryCode && !accountBinding.hasCloudVault)"
                        @change="onTogglePlatformBinding"
                      />
                    </label>
                  </div>
                </template>

                <template v-else-if="!showCloudForm">
                  <div class="cloud-cta-row">
                    <button type="button" class="btn-primary" @click="openCloudForm('register')">
                      注册账号
                    </button>
                    <button type="button" class="btn-outline" @click="openCloudForm('login')">
                      登录已有账号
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
                      注册账号
                    </button>
                    <button
                      type="button"
                      :class="{ active: cloudMode === 'login' }"
                      @click="cloudMode = 'login'; syncStore.dialogError = null"
                    >
                      登录已有账号
                    </button>
                  </div>

                  <div class="form-grid">
                    <input
                      v-model="cloudUsername"
                      type="text"
                      placeholder="用户名或邮箱"
                      autocomplete="username"
                      @keyup.enter="submitCloudAuth"
                    />
                    <input
                      v-model="cloudPassword"
                      type="password"
                      placeholder="密码（至少 6 位）"
                      :autocomplete="cloudMode === 'register' ? 'new-password' : 'current-password'"
                      @keyup.enter="submitCloudAuth"
                    />
                    <input
                      v-if="cloudMode === 'register'"
                      v-model="cloudPasswordConfirm"
                      type="password"
                      placeholder="确认密码"
                      autocomplete="new-password"
                      @keyup.enter="submitCloudAuth"
                    />
                  </div>

                  <div class="sync-option-group">
                    <label class="check-line">
                      <input type="checkbox" v-model="cloudSyncLibrary" />
                      <span>同步歌单、听歌记录与跨设备续听{{ cloudMode === 'register' && cloudEncrypt ? '（端到端加密）' : '' }}</span>
                    </label>
                    <label class="check-line" :class="{ muted: cloudMode === 'register' && !cloudEncrypt }">
                      <input
                        type="checkbox"
                        v-model="cloudSyncPlatforms"
                        :disabled="cloudMode === 'register' && !cloudEncrypt"
                      />
                      <span>
                        同步平台登录态（端到端加密）
                        <template v-if="cloudMode === 'register' && !cloudEncrypt"> · 需先开启端到端加密</template>
                      </span>
                    </label>
                  </div>

                  <template v-if="cloudMode === 'register'">
                    <label class="check-line">
                      <input type="checkbox" v-model="cloudEncrypt" />
                      <span>端到端加密（推荐，同时加密歌单、记录与平台登录态）</span>
                    </label>
                    <div v-if="cloudEncrypt" class="recovery-box">
                      <p class="recovery-hint">
                        开启后不可退回未加密状态。账号密码不能解密，换设备或退出重登需输入恢复码；恢复码和已解锁设备同时丢失时无法找回。
                      </p>
                      <div class="recovery-row">
                        <code class="recovery-code">{{ recoveryCode }}</code>
                        <button type="button" class="copy-btn" @click="copyRecoveryCode">复制</button>
                      </div>
                      <label class="check-line">
                        <input type="checkbox" v-model="savedCode" />
                        <span>我已保存恢复码</span>
                      </label>
                    </div>
                  </template>

                  <p v-if="syncStore.dialogError" class="form-error">{{ syncStore.dialogError }}</p>

                  <div class="form-actions">
                    <button type="button" class="btn-outline sm" @click="showCloudForm = false">收起</button>
                    <button
                      type="button"
                      class="btn-primary sm"
                      :disabled="!canSubmitCloud"
                      @click="submitCloudAuth"
                    >
                      {{ cloudSubmitting ? '处理中…' : cloudMode === 'register' ? '注册并同步' : '登录并同步' }}
                    </button>
                  </div>
                </div>
              </div>

              <p class="proxy-hint">
                云同步走海外节点，直连失败请开代理，也可在设置改用坚果云 WebDAV。
              </p>

              <!-- Compact Single-Row Open Stats Toggle -->
              <div class="feature-card compact-row">
                <div class="feature-head">
                  <div class="feature-icon">
                    <span class="material-symbols-rounded">bar_chart</span>
                  </div>
                  <div class="feature-meta">
                    <strong>参与社区收听统计（可随时关闭）</strong>
                    <span class="meta-sub">完成引导后，使用独立随机编号按天上传音源、曲库标识、收听时长和播放次数。不上传账号、歌单、原标题或本地路径。</span>
                  </div>
                  <label class="mov-switch" aria-label="参与社区收听统计">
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
            <button v-if="step > 0" type="button" class="btn-outline" @click="prevStep">上一步</button>
            <span v-else />
            <button type="button" class="btn-primary foot-next" @click="nextStep">
              {{ step === TOTAL_STEPS - 1 ? '开始使用 Mov.' : '下一步' }}
            </button>
          </footer>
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
    color: #f28b82;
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
  color: #f28b82;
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
</style>
