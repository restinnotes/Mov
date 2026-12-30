<script setup lang="ts">
import { useTrackDownload } from '@/stores/trackDownload'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import MovSyncStatusPill from '@/components/mov/MovSyncStatusPill.vue'
import { useBiliPartsActivation } from '@/composables/useBiliPartsActivation'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { usePlayerStore, displayAlbum, type TrackInfo } from '@/stores/player'
import { useHistoryStore } from '@/stores/history'
import { useDownloadStore } from '@/stores/download'
import { useToastStore } from '@/stores/toast'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { ClassicalLowPower } from '@/classical'
import { classicalRecentWorks, recentRecordingText } from '@/modules/classical/presentation'
import {
  externalVideoLabel,
  hasExternalVideo,
  openExternalVideo,
} from '@/modules/sourceInspector/openOriginal'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import { resolveTrackSource } from '@/utils/trackSource'
import { useI18n } from 'vue-i18n'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import {
  extractTrackBvid,
  extractTrackCid,
  buildBiliPartTracks,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import TrackSelectionToolbar from '@/components/TrackSelectionToolbar.vue'
import LocateTrackFab from '@/components/LocateTrackFab.vue'
import { useTrackSelection } from '@/composables/useTrackSelection'
import { useLocateCurrentTrack } from '@/composables/useLocateCurrentTrack'
import {
  createContextMenuItem,
  type ContextMenuActionItem,
  type ContextMenuItem,
} from '@/utils/contextMenu'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const router = useRouter()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const history = useHistoryStore()
const downloadStore = useDownloadStore()
const ws = useMovWorkspaceStore()
const toast = useToastStore()
const { pending, prepare, resolve: resolveParts, cancel: cancelActivation } = useBiliPartsActivation()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const searchQuery = ref('')
const showClearConfirm = ref(false)
const trackMenu = ref<{ show: boolean; x: number; y: number; track: TrackInfo | null }>({
  show: false, x: 0, y: 0, track: null,
})
const showAddToPlaylist = ref(false)
const addToPlaylistTarget = ref<TrackInfo | null>(null)
const addToPlaylistTargets = ref<TrackInfo[]>([])

interface RecentDisplayEntry {
  key: string
  track: TrackInfo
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
      playedAt: e.playedAt,
      resumePositionMs: Math.max(0, Math.round(e.resumePositionMs ?? 0)),
      title: e.track.title,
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
  selectedIds,
  selectedItems: selectedTracks,
  visibleSelectedCount,
  allVisibleSelected,
  enterSelectionMode,
  leaveSelectionMode,
  toggleSelected,
  toggleSelectAllVisible,
  invertSelectionVisible,
} = useTrackSelection(allHistoryTracks, visibleHistoryTracks, { keepModeWhenEmpty: true })

// 定位到当前播放
const viewRef = ref<HTMLElement | null>(null)
const currentRowKey = computed(() => {
  const id = player.currentTrack?.id
  if (!id) return null
  return filteredEntries.value.some(entry => entry.track.id === id) ? id : null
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

const showBiliPartsDialog = ref(false)
const dialogVideo = ref<TrackInfo | null>(null)

async function playEntry(index: number) {
  const target = filteredEntries.value[index]?.track
  if (!target) return
  if (selectionMode.value) {
    toggleSelected(target.id)
    return
  }
  cancelActivation()
  const bvid = extractTrackBvid(target)
  const cid = extractTrackCid(target)
  if (bvid && !cid) {
    const intent = player.claimManualPlaybackIntent()
    const pages = await resolveParts(bvid)
    if (!pages || !player.isManualPlaybackIntentCurrent(intent)) return
    if (pages.length > 1) {
      dialogVideo.value = target
      showBiliPartsDialog.value = true
      return
    }
  }
  // 对齐手机端 Mov. RecentScreen：双击最近播放插播单曲，不覆盖当前队列
  if (ClassicalLowPower.enabled) {
    player.playPreservingQueue(target, undefined, true)
    return
  }
  const tracks = filteredEntries.value.map(e => e.track)
  player.playAll(tracks, target.id, undefined, cid)
}

function handleDialogPlayPart(page: BiliVideoPageItem) {
  if (!dialogVideo.value) return
  const track = dialogVideo.value
  const bvid = extractTrackBvid(track)
  if (!bvid) return
  player.playSearchResult({
    id: `bilibili:${bvid}`,
    title: page.part.trim() || track.title,
    artist: track.artist,
    album: `Bilibili|${page.cid}|${bvid}|${track.title}`,
    durationMs: (page.duration || 0) * 1000,
    coverUrl: track.coverUrl,
    audioUrl: '',
    source: 'bilibili',
    syncPayload: {
      bvid,
      subAudioId: String(page.cid),
    },
  })
}

function handleDialogPlayAll(allPages: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const track = dialogVideo.value
  const bvid = extractTrackBvid(track)
  if (!bvid) return
  const parts = buildBiliPartTracks(bvid, track, allPages)
  if (parts.length > 0) {
    player.playAll(parts, parts[0].id, undefined, allPages[0]?.cid ?? null)
  }
}

function handleDialogAddToPlaylist(chosenPages: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const track = dialogVideo.value
  const bvid = extractTrackBvid(track)
  if (!bvid) return
  const parts = buildBiliPartTracks(bvid, track, chosenPages)
  if (parts.length > 0) {
    addToPlaylistTarget.value = null
    addToPlaylistTargets.value = parts
    showAddToPlaylist.value = true
  }
}

function clearHistory() {
  history.clear()
  leaveSelectionMode()
  showClearConfirm.value = false
}

function openTrackMenu(e: MouseEvent, track: TrackInfo) {
  cancelActivation()
  if (selectionMode.value) {
    toggleSelected(track.id)
    return
  }
  const btn = e.currentTarget as HTMLElement
  const rect = btn.getBoundingClientRect()
  let x = rect.left - 204
  if (x < 8) x = rect.right + 4
  trackMenu.value = { show: true, x, y: rect.top, track }
}

function openTrackContextMenu(e: MouseEvent, track: TrackInfo) {
  cancelActivation()
  if (selectionMode.value) {
    toggleSelected(track.id)
    return
  }
  trackMenu.value = { show: true, x: e.clientX, y: e.clientY, track }
}

function closeTrackMenu() {
  trackMenu.value.show = false
}

function addToQueueNext(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueNext(track)
  toast.show(t('mov.toast_added_play_next'))
}

function addToQueueEnd(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueEnd(track)
  toast.show(t('recent.added_to_queue'))
}

function openAddToPlaylist(track: TrackInfo) {
  closeTrackMenu()
  addToPlaylistTarget.value = track
  addToPlaylistTargets.value = []
  showAddToPlaylist.value = true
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

const trackMenuItems = computed<ContextMenuItem[]>(() => {
  const track = trackMenu.value.track
  return [
    createContextMenuItem(t('common.multi_select'), { id: 'select', icon: 'checklist' }),
    ...(isNeteaseTrack(track)
      ? [
          createContextMenuItem(t('source.viewAlbum'), { id: 'view-album', icon: 'album' }),
          createContextMenuItem(t('source.viewArtist'), { id: 'view-artist', icon: 'person' }),
        ]
      : []),
    ...(hasExternalVideo(track) ? [createContextMenuItem(externalVideoLabel(track), { id: 'original', icon: 'open_in_new' })] : []),
    createContextMenuItem(t('player.play_next'), { id: 'play-next', icon: 'queue_play_next' }),
    createContextMenuItem(t('player.add_to_queue'), { id: 'add-to-queue', icon: 'add_to_queue' }),
    ...trackDownload.menuItems(track),
    createContextMenuItem(t('player.add_to_playlist'), { id: 'add-to-playlist', icon: 'playlist_add' }),
    createContextMenuItem(t('recent.remove_entry'), { id: 'remove', icon: 'delete', danger: true }),
  ]
})

function handleTrackMenuClick(item: ContextMenuActionItem) {
  const track = trackMenu.value.track
  if (!track) return

  switch (item.id) {
    case 'download':
      closeTrackMenu()
      void trackDownload.activate(track)
      break
    case 'remove':
      closeTrackMenu()
      history.remove(track.id)
      break
    case 'select':
      closeTrackMenu()
      enterSelectionMode(track)
      break
    case 'view-album':
      closeTrackMenu()
      void openNeteaseTrackAlbum(track, router, ws, toast)
      break
    case 'view-artist':
      closeTrackMenu()
      void openNeteaseTrackArtist(track, router, ws, toast)
      break
    case 'original':
      closeTrackMenu()
      void openExternalVideo(track)
      break
    case 'play-next':
      addToQueueNext(track)
      break
    case 'add-to-queue':
      addToQueueEnd(track)
      break
    case 'add-to-playlist':
      openAddToPlaylist(track)
      break
  }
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
        <button class="action-btn" :title="t('common.multi_select')" @click="cancelActivation(); enterSelectionMode()">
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
          :key="entry.track.id + entry.playedAt"
          class="track-item"
          :class="{ active: player.currentTrack?.id === entry.track.id, selected: selectionMode && selectedIds.has(entry.track.id), 'selection-mode': selectionMode }"
          :data-track-key="entry.track.id"
          v-bind="trackRowBindings(() => playEntry(index), selectionMode)"
          @pointerdown.left="!selectionMode && prepare(extractTrackCid(entry.track) ? null : extractTrackBvid(entry.track))"
          @contextmenu.prevent.stop="openTrackContextMenu($event, entry.track)"
        >
          <button v-if="selectionMode" class="track-select" @click.stop="toggleSelected(entry.track.id)">
            <span class="material-symbols-rounded filled">{{ selectedIds.has(entry.track.id) ? 'check_circle' : 'radio_button_unchecked' }}</span>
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
          <MovRowMenu v-if="!selectionMode" :busy="!!pending && pending === extractTrackBvid(entry.track)"
            @open="openTrackMenu($event, entry.track)" />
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

    <ContextMenu
      :open="trackMenu.show"
      :x="trackMenu.x"
      :y="trackMenu.y"
      :items="trackMenuItems"
      @update:open="trackMenu.show = $event"
      @click="handleTrackMenuClick"
    />

    <AddToPlaylistDialog v-model:open="showAddToPlaylist" :track="addToPlaylistTarget" :tracks="addToPlaylistTargets" />
    <BiliPartsDialog
      v-model:open="showBiliPartsDialog"
      :video="dialogVideo"
      @play-part="handleDialogPlayPart"
      @play-all="handleDialogPlayAll"
      @add-to-playlist="handleDialogAddToPlaylist"
    />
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
