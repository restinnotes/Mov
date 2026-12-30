<script setup lang="ts">
import { trackRowBindings } from '@/modules/playback/trackRow'
import { downloadKey, platformTrackId } from '@/modules/download/identity'
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'

defineOptions({ name: 'LibraryView' })
import { useI18n } from 'vue-i18n'
import { useLibraryStore } from '@/stores/library'
import { normalizeTrack, usePlayerStore, type TrackInfo } from '@/stores/player'
import { useRecommendStore } from '@/stores/recommend'
import { AUTH_CHANGED_EVENT, useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import { useDownloadStore } from '@/stores/download'
import { useToastStore } from '@/stores/toast'
import { convertFileSrc, invoke } from '@tauri-apps/api/core'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { open as dialogOpen } from '@tauri-apps/plugin-dialog'
import M3Dialog from '@/components/ui/M3Dialog.vue'
import M3Input from '@/components/ui/M3Input.vue'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import MovCoachHint from '@/components/mov/MovCoachHint.vue'
import {
  createContextMenuItem,
  type ContextMenuActionItem,
  type ContextMenuItem,
} from '@/utils/contextMenu'
import {
  libraryCollections, libraryScope, offlineRows, LIKED_NAMES, LOCAL_NAMES,
  type LibraryScope, type SavedCollection,
} from '@/modules/library/shelves'
import { formatTrackDuration } from '@/utils/timeFormat'
import { createLogger } from '@/utils/logger'
import { usePointerListReorder } from '@/composables/usePointerListReorder'
import { playlistLinkLabel, recognizePlaylistLink } from '@/modules/search/playlistLink'

const log = createLogger('library-view')

const router = useRouter()
const route = useRoute()
const { t } = useI18n()
const library = useLibraryStore()
const player = usePlayerStore()
const recommend = useRecommendStore()
const auth = useAuthStore()
const settings = useSettingsStore()
const downloadStore = useDownloadStore()
const toast = useToastStore()

interface LibraryTab { key: LibraryScope; label: string; icon?: string; source?: string }
const tabs = computed<LibraryTab[]>(() => [
  { label: t('library.tab_all'), icon: 'library_music', key: 'all' as const },
  { label: 'Mov.', source: 'mov', key: 'mov' as const },
  { label: t('library.tab_bili'), source: 'bilibili', key: 'bilibili' as const },
  { label: t('library.tab_netease'), source: 'netease', key: 'netease' as const },
  { label: 'YouTube', source: 'youtube', key: 'youtube' as const },
  { label: t('library.tab_offline'), icon: 'download', key: 'offline' as const },
].filter(tab => !tab.source || tab.source === 'mov' || settings.isSourceEnabled(tab.source)))
const activeTab = ref<LibraryScope>(libraryScope(route.query.tab))
watch(() => tabs.value, (visible) => {
  if (!visible.some(t => t.key === activeTab.value)) activeTab.value = 'all'
})
watch(() => route.query.tab, tab => {
  if (route.name === 'library' && tab !== undefined) activeTab.value = libraryScope(tab)
})
watch(activeTab, exitMultiSelect)

// 真实播放列表
interface PlaylistInfo { id: number; name: string; track_count: number; duration_ms: number; modified_at: number; cover_url: string | null }
const playlists = ref<PlaylistInfo[]>([])
const importedLists = ref<PlaylistInfo[]>([])

// 多选模式
const isMultiSelectMode = ref(false)
const selectedPlaylists = ref<Set<number>>(new Set())

function enterMultiSelect(pl?: PlaylistInfo) {
  isMultiSelectMode.value = true
  selectedPlaylists.value.clear()
  if (pl && !isProtectedPlaylist(pl)) selectedPlaylists.value.add(pl.id)
}
function exitMultiSelect() {
  cancelPlaylistDrag()
  isMultiSelectMode.value = false
  selectedPlaylists.value.clear()
}
function togglePlaylistSelection(id: number) {
  // 受保护歌单（我喜欢的音乐/本地文件）不允许进入选择集，防止被批量删除
  const pl = playlists.value.find(p => p.id === id)
  if (pl && isProtectedPlaylist(pl)) return
  const set = selectedPlaylists.value
  if (set.has(id)) set.delete(id)
  else set.add(id)
}
function selectAll() {
  for (const pl of filteredPlaylists.value) {
    if (!LIKED_NAMES.includes(pl.name) && !LOCAL_NAMES.includes(pl.name)) {
      selectedPlaylists.value.add(pl.id)
    }
  }
}
function invertSelection() {
  for (const pl of filteredPlaylists.value) {
    if (LIKED_NAMES.includes(pl.name) || LOCAL_NAMES.includes(pl.name)) continue
    if (selectedPlaylists.value.has(pl.id)) selectedPlaylists.value.delete(pl.id)
    else selectedPlaylists.value.add(pl.id)
  }
  log.info('invert selection ->', selectedPlaylists.value.size, 'selected')
}

// 拖拽排序：与歌单详情页歌曲拖拽同一套指针交互（composable 抽取自 LocalPlaylistView）
const playlistListRef = ref<HTMLElement | null>(null)

function playlistDragKey(pl: PlaylistInfo): string {
  return String(pl.id)
}

const {
  dragKey: plDragKey,
  dragOverKey: plDragOverKey,
  dragInsertPosition: plDragInsertPosition,
  dragLandingKey: plDragLandingKey,
  dragUnderGlassKeys: plDragUnderGlassKeys,
  dragGlassActive: plDragGlassActive,
  dropIndicatorVisible: plDropIndicatorVisible,
  dropIndicatorY: plDropIndicatorY,
  dropIndicatorSnap: plDropIndicatorSnap,
  dragItemStyle: plDragItemStyle,
  startDrag: startPlaylistDrag,
  cancelDrag: cancelPlaylistDrag,
} = usePointerListReorder({
  listRef: playlistListRef,
  itemSelector: '.playlist-item',
  canDrag: () => isMultiSelectMode.value,
  // 「我喜欢的音乐」「本地文件」等系统歌单固定首尾，不参与落点
  isValidTargetKey: (key) => {
    const pl = playlists.value.find(p => playlistDragKey(p) === key)
    return !!pl && !isProtectedPlaylist(pl)
  },
  onReorder: (fromKey, toKey, position) => {
    const arr = [...playlists.value]
    const fromIndex = arr.findIndex(p => playlistDragKey(p) === fromKey)
    let toIndex = arr.findIndex(p => playlistDragKey(p) === toKey)
    if (fromIndex < 0 || toIndex < 0 || fromIndex === toIndex) return

    const [moved] = arr.splice(fromIndex, 1)
    if (toIndex > fromIndex) toIndex -= 1
    const insertIndex = position === 'after' ? toIndex + 1 : toIndex
    arr.splice(insertIndex, 0, moved)

    if (arr.map(playlistDragKey).join('\n') === playlists.value.map(playlistDragKey).join('\n')) return
    playlists.value = arr
    // 持久化链路保持不变：仅写 localStorage 的自定义顺序
    savePlaylistOrder(arr)
  },
})

function savePlaylistOrder(ordered: PlaylistInfo[]) {
  const orderIds = ordered.map(p => p.id)
  localStorage.setItem('neri:playlist-order', JSON.stringify(orderIds))
  log.info('Playlist order saved:', orderIds)
}
function loadPlaylistOrder(): number[] | null {
  try {
    const raw = localStorage.getItem('neri:playlist-order')
    return raw ? JSON.parse(raw) : null
  } catch { return null }
}

const failedLibraryCoverKeys = ref<Set<string>>(new Set())

function isBilibiliCover(url?: string | null): boolean {
  if (!url) return false
  return /\.(hdslb|biliimg)\.com/i.test(url)
}

function toDisplayableLibraryCoverUrl(value?: string | null): string {
  if (!value) return ''
  if (/^(https?:|asset:|data:|blob:)/i.test(value)) return value
  return convertFileSrc(value)
}

function libraryCoverKey(scope: string, id: string | number, url?: string | null): string {
  return `${scope}:${id}:${url || ''}`
}

function isLibraryCoverFailed(scope: string, id: string | number, url?: string | null): boolean {
  if (!url) return false
  return failedLibraryCoverKeys.value.has(libraryCoverKey(scope, id, url))
}

function markLibraryCoverFailed(scope: string, id: string | number, url?: string | null) {
  if (!url) return
  failedLibraryCoverKeys.value = new Set(failedLibraryCoverKeys.value).add(libraryCoverKey(scope, id, url))
}

async function loadPlaylists() {
  try {
    const raw = await invoke<PlaylistInfo[]>('list_playlists')
    // 喜欢置顶，导入文件由离线页展示。
    const liked: PlaylistInfo[] = []
    const localFiles: PlaylistInfo[] = []
    const normal: PlaylistInfo[] = []
    for (const pl of raw) {
      if (LIKED_NAMES.includes(pl.name)) liked.push(pl)
      else if (LOCAL_NAMES.includes(pl.name)) localFiles.push(pl)
      else normal.push(pl)
    }
    // 应用用户自定义排序
    const savedOrder = loadPlaylistOrder()
    if (savedOrder && savedOrder.length > 0) {
      const orderMap = new Map(savedOrder.map((id, idx) => [id, idx]))
      normal.sort((a, b) => {
        const ai = orderMap.get(a.id) ?? Number.MAX_SAFE_INTEGER
        const bi = orderMap.get(b.id) ?? Number.MAX_SAFE_INTEGER
        return ai - bi
      })
    }
    playlists.value = [...liked, ...normal]
    importedLists.value = localFiles
  } catch (e) {
    log.error('Load playlists failed:', e)
  }
}

function inferTrackSource(track: TrackInfo) {
  if (track.id.startsWith('netease:')) return 'netease'
  if (track.id.startsWith('qq:')) return 'qq'
  if (track.id.startsWith('bilibili:')) return 'bilibili'
  if (track.id.startsWith('youtube:')) return 'youtube'
  return 'local'
}

// 扫描时封面路径经 convertFileSrc 转成 asset URL, 直接落盘会把 webview 专用 URL 写进
// playlists.json, 协议格式变更/数据迁移后封面失效（SC-12）。持久化前反解回原始路径
function assetUrlToLocalPath(value?: string | null): string {
  if (!value) return ''
  const m = value.match(/^(?:asset:\/\/localhost\/|https?:\/\/asset\.localhost\/)(.+)$/i)
  if (!m) return value
  try { return decodeURIComponent(m[1]) } catch { return value }
}

function toBackendTrack(track: TrackInfo) {
  return {
    id: track.id,
    title: track.title,
    artist: track.artist,
    album: track.album || '',
    duration_ms: track.durationMs || 0,
    source: inferTrackSource(track),
    url: track.audioUrl || '',
    cover_url: assetUrlToLocalPath(track.coverUrl) || null,
    added_at: Math.max(0, Math.round(track.addedAt || 0)),
    sync_payload: track.syncPayload ?? null,
    playlist_key: track.playlistKey ?? null,
  }
}

function platformLabel(source?: string) {
  switch ((source || '').toLowerCase()) {
    case 'netease': return t('player.source_netease')
    case 'qq': return t('player.source_qq')
    case 'bilibili': return t('player.source_bilibili')
    case 'youtube': return t('player.source_youtube')
    case 'local': return t('player.source_local')
    default: return source || '—'
  }
}

/** 收藏来源明文标签 (对齐 Android favoriteSourceLabel, 不露出内部 source 标识) */
function favoriteSourceLabel(source: string): string {
  switch (source) {
    case 'netease': return t('player.source_netease')
    case 'neteaseAlbum': return `${t('player.source_netease')} · ${t('library.albums')}`
    case 'neteaseArtist': return `${t('player.source_netease')} · ${t('library.local_category_artists')}`
    case 'youtubeMusic': return 'YouTube'
    case 'bili': return t('player.source_bilibili')
    case 'qq': return t('player.source_qq')
    default: return platformLabel(source)
  }
}

// M3 Dialog 创建播放列表
const showCreateDialog = ref(false)
const newPlaylistName = ref('')
const inputRef = ref<InstanceType<typeof M3Input>>()

const showLinkImportDialog = ref(false)
const linkImportInput = ref('')
const detectedPlaylistLink = computed(() => recognizePlaylistLink(linkImportInput.value))
const linkImportBusy = ref(false)

function openLinkImportDialog() {
  linkImportInput.value = ''
  showLinkImportDialog.value = true
}

function submitLinkImport() {
  const target = detectedPlaylistLink.value
  if (!target) return
  showLinkImportDialog.value = false
  linkImportInput.value = ''
  switch (target.kind) {
    case 'youtube-playlist':
      void router.push({ name: 'youtube-playlist', params: { browseId: target.browseId } })
      return
    case 'netease-playlist':
      void router.push({ name: 'netease-playlist', params: { id: target.id } })
      return
    case 'bili-favorite':
      void router.push({ name: 'bili-playlist', params: { mediaId: target.mediaId } })
      return
    case 'bili-video':
      void router.push({ name: 'explore', query: { q: target.bvid, platform: 'bilibili' } })
      return
    case 'qq-playlist':
      void copyQqPlaylistByLink(target.id)
      return
  }
}

async function copyQqPlaylistByLink(id: string) {
  if (linkImportBusy.value) return
  linkImportBusy.value = true
  try {
    const res = await invoke<{ items: any[] }>('qq_browse', { kind: 'playlistTracks', query: id, page: 1 })
    const items = res?.items || []
    if (!items.length) {
      toast.error(t('library.qq_playlist_empty'))
      return
    }
    const created = await invoke<{ id: number }>('create_playlist', { name: t('library.qq_playlist_name', { id }) })
    await invoke('add_tracks_to_playlist', {
      playlistId: created.id,
      tracks: items.map((r: any) => ({
        id: r.id,
        title: r.title,
        artist: r.artist,
        album: r.album || '',
        duration_ms: r.duration_ms || 0,
        cover_url: r.cover_url || null,
        audio_url: '',
        source: 'qq',
      })),
    })
    toast.show(t('library.qq_imported_toast', { count: items.length }))
    await loadPlaylists()
  } catch (e: any) {
    toast.error(e?.toString() || t('library.qq_import_failed'))
  } finally {
    linkImportBusy.value = false
  }
}

function openCreateDialog() {
  newPlaylistName.value = ''
  showCreateDialog.value = true
  nextTick(() => inputRef.value?.focus())
}

async function confirmCreate() {
  if (!newPlaylistName.value.trim()) return
  if (LOCAL_NAMES.includes(newPlaylistName.value.trim())) {
    toast.error(t('library.reserved_offline_name'))
    return
  }
  try {
    await invoke('create_playlist', { name: newPlaylistName.value.trim() })
    showCreateDialog.value = false
    await loadPlaylists()
  } catch (e) {
    log.error('Create playlist failed:', e)
  }
}

// 上下文菜单
const contextMenu = ref<{ show: boolean; x: number; y: number; playlist: PlaylistInfo | null }>({
  show: false, x: 0, y: 0, playlist: null,
})

const ALL_PROTECTED = [...LIKED_NAMES, ...LOCAL_NAMES]

const tabQueries = ref<Partial<Record<LibraryScope, string>>>({})
const tabQuery = computed({
  get: () => tabQueries.value[activeTab.value] ?? '',
  set: (value: string) => { tabQueries.value = { ...tabQueries.value, [activeTab.value]: value } },
})

function matchesQuery(query: string, ...fields: (string | number | undefined | null)[]): boolean {
  const trimmed = query.trim().toLowerCase()
  if (!trimmed) return true
  return fields.some((field) => String(field ?? '').toLowerCase().includes(trimmed))
}

const tabSearchHint = computed(() => activeTab.value === 'offline'
  ? t('library.download_search_hint') : t('library.tab_search_hint'))

const filteredPlaylists = computed(() =>
  activeTab.value === 'mov' || activeTab.value === 'all'
    ? playlists.value.filter(pl => matchesQuery(tabQuery.value, displayName(pl))) : [],
)
const collections = computed(() => libraryCollections(
  activeTab.value, tabQuery.value, recommend.userPlaylists, recommend.userAlbums, favoritePlaylists.value,
).filter(item => settings.isSourceEnabled(item.source)))
const filteredActiveDownloads = computed(() =>
  downloadStore.activeDownloads.filter(task => matchesQuery(tabQuery.value, task.title, task.artist)),
)
const imported = ref<TrackInfo[]>([])
const offline = computed(() => offlineRows(imported.value, downloadStore.downloads)
  .filter(({ track }) => matchesQuery(tabQuery.value, track.title, track.artist, track.album)))

watch([activeTab, importedLists], async ([scope, lists], _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  if (scope !== 'offline') return
  try {
    const results = await Promise.all(lists.map(({ id }) =>
      invoke<unknown[]>('get_playlist_tracks', { id, readableFilesOnly: true })))
    if (!stale) imported.value = results.flat().map(normalizeTrack)
  } catch (error) {
    if (!stale) log.error('Load imported files failed:', error)
  }
}, { immediate: true })

async function ensureLocalPlaylistId(): Promise<number> {
  const raw = await invoke<PlaylistInfo[]>('list_playlists')
  const localPlaylist = raw.find((pl) => LOCAL_NAMES.includes(pl.name))
  if (localPlaylist) return localPlaylist.id

  const created = await invoke<PlaylistInfo>('create_playlist', { name: t('home.local_music') })
  return created.id
}

function isTrackInsideDirectory(track: { id?: string; url?: string }, scannedDir: string): boolean {
  const normalizedDir = scannedDir.trim().replace(/[\\/]+$/, '').replace(/\//g, '\\').toLowerCase()
  if (!normalizedDir) return false
  const rawPath = String(track.url || String(track.id || '').replace(/^local:/, ''))
    .replace(/\//g, '\\')
    .toLowerCase()
  return rawPath === normalizedDir || rawPath.startsWith(normalizedDir + '\\')
}

async function syncScannedTracksToLocalPlaylist(
  scannedTracks: TrackInfo[],
  scannedDir: string,
  allowRemovals = true,
) {
  const localPlaylistId = await ensureLocalPlaylistId()

  const existingTracks = await invoke<any[]>('get_playlist_tracks', { id: localPlaylistId })
  const existingById = new Map<string, any>()
  for (const track of existingTracks || []) {
    const id = String(track?.id || '')
    if (id) existingById.set(id, track)
  }
  const scannedIds = new Set(scannedTracks.map(t => t.id).filter(Boolean))

  // 差量同步（SC-8）：仅移除「本次扫描目录内」已消失的曲目，绝不清空之前导入的其他文件夹
  const removedIds = allowRemovals
    ? [...existingById.entries()]
        .filter(([id, existing]) => !scannedIds.has(id) && isTrackInsideDirectory(existing, scannedDir))
        .map(([id]) => id)
    : []
  if (removedIds.length > 0) {
    await invoke('remove_tracks_from_playlist', {
      playlistId: localPlaylistId,
      trackIds: removedIds,
    })
  }

  const newTracks = scannedTracks.filter(t => t.id && !existingById.has(t.id))
  if (newTracks.length > 0) {
    await invoke('add_tracks_to_playlist', {
      playlistId: localPlaylistId,
      tracks: newTracks.map(toBackendTrack),
    })
  }

  // 对已存在但此前缺少封面或元数据已更新的曲目回写最新标签与内嵌封面
  for (const scanned of scannedTracks) {
    const existing = existingById.get(scanned.id)
    if (!existing) continue
    const missingCoverNowFound = !existing.cover_url && Boolean(scanned.coverUrl)
    const metaChanged = existing.title !== scanned.title
      || existing.artist !== scanned.artist
      || existing.album !== scanned.album
    if (missingCoverNowFound || metaChanged) {
      try {
        await invoke('update_playlist_track', {
          playlistId: localPlaylistId,
          track: toBackendTrack(scanned),
        })
      } catch { /* non-fatal */ }
    }
  }

  await loadPlaylists()
}

async function selectAndScanLocalMusic() {
  if (library.isScanning) return
  try {
    const result = await dialogOpen({ directory: true, multiple: false })
    if (!result) return

    const dir = typeof result === 'string' ? result : (result as any).path || String(result)
    if (!dir || dir === '[object Object]') return

    await library.scanDirectory(dir)
    if (library.scanError) {
      toast.error(t('library.scan_failed'))
      return
    }

    // 部分扫描失败时无法区分“文件已删除”和“目录暂时不可读”，只新增成功项，
    // 保留旧曲目直到下一次完整扫描（SC-1）
    const currentTracks = library.lastScannedTracks
    await syncScannedTracksToLocalPlaylist(currentTracks, dir, library.scanSkipped.length === 0)
    if (library.scanSkipped.length > 0) {
      toast.show(t('library.scan_partial', { count: currentTracks.length, failed: library.scanSkipped.length }), 'info')
    } else {
      toast.success(t('library.scan_success', { count: currentTracks.length }))
    }
  } catch (e) {
    log.error('Scan local music failed:', e)
    toast.error(t('library.scan_failed'))
  }
}

function isProtectedPlaylist(pl: PlaylistInfo) {
  return ALL_PROTECTED.includes(pl.name)
}

// 显示名：特殊歌单用当前语言翻译，其他原样
function displayName(pl: PlaylistInfo): string {
  if (LIKED_NAMES.includes(pl.name)) return t('library.liked_songs')
  if (LOCAL_NAMES.includes(pl.name)) return t('library.local_files')
  return pl.name
}

function openContextMenu(e: MouseEvent, pl: PlaylistInfo) {
  if (isProtectedPlaylist(pl)) return
  const btn = e.currentTarget as HTMLElement
  const rect = btn.getBoundingClientRect()
  let x = rect.left - 204
  if (x < 8) x = rect.right + 4
  contextMenu.value = { show: true, x, y: rect.top, playlist: pl }
}

// 行上右键：菜单在光标处弹出（复用 ContextMenu 的边缘翻转与重定位）
function openPlaylistContextMenu(e: MouseEvent, pl: PlaylistInfo) {
  if (isMultiSelectMode.value) {
    togglePlaylistSelection(pl.id)
    return
  }
  if (isProtectedPlaylist(pl)) return
  contextMenu.value = { show: true, x: e.clientX, y: e.clientY, playlist: pl }
}

function closeContextMenu() {
  contextMenu.value.show = false
}

// 删除确认
const showDeleteDialog = ref(false)
const deleteTarget = ref<PlaylistInfo | null>(null)

function requestDelete(pl: PlaylistInfo) {
  closeContextMenu()
  deleteTarget.value = pl
  showDeleteDialog.value = true
}

async function confirmDelete() {
  if (!deleteTarget.value) return
  try {
    await invoke('delete_playlist', { id: deleteTarget.value.id })
    showDeleteDialog.value = false
    deleteTarget.value = null
    await loadPlaylists()
  } catch (e) {
    log.error('Delete playlist failed:', e)
  }
}

// 重命名
const showRenameDialog = ref(false)
const renameTarget = ref<PlaylistInfo | null>(null)
const renameValue = ref('')
const renameInputRef = ref<InstanceType<typeof M3Input>>()

function requestRename(pl: PlaylistInfo) {
  closeContextMenu()
  renameTarget.value = pl
  renameValue.value = pl.name
  showRenameDialog.value = true
  nextTick(() => renameInputRef.value?.focus())
}

const playlistMenuItems = computed<ContextMenuItem[]>(() => {
  const playlist = contextMenu.value.playlist
  return [
    createContextMenuItem(t('common.multi_select'), { id: 'select', icon: 'checklist' }),
    createContextMenuItem(t('library.rename_playlist'), { id: 'rename', icon: 'edit' }),
    createContextMenuItem(t('library.delete_playlist'), {
      id: 'delete',
      icon: 'delete',
      danger: true,
      disabled: !playlist || isProtectedPlaylist(playlist),
    }),
  ]
})

function handlePlaylistMenuClick(item: ContextMenuActionItem) {
  const playlist = contextMenu.value.playlist
  if (!playlist) return

  switch (item.id) {
    case 'select':
      closeContextMenu()
      if (activeTab.value !== 'mov') {
        activeTab.value = 'mov'
        tabQuery.value = ''
        nextTick(() => enterMultiSelect(playlist))
      } else enterMultiSelect(playlist)
      break
    case 'rename':
      requestRename(playlist)
      break
    case 'delete':
      requestDelete(playlist)
      break
  }
}

async function confirmRename() {
  if (!renameTarget.value || !renameValue.value.trim()) return
  if (LOCAL_NAMES.includes(renameValue.value.trim())) {
    toast.error(t('library.reserved_offline_name'))
    return
  }
  try {
    await invoke('rename_playlist', { id: renameTarget.value.id, name: renameValue.value.trim() })
    showRenameDialog.value = false
    renameTarget.value = null
    await loadPlaylists()
  } catch (e) {
    log.error('Rename playlist failed:', e)
  }
}

// 批量删除确认
const showBatchDeleteDialog = ref(false)

function requestDeleteSelected() {
  if (selectedPlaylists.value.size === 0) return
  showBatchDeleteDialog.value = true
}

async function confirmDeleteSelected() {
  // 兜底再过滤一次受保护歌单：即使选择集被其它路径污染也绝不删除系统歌单
  const ids = [...selectedPlaylists.value].filter((id) => {
    const pl = playlists.value.find(p => p.id === id)
    return pl && !isProtectedPlaylist(pl)
  })
  try {
    for (const id of ids) {
      await invoke('delete_playlist', { id })
    }
    showBatchDeleteDialog.value = false
    exitMultiSelect()
    await loadPlaylists()
  } catch (e) {
    log.error('Batch delete playlists failed:', e)
  }
}

const favoritePlaylists = ref<SavedCollection[]>([])

/// 对齐 Android LibraryScreen: 按 source 跳平台详情页懒加载曲目,
/// 无法定位平台页时才退回同步曲目快照的本地详情
function openFavorite(fpl: SavedCollection) {
  switch (fpl.source) {
    case 'netease':
      router.push({ name: 'netease-playlist', params: { id: fpl.id } })
      return
    case 'neteaseAlbum':
      router.push({ name: 'netease-album', params: { id: fpl.id } })
      return
    case 'neteaseArtist':
      router.push({
        name: 'netease-artist',
        params: { id: fpl.id },
        query: { name: fpl.name, ...(fpl.coverUrl ? { cover: fpl.coverUrl } : {}) },
      })
      return
    case 'youtubeMusic': {
      const browseId = fpl.browseId || (fpl.playlistId ? `VL${fpl.playlistId}` : '')
      if (browseId) {
        router.push({ name: 'youtube-playlist', params: { browseId } })
        return
      }
      break
    }
    case 'bili':
      router.push({ name: 'bili-playlist', params: { mediaId: fpl.id } })
      return
  }
  router.push({ name: 'favorite-playlist', params: { id: fpl.id } })
}

async function loadFavorites() {
  try {
    const raw = await invoke<any[]>('list_favorite_playlists')
    // 后端序列化为 camelCase; snake_case 仅为兼容旧字段保留
    favoritePlaylists.value = (raw || []).map((f: any) => ({
      id: String(f.id ?? ''),
      name: f.name ?? '',
      coverUrl: f.coverUrl ?? f.cover_url ?? '',
      trackCount: f.trackCount ?? f.track_count ?? f.songs?.length ?? 0,
      source: f.source ?? '',
      isDeleted: f.isDeleted ?? f.is_deleted ?? false,
      browseId: f.browseId ?? f.browse_id ?? '',
      playlistId: f.playlistId ?? f.playlist_id ?? '',
    }))
  } catch (e) {
    log.error('Load favorites failed:', e)
  }
}

onMounted(loadPlaylists)
onMounted(loadFavorites)
onMounted(() => downloadStore.loadDownloads())

// 下载相关
function formatFileSize(bytes: number): string {
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
}

// 下载列表右键菜单
const dlContextMenu = ref<{ show: boolean; x: number; y: number; track: any | null }>({
  show: false, x: 0, y: 0, track: null,
})

function openDlContextMenu(e: MouseEvent, track: any) {
  const btn = e.currentTarget as HTMLElement
  const rect = btn.getBoundingClientRect()
  let x = rect.left - 204
  if (x < 8) x = rect.right + 4
  dlContextMenu.value = { show: true, x, y: rect.top, track }
}

// 行上右键：菜单在光标处弹出（复用 ContextMenu 的边缘翻转与重定位）
function openDlRowContextMenu(e: MouseEvent, track: any) {
  dlContextMenu.value = { show: true, x: e.clientX, y: e.clientY, track }
}

function closeDlContextMenu() {
  dlContextMenu.value.show = false
}

// 删除下载确认
const showDlDeleteDialog = ref(false)
const dlDeleteTarget = ref<any>(null)

async function cancelActiveDownload(trackId: string) {
  await downloadStore.cancelDownload(trackId)
}

function activeDownloadStatusText(status: string) {
  switch (status) {
    case 'resolving': return t('download.resolving')
    case 'cancelling': return t('download.cancelling')
    case 'cancelled': return t('download.cancelled')
    case 'error': return t('download.download_failed')
    case 'already_exists': return t('download.already_exists')
    default: return t('download.downloading')
  }
}

function activeDownloadProgressText(task: {
  status: string
  progress?: number
  downloadedBytes?: number
  totalBytes?: number
  message?: string
}) {
  if (task.status === 'resolving' || task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'already_exists') {
    return activeDownloadStatusText(task.status)
  }
  if (task.status === 'error') {
    return task.message
      ? `${activeDownloadStatusText(task.status)} · ${task.message}`
      : activeDownloadStatusText(task.status)
  }

  const downloaded = typeof task.downloadedBytes === 'number' ? formatFileSize(task.downloadedBytes) : null
  const total = typeof task.totalBytes === 'number' && task.totalBytes > 0 ? formatFileSize(task.totalBytes) : null
  const percent = typeof task.progress === 'number' ? `${task.progress}%` : null

  if (downloaded && total && percent) return `${activeDownloadStatusText(task.status)} · ${downloaded} / ${total} · ${percent}`
  if (downloaded && total) return `${activeDownloadStatusText(task.status)} · ${downloaded} / ${total}`
  if (downloaded && percent) return `${activeDownloadStatusText(task.status)} · ${downloaded} · ${percent}`
  return activeDownloadStatusText(task.status)
}

function requestDlDelete(track: any) {
  if (isDownloadedTrackInUse(track)) return
  closeDlContextMenu()
  dlDeleteTarget.value = track
  showDlDeleteDialog.value = true
}

async function revealDownloadFile(track: any) {
  closeDlContextMenu()
  try {
    await invoke('reveal_file', { path: track.filePath })
  } catch (e) {
    log.error('Failed to reveal file:', e)
  }
}

async function confirmDlDelete() {
  if (!dlDeleteTarget.value) return
  const deleted = dlDeleteTarget.value
  await downloadStore.deleteDownload(deleted.id)
  player.handleDownloadedFileRemoved(deleted.id, deleted.filePath)
  showDlDeleteDialog.value = false
  dlDeleteTarget.value = null
}

function isDownloadedTrackInUse(track: any) {
  return player.isPlayingFromDownload && !!player.currentTrack && downloadKey(player.currentTrack) === track?.id
}

async function redownloadDownloadedTrack(track: any) {
  if (isDownloadedTrackInUse(track)) return
  closeDlContextMenu()
  player.handleDownloadedFileRemoved(track.id, track.filePath)
  await downloadStore.redownloadTrack({
    id: platformTrackId(track.id),
    title: track.title,
    artist: track.artist,
    album: track.album || '',
    durationMs: track.durationMs || 0,
    coverUrl: track.coverUrl || '',
    audioUrl: '',
  })
}

const downloadMenuItems = computed<ContextMenuItem[]>(() => {
  const track = dlContextMenu.value.track
  const isInUse = track ? isDownloadedTrackInUse(track) : true
  return [
    createContextMenuItem(t('download.open_folder'), {
      id: 'reveal',
      icon: 'folder_open',
      disabled: !track,
    }),
    createContextMenuItem(t('download.redownload'), {
      id: 'redownload',
      icon: 'refresh',
      disabled: !track || isInUse,
    }),
    createContextMenuItem(t('common.delete'), {
      id: 'delete',
      icon: 'delete',
      danger: true,
      disabled: !track || isInUse,
    }),
  ]
})

function handleDownloadMenuClick(item: ContextMenuActionItem) {
  const track = dlContextMenu.value.track
  if (!track) return

  switch (item.id) {
    case 'reveal':
      void revealDownloadFile(track)
      break
    case 'redownload':
      void redownloadDownloadedTrack(track)
      break
    case 'delete':
      requestDlDelete(track)
      break
  }
}

// 拉取云端歌单
/// 平台数据按需拉取
///
/// 绝不能只在 onMounted 判一次登录态：登录状态是启动后异步拉回来的，
/// 挂载那一刻通常还是 false，判完就再没有东西重新触发，
/// 表现就是「明明登录了，云端歌单一直空着」。
/// 这里改成对（登录态 × 当前 tab）响应式求值，任一变化都会补拉。
const inFlightPlatforms = new Set<string>()
let albumsInFlight = false

function ensurePlatformData(platform: string, loaded: boolean, force = false) {
  const loggedIn =
    platform === 'netease' ? auth.netease.loggedIn
    : platform === 'bilibili' ? auth.bilibili.loggedIn
    : auth.youtube.loggedIn
  if (!loggedIn) return

  // 专辑拉取必须独立于歌单的 loaded 早退：歌单会从 localStorage 缓存
  // 恢复（loaded 直接为 true），若专辑判断挂在早退之后，重启后永远走
  // 不到，表现为「必须重新登录专辑才出现」
  if (platform === 'netease' && (force || !recommend.userAlbums.length) && !albumsInFlight) {
    albumsInFlight = true
    void Promise.resolve(recommend.fetchUserAlbums())
      .finally(() => { albumsInFlight = false })
  }

  if (!force && loaded) return
  if (inFlightPlatforms.has(platform)) return

  inFlightPlatforms.add(platform)
  void Promise.resolve(recommend.fetchUserPlaylists(platform))
    .finally(() => inFlightPlatforms.delete(platform))
}

function syncActiveTabData() {
  for (const platform of ['bilibili', 'netease', 'youtube']) {
    // YouTube 仅在用户进入该来源后主动拉取，全部页可复用已有缓存。
    if (activeTab.value === platform || (activeTab.value === 'all' && platform !== 'youtube')) {
      ensurePlatformData(platform, !!recommend.userPlaylists[platform]?.length)
    }
  }
}

watch(
  () => [
    activeTab.value,
    auth.netease.loggedIn,
    auth.bilibili.loggedIn,
    auth.youtube.loggedIn,
  ],
  () => syncActiveTabData(),
  { immediate: true },
)

/// 登录/登出后强制重新拉取该平台数据；重新登录看到旧的空列表是最常见的抱怨
function handleAuthChanged(event: Event) {
  const platform = (event as CustomEvent<{ platform?: string }>).detail?.platform
  if (!platform) return
  ensurePlatformData(platform, false, true)
  void loadFavorites()
}

onMounted(() => window.addEventListener(AUTH_CHANGED_EVENT, handleAuthChanged))
onUnmounted(() => window.removeEventListener(AUTH_CHANGED_EVENT, handleAuthChanged))

// 监听同步完成后的歌单变更事件
let unlistenPlaylistsChanged: UnlistenFn | null = null
onMounted(async () => {
  unlistenPlaylistsChanged = await listen('playlists-changed', () => {
    void loadPlaylists()
    void loadFavorites()
  })
})
onUnmounted(() => {
  unlistenPlaylistsChanged?.()
})
</script>

<template>
  <div class="library-view">
    <header class="lib-header">
      <h1 class="page-title">{{ t('library.title') }}</h1>
      <div class="header-actions">
        <button v-if="activeTab === 'mov' && !isMultiSelectMode" class="header-action" @click="enterMultiSelect()" :title="t('common.multi_select')">
          <span class="material-symbols-rounded">checklist</span>
        </button>
        <button v-if="isMultiSelectMode" class="header-action" @click="selectAll" :title="t('common.select_all')">
          <span class="material-symbols-rounded">select_all</span>
        </button>
        <button v-if="isMultiSelectMode" class="header-action" @click="invertSelection" :title="t('common.invert_selection')">
          <span class="material-symbols-rounded">flip</span>
        </button>
        <button v-if="isMultiSelectMode" class="header-action" @click="exitMultiSelect" :title="t('common.exit_selection')">
          <span class="material-symbols-rounded">close</span>
        </button>
      </div>
    </header>
    <MovCoachHint
      hint-key="library_drag_v1"
      :text="t('library.coach_drag_hint')"
    />

    <div class="tab-bar">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        class="tab-chip"
        :class="{ active: activeTab === tab.key }"
        @click="activeTab = tab.key"
      >
        <span v-if="tab.source === 'mov'" class="mov-brand-glyph" style="width: 18px; height: 18px" aria-hidden="true" />
        <MovSourceMark v-else-if="tab.source" :source="tab.source" :size="18" colored />
        <span v-else class="material-symbols-rounded" :class="{ filled: activeTab === tab.key }" style="font-size: 18px">{{ tab.icon }}</span>
        <span>{{ tab.label }}</span>
      </button>
    </div>

    <div class="search-actions">
      <div class="tab-search">
        <span class="material-symbols-rounded" style="font-size: 18px">search</span>
        <input
          v-model="tabQuery"
          type="search"
          :placeholder="tabSearchHint"
          :aria-label="tabSearchHint"
        />
        <button
          v-if="tabQuery"
          class="tab-search-clear"
          :aria-label="t('common.clear')"
          @click="tabQuery = ''"
        >
          <span class="material-symbols-rounded" style="font-size: 18px">close</span>
        </button>
      </div>
      <button v-if="activeTab !== 'offline' && !isMultiSelectMode" class="tab-chip" @click="openLinkImportDialog">
        <span class="material-symbols-rounded" style="font-size: 18px">link</span>{{ t('library.add_by_link') }}
      </button>
      <button v-if="activeTab === 'mov' && !isMultiSelectMode" class="tab-chip active" @click="openCreateDialog">
        <span class="material-symbols-rounded">add</span>{{ t('library.create_playlist') }}
      </button>
    </div>

    <Transition name="fade" mode="out-in">
    <div v-if="activeTab !== 'offline'" :key="activeTab" class="playlist-list">
      <template v-if="activeTab === 'all' || activeTab === 'mov'">
      <!-- 歌单列表：进入 / 移除走 TransitionGroup；拖拽重排与歌单详情页
           歌曲拖拽同一套指针交互（让路位移 + 单实例落点指示线 + 拖影） -->
      <div ref="playlistListRef" class="lib-list">
      <div
        class="drop-indicator"
        :class="{ visible: plDropIndicatorVisible, snap: plDropIndicatorSnap }"
        :style="{ transform: `translate3d(0, ${plDropIndicatorY}px, 0)` }"
        aria-hidden="true"
      />
      <!-- 拖拽中切到无动画 name，释放后行归位走 FLIP move，避免与指针跟随打架 -->
      <TransitionGroup :name="plDragKey ? 'lib-static' : 'lib-list'">
      <div
        v-for="pl in filteredPlaylists"
        :key="pl.id"
        class="playlist-item"
        :class="{
          selected: selectedPlaylists.has(pl.id),
          dragging: plDragKey === playlistDragKey(pl),
          'glass-active': plDragGlassActive && plDragKey === playlistDragKey(pl),
          landing: plDragLandingKey === playlistDragKey(pl),
          'drag-under-glass': plDragUnderGlassKeys.has(playlistDragKey(pl)),
          'drag-under-glass-active': plDragGlassActive && plDragUnderGlassKeys.has(playlistDragKey(pl)),
          'drag-over-before': plDragOverKey === playlistDragKey(pl) && plDragInsertPosition === 'before',
          'drag-over-after': plDragOverKey === playlistDragKey(pl) && plDragInsertPosition === 'after',
        }"
        :data-drag-key="playlistDragKey(pl)"
        :style="plDragItemStyle(playlistDragKey(pl))"
        @click="isMultiSelectMode ? togglePlaylistSelection(pl.id) : router.push({ name: 'local-playlist', params: { id: pl.id } })"
        @contextmenu.prevent.stop="openPlaylistContextMenu($event, pl)"
      >
        <!-- 多选模式下显示复选框 -->
        <div v-if="isMultiSelectMode" class="pl-checkbox" @click.stop="togglePlaylistSelection(pl.id)">
          <span class="material-symbols-rounded" :class="{ filled: selectedPlaylists.has(pl.id) }" style="font-size: 22px">
            {{ selectedPlaylists.has(pl.id) ? 'check_circle' : 'radio_button_unchecked' }}
          </span>
        </div>
        <div class="pl-icon" :class="{ 'has-cover': pl.cover_url && !isLibraryCoverFailed('local', pl.id, pl.cover_url) }">
          <BilibiliCoverImage v-if="isBilibiliCover(pl.cover_url) && !isLibraryCoverFailed('local', pl.id, pl.cover_url)" :src="pl.cover_url!" class="pl-cover-img">
            <span class="material-symbols-rounded filled" style="font-size: 22px">library_music</span>
          </BilibiliCoverImage>
          <img
            v-else-if="pl.cover_url && !isLibraryCoverFailed('local', pl.id, pl.cover_url)"
            :src="toDisplayableLibraryCoverUrl(pl.cover_url)"
            referrerpolicy="no-referrer"
            class="pl-cover-img"
            @error="markLibraryCoverFailed('local', pl.id, pl.cover_url)"
          />
          <span v-else class="material-symbols-rounded filled" style="font-size: 22px">library_music</span>
        </div>
        <div class="pl-info">
          <div class="pl-name">{{ displayName(pl) }}</div>
          <div class="pl-count"><template v-if="activeTab === 'all'">{{ LOCAL_NAMES.includes(pl.name) ? t('library.local_files') : 'Mov.' }} · </template>{{ t('player.track_count', { count: pl.track_count }) }}<template v-if="pl.duration_ms"> · {{ formatTrackDuration(pl.duration_ms) }}</template></div>
        </div>
        <!-- 多选模式下显示排序摇杆（对齐 Android：仅拖此手柄可排序） -->
        <span
          v-if="isMultiSelectMode && !isProtectedPlaylist(pl)"
          class="pl-drag-handle material-symbols-rounded"
          style="font-size: 22px"
          :title="t('common.drag_to_reorder')"
          @pointerdown.stop="startPlaylistDrag($event, playlistDragKey(pl))"
          @click.stop
        >drag_handle</span>
        <!-- 受保护歌单不显示三点菜单 -->
        <button v-else-if="!isProtectedPlaylist(pl) && !isMultiSelectMode" class="pl-more" @click.stop="openContextMenu($event, pl)">
          <span class="material-symbols-rounded" style="font-size: 20px">more_vert</span>
        </button>
      </div>
      </TransitionGroup>
      </div>

      <!-- 多选模式底部操作栏 -->
      <Transition name="lib-bar">
      <div v-if="isMultiSelectMode" class="multi-select-bar">
        <span class="select-count">{{ t('common.selected_playlist_count', { count: selectedPlaylists.size }) }}</span>
        <button class="multi-select-action neutral" @click="selectAll">
          <span class="material-symbols-rounded" style="font-size: 18px">select_all</span>
          <span>{{ t('common.select_all') }}</span>
        </button>
        <button class="multi-select-action neutral" @click="invertSelection">
          <span class="material-symbols-rounded" style="font-size: 18px">flip</span>
          <span>{{ t('common.invert_selection') }}</span>
        </button>
        <button class="multi-select-action danger push-right" :disabled="selectedPlaylists.size === 0" @click="requestDeleteSelected">
          <span class="material-symbols-rounded" style="font-size: 18px">delete</span>
          <span>{{ t('common.delete_selected') }}</span>
        </button>
        <button class="multi-select-action ghost" @click="exitMultiSelect">
          <span>{{ t('common.cancel') }}</span>
        </button>
      </div>
      </Transition>

      </template>
      <div v-for="item in collections" :key="item.key" class="playlist-item"
        role="button" tabindex="0" @click="openFavorite(item)" @keydown.enter="openFavorite(item)">
        <div class="pl-icon" :class="{ 'has-cover': item.coverUrl }">
          <BilibiliCoverImage v-if="isBilibiliCover(item.coverUrl)" :src="item.coverUrl" class="pl-cover-img">
            <MovSourceMark source="bilibili" :size="22" colored />
          </BilibiliCoverImage>
          <img v-else-if="item.coverUrl && !isLibraryCoverFailed('collection', item.key, item.coverUrl)"
            :src="toDisplayableLibraryCoverUrl(item.coverUrl)" referrerpolicy="no-referrer" loading="lazy"
            class="pl-cover-img" alt="" @error="markLibraryCoverFailed('collection', item.key, item.coverUrl)" />
          <MovSourceMark v-else :source="item.source.startsWith('netease') ? 'netease' : item.source" :size="22" colored />
        </div>
        <div class="pl-info">
          <div class="pl-name">{{ item.name }}</div>
          <div class="pl-count">
            {{ favoriteSourceLabel(item.source) }}
            <template v-if="item.artist || item.creator"> · {{ item.artist || item.creator }}</template>
            <template v-if="item.trackCount"> · {{ t(item.source === 'bili' ? 'player.video_count' : 'player.track_count', { count: item.trackCount }) }}</template>
          </div>
        </div>
      </div>
      <div v-if="!filteredPlaylists.length && !collections.length" class="empty-tab">
        <div class="empty-circle"><span class="material-symbols-rounded">library_music</span></div>
        <p class="empty-title">{{ tabQuery.trim() ? t('library.no_matching_collections') : t('library.playlist_empty_title') }}</p>
        <template v-if="!tabQuery.trim() && activeTab === 'youtube' && !auth.youtube.loggedIn">
          <p class="empty-desc">{{ t('library.yt_public_hint') }}</p>
          <div style="display: flex; gap: 10px; justify-content: center; margin-top: 8px">
            <button type="button" class="tab-chip active" @click="openLinkImportDialog">{{ t('library.add_public_by_link') }}</button>
            <button type="button" class="tab-chip" @click="router.push({ name: 'settings' })">{{ t('library.go_connect_account') }}</button>
          </div>
        </template>
        <p v-else-if="!tabQuery.trim() && activeTab !== 'mov'" class="empty-desc">{{ t('explore.login_for_playlists') }}</p>
      </div>
    </div>

    <div v-else key="offline" class="playlist-list">
      <div class="scan-row" :class="{ disabled: library.isScanning }" @click="selectAndScanLocalMusic">
        <span class="material-symbols-rounded" :class="{ spinning: library.isScanning }" style="font-size: 20px">
          {{ library.isScanning ? 'progress_activity' : 'folder_open' }}
        </span>
        <div class="scan-copy">
          <span>{{ library.isScanning ? t('library.scanning') : t('library.scan_local_music') }}</span>
          <small v-if="library.lastScanDir" class="scan-sub">{{ library.lastScanDir }}</small>
        </div>
      </div>
      <p v-if="library.scanError" class="scan-error">{{ t('library.scan_failed') }}</p>
      <button v-for="list in importedLists" :key="list.id" class="subsection-label"
        @click="router.push({ name: 'local-playlist', params: { id: list.id } })">
        {{ list.name }} · {{ t('library.manage_imports') }}
        <span class="material-symbols-rounded">chevron_right</span>
      </button>
      <!-- 进行中分组：过滤后为空时整组折叠隐藏，避免下方列表位置跳变 -->
      <Transition name="lib-collapse">
      <div v-if="filteredActiveDownloads.length > 0" class="collapse-row">
      <div class="collapse-clip">
        <div class="subsection-label">
          <span class="material-symbols-rounded" style="font-size: 18px">downloading</span>
          <span>{{ t('download.active_tasks', { count: filteredActiveDownloads.length }) }}</span>
        </div>
        <TransitionGroup tag="div" name="lib-list" class="lib-list">
        <div
          v-for="task in filteredActiveDownloads"
          :key="'active-' + task.trackId"
          class="playlist-item active-download-item"
        >
          <div class="pl-icon">
            <span class="material-symbols-rounded filled" style="font-size: 22px">
              {{ task.status === 'resolving' ? 'network_node' : task.status === 'error' ? 'error' : task.status === 'cancelled' ? 'cancel' : 'downloading' }}
            </span>
          </div>
          <div class="pl-info">
            <div class="pl-name">{{ task.title }}</div>
            <div class="pl-count">{{ task.artist }} · {{ activeDownloadProgressText(task) }}</div>
            <div
              class="download-progress-bar"
              :class="{
                indeterminate: task.status === 'downloading' && !task.totalBytes,
                error: task.status === 'error',
                muted: task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'already_exists',
              }"
            >
              <div
                class="download-progress-fill"
                :style="{ width: `${Math.max(4, task.status === 'cancelled' || task.status === 'already_exists' ? 100 : task.progress ?? 0)}%` }"
              />
            </div>
          </div>
          <button
            class="pl-more danger"
            :disabled="task.status === 'cancelling' || task.status === 'cancelled' || task.status === 'error' || task.status === 'already_exists'"
            @click.stop="cancelActiveDownload(task.trackId)"
          >
            <span class="material-symbols-rounded" style="font-size: 20px">close</span>
          </button>
        </div>
        </TransitionGroup>
      </div>
      </div>
      </Transition>

      <div v-for="{ track, download } in offline" :key="track.audioUrl" class="playlist-item"
        v-bind="trackRowBindings(() => player.playListRow(offline.map(row => row.track), track, 'library:offline'))"
        @contextmenu.prevent.stop="download && openDlRowContextMenu($event, download)">
        <div class="pl-icon has-cover" v-if="track.coverUrl && !isLibraryCoverFailed('offline', track.id, track.coverUrl)">
          <img :src="toDisplayableLibraryCoverUrl(track.coverUrl)" referrerpolicy="no-referrer" loading="lazy"
            class="pl-cover-img" alt="" @error="markLibraryCoverFailed('offline', track.id, track.coverUrl)" />
        </div>
        <div class="pl-icon" v-else><span class="material-symbols-rounded filled">music_note</span></div>
        <div class="pl-info">
          <div class="pl-name">{{ track.title }}</div>
          <div class="pl-count">
            {{ track.artist }} · {{ formatTrackDuration(track.durationMs) }} ·
            {{ download ? platformLabel(download.source) + ' · ' + formatFileSize(download.fileSize) : t('library.local_files') }}
          </div>
        </div>
        <button v-if="download" class="pl-more" @click.stop="openDlContextMenu($event, download)">
          <span class="material-symbols-rounded">more_vert</span>
        </button>
        <button v-else class="pl-more" :title="t('download.open_folder')" @click.stop="revealDownloadFile({ filePath: track.audioUrl })">
          <span class="material-symbols-rounded">folder_open</span>
        </button>
      </div>
      <div v-if="!offline.length && !filteredActiveDownloads.length" class="empty-tab">
        <div class="empty-circle"><span class="material-symbols-rounded">download</span></div>
        <p class="empty-title">{{ tabQuery.trim() ? t('library.no_matching_offline') : t('library.offline_hint') }}</p>
      </div>
    </div>
    </Transition>

    <ContextMenu
      :open="dlContextMenu.show"
      :x="dlContextMenu.x"
      :y="dlContextMenu.y"
      :items="downloadMenuItems"
      @update:open="dlContextMenu.show = $event"
      @click="handleDownloadMenuClick"
    />

    <!-- 删除下载确认对话框 -->
    <M3Dialog
      v-model:open="showDlDeleteDialog"
      :title="t('download.delete_confirm')"
      icon="delete"
      :confirm-text="t('common.delete')"
      confirm-danger
      @confirm="confirmDlDelete"
    >
      <p class="dialog-msg">{{ t('library.delete_confirm_msg', { name: dlDeleteTarget?.title || '' }) }}</p>
    </M3Dialog>

    <!-- 通过链接添加歌单对话框 -->
    <M3Dialog
      v-model:open="showLinkImportDialog"
      :title="t('library.link_dialog_title')"
      icon="link"
      :confirm-text="detectedPlaylistLink?.kind === 'qq-playlist' ? t('library.import_to_my_playlists') : t('library.open_playlist')"
      :confirm-disabled="!detectedPlaylistLink || linkImportBusy"
      @confirm="submitLinkImport"
    >
      <M3Input
        v-model="linkImportInput"
        :placeholder="t('library.link_input_placeholder')"
        @enter="submitLinkImport"
      />
      <p class="dialog-msg" style="margin-top: 8px; opacity: 0.78">
        {{ detectedPlaylistLink ? t('library.link_detected', { label: playlistLinkLabel(detectedPlaylistLink) }) : (linkImportInput.trim() ? t('library.link_unrecognized') : t('library.link_helper_hint')) }}
      </p>
    </M3Dialog>

    <!-- 创建播放列表对话框 -->
    <M3Dialog
      v-model:open="showCreateDialog"
      :title="t('library.create_playlist')"
      icon="playlist_add"
      :confirm-text="t('library.create_playlist')"
      :confirm-disabled="!newPlaylistName.trim()"
      @confirm="confirmCreate"
    >
      <M3Input
        ref="inputRef"
        v-model="newPlaylistName"
        :placeholder="t('library.playlist_name_placeholder')"
        :maxlength="50"
        @enter="confirmCreate"
      />
    </M3Dialog>

    <ContextMenu
      :open="contextMenu.show"
      :x="contextMenu.x"
      :y="contextMenu.y"
      :items="playlistMenuItems"
      @update:open="contextMenu.show = $event"
      @click="handlePlaylistMenuClick"
    />

    <!-- 删除确认对话框 -->
    <M3Dialog
      v-model:open="showDeleteDialog"
      :title="t('library.delete_confirm_title')"
      icon="delete"
      :confirm-text="t('library.delete_playlist')"
      confirm-danger
      @confirm="confirmDelete"
    >
      <p class="dialog-msg">{{ t('library.delete_confirm_msg', { name: deleteTarget ? displayName(deleteTarget) : '' }) }}</p>
    </M3Dialog>

    <!-- 重命名对话框 -->
    <M3Dialog
      v-model:open="showRenameDialog"
      :title="t('library.rename_playlist')"
      icon="edit"
      :confirm-text="t('common.save')"
      :confirm-disabled="!renameValue.trim() || renameValue.trim() === renameTarget?.name"
      @confirm="confirmRename"
    >
      <M3Input
        ref="renameInputRef"
        v-model="renameValue"
        :placeholder="t('library.rename_placeholder')"
        :maxlength="50"
        @enter="confirmRename"
      />
    </M3Dialog>

    <!-- 批量删除歌单确认 -->
    <M3Dialog
      v-model:open="showBatchDeleteDialog"
      :title="t('library.delete_confirm_title')"
      icon="delete"
      :confirm-text="t('common.delete_selected')"
      confirm-danger
      @confirm="confirmDeleteSelected"
    >
      <p class="dialog-msg">{{ t('library.batch_delete_playlists_msg', { count: selectedPlaylists.size }) }}</p>
    </M3Dialog>
  </div>
</template>

<style scoped lang="scss">
.library-view { padding: clamp(22px, 3vh, 36px) var(--mov-side-pad) 48px; }

.lib-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-title {
  margin: 0;
  font: 600 var(--mov-page-title-size)/1.2 var(--mov-serif);
  letter-spacing: 0;
}

.header-action {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-high); }
}

