<script setup lang="ts">
import { qqKinds, useQqBrowser } from '@/composables/useQqBrowser'
import { sortItemsByPlayability } from '@/modules/search/aggregateRanking'
import { useTrackDownload } from '@/stores/trackDownload'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import { useBiliPartsActivation } from '@/composables/useBiliPartsActivation'
import { ref, computed, onActivated, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

defineOptions({ name: 'ExploreView' })

import { useI18n } from 'vue-i18n'
import { useSearchStore, type SearchResult } from '@/stores/search'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { AUTH_CHANGED_EVENT, useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import { useBiliRadarStore } from '@/stores/biliRadar'
import { useMovWorkspaceStore, type BiliMusicUpdateItem } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import {
  classicalRecordingCredit,
  classicalSearchDisplayText,
  classicalSearchSubtitleLine,
  titleWithWorkNumber,
} from '@/modules/classical/presentation'
import { displaySecondaryLine } from '@/modules/classical/displayNormalizer'
import { openExternalVideo } from '@/modules/sourceInspector/openOriginal'
import {
  isNeteaseTrack,
  loadNeteaseTrackAlbum,
  navigateToNeteaseAlbum,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovCoachHint from '@/components/mov/MovCoachHint.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { markPlaybackClickStart } from '@/utils/perfMetrics'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import {
  createContextMenuItem,
  type ContextMenuActionItem,
  type ContextMenuItem,
} from '@/utils/contextMenu'
import {
  getCachedBiliVideoPageCount,
  buildBiliPartTracks,
  registerBiliPagesObserver,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const route = useRoute()
const router = useRouter()
const { t, locale } = useI18n()
const searchStore = useSearchStore()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const toast = useToastStore()
const auth = useAuthStore()
const settings = useSettingsStore()
const radar = useBiliRadarStore()
const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)
const { pending, prepare, resolve: resolveParts, cancel: cancelActivation } = useBiliPartsActivation()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()
const forYouSectionRef = ref<HTMLElement | null>(null)
const radarBatchKey = computed(() =>
  radar.items.length ? `${radar.items.length}:${radar.items.map(item => item.bvid).join(',')}` : '',
)

watch(radarBatchKey, (next, prev) => {
  if (!prev || !next || next === prev || isSearching.value) return
  const scroller = document.getElementById('mov-content')
  const section = forYouSectionRef.value
  if (!scroller || !section || !section.isConnected) return
  const sectionTop = section.getBoundingClientRect().top - scroller.getBoundingClientRect().top + scroller.scrollTop
  if (scroller.scrollTop > sectionTop + 8) {
    scroller.scrollTo({ top: Math.max(0, sectionTop), behavior: 'smooth' })
  }
})

function radarItemToTrack(item: BiliMusicUpdateItem): TrackInfo {
  return {
    id: `bilibili:${item.bvid}`,
    title: item.title,
    artist: item.author || 'Bilibili',
    album: `Bilibili|0|${item.bvid}|${item.title}`,
    durationMs: item.durationMs,
    coverUrl: item.cover || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid: item.bvid, avid: item.aid },
  }
}

function playAllRadar() {
  if (!radar.items.length) return
  void player.playAll(radar.items.map(radarItemToTrack))
}

const biliPagesVersion = ref(0)
let unobserveBiliPages: (() => void) | null = null

onMounted(() => {
  if (settings.bilibiliEnabled && auth.bilibili.loggedIn) void radar.ensureLoaded()
  window.addEventListener(AUTH_CHANGED_EVENT, handleAuthChanged)
  unobserveBiliPages = registerBiliPagesObserver(() => {
    biliPagesVersion.value += 1
  })
})

onUnmounted(() => {
  window.removeEventListener(AUTH_CHANGED_EVENT, handleAuthChanged)
  unobserveBiliPages?.()
  unobserveBiliPages = null
})

onActivated(() => {
  if (settings.bilibiliEnabled && auth.bilibili.loggedIn) void radar.ensureLoaded()
})

function handleAuthChanged() {
  if (activeTab.value === 'aggregate' && searchQuery.value.trim() === searchStore.query && searchStore.query) {
    runSearch()
  }
}

watch(() => [auth.bilibili.loggedIn, settings.bilibiliEnabled] as const, ([loggedIn, biliEnabled]) => {
  if (loggedIn && biliEnabled) void radar.ensureLoaded()
})

type Provider = 'bilibili' | 'netease' | 'qq' | 'youtube'
type PlatformTab = 'aggregate' | Provider

const PROVIDERS: Provider[] = ['bilibili', 'netease', 'qq', 'youtube']
const enabledProviders = computed<Provider[]>(() =>
  PROVIDERS.filter(p => settings.isSourceEnabled(p)),
)
const effectiveSelectedSources = computed<Provider[]>(() => {
  const valid = selectedSources.value.filter(p => settings.isSourceEnabled(p))
  if (valid.length > 0) return valid
  return enabledProviders.value.length > 0 ? [enabledProviders.value[0]] : []
})
const AGG_SOURCES_KEY = 'mov:aggregate-sources'
const AGG_LAYOUT_KEY = 'mov:aggregate-layout-v1'
const SEARCH_HISTORY_KEY = 'mov:search-history-v1'

const aggregateLayout = ref<'unified' | 'grouped'>(
  (() => {
    try {
      return localStorage.getItem(AGG_LAYOUT_KEY) === 'grouped' ? 'grouped' : 'unified'
    } catch {
      return 'unified'
    }
  })(),
)
const showRestricted = ref(false)
watch(aggregateLayout, (v) => {
  try { localStorage.setItem(AGG_LAYOUT_KEY, v) } catch { /* ignore */ }
})

const selectedSources = ref<Provider[]>(['bilibili', 'netease'])
try {
  const saved = JSON.parse(localStorage.getItem(AGG_SOURCES_KEY) || 'null')
  if (Array.isArray(saved) && PROVIDERS.some(p => saved.includes(p))) {
    selectedSources.value = PROVIDERS.filter(p => saved.includes(p))
  }
} catch { /* defaults */ }

const searchHistory = ref<string[]>([])
try {
  const saved = JSON.parse(localStorage.getItem(SEARCH_HISTORY_KEY) || 'null')
  if (Array.isArray(saved)) {
    searchHistory.value = saved.filter((s): s is string => typeof s === 'string' && s.trim().length > 0).slice(0, 12)
  }
} catch { /* ignore */ }

const showSourcesModal = ref(false)
const searchQuery = ref(typeof route.query.q === 'string' ? route.query.q : '')
const isFocused = ref(false)

watch(() => route.query.q, (q) => {
  if (typeof q === 'string' && q.trim() && q !== searchQuery.value) {
    searchQuery.value = q
  }
})

const PLATFORM_KEYS: PlatformTab[] = ['aggregate', ...PROVIDERS]
const initialPlatform: PlatformTab = PLATFORM_KEYS.includes(String(route.query.platform) as PlatformTab)
  ? (String(route.query.platform) as PlatformTab)
  : 'aggregate'
const activeTab = ref<PlatformTab>(initialPlatform)
const {
  kind: qqKind,
  albums: qqAlbums,
  tracks: qqTracks,
  selected: qqSelected,
  isViewingSinger: qqIsSinger,
  singerTab: qqSingerTab,
  singerAlbums: qqSingerAlbums,
  loading: qqLoading,
  error: qqError,
  more: qqMore,
  open: openQq,
  openSinger: openQqSinger,
  setSingerTab: setQqSingerTab,
  load: loadQq,
  signingIn: qqSigningIn,
  signIn: signInQq,
} = useQqBrowser(activeTab, searchQuery)
function playQqCollection() {
  if (qqTracks.value.length) void player.playSourceList(qqTracks.value.map(searchResultToTrack), qqSelected.value ? 'qq:' + qqSelected.value.key : '')
}
const neteaseType = ref<'song' | 'album' | 'artist'>('song')
const albumMode = computed(() => activeTab.value === 'netease' && neteaseType.value === 'album')
const artistMode = computed(() => activeTab.value === 'netease' && neteaseType.value === 'artist')

function openNeteaseArtist(artist: { id: number; name: string; cover_url: string | null }) {
  void router.push({
    name: 'netease-artist',
    params: { id: String(artist.id) },
    query: { name: artist.name, ...(artist.cover_url ? { cover: artist.cover_url } : {}) },
  })
}

function openResultQqSinger(r: SearchResult) {
  const first = r.qq_singers?.[0]
  if (!first?.mid) return
  activeTab.value = 'qq'
  openQqSinger(first.mid, first.name)
}

const platformTabs = computed<Array<{ key: PlatformTab; label: string }>>(() => [
  { key: 'aggregate' as const, label: t('explore.tab_aggregate') },
  { key: 'bilibili' as const, label: t('source.bilibili_short') },
  { key: 'netease' as const, label: t('explore.netease_short') },
  { key: 'qq' as const, label: t('qq.source') },
  { key: 'youtube' as const, label: 'YouTube' },
].filter(tab => tab.key === 'aggregate' || settings.isSourceEnabled(tab.key)))

watch(enabledProviders, (next, prev) => {
  if (activeTab.value !== 'aggregate' && !next.includes(activeTab.value)) {
    activeTab.value = 'aggregate'
  }
  const prevSet = new Set(prev || [])
  for (const src of next) {
    if (!prevSet.has(src)) searchStore.resetSourceCooldown(src)
  }
})

// B 站多 P 弹窗
const showBiliPartsDialog = ref(false)
const dialogVideo = ref<SearchResult | null>(null)
const dialogSelectAll = ref(false)
const dialogInitialQuery = ref('')

// 聚合统一列表的滚动稳定性：用户已向下滚动时，后到平台的结果不强制跳动当前可视区
const displayedUnified = ref<SearchResult[]>([])
const hasDeferredUnifiedUpdate = ref(false)

function isScrollMovedDown(): boolean {
  const main = document.querySelector('.mov-main') as HTMLElement | null
  if (main && main.scrollTop > 120) return true
  return window.scrollY > 120
}

watch(
  () => searchStore.results,
  (next) => {
    if (activeTab.value !== 'aggregate' || aggregateLayout.value !== 'unified') {
      displayedUnified.value = next
      hasDeferredUnifiedUpdate.value = false
      return
    }
    if (next.length === 0 || displayedUnified.value.length === 0 || !isScrollMovedDown()) {
      displayedUnified.value = next
      hasDeferredUnifiedUpdate.value = false
    } else {
      hasDeferredUnifiedUpdate.value = true
    }
  },
)

function applyDeferredUnifiedUpdate() {
  displayedUnified.value = searchStore.results
  hasDeferredUnifiedUpdate.value = false
}

const isUnifiedAggregate = computed(() =>
  activeTab.value === 'aggregate' && aggregateLayout.value === 'unified',
)
const activeUnifiedItems = computed(() =>
  displayedUnified.value.length > 0 || hasDeferredUnifiedUpdate.value
    ? displayedUnified.value
    : searchStore.results,
)
const nonCooldownFailedSources = computed(() =>
  searchStore.failed.filter(src => !searchStore.cooldownSources.includes(src)),
)

function retryCooldownSource(src: string) {
  const q = searchQuery.value.trim()
  if (!q) return
  searchStore.resetSourceCooldown(src)
  void searchStore.search(q, 'aggregate', effectiveSelectedSources.value, [src])
}

function toggleSource(source: Provider) {
  const next = selectedSources.value.includes(source)
    ? selectedSources.value.filter(v => v !== source)
    : [...selectedSources.value, source]
  if (next.length) selectedSources.value = next
}

function recordSearchHistory(q: string) {
  const trimmed = q.trim()
  if (!trimmed) return
  const next = [trimmed, ...searchHistory.value.filter(item => item !== trimmed)].slice(0, 12)
  searchHistory.value = next
  try { localStorage.setItem(SEARCH_HISTORY_KEY, JSON.stringify(next)) } catch { /* ignore */ }
}

function clearSearchHistory() {
  searchHistory.value = []
  try { localStorage.removeItem(SEARCH_HISTORY_KEY) } catch { /* ignore */ }
}

function formatCount(value?: number | null): string {
  if (value === undefined || value === null || !Number.isFinite(value) || value < 0) return ''
  if (locale.value.startsWith('zh')) {
    if (value >= 100_000_000) return `${(value / 100_000_000).toFixed(1)}亿`
    if (value >= 10_000) return `${(value / 10_000).toFixed(1)}万`
    return String(value)
  }
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`
  if (value >= 1_000) return `${(value / 1_000).toFixed(1)}K`
  return String(value)
}

function platformLabel(source?: string): string {
  switch ((source || '').toLowerCase()) {
    case 'bilibili': return t('source.bilibili_short')
    case 'netease': return t('explore.netease_short')
    case 'youtube': return 'YouTube'
    case 'qq': return t('player.source_qq')
    default: return source || ''
  }
}

function searchResultToTrack(r: SearchResult): TrackInfo {
  const syncPayload: Record<string, unknown> = {}
  if (r.source === 'qq') {
    syncPayload.channelId = 'qq'
    syncPayload.audioId = r.id.replace(/^qq:/, '')
    if (r.album_id) syncPayload.albumId = r.album_id
  }
  if (r.source === 'netease' || r.id.startsWith('netease:')) {
    syncPayload.channelId = 'netease'
    const numericId = r.id.replace(/^netease:/, '')
    if (/^\d+$/.test(numericId)) syncPayload.audioId = numericId
    if (r.album_id && r.album_id > 0) syncPayload.albumId = r.album_id
    if (Array.isArray(r.artists_meta) && r.artists_meta.length > 0) {
      syncPayload.neteaseArtists = r.artists_meta
    }
    if (typeof r.fee === 'number' && Number.isFinite(r.fee)) {
      syncPayload.neteaseFee = r.fee
    }
  }
  return {
    id: r.id,
    title: r.title,
    artist: r.artist,
    album: r.album || '',
    durationMs: r.duration_ms,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: r.source,
    ...(Object.keys(syncPayload).length > 0 ? { syncPayload } : {}),
  }
}

function isNeteaseResult(r: SearchResult): boolean {
  return r.source === 'netease' || r.id.startsWith('netease:')
}

function openResultAlbum(r: SearchResult) {
  void openNeteaseTrackAlbum(searchResultToTrack(r), router, ws, toast)
}

function openResultArtist(r: SearchResult) {
  void openNeteaseTrackArtist(searchResultToTrack(r), router, ws, toast)
}

const resultMenu = ref<{ show: boolean; x: number; y: number; result: SearchResult | null }>({
  show: false,
  x: 0,
  y: 0,
  result: null,
})

function openResultContextMenu(e: MouseEvent, r: SearchResult) {
  cancelActivation()
  resultMenu.value = { show: true, x: e.clientX, y: e.clientY, result: r }
}

const resultMenuItems = computed<ContextMenuItem[]>(() => {
  const r = resultMenu.value.result
  if (!r) return []
  const track = searchResultToTrack(r)
  const items: ContextMenuItem[] = [
    createContextMenuItem(t('mov.action_play_now'), { id: 'play', icon: 'play_arrow' }),
    createContextMenuItem(t('mov.action_play_next'), { id: 'play-next', icon: 'queue_play_next' }),
    createContextMenuItem(t('mov.action_add_queue_end'), { id: 'queue-end', icon: 'queue_music' }),
    createContextMenuItem(t('mov.action_save_playlist'), { id: 'add-to-playlist', icon: 'playlist_add' }),
    ...trackDownload.menuItems(track),
  ]
  if (isNeteaseTrack(track)) {
    items.push(
      createContextMenuItem(t('explore.queue_full_album'), { id: 'queue-album', icon: 'queue_music' }),
      createContextMenuItem(t('source.viewAlbum'), { id: 'view-album', icon: 'album' }),
      createContextMenuItem(t('explore.view_musician'), { id: 'view-artist', icon: 'person' }),
    )
  } else if (r.source === 'qq' && r.qq_singers?.length) {
    items.push(createContextMenuItem(t('explore.view_musician_named', { name: r.qq_singers[0].name }), { id: 'view-qq-artist', icon: 'person' }))
  } else if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    if (knownPartCount(r)) {
      items.push(createContextMenuItem(t('explore.view_parts'), { id: 'view-parts', icon: 'view_list' }))
    }
    items.push(createContextMenuItem(t('mov.open_bili_video'), { id: 'open-external', icon: 'open_in_new' }))
  } else if (r.source === 'youtube' || r.id.startsWith('youtube:')) {
    items.push(createContextMenuItem(t('mov.open_youtube_video'), { id: 'open-external', icon: 'open_in_new' }))
  }
  return items
})

function handleResultMenuClick(item: ContextMenuActionItem) {
  const r = resultMenu.value.result
  resultMenu.value.show = false
  if (!r) return
  switch (item.id) {
    case 'download':
      void trackDownload.activate(searchResultToTrack(r))
      break
    case 'play':
      playResultDirect(r)
      break
    case 'queue-end':
      toast.show(player.addTracksToQueueEnd([searchResultToTrack(r)]) ? t('mov.toast_added_queue_end') : t('mov.toast_already_in_queue'))
      break
    case 'play-next':
      queueResultNext(r)
      break
    case 'add-to-playlist':
      void onAddToPlaylistClick(r)
      break
    case 'queue-album':
      void queueResultAlbum(r)
      break
    case 'view-album':
      openResultAlbum(r)
      break
    case 'view-artist':
      openResultArtist(r)
      break
    case 'view-qq-artist':
      openResultQqSinger(r)
      break
    case 'view-parts':
      openPartsForResult(r, true)
      break
    case 'open-external':
      openResultExternal(r)
      break
  }
}

// 对齐手机端 ClassicalSearchSongRow：规范化标题 + 作曲家/演奏者/录音资料/来源/专辑去重副标题
function searchRowDisplay(r: SearchResult) {
  const track = searchResultToTrack(r)
  const display = classical.displayForTrack(track)
  const title = titleWithWorkNumber(display, false) || classicalSearchDisplayText(r.title)
  const credit = classicalRecordingCredit(track)
  const performer = display.performer || credit.performer
  const composer = display.composer?.trim() && !title.toLowerCase().includes(display.composer.trim().toLowerCase())
    ? display.composer.trim()
    : null
  const secondary = displaySecondaryLine({ ...display, performer }, credit.uploader, false)
  const metaParts = [composer, secondary].filter((s): s is string => Boolean(s))
  const subtitle = classicalSearchSubtitleLine({
    title,
    rawTitle: display.rawTitle,
    metadata: metaParts.join(' · '),
    album: r.source === 'bilibili' ? null : (r.album && r.album.trim().toLowerCase() !== (performer || '').toLowerCase() ? r.album : null),
    provider: null,
    channel: credit.platform,
  })
  return { title, subtitle }
}

function knownPartCount(r: SearchResult): number | null {
  void biliPagesVersion.value
  if (r.source !== 'bilibili' && !r.id.startsWith('bilibili:')) return null
  const bvid = r.id.replace(/^bilibili:/, '')
  const count = getCachedBiliVideoPageCount(bvid)
  return count !== null && count > 1 ? count : null
}

function openPartsForResult(r: SearchResult, prefillQuery = false) {
  cancelActivation()
  dialogVideo.value = r
  dialogSelectAll.value = false
  dialogInitialQuery.value = prefillQuery ? searchQuery.value.trim() : ''
  showBiliPartsDialog.value = true
}

function toBiliThumb(url?: string | null, suffix = '@160w_160h_1c.webp'): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}${suffix}`
}

const isSearching = computed(() => searchQuery.value.trim().length > 0)

// 按来源分组结果（聚合搜索按返回先后顺序固定展示，后返回音源追加在下方，避免挤走指针下的条目）
const groupedResults = computed(() => {
  const map = new Map<string, SearchResult[]>()
  for (const r of activeTab.value === 'qq' ? qqTracks.value : [...searchStore.results, ...searchStore.restrictedResults]) {
    const key = (r.source || 'other').toLowerCase()
    const list = map.get(key)
    if (list) list.push(r)
    else map.set(key, [r])
  }
  const order = activeTab.value === 'aggregate'
    ? (searchStore.completedSources.length > 0 ? searchStore.completedSources : effectiveSelectedSources.value)
    : [activeTab.value]
  const groups: Array<{ source: string; label: string; items: SearchResult[] }> = []
  const orderGroup = (src: string, items: SearchResult[]) =>
    activeTab.value === 'aggregate' && (src === 'qq' || src === 'netease')
      ? sortItemsByPlayability(items, searchStore.entitlements)
      : items
  for (const src of order) {
    const items = map.get(src)
    if (items && items.length > 0) {
      groups.push({ source: src, label: platformLabel(src), items: orderGroup(src, items) })
      map.delete(src)
    }
  }
  for (const [src, items] of map.entries()) {
    if (items.length > 0) groups.push({ source: src, label: platformLabel(src), items: orderGroup(src, items) })
  }
  return groups
})

const searchTracks = computed(() => {
  if (isUnifiedAggregate.value) return activeUnifiedItems.value
  const restricted = new Set(searchStore.restrictedResults)
  return groupedResults.value.flatMap(group => group.items.filter(row => !restricted.has(row)))
})

const pendingSourceLabels = computed(() =>
  activeTab.value === 'qq' || albumMode.value || artistMode.value
    ? []
    : searchStore.pendingSources.map(platformLabel).filter(Boolean),
)

watch([searchQuery, activeTab, selectedSources, neteaseType], ([q], _, onCleanup) => {
  cancelActivation()
  showRestricted.value = false
  hasDeferredUnifiedUpdate.value = false
  displayedUnified.value = []
  searchStore.clear()
  const trimmed = q.trim()
  if (!trimmed) return
  const searchTimer = setTimeout(() => {
    recordSearchHistory(trimmed)
    runSearch()
  }, 240)
  onCleanup(() => clearTimeout(searchTimer))
}, { immediate: true })

watch(selectedSources, (sources) => {
  try { localStorage.setItem(AGG_SOURCES_KEY, JSON.stringify(sources)) } catch { /* ignore */ }
})

watch(() => route.query.platform, (platform) => {
  if (typeof platform === 'string' && PLATFORM_KEYS.includes(platform as PlatformTab)) {
    activeTab.value = platform as PlatformTab
  }
})

function runSearch() {
  if (activeTab.value === 'qq') return
  const q = searchQuery.value.trim()
  if (!q) return
  if (albumMode.value) {
    void searchStore.searchAlbums(q)
    return
  }
  if (artistMode.value) {
    void searchStore.searchArtists(q)
    return
  }
  void searchStore.search(q, activeTab.value, activeTab.value === 'aggregate' ? effectiveSelectedSources.value : undefined)
}

function attachSingleBiliPartCid(baseTrack: TrackInfo, bvid: string, pages: BiliVideoPageItem[]): TrackInfo {
  if (pages.length !== 1) return baseTrack
  const part = buildBiliPartTracks(bvid, baseTrack, pages)[0]
  return {
    ...baseTrack,
    album: part.album,
    durationMs: baseTrack.durationMs || part.durationMs,
    syncPayload: { ...baseTrack.syncPayload, ...part.syncPayload },
  }
}

async function onResultClick(r: SearchResult) {
  markPlaybackClickStart()
  cancelActivation()
  if (activeTab.value === 'qq' && qqSelected.value) {
    player.playListRow(qqTracks.value.map(searchResultToTrack), searchResultToTrack(r), 'qq:' + qqSelected.value.key)
    return
  }
  let track = searchResultToTrack(r)
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    const intent = player.claimManualPlaybackIntent()
    const bvid = r.id.replace(/^bilibili:/, '')
    const pages = await resolveParts(bvid)
    if (!pages || !player.isManualPlaybackIntentCurrent(intent)) return
    if (pages.length > 1) {
      dialogVideo.value = r
      dialogSelectAll.value = false
      dialogInitialQuery.value = searchQuery.value.trim()
      showBiliPartsDialog.value = true
      return
    }
    track = attachSingleBiliPartCid(track, bvid, pages)
  }
  void player.playSearchResult(track)
}

