<script setup lang="ts">
import { primaryShortcut } from '@/modules/shortcuts/platform'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { useAuthStore } from '@/stores/auth'
import { useSyncStore } from '@/stores/sync'
import { useOpenStatsStore } from '@/stores/openStats'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import { generateMovRecoveryCode, markDesktopOnboardingDone } from '@/modules/onboarding/movOnboarding'

const ws = useMovWorkspaceStore()
const auth = useAuthStore()
const syncStore = useSyncStore()
const openStats = useOpenStatsStore()
const toast = useToastStore()

const TOTAL_STEPS = 3
const step = ref(0)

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
const cloudHandoff = ref(true)
const cloudEncrypt = ref(true)
const recoveryCode = ref('')
const savedCode = ref(false)
const cloudSubmitting = ref(false)

function openCloudForm(mode: 'register' | 'login') {
  syncStore.dialogError = null
  cloudMode.value = mode
  cloudUsername.value = ''
  cloudPassword.value = ''
  cloudPasswordConfirm.value = ''
  cloudHandoff.value = true
  cloudEncrypt.value = mode === 'register'
  recoveryCode.value = generateMovRecoveryCode()
  savedCode.value = false
  showCloudForm.value = true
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
    cloudHandoff.value,
    cloudMode.value === 'register' && cloudEncrypt.value ? recoveryCode.value : undefined,
  )
  cloudSubmitting.value = false
  if (ok) {
    showCloudForm.value = false
  }
}

const platforms = computed(() => [
  {
    key: 'bilibili',
    title: '哔哩哔哩',
    benefit: '追更关注 UP 主、导入收藏夹与高清音质',
    connected: auth.bilibili.loggedIn,
    status: auth.bilibili.loggedIn
      ? (auth.bilibili.nickname ? `已连接 · ${auth.bilibili.nickname}` : '已连接')
      : auth.loggingIn === 'bilibili' ? '正在登录…' : '未连接',
    busy: auth.loggingIn === 'bilibili',
    action: () => void auth.loginBilibili(),
  },
  {
    key: 'netease',
    title: '网易云音乐',
    benefit: '导入个人歌单、专辑检索与会员音质',
    connected: auth.netease.loggedIn,
    status: auth.netease.loggedIn
      ? (auth.netease.nickname ? `已连接 · ${auth.netease.nickname}` : '已连接')
      : auth.loggingIn === 'netease' ? '正在登录…' : '未连接',
    busy: auth.loggingIn === 'netease',
    action: () => void auth.loginNetease(),
  },
  {
    key: 'qq',
    title: 'QQ 音乐',
    benefit: '古典唱片专辑检索、个人歌单与高品质播放',
    connected: qqConnected.value,
    status: qqId.value === 'expired'
      ? '授权已过期'
      : qqConnected.value ? `已连接 · ${qqId.value}` : qqBusy.value ? '正在登录…' : '未连接',
    busy: qqBusy.value,
    action: () => void loginQq(),
  },
  {
    key: 'youtube',
    title: 'YouTube Music',
    benefit: '海外古典曲库与个人播放列表',
    connected: auth.youtube.loggedIn,
    status: auth.youtube.loggedIn
      ? (auth.youtube.nickname ? `已连接 · ${auth.youtube.nickname}` : '已连接')
      : auth.loggingIn === 'youtube' ? '正在登录…' : '未连接',
    busy: auth.loggingIn === 'youtube',
    action: () => void auth.loginYoutube(),
  },
])

function finish() {
  markDesktopOnboardingDone()
  ws.showOnboardingModal = false
  showCloudForm.value = false
}

function nextStep() {
  if (step.value < TOTAL_STEPS - 1) {
    step.value += 1
  } else {
    finish()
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
      finish()
    }
  }
}

