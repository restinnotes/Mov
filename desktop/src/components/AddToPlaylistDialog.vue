<script setup lang="ts">
import { computed, ref, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { useI18n } from 'vue-i18n'
import type { TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import M3Input from '@/components/ui/M3Input.vue'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import { toBackendTrack } from '@/modules/lyrics/syncTrackPayload'
import { LOCAL_NAMES, displayPlaylistName } from '@/modules/library/shelves'
import { isNeteaseTrack, loadNeteaseTrackAlbum } from '@/modules/netease/navigation'
import {
  buildBiliPartTracks,
  extractTrackBvid,
  extractTrackCid,
  fetchBiliVideoPagesDetailed,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import { createLogger } from '@/utils/logger'

const log = createLogger('add-to-playlist')

const props = defineProps<{
  open: boolean
  track?: TrackInfo | null
  tracks?: TrackInfo[]
  defaultBiliScope?: 'whole' | 'part'
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
}>()

const { t } = useI18n()
const toast = useToastStore()
const ws = useMovWorkspaceStore()

interface PlaylistInfo {
  id: number
  name: string
  track_count: number
  modified_at: number
  cover_url: string | null
}

/// B 站图床带防盗链，必须走后端代理组件；其余来源直接 img
function isBilibiliCover(url: string | null): boolean {
  return !!url && /hdslb\.com/.test(url)
}

/// 加载失败的封面回退到图标，避免破图占位
const failedCovers = ref(new Set<number>())
function markCoverFailed(id: number) {
  failedCovers.value.add(id)
  failedCovers.value = new Set(failedCovers.value)
}
function coverFor(pl: PlaylistInfo): string | null {
  if (!pl.cover_url || failedCovers.value.has(pl.id)) return null
  return pl.cover_url
}

const playlists = ref<PlaylistInfo[]>([])
const isLoading = ref(false)
const isSubmitting = ref(false)
const showCreateInput = ref(false)
const newName = ref('')
const createInputRef = ref<InstanceType<typeof M3Input>>()
let loadRequest: Promise<void> | null = null

// 打开时加载歌单列表
watch(() => props.open, async (isOpen) => {
  if (isOpen) {
    showCreateInput.value = false
    newName.value = ''
    void loadPlaylists()
  }
}, { immediate: true })

async function loadPlaylists() {
  if (loadRequest) return loadRequest
  isLoading.value = playlists.value.length === 0
  loadRequest = invoke<PlaylistInfo[]>('list_playlists')
    .then(result => {
      playlists.value = result.filter(pl => !LOCAL_NAMES.includes(pl.name))
    })
    .catch(e => {
      log.error('Load local playlists failed:', e)
    })
    .finally(() => {
      isLoading.value = false
      loadRequest = null
    })
  try {
    await loadRequest
  } catch { /* 错误已记录 */ }
}

const originalTracks = computed(() => props.tracks?.length ? props.tracks : props.track ? [props.track] : [])
const singleNetease = computed(() => originalTracks.value.length === 1 && isNeteaseTrack(originalTracks.value[0]))
const singleBiliTrack = computed(() => {
  if (originalTracks.value.length !== 1) return null
  const track = originalTracks.value[0]
  return extractTrackBvid(track) ? track : null
})
const singleBiliBvid = computed(() => (singleBiliTrack.value ? extractTrackBvid(singleBiliTrack.value) : null) || '')
const singleBiliHasCid = computed(() => !!singleBiliTrack.value && !!extractTrackCid(singleBiliTrack.value))

const biliPages = ref<BiliVideoPageItem[]>([])
const biliLoadingPages = ref(false)
const biliError = ref('')
const biliScope = ref<'part' | 'whole' | 'picked'>('whole')
const biliPickedParts = ref<TrackInfo[]>([])
const showPartsPicker = ref(false)
let biliRequest = 0
let biliPagesPromise: Promise<void> | null = null

const albumTracks = ref<TrackInfo[]>([])
const selectedIds = ref(new Set<string>())
const loadingAlbum = ref(false)
const albumMode = ref(false)

const targets = computed(() => {
  if (albumMode.value) {
    return albumTracks.value.filter(track => selectedIds.value.has(track.id))
  }
  if (singleBiliTrack.value && biliPages.value.length > 1) {
    if (biliScope.value === 'picked') return biliPickedParts.value
    if (biliScope.value === 'whole') return buildBiliPartTracks(singleBiliBvid.value, singleBiliTrack.value, biliPages.value)
  }
  return originalTracks.value
})
const disabled = computed(() => {
  if (isSubmitting.value || loadingAlbum.value) return true
  if (singleBiliTrack.value && biliScope.value === 'whole' && biliLoadingPages.value) return false
  return !targets.value.length
})
let albumRequest = 0

function loadBiliPages() {
  const bvid = singleBiliBvid.value
  if (!bvid) return
  const request = ++biliRequest
  biliLoadingPages.value = true
  biliError.value = ''
  biliPagesPromise = fetchBiliVideoPagesDetailed(bvid)
    .then(result => {
      if (request !== biliRequest) return
      if (result.status === 'error') {
        biliPages.value = []
        biliError.value = result.error || t('atp.bili_parts_load_failed')
        return
      }
      biliPages.value = result.pages
    })
    .finally(() => {
      if (request === biliRequest) {
        biliLoadingPages.value = false
        biliPagesPromise = null
      }
    })
}

watch([() => props.open, originalTracks], ([isOpen]) => {
  albumRequest++
  albumMode.value = false
  loadingAlbum.value = false
  albumTracks.value = []
  selectedIds.value.clear()

  biliRequest++
  biliPages.value = []
  biliLoadingPages.value = false
  biliError.value = ''
  biliPickedParts.value = []
  biliPagesPromise = null
  showPartsPicker.value = false
  biliScope.value = props.defaultBiliScope ?? (singleBiliHasCid.value ? 'part' : 'whole')
  if (isOpen && singleBiliTrack.value) {
    loadBiliPages()
  }
}, { immediate: true })

function openPartsPicker() {
  if (isSubmitting.value || !singleBiliTrack.value || biliPages.value.length <= 1) return
  showPartsPicker.value = true
}

function handlePartsPicked(pages: BiliVideoPageItem[]) {
  if (!singleBiliTrack.value || !pages.length) return
  biliPickedParts.value = buildBiliPartTracks(singleBiliBvid.value, singleBiliTrack.value, pages)
  biliScope.value = 'picked'
  showPartsPicker.value = false
}

function handlePartsPickerOpenChange(open: boolean) {
  if (!open) showPartsPicker.value = false
}

async function selectAlbum() {
  if (isSubmitting.value || loadingAlbum.value) return
  const request = ++albumRequest
  loadingAlbum.value = true
  try {
    const songs = albumTracks.value.length ? albumTracks.value : await loadNeteaseTrackAlbum(originalTracks.value[0])
    if (request !== albumRequest) return
    if (!songs.length) {
      toast.error(t('atp.album_not_found_single'))
      return
    }
    albumTracks.value = songs
    selectedIds.value = new Set(songs.map(track => track.id))
    albumMode.value = true
  } catch {
    if (request === albumRequest) toast.error(t('atp.album_failed_single'))
  } finally {
    if (request === albumRequest) loadingAlbum.value = false
  }
}

function selectSingle() {
  albumRequest++
  loadingAlbum.value = false
  albumMode.value = false
}

async function addToPlaylist(playlistId?: number) {
  if (disabled.value || (playlistId === undefined && !newName.value.trim())) return
  isSubmitting.value = true
  try {
    if (singleBiliTrack.value && biliLoadingPages.value && biliPagesPromise) {
      await biliPagesPromise
    }
    if (singleBiliTrack.value && biliScope.value === 'whole' && biliPages.value.length === 0 && biliError.value) {
      toast.error(t('atp.bili_parts_retry'))
      return
    }
    let tracks = targets.value
    if (singleBiliTrack.value && biliPages.value.length === 1) {
      const part = buildBiliPartTracks(singleBiliBvid.value, singleBiliTrack.value, biliPages.value)[0]
      tracks = [{
        ...singleBiliTrack.value,
        album: part.album,
        durationMs: singleBiliTrack.value.durationMs || part.durationMs,
        syncPayload: { ...singleBiliTrack.value.syncPayload, ...part.syncPayload },
      }]
    }
    if (!tracks.length) return
    if (playlistId === undefined) {
      if (LOCAL_NAMES.includes(newName.value.trim())) {
        toast.error(t('library.reserved_offline_name'))
        return
      }
      const pl = await invoke<PlaylistInfo>('create_playlist', { name: newName.value.trim() })
      playlistId = pl.id
    }
    const added = await invoke<number>('add_tracks_to_playlist', {
      playlistId,
      tracks: tracks.map(toBackendTrack),
    })
    const skipped = tracks.length - added
    if (added === 0) {
      toast.show(tracks.length === 1 ? t('atp.already_single') : t('atp.already_multi', { count: tracks.length }))
    } else if (skipped > 0) {
      toast.success(t('atp.added_with_skipped', { added, skipped }))
    } else if (tracks.length > 1) {
      toast.success(t('atp.added_to_playlist', { added }))
    } else {
      toast.success(t('library.added_to_playlist'))
    }
    ws.refreshAfterWrite()
    emit('update:open', false)
  } catch (e) {
    log.error('Add to playlist failed:', e)
    toast.error(t('atp.save_failed_retry'))
    void loadPlaylists()
  } finally {
    isSubmitting.value = false
  }
}

function toggleCreateInput() {
  showCreateInput.value = !showCreateInput.value
  if (showCreateInput.value) {
    nextTick(() => createInputRef.value?.focus())
  }
}

function close() {
  emit('update:open', false)
}

function handleKeydown(event: KeyboardEvent) {
  if (!props.open || event.key !== 'Escape' || event.defaultPrevented) return
  if (showPartsPicker.value) {
    event.preventDefault()
    showPartsPicker.value = false
    return
  }
  // 消费掉 ESC, 阻止全局快捷键继续关闭下层 (对齐 Android 返回语义)
  event.preventDefault()
  close()
}

onMounted(() => {
  document.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', handleKeydown)
})

</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="open && !showPartsPicker" class="atp-overlay" @click="close">
        <div
          class="atp-dialog"
          role="dialog"
          aria-modal="true"
          :aria-label="t('player.add_to_local_playlist')"
          @click.stop
        >
          <div class="atp-header">
            <span class="material-symbols-rounded" style="font-size: 24px; color: var(--md-primary)">playlist_add</span>
            <h3 class="atp-title">{{ t('player.add_to_local_playlist') }}</h3>
            <button class="atp-close-btn" :title="t('common.close')" @click="close">
              <span class="material-symbols-rounded">close</span>
            </button>
          </div>

          <div v-if="singleNetease" class="atp-scope">
            <button :aria-pressed="!albumMode && !loadingAlbum" :disabled="isSubmitting" @click="selectSingle">{{ t('atp.only_this_track') }}</button>
            <button :aria-pressed="albumMode" :disabled="loadingAlbum || isSubmitting" @click="selectAlbum">
              {{ loadingAlbum ? t('atp.loading_album') : t('atp.whole_album') }}
            </button>
            <button v-if="albumMode" :disabled="isSubmitting" @click="selectedIds.clear()">{{ t('atp.clear_selection') }}</button>
            <span v-if="albumMode">{{ t('atp.selected_of_total', { selected: targets.length, total: albumTracks.length }) }}</span>
          </div>
          <div v-else-if="singleBiliTrack && (biliLoadingPages || biliError || biliPages.length > 1)" class="atp-scope atp-scope--bili">
            <template v-if="biliLoadingPages">
              <span>{{ t('atp.reading_parts') }}</span>
            </template>
            <template v-else-if="biliError">
              <span class="atp-scope-error">{{ t('atp.parts_failed') }}</span>
              <button :disabled="isSubmitting" @click="loadBiliPages">{{ t('settings.retry') }}</button>
            </template>
            <template v-else-if="biliScope === 'picked'">
              <span class="atp-scope-summary">{{ t('atp.picked_parts_summary', { selected: biliPickedParts.length, total: biliPages.length }) }}</span>
              <button :disabled="isSubmitting" @click="biliScope = 'whole'">{{ t('home.view_all') }}</button>
              <button :disabled="isSubmitting" @click="openPartsPicker">{{ t('atp.repick_parts') }}</button>
            </template>
            <template v-else-if="singleBiliHasCid">
              <button :aria-pressed="biliScope === 'part'" :disabled="isSubmitting" @click="biliScope = 'part'">{{ t('atp.current_part') }}</button>
              <button :aria-pressed="biliScope === 'whole'" :disabled="isSubmitting" @click="biliScope = 'whole'">{{ t('atp.whole_video_parts', { count: biliPages.length }) }}</button>
              <button class="atp-scope-link" :disabled="isSubmitting" @click="openPartsPicker">{{ t('atp.choose_parts_chevron') }}</button>
            </template>
            <template v-else>
              <span class="atp-scope-summary">{{ t('atp.all_parts_summary', { count: biliPages.length }) }}</span>
              <button class="atp-scope-link" :disabled="isSubmitting" @click="openPartsPicker">{{ t('atp.choose_parts_chevron') }}</button>
            </template>
          </div>
          <div v-if="albumMode" class="atp-album">
            <label v-for="(song, index) in albumTracks" :key="song.id" :title="song.title">
              <input v-model="selectedIds" type="checkbox" :value="song.id" :disabled="isSubmitting" />
              <span>{{ index + 1 }}. {{ song.title }}</span>
            </label>
          </div>
          <p v-else-if="!singleBiliTrack && targets.length > 1" class="atp-scope">{{ t('atp.selected_tracks_count', { count: targets.length }) }}</p>

          <!-- 快速新建 -->
          <div class="atp-create" @click="toggleCreateInput">
            <div class="atp-create-icon">
              <span class="material-symbols-rounded">add</span>
            </div>
            <span class="atp-create-label">{{ t('library.create_playlist') }}</span>
          </div>

          <div v-if="showCreateInput" class="atp-create-input">
            <M3Input
              ref="createInputRef"
              v-model="newName"
              :placeholder="t('library.playlist_name_placeholder')"
              :maxlength="50"
              @enter="addToPlaylist()"
            />
            <button
              class="atp-create-btn"
              :title="t('common.confirm')"
              :disabled="!newName.trim() || disabled"
              @click="addToPlaylist()"
            >
              <span class="material-symbols-rounded">check</span>
            </button>
          </div>

          <!-- 歌单列表 -->
          <TransitionGroup v-if="playlists.length > 0" tag="div" name="atp-list" class="atp-list" appear>
            <div
              v-for="(pl, index) in playlists"
              :key="pl.id"
              class="atp-item"
              :style="{ '--atp-index': Math.min(index, 12) }"
              :class="{ disabled }"
              @click="addToPlaylist(pl.id)"
            >
              <div class="atp-item-icon" :class="{ 'has-cover': coverFor(pl) }">
                <BilibiliCoverImage
                  v-if="coverFor(pl) && isBilibiliCover(pl.cover_url)"
                  :src="pl.cover_url!"
                  class="atp-item-cover"
                >
                  <span class="material-symbols-rounded filled" style="font-size: 20px">queue_music</span>
                </BilibiliCoverImage>
                <img
                  v-else-if="coverFor(pl)"
                  :src="pl.cover_url!"
                  referrerpolicy="no-referrer"
                  loading="lazy"
                  class="atp-item-cover"
                  alt=""
                  @error="markCoverFailed(pl.id)"
                />
                <span v-else class="material-symbols-rounded filled" style="font-size: 20px">queue_music</span>
              </div>
              <div class="atp-item-info">
                <div class="atp-item-name">{{ displayPlaylistName(pl.name, t) }}</div>
                <div class="atp-item-count">{{ t('library.track_count', { count: pl.track_count }) }}</div>
              </div>
            </div>
          </TransitionGroup>

          <div v-else-if="isLoading" class="atp-loading" role="status">
            <span class="material-symbols-rounded">progress_activity</span>
          </div>

          <div v-else-if="!isLoading" class="atp-empty">
            <p>{{ t('library.playlist_empty_title') }}</p>
          </div>
        </div>
      </div>
    </Transition>
    <BiliPartsDialog
      v-if="open && showPartsPicker && singleBiliTrack"
      :open="true"
      :video="singleBiliTrack"
      initial-selection-mode
      @update:open="handlePartsPickerOpenChange"
      @add-to-playlist="handlePartsPicked"
    />
  </Teleport>
</template>

<style scoped lang="scss">
.atp-overlay {
  position: fixed;
  inset: 0;
  z-index: 9000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.5);
  -webkit-backdrop-filter: blur(4px);
  backdrop-filter: blur(4px);
}

.atp-dialog {
  width: 380px;
  max-width: calc(100vw - 48px);
  height: min(70vh, 640px);
  max-height: calc(100vh - 48px);
  background: var(--md-surface-container-high);
  border-radius: 28px;
  padding: 24px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-shadow:
    0 8px 32px rgba(0, 0, 0, 0.35),
    0 2px 8px rgba(0, 0, 0, 0.2);
}

.atp-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.atp-title {
  flex: 1;
  min-width: 0;
  font-size: 20px;
  font-weight: 600;
}

.atp-close-btn {
  width: 40px;
  height: 40px;
  margin: -8px -8px -8px 0;
  border-radius: var(--radius-full);
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  color: var(--md-on-surface-variant);
  transition: background 150ms;

  &:hover { background: var(--md-surface-container); }
}

.atp-scope {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  font-size: 12px;
  color: var(--md-on-surface-variant);
  button { padding: 6px 9px; border-radius: 16px; color: inherit; cursor: pointer; }
  button:hover:not(:disabled) { background: var(--md-surface-container); }
  button[aria-pressed="true"] { background: var(--md-primary-container); color: var(--md-on-primary-container); }
  span { margin-left: auto; }
}

.atp-scope--bili {
  flex-wrap: wrap;
  .atp-scope-summary,
  .atp-scope-error {
    margin-left: 0;
    margin-right: auto;
  }
  .atp-scope-error {
    color: var(--md-error, #f2b8b5);
  }
  .atp-scope-link {
    margin-left: auto;
    color: var(--md-primary);
    font-weight: 500;
  }
}

.atp-album {
  max-height: 32%;
  flex-shrink: 0;
  overflow-y: auto;
  border-bottom: 1px solid var(--md-outline-variant);
  label { display: flex; align-items: center; gap: 8px; padding: 7px; font-size: 13px; cursor: pointer; }
  input { accent-color: var(--md-primary); }
  span { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
}

.atp-create {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background 150ms;
  margin-bottom: 4px;

  &:hover { background: var(--md-surface-container); }
}

.atp-create-icon {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.atp-create-label {
  font-size: 14px;
  font-weight: 600;
  color: var(--md-primary);
}

.atp-create-input {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 8px 12px;
  margin-bottom: 8px;

  :deep(.m3-input) {
    flex: 1;
    min-width: 0;
  }
}

.atp-create-btn {
  width: 48px;
  height: 48px;
  margin-bottom: 2px;
  border-radius: var(--radius-full);
  background: var(--md-primary);
  color: var(--md-on-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  cursor: pointer;
  transition: opacity 150ms;

  &:disabled { opacity: 0.38; pointer-events: none; }
  &:hover { opacity: 0.9; }
}

.atp-list {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: none;
  gap: 2px;

  &::-webkit-scrollbar { display: none; }
}

.atp-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background 150ms;

  &:hover { background: var(--md-surface-container); }
  &.disabled { pointer-events: none; opacity: 0.6; }
}

.atp-item-icon {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container-high);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--md-on-surface-variant);
  overflow: hidden;

  &.has-cover { background: var(--md-surface-container); }
}

.atp-item-cover {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

:deep(.atp-item-cover img) {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.atp-item-info { flex: 1; min-width: 0; }

.atp-item-name {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.atp-item-count {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  margin-top: 2px;
}

.atp-empty {
  text-align: center;
  padding: 24px;
  color: var(--md-on-surface-variant);
  font-size: 14px;
}

.atp-loading {
  flex: 1;
  display: grid;
  place-items: center;
  color: var(--md-primary);

  .material-symbols-rounded {
    animation: atp-spin 800ms linear infinite;
  }
}

@keyframes atp-spin {
  to { transform: rotate(360deg); }
}

// 列表项逐项浮现（appear），刷新/增删时也走同一过渡
.atp-list-enter-active {
  transition:
    opacity 240ms ease-out,
    transform 280ms cubic-bezier(0.05, 0.7, 0.1, 1);
  transition-delay: calc(var(--atp-index, 0) * 24ms);
}
.atp-list-enter-from {
  opacity: 0;
  transform: translateY(8px);
}
.atp-list-leave-active {
  transition: opacity 120ms ease-in;
  position: absolute;
}
.atp-list-leave-to { opacity: 0; }

@media (prefers-reduced-motion: reduce) {
  .atp-list-enter-active,
  .atp-list-leave-active { transition: none; }
}

// 过渡动画
.dialog-enter-active {
  transition: opacity 200ms ease-out;
  .atp-dialog { transition: transform 300ms cubic-bezier(0.05, 0.7, 0.1, 1), opacity 200ms; }
}
.dialog-leave-active {
  transition: opacity 150ms ease-in;
  .atp-dialog { transition: transform 200ms cubic-bezier(0.3, 0, 0.8, 0.15), opacity 150ms; }
}
.dialog-enter-from {
  opacity: 0;
  .atp-dialog { transform: scale(0.85); opacity: 0; }
}
.dialog-leave-to {
  opacity: 0;
  .atp-dialog { transform: scale(0.92); opacity: 0; }
}
</style>
