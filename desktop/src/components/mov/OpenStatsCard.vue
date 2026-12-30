<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useOpenStatsStore, type OpenStatsCommunitySummary, type OpenStatsMine } from '@/stores/openStats'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useToastStore } from '@/stores/toast'
import {
  openStatsSourceLabel,
  type OpenStatsPreviewSummary,
  type OpenStatsSource,
} from '@/modules/classical/openStats'

const { t, locale } = useI18n()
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
  return new Date(openStats.lastUploadedAt).toLocaleString(locale.value)
})

const summaryText = computed(() => {
  if (openStats.error) return openStats.error
  if (openStats.status) return openStats.status
  if (!openStats.enabled) {
    return openStats.hasRemoteToken
      ? t('open_stats.desc_off_with_token')
      : t('open_stats.desc_off')
  }
  return lastUploadedText.value
    ? t('open_stats.desc_on_last', { time: lastUploadedText.value })
    : t('open_stats.desc_on')
})

function formatMinutes(ms: number): string {
  const min = Math.floor(ms / 60000)
  if (ms <= 0) return t('open_stats.dur_seconds', { n: 0 })
  if (min < 1) return t('open_stats.dur_seconds', { n: Math.max(1, Math.round(ms / 1000)) })
  if (min < 60) return t('open_stats.dur_minutes', { n: min })
  const h = Math.floor(min / 60)
  const r = min % 60
  return r > 0 ? t('open_stats.dur_hours_minutes', { h, m: r }) : t('open_stats.dur_hours', { h })
}

function sourceBreakdown(sources: Partial<Record<OpenStatsSource, number>>): string {
  return Object.entries(sources)
    .filter(([, ms]) => (ms || 0) > 0)
    .sort(([, a], [, b]) => (b || 0) - (a || 0))
    .map(([k, ms]) => `${openStatsSourceLabel(k as OpenStatsSource)} ${formatMinutes(ms || 0)}`)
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
    dialogError.value = t('open_stats.read_failed', { error: String(e) })
  } finally {
    loading.value = false
  }
}

async function changeCommunityPeriod(period: 'week' | 'month' | 'year') {
  communityPeriod.value = period
  await openTab('community')
}

async function handleWithdraw() {
  try {
    await openStats.withdrawAll()
    confirmWithdraw.value = false
    mine.value = null
    toast.success(t('open_stats.toast_withdrawn'))
  } catch {
    toast.error(t('open_stats.toast_withdraw_failed'))
  }
}
</script>