/* M3 Filter Chips */
.tab-bar {
  display: flex;
  overflow-x: auto;
  gap: 8px;
  margin-bottom: 20px;
}

.tab-chip {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 16px;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  flex-shrink: 0;
  color: var(--md-on-surface-variant);
  background: transparent;
  border: 1px solid transparent;
  transition: all var(--duration-short) var(--ease-standard);

  &:hover:not(.active) {
    background: var(--md-surface-container);
  }

  &.active {
    background: var(--md-secondary-container);
    color: var(--md-on-secondary-container);
    font-weight: 600;
  }
}

/* 导入本地文件 */
.scan-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
  cursor: pointer;
  border-radius: var(--radius-md);
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container); }

  &.disabled {
    opacity: 0.6;
    cursor: progress;
    pointer-events: none;
  }
}

.scan-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.scan-sub {
  max-width: 100%;
  font-size: 11px;
  line-height: 1.2;
  color: var(--md-on-surface-variant);
  opacity: 0.75;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.scan-error {
  margin: 6px 12px 2px;
  font-size: 12px;
  color: var(--md-error);
}

.spinning {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* 播放列表 */
.playlist-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.subsection-label {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
}

.playlist-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  cursor: pointer;
  transform: translate3d(0, 0, 0);
  filter: blur(0) saturate(1);
  isolation: isolate;
  transition:
    filter 240ms cubic-bezier(0.2, 0, 0, 1),
    transform 180ms cubic-bezier(0.2, 0, 0, 1),
    background 180ms cubic-bezier(0.2, 0, 0, 1),
    box-shadow 180ms cubic-bezier(0.2, 0, 0, 1),
    opacity 220ms cubic-bezier(0.2, 0, 0, 1);
  will-change: transform;

  &:hover { background: var(--md-surface-container); }

  &.selected { background: color-mix(in srgb, var(--md-primary) 12%, transparent); }
}

.playlist-item > * {
  position: relative;
  z-index: 1;
}

/* 拖影毛玻璃层：常态透明，抬起后淡入（与歌单详情页歌曲拖拽同款） */
.playlist-item::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: 0;
  border-radius: inherit;
  pointer-events: none;
  opacity: 0;
  background: color-mix(in srgb, var(--md-surface-container-highest) 36%, transparent);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.38),
    inset 0 -1px 0 rgba(255, 255, 255, 0.12);
  backdrop-filter: blur(0) saturate(1);
  -webkit-backdrop-filter: blur(0) saturate(1);
  transition:
    opacity 180ms cubic-bezier(0.2, 0, 0, 1),
    background 180ms cubic-bezier(0.2, 0, 0, 1),
    backdrop-filter 180ms cubic-bezier(0.2, 0, 0, 1),
    -webkit-backdrop-filter 180ms cubic-bezier(0.2, 0, 0, 1);
}

