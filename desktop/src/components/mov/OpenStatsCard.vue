<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useOpenStatsStore, type OpenStatsCommunitySummary, type OpenStatsMine } from '@/stores/openStats'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useToastStore } from '@/stores/toast'
import {
  OPEN_STATS_SOURCE_LABELS,
  type OpenStatsPreviewSummary,
  type OpenStatsSource,
} from '@/modules/classical/openStats'

const openStats = useOpenStatsStore()
const catalog = useClassicalCatalogStore()
const toast = useToastStore()

type DialogTab = 'preview' | 'mine' | 'community'
const dialogOpen = ref(false)
const activeTab = ref<DialogTab>('preview')
const loading = ref(false)
const dialogError = ref('')
const preview = ref<OpenStatsPreviewSummary | null>(null)
const mine = ref<OpenStatsMine | null>(null)
const community = ref<OpenStatsCommunitySummary | null>(null)
const communityPeriod = ref<'week' | 'month' | 'year'>('month')
const confirmWithdraw = ref(false)

onMounted(() => {
  void openStats.refreshTokenStatus()
})

const lastUploadedText = computed(() => {
  if (!openStats.lastUploadedAt) return ''
  return new Date(openStats.lastUploadedAt).toLocaleString()
})

const summaryText = computed(() => {
  if (openStats.error) return openStats.error
  if (openStats.status) return openStats.status
  if (openStats.enabled) {
    return lastUploadedText.value
      ? `已参与 · 上次贡献于 ${lastUploadedText.value}`
      : '已开启 · 将每 6 小时自动同步一次去标识化的按日统计。'
  }
  return '默认关闭。自愿贡献去标识化的按日收听统计（仅含曲库标准 ID、来源与时长），与私人云同步完全独立。'
})

function formatMinutes(ms: number): string {
  const min = Math.floor(ms / 60000)
  if (min < 1) return `${Math.max(1, Math.round(ms / 1000))} 秒`
  if (min < 60) return `${min} 分钟`
  const h = Math.floor(min / 60)
  const r = min % 60
  return r > 0 ? `${h} 小时 ${r} 分钟` : `${h} 小时`
}

function sourceBreakdown(sources: Partial<Record<OpenStatsSource, number>>): string {
  return Object.entries(sources)
    .filter(([, ms]) => (ms || 0) > 0)
    .sort(([, a], [, b]) => (b || 0) - (a || 0))
    .map(([k, ms]) => `${OPEN_STATS_SOURCE_LABELS[k as OpenStatsSource] || k} ${formatMinutes(ms || 0)}`)
    .join(' · ')
}

function resolveLabel(kind: 'composer' | 'work' | 'performer', id: string): string {
  const dict = catalog.compiled?.dictionary
  if (!dict) return id
  try {
    if (kind === 'composer') return dict.composer(id)?.name || id
    if (kind === 'work') return dict.work(id)?.name || id
    return dict.performer(id)?.name || id
  } catch {
    return id
  }
}

async function openTab(tab: DialogTab) {
  activeTab.value = tab
  dialogOpen.value = true
  dialogError.value = ''
  loading.value = true
  try {
    if (tab === 'preview') {
      preview.value = await openStats.buildPreview(30)
    } else if (tab === 'mine') {
      mine.value = await openStats.fetchMine()
    } else {
      await catalog.ensureLoaded().catch(() => {})
      community.value = await openStats.fetchSummary(communityPeriod.value)
    }
  } catch (e) {
    dialogError.value = `读取失败：${String(e)}`
  } finally {
    loading.value = false
  }
}

async function changeCommunityPeriod(period: 'week' | 'month' | 'year') {
  communityPeriod.value = period
  await openTab('community')
}

async function syncNow() {
  const ok = await openStats.uploadNow(30, true)
  if (ok) toast.success('已同步开放统计')
  else if (openStats.error) toast.error(openStats.error)
}

async function handleWithdraw() {
  try {
    await openStats.withdrawAll()
    confirmWithdraw.value = false
    mine.value = null
    toast.success('已撤回全部开放统计贡献')
  } catch {
    toast.error('撤回失败，请稍后重试')
  }
}
</script>

