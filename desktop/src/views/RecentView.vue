<script setup lang="ts">
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import MovSyncStatusPill from '@/components/mov/MovSyncStatusPill.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { ref, computed } from 'vue'
import { usePlayerStore, displayAlbum, type TrackInfo } from '@/stores/player'
import { useHistoryStore } from '@/stores/history'
import { useDownloadStore } from '@/stores/download'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { ClassicalLowPower } from '@/classical'
import { classicalRecentWorks, recentRecordingText } from '@/modules/classical/presentation'
import { resolveTrackSource } from '@/utils/trackSource'
import { useI18n } from 'vue-i18n'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import {
  extractTrackBvid,
  extractTrackCid,
  isSameTrackIdentity,
} from '@/modules/playback/biliParts'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import TrackSelectionToolbar from '@/components/TrackSelectionToolbar.vue'
import LocateTrackFab from '@/components/LocateTrackFab.vue'
import { useTrackSelection } from '@/composables/useTrackSelection'
import { useLocateCurrentTrack } from '@/composables/useLocateCurrentTrack'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const player = usePlayerStore()
const history = useHistoryStore()
const downloadStore = useDownloadStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)
const searchQuery = ref('')
const showClearConfirm = ref(false)
const showAddToPlaylist = ref(false)
const addToPlaylistTarget = ref<TrackInfo | null>(null)
const addToPlaylistTargets = ref<TrackInfo[]>([])

interface RecentDisplayEntry {
  key: string
  track: TrackInfo
  groupTracks: TrackInfo[]
  playedAt: number
  resumePositionMs: number
  title: string
  subtitle: string
}

// 对齐手机端 RecentScreen：古典模式下按稿件（BVID/AID）聚合去重，并展示规范化曲名与演出信息
const displayEntries = computed<RecentDisplayEntry[]>(() => {
  if (!ClassicalLowPower.enabled) {
    return history.entries.map(e => ({
      key: `${e.track.id}:${e.playedAt}`,
      track: e.track,
      groupTracks: [e.track],
      playedAt: e.playedAt,
      resumePositionMs: Math.max(0, Math.round(e.resumePositionMs ?? 0)),
      title: classical.displayTitleForTrack(e.track),
      subtitle: [e.track.artist, displayAlbum(e.track.album || '')].filter(Boolean).join(' · '),
    }))
  }
  const entryByTrack = new Map<TrackInfo, { playedAt: number; resumePositionMs: number }>()
  for (const e of history.entries) {
    entryByTrack.set(e.track, {
      playedAt: e.playedAt,
      resumePositionMs: Math.max(0, Math.round(e.resumePositionMs ?? 0)),
    })
  }
  const works = classicalRecentWorks(history.entries.map(e => e.track), null)
  return works.map(recording => {
    const display = classical.displayForTrack(recording.track)
    const text = recentRecordingText(recording, display, classical.language)
    const fallbackMeta = [recording.track.artist, displayAlbum(recording.track.album || '')]
      .filter(Boolean)
      .join(' · ')
    const meta = entryByTrack.get(recording.track)
    return {
      key: recording.key,
      track: recording.track,
      groupTracks: recording.groupTracks,
      playedAt: meta?.playedAt ?? 0,
      resumePositionMs: meta?.resumePositionMs ?? 0,
      title: text.title || recording.title,
      subtitle: text.subtitle || fallbackMeta,
    }
  })
})

const filteredEntries = computed(() => {
  const q = searchQuery.value.trim()
  if (!q) return displayEntries.value
  return displayEntries.value.filter(e =>
    classical.matchesQuery(q, e.track, [e.title, e.subtitle]),
  )
})

const allHistoryTracks = computed(() => history.entries.map(entry => entry.track))
const visibleHistoryTracks = computed(() => filteredEntries.value.map(entry => entry.track))
const {
  selectionMode,
  selectedItems: selectedTracks,
  visibleSelectedCount,
  allVisibleSelected,
  itemKey,
  isSelected,
  enterSelectionMode,
  leaveSelectionMode,
  toggleSelected,
  toggleSelectAllVisible,
  invertSelectionVisible,
} = useTrackSelection(allHistoryTracks, visibleHistoryTracks, { keepModeWhenEmpty: true })

// 定位到当前播放
const viewRef = ref<HTMLElement | null>(null)
const currentRowKey = computed(() => {
  const current = player.currentTrack
  if (!current) return null
  const hit = filteredEntries.value.find(entry => isSameTrackIdentity(current, entry.track))
  return hit ? itemKey(hit.track) : null
})
const { fabVisible: locateFabVisible, locate: locateCurrentTrack } = useLocateCurrentTrack({
  containerRef: viewRef,
  currentKey: currentRowKey,
  suppressed: selectionMode,
})