/* 拖拽中的行：跟随指针平移并浮起 */
.playlist-item.dragging {
  z-index: 6;
  opacity: 0.96;
  transform: translate3d(0, var(--drag-offset, 0px), 0) scale(1.012);
  background: color-mix(in srgb, var(--md-surface-container-highest) 18%, transparent);
  box-shadow:
    0 18px 38px rgba(0, 0, 0, 0.18),
    0 4px 10px color-mix(in srgb, var(--md-primary) 10%, transparent);
  transition:
    background 180ms cubic-bezier(0.2, 0, 0, 1),
    box-shadow 180ms cubic-bezier(0.2, 0, 0, 1),
    opacity 180ms cubic-bezier(0.2, 0, 0, 1);
}

.playlist-item.dragging.glass-active::before {
  opacity: 1;
  background: color-mix(in srgb, var(--md-surface-container-highest) 34%, transparent);
  backdrop-filter: blur(28px) saturate(1.42);
  -webkit-backdrop-filter: blur(28px) saturate(1.42);
}

.playlist-item.drag-under-glass {
  filter: blur(0) saturate(1);
  opacity: 1;
  will-change: filter, opacity;
}

.playlist-item.drag-under-glass-active {
  filter: blur(2.8px) saturate(0.82);
  opacity: 0.72;
}

