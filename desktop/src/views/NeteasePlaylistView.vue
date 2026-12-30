<script setup lang="ts">
import { useTrackDownload } from '@/stores/trackDownload'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useDownloadStore } from '@/stores/download'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import { useDelayedFlag } from '@/composables/useDelayedFlag'
import { useI18n } from 'vue-i18n'
import { invoke } from '@tauri-apps/api/core'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import TrackSelectionToolbar from '@/components/TrackSelectionToolbar.vue'
import LocateTrackFab from '@/components/LocateTrackFab.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import { useTrackSelection } from '@/composables/useTrackSelection'
import { useLocateCurrentTrack } from '@/composables/useLocateCurrentTrack'
import {
  navigateToNeteaseArtist,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
  type NeteaseArtistRef,
} from '@/modules/netease/navigation'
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
import { parseNeteaseArtistRefs, parseNeteaseTracks } from '@/modules/netease/album'
import { resolveNeteaseCover } from '@/utils/neteaseCover'

const props = defineProps<{ isAlbum?: boolean }>()
const route = useRoute()
const router = useRouter()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const downloadStore = useDownloadStore()
const ws = useMovWorkspaceStore()
const toast = useToastStore()
const { t } = useI18n()

const isLoading = ref(true)
// 慢加载才显示 spinner，避免快速加载时一闪而过（UI-016）
const isLoadingSlow = useDelayedFlag(isLoading)
const error = ref<string | null>(null)
const playlistName = ref('')
const coverUrl = ref('')
const trackCount = ref(0)
const playCount = ref(0)
const description = ref('')
const creator = ref('')
const albumArtists = ref<NeteaseArtistRef[]>([])
const searchQuery = ref('')

const tracks = ref<TrackInfo[]>([])

interface NeteaseDetailCache {
  playlistName: string
  coverUrl: string
  trackCount: number
  playCount: number
  description: string
  creator: string
  albumArtists?: NeteaseArtistRef[]
  tracks: TrackInfo[]
}

function applyDetailCache(cache: NeteaseDetailCache) {
  playlistName.value = cache.playlistName
  coverUrl.value = cache.coverUrl
  trackCount.value = cache.trackCount
  playCount.value = cache.playCount
  description.value = cache.description
  creator.value = cache.creator
  albumArtists.value = Array.isArray(cache.albumArtists) ? cache.albumArtists : []
  tracks.value = cache.tracks
}

function saveDetailCache(cacheKey: string) {
  writePlaylistDetailCache<NeteaseDetailCache>(cacheKey, {
    playlistName: playlistName.value,
    coverUrl: coverUrl.value,
    trackCount: trackCount.value,
    playCount: playCount.value,
    description: description.value,
    creator: creator.value,
    albumArtists: albumArtists.value,
    tracks: tracks.value,
  })
}

function openAlbumCreator() {
  if (!props.isAlbum) return
  if (albumArtists.value.length === 1) {
    void navigateToNeteaseArtist(albumArtists.value[0], router, ws)
    return
  }
  if (albumArtists.value.length > 1) {
    ws.openNeteaseArtistPicker(albumArtists.value)
    return
  }
  if (tracks.value[0]) {
    void openNeteaseTrackArtist(tracks.value[0], router, ws, toast)
  }
}