function playResultDirect(r: SearchResult) {
  markPlaybackClickStart()
  cancelActivation()
  void player.playSearchResult(searchResultToTrack(r))
}

async function queueResultAlbum(r: SearchResult) {
  const replaceGen = player.queueReplaceGeneration
  try {
    const songs = await loadNeteaseTrackAlbum(searchResultToTrack(r))
    if (player.queueReplaceGeneration !== replaceGen) return
    if (!songs.length) {
      toast.error(t('explore.album_not_found'))
      return
    }
    const added = player.addTracksToQueueEnd(songs)
    toast.show(added ? t('explore.added_tracks_count', { count: added }) : t('explore.album_already_queued'))
  } catch {
    toast.error(t('explore.album_load_failed'))
  }
}

function queueResultNext(r: SearchResult) {
  player.addToQueueNext(searchResultToTrack(r))
  toast.show(t('mov.toast_added_play_next'))
}

function openResultExternal(r: SearchResult) {
  void openExternalVideo(searchResultToTrack(r))
}

function onAddToPlaylistClick(r: SearchResult) {
  ws.openSaveDialog(searchResultToTrack(r))
}

function handleDialogPlayPart(page: BiliVideoPageItem, allPages?: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const r = dialogVideo.value
  const bvid = r.id.replace(/^bilibili:/, '')
  const isMultiPart = !allPages || allPages.length > 1
  player.playSearchResult({
    id: `bilibili:${bvid}`,
    title: isMultiPart ? (page.part.trim() || r.title) : r.title,
    artist: r.artist,
    album: `Bilibili|${page.cid}|${bvid}|${r.title}`,
    durationMs: (page.duration || 0) * 1000,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid, page: page.page, submissionTitle: r.title, subAudioId: String(page.cid) },
  })
}