watch(() => ws.showOnboardingModal, (open) => {
  if (open) {
    step.value = 0
    showCloudForm.value = false
    syncStore.dialogError = null
    void refreshQqStatus()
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
            <button type="button" class="skip-btn" @click="finish">跳过</button>
          </header>

          <!-- 3-segment thin progress -->
          <div class="onboard-progress" aria-hidden="true">
            <span v-for="idx in TOTAL_STEPS" :key="idx" :class="{ active: idx - 1 <= step }" />
          </div>

          <!-- Body -->
          <div class="onboard-body mov-scroll">
            <!-- Step 1: Platforms -->
            <section v-if="step === 0" class="step-pane">
              <div class="step-kicker">第 1 步 · 音源平台</div>
              <h2 class="step-title">关联你常用的音乐平台</h2>
              <p class="step-sub">
                不登录也能搜索录音或扫描本地音乐目录；连上常用平台后，可直接导入收藏夹/歌单、追更 UP 主并获得更高音质。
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
                  <div class="platform-info">
                    <div class="platform-title-line">
                      <strong>{{ p.title }}</strong>
                      <span class="status-tag" :class="{ on: p.connected }">{{ p.status }}</span>
                    </div>
                    <p class="platform-desc">{{ p.benefit }}</p>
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

              <p class="step-footnote">
                可现在连接，也可以直接点「下一步」跳过，稍后随时在「设置 → 账号与云同步」里管理。
              </p>
            </section>

            <!-- Step 2: Mov. Cloud Sync + Open Stats -->
            <section v-else-if="step === 1" class="step-pane">
              <div class="step-kicker">第 2 步 · 同步与统计</div>
              <h2 class="step-title">直接注册账号开启云同步</h2>
              <p class="step-sub">
                不用填服务器地址或 WebDAV。在这里直接注册一个 Mov. 账号，手机、电脑和网页端就能自动同步歌单、收藏与播放进度。
              </p>

              <!-- Card A: Mov. Cloud -->
              <div class="feature-card" :class="{ connected: syncStore.isMovCloudConnected }">
                <div class="feature-head">
                  <div class="feature-icon accent">
                    <span class="material-symbols-rounded">cloud_done</span>
                  </div>
                  <div class="feature-meta">
                    <strong>Mov. 跨端云同步</strong>
                    <span v-if="syncStore.isMovCloudConnected" class="meta-on">
                      已登录 · {{ syncStore.webdav.username || 'Mov. 账号' }}
                    </span>
                    <span v-else class="meta-sub">只需用户名和密码，支持端到端加密与跨设备续听</span>
                  </div>
                </div>

                <template v-if="syncStore.isMovCloudConnected">
                  <div class="connected-toggles">
                    <label class="toggle-line">
                      <span>自动同步歌单、收藏与收听统计</span>
                      <input type="checkbox" v-model="syncStore.webdav.autoSync" />
                    </label>
                    <label class="toggle-line">
                      <span>跨设备续听（播放时约每分钟分享进度）</span>
                      <input
                        type="checkbox"
                        :checked="syncStore.webdav.handoff"
                        @change="syncStore.setHandoff(($event.target as HTMLInputElement).checked)"
                      />
                    </label>
                  </div>
                </template>

                <template v-else-if="!showCloudForm">
                  <p class="feature-desc">
                    同步内容包括歌单、我喜欢的音乐、最近播放、收听统计与跨设备续听；也可稍后在设置里改用 GitHub 或自定义 WebDAV。
                  </p>
                  <div class="cloud-cta-row">
                    <button type="button" class="btn-primary" @click="openCloudForm('register')">
                      注册新账号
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
                      注册新账号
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
                      placeholder="用户名或邮箱（3–48 位）"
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

                  <label class="check-line">
                    <input type="checkbox" v-model="cloudHandoff" />
                    <span>开启跨设备续听（播放时约每分钟同步曲目与进度）</span>
                  </label>

                  <template v-if="cloudMode === 'register'">
                    <label class="check-line">
                      <input type="checkbox" v-model="cloudEncrypt" />
                      <span>为新账号开启端到端加密（推荐）</span>
                    </label>
                    <div v-if="cloudEncrypt" class="recovery-box">
                      <p class="recovery-hint">
                        请单独保存恢复码。换设备登录后需输入此码解密，丢失后无法找回。
                      </p>
                      <div class="recovery-row">
                        <code class="recovery-code">{{ recoveryCode }}</code>
                        <button type="button" class="copy-btn" @click="copyRecoveryCode">复制</button>
                      </div>
                      <label class="check-line">
                        <input type="checkbox" v-model="savedCode" />
                        <span>我已将恢复码保存在安全的地方</span>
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

              <!-- Card B: Open Stats -->
              <div class="feature-card">
                <div class="feature-head">
                  <div class="feature-icon">
                    <span class="material-symbols-rounded">bar_chart</span>
                  </div>
                  <div class="feature-meta">
                    <strong>开放统计（可选）</strong>
                    <span :class="openStats.enabled ? 'meta-on' : 'meta-sub'">
                      {{ openStats.enabled ? '已开启 · 匿名贡献古典收听趋势' : '默认关闭 · 匿名参与社区收听榜单' }}
                    </span>
                  </div>
                  <label class="mov-switch" aria-label="参与开放统计">
                    <input
                      type="checkbox"
                      :checked="openStats.enabled"
                      :disabled="openStats.busy"
                      @change="openStats.setEnabled(($event.target as HTMLInputElement).checked)"
                    />
                    <span class="track"><span class="thumb" /></span>
                  </label>
                </div>
                <p class="feature-desc">
                  仅上传去标识化的曲库标准 ID、来源与每日收听时长，不上传标题、本地路径、歌单或账号信息，与私人云同步完全独立。随时可在「设置 → 关于」查看内容或一键撤回。
                </p>
              </div>
            </section>

            <!-- Step 3: Quick Tips -->
            <section v-else class="step-pane">
              <div class="step-kicker">第 3 步 · 快速上手</div>
              <h2 class="step-title">几个容易错过的好用细节</h2>
              <p class="step-sub">花十秒扫一眼，桌面听古典会顺手很多。</p>

              <div class="tips-grid">
                <article class="tip-card">
                  <div class="tip-icon"><MovIcon name="queue" :size="18" /></div>
                  <div>
                    <strong>只收藏想要的乐章</strong>
                    <p>点曲目旁的分 P 数量，开启「多选」勾选需要的乐章，就能按顺序一键加入歌单或批量下载。</p>
                  </div>
                </article>
                <article class="tip-card">
                  <div class="tip-icon"><MovIcon name="compass" :size="18" /></div>
                  <div>
                    <strong>聚合搜索与跨平台混排</strong>
                    <p>在「探索」用聚合搜索对比各平台录音；本地文件、B 站、网易云和 QQ 音乐可拖进同一张歌单。</p>
                  </div>
                </article>
                <article class="tip-card">
                  <div class="tip-icon"><MovIcon name="smart" :size="18" /></div>
                  <div>
                    <strong>智能歌单 & 实听统计</strong>
                    <p>忘了原视频标题也没关系，「智能歌单」自动按作曲家、作品与演奏者整理听过的录音。</p>
                  </div>
                </article>
                <article class="tip-card">
                  <div class="tip-icon"><MovIcon name="panel" :size="18" /></div>
                  <div>
                    <strong>常用快捷键</strong>
                    <p class="kbd-line">
                      <kbd>Space</kbd> 播放
                      <kbd>Q</kbd> 队列与评论
                      <kbd>{{ primaryShortcut('F') }}</kbd> 搜索
                      <kbd>{{ primaryShortcut('P') }}</kbd> 播放页
                      <kbd>R</kbd> 循环
                    </p>
                  </div>
                </article>
              </div>

              <p class="step-footnote">
                之后随时可以在「设置 → 关于」重看新手引导或打开完整使用指南。
              </p>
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
  -webkit-backdrop-filter: blur(8px);
  backdrop-filter: blur(8px);
}

.mov-onboard-card {
  width: min(620px, 94vw);
  max-height: min(680px, 88vh);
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
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  padding: 0 24px 14px;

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
  padding: 4px 24px 16px;
}

.step-pane {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.step-kicker {
  font-size: 12px;
  font-weight: 600;
  color: var(--mov-gold);
  letter-spacing: 0.03em;
}

.step-title {
  margin: -4px 0 0;
  font-family: var(--mov-serif);
  font-size: 24px;
  font-weight: 600;
  line-height: 1.3;
}

.step-sub {
  margin: 0;
  font-size: 13.5px;
  color: var(--mov-sub);
  line-height: 1.55;
}

.platform-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 4px;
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
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: var(--mov-rail-bg);
  display: grid;
  place-items: center;
  flex: none;
}

.platform-info {
  flex: 1;
  min-width: 0;
}

.platform-title-line {
  display: flex;
  align-items: center;
  gap: 8px;

  strong {
    font-size: 14px;
    font-weight: 600;
  }
}

.status-tag {
  font-size: 12px;
  color: var(--mov-sub);

  &.on {
    color: var(--mov-gold);
  }
}

.platform-desc {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--mov-sub);
  line-height: 1.4;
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
  gap: 11px;
  padding: 15px 16px;
  border-radius: 16px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);

  &.connected {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    background: color-mix(in srgb, var(--mov-gold) 7%, var(--mov-surface));
  }
}

