<script setup lang="ts">
import { hasOriginal, openOriginal } from '@/modules/sourceInspector/openOriginal'
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useDownloadStore } from '@/stores/download'
import { useDelayedFlag } from '@/composables/useDelayedFlag'
import { useI18n } from 'vue-i18n'
import { invoke } from '@tauri-apps/api/core'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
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
import {
  playlistDetailCacheKey,
  readPlaylistDetailCache,
  writePlaylistDetailCache,
} from '@/modules/library/playlistDetailCache'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'
import { canonicalBilibiliBvid } from '@/modules/markers'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { biliNormalizedPlaylistRow } from '@/modules/classical/presentation'

const route = useRoute()
const router = useRouter()
const player = usePlayerStore()
const downloadStore = useDownloadStore()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const isLoading = ref(true)
// 慢加载才显示 spinner，避免快速加载时一闪而过（UI-016）
const isLoadingSlow = useDelayedFlag(isLoading)
const error = ref<string | null>(null)
const folderName = ref('')
const coverUrl = ref('')
const mediaCount = ref(0)
const searchQuery = ref('')

const tracks = ref<TrackInfo[]>([])

interface BiliDetailCache {
  folderName: string
  coverUrl: string
  mediaCount: number
  tracks: TrackInfo[]
}

function applyDetailCache(cache: BiliDetailCache) {
  folderName.value = cache.folderName
  coverUrl.value = cache.coverUrl
  mediaCount.value = cache.mediaCount
  tracks.value = cache.tracks
}

function saveDetailCache(cacheKey: string) {
  writePlaylistDetailCache<BiliDetailCache>(cacheKey, {
    folderName: folderName.value,
    coverUrl: coverUrl.value,
    mediaCount: mediaCount.value,
    tracks: tracks.value,
  })
}

function trackDisplay(track: TrackInfo) {
  const fields = classical.displayForTrack(track)
  const row = biliNormalizedPlaylistRow(fields, track.artist)
  const metaParts = [row.composer, row.performer, row.recordingInfo, row.uploader].filter(
    (s): s is string => Boolean(s),
  )
  return {
    title: row.title || track.title,
    meta: metaParts.join(' · ') || track.artist,
  }
}

const filteredTracks = computed(() => {
  const q = searchQuery.value.trim()
  if (!q) return tracks.value
  return tracks.value.filter(t => {
    const d = trackDisplay(t)
    return classical.matchesQuery(q, t, [d.title, d.meta])
  })
})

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
} = useTrackSelection(tracks, filteredTracks)

// 定位到当前播放
const viewRef = ref<HTMLElement | null>(null)
const currentRowKey = computed(() => {
  const id = player.currentTrack?.id
  if (!id) return null
  return filteredTracks.value.some(item => item.id === id) ? id : null
})
const { fabVisible: locateFabVisible, locate: locateCurrentTrack } = useLocateCurrentTrack({
  containerRef: viewRef,
  currentKey: currentRowKey,
  suppressed: selectionMode,
})