function handleDialogPlayAll(allPages: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const r = dialogVideo.value
  const bvid = r.id.replace(/^bilibili:/, '')
  const baseTrack: TrackInfo = {
    id: `bilibili:${bvid}`,
    title: r.title,
    artist: r.artist,
    album: `Bilibili|0|${bvid}|${r.title}`,
    durationMs: r.duration_ms,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid },
  }
  const parts = buildBiliPartTracks(bvid, baseTrack, allPages)
  if (parts.length > 0) {
    void player.playAll(parts, parts[0].id, undefined, allPages[0]?.cid ?? null)
  } else {
    player.playSearchResult(searchResultToTrack(r))
  }
}

function handleDialogAddToPlaylist(chosenPages: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const r = dialogVideo.value
  const bvid = r.id.replace(/^bilibili:/, '')
  const baseTrack: TrackInfo = {
    id: `bilibili:${bvid}`,
    title: r.title,
    artist: r.artist,
    album: `Bilibili|0|${bvid}|${r.title}`,
    durationMs: r.duration_ms,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid },
  }
  const parts = buildBiliPartTracks(bvid, baseTrack, chosenPages)
  if (parts.length > 0) ws.openSaveDialog(parts)
}
</script>

<template>
  <div class="mov-explore">
    <h1 class="explore-title">{{ t('mov.nav_explore') }}</h1>
    <MovCoachHint
      hint-key="explore_aggregate_v1"
      :text="t('explore.coach_bilingual_search')"
    />

    <!-- 搜索栏 -->
    <div class="search-bar" :class="{ focused: isFocused }">
      <MovIcon name="search" :size="18" />
      <input
        v-model="searchQuery"
        type="text"
        :placeholder="albumMode ? t('explore.search_album_placeholder') : t('explore.search_all_placeholder')"
        data-shortcut-search
        @focus="isFocused = true"
        @blur="isFocused = false"
      />
      <button v-if="searchQuery" class="clear-btn" :title="t('common.clear')" @click="searchQuery = ''; searchStore.clear()">
        <MovIcon name="close" :size="16" />
      </button>
    </div>

    <!-- 平台切换栏 + 右侧聚合来源配置 -->
    <div class="platforms">
      <div class="platform-pills">
        <button
          v-for="tab in platformTabs"
          :key="tab.key"
          class="plat-btn"
          :class="{ on: activeTab === tab.key }"
          @click="activeTab = tab.key"
        >
          <MovIcon v-if="tab.key === 'aggregate'" name="grid" :size="14" />
          <MovSourceMark v-else :source="tab.key" :size="15" colored />
          <span>{{ tab.label }}</span>
        </button>
      </div>
      <div v-if="activeTab === 'netease'" class="platform-pills" role="group" :aria-label="t('explore.netease_type_aria')">
        <button class="plat-btn" :class="{ on: neteaseType === 'song' }" :aria-pressed="neteaseType === 'song'" @click="neteaseType = 'song'">
          {{ t('qq.song') }}
        </button>
        <button class="plat-btn" :class="{ on: albumMode }" :aria-pressed="albumMode" @click="neteaseType = 'album'">
          <MovIcon name="album" :size="15" />{{ t('qq.album') }}
        </button>
        <button class="plat-btn" :class="{ on: artistMode }" :aria-pressed="artistMode" @click="neteaseType = 'artist'">
          <MovIcon name="artist" :size="15" />{{ t('qq.singer') }}
        </button>
      </div>
      <div v-else-if="activeTab === 'qq'" class="platform-pills">
        <button v-for="k in qqKinds.filter(item => item !== 'mine')" :key="k" class="plat-btn" :class="{ on: k === qqKind }"
          :aria-pressed="k === qqKind" @click="qqKind = k">{{ t('qq.' + k) }}</button>
      </div>
      <div v-else class="aggregate-controls">
        <div v-if="activeTab === 'aggregate'" class="layout-toggle" role="group" :aria-label="t('explore.aggregate_layout_aria')">
          <button
            type="button"
            class="plat-btn"
            :class="{ on: aggregateLayout === 'unified' }"
            @click="aggregateLayout = 'unified'"
          >{{ t('explore.layout_unified') }}</button>
          <button
            type="button"
            class="plat-btn"
            :class="{ on: aggregateLayout === 'grouped' }"
            @click="aggregateLayout = 'grouped'"
          >{{ t('explore.layout_grouped') }}</button>
        </div>
        <button class="sources-btn" @click="showSourcesModal = true">
          <MovIcon name="filter" :size="15" />
          <span>{{ t('explore.aggregate_sources_btn', { sources: effectiveSelectedSources.map(platformLabel).join(' · ') }) }}</span>
        </button>
      </div>
    </div>

    <div v-if="isSearching && !qqSelected && !albumMode && !artistMode && searchTracks.length" class="group-head">
      <button class="plat-btn" type="button" @click="player.playAll(searchTracks.map(searchResultToTrack))">
        {{ t('explore.play_all_n', { count: searchTracks.length }) }}
      </button>
    </div>

    <!-- 暂时无法连接的音源（轻量退避提示，不弹窗） -->
    <div v-if="isSearching && activeTab === 'aggregate' && searchStore.cooldownSources.length > 0" class="partial-banner subtle" role="status">
      <span v-for="src in searchStore.cooldownSources" :key="src" class="cooldown-item">
        {{ t('explore.source_unavailable', { source: platformLabel(src) }) }}
        <button class="retry-btn" @click="retryCooldownSource(src)">{{ t('settings.retry') }}</button>
      </span>
    </div>

    <!-- 部分来源失败提示 -->
    <div v-if="isSearching && nonCooldownFailedSources.length > 0" class="partial-banner" role="status">
      <span>{{ t('explore.partial_failed', { sources: nonCooldownFailedSources.map(platformLabel).join(' / ') }) }}</span>
      <button class="retry-btn" @click="runSearch">{{ t('settings.retry') }}</button>
    </div>

    <!-- 古典多语言扩展检索提示 -->
    <div v-if="isSearching && searchStore.expandedQueries.length > 1" class="expanded-hint">
      <span>{{ t('explore.expanded_queries_label') }}</span>
      <span v-for="q in searchStore.expandedQueries.slice(1)" :key="q" class="expanded-chip">{{ q }}</span>
    </div>

    <template v-if="activeTab === 'qq'">
      <div v-if="qqSelected" class="group-head">
        <button class="retry-btn" @click="openQq(null)">{{ t('qq.back') }}</button>
        <h2>{{ qqSelected.title }}</h2>
        <span v-if="!qqIsSinger">{{ qqSelected.year || qqTracks[0]?.year?.slice(0, 4) }}</span>
        <div v-if="qqIsSinger" class="platform-pills">
          <button class="plat-btn" :class="{ on: qqSingerTab === 'songs' }" @click="setQqSingerTab('songs')">{{ t('qq.song') }}</button>
          <button class="plat-btn" :class="{ on: qqSingerTab === 'albums' }" @click="setQqSingerTab('albums')">{{ t('qq.album') }}</button>
        </div>
        <button v-if="!qqIsSinger || qqSingerTab === 'songs'" class="plat-btn on" :disabled="!qqTracks.length" @click="playQqCollection">{{ t('qq.all') }}</button>
      </div>
      <div v-if="qqError" class="partial-banner" role="status">
        <template v-if="qqError === 'expired' || qqError === 'invalid'">
          {{ t(qqError === 'expired' && qqKind === 'mine' ? 'qq.mineLogin' : 'qq.' + qqError) }}
          <button class="retry-btn" :disabled="qqSigningIn" @click="signInQq">{{ t(qqSigningIn ? 'qq.waiting' : 'qq.login') }}</button>
        </template>
        <template v-else>
          {{ t('qq.' + qqError) }} <button class="retry-btn" @click="loadQq">{{ t('qq.retry') }}</button>
        </template>
      </div>
      <div v-if="qqLoading" class="group-head" role="status">{{ t('qq.loading') }}</div>
    </template>
    <section v-if="activeTab === 'qq' && qqIsSinger && qqSingerTab === 'albums'" class="result-group">
      <div class="group-list">
        <button v-for="a in qqSingerAlbums" :key="a.key" class="result-row album-row" @click="openQq(a)">
          <span class="result-cover"><BilibiliCoverImage :src="a.cover_url" loading="lazy" /></span>
          <span class="result-info">
            <span class="result-title mov-trunc">{{ a.title }}</span>
            <span class="result-meta mov-trunc">{{ [a.year, a.artist].filter(Boolean).join(' · ') }}</span>
          </span>
          <span class="result-dur">{{ a.count || '' }}</span>
          <MovIcon name="right" :size="15" />
        </button>
      </div>
      <div v-if="qqMore && !qqError" class="group-more">
        <button class="retry-btn" :disabled="qqLoading" @click="loadQq">{{ t('qq.more') }}</button>
      </div>
      <div v-if="!qqSingerAlbums.length && !qqLoading && !qqError" class="state-box">
        {{ t('qq.empty') }}
      </div>
    </section>
    <section v-else-if="activeTab === 'qq' && (isSearching || qqKind === 'mine') && !qqSelected && qqKind !== 'song'" class="result-group">
      <div class="group-list">
        <button v-for="a in qqAlbums" :key="a.key" class="result-row album-row" @click="openQq(a)">
          <span class="result-cover" :class="{ 'artist-avatar': qqKind === 'singer' }">
            <BilibiliCoverImage :src="a.cover_url" loading="lazy">
              <MovIcon :name="qqKind === 'singer' ? 'artist' : 'album'" :size="18" />
            </BilibiliCoverImage>
          </span>
          <span class="result-info">
            <span class="result-title mov-trunc">{{ a.title }}</span>
            <span class="result-meta mov-trunc">{{ [a.year, a.artist].filter(Boolean).join(' · ') }}</span>
          </span>
          <span class="result-dur">{{ a.count || '' }}</span>
          <MovIcon name="right" :size="15" />
        </button>
      </div>
      <div v-if="qqMore && !qqError" class="group-more">
        <button class="retry-btn" :disabled="qqLoading" @click="loadQq">{{ t('qq.more') }}</button>
      </div>
      <div v-if="!qqAlbums.length && !qqLoading && !qqError" class="state-box">
        {{ t(isSearching || qqKind === 'mine' ? 'qq.empty' : 'qq.hint') }}
      </div>
    </section>
    <div v-else-if="activeTab === 'qq' && (isSearching || qqSelected || qqKind === 'mine') && !qqTracks.length" class="state-box">
      <span v-if="!qqLoading && !qqError">{{ t(isSearching || qqSelected ? 'qq.empty' : 'qq.hint') }}</span>
    </div>

    <!-- 搜索中（已有先返回音源结果时直接展示结果，不再整页遮挡） -->
    <div v-else-if="searchStore.isSearching && (albumMode || artistMode || groupedResults.length === 0)" class="state-box">
      <p>{{ t('explore.searching_catalog') }}</p>
    </div>

    <section v-else-if="artistMode && searchStore.artists.length" class="result-group">
      <div class="group-head">
        <MovSourceMark source="netease" :size="17" colored />
        <h2>{{ t('explore.netease_artists_heading') }}</h2>
        <span class="group-count" aria-live="polite">{{ t('explore.loaded_artists_count', { count: searchStore.artists.length }) }}</span>
      </div>
      <div class="group-list">
        <button
          v-for="artist in searchStore.artists"
          :key="artist.id"
          class="result-row album-row"
          @click="openNeteaseArtist(artist)"
        >
          <span class="result-cover artist-avatar">
            <BilibiliCoverImage :src="artist.cover_url" loading="lazy">
              <MovIcon name="artist" :size="18" />
            </BilibiliCoverImage>
          </span>
          <span class="result-info">
            <span class="result-title mov-trunc" :title="artist.name">{{ artist.name }}</span>
            <span class="result-meta mov-trunc" :title="artist.alias">
              {{ [artist.alias, artist.album_size ? t('explore.album_count_short', { count: artist.album_size }) : '', artist.music_size ? t('mov.track_count_short', { count: artist.music_size }) : ''].filter(Boolean).join(' · ') }}
            </span>
          </span>
          <span class="result-dur" />
          <MovIcon name="right" :size="15" />
        </button>
      </div>
      <div v-if="searchStore.artistNext !== null" class="group-more">
        <span v-if="searchStore.artistLoadState === 'error'" role="status">{{ t('explore.load_failed_retry') }}</span>
        <button class="retry-btn" :disabled="searchStore.artistLoadState === 'loading'" @click="searchStore.loadMoreArtists()">
          <template v-if="searchStore.artistLoadState === 'loading'">{{ t('qq.loading') }}</template>
          <template v-else-if="searchStore.artistLoadState === 'error'">{{ t('settings.retry') }}</template>
          <template v-else>{{ t('explore.load_more_artists') }}</template>
        </button>
      </div>
    </section>

    <section v-else-if="albumMode && searchStore.albums.length" class="result-group">
      <div class="group-head">
        <MovSourceMark source="netease" :size="17" colored />
        <h2>{{ t('explore.netease_albums_heading') }}</h2>
        <span class="group-count" aria-live="polite">{{ t('explore.loaded_albums_count', { count: searchStore.albums.length }) }}</span>
      </div>
      <div class="group-list">
        <button
          v-for="album in searchStore.albums"
          :key="album.id"
          class="result-row album-row"
          @click="navigateToNeteaseAlbum(album.id, router, ws)"
        >
          <span class="result-cover">
            <BilibiliCoverImage :src="album.cover_url" loading="lazy">
              <MovIcon name="album" :size="18" />
            </BilibiliCoverImage>
          </span>
          <span class="result-info">
            <span class="result-title mov-trunc" :title="album.name">{{ album.name }}</span>
            <span class="result-meta mov-trunc" :title="album.artist">
              {{ [album.year, album.artist].filter(Boolean).join(' · ') }}
            </span>
          </span>
          <span class="result-dur">{{ album.track_count ? t('mov.track_count_short', { count: album.track_count }) : '' }}</span>
          <MovIcon name="right" :size="15" />
        </button>
      </div>
      <div v-if="searchStore.albumNext !== null" class="group-more">
        <span v-if="searchStore.albumLoadState === 'error'" role="status">{{ t('explore.load_failed_retry') }}</span>
        <button class="retry-btn" :disabled="searchStore.albumLoadState === 'loading'" @click="searchStore.loadMoreAlbums()">
          <template v-if="searchStore.albumLoadState === 'loading'">{{ t('qq.loading') }}</template>
          <template v-else-if="searchStore.albumLoadState === 'error'">{{ t('settings.retry') }}</template>
          <template v-else>{{ t('explore.load_more_albums') }}</template>
        </button>
      </div>
    </section>

    <!-- 统一跨平台聚合排序列表 -->
    <div v-else-if="isSearching && isUnifiedAggregate && (activeUnifiedItems.length > 0 || searchStore.restrictedResults.length > 0)" class="result-groups">
      <div v-if="hasDeferredUnifiedUpdate" class="deferred-update-bar">
        <button type="button" class="retry-btn" @click="applyDeferredUnifiedUpdate">
          {{ t('explore.deferred_update_btn') }}
        </button>
      </div>
      <section v-if="activeUnifiedItems.length > 0" class="result-group">
        <div class="group-list">
          <div
            v-for="(r, index) in activeUnifiedItems"
            :key="`${r.source}:${r.id}:${index}`"
            class="result-row"
            v-bind="trackRowBindings(() => onResultClick(r))"
            @pointerdown.left="prepare(r.id.startsWith('bilibili:') ? r.id.replace(/^bilibili:/, '') : null)"
            @contextmenu.prevent="openResultContextMenu($event, r)"
          >
            <div class="result-cover">
              <BilibiliCoverImage v-if="r.cover_url" :src="toBiliThumb(r.cover_url)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark :source="r.source" badge />
            </div>

            <div class="result-info">
              <div class="result-title-line">
                <span class="result-title mov-trunc" :title="r.title">{{ searchRowDisplay(r).title }}</span>
                <NeteaseVipBadge v-if="isNeteaseResult(r)" :fee="r.fee" />
                <NeteaseVipBadge v-else-if="r.source === 'qq' && r.fee === 1" qq-vip />
                <span v-else-if="r.source === 'qq' && r.fee" class="expanded-chip">{{ t('qq.restricted') }}</span>
              </div>
              <div class="result-meta mov-trunc">
                <span>{{ searchRowDisplay(r).subtitle || r.artist }}</span>
                <button
                  v-if="knownPartCount(r)"
                  type="button"
                  class="parts-count-btn"
                  @dblclick.stop
                  :title="t('explore.view_parts_with_query')"
                  @click.stop="openPartsForResult(r, true)"
                >
                  <span>{{ `${knownPartCount(r)} P` }}</span>
                  <MovIcon name="down" :size="12" />
                </button>
              </div>
            </div>

            <div class="result-dur">{{ formatDuration(r.duration_ms) }}</div>

            <MovRowMenu :busy="!!pending && r.id === 'bilibili:' + pending"
              @open="openResultContextMenu($event, r)" />
          </div>
        </div>
      </section>

      <!-- 默认折叠的受限 / 无权完整播放结果 -->
      <section v-if="searchStore.restrictedResults.length > 0" class="restricted-section">
        <button
          type="button"
          class="restricted-toggle"
          @click="showRestricted = !showRestricted"
        >
          <span>{{ t('explore.restricted_count', { count: searchStore.restrictedResults.length }) }}</span>
          <MovIcon :name="showRestricted ? 'up' : 'down'" :size="14" />
        </button>
        <div v-if="showRestricted" class="group-list restricted-list">
          <div
            v-for="(r, index) in searchStore.restrictedResults"
            :key="`res:${r.source}:${r.id}:${index}`"
            class="result-row restricted-row"
            v-bind="trackRowBindings(() => onResultClick(r))"
            @contextmenu.prevent="openResultContextMenu($event, r)"
          >
            <div class="result-cover">
              <BilibiliCoverImage v-if="r.cover_url" :src="toBiliThumb(r.cover_url)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark :source="r.source" badge />
            </div>
            <div class="result-info">
              <div class="result-title-line">
                <span class="result-title mov-trunc" :title="r.title">{{ searchRowDisplay(r).title }}</span>
                <NeteaseVipBadge v-if="isNeteaseResult(r)" :fee="r.fee" />
                <NeteaseVipBadge v-else-if="r.source === 'qq' && r.fee === 1" qq-vip />
                <span v-else-if="r.source === 'qq' && r.fee" class="expanded-chip">{{ t('qq.restricted') }}</span>
              </div>
              <div class="result-meta mov-trunc">
                <span>{{ searchRowDisplay(r).subtitle || r.artist }}</span>
              </div>
            </div>
            <div class="result-dur">{{ formatDuration(r.duration_ms) }}</div>
            <MovRowMenu @open="openResultContextMenu($event, r)" />
          </div>
        </div>
      </section>

      <div v-if="searchStore.isSearching && pendingSourceLabels.length > 0" class="state-box" style="padding: 18px 0">
        <p>{{ t('explore.loading_sources', { sources: pendingSourceLabels.join(' / ') }) }}</p>
      </div>
    </div>

    <!-- 分组搜索结果 -->
    <div v-else-if="(isSearching || qqSelected) && groupedResults.length > 0" class="result-groups">
      <section v-for="group in groupedResults" :key="group.source" class="result-group">
        <div class="group-head">
          <MovSourceMark :source="group.source" :size="17" colored />
          <h2>{{ group.label }}</h2>
          <span class="group-count" aria-live="polite">
            {{ group.source === 'bilibili' && searchStore.biliNext ? t('explore.loaded_results_count', { count: group.items.length }) : t('explore.results_count', { count: group.items.length }) }}
          </span>
        </div>

        <div class="group-list">
          <div
            v-for="(r, index) in group.items"
            :key="`${r.source}:${r.id}:${index}`"
            class="result-row"
            v-bind="trackRowBindings(() => onResultClick(r))"
            @pointerdown.left="prepare(r.id.startsWith('bilibili:') ? r.id.replace(/^bilibili:/, '') : null)"
            @contextmenu.prevent="openResultContextMenu($event, r)"
          >
            <div class="result-cover">
              <BilibiliCoverImage v-if="r.cover_url" :src="toBiliThumb(r.cover_url)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark :source="r.source" badge />
            </div>

            <div class="result-info">
              <div class="result-title-line">
                <span class="result-title mov-trunc" :title="r.title">{{ searchRowDisplay(r).title }}</span>
                <NeteaseVipBadge v-if="isNeteaseResult(r)" :fee="r.fee" />
                <NeteaseVipBadge v-else-if="r.source === 'qq' && r.fee === 1" qq-vip />
                <span v-else-if="r.source === 'qq' && r.fee" class="expanded-chip">{{ t('qq.restricted') }}</span>
              </div>
              <div class="result-meta mov-trunc">
                <span v-if="qqSelected && qqKind === 'album'">{{ t('qq.disc') }} {{ r.disc }} · {{ r.number || index + 1 }} · </span>
                <span>{{ searchRowDisplay(r).subtitle || r.artist }}</span>
                <span v-if="r.play_count !== undefined && r.play_count !== null && r.play_count >= 0">
                  {{ t('explore.plays_meta', { count: formatCount(r.play_count) }) }}
                </span>
                <button
                  v-if="knownPartCount(r)"
                  type="button"
                  class="parts-count-btn" @dblclick.stop
                  :title="t('explore.view_parts_with_query')"
                  @click.stop="openPartsForResult(r, true)"
                >
                  <span>{{ `${knownPartCount(r)} P` }}</span>
                  <MovIcon name="down" :size="12" />
                </button>
              </div>
            </div>

            <div class="result-dur">{{ formatDuration(r.duration_ms) }}</div>

            <MovRowMenu :busy="!!pending && r.id === 'bilibili:' + pending"
              @open="openResultContextMenu($event, r)" />

          </div>
        </div>
        <div v-if="activeTab === 'qq' && (!qqSelected || (qqIsSinger && qqSingerTab === 'songs')) && qqMore && !qqError" class="group-more">
          <button class="retry-btn" :disabled="qqLoading" @click="loadQq">{{ t('qq.more') }}</button>
        </div>
        <div v-if="group.source === 'bilibili' && searchStore.biliNext" class="group-more">
          <span v-if="searchStore.biliLoadState === 'error'" role="status">{{ t('explore.load_failed_retry') }}</span>
          <button
            type="button"
            class="retry-btn"
            :disabled="searchStore.biliLoadState === 'loading'"
            @click="searchStore.loadMoreBili()"
          >
            <template v-if="searchStore.biliLoadState === 'loading'">{{ t('qq.loading') }}</template>
            <template v-else-if="searchStore.biliLoadState === 'error'">{{ t('settings.retry') }}</template>
            <template v-else>{{ t('explore.load_more_bili') }}</template>
          </button>
        </div>
      </section>
      <div v-if="searchStore.isSearching && pendingSourceLabels.length > 0" class="state-box" style="padding: 18px 0">
        <p>{{ t('explore.loading_sources', { sources: pendingSourceLabels.join(' / ') }) }}</p>
      </div>
    </div>

    <!-- 无搜索结果 -->
    <div v-else-if="isSearching && searchStore.results.length === 0" class="state-box">
      <p v-if="albumMode && !searchStore.failed.length && searchStore.query">{{ t('explore.no_albums_found') }}</p>
      <p v-else-if="artistMode && !searchStore.failed.length && searchStore.query">{{ t('explore.no_artists_found') }}</p>
      <p v-else-if="!albumMode && !artistMode">{{ t('explore.empty_desc') }}</p>
    </div>

    <!-- 未输入搜索词：搜索历史 + 为你推荐 -->
    <div v-else class="explore-idle">
      <section v-if="searchHistory.length > 0" class="history-section">
        <div class="history-head">
          <h2>{{ t('explore.recent_searches') }}</h2>
          <button class="clear-history" @click="clearSearchHistory">{{ t('common.clear') }}</button>
        </div>
        <div class="history-chips">
          <button
            v-for="item in searchHistory.slice(0, 10)"
            :key="item"
            class="history-chip"
            @click="searchQuery = item"
          >
            {{ item }}
          </button>
        </div>
      </section>

      <section v-if="settings.bilibiliEnabled" ref="forYouSectionRef" class="for-you-section">
        <div class="for-you-head">
          <div class="for-you-head-main">
            <h2>{{ t('explore.for_you') }}</h2>
            <span
              v-if="auth.bilibili.loggedIn && !radar.expired && radar.items.length > 0 && radar.message"
              class="for-you-status"
              :class="{ error: radar.failed }"
              role="status"
            >
              {{ radar.message }}
            </span>
          </div>
          <div v-if="auth.bilibili.loggedIn && !radar.expired" class="for-you-ops">
            <button
              v-if="radar.items.length > 0"
              type="button"
              class="for-you-btn"
              @click="playAllRadar"
            >
              {{ t('feed.play_all') }}
            </button>
            <button
              type="button"
              class="for-you-btn"
              :disabled="radar.loading"
              @click="radar.refresh()"
            >
              <MovIcon name="refresh" :size="14" :class="{ 'is-spinning': radar.loading }" />
              <span>{{ radar.loading ? t('feed.filtering') : (radar.failed ? t('settings.retry') : t('feed.another_batch')) }}</span>
            </button>
          </div>
        </div>

        <MovCoachHint
          hint-key="explore_for_you_v1"
          :active="settings.bilibiliEnabled && !isSearching && !qqSelected"
          :text="t('feed.radar_coach')"
        />

        <div v-if="!auth.bilibili.loggedIn" class="for-you-empty">
          <p>{{ t('explore.for_you_login_prompt') }}</p>
          <button type="button" class="for-you-btn accent" @click="router.push({ name: 'settings' })">{{ t('home.go_account_settings') }}</button>
        </div>

        <div v-else-if="radar.expired" class="for-you-empty">
          <p>{{ radar.message || t('explore.for_you_expired') }}</p>
          <button type="button" class="for-you-btn accent" @click="router.push({ name: 'settings' })">{{ t('home.go_relogin') }}</button>
        </div>

        <div v-else-if="radar.loading && radar.items.length === 0" class="for-you-empty">
          <p>{{ t('explore.for_you_loading') }}</p>
        </div>

        <div v-else-if="radar.items.length === 0" class="for-you-empty">
          <p>{{ radar.message || t('explore.for_you_empty') }}</p>
          <button type="button" class="for-you-btn" :disabled="radar.loading" @click="radar.refresh()">
            {{ radar.failed ? t('settings.retry') : t('feed.another_batch') }}
          </button>
        </div>

        <div v-else class="for-you-batch">
          <div class="for-you-grid">
            <div
              v-for="item in radar.items"
              :key="item.bvid"
              class="for-you-card"
              v-bind="trackRowBindings(() => recordingActions?.activate(radarItemToTrack(item)))"
              @pointerdown.left="recordingActions?.prepare(item.bvid)"
              @contextmenu.prevent="recordingActions?.openMenu($event, radarItemToTrack(item))"
            >
              <div class="for-you-thumb">
                <BilibiliCoverImage v-if="item.cover" :src="toBiliThumb(item.cover, '@480w_300h_1c.webp')" loading="lazy">
                  <MovIcon name="equal" :size="20" />
                </BilibiliCoverImage>
                <MovIcon v-else name="equal" :size="20" />
                <span v-if="item.durationMs > 0" class="for-you-dur">{{ formatDuration(item.durationMs) }}</span>
              </div>
              <div class="for-you-title mov-cut2" :title="item.title">{{ item.title }}</div>
              <div v-if="item.author" class="for-you-author mov-trunc">{{ item.author }}</div>
            </div>
          </div>
          <div v-if="auth.bilibili.loggedIn && !radar.expired" class="for-you-foot">
            <button
              type="button"
              class="for-you-btn"
              :disabled="radar.loading"
              @click="radar.refresh()"
            >
              <MovIcon name="refresh" :size="14" :class="{ 'is-spinning': radar.loading }" />
              <span>{{ radar.loading ? t('feed.filtering') : (radar.failed ? t('settings.retry') : t('feed.another_batch')) }}</span>
            </button>
          </div>
        </div>
      </section>
    </div>

    <MovRecordingActions ref="recordingActions" />

    <!-- 聚合来源弹窗 -->
    <Teleport to="body">
      <div v-if="showSourcesModal" class="mov-modal-backdrop" @click.self="showSourcesModal = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>{{ t('explore.aggregate_sources_title') }}</h3>
            <button class="mov-modal-close" @click="showSourcesModal = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="source-checks">
            <label v-for="p in enabledProviders" :key="p" class="source-check-row">
              <input
                type="checkbox"
                :checked="effectiveSelectedSources.includes(p)"
                :disabled="effectiveSelectedSources.length === 1 && effectiveSelectedSources[0] === p"
                @change="toggleSource(p)"
              />
              <MovSourceMark :source="p" :size="16" colored />
              <span>{{ platformLabel(p) }}</span>
            </label>
          </div>
        </div>
      </div>
    </Teleport>

    <BiliPartsDialog
      v-model:open="showBiliPartsDialog"
      :video="dialogVideo"
      :initial-select-all="dialogSelectAll"
      :initial-query="dialogInitialQuery"
      @play-part="handleDialogPlayPart"
      @play-all="handleDialogPlayAll"
      @add-to-playlist="handleDialogAddToPlaylist"
    />

    <ContextMenu
      :open="resultMenu.show"
      :x="resultMenu.x"
      :y="resultMenu.y"
      :items="resultMenuItems"
      @update:open="resultMenu.show = $event"
      @click="handleResultMenuClick"
    />
  </div>
