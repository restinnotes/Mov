<script setup lang="ts">
import ClassicalReview from '@/components/ClassicalReview.vue'
import MovCoachHint from '@/components/mov/MovCoachHint.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { computed, onMounted, onUnmounted, ref } from 'vue'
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

const player = usePlayerStore()
const stats = usePlaybackStatsStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const showClearConfirm = ref(false)
const activeDimension = ref<ListeningDimension>('RECORDING')

const DIMENSION_TABS = computed<Array<{ key: ListeningDimension; label: string }>>(() => [
  { key: 'RECORDING', label: t('stats.dim_recording') },
  { key: 'COMPOSER', label: t('home.dim_composer') },
  { key: 'PERFORMER', label: t('home.dim_performer') },
  { key: 'WORK', label: t('home.dim_work') },
])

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
const measuredTracks = computed(() => {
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
      evidence.set(item.identityKey, engine.recognizeListening(src))
    }
  }
  return { sources, evidence }
})

const dimensionRows = computed<ListeningRow[]>(() => {
  const { sources, evidence } = measuredTracks.value
  return classicalListeningRows(sources, evidence, activeDimension.value, stats.sortMode === 'playCount')
})

const rankedDimensionRows = computed<ListeningRow[]>(() =>
  dimensionRows.value.filter(r => r.unlabelled === 'NONE'),
)
const unlabelledDimensionRows = computed<ListeningRow[]>(() =>
  dimensionRows.value.filter(r => r.unlabelled !== 'NONE'),
)
const unlabelledExpanded = ref(false)
const unlabelledTotals = computed(() => {
  const rows = unlabelledDimensionRows.value
  return {
    sources: rows.reduce((acc, r) => acc + r.sources.length, 0),
    ms: rows.reduce((acc, r) => acc + r.ms, 0),
    plays: rows.reduce((acc, r) => acc + r.plays, 0),
  }
})
function selectDimension(dim: ListeningDimension) {
  activeDimension.value = dim
  unlabelledExpanded.value = false
}