<template>
  <div class="setting-card open-stats-card">
    <div class="setting-icon-wrap"><span class="material-symbols-rounded">bar_chart</span></div>
    <div class="setting-info">
      <div class="setting-title">{{ t('open_stats.title') }}</div>
      <div class="setting-desc">{{ summaryText }}</div>
    </div>
    <div class="open-stats-actions">
      <button class="m3-chip sm" type="button" @click="openTab('preview')">{{ t('open_stats.view_details') }}</button>
      <button
        v-if="openStats.hasRemoteToken"
        class="m3-chip sm danger"
        type="button"
        :disabled="openStats.busy"
        @click="confirmWithdraw = true"
      >{{ t('open_stats.withdraw_upload') }}</button>
    </div>
    <label class="m3-switch">
      <input
        type="checkbox"
        :aria-label="t('open_stats.title')"
        :checked="openStats.enabled"
        :disabled="openStats.busy"
        @change="openStats.setEnabled(($event.target as HTMLInputElement).checked)"
      />
      <span class="track"><span class="thumb"></span></span>
    </label>
  </div>

  <Teleport to="body">
    <div v-if="dialogOpen" class="open-stats-overlay" @click.self="dialogOpen = false">
      <section class="open-stats-dialog" role="dialog" aria-modal="true" :aria-label="t('open_stats.dialog_label')" @keydown.esc="dialogOpen = false">
        <header>
          <h2>{{ t('open_stats.dialog_title') }}</h2>
          <div class="tab-bar">
            <button :class="{ active: activeTab === 'preview' }" type="button" @click="openTab('preview')">{{ t('open_stats.tab_preview') }}</button>
            <button :class="{ active: activeTab === 'mine' }" type="button" @click="openTab('mine')">{{ t('open_stats.tab_mine') }}</button>
            <button :class="{ active: activeTab === 'community' }" type="button" @click="openTab('community')">{{ t('open_stats.tab_community') }}</button>
          </div>
          <button type="button" class="close-btn" @click="dialogOpen = false">{{ t('common.close') }}</button>
        </header>

        <p v-if="loading" class="hint">{{ t('open_stats.loading') }}</p>
        <p v-else-if="dialogError" class="hint error">{{ dialogError }}</p>

        <template v-else-if="activeTab === 'preview' && preview">
          <p class="hint">
            {{ t('open_stats.preview_intro_1') }}<strong>{{ t('open_stats.preview_intro_strong') }}</strong>
          </p>
          <div class="stat-row">
            <span>{{ t('open_stats.days_count', { count: preview.dayCount }) }}</span>
            <span>{{ formatMinutes(preview.totalListenMs) }}</span>
            <span>{{ t('open_stats.plays_count', { count: preview.totalPlays }) }}</span>
            <span>{{ t('open_stats.recognized_entries', { recognized: preview.recognizedEntryCount, total: preview.entryCount }) }}</span>
          </div>
          <p class="hint">{{ sourceBreakdown(preview.sources) || t('open_stats.no_uploadable') }}</p>
          <details v-if="preview.days.length" class="json-preview">
            <summary>{{ t('open_stats.raw_json_summary') }}</summary>
            <pre>{{ JSON.stringify(preview.days.slice(-3), null, 2) }}</pre>
          </details>
        </template>

        <template v-else-if="activeTab === 'mine' && mine">
          <p class="hint">{{ t('open_stats.mine_intro') }}</p>
          <div class="stat-row">
            <span>{{ t('open_stats.total_days', { count: mine.totalDays }) }}</span>
            <span>{{ formatMinutes(mine.totalListenMs) }}</span>
            <span>{{ t('open_stats.plays_count', { count: mine.totalPlays }) }}</span>
          </div>
          <ul v-if="mine.days.length" class="day-list">
            <li v-for="d in mine.days" :key="d.day">
              <strong>{{ d.day }}</strong>
              <span>{{ t('open_stats.day_row_meta', { duration: formatMinutes(d.listenMs), plays: d.plays, entries: d.entryCount }) }}</span>
            </li>
          </ul>
          <p v-else class="hint">{{ t('open_stats.mine_empty') }}</p>
        </template>

        <template v-else-if="activeTab === 'community' && community">
          <div class="period-bar">
            <button :class="{ active: communityPeriod === 'week' }" type="button" @click="changeCommunityPeriod('week')">{{ t('open_stats.period_week') }}</button>
            <button :class="{ active: communityPeriod === 'month' }" type="button" @click="changeCommunityPeriod('month')">{{ t('open_stats.period_month') }}</button>
            <button :class="{ active: communityPeriod === 'year' }" type="button" @click="changeCommunityPeriod('year')">{{ t('open_stats.period_year') }}</button>
          </div>
          <template v-if="community.available">
            <div class="stat-row">
              <span>{{ t('open_stats.devices_count', { count: community.participants }) }}</span>
              <span>{{ formatMinutes(community.totalListenMs || 0) }}</span>
              <span>{{ t('open_stats.plays_count', { count: community.totalPlays || 0 }) }}</span>
            </div>
            <p class="hint">{{ t('open_stats.range_hint', { from: community.from, to: community.to, threshold: community.threshold }) }}</p>
            <div v-if="community.composers?.length" class="rank-block">
              <h3>{{ t('open_stats.top_composers') }}</h3>
              <ol>
                <li v-for="row in community.composers" :key="row.id">
                  <span>{{ resolveLabel('composer', row.id) }}</span>
                  <span class="meta">{{ t('open_stats.rank_meta', { duration: formatMinutes(row.listenMs), listeners: row.listeners }) }}</span>
                </li>
              </ol>
            </div>
            <div v-if="community.works?.length" class="rank-block">
              <h3>{{ t('open_stats.top_works') }}</h3>
              <ol>
                <li v-for="row in community.works" :key="row.id">
                  <span>{{ resolveLabel('work', row.id) }}</span>
                  <span class="meta">{{ t('open_stats.rank_meta', { duration: formatMinutes(row.listenMs), listeners: row.listeners }) }}</span>
                </li>
              </ol>
            </div>
            <div v-if="community.performers?.length" class="rank-block">
              <h3>{{ t('open_stats.top_performers') }}</h3>
              <ol>
                <li v-for="row in community.performers" :key="row.id">
                  <span>{{ resolveLabel('performer', row.id) }}</span>
                  <span class="meta">{{ t('open_stats.rank_meta', { duration: formatMinutes(row.listenMs), listeners: row.listeners }) }}</span>
                </li>
              </ol>
            </div>
            <div v-if="community.items?.length" class="rank-block">
              <h3>{{ t('open_stats.top_items') }}</h3>
              <ol>
                <li v-for="row in community.items" :key="`${row.source}:${row.itemId}`">
                  <span>{{ openStatsSourceLabel(row.source as OpenStatsSource) }} · {{ row.itemId }}</span>
                  <span class="meta">{{ t('open_stats.rank_meta', { duration: formatMinutes(row.listenMs), listeners: row.listeners }) }}</span>
                </li>
              </ol>
            </div>
          </template>
          <p v-else class="hint">{{ t('open_stats.below_threshold', { threshold: community.threshold }) }}</p>
        </template>
      </section>
    </div>

    <div v-if="confirmWithdraw" class="open-stats-overlay" @click.self="confirmWithdraw = false">
      <section class="open-stats-dialog confirm" role="alertdialog" aria-modal="true" :aria-label="t('open_stats.withdraw_dialog_title')">
        <h2>{{ t('open_stats.withdraw_dialog_title') }}</h2>
        <p class="hint">{{ t('open_stats.withdraw_dialog_desc') }}</p>
        <div class="confirm-actions">
          <button type="button" @click="confirmWithdraw = false">{{ t('settings.cancel') }}</button>
          <button type="button" class="danger-btn" :disabled="openStats.busy" @click="handleWithdraw">
            {{ openStats.busy ? t('open_stats.withdrawing') : t('open_stats.confirm_withdraw') }}
          </button>
        </div>
      </section>
    </div>
  </Teleport>
</template>

<style scoped lang="scss">
@use '@/styles/settings-controls';

.open-stats-actions {
  display: flex;
  gap: 8px;
}

@container settings (max-width: 620px) {
  .open-stats-card {
    display: grid;
    grid-template-columns: auto 1fr auto;
  }
  .open-stats-actions {
    grid-column: 2 / -1;
    grid-row: 2;
    flex-wrap: wrap;
  }
  .m3-switch {
    grid-area: 1 / 3;
  }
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