</template>

<style scoped lang="scss">
.mov-explore {
  padding: clamp(22px, 3vh, 36px) var(--mov-side-pad) 48px;
  max-width: 1120px;
}

.explore-title {
  margin: 0 0 18px;
  font: 600 var(--mov-page-title-size)/1.2 var(--mov-serif);
  color: var(--mov-text);
}

.search-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 0 14px;
  border-radius: var(--mov-radius-control);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  color: var(--mov-sub);
  transition: border-color 0.15s;

  &.focused {
    border-color: color-mix(in srgb, var(--mov-gold) 55%, transparent);
    color: var(--mov-gold);
  }

  input {
    flex: 1;
    min-width: 0;
    border: 0;
    background: none;
    outline: none;
    color: var(--mov-text);
    font-size: 14px;

    &::placeholder { color: var(--mov-sub); }
  }
}

.clear-btn {
  width: 28px;
  height: 28px;
  border-radius: var(--mov-radius-control);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: none;
  border: 0;
  color: var(--mov-sub);
  cursor: pointer;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }
}

.platforms {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin: 14px 0 22px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--mov-line);
}

.platform-pills {
  display: flex;
  align-items: center;
  gap: 6px;
}

.plat-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 14px;
  border-radius: var(--mov-radius-control);
  border: 1px solid transparent;
  background: transparent;
  color: var(--mov-sub);
  font-size: 13.5px;
  cursor: pointer;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }

  &.on {
    background: var(--mov-tint);
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    color: var(--mov-gold);
    font-weight: 500;
  }
}