function formatRelativeTime(timestamp: number): string {
  const diff = Date.now() - timestamp
  const minutes = Math.floor(diff / 60000)
  if (minutes < 1) return t('recent.just_now')
  if (minutes < 60) return t('recent.minutes_ago', { count: minutes })
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return t('recent.hours_ago', { count: hours })
  const days = Math.floor(hours / 24)
  if (days < 7) return t('recent.days_ago', { count: days })
  return new Date(timestamp).toLocaleDateString()
}

function playAll() {
  const tracks = filteredEntries.value.map(e => e.track)
  if (tracks.length === 0) return
  player.playAll(tracks)
}

function shufflePlay() {
  const tracks = filteredEntries.value.map(e => e.track)
  if (tracks.length === 0) return
  player.shufflePlay(tracks)
}

function playRecentSingle(track: TrackInfo, parts?: TrackInfo[]) {
  if (parts) {
    player.playSearchResult(track)
    return
  }
  // 对齐手机端 Mov. RecentScreen：双击最近播放插播单曲，不覆盖当前队列
  if (ClassicalLowPower.enabled) {
    player.playPreservingQueue(track, undefined, true)
    return
  }
  const tracks = filteredEntries.value.map(e => e.track)
  player.playAll(tracks, track.id, undefined, extractTrackCid(track))
}

function playEntry(index: number) {
  const target = filteredEntries.value[index]?.track
  if (!target) return
  if (selectionMode.value) {
    toggleSelected(target)
    return
  }
  void recordingActions.value?.activate(target)
}

function clearHistory() {
  history.clear()
  leaveSelectionMode()
  showClearConfirm.value = false
}

function openEntryMenu(e: MouseEvent, entry: RecentDisplayEntry) {
  if (selectionMode.value) {
    recordingActions.value?.cancel()
    toggleSelected(entry.track)
    return
  }
  recordingActions.value?.openMenu(e, entry.track, {
    onSelect: () => enterSelectionMode(entry.track),
    onRemove: () => history.removeTracks(entry.groupTracks),
  })
}

function playSelected() {
  if (selectedTracks.value.length === 0) return
  player.playAll(selectedTracks.value)
  leaveSelectionMode()
}

function queueSelected() {
  player.addTracksToQueueEnd(selectedTracks.value)
  leaveSelectionMode()
}

function openBatchAddToPlaylist() {
  if (selectedTracks.value.length === 0) return
  const targets = [...selectedTracks.value]
  leaveSelectionMode()
  addToPlaylistTarget.value = null
  addToPlaylistTargets.value = targets
  showAddToPlaylist.value = true
}

function downloadSelected() {
  const targets = [...selectedTracks.value]
  leaveSelectionMode()
  downloadStore.downloadTracks(targets)
}
</script>