.playlist-item.landing {
  animation: pl-glass-shadow-release 320ms cubic-bezier(0.2, 0, 0, 1) both;
}

.playlist-item.landing::before {
  animation: pl-glass-release 320ms cubic-bezier(0.2, 0, 0, 1) both;
}

/* 目标行 ±5px 让路位移，靠基础 transform 过渡回弹 */
.playlist-item.drag-over-before {
  transform: translate3d(0, 5px, 0);
}

.playlist-item.drag-over-after {
  transform: translate3d(0, -5px, 0);
}

/* 单实例落点指示线：换目标时整体平移而非逐行显隐，杜绝闪烁 */
.drop-indicator {
  position: absolute;
  top: 0;
  left: 12px;
  right: 12px;
  z-index: 2;
  height: 3px;
  border-radius: var(--radius-full);
  background: color-mix(in srgb, var(--md-primary) 88%, white);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--md-primary) 12%, transparent);
  opacity: 0;
  pointer-events: none;
  transition:
    transform 170ms cubic-bezier(0.2, 0, 0, 1),
    opacity 120ms ease-out;

  &.visible {
    opacity: 1;
  }

  /* 隐藏转显示的首帧直接落位，只保留淡入 */
  &.snap {
    transition: opacity 120ms ease-out;
  }
}