function toBiliThumbUrl(url?: string | null, suffix = '@200w_125h_1c.webp'): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}${suffix}`
}

function mapBiliFavItems(items: any[]): TrackInfo[] {
  return items
    .filter((item: any) => item.type === 2) // 仅视频
    .map((item: any) => {
      const bvid = canonicalBilibiliBvid(String(item.bvid || item.bv_id || ''))
      const cid = Number(item.cid ?? item.first_cid)
      const hasCid = Number.isSafeInteger(cid) && cid > 0
      const rawDuration = Number(item.duration || 0)
      const durationMs = rawDuration > 100_000 ? rawDuration : rawDuration * 1000
      return {
        id: `bilibili:${bvid || item.bvid || item.bv_id || item.id || item.aid || ''}`,
        title: item.title || '',
        artist: item.upper?.name || '',
        // Keep CID and BVID with the materialized track so marker identity is
        // isolated per Bilibili page rather than per video only.
        album: hasCid ? `Bilibili|${String(cid)}${bvid ? `|${bvid}` : ''}` : 'Bilibili',
        durationMs,
        coverUrl: item.cover || '',
        audioUrl: '',
        source: 'bilibili',
        syncPayload: {
          ...(bvid ? { bvid } : {}),
          avid: item.id || item.aid || 0,
          ...(hasCid ? { subAudioId: String(cid) } : {}),
        },
      }
    })
}

async function loadDetail() {
  const mediaId = Number(route.params.mediaId)
  if (!mediaId) return

  const cacheKey = playlistDetailCacheKey('bilibili-favorite', mediaId)
  const cached = readPlaylistDetailCache<BiliDetailCache>(cacheKey)
  if (cached) {
    applyDetailCache(cached)
    isLoading.value = false
  } else {
    isLoading.value = true
  }
  error.value = null

  try {
    // 第 1 页直接带回 data.info（收藏夹标题/封面/总数），省去一次多余的 folder/info 请求并立刻首屏渲染
    const firstPage = await invoke<any>('get_bili_favorite_items', { mediaId, page: 1 })
    const info = firstPage?.data?.info || {}
    if (info.title) folderName.value = info.title
    if (info.cover) coverUrl.value = info.cover
    if (typeof info.media_count === 'number') mediaCount.value = info.media_count

    const allItems: any[] = [...(firstPage?.data?.medias || [])]
    tracks.value = mapBiliFavItems(allItems)
    isLoading.value = false

    const hasMore = Boolean(firstPage?.data?.has_more)
    const totalCount = Number(info.media_count || allItems.length)
    const totalPages = Math.min(50, Math.max(1, Math.ceil(totalCount / 20)))

    if (hasMore && totalPages > 1) {
      // 对齐 Android 分批受限并发（每批 3 页，防 403/412 风控），且每批完成立即渐进渲染
      const BATCH_SIZE = 3
      for (let start = 2; start <= totalPages; start += BATCH_SIZE) {
        const batchPages: number[] = []
        for (let p = start; p < start + BATCH_SIZE && p <= totalPages; p++) {
          batchPages.push(p)
        }
        const batchResults = await Promise.allSettled(
          batchPages.map(page => invoke<any>('get_bili_favorite_items', { mediaId, page })),
        )
        let batchHasMore = true
        for (const res of batchResults) {
          if (res.status !== 'fulfilled') continue
          const medias = res.value?.data?.medias || []
          if (medias.length > 0) allItems.push(...medias)
          if (!res.value?.data?.has_more) batchHasMore = false
        }
        tracks.value = mapBiliFavItems(allItems)
        if (!batchHasMore) break
      }
    }

    if (!folderName.value) {
      try {
        const infoData = await invoke<any>('get_bili_fav_folder_info', { mediaId })
        const fallbackInfo = infoData?.data || {}
        folderName.value = fallbackInfo.title || ''
        coverUrl.value = fallbackInfo.cover || coverUrl.value
        mediaCount.value = fallbackInfo.media_count || tracks.value.length
      } catch { /* non-fatal */ }
    }

    saveDetailCache(cacheKey)
    if (folderName.value) {
      ws.recordBrowsed({
        key: `bili:${mediaId}`,
        title: folderName.value,
        coverUrl: coverUrl.value || tracks.value[0]?.coverUrl || '',
        subtitle: `B 站收藏 · ${mediaCount.value || tracks.value.length} 项`,
        route: { name: 'bili-playlist', params: { mediaId } },
      })
    }
  } catch (e: any) {
    if (!cached && tracks.value.length === 0) {
      error.value = e?.toString() || t('player.load_failed')
    }
  } finally {
    isLoading.value = false
  }
}

function playAll() {
  if (tracks.value.length === 0) return
  player.playAll(tracks.value)
}

function shufflePlay() {
  if (tracks.value.length === 0) return
  player.shufflePlay(tracks.value)
}

function playTrack(track: TrackInfo) {
  if (selectionMode.value) {
    toggleSelected(track.id)
    return
  }
  player.playAll(filteredTracks.value, track.id)
}

function playSelected() {
  if (selectedTracks.value.length === 0) return
  player.playAll(selectedTracks.value)
  leaveSelectionMode()
}

function queueSelected() {
  for (const track of selectedTracks.value) player.addToQueueEnd(track)
  leaveSelectionMode()
}

const trackMenu = ref<{ show: boolean; x: number; y: number; track: TrackInfo | null }>({
  show: false, x: 0, y: 0, track: null,
})
const showAddToPlaylist = ref(false)
const addToPlaylistTarget = ref<TrackInfo | null>(null)
const addToPlaylistTargets = ref<TrackInfo[]>([])

function openTrackMenu(e: MouseEvent, track: TrackInfo) {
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
  if (selectionMode.value) {
    toggleSelected(track.id)
    return
  }
  trackMenu.value = { show: true, x: e.clientX, y: e.clientY, track }
}

function closeTrackMenu() {
  trackMenu.value.show = false
}

function openAddToPlaylist(track: TrackInfo) {
  closeTrackMenu()
  addToPlaylistTarget.value = track
  addToPlaylistTargets.value = []
  showAddToPlaylist.value = true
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
  for (const track of targets) void downloadStore.downloadTrack(track)
}

function addToQueueNext(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueNext(track)
}

function addToQueueEnd(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueEnd(track)
}

function downloadTaskStatusText(status?: string) {
  switch (status) {
    case 'resolving': return t('download.resolving')
    case 'downloading': return t('download.downloading')
    case 'cancelling': return t('download.cancelling')
    case 'cancelled': return t('download.cancelled')
    case 'error': return t('download.download_failed')
    case 'already_exists': return t('download.already_exists')
    default: return t('download.downloading')
  }
}

function trackDownloadLabel(track: TrackInfo) {
  const task = downloadStore.downloading.get(track.id)
  if (task) return downloadTaskStatusText(task.status)
  if (downloadStore.isDownloaded(track.id)) return t('download.redownload')
  return t('download.download')
}

function isTrackDownloadDisabled(track: TrackInfo) {
  if (downloadStore.isDownloading(track.id)) return true
  return downloadStore.isDownloaded(track.id)
    && player.currentTrack?.id === track.id
    && player.isPlayingFromDownload
}

async function handleTrackDownload(track: TrackInfo) {
  closeTrackMenu()
  if (isTrackDownloadDisabled(track)) return
  if (downloadStore.isDownloaded(track.id)) {
    await downloadStore.redownloadTrack(track)
  } else {
    await downloadStore.downloadTrack(track)
  }
}

const trackMenuItems = computed<ContextMenuItem[]>(() => {
  const track = trackMenu.value.track
  return [
    createContextMenuItem(t('common.multi_select'), { id: 'select', icon: 'checklist' }),
    createContextMenuItem('查看原标题', { id: 'original-title', icon: 'info' }),
    ...(hasOriginal(trackMenu.value.track) ? [createContextMenuItem('打开 B 站原视频', {id:'original',icon:'open_in_new'})] : []),
    createContextMenuItem(t('player.play_next'), { id: 'play-next', icon: 'queue_play_next' }),
    createContextMenuItem(t('player.add_to_queue'), { id: 'add-to-queue', icon: 'add_to_queue' }),
    createContextMenuItem(t('player.add_to_playlist'), { id: 'add-to-playlist', icon: 'playlist_add' }),
    createContextMenuItem(
      track ? trackDownloadLabel(track) : t('download.download'),
      {
        id: 'download',
        icon: 'download',
        disabled: !track || isTrackDownloadDisabled(track),
      },
    ),
  ]
})

function handleTrackMenuClick(item: ContextMenuActionItem) {
  const track = trackMenu.value.track
  if (!track) return
  if (item.id === 'original-title') { closeTrackMenu(); ws.openOriginalTitleDialog(track); return }
  if (item.id === 'original') { closeTrackMenu(); void openOriginal(track); return }

  switch (item.id) {
    case 'select':
      closeTrackMenu()
      enterSelectionMode(track)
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
    case 'download':
      void handleTrackDownload(track)
      break
  }
}

onMounted(() => {
  downloadStore.initEvents()
  void downloadStore.loadDownloads()
  void loadDetail()
})
</script>

<template>
  <div ref="viewRef" class="detail-view">
    <header class="detail-header">
      <button class="back-btn" @click="router.back()">
        <span class="material-symbols-rounded">arrow_back</span>
      </button>
      <div class="header-search" v-if="!isLoading && tracks.length > 0">
        <span class="material-symbols-rounded search-icon">search</span>
        <input v-model="searchQuery" :placeholder="t('player.search_tracks')" class="search-input" />
      </div>
    </header>

    <div v-if="isLoading" class="state-center">
      <template v-if="isLoadingSlow">
        <span class="material-symbols-rounded spinning">progress_activity</span>
        <p>{{ t('player.loading') }}</p>
      </template>
    </div>

    <div v-else-if="error" class="state-center">
      <span class="material-symbols-rounded" style="font-size: 48px; opacity: 0.3">error</span>
      <p>{{ error }}</p>
      <button class="retry-btn" @click="loadDetail">{{ t('player.retry') }}</button>
    </div>

    <template v-else>
      <div class="detail-hero">
        <div class="hero-cover">
          <BilibiliCoverImage v-if="coverUrl" :src="coverUrl">
            <MovSourceMark source="bilibili" :size="48" colored />
          </BilibiliCoverImage>
          <MovSourceMark v-else source="bilibili" :size="48" colored />
        </div>
        <div class="hero-info">
          <h1 class="hero-title">{{ folderName }}</h1>
          <p class="hero-meta">{{ t('player.video_count', { count: mediaCount }) }}</p>
          <div class="hero-actions">
            <button class="play-all-btn" @click="playAll">
              <span class="material-symbols-rounded filled">play_arrow</span>
              {{ t('player.play_all') }}
            </button>
            <button class="hero-icon-btn" :title="t('player.shuffle_play')" @click="shufflePlay">
              <span class="material-symbols-rounded">shuffle</span>
            </button>
            <button class="hero-icon-btn" :title="t('common.multi_select')" @click="enterSelectionMode()">
              <span class="material-symbols-rounded">checklist</span>
            </button>
          </div>
        </div>
      </div>

      <div v-if="filteredTracks.length === 0" class="state-center">
        <p>{{ t('player.empty_playlist') }}</p>
      </div>
      <div v-else>
        <TrackSelectionToolbar
          v-if="selectionMode"
          :selected-count="selectedTracks.length"
          :visible-selected-count="visibleSelectedCount"
          :all-visible-selected="allVisibleSelected"
          @select-all="toggleSelectAllVisible"
          @invert-selection="invertSelectionVisible"
          @play="playSelected"
          @queue="queueSelected"
          @playlist="openBatchAddToPlaylist"
          @download="downloadSelected"
          @exit="leaveSelectionMode"
        />
        <div class="track-list">
          <div
            v-for="(track, index) in filteredTracks"
            :key="track.id"
            class="track-item"
            :class="{ active: player.currentTrack?.id === track.id, selected: selectionMode && selectedIds.has(track.id), 'selection-mode': selectionMode }"
            :data-track-key="track.id"
            @click="playTrack(track)"
            @contextmenu.prevent.stop="openTrackContextMenu($event, track)"
          >
            <button v-if="selectionMode" class="track-select" @click.stop="toggleSelected(track.id)">
              <span class="material-symbols-rounded filled">{{ selectedIds.has(track.id) ? 'check_circle' : 'radio_button_unchecked' }}</span>
            </button>
            <div v-else class="track-index">
              <div v-if="player.currentTrack?.id === track.id && player.isPlaying" class="equalizer-bars"><span class="bar"/><span class="bar"/><span class="bar"/></div>
              <span v-else class="index-num">{{ index + 1 }}</span>
            </div>
            <div class="track-cover-wide">
              <BilibiliCoverImage v-if="track.coverUrl" :src="toBiliThumbUrl(track.coverUrl)" loading="lazy">
                <span class="material-symbols-rounded filled">movie</span>
              </BilibiliCoverImage>
              <span v-else class="material-symbols-rounded filled">movie</span>
            </div>
            <div class="track-info">
              <div class="track-title" :title="track.title">{{ trackDisplay(track).title }}</div>
              <div class="track-meta">{{ trackDisplay(track).meta }}</div>
            </div>
            <div class="track-duration">{{ formatDuration(track.durationMs) }}</div>
            <button v-if="!selectionMode" class="track-more" @click.stop="openTrackMenu($event, track)">
              <span class="material-symbols-rounded">more_vert</span>
            </button>
          </div>
        </div>
      </div>
    </template>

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
  </div>
</template>

<style scoped lang="scss">
@use '@/styles/detail-view.scss' as *;

.track-item {
  content-visibility: auto;
  contain-intrinsic-size: auto 60px;
}
</style>
