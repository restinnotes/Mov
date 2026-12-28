<script setup lang="ts">
import { qqKinds, useQqBrowser } from '@/composables/useQqBrowser'
import { useTrackDownload } from '@/stores/trackDownload'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import { useBiliPartsActivation } from '@/composables/useBiliPartsActivation'
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

defineOptions({ name: 'ExploreView' })

import { useI18n } from 'vue-i18n'
import { useSearchStore, type SearchResult } from '@/stores/search'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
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
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const searchStore = useSearchStore()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const toast = useToastStore()
const { pending, prepare, resolve: resolveParts, cancel: cancelActivation } = useBiliPartsActivation()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()

type Provider = 'bilibili' | 'netease' | 'qq' | 'youtube'
type PlatformTab = 'aggregate' | Provider

const PROVIDERS: Provider[] = ['bilibili', 'netease', 'qq', 'youtube']
const AGG_SOURCES_KEY = 'mov:aggregate-sources'
const SEARCH_HISTORY_KEY = 'mov:search-history-v1'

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
const { kind: qqKind, albums: qqAlbums, tracks: qqTracks, selected: qqSelected, loading: qqLoading,
  error: qqError, more: qqMore, open: openQq, load: loadQq, signingIn: qqSigningIn,
  signIn: signInQq } = useQqBrowser(activeTab, searchQuery)
function playQqCollection() {
  if (qqTracks.value.length) void player.playAll(qqTracks.value.map(searchResultToTrack), qqTracks.value[0].id)
}
const neteaseType = ref<'song' | 'album'>('song')
const albumMode = computed(() => activeTab.value === 'netease' && neteaseType.value === 'album')

const platformTabs: Array<{ key: PlatformTab; label: string }> = [
  { key: 'aggregate', label: '聚合' },
  { key: 'bilibili', label: 'B 站' },
  { key: 'netease', label: '网易云' },
  { key: 'qq', label: t('qq.source') },
  { key: 'youtube', label: 'YouTube' },
]

// B 站多 P 弹窗
const showBiliPartsDialog = ref(false)
const dialogVideo = ref<SearchResult | null>(null)
const dialogSelectAll = ref(false)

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
  if (value >= 100_000_000) return `${(value / 100_000_000).toFixed(1)}亿`
  if (value >= 10_000) return `${(value / 10_000).toFixed(1)}万`
  return String(value)
}

function platformLabel(source?: string): string {
  switch ((source || '').toLowerCase()) {
    case 'bilibili': return 'B 站'
    case 'netease': return '网易云'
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
    createContextMenuItem('立即播放', { id: 'play', icon: 'play_arrow' }),
    createContextMenuItem('下一首播放', { id: 'play-next', icon: 'queue_play_next' }),
    createContextMenuItem('收藏到歌单', { id: 'add-to-playlist', icon: 'playlist_add' }),
    ...trackDownload.menuItems(track),
  ]
  if (isNeteaseTrack(track)) {
    items.push(
      createContextMenuItem('整张专辑加入播放队列', { id: 'queue-album', icon: 'queue_music' }),
      createContextMenuItem('查看专辑', { id: 'view-album', icon: 'album' }),
      createContextMenuItem('查看歌手', { id: 'view-artist', icon: 'person' }),
    )
  } else if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    items.push(createContextMenuItem('打开 B 站原视频', { id: 'open-external', icon: 'open_in_new' }))
  } else if (r.source === 'youtube' || r.id.startsWith('youtube:')) {
    items.push(createContextMenuItem('打开 YouTube 原视频', { id: 'open-external', icon: 'open_in_new' }))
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
  if (r.source !== 'bilibili' && !r.id.startsWith('bilibili:')) return null
  const bvid = r.id.replace(/^bilibili:/, '')
  const count = getCachedBiliVideoPageCount(bvid)
  return count !== null && count > 1 ? count : null
}

function openPartsForResult(r: SearchResult) {
  cancelActivation()
  dialogVideo.value = r
  dialogSelectAll.value = false
  showBiliPartsDialog.value = true
}

