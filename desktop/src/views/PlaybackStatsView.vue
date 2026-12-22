<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import {
  STATS_PERIODS,
  usePlaybackStatsStore,
  type StatsPeriod,
  type TrackStat,
} from '@/stores/playbackStats'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import { resolveTrackSource } from '@/utils/trackSource'
import { statToTrackInfo } from '@/modules/classical/smartPlaylists'
import { useClassicalCatalogStore, getObservedBiliEvidence } from '@/stores/classicalCatalog'
import { basicSourceFromTrack } from '@/modules/classical/recognitionEngine'
import { extractTrackBvid } from '@/modules/playback/biliParts'
import {
  classicalListeningRows,
  classicalRecordingCredit,
  classicalRecordingRowText,
  type ListeningDimension,
  type ListeningRow,
  type SourceMeasure,
} from '@/modules/classical/presentation'
import { localizeEntityName } from '@/modules/classical/metadataLanguage'
import type { RecordingRecognition } from '@/modules/classical/types'

const router = useRouter()
const player = usePlayerStore()
const stats = usePlaybackStatsStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const showClearConfirm = ref(false)
const TOP_CHART_SIZE = 5
const activeDimension = ref<ListeningDimension>('RECORDING')

const DIMENSION_TABS: Array<{ key: ListeningDimension; label: string }> = [
  { key: 'RECORDING', label: '录音' },
  { key: 'COMPOSER', label: '作曲家' },
  { key: 'PERFORMER', label: '演奏者' },
  { key: 'WORK', label: '作品' },
]

const summary = computed(() => stats.current)
const sortedItems = computed(() => {
  const list = [...summary.value.items]
  if (stats.sortMode === 'playCount') {
    list.sort((a, b) => (b.playCount - a.playCount) || (b.totalListenMs - a.totalListenMs))
  } else {
    list.sort((a, b) => (b.totalListenMs - a.totalListenMs) || (b.playCount - a.playCount))
  }
  return list
})

// 对齐手机端 ClassicalListeningRows：同一套识别与统计分组逻辑（作曲家联名不重复计、多作品标为多作品、非古典/讲座独立归类）
const dimensionRows = computed<ListeningRow[]>(() => {
  void classical.evidenceGeneration
  const engine = classical.compiled?.engine
  const sources: SourceMeasure[] = []
  const evidence = new Map<string, RecordingRecognition>()
  for (const item of summary.value.items) {
    const track = statToTrackInfo(item)
    if (!track) continue
    sources.push({
      key: item.identityKey,
      title: item.name || track.title,
      ms: item.totalListenMs,
      plays: item.playCount,
      coverUrl: item.coverUrl,
    })
    if (engine) {
      const bvid = extractTrackBvid(track)
      const observed = bvid ? getObservedBiliEvidence(bvid) : null
      const src = basicSourceFromTrack(track, observed?.description || '', observed)
      evidence.set(item.identityKey, engine.recognize(src))
    }
  }
  return classicalListeningRows(sources, evidence, activeDimension.value, stats.sortMode === 'playCount')
})

function dimensionRowLabel(row: ListeningRow): string {
  if (row.unlabelled === 'MULTIPLE_WORKS') return '多作品合集'
  if (row.unlabelled === 'NON_PERFORMANCE') return '讲座 / 非演出'
  if (row.unlabelled === 'UNKNOWN') return '未识别'
  const raw = row.label || t('stats.unknown_track')
  if (activeDimension.value === 'COMPOSER' || activeDimension.value === 'PERFORMER') {
    return raw
      .split(' / ')
      .map(part => localizeEntityName(part, classical.language))
      .join(' / ')
  }
  return raw
}