.sources-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 11px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-sub);
  font-size: 12.5px;
  cursor: pointer;

  &:hover {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    color: var(--mov-gold);
  }
}

.expanded-hint {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 14px;
  font-size: 12px;
  color: var(--mov-sub);
}

.expanded-chip {
  padding: 2px 8px;
  border-radius: var(--mov-radius-pill);
  background: var(--mov-tint);
  border: 1px solid color-mix(in srgb, var(--mov-gold) 28%, transparent);
  color: var(--mov-gold);
  font-size: 11.5px;
}

.partial-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 14px;
  margin-bottom: 18px;
  border-radius: var(--mov-radius-card);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  font-size: 13px;
  color: var(--mov-low);
}

.retry-btn {
  padding: 4px 12px;
  border-radius: var(--mov-radius-control);
  border: 1px solid color-mix(in srgb, var(--mov-gold) 42%, transparent);
  background: var(--mov-tint);
  color: var(--mov-gold);
  font-size: 12.5px;
  cursor: pointer;

  &:hover {
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
  }
}

.state-box {
  padding: 56px 20px;
  text-align: center;
  color: var(--mov-sub);
  font-size: 14px;
}

.result-groups {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.group-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--mov-line);
  color: var(--mov-gold);

  h2 {
    margin: 0;
    font: 600 var(--mov-section-title-size)/1.2 var(--mov-serif);
    color: var(--mov-text);
  }
}