<template>
  <div ref="viewRef" class="detail-view music-page">
    <header class="mov-page-head">
      <h1 class="mov-page-title">{{ t('home.recent_play') }}</h1>
      <MovSyncStatusPill />
      <div class="header-search" v-if="history.entries.length > 0">
        <span class="material-symbols-rounded search-icon">search</span>
        <input v-model="searchQuery" :placeholder="t('player.search_tracks')" class="search-input" />
      </div>
    </header>

    <div v-if="history.entries.length === 0" class="state-center">
      <span class="material-symbols-rounded" style="font-size: 48px; opacity: 0.2">history</span>
      <p>{{ t('recent.no_history') }}</p>
    </div>

    <template v-else>
      <div v-if="!selectionMode" class="recent-actions">
        <button class="play-all-btn" @click="playAll">
          <span class="material-symbols-rounded filled">play_arrow</span>
          {{ t('player.play_all') }}
        </button>
        <button class="action-btn" @click="shufflePlay">
          <span class="material-symbols-rounded" aria-hidden="true">shuffle</span>
          {{ t('player.shuffle_play') }}
        </button>
        <button class="action-btn" :title="t('common.multi_select')" @click="recordingActions?.cancel(); enterSelectionMode()">
          <span class="material-symbols-rounded" aria-hidden="true">checklist</span>
          {{ t('common.multi_select') }}
        </button>
        <div style="flex:1" />
        <button class="action-btn danger" @click="showClearConfirm = true">
          <span class="material-symbols-rounded" aria-hidden="true">delete_sweep</span>
          {{ t('recent.clear_history') }}
        </button>
      </div>

      <TrackSelectionToolbar
        v-else show-labels
        :selected-count="selectedTracks.length"
        :visible-selected-count="visibleSelectedCount"
        :all-visible-selected="allVisibleSelected"
        @select-all="toggleSelectAllVisible"
        @invert-selection="invertSelectionVisible"
        @play="playSelected"
        @queue-next="player.addTracksToQueueNext(selectedTracks); leaveSelectionMode()"
        @queue="queueSelected"
        @playlist="openBatchAddToPlaylist"
        @download="downloadSelected"
        @exit="leaveSelectionMode"
      />
      <div class="track-list">
        <div
          v-for="(entry, index) in filteredEntries"
          :key="entry.key"
          class="track-item"
          :class="{ active: isSameTrackIdentity(player.currentTrack, entry.track), selected: selectionMode && isSelected(entry.track), 'selection-mode': selectionMode }"
          :data-track-key="itemKey(entry.track)"
          v-bind="trackRowBindings(() => playEntry(index), selectionMode)"
          @pointerdown.left="!selectionMode && recordingActions?.prepare(extractTrackCid(entry.track) ? null : extractTrackBvid(entry.track))"
          @contextmenu.prevent.stop="openEntryMenu($event, entry)"
        >
          <button v-if="selectionMode" class="track-select" @click.stop="toggleSelected(entry.track)">
            <span class="material-symbols-rounded filled">{{ isSelected(entry.track) ? 'check_circle' : 'radio_button_unchecked' }}</span>
          </button>
          <div class="track-cover">
            <BilibiliCoverImage v-if="entry.track.coverUrl" :src="entry.track.coverUrl" loading="lazy" />
            <span v-else class="material-symbols-rounded filled">music_note</span>
            <MovSourceMark :source="resolveTrackSource(entry.track)" badge />
          </div>
          <div class="track-info">
            <div class="track-title-row">
              <span class="track-title" :title="entry.track.title">{{ entry.title }}</span>
              <NeteaseVipBadge :track="entry.track" />
            </div>
            <div class="track-meta">
              {{ entry.subtitle }}
              <template v-if="entry.resumePositionMs >= 5000">{{ t('home.resume_at', { time: formatDuration(entry.resumePositionMs) }) }}</template>
            </div>
          </div>
          <div class="track-time-ago">{{ formatRelativeTime(entry.playedAt) }}</div>
          <div class="track-duration">{{ formatDuration(entry.track.durationMs) }}</div>
          <MovRowMenu v-if="!selectionMode" :busy="!!recordingActions?.pending && recordingActions.pending === extractTrackBvid(entry.track)"
            @open="openEntryMenu($event, entry)" />
        </div>
      </div>
    </template>

    <!-- 清空确认对话框 -->
    <Teleport to="body">
      <div v-if="showClearConfirm" class="dialog-overlay" @click="showClearConfirm = false">
        <div class="dialog-card" @click.stop>
          <h3>{{ t('recent.clear_history') }}</h3>
          <p>{{ t('recent.clear_confirm_msg') }}</p>
          <div class="dialog-actions">
            <button class="dialog-btn" @click="showClearConfirm = false">{{ t('common.cancel') }}</button>
            <button class="dialog-btn danger" @click="clearHistory">{{ t('recent.clear_confirm_btn') }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <LocateTrackFab
      :visible="locateFabVisible"
      :label="t('player.locate_current')"
      @click="locateCurrentTrack"
    />

    <MovRecordingActions ref="recordingActions" :play-single="playRecentSingle" />
    <AddToPlaylistDialog v-model:open="showAddToPlaylist" :track="addToPlaylistTarget" :tracks="addToPlaylistTargets" />
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/detail-view.scss' as *;

.header-search {
  flex: 1 1 200px;
  min-width: 0;
  margin-left: auto;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  height: 36px;

  &:focus-within { border-color: var(--mov-gold); }
  .search-icon, .search-input::placeholder { opacity: 1; }
  .search-input { min-width: 0; font: inherit; font-size: var(--mov-sub-size); }
}

.recent-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 16px;

  .play-all-btn {
    margin-top: 0;
    height: 40px;
  }
}

.action-btn {
  padding: 0 10px;
  gap: 6px;
  font-size: 13px;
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

.track-cover {
  position: relative;
}

.track-time-ago {
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  flex-shrink: 0;
  min-width: 60px;
  text-align: right;
}

.track-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  .track-title {
    min-width: 0;
  }
}

// 对话框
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