@keyframes pl-glass-release {
  0% {
    opacity: 1;
    background: color-mix(in srgb, var(--md-surface-container-highest) 34%, transparent);
    backdrop-filter: blur(28px) saturate(1.42);
    -webkit-backdrop-filter: blur(28px) saturate(1.42);
  }
  100% {
    opacity: 0;
    background: color-mix(in srgb, var(--md-surface-container-highest) 16%, transparent);
    backdrop-filter: blur(0) saturate(1);
    -webkit-backdrop-filter: blur(0) saturate(1);
  }
}

@keyframes pl-glass-shadow-release {
  0% {
    box-shadow:
      0 18px 38px rgba(0, 0, 0, 0.18),
      0 4px 10px color-mix(in srgb, var(--md-primary) 10%, transparent);
  }
  100% {
    box-shadow: none;
  }
}

/* 多选：复选框 */
.pl-checkbox {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--md-primary);

  .material-symbols-rounded.filled { font-variation-settings: 'FILL' 1; }
}

/* 多选：排序摇杆（拖此手柄可排序，对齐 Android DragHandle） */
.pl-drag-handle {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-full);
  color: var(--md-on-surface-variant);
  opacity: 0.7;
  cursor: grab;
  touch-action: none;
  transition: background var(--duration-short), opacity var(--duration-short);

  &:hover { opacity: 1; background: var(--md-surface-container-high); }
  &:active { cursor: grabbing; }
}