.feature-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.feature-icon {
  width: 40px;
  height: 40px;
  border-radius: 11px;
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
    font-size: 15px;
    font-weight: 600;
  }
}

.meta-sub {
  font-size: 12.5px;
  color: var(--mov-sub);
}

.meta-on {
  font-size: 12.5px;
  color: var(--mov-gold);
}

.feature-desc {
  margin: 0;
  font-size: 12.5px;
  color: var(--mov-sub);
  line-height: 1.55;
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
  padding-top: 4px;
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
  align-items: flex-start;
  gap: 8px;
  font-size: 12.5px;
  color: var(--mov-low);
  line-height: 1.45;
  cursor: pointer;

  input {
    margin-top: 2px;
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
  line-height: 1.45;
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

.tips-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-top: 4px;
}

.tip-card {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 13px 14px;
  border-radius: 14px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);

  strong {
    display: block;
    font-size: 13.5px;
    font-weight: 600;
    margin-bottom: 4px;
  }

  p {
    margin: 0;
    font-size: 12.5px;
    color: var(--mov-sub);
    line-height: 1.5;
  }
}

.tip-icon {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: var(--mov-tint);
  color: var(--mov-gold);
  display: grid;
  place-items: center;
  flex: none;
}

.kbd-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px 6px;

  kbd {
    font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
    font-size: 11px;
    padding: 1px 6px;
    border-radius: 5px;
    background: var(--mov-rail-bg);
    border: 1px solid var(--mov-line);
    color: var(--mov-text);
  }
}

.step-footnote {
  margin: 2px 0 0;
  font-size: 12px;
  color: var(--mov-sub);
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

@media (max-width: 560px) {
  .tips-grid {
    grid-template-columns: 1fr;
  }
}
</style>