<template>
  <div class="setting-card open-stats-card">
    <div class="setting-icon-wrap"><span class="material-symbols-rounded">bar_chart</span></div>
    <div class="setting-info">
      <div class="setting-title">开放统计</div>
      <div class="setting-desc">{{ summaryText }}</div>
      <div class="chip-wrap open-stats-actions">
        <button class="m3-chip sm" type="button" @click="openTab('preview')">查看贡献内容</button>
        <button class="m3-chip sm" type="button" @click="openTab('mine')">我的贡献</button>
        <button class="m3-chip sm" type="button" @click="openTab('community')">社区概况</button>
        <button
          v-if="openStats.enabled"
          class="m3-chip sm"
          type="button"
          :disabled="openStats.busy"
          @click="syncNow"
        >{{ openStats.busy ? '同步中…' : '立即贡献' }}</button>
        <button
          v-if="openStats.hasRemoteToken || openStats.enabled"
          class="m3-chip sm danger"
          type="button"
          :disabled="openStats.busy"
          @click="confirmWithdraw = true"
        >撤回全部</button>
      </div>
    </div>
    <label class="m3-switch" aria-label="参与开放统计">
      <input
        type="checkbox"
        :checked="openStats.enabled"
        :disabled="openStats.busy"
        @change="openStats.setEnabled(($event.target as HTMLInputElement).checked)"
      />
      <span class="track"><span class="thumb"></span></span>
    </label>
  </div>

  <Teleport to="body">
    <div v-if="dialogOpen" class="open-stats-overlay" @click.self="dialogOpen = false">
      <section class="open-stats-dialog" role="dialog" aria-modal="true" aria-label="开放统计详情" @keydown.esc="dialogOpen = false">
        <header>
          <h2>开放统计</h2>
          <div class="tab-bar">
            <button :class="{ active: activeTab === 'preview' }" type="button" @click="openTab('preview')">待贡献预览</button>
            <button :class="{ active: activeTab === 'mine' }" type="button" @click="openTab('mine')">我的贡献</button>
            <button :class="{ active: activeTab === 'community' }" type="button" @click="openTab('community')">社区概况</button>
          </div>
          <button type="button" class="close-btn" @click="dialogOpen = false">关闭</button>
        </header>

        <p v-if="loading" class="hint">正在读取…</p>
        <p v-else-if="dialogError" class="hint error">{{ dialogError }}</p>

        <template v-else-if="activeTab === 'preview' && preview">
          <p class="hint">
            以下内容仅来自本机近 30 天记录（不含其他同步设备），<strong>不会上传音频文件、本地路径、歌单、原始标题或账号信息</strong>。
          </p>
          <div class="stat-row">
            <span>{{ preview.dayCount }} 天</span>
            <span>{{ formatMinutes(preview.totalListenMs) }}</span>
            <span>{{ preview.totalPlays }} 次播放</span>
            <span>{{ preview.recognizedEntryCount }}/{{ preview.entryCount }} 条已识别曲库 ID</span>
          </div>
          <p class="hint">{{ sourceBreakdown(preview.sources) || '暂无可贡献记录' }}</p>
          <details v-if="preview.days.length" class="json-preview">
            <summary>查看将上传的原始 JSON（最近 3 天）</summary>
            <pre>{{ JSON.stringify(preview.days.slice(-3), null, 2) }}</pre>
          </details>
        </template>

        <template v-else-if="activeTab === 'mine' && mine">
          <p class="hint">云端当前保存了这台设备独立的随机凭据所对应的按日记录。退出私人云同步不会影响这里的凭据。</p>
          <div class="stat-row">
            <span>共 {{ mine.totalDays }} 天</span>
            <span>{{ formatMinutes(mine.totalListenMs) }}</span>
            <span>{{ mine.totalPlays }} 次播放</span>
          </div>
          <ul v-if="mine.days.length" class="day-list">
            <li v-for="d in mine.days" :key="d.day">
              <strong>{{ d.day }}</strong>
              <span>{{ formatMinutes(d.listenMs) }} · {{ d.plays }} 次 · {{ d.entryCount }} 条</span>
            </li>
          </ul>
          <p v-else class="hint">云端暂无你的贡献记录。</p>
        </template>

        <template v-else-if="activeTab === 'community' && community">
          <div class="period-bar">
            <button :class="{ active: communityPeriod === 'week' }" type="button" @click="changeCommunityPeriod('week')">近 7 天</button>
            <button :class="{ active: communityPeriod === 'month' }" type="button" @click="changeCommunityPeriod('month')">近 30 天</button>
            <button :class="{ active: communityPeriod === 'year' }" type="button" @click="changeCommunityPeriod('year')">近 1 年</button>
          </div>
          <template v-if="community.available">
            <div class="stat-row">
              <span>{{ community.participants }} 台设备</span>
              <span>{{ formatMinutes(community.totalListenMs || 0) }}</span>
              <span>{{ community.totalPlays || 0 }} 次播放</span>
            </div>
            <p class="hint">统计区间：{{ community.from }} 至 {{ community.to }}（仅展示不少于 {{ community.threshold }} 台设备的聚合结果）</p>
            <div v-if="community.composers?.length" class="rank-block">
              <h3>热门作曲家</h3>
              <ol>
                <li v-for="row in community.composers" :key="row.id">
                  <span>{{ resolveLabel('composer', row.id) }}</span>
                  <span class="meta">{{ formatMinutes(row.listenMs) }} · {{ row.listeners }} 台设备</span>
                </li>
              </ol>
            </div>
            <div v-if="community.works?.length" class="rank-block">
              <h3>热门作品</h3>
              <ol>
                <li v-for="row in community.works" :key="row.id">
                  <span>{{ resolveLabel('work', row.id) }}</span>
                  <span class="meta">{{ formatMinutes(row.listenMs) }} · {{ row.listeners }} 台设备</span>
                </li>
              </ol>
            </div>
            <div v-if="community.performers?.length" class="rank-block">
              <h3>热门演奏家 / 指挥 / 乐团</h3>
              <ol>
                <li v-for="row in community.performers" :key="row.id">
                  <span>{{ resolveLabel('performer', row.id) }}</span>
                  <span class="meta">{{ formatMinutes(row.listenMs) }} · {{ row.listeners }} 台设备</span>
                </li>
              </ol>
            </div>
          </template>
          <p v-else class="hint">当前周期内参与设备不足 {{ community.threshold }} 台，暂不展示聚合结果以保护隐私。</p>
        </template>
      </section>
    </div>

    <div v-if="confirmWithdraw" class="open-stats-overlay" @click.self="confirmWithdraw = false">
      <section class="open-stats-dialog confirm" role="alertdialog" aria-modal="true" aria-label="撤回全部贡献">
        <h2>撤回全部开放统计贡献？</h2>
        <p class="hint">这会关闭本机的开放统计开关，并删除云端与这台设备随机凭据关联的全部按日记录。本机播放统计不会被删除。</p>
        <div class="confirm-actions">
          <button type="button" @click="confirmWithdraw = false">取消</button>
          <button type="button" class="danger-btn" :disabled="openStats.busy" @click="handleWithdraw">
            {{ openStats.busy ? '撤回中…' : '确认撤回' }}
          </button>
        </div>
      </section>
    </div>
  </Teleport>