const filteredTracks = computed(() => {
  if (!searchQuery.value) return tracks.value
  const q = searchQuery.value.toLowerCase()
  return tracks.value.filter(t =>
    t.title.toLowerCase().includes(q) || t.artist.toLowerCase().includes(q)
  )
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

// 总时长
const totalDuration = computed(() => {
  const totalMs = tracks.value.reduce((sum, t) => sum + (t.durationMs || 0), 0)
  return formatTotalDuration(totalMs)
})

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

function formatTotalDuration(ms: number): string {
  const totalMin = Math.floor(ms / 60000)
  if (totalMin >= 60) {
    const h = Math.floor(totalMin / 60)
    const m = totalMin % 60
    return `${h}${t('common.hour_short')} ${m}${t('common.minute_short')}`
  }
  return `${totalMin}${t('common.minute_short')}`
}

async function loadDetail() {
  const id = Number(route.params.id)
  if (!id) return

  const cacheKey = playlistDetailCacheKey(props.isAlbum ? 'netease-album' : 'netease-playlist', id)
  const cached = readPlaylistDetailCache<NeteaseDetailCache>(cacheKey)
  if (cached) {
    applyDetailCache(cached)
    isLoading.value = false
  } else {
    isLoading.value = true
  }
  error.value = null

  try {
    if (props.isAlbum) {
      const data = await invoke<any>('get_album_detail', { albumId: id })
      const album = data?.album || {}
      playlistName.value = album.name || ''
      const albumCover = resolveNeteaseCover(
        album.picUrl,
        album.blurPicUrl,
        album.picUrl_str,
        album.coverImgUrl,
        album.pic,
      )
      coverUrl.value = albumCover
      description.value = album.description || ''
      const parsedAlbumArtists = parseNeteaseArtistRefs(
        Array.isArray(album.artists) && album.artists.length > 0 ? album.artists : album.artist,
      )
      albumArtists.value = parsedAlbumArtists
      creator.value = parsedAlbumArtists.map(a => a.name).join(' / ') || album.artist?.name || ''

      tracks.value = parseNeteaseTracks(data, id)
      trackCount.value = tracks.value.length
    } else {
      const data = await invoke<any>('get_netease_playlist_detail', { playlistId: id })
      const pl = data?.playlist || {}
      playlistName.value = pl.name || ''
      coverUrl.value = resolveNeteaseCover(pl.coverImgUrl, pl.picUrl, pl.cover)
      trackCount.value = pl.trackCount || 0
      playCount.value = pl.playCount || 0
      description.value = pl.description || ''
      creator.value = pl.creator?.nickname || ''
      albumArtists.value = []

      tracks.value = parseNeteaseTracks(data)
    }
    saveDetailCache(cacheKey)
  } catch (e: any) {
    if (!cached) {
      error.value = e?.toString() || t('player.load_failed')
    }
  } finally {
    isLoading.value = false
  }
}

function playAll() {
  if (tracks.value.length === 0) return
  player.playSourceList(tracks.value, route.path)
}

function shufflePlay() {
  if (tracks.value.length === 0) return
  player.shufflePlay(tracks.value, route.path)
}

function playTrack(track: TrackInfo, index: number) {
  if (selectionMode.value) {
    toggleSelected(track.id)
    return
  }
  player.playListRow(tracks.value, track, route.path)
}

function playSelected() {
  if (selectedTracks.value.length === 0) return
  player.playAll(selectedTracks.value)
  leaveSelectionMode()
}

function queueTracks(items: TrackInfo[]) {
  const added = player.addTracksToQueueEnd(items)
  toast.show(added ? t('explore.added_tracks_count', { count: added }) : t('playlist.already_in_queue'))
}

function queueSelected() {
  queueTracks(selectedTracks.value)
  leaveSelectionMode()
}

function formatPlayCount(count: number): string {
  if (count >= 100000000) return (count / 100000000).toFixed(1) + t('common.hundred_million')
  if (count >= 10000) return (count / 10000).toFixed(1) + t('common.ten_thousand')
  return count.toString()
}

// 曲目右键菜单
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
  trackMenu.value = {
    show: true,
    x: e.clientX,
    y: e.clientY,
    track,
  }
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
  closeTrackMenu()
  addToPlaylistTarget.value = null
  addToPlaylistTargets.value = [...selectedTracks.value]
  leaveSelectionMode()
  showAddToPlaylist.value = true
}

function downloadSelected() {
  const targets = [...selectedTracks.value]
  leaveSelectionMode()
  downloadStore.downloadTracks(targets)
}

function addToQueueNext(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueNext(track)
}

function addToQueueEnd(track: TrackInfo) {
  closeTrackMenu()
  player.addToQueueEnd(track)
}

const trackMenuItems = computed<ContextMenuItem[]>(() => {
  const track = trackMenu.value.track
  return [
    createContextMenuItem(t('common.multi_select'), { id: 'select', icon: 'checklist' }),
    ...(!props.isAlbum
      ? [createContextMenuItem(t('source.viewAlbum'), { id: 'view-album', icon: 'album' })]
      : []),
    createContextMenuItem(t('source.viewArtist'), { id: 'view-artist', icon: 'person' }),
    createContextMenuItem(t('player.play_next'), { id: 'play-next', icon: 'queue_play_next' }),
    createContextMenuItem(t('player.add_to_queue'), { id: 'add-to-queue', icon: 'add_to_queue' }),
    createContextMenuItem(t('player.add_to_playlist'), { id: 'add-to-playlist', icon: 'playlist_add' }),
    ...trackDownload.menuItems(track),
  ]
})

function handleTrackMenuClick(item: ContextMenuActionItem) {
  const track = trackMenu.value.track
  if (!track) return

  switch (item.id) {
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
      closeTrackMenu()
      void trackDownload.activate(track)
      break
  }
}

watch(
  () => [route.params.id, props.isAlbum] as const,
  () => {
    void loadDetail()
  },
)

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
        <input
          v-model="searchQuery"
          :placeholder="t('player.search_tracks')"
          class="search-input"
        />
      </div>
    </header>

    <!-- 加载状态：仅慢加载显示 spinner，短加载留空白避免闪现（UI-016） -->
    <div v-if="isLoading" class="state-center">
      <template v-if="isLoadingSlow">
        <span class="material-symbols-rounded spinning">progress_activity</span>
        <p>{{ t('player.loading') }}</p>
      </template>
    </div>

    <!-- 错误状态 -->
    <div v-else-if="error" class="state-center">
      <span class="material-symbols-rounded" style="font-size: 48px; opacity: 0.3">error</span>
      <p>{{ error }}</p>
      <button class="retry-btn" @click="loadDetail">{{ t('player.retry') }}</button>
    </div>

    <template v-else>
      <!-- 歌单 / 专辑 信息头 -->
      <div class="detail-hero">
        <div class="hero-cover">
          <BilibiliCoverImage v-if="coverUrl" :src="coverUrl" />
          <span v-else class="material-symbols-rounded filled" style="font-size: 48px; opacity: 0.3">queue_music</span>
        </div>
        <div class="hero-info">
          <h1 class="hero-title">{{ playlistName }}</h1>
          <button
            v-if="creator && props.isAlbum"
            type="button"
            class="hero-creator hero-creator--clickable"
            :title="t('source.viewArtist')"
            @click="openAlbumCreator"
          >{{ creator }}</button>
          <p v-else-if="creator" class="hero-creator">{{ creator }}</p>
          <p class="hero-meta">
            {{ t('player.track_count', { count: trackCount }) }} · {{ totalDuration }}
            <span v-if="playCount"> · {{ formatPlayCount(playCount) }}</span>
          </p>
          <p v-if="description" class="hero-desc">{{ description }}</p>
          <div class="hero-actions">
            <button class="play-all-btn" @click="playAll">
              <span class="material-symbols-rounded filled">play_arrow</span>
              {{ t('player.play_all') }}
            </button>
            <button class="hero-icon-btn" :title="t('player.shuffle_play')" @click="shufflePlay">
              <span class="material-symbols-rounded">shuffle</span>
            </button>
            <button class="hero-icon-btn" :title="t('playlist.queue_all')" :disabled="!tracks.length" @click="queueTracks(tracks)">
              <span class="material-symbols-rounded">queue_music</span>
            </button>
            <button class="hero-icon-btn" :title="t('playlist.save_all_to_playlist')" :disabled="!tracks.length" @click="ws.openSaveDialog(tracks)">
              <span class="material-symbols-rounded">playlist_add</span>
            </button>
            <button class="hero-icon-btn" :title="t('common.multi_select')" @click="enterSelectionMode()">
              <span class="material-symbols-rounded">checklist</span>
            </button>
          </div>
        </div>
      </div>

      <!-- 歌曲列表 -->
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
          @queue-next="player.addTracksToQueueNext(selectedTracks); leaveSelectionMode()"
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
          v-bind="trackRowBindings(() => playTrack(track, index), selectionMode)"
          @contextmenu.prevent.stop="openTrackContextMenu($event, track)"
        >
          <button v-if="selectionMode" class="track-select" @click.stop="toggleSelected(track.id)">
            <span class="material-symbols-rounded filled">{{ selectedIds.has(track.id) ? 'check_circle' : 'radio_button_unchecked' }}</span>
          </button>
          <div class="track-cover">
            <BilibiliCoverImage
              v-if="track.coverUrl || (props.isAlbum && coverUrl)"
              :src="track.coverUrl || coverUrl"
              loading="lazy"
            />
            <span v-else class="material-symbols-rounded filled">music_note</span>
          </div>
          <div class="track-info">
            <div class="track-title-row">
              <span class="track-title">{{ track.title }}</span>
              <NeteaseVipBadge :track="track" />
            </div>
            <div class="track-meta">{{ track.artist }}<template v-if="track.album"> · {{ track.album }}</template></div>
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

.hero-creator--clickable {
  display: inline-block;
  align-self: flex-start;
  background: none;
  border: 0;
  padding: 0;
  font: inherit;
  text-align: left;
  cursor: pointer;

  &:hover {
    color: var(--mov-gold, var(--md-primary));
    text-decoration: underline;
  }
}

.hero-actions { flex-wrap: wrap; }

.track-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  .track-title {
    min-width: 0;
  }
}

.track-more {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  opacity: 0;
  transition: opacity var(--duration-short), background var(--duration-short);

  .track-item:hover & { opacity: 0.6; }
  &:hover { opacity: 1 !important; background: var(--md-surface-container-high); }
  .material-symbols-rounded { font-size: 18px; }
}
</style>