/* 多选：底部操作栏 */
.multi-select-bar {
  position: sticky;
  bottom: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 8px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  /* 与歌单详情页选择工具条同一套毛玻璃配方，保持质感一致 */
  background: color-mix(in srgb, var(--md-surface-container-high) 70%, transparent);
  -webkit-backdrop-filter: blur(24px) saturate(1.5);
  backdrop-filter: blur(24px) saturate(1.5);
  border: 1px solid color-mix(in srgb, var(--md-outline-variant) 60%, transparent);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.08);
}

/* Linux WebKitGTK 无 backdrop-filter 时给不透明底色，避免列表穿透 */
@supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px))) {
  .multi-select-bar {
    background: var(--md-surface-container-high);
  }
}

.select-count {
  font-size: 13px;
  font-weight: 600;
  color: var(--md-on-surface);
}

.multi-select-action {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 16px;
  border: 0;
  border-radius: var(--radius-full);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background var(--duration-short), color var(--duration-short), opacity var(--duration-short);

  /* 删除按钮起把后续动作推到右侧 */
  &.push-right { margin-left: auto; }

  &.neutral {
    background: var(--md-surface-container-highest);
    color: var(--md-on-surface-variant);

    &:hover:not(:disabled) { background: var(--md-secondary-container); color: var(--md-on-secondary-container); }
  }

  &.ghost {
    background: transparent;
    color: var(--md-on-surface-variant);

    &:hover:not(:disabled) { background: var(--md-surface-container-highest); }
  }

  &.danger {
    background: color-mix(in srgb, var(--md-error) 14%, transparent);
    color: var(--md-error);

    &:hover:not(:disabled) { background: color-mix(in srgb, var(--md-error) 22%, transparent); }
  }

  &:disabled { opacity: 0.4; cursor: not-allowed; }
}