.group-count {
  font-size: 12px;
  color: var(--mov-sub);
}

.group-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.group-more {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding-top: 12px;
  color: var(--mov-sub);
  font-size: 13px;

  button:disabled {
    cursor: wait;
    opacity: 0.65;
  }
}

.result-row {
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 48px minmax(0, 1fr) 58px auto;
  align-items: center;
  gap: 14px;
  padding: 8px 10px;
  border-radius: var(--mov-radius-row);
  cursor: pointer;
  transition: background 0.14s;

  &:hover {
    background: var(--mov-hover);
  }
}

.album-row {
  border: 0;
  background: transparent;
  text-align: left;
  color: var(--mov-sub);

  .result-title, .result-meta { display: block; }
}

.parts-count-btn {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  margin-left: 8px;
  padding: 1px 6px;
  border-radius: var(--mov-radius-pill);
  border: 1px solid var(--mov-line);
  background: transparent;
  color: var(--mov-low);
  font-size: 11px;
  line-height: 1.45;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  vertical-align: middle;

  &:hover {
    background: var(--mov-tint);
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    color: var(--mov-gold);
  }
}

.result-cover {
  position: relative;
  width: 48px;
  height: 48px;
  border-radius: var(--mov-radius-artwork);
  overflow: hidden;
  background: var(--mov-surface);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);

  &.artist-avatar {
    border-radius: 50%;
  }

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.result-info {
  min-width: 0;
}