function toBiliThumb(url?: string | null): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}@160w_160h_1c.webp`
}

const isSearching = computed(() => searchQuery.value.trim().length > 0)

// 按来源分组结果（严格对齐 Mov-desktop.html：每个来源独立分组块 + 计数）
const groupedResults = computed(() => {
  const map = new Map<string, SearchResult[]>()
  for (const r of activeTab.value === 'qq' ? qqTracks.value : searchStore.results) {
    const key = (r.source || 'other').toLowerCase()
    const list = map.get(key)
    if (list) list.push(r)
    else map.set(key, [r])
  }
  const order = activeTab.value === 'aggregate'
    ? selectedSources.value
    : [activeTab.value]
  const groups: Array<{ source: string; label: string; items: SearchResult[] }> = []
  for (const src of order) {
    const items = map.get(src)
    if (items && items.length > 0) {
      groups.push({ source: src, label: platformLabel(src), items })
      map.delete(src)
    }
  }
  for (const [src, items] of map.entries()) {
    if (items.length > 0) groups.push({ source: src, label: platformLabel(src), items })
  }
  return groups
})

watch([searchQuery, activeTab, selectedSources, neteaseType], ([q], _, onCleanup) => {
  cancelActivation()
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
  void searchStore.search(q, activeTab.value, activeTab.value === 'aggregate' ? selectedSources.value : undefined)
}

async function onResultClick(r: SearchResult) {
  cancelActivation()
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    const bvid = r.id.replace(/^bilibili:/, '')
    const pages = await resolveParts(bvid)
    if (!pages) return
    if (pages.length > 1) {
      dialogVideo.value = r
      dialogSelectAll.value = false
      showBiliPartsDialog.value = true
      return
    }
  }
  void player.playSearchResult(searchResultToTrack(r))
}

function playResultDirect(r: SearchResult) {
  cancelActivation()
  void player.playSearchResult(searchResultToTrack(r))
}

async function queueResultAlbum(r: SearchResult) {
  try {
    const songs = await loadNeteaseTrackAlbum(searchResultToTrack(r))
    if (!songs.length) {
      toast.error('未找到这首歌所在的专辑')
      return
    }
    const added = player.addTracksToQueueEnd(songs)
    toast.show(added ? `已加入 ${added} 首` : '专辑曲目已在队列中')
  } catch {
    toast.error('专辑读取失败，请重试')
  }
}

function queueResultNext(r: SearchResult) {
  player.addToQueueNext(searchResultToTrack(r))
  toast.show('已加入下一首播放')
}

function openResultExternal(r: SearchResult) {
  void openExternalVideo(searchResultToTrack(r))
}

async function onAddToPlaylistClick(r: SearchResult) {
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    const bvid = r.id.replace(/^bilibili:/, '')
    const pages = await resolveParts(bvid)
    if (!pages) return
    if (pages.length > 1) {
      dialogVideo.value = r
      dialogSelectAll.value = true
      showBiliPartsDialog.value = true
      return
    }
  }
  ws.openSaveDialog(searchResultToTrack(r))
}

function handleDialogPlayPart(page: BiliVideoPageItem) {
  if (!dialogVideo.value) return
  const r = dialogVideo.value
  const bvid = r.id.replace(/^bilibili:/, '')
  player.playPreservingQueue({
    id: `bilibili:${bvid}`,
    title: page.part.trim() || r.title,
    artist: r.artist,
    album: `Bilibili|${page.cid}|${bvid}|${r.title}`,
    durationMs: (page.duration || 0) * 1000,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid, page: page.page, subAudioId: String(page.cid) },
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
    void player.play(searchResultToTrack(r))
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
    <h1 class="explore-title">探索</h1>

    <!-- 搜索栏 -->
    <div class="search-bar" :class="{ focused: isFocused }">
      <MovIcon name="search" :size="18" />
      <input
        v-model="searchQuery"
        type="text"
        :placeholder="albumMode ? '搜索网易云专辑、作品或演奏者' : '搜索作品、作曲家、演奏者或分 P'"
        data-shortcut-search
        @focus="isFocused = true"
        @blur="isFocused = false"
      />
      <button v-if="searchQuery" class="clear-btn" title="清空" @click="searchQuery = ''; searchStore.clear()">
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
      <div v-if="activeTab === 'netease'" class="platform-pills" role="group" aria-label="网易云搜索类型">
        <button class="plat-btn" :class="{ on: !albumMode }" :aria-pressed="!albumMode" @click="neteaseType = 'song'">
          单曲
        </button>
        <button class="plat-btn" :class="{ on: albumMode }" :aria-pressed="albumMode" @click="neteaseType = 'album'">
          <MovIcon name="album" :size="15" />专辑
        </button>
      </div>
      <div v-else-if="activeTab === 'qq'" class="platform-pills">
        <button v-for="k in qqKinds" :key="k" class="plat-btn" :class="{ on: k === qqKind }"
          :aria-pressed="k === qqKind" @click="qqKind = k">{{ t('qq.' + k) }}</button>
      </div>
      <button v-else class="sources-btn" @click="showSourcesModal = true">
        <MovIcon name="filter" :size="15" />
        <span>聚合来源 ({{ selectedSources.map(platformLabel).join(' · ') }})</span>
      </button>
    </div>

    <!-- 部分来源失败提示 -->
    <div v-if="isSearching && searchStore.failed.length > 0" class="partial-banner" role="status">
      <span>暂未取得 {{ searchStore.failed.map(platformLabel).join('、') }} 的结果</span>
      <button class="retry-btn" @click="runSearch">重试</button>
    </div>

    <!-- 古典多语言扩展检索提示 -->
    <div v-if="isSearching && searchStore.expandedQueries.length > 1" class="expanded-hint">
      <span>已同步扩展检索：</span>
      <span v-for="q in searchStore.expandedQueries.slice(1)" :key="q" class="expanded-chip">{{ q }}</span>
    </div>

    <template v-if="activeTab === 'qq'">
      <div v-if="qqSelected" class="group-head">
        <button class="retry-btn" @click="openQq(null)">{{ t('qq.back') }}</button>
        <h2>{{ qqSelected.title }}</h2>
        <span>{{ qqSelected.year || qqTracks[0]?.year?.slice(0, 4) }}</span>
        <button class="plat-btn on" :disabled="!qqTracks.length" @click="playQqCollection">{{ t('qq.all') }}</button>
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
    <section v-if="activeTab === 'qq' && !qqSelected && qqKind !== 'song'" class="result-group">
      <div class="group-list">
        <button v-for="a in qqAlbums" :key="a.key" class="result-row album-row" @click="openQq(a)">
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
      <div v-if="!qqAlbums.length && !qqLoading && !qqError" class="state-box">
        {{ t(isSearching || qqKind === 'mine' ? 'qq.empty' : 'qq.hint') }}
      </div>
    </section>
    <div v-else-if="activeTab === 'qq' && !qqTracks.length" class="state-box">
      <span v-if="!qqLoading && !qqError">{{ t(isSearching || qqSelected ? 'qq.empty' : 'qq.hint') }}</span>
    </div>

    <!-- 搜索中 -->
    <div v-else-if="searchStore.isSearching" class="state-box">
      <p>正在检索曲库…</p>
    </div>

    <section v-else-if="albumMode && searchStore.albums.length" class="result-group">
      <div class="group-head">
        <MovSourceMark source="netease" :size="17" colored />
        <h2>网易云专辑</h2>
        <span class="group-count" aria-live="polite">已加载 {{ searchStore.albums.length }} 张专辑</span>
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
          <span class="result-dur">{{ album.track_count ? album.track_count + ' 首' : '' }}</span>
          <MovIcon name="right" :size="15" />
        </button>
      </div>
      <div v-if="searchStore.albumNext !== null" class="group-more">
        <span v-if="searchStore.albumLoadState === 'error'" role="status">加载失败，请稍后重试</span>
        <button class="retry-btn" :disabled="searchStore.albumLoadState === 'loading'" @click="searchStore.loadMoreAlbums()">
          <template v-if="searchStore.albumLoadState === 'loading'">正在加载…</template>
          <template v-else-if="searchStore.albumLoadState === 'error'">重试</template>
          <template v-else>加载更多专辑</template>
        </button>
      </div>
    </section>

    <!-- 分组搜索结果 -->
    <div v-else-if="(isSearching || qqSelected) && groupedResults.length > 0" class="result-groups">
      <section v-for="group in groupedResults" :key="group.source" class="result-group">
        <div class="group-head">
          <MovSourceMark :source="group.source" :size="17" colored />
          <h2>{{ group.label }}</h2>
          <span class="group-count" aria-live="polite">
            {{ group.source === 'bilibili' && searchStore.biliNext ? '已加载 ' : '' }}{{ group.items.length }} 条结果
          </span>
        </div>

        <div class="group-list">
          <div
            v-for="(r, index) in group.items"
            :key="`${r.source}:${r.id}:${index}`"
            class="result-row"
            tabindex="0"
            @pointerdown.left="prepare(r.id.startsWith('bilibili:') ? r.id.replace(/^bilibili:/, '') : null)"
            @dblclick="onResultClick(r)"
            @keydown.enter.self.prevent="onResultClick(r)"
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
                  · {{ formatCount(r.play_count) }} 播放
                </span>
                <button
                  v-if="knownPartCount(r)"
                  type="button"
                  class="parts-count-btn" @dblclick.stop
                  title="查看分 P 列表"
                  @click.stop="openPartsForResult(r)"
                >
                  <span>{{ knownPartCount(r) }} P</span>
                  <MovIcon name="down" :size="12" />
                </button>
              </div>
            </div>

            <div class="result-dur">{{ formatDuration(r.duration_ms) }}</div>

            <MovRowMenu :busy="!!pending && r.id === 'bilibili:' + pending"
              @open="openResultContextMenu($event, r)" />

          </div>
        </div>
        <div v-if="activeTab === 'qq' && !qqSelected && qqMore && !qqError" class="group-more">
          <button class="retry-btn" :disabled="qqLoading" @click="loadQq">{{ t('qq.more') }}</button>
        </div>
        <div v-if="group.source === 'bilibili' && searchStore.biliNext" class="group-more">
          <span v-if="searchStore.biliLoadState === 'error'" role="status">加载失败，请稍后重试</span>
          <button
            type="button"
            class="retry-btn"
            :disabled="searchStore.biliLoadState === 'loading'"
            @click="searchStore.loadMoreBili()"
          >
            <template v-if="searchStore.biliLoadState === 'loading'">正在加载…</template>
            <template v-else-if="searchStore.biliLoadState === 'error'">重试</template>
            <template v-else>加载更多 B 站结果</template>
          </button>
        </div>
      </section>
    </div>

    <!-- 无搜索结果 -->
    <div v-else-if="isSearching && searchStore.results.length === 0" class="state-box">
      <p v-if="albumMode && !searchStore.failed.length && searchStore.query">没有找到相关专辑</p>
      <p v-else-if="!albumMode">{{ t('explore.empty_desc') }}</p>
    </div>

    <!-- 未输入搜索词：搜索历史与简洁提示 -->
    <div v-else class="explore-idle">
      <section v-if="searchHistory.length > 0" class="history-section">
        <div class="history-head">
          <h2>搜索历史</h2>
          <button class="clear-history" @click="clearSearchHistory">清空</button>
        </div>
        <div class="history-chips">
          <button
            v-for="item in searchHistory"
            :key="item"
            class="history-chip"
            @click="searchQuery = item"
          >
            {{ item }}
          </button>
        </div>
      </section>
    </div>

    <!-- 聚合来源弹窗 -->
    <Teleport to="body">
      <div v-if="showSourcesModal" class="mov-modal-backdrop" @click.self="showSourcesModal = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>聚合搜索来源</h3>
            <button class="mov-modal-close" @click="showSourcesModal = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="source-checks">
            <label v-for="p in PROVIDERS" :key="p" class="source-check-row">
              <input
                type="checkbox"
                :checked="selectedSources.includes(p)"
                :disabled="selectedSources.length === 1 && selectedSources[0] === p"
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
  font: 600 clamp(24px, 2.2vw, 32px)/1.18 var(--mov-serif);
  color: var(--mov-text);
}

.search-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 0 14px;
  border-radius: 9px;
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
  border-radius: 6px;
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
  border-radius: 7px;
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
  border-radius: 7px;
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
  border-radius: 999px;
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
  border-radius: 8px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  font-size: 13px;
  color: var(--mov-low);
}

.retry-btn {
  padding: 4px 12px;
  border-radius: 6px;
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
    font: 600 17px/1.2 var(--mov-serif);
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
  user-select: none;
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 48px minmax(0, 1fr) 58px auto;
  align-items: center;
  gap: 14px;
  padding: 8px 10px;
  border-radius: 7px;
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
  border-radius: 999px;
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
  border-radius: 6px;
  overflow: hidden;
  background: var(--mov-surface);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);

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
  font-size: 14px;
  font-weight: 500;
  color: var(--mov-text);
}

.result-meta {
  font-size: 12.5px;
  color: var(--mov-sub);
  margin-top: 3px;
}

.result-dur {
  text-align: right;
  font-size: 12.5px;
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
    font: 600 16px/1.2 var(--mov-serif);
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
  border-radius: 999px;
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
  border-radius: 7px;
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
</style>