function statDisplay(item: TrackStat) {
  const track = statToTrackInfo(item)
  if (!track) return { title: item.name || t('stats.unknown_track'), meta: item.artist || '' }
  const fields = classical.displayForTrack(track)
  const credit = classicalRecordingCredit(track)
  const row = classicalRecordingRowText(fields, {
    fallbackPerformer: credit.performer,
    uploader: credit.uploader,
  })
  const metaParts = [row.composer, row.performer, row.recordingInfo, row.uploader].filter(
    (s): s is string => Boolean(s),
  )
  return {
    title: row.title || item.name || t('stats.unknown_track'),
    meta: metaParts.join(' · ') || item.artist || '',
  }
}

const topTracks = computed(() => sortedItems.value.slice(0, TOP_CHART_SIZE))
const topDimensionRows = computed(() => dimensionRows.value.slice(0, TOP_CHART_SIZE))
const trendPoints = computed(() => summary.value.trend ?? [])
const trendMax = computed(() => Math.max(1, ...trendPoints.value.map(p => stats.sortMode === 'playCount' ? p.playCount : p.listenMs)))
// 条形图按当前排序指标归一
const chartMax = computed(() => {
  if (activeDimension.value !== 'RECORDING') {
    return Math.max(1, ...topDimensionRows.value.map(r => stats.sortMode === 'playCount' ? r.plays : r.ms))
  }
  return Math.max(1, ...topTracks.value.map(item => stats.sortMode === 'playCount' ? item.playCount : item.totalListenMs))
})

const ROLLING_PERIOD_LABELS: Record<StatsPeriod, string> = {
  day: '今天',
  week: '近7天',
  month: '近30天',
  year: '近一年',
  all: '全部',
}

function periodLabel(period: StatsPeriod): string {
  return ROLLING_PERIOD_LABELS[period] || t(`stats.period_${period}`)
}

function formatListenTime(ms: number): string {
  const totalSec = Math.floor(Math.max(0, ms) / 1000)
  const totalMinutes = Math.floor(totalSec / 60)
  const hours = Math.floor(totalMinutes / 60)
  const minutes = totalMinutes % 60
  if (hours > 0) return `${hours}h ${minutes}m`
  if (totalMinutes > 0) return `${totalMinutes}m`
  return `${totalSec}s`
}

function barScale(item: TrackStat): number {
  const v = stats.sortMode === 'playCount' ? item.playCount : item.totalListenMs
  return Math.max(0.04, v / chartMax.value)
}

function dimensionBarScale(row: ListeningRow): number {
  const v = stats.sortMode === 'playCount' ? row.plays : row.ms
  return Math.max(0.04, v / chartMax.value)
}

function trendHeightPct(listenMs: number, playCount: number): number {
  const v = stats.sortMode === 'playCount' ? playCount : listenMs
  if (v <= 0) return 4
  return Math.max(8, Math.round((v / trendMax.value) * 100))
}

function statToTrack(item: TrackStat): TrackInfo | null {
  return statToTrackInfo(item)
}

function playStat(item: TrackStat) {
  const track = statToTrack(item)
  if (!track) return
  void player.play(track)
}

async function confirmClear() {
  showClearConfirm.value = false
  await stats.clearAll()
}

onMounted(() => {
  void classical.ensureLoaded()
  void stats.flushAndRefresh()
})

onUnmounted(() => {
  showClearConfirm.value = false
})
</script>