</template>

<style scoped>
.open-stats-actions {
  margin-top: 8px;
}
.open-stats-overlay {
  position: fixed;
  inset: 0;
  z-index: 3200;
  display: grid;
  place-items: center;
  background: rgba(0, 0, 0, 0.5);
}
.open-stats-dialog {
  width: min(640px, 92vw);
  max-height: 82vh;
  overflow: auto;
  padding: 22px 24px;
  border-radius: 20px;
  background: var(--md-surface-container-high);
  color: var(--md-on-surface);
  font-size: 14px;
  line-height: 1.55;
}
.open-stats-dialog.confirm {
  width: min(440px, 90vw);
}
header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}
header h2 {
  margin: 0;
  font-size: 18px;
  flex: 1 0 auto;
}
.tab-bar,
.period-bar,
.stat-row,
.confirm-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.tab-bar button,
.period-bar button,
.close-btn,
.confirm-actions button {
  border: 0;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--md-surface);
  color: var(--md-on-surface);
  cursor: pointer;
}
.tab-bar button.active,
.period-bar button.active {
  background: var(--md-primary);
  color: var(--md-on-primary);
}
.danger-btn {
  background: var(--md-error) !important;
  color: var(--md-on-error) !important;
}
.stat-row {
  margin: 10px 0;
  font-weight: 600;
}
.stat-row span {
  background: var(--md-surface);
  padding: 4px 10px;
  border-radius: 10px;
}
.hint {
  color: var(--md-on-surface-variant);
  margin: 8px 0;
}
.hint.error {
  color: var(--md-error);
}
.json-preview pre {
  margin: 8px 0 0;
  padding: 12px;
  border-radius: 12px;
  background: var(--md-surface);
  font-size: 12px;
  overflow: auto;
  max-height: 260px;
}
.day-list,
.rank-block ol {
  padding-left: 20px;
  margin: 8px 0;
}
.day-list li,
.rank-block li {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 0;
}
.meta {
  color: var(--md-on-surface-variant);
  font-size: 13px;
}
.rank-block h3 {
  margin: 14px 0 6px;
  font-size: 15px;
}
.confirm-actions {
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