/* 媒体库头部操作按钮容器 */
.header-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.pl-icon {
  width: 48px;
  height: 48px;
  border-radius: var(--mov-radius-artwork, var(--radius-sm));
  background: var(--md-surface-container-high);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--md-on-surface-variant);

  &.create {
    background: var(--md-primary-container);
    color: var(--md-on-primary-container);
  }

  &.favorite {
    background: var(--md-tertiary-container);
    color: var(--md-on-tertiary-container);
  }

  &.local-files {
    background: var(--md-secondary-container);
    color: var(--md-on-secondary-container);
  }

  &.has-cover {
    overflow: hidden;
    background: var(--md-surface-container-highest);
  }
}

.pl-info { flex: 1; min-width: 0; }

.pl-name {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pl-count {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  margin-top: 2px;
}

/* 歌单封面图 */
.pl-cover-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: inherit;
}

.pl-more {
  width: 36px;
  height: 36px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  opacity: 0;
  transition: opacity var(--duration-short), background var(--duration-short);

  .playlist-item:hover & { opacity: 1; }
  &:hover { background: var(--md-surface-container-high); }

  &.danger {
    opacity: 1;
    color: var(--md-error);
  }
}

.active-download-item {
  cursor: default;
}

.download-progress-bar {
  position: relative;
  height: 6px;
  margin-top: 8px;
  border-radius: 999px;
  overflow: hidden;
  background: var(--md-surface-container-highest);
}