<template>
  <div class="detail-view">
    <div class="detail-header">
      <button class="back-btn" @click="router.back()">
        <span class="material-symbols-rounded">arrow_back</span>
      </button>
      <div class="header-title">{{ t('stats.title') }}</div>
      <div class="header-spacer" />
      <button
        class="action-btn danger"
        :title="t('stats.clear')"
        @click="showClearConfirm = true"
      >
        <span class="material-symbols-rounded">delete_sweep</span>
      </button>
    </div>

    <div class="period-bar">
      <button
        v-for="period in STATS_PERIODS"
        :key="period"
        class="period-chip"
        :class="{ active: stats.activePeriod === period }"
        @click="stats.activePeriod = period"
      >
        {{ periodLabel(period) }}
      </button>
      <div class="period-spacer" />
      <div class="sort-toggle" role="group" aria-label="排序方式">
        <button
          class="sort-chip"
          :class="{ active: stats.sortMode === 'listenTime' }"
          @click="stats.sortMode = 'listenTime'"
        >按时长</button>
        <button
          class="sort-chip"
          :class="{ active: stats.sortMode === 'playCount' }"
          @click="stats.sortMode = 'playCount'"
        >按次数</button>
      </div>
    </div>

    <div class="summary-card">
      <div class="summary-metric">
        <span class="material-symbols-rounded">headphones</span>
        <div class="metric-value">{{ summary.totalPlayCount }}</div>
        <div class="metric-label">{{ t('stats.play_count') }}</div>
      </div>
      <div class="summary-metric">
        <span class="material-symbols-rounded">schedule</span>
        <div class="metric-value">{{ formatListenTime(summary.totalListenMs) }}</div>
        <div class="metric-label">{{ t('stats.listen_time') }}</div>
      </div>
      <div class="summary-metric">
        <span class="material-symbols-rounded">library_music</span>
        <div class="metric-value">{{ summary.trackCount }}</div>
        <div class="metric-label">{{ t('stats.track_count') }}</div>
      </div>
    </div>

    <div v-if="stats.loading && !summary.items.length" class="empty-state">
      <span class="material-symbols-rounded spinning">progress_activity</span>
    </div>

    <div v-else-if="!summary.items.length" class="empty-state">
      <span class="material-symbols-rounded">bar_chart</span>
      <p>{{ t('stats.empty') }}</p>
    </div>

    <template v-else>
      <template v-if="trendPoints.length > 1">
        <div class="section-title">收听趋势（{{ stats.sortMode === 'listenTime' ? '按时长' : '按次数' }}）</div>
        <div class="trend-chart">
          <div
            v-for="(pt, idx) in trendPoints"
            :key="`${pt.label}-${idx}`"
            class="trend-col"
            :title="`${pt.label} · ${formatListenTime(pt.listenMs)} · ${pt.playCount} 次`"
          >
            <div class="trend-bar-wrap">
              <div
                class="trend-bar"
                :class="{ empty: (stats.sortMode === 'playCount' ? pt.playCount : pt.listenMs) <= 0 }"
                :style="{ height: `${trendHeightPct(pt.listenMs, pt.playCount)}%` }"
              />
            </div>
            <div class="trend-label">{{ trendPoints.length <= 12 || idx % 5 === 0 || idx === trendPoints.length - 1 ? pt.label : '' }}</div>
          </div>
        </div>
      </template>

      <div class="period-bar" style="margin-top: -6px;">
        <button
          v-for="tab in DIMENSION_TABS"
          :key="tab.key"
          class="period-chip"
          :class="{ active: activeDimension === tab.key }"
          @click="activeDimension = tab.key"
        >
          {{ tab.label }}
        </button>
      </div>

      <div class="section-title">{{ stats.sortMode === 'listenTime' ? '收听时长排行' : t('stats.most_played') }}</div>
      <div v-if="activeDimension === 'RECORDING'" class="chart">
        <div v-for="item in topTracks" :key="item.identityKey" class="chart-row">
          <div class="chart-name" :title="item.name">{{ statDisplay(item).title }}</div>
          <div class="chart-track">
            <div class="chart-bar" :style="{ transform: `scaleX(${barScale(item)})` }" />
          </div>
          <div class="chart-value">{{ stats.sortMode === 'playCount' ? item.playCount : formatListenTime(item.totalListenMs) }}</div>
        </div>
      </div>
      <div v-else class="chart">
        <div v-for="row in topDimensionRows" :key="row.key" class="chart-row">
          <div class="chart-name" :title="dimensionRowLabel(row)">{{ dimensionRowLabel(row) }}</div>
          <div class="chart-track">
            <div class="chart-bar" :style="{ transform: `scaleX(${dimensionBarScale(row)})` }" />
          </div>
          <div class="chart-value">{{ stats.sortMode === 'playCount' ? row.plays : formatListenTime(row.ms) }}</div>
        </div>
      </div>

      <div v-if="activeDimension === 'RECORDING'" class="track-list">
        <div
          v-for="(item, index) in sortedItems"
          :key="item.identityKey"
          class="track-item"
          :class="{ active: player.currentTrack?.id === item.id }"
          @click="playStat(item)"
        >
          <div class="track-index">
            <span class="index-num" :class="{ top: index < 3 }">{{ index + 1 }}</span>
          </div>
          <div class="track-cover">
            <BilibiliCoverImage v-if="item.coverUrl" :src="item.coverUrl" loading="lazy" />
            <span v-else class="material-symbols-rounded filled">music_note</span>
            <MovSourceMark :source="resolveTrackSource(statToTrack(item))" badge />
          </div>
          <div class="track-info">
            <div class="track-title" :title="item.name">{{ statDisplay(item).title }}</div>
            <div class="track-meta">{{ statDisplay(item).meta }}</div>
          </div>
          <div class="track-stat">
            <div class="stat-primary">{{ stats.sortMode === 'listenTime' ? formatListenTime(item.totalListenMs) : t('stats.times', { count: item.playCount }) }}</div>
            <div class="stat-secondary">{{ stats.sortMode === 'listenTime' ? t('stats.times', { count: item.playCount }) : formatListenTime(item.totalListenMs) }}</div>
          </div>
        </div>
      </div>

      <div v-else class="track-list">
        <div
          v-for="(row, index) in dimensionRows"
          :key="row.key"
          class="track-item"
        >
          <div class="track-index">
            <span class="index-num" :class="{ top: index < 3 }">{{ index + 1 }}</span>
          </div>
          <div class="track-info">
            <div class="track-title">{{ dimensionRowLabel(row) }}</div>
            <div class="track-meta">{{ row.sources.length }} 条录音</div>
          </div>
          <div class="track-stat">
            <div class="stat-primary">{{ stats.sortMode === 'listenTime' ? formatListenTime(row.ms) : t('stats.times', { count: row.plays }) }}</div>
            <div class="stat-secondary">{{ stats.sortMode === 'listenTime' ? t('stats.times', { count: row.plays }) : formatListenTime(row.ms) }}</div>
          </div>
        </div>
      </div>
    </template>

    <Teleport to="body">
      <div v-if="showClearConfirm" class="dialog-overlay" @click="showClearConfirm = false">
        <div class="dialog-card" @click.stop>
          <h3>{{ t('stats.clear') }}</h3>
          <p>{{ t('stats.clear_confirm_msg') }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showClearConfirm = false">
              {{ t('common.cancel') }}
            </button>
            <button class="dialog-btn danger" @click="confirmClear">
              {{ t('stats.clear_confirm_btn') }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/detail-view.scss' as *;

.header-title {
  font-size: 18px;
  font-weight: 600;
  flex-shrink: 0;
}

.header-spacer { flex: 1; }

.action-btn {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-high); }
  &.danger:hover { color: var(--md-error, #FFB4AB); }
  .material-symbols-rounded { font-size: 22px; }
}

.period-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.period-spacer { flex: 1; }

.sort-toggle {
  display: inline-flex;
  padding: 2px;
  border-radius: var(--radius-full);
  background: var(--md-surface-container);
  border: 1px solid var(--md-outline-variant);
}

.sort-chip {
  padding: 5px 12px;
  border-radius: var(--radius-full);
  font-size: 12px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short), color var(--duration-short);
  &.active {
    background: var(--md-secondary-container);
    color: var(--md-on-secondary-container);
  }
}

.trend-chart {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  height: 112px;
  padding: 14px 12px 6px;
  margin-bottom: 24px;
  border-radius: var(--radius-lg);
  background: var(--md-surface-container);
}

.trend-col {
  flex: 1;
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.trend-bar-wrap {
  flex: 1;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
}

.trend-bar {
  width: min(22px, 85%);
  border-radius: 4px 4px 2px 2px;
  background: var(--md-primary);
  transition: height 280ms var(--ease-standard);
  &.empty {
    background: var(--md-surface-container-highest);
    opacity: 0.45;
  }
}

.trend-label {
  font-size: 10px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  height: 14px;
}

.period-chip {
  padding: 7px 18px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  border: 1px solid var(--md-outline-variant, rgba(255, 255, 255, 0.12));
  transition:
    background var(--duration-short) var(--easing-standard, ease),
    color var(--duration-short) var(--easing-standard, ease),
    border-color var(--duration-short) var(--easing-standard, ease);

  &:hover { background: var(--md-surface-container-high); }

  &.active {
    background: var(--md-secondary-container);
    color: var(--md-on-secondary-container);
    border-color: transparent;
  }
}

.summary-card {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  padding: 20px 12px;
  margin-bottom: 24px;
  border-radius: var(--radius-xl, 28px);
  background: var(--md-surface-container);
}

.summary-metric {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  min-width: 0;

  .material-symbols-rounded {
    font-size: 22px;
    color: var(--md-primary);
    margin-bottom: 4px;
  }
}

.metric-value {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}

.metric-label {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.section-title {
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 12px;
}

.chart {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 28px;
}

.chart-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.chart-name {
  flex: 0 0 120px;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--md-on-surface-variant);
}

.chart-track {
  flex: 1;
  height: 22px;
  border-radius: var(--radius-full);
  background: var(--md-surface-container-high);
  overflow: hidden;
}

.chart-bar {
  height: 100%;
  width: 100%;
  transform-origin: left center;
  border-radius: var(--radius-full);
  background: var(--md-primary);
  // 切换区间时条形平滑重排，而不是瞬间跳变
  transition: transform 420ms var(--easing-emphasized, cubic-bezier(0.2, 0, 0, 1));
  will-change: transform;
}

.chart-value {
  flex: 0 0 44px;
  text-align: right;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--md-on-surface-variant);
}

.index-num.top {
  color: var(--md-primary);
  font-weight: 600;
}

.track-stat {
  flex-shrink: 0;
  text-align: right;
  min-width: 78px;
}

.stat-primary {
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--md-primary);
}