.result-title-line {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.result-title {
  font-size: var(--mov-row-title-size);
  font-weight: 500;
  color: var(--mov-text);
}

.result-meta {
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  margin-top: 3px;
}

.result-dur {
  text-align: right;
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.explore-idle {
  display: flex;
  flex-direction: column;
  gap: 24px;
  padding-top: 8px;
}

.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;

  h2 {
    margin: 0;
    font: 600 var(--mov-section-title-size)/1.2 var(--mov-serif);
    color: var(--mov-text);
  }
}

.clear-history {
  background: none;
  border: 0;
  font-size: 12.5px;
  color: var(--mov-sub);
  cursor: pointer;

  &:hover { color: var(--mov-gold); }
}

.history-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.history-chip {
  height: 30px;
  padding: 0 12px;
  border-radius: var(--mov-radius-pill);
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 13px;
  cursor: pointer;

  &:hover {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);
  }
}

.for-you-section {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.for-you-head {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px 12px;
  flex-wrap: wrap;
  margin: 0 -4px;
  padding: 12px 4px 10px;
  background: var(--mov-base);
  border-bottom: 1px solid var(--mov-line);

  h2 {
    margin: 0;
    font: 600 var(--mov-section-title-size)/1.2 var(--mov-serif);
    color: var(--mov-text);
  }
}

.for-you-head-main {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 12px;
  min-width: 0;
}

.for-you-status {
  font-size: 12.5px;
  color: var(--mov-sub);

  &.error {
    color: var(--md-error);
  }
}

.for-you-ops {
  display: flex;
  align-items: center;
  gap: 8px;
}

.for-you-batch {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.for-you-foot {
  display: flex;
  justify-content: center;
  padding-top: 2px;
}

.is-spinning {
  animation: for-you-spin 0.9s linear infinite;
}

@keyframes for-you-spin {
  to { transform: rotate(360deg); }
}

.for-you-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 11px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color 0.14s, color 0.14s, background 0.14s;

  &:hover:not(:disabled) {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);
  }

  &.accent {
    border-color: color-mix(in srgb, var(--mov-gold) 42%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);

    &:hover:not(:disabled) {
      background: var(--mov-gold);
      color: var(--mov-gold-ink);
    }
  }

  &:disabled {
    opacity: 0.55;
    cursor: default;
  }
}