.download-progress-fill {
  height: 100%;
  min-width: 4px;
  border-radius: inherit;
  background: linear-gradient(90deg, var(--md-primary), color-mix(in srgb, var(--md-primary) 70%, white));
  transition: width 180ms ease;
}

.download-progress-bar.indeterminate .download-progress-fill {
  width: 36% !important;
  animation: download-indeterminate 1.2s ease-in-out infinite;
}

.download-progress-bar.error .download-progress-fill {
  background: var(--md-error);
}

.download-progress-bar.muted .download-progress-fill {
  background: var(--md-outline);
}

@keyframes download-indeterminate {
  0% {
    transform: translateX(-100%);
  }
  100% {
    transform: translateX(280%);
  }
}

/* 空状态 */
.empty-tab {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 80px 0;
}

.empty-circle {
  width: 80px;
  height: 80px;
  border-radius: var(--radius-full);
  background: var(--md-surface-container);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  margin-bottom: 20px;
  opacity: 0.5;
}

.empty-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
  margin-bottom: 4px;
}

.empty-desc {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  opacity: 0.5;
}

/* 对话框描述文本 */
.dialog-msg {
  font-size: 14px;
  color: var(--md-on-surface-variant);
  line-height: 1.5;
}

.search-actions {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 14px;
}
/* 各 tab 搜索栏 */
.tab-search {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 14px;
  border-radius: var(--radius-full);
  background: var(--md-surface-container-high);
  color: var(--md-on-surface-variant);

  input {
    flex: 1;
    min-width: 0;
    background: transparent;
    border: none;
    outline: none;
    font-size: 13px;
    font-family: inherit;
    color: var(--md-on-surface);

    &::placeholder { color: var(--md-on-surface-variant); opacity: 0.7; }
    &::-webkit-search-cancel-button { -webkit-appearance: none; }
  }
}

.tab-search-clear {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  flex-shrink: 0;
  border-radius: var(--radius-full);
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-highest); }
}

/* ---- 页面统一过渡 ----
   时长/曲线复用全局动效 token（global.scss）：进入 --ease-decelerate、
   离开 --ease-accelerate，与全局 fade 过渡的节奏一致 */

// 可折叠行：grid-template-rows 0fr↔1fr 实现内容自适应高度的展开收起
.collapse-row {
  display: grid;
  grid-template-rows: 1fr;
}

.collapse-clip {
  min-height: 0;
  overflow: hidden;
}

.lib-collapse-enter-active,
.lib-collapse-leave-active {
  transition:
    grid-template-rows 240ms var(--ease-standard),
    opacity 240ms var(--ease-standard);

  .collapse-clip > * { transition: transform 240ms var(--ease-standard); }
}

.lib-collapse-enter-from,
.lib-collapse-leave-to {
  grid-template-rows: 0fr;
  opacity: 0;

  .collapse-clip > * { transform: translateY(-6px); }
}

.lib-bar-enter-active,
.lib-bar-leave-active {
  transition:
    opacity 200ms var(--ease-standard),
    transform 200ms var(--ease-standard);
}
.lib-bar-enter-from,
.lib-bar-leave-to { opacity: 0; transform: translateY(12px); }

.lib-list {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.lib-list-enter-active {
  transition:
    opacity 200ms var(--ease-decelerate),
    transform 200ms var(--ease-decelerate);
}
.lib-list-leave-active {
  position: absolute;
  width: 100%;
  transition: opacity 120ms var(--ease-accelerate);
}
.lib-list-enter-from { opacity: 0; transform: translateY(6px); }
.lib-list-leave-to { opacity: 0; }
.lib-list-move { transition: transform var(--duration-medium) var(--ease-standard); }

// 拖拽释放后行归位的 FLIP move 过渡（拖拽中切到 lib-static 无动画 name，
// 避免 move 位移与指针跟随打架），参数对齐歌单详情页歌曲拖拽
.playlist-item.lib-list-move { transition: transform 300ms cubic-bezier(0.2, 0, 0, 1); }

@media (prefers-reduced-motion: reduce) {
  .lib-collapse-enter-active,
  .lib-collapse-leave-active,
  .lib-collapse-enter-active .collapse-clip > *,
  .lib-bar-enter-active,
  .lib-bar-leave-active,
  .lib-list-enter-active,
  .lib-list-leave-active,
  .lib-list-move,
  .playlist-item.lib-list-move { transition: none; }
}
</style>