.stat-secondary {
  font-size: 11px;
  opacity: 0.6;
  color: var(--md-on-surface-variant);
}

.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 64px 0;
  color: var(--md-on-surface-variant);

  .material-symbols-rounded { font-size: 44px; opacity: 0.4; }
  p { font-size: 14px; opacity: 0.7; }
}

.spinning { animation: stats-spin 1s linear infinite; }

@keyframes stats-spin {
  to { transform: rotate(360deg); }
}

@media (prefers-reduced-motion: reduce) {
  .chart-bar { transition: none; }
  .spinning { animation: none; }
}

.dialog-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 500;
}

.dialog-card {
  background: var(--md-surface-container-high);
  border-radius: var(--radius-xl, 28px);
  padding: 24px;
  min-width: 300px;
  max-width: 400px;

  h3 { font-size: 18px; font-weight: 600; margin-bottom: 12px; }
  p { font-size: 14px; color: var(--md-on-surface-variant); line-height: 1.5; }
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 20px;
}

.dialog-btn {
  padding: 8px 20px;
  border-radius: var(--radius-full);
  font-size: 14px;
  font-weight: 500;
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-highest); }
  &.danger { color: var(--md-error, #FFB4AB); }
  &.danger:hover { background: color-mix(in srgb, var(--md-error, #FFB4AB) 12%, transparent); }
}
</style>