.for-you-empty {
  padding: 36px 20px;
  border-radius: var(--mov-radius-card);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  text-align: center;
  color: var(--mov-sub);
  font-size: 13.5px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;

  p {
    margin: 0;
    line-height: 1.5;
  }
}

.for-you-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(205px, 1fr));
  gap: 18px 16px;
}

.for-you-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  cursor: pointer;

  &:focus { outline: none; background: transparent; }
  &:focus-visible .for-you-thumb { outline: 2px solid var(--mov-gold); outline-offset: 2px; }

  &:hover {
    .for-you-thumb {
      border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
      transform: translateY(-2px);
    }
    .for-you-title {
      color: var(--mov-gold);
    }
  }
}

.for-you-thumb {
  position: relative;
  width: 100%;
  aspect-ratio: 16 / 10;
  border-radius: var(--mov-radius-artwork);
  overflow: hidden;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);
  transition: transform 0.16s, border-color 0.16s;

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.for-you-dur {
  position: absolute;
  right: 6px;
  bottom: 6px;
  padding: 1px 6px;
  border-radius: var(--mov-radius-badge);
  background: rgba(0, 0, 0, 0.72);
  color: #fff;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 1.45;
}

.for-you-title {
  font-size: var(--mov-row-title-size);
  font-weight: 500;
  line-height: 1.38;
  color: var(--mov-text);
  transition: color 0.14s;
}

.for-you-author {
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  margin-top: -3px;
}

.source-checks {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.source-check-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-base);
  color: var(--mov-low);
  font-size: 14px;
  cursor: pointer;

  input {
    accent-color: var(--mov-gold);
    width: 16px;
    height: 16px;
  }
}

.aggregate-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.layout-toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.partial-banner.subtle {
  opacity: 0.88;
}

.cooldown-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-right: 12px;
}

.deferred-update-bar {
  display: flex;
  justify-content: center;
  margin-bottom: 10px;
}

.restricted-section {
  margin-top: 16px;
  border-top: 1px solid var(--mov-line);
  padding-top: 10px;
}

.restricted-toggle {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border: 1px solid var(--mov-line);
  border-radius: var(--mov-radius-row);
  background: var(--mov-surface);
  color: var(--mov-sub);
  font-size: 13px;
  cursor: pointer;

  &:hover {
    color: var(--mov-text);
    border-color: color-mix(in srgb, var(--mov-gold) 36%, transparent);
  }
}

.restricted-list {
  margin-top: 8px;
}

.restricted-row {
  opacity: 0.72;
}
</style>