function dimensionRowLabel(row: ListeningRow): string {
  if (row.unlabelled === 'MULTIPLE_WORKS') return t('stats.unlabelled_multi')
  if (row.unlabelled === 'NON_PERFORMANCE') return t('stats.unlabelled_non_perf')
  if (row.unlabelled === 'UNKNOWN') return t('stats.unlabelled_unknown')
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

const trendPoints = computed(() => summary.value.trend ?? [])
const trendMax = computed(() => Math.max(1, ...trendPoints.value.map(p => stats.sortMode === 'playCount' ? p.playCount : p.listenMs)))

function periodLabel(period: StatsPeriod): string {
  switch (period) {
    case 'day': return t('stats.range_day')
    case 'week': return t('stats.range_week')
    case 'month': return t('stats.range_month')
    case 'year': return t('stats.range_year')
    case 'all': return t('home.view_all')
  }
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
  player.playPreservingQueue(track)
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
  <div class="detail-view music-page">
    <header class="mov-page-head">
      <h1 class="mov-page-title">{{ t('stats.title') }}</h1>
      <ClassicalReview />
      <button
        class="action-btn danger"
        :title="t('stats.clear')"
        @click="showClearConfirm = true"
      >
        <span class="material-symbols-rounded">delete_sweep</span>
      </button>
    </header>

    <MovCoachHint hint-key="stats_listening_v1" :active="summary.trackCount > 0"
      :text="t('stats.coach_duration_hint')" />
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
      <div class="sort-toggle" role="group" :aria-label="t('smart.sort_aria')">
        <button
          class="sort-chip"
          :class="{ active: stats.sortMode === 'listenTime' }"
          @click="stats.sortMode = 'listenTime'"
        >{{ t('stats.by_duration_short') }}</button>
        <button
          class="sort-chip"
          :class="{ active: stats.sortMode === 'playCount' }"
          @click="stats.sortMode = 'playCount'"
        >{{ t('stats.by_count_short') }}</button>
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
        <div class="section-title">{{ t('stats.trend_heading', { mode: stats.sortMode === 'listenTime' ? t('stats.by_duration_short') : t('stats.by_count_short') }) }}</div>
        <div class="trend-chart">
          <div
            v-for="(pt, idx) in trendPoints"
            :key="`${pt.label}-${idx}`"
            class="trend-col"
            :title="t('stats.trend_tooltip', { label: pt.label, duration: formatListenTime(pt.listenMs), plays: pt.playCount })"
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
          @click="selectDimension(tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>

      <div class="section-title">{{ stats.sortMode === 'listenTime' ? t('stats.duration_ranking') : t('stats.most_played') }}</div>

      <div v-if="activeDimension === 'RECORDING'" class="track-list">
        <div
          v-for="(item, index) in sortedItems"
          :key="item.identityKey"
          class="track-item"
          :class="{ active: player.currentTrack?.id === item.id }"
          v-bind="trackRowBindings(() => playStat(item))"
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
          v-for="(row, index) in rankedDimensionRows"
          :key="row.key"
          class="track-item"
        >
          <div class="track-index">
            <span class="index-num" :class="{ top: index < 3 }">{{ index + 1 }}</span>
          </div>
          <div class="track-info">
            <div class="track-title">{{ dimensionRowLabel(row) }}</div>
            <div class="track-meta">{{ t('stats.recordings_count', { count: row.sources.length }) }}</div>
          </div>
          <div class="track-stat">
            <div class="stat-primary">{{ stats.sortMode === 'listenTime' ? formatListenTime(row.ms) : t('stats.times', { count: row.plays }) }}</div>
            <div class="stat-secondary">{{ stats.sortMode === 'listenTime' ? t('stats.times', { count: row.plays }) : formatListenTime(row.ms) }}</div>
          </div>
        </div>

        <template v-if="unlabelledDimensionRows.length">
          <button
            type="button"
            class="track-item unlabelled-toggle"
            :aria-expanded="unlabelledExpanded"
            @click="unlabelledExpanded = !unlabelledExpanded"
          >
            <div class="track-index">
              <span class="material-symbols-rounded unlabelled-chevron">{{ unlabelledExpanded ? 'expand_less' : 'expand_more' }}</span>
            </div>
            <div class="track-info">
              <div class="track-title unlabelled-title">{{ t('stats.unranked_recordings', { count: unlabelledTotals.sources }) }}</div>
              <div class="track-meta">{{ unlabelledDimensionRows.map(dimensionRowLabel).join(' · ') }}</div>
            </div>
            <div class="track-stat">
              <div class="stat-primary unlabelled-metric">{{ stats.sortMode === 'listenTime' ? formatListenTime(unlabelledTotals.ms) : t('stats.times', { count: unlabelledTotals.plays }) }}</div>
              <div class="stat-secondary">{{ stats.sortMode === 'listenTime' ? t('stats.times', { count: unlabelledTotals.plays }) : formatListenTime(unlabelledTotals.ms) }}</div>
            </div>
          </button>
          <template v-if="unlabelledExpanded">
            <div
              v-for="row in unlabelledDimensionRows"
              :key="row.key"
              class="track-item unlabelled-child"
            >
              <div class="track-index" />
              <div class="track-info">
                <div class="track-title unlabelled-title">{{ dimensionRowLabel(row) }}</div>
                <div class="track-meta">{{ t('stats.recordings_count', { count: row.sources.length }) }}</div>
              </div>
              <div class="track-stat">
                <div class="stat-primary unlabelled-metric">{{ stats.sortMode === 'listenTime' ? formatListenTime(row.ms) : t('stats.times', { count: row.plays }) }}</div>
                <div class="stat-secondary">{{ stats.sortMode === 'listenTime' ? t('stats.times', { count: row.plays }) : formatListenTime(row.ms) }}</div>
              </div>
            </div>
          </template>
        </template>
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

.mov-page-title { margin-right: auto; }

.unlabelled-toggle {
  width: 100%;
  border: none;
  border-top: 1px solid var(--mov-line, rgba(255, 255, 255, 0.08));
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  margin-top: 6px;
}

.unlabelled-chevron {
  font-size: 18px;
  color: var(--md-on-surface-variant);
}

.unlabelled-title,
.unlabelled-metric {
  color: var(--md-on-surface-variant);
}

.unlabelled-child {
  opacity: 0.85;
}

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
  padding: 3px;
  border-radius: var(--mov-radius-control);
  background: var(--md-surface-container);
  border: 1px solid var(--md-outline-variant);
}

.sort-chip {
  padding: 5px 12px;
  border-radius: 6px;
  font-size: var(--mov-sub-size);
  font-weight: 500;
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short), color var(--duration-short);
  &.active {
    background: var(--mov-tint);
    color: var(--mov-gold);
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
  padding: 7px 14px;
  border-radius: var(--mov-radius-control);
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
    background: var(--mov-tint);
    color: var(--mov-gold);
    border-color: color-mix(in srgb, var(--mov-gold) 40%, transparent);
  }
}

.summary-card {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  padding: 20px 12px;
  margin-bottom: 24px;
  border-radius: var(--mov-radius-card);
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
  font: 600 var(--mov-section-title-size)/1.25 var(--mov-serif);
  margin-bottom: 12px;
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
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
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
