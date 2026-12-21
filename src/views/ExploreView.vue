<script setup lang="ts">
import { ref, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'

defineOptions({ name: 'ExploreView' })
import { useI18n } from 'vue-i18n'
import { useSearchStore } from '@/stores/search'
import { usePlayerStore } from '@/stores/player'
import { useAuthStore } from '@/stores/auth'
import { useRecommendStore, type PlaylistInfo } from '@/stores/recommend'
import { useSettingsStore } from '@/stores/settings'
import { invoke } from '@tauri-apps/api/core'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import {
  fetchBiliVideoPages,
  buildBiliPartTracks,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import type { TrackInfo } from '@/stores/player'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'
import { ClassicalLowPower } from '@/classical'

const router = useRouter()
const route = useRoute()
const { t } = useI18n()
const searchStore = useSearchStore()
const player = usePlayerStore()
const auth = useAuthStore()
const recommend = useRecommendStore()
const settings = useSettingsStore()

const showBiliPartsDialog = ref(false)
const dialogVideo = ref<any | null>(null)
const dialogSelectAll = ref(false)
const showAddToPlaylistDialog = ref(false)
const tracksForPlaylist = ref<TrackInfo[]>([])

function formatCount(value?: number | null): string {
  if (value === undefined || value === null || !Number.isFinite(value) || value < 0) return ''
  if (value >= 100_000_000) return `${(value / 100_000_000).toFixed(1)}亿`
  if (value >= 10_000) return `${(value / 10_000).toFixed(1)}万`
  return String(value)
}

function searchResultToTrack(r: any): TrackInfo {
  return {
    id: r.id,
    title: r.title,
    artist: r.artist,
    album: r.album || '',
    durationMs: r.duration_ms,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: r.source,
  }
}

async function onResultClick(r: any) {
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    const bvid = r.id.replace(/^bilibili:/, '')
    const pages = await fetchBiliVideoPages(bvid)
    if (pages.length > 1) {
      dialogVideo.value = r
      dialogSelectAll.value = false
      showBiliPartsDialog.value = true
      return
    }
  }
  playResult(r)
}

async function onAddToPlaylistClick(r: any) {
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    const bvid = r.id.replace(/^bilibili:/, '')
    const pages = await fetchBiliVideoPages(bvid)
    if (pages.length > 1) {
      dialogVideo.value = r
      dialogSelectAll.value = true
      showBiliPartsDialog.value = true
      return
    }
  }
  tracksForPlaylist.value = [searchResultToTrack(r)]
  showAddToPlaylistDialog.value = true
}

function handleDialogPlayPart(page: BiliVideoPageItem, allPages: BiliVideoPageItem[]) {
  if (!dialogVideo.value) return
  const r = dialogVideo.value
  const bvid = r.id.replace(/^bilibili:/, '')
  const track: TrackInfo = {
    id: `bilibili:${bvid}`,
    title: page.part.trim() || r.title,
    artist: r.artist,
    album: `Bilibili|${page.cid}|${bvid}|${r.title}`,
    durationMs: (page.duration || 0) * 1000,
    coverUrl: r.cover_url || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: {
      bvid,
      page:page.page, subAudioId: String(page.cid),
    },
  }
  player.play(track)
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
    player.playAll(parts, parts[0].id, undefined, allPages[0]?.cid ?? null)
  } else {
    playResult(r)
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
  if (parts.length > 0) {
    tracksForPlaylist.value = parts
    showAddToPlaylistDialog.value = true
  }
}

// 搜索
const searchQuery = ref('')
const isFocused = ref(false)

// 平台 Tab
// 探索页不含 QQ 音乐（QQ 的搜索/播放/账号能力仍保留在其它模块）
type Provider = 'netease' | 'bilibili' | 'youtube'
type PlatformTab = 'aggregate' | Provider
const providers: Provider[]=['bilibili','netease','youtube']
const selectedSources = ref<Provider[]>(['bilibili','netease'])
try {
  const saved=JSON.parse(localStorage.getItem('mov:aggregate-sources') || 'null')
  if (Array.isArray(saved) && providers.some(p=>saved.includes(p))) selectedSources.value=providers.filter(p=>saved.includes(p))
} catch { /* defaults */ }
const showSources=ref(false)
function toggleSource(source:Provider) {
  const next=selectedSources.value.includes(source) ? selectedSources.value.filter(v=>v!==source) : [...selectedSources.value,source]
  if (next.length) selectedSources.value=next
}

const PLATFORM_KEYS: PlatformTab[] = ClassicalLowPower.enabled ? ['aggregate',...providers] : providers
// 国际化开启时 YouTube Music 为高优先级来源: tab 提前且作为默认平台; Classical 模式默认 Bilibili
const ytmFirst = settings.internationalizationEnabled
const initialPlatform = PLATFORM_KEYS.includes(String(route.query.platform) as PlatformTab)
  ? String(route.query.platform) as PlatformTab
  : (ClassicalLowPower.enabled ? 'aggregate' : (ytmFirst ? 'youtube' : 'netease'))
const activeTab = ref<PlatformTab>(initialPlatform)

const platformTabs = computed(() => {
  if (ClassicalLowPower.enabled) {
    return [
      { key: 'aggregate' as PlatformTab, label:'聚合',icon:'' },
      { key: 'bilibili' as PlatformTab, label: t('settings.bilibili_account'), icon: '/icons/ic_bilibili.svg' },
      { key: 'youtube' as PlatformTab, label: t('settings.youtube_account'), icon: '/icons/ic_youtube.svg' },
      { key: 'netease' as PlatformTab, label: t('settings.netease_account'), icon: '/icons/ic_netease.svg' },
    ]
  }
  const tabs = [
    { key: 'netease' as PlatformTab, label: t('settings.netease_account'), icon: '/icons/ic_netease.svg' },
    { key: 'bilibili' as PlatformTab, label: t('settings.bilibili_account'), icon: '/icons/ic_bilibili.svg' },
    { key: 'youtube' as PlatformTab, label: t('settings.youtube_account'), icon: '/icons/ic_youtube.svg' },
  ]
  if (settings.internationalizationEnabled) {
    tabs.unshift(...tabs.splice(2, 1))
  }
  return tabs
})

// 网易云歌单 Tag
const TAG_KEYS = [
  'tag_all', 'tag_pop', 'tag_soundtrack', 'tag_chinese', 'tag_nostalgia', 'tag_rock',
  'tag_acg', 'tag_western', 'tag_fresh', 'tag_night', 'tag_children', 'tag_folk',
  'tag_japanese', 'tag_romantic', 'tag_study', 'tag_korean', 'tag_work', 'tag_electronic',
  'tag_cantonese', 'tag_dance', 'tag_sad', 'tag_game', 'tag_afternoon_tea', 'tag_healing',
  'tag_rap', 'tag_light_music',
] as const

// Tag key -> 网易云 API 的 cat 参数值
const TAG_TO_CAT: Record<string, string> = {
  tag_all: '全部', tag_pop: '流行', tag_soundtrack: '影视原声', tag_chinese: '华语',
  tag_nostalgia: '怀旧', tag_rock: '摇滚', tag_acg: 'ACG', tag_western: '欧美',
  tag_fresh: '清新', tag_night: '夜晚', tag_children: '儿童', tag_folk: '民谣',
  tag_japanese: '日语', tag_romantic: '浪漫', tag_study: '学习', tag_korean: '韩语',
  tag_work: '工作', tag_electronic: '电子', tag_cantonese: '粤语', tag_dance: '舞曲',
  tag_sad: '伤感', tag_game: '游戏', tag_afternoon_tea: '下午茶', tag_healing: '治愈',
  tag_rap: '说唱', tag_light_music: '轻音乐',
}

const DEFAULT_TAG_COUNT = 26  // 桌面端屏幕足够大，默认显示全部
const tagsExpanded = ref(true)
const selectedTag = ref('tag_all')
const visibleTags = computed(() =>
  tagsExpanded.value ? TAG_KEYS : TAG_KEYS.slice(0, DEFAULT_TAG_COUNT)
)

// 精品歌单（按 Tag）
const qualityPlaylists = ref<PlaylistInfo[]>([])
const isLoadingPlaylists = ref(false)

interface SearchResult {
  id: string
  title: string
  artist: string
  album: string
  duration_ms: number
  source: string
  cover_url: string | null
}

interface DiscoveryShelf {
  key: string
  title: string
  subtitle: string
  platform: PlatformTab
  items: SearchResult[]
}

const biliDiscoveryShelves = ref<DiscoveryShelf[]>([])
const youtubeDiscoveryShelves = ref<DiscoveryShelf[]>([])
const isLoadingBiliDiscovery = ref(false)
const isLoadingYoutubeDiscovery = ref(false)

const biliDiscoveryQueries = [
  { key: 'bili-hot', title: 'B站音乐现场', subtitle: 'Live / 翻唱 / 演奏', query: '音乐现场' },
  { key: 'bili-vocal', title: '热门翻唱', subtitle: 'UP 主精选音乐内容', query: '翻唱 音乐' },
  { key: 'bili-acg', title: 'ACG 音乐', subtitle: '动画 / 游戏 / 虚拟歌手', query: 'ACG 音乐' },
]

const youtubeDiscoveryQueries = [
  { key: 'yt-new', title: 'YouTube Music 新鲜听', subtitle: 'New music and mixes', query: 'new music mix' },
  { key: 'yt-live', title: 'Live Sessions', subtitle: '现场 / Session / Acoustic', query: 'live session music' },
  { key: 'yt-focus', title: 'Focus & Chill', subtitle: '学习 / 工作 / 放松', query: 'focus chill music' },
]

async function loadDiscoveryShelves(platform: 'bilibili' | 'youtube') {
  const queries = platform === 'bilibili' ? biliDiscoveryQueries : youtubeDiscoveryQueries
  const loading = platform === 'bilibili' ? isLoadingBiliDiscovery : isLoadingYoutubeDiscovery
  const target = platform === 'bilibili' ? biliDiscoveryShelves : youtubeDiscoveryShelves
  if (target.value.length > 0 || loading.value) return

  loading.value = true
  try {
    const results = await Promise.all(queries.map(async q => {
      try {
        const items = await invoke<SearchResult[]>('search', { query: q.query, platform })
        return { key: q.key, title: q.title, subtitle: q.subtitle, platform, items: items.slice(0, 10) }
      } catch {
        return { key: q.key, title: q.title, subtitle: q.subtitle, platform, items: [] }
      }
    }))
    target.value = results.filter(shelf => shelf.items.length > 0)
  } finally {
    loading.value = false
  }
}

async function loadYoutubeHomeFeedIfAvailable() {
  if (!auth.youtube.loggedIn || recommend.homeFeedShelves.length > 0) return
  await recommend.fetchHomeFeed()
}

// 登录态是启动后异步拉回来的：只在挂载/切 tab 时判一次，
// 若挂载时正停在 YouTube tab 且登录态尚未到位就会永远空着
watch(
  () => auth.youtube.loggedIn,
  (loggedIn) => {
    if (!loggedIn || activeTab.value !== 'youtube') return
    void loadDiscoveryShelves('youtube')
    void loadYoutubeHomeFeedIfAvailable()
  },
)

async function loadQualityByTag(tagKey: string) {
  selectedTag.value = tagKey
  isLoadingPlaylists.value = true
  try {
    const cat = TAG_TO_CAT[tagKey] || '全部'
    qualityPlaylists.value = await recommend.fetchHighQualityPlaylists(cat, 30)
  } finally {
    isLoadingPlaylists.value = false
  }
}

// 搜索逻辑
const isSearching = computed(() => !!searchQuery.value.trim())

let searchTimer: ReturnType<typeof setTimeout> | null = null
watch([searchQuery,activeTab,selectedSources],([q,tab,sources],_,onCleanup)=>{
  if (searchTimer) clearTimeout(searchTimer)
  searchStore.clear()
  if (!q.trim()) return
  searchTimer=setTimeout(()=>void searchStore.search(q,tab,tab==='aggregate'?sources:undefined),220)
  onCleanup(()=>{ if (searchTimer) clearTimeout(searchTimer) })
})
watch(selectedSources,(sources)=>{try {localStorage.setItem('mov:aggregate-sources',JSON.stringify(sources))} catch {/* optional */}})
watch(() => route.query.platform, (platform) => {
  if (typeof platform === 'string' && PLATFORM_KEYS.includes(platform as PlatformTab)) {
    activeTab.value = platform as PlatformTab
  }
})

// 切换平台 Tab 时，如果有搜索关键词则重新搜索
watch(activeTab, (tab) => {
  if (searchQuery.value.trim()) {
    return
  }
  if (!ClassicalLowPower.enabled) {
    if (tab === 'bilibili') void loadDiscoveryShelves('bilibili')
    if (tab === 'youtube') {
      void loadDiscoveryShelves('youtube')
      void loadYoutubeHomeFeedIfAvailable()
    }
  }
})

// 工具函数
function playResult(r: any) {
  player.play(searchResultToTrack(r))
}

function goToPlaylist(pl: PlaylistInfo) {
  router.push({ name: 'netease-playlist', params: { id: pl.id } })
}

function playDiscoveryItem(item: SearchResult) {
  playResult(item)
}

function platformLabel(source?: string) {
  switch ((source || '').toLowerCase()) {
    case 'netease': return t('player.source_netease')
    case 'qq': return t('player.source_qq')
    case 'bilibili': return t('player.source_bilibili')
    case 'youtube': return t('player.source_youtube')
    case 'local': return t('player.source_local')
    default: return source || ''
  }
}

function goToYoutubeShelfItem(item: any) {
  if (item.browseId) {
    router.push({ name: 'youtube-playlist', params: { browseId: item.browseId } })
    return
  }
  if (item.videoId) {
    player.play({
      id: `youtube:${item.videoId}`,
      title: item.title,
      artist: item.subtitle || 'YouTube Music',
      album: '',
      durationMs: 0,
      coverUrl: item.coverUrl || '',
      audioUrl: '',
    })
  }
}

// 初始化
onMounted(() => {
  if (ClassicalLowPower.enabled) return
  // 首次加载网易云精品歌单
  if (qualityPlaylists.value.length === 0) {
    loadQualityByTag('tag_all')
  }
  if (activeTab.value === 'bilibili') void loadDiscoveryShelves('bilibili')
  if (activeTab.value === 'youtube') {
    void loadDiscoveryShelves('youtube')
    void loadYoutubeHomeFeedIfAvailable()
  }
})
</script>

<template>
  <div class="explore-view">
    <h1 class="page-title">{{ t('explore.title') }}</h1>

    <!-- 搜索栏 -->
    <div class="search-bar" :class="{ focused: isFocused }">
      <span class="material-symbols-rounded search-icon">search</span>
      <input
        v-model="searchQuery"
        type="text"
        :placeholder="t('explore.search_placeholder')"
        data-shortcut-search
        @focus="isFocused = true"
        @blur="isFocused = false"
      />
      <button v-if="searchQuery" class="clear-btn" @click="searchQuery = ''; searchStore.clear()">
        <span class="material-symbols-rounded" style="font-size: 20px">close</span>
      </button>
    </div>

    <!-- 三平台 Tab -->
    <div class="platform-tabs">
      <button
        v-for="tab in platformTabs"
        :key="tab.key"
        class="platform-tab"
        :class="{ active: activeTab === tab.key }"
        @click="activeTab = tab.key"
      >
        <span v-if="tab.key==='aggregate'" class="material-symbols-rounded">grid_view</span><span v-else
          class="tab-icon"
          :style="{ maskImage: `url(${tab.icon})` }"
        ></span>
        <span class="tab-label">{{ tab.label }}</span>
      </button>
      <button v-if="ClassicalLowPower.enabled" class="platform-tab" aria-label="聚合来源" :aria-expanded="showSources" @click="showSources=!showSources"><span class="material-symbols-rounded">tune</span></button>
    </div>
    <div v-if="showSources" class="aggregate-sources"><label v-for="p in providers" :key="p">
      <input type="checkbox" :checked="selectedSources.includes(p)" :disabled="selectedSources.length===1 && selectedSources[0]===p" @change="toggleSource(p)"/> {{platformLabel(p)}}
    </label></div>
    <p v-if="isSearching && searchStore.failed.length" role="status">暂未取得 {{ searchStore.failed.map(platformLabel).join('、') }} 的结果。<button @click="searchStore.search(searchQuery,activeTab,activeTab==='aggregate'?selectedSources:undefined)">重试</button></p>
    <!-- 加载状态 -->
    <div v-if="searchStore.isSearching" class="loading-state">
      <span class="material-symbols-rounded spinning">progress_activity</span>
    </div>

    <!-- 搜索结果 (全屏列表，每首歌右侧带加入歌单按钮) -->
    <div v-else-if="isSearching && searchStore.results.length > 0" class="search-results">
      <div
        v-for="r in searchStore.results"
        :key="r.source+':'+r.id"
        class="result-item"
        @click="onResultClick(r)"
      >
        <div class="result-cover">
          <BilibiliCoverImage v-if="r.cover_url" :src="r.cover_url" loading="lazy">
            <span class="material-symbols-rounded filled">music_note</span>
          </BilibiliCoverImage>
          <span v-else class="material-symbols-rounded filled">music_note</span>
        </div>
        <div class="result-info">
          <div class="result-title">{{ r.title }}</div>
          <div class="result-meta">
            <span class="result-artist">{{ r.artist }}</span>
            <span v-if="r.album"> · {{ r.album }}</span>
            <span v-if="r.play_count !== undefined && r.play_count !== null" class="result-play-chip">
              <span class="material-symbols-rounded">play_circle</span>
              {{ formatCount(r.play_count) }} 播放
            </span>
          </div>
        </div>
        <div class="result-source">{{ platformLabel(r.source) }}</div>
        <div class="result-duration">{{ formatDuration(r.duration_ms) }}</div>
        <button
          class="result-action-btn"
          title="添加到歌单"
          @click.stop="onAddToPlaylistClick(r)"
        >
          <span class="material-symbols-rounded">playlist_add</span>
        </button>
      </div>
    </div>

    <!-- 搜索无结果 -->
    <div v-else-if="isSearching && searchStore.results.length === 0" class="empty-state" style="padding: 40px 0">
      <span class="material-symbols-rounded" style="font-size: 32px; opacity: 0.4">search_off</span>
      <p class="empty-desc" style="margin-top: 8px">{{ t('explore.empty_desc') }}</p>
    </div>

    <!-- 默认内容（按平台） -->
    <template v-else>

      <!-- 网易云 Tab：Tag 选择 + 精品歌单 -->
      <template v-if="activeTab === 'netease'">
        <div v-if="ClassicalLowPower.enabled" class="platform-hero">
          <span class="tab-icon large" :style="{ maskImage: 'url(/icons/ic_netease.svg)' }"></span>
          <div>
            <h2>{{ t('settings.netease_account') }}</h2>
            <p>输入搜索词探索曲库音频</p>
          </div>
        </div>
        <template v-else>
          <div class="tag-section">
            <div class="tag-flow">
              <button
                v-for="tagKey in visibleTags"
                :key="tagKey"
                class="tag-chip"
                :class="{ active: selectedTag === tagKey }"
                @click="loadQualityByTag(tagKey)"
              >
                {{ t(`explore.${tagKey}`) }}
              </button>
            </div>
          </div>

          <!-- 精品歌单网格 -->
          <div v-if="isLoadingPlaylists" class="loading-state">
            <span class="material-symbols-rounded spinning">progress_activity</span>
          </div>
          <div v-else-if="qualityPlaylists.length > 0" class="playlist-grid">
            <div
              v-for="pl in qualityPlaylists"
              :key="pl.id"
              class="playlist-card"
              @click="goToPlaylist(pl)"
            >
              <div class="playlist-cover">
                <BilibiliCoverImage v-if="pl.coverUrl" :src="pl.coverUrl" loading="lazy" />
                <span v-else class="material-symbols-rounded filled">queue_music</span>
              </div>
              <div class="playlist-name">{{ pl.name }}</div>
              <div v-if="pl.trackCount" class="playlist-count">{{ t('library.track_count', { count: pl.trackCount }) }}</div>
            </div>
          </div>
        </template>
      </template>

      <!-- B站 Tab：默认发现内容 -->
      <template v-else-if="activeTab === 'bilibili'">
        <div class="platform-hero bilibili">
          <span class="tab-icon large" :style="{ maskImage: 'url(/icons/ic_bilibili.svg)' }"></span>
          <div>
            <h2>{{ t('settings.bilibili_account') }}</h2>
            <p v-if="ClassicalLowPower.enabled">输入曲目名称、作品号、演奏家或指挥乐团探索音频资源</p>
            <p v-else>{{ t('explore.bili_hint') }} · 为你预置音乐现场、翻唱和 ACG 音乐入口</p>
          </div>
        </div>
        <template v-if="!ClassicalLowPower.enabled">
          <div v-if="isLoadingBiliDiscovery" class="loading-state">
            <span class="material-symbols-rounded spinning">progress_activity</span>
          </div>
          <div v-else-if="biliDiscoveryShelves.length > 0" class="discovery-stack">
            <section v-for="shelf in biliDiscoveryShelves" :key="shelf.key" class="discovery-shelf">
              <div class="discovery-header">
                <div>
                  <h2 class="section-title">{{ shelf.title }}</h2>
                  <p>{{ shelf.subtitle }}</p>
                </div>
              </div>
              <div class="discovery-row">
                <div v-for="item in shelf.items" :key="item.id" class="discovery-card video" @click="playDiscoveryItem(item)">
                  <div class="discovery-cover wide">
                    <BilibiliCoverImage v-if="item.cover_url" :src="item.cover_url" loading="lazy">
                      <span class="material-symbols-rounded filled">movie</span>
                    </BilibiliCoverImage>
                    <span v-else class="material-symbols-rounded filled">movie</span>
                  </div>
                  <div class="discovery-title">{{ item.title }}</div>
                  <div class="discovery-meta">{{ item.artist }}</div>
                </div>
              </div>
            </section>
          </div>
        </template>
      </template>

      <!-- YouTube Tab：默认发现内容 -->
      <template v-else-if="activeTab === 'youtube'">
        <div class="platform-hero youtube">
          <span class="tab-icon large" :style="{ maskImage: 'url(/icons/ic_youtube.svg)' }"></span>
          <div>
            <h2>{{ t('settings.youtube_account') }}</h2>
            <p>{{ auth.youtube.loggedIn ? '优先展示 YouTube Music 首页 Feed，并补充默认搜索发现' : t('explore.yt_hint') }}</p>
          </div>
        </div>

        <div v-if="auth.youtube.loggedIn && recommend.homeFeedShelves.length > 0" class="discovery-stack">
          <section v-for="shelf in recommend.homeFeedShelves.slice(0, 4)" :key="shelf.title" class="discovery-shelf">
            <div class="discovery-header">
              <h2 class="section-title">{{ shelf.title }}</h2>
            </div>
            <div class="discovery-row">
              <div v-for="item in shelf.items.slice(0, 10)" :key="item.browseId || item.videoId || item.title" class="discovery-card" @click="goToYoutubeShelfItem(item)">
                <div class="discovery-cover">
                  <BilibiliCoverImage v-if="item.coverUrl" :src="item.coverUrl" loading="lazy" />
                  <span v-else class="material-symbols-rounded filled">music_note</span>
                </div>
                <div class="discovery-title">{{ item.title }}</div>
                <div class="discovery-meta">{{ item.subtitle }}</div>
              </div>
            </div>
          </section>
        </div>

        <div v-if="isLoadingYoutubeDiscovery" class="loading-state">
          <span class="material-symbols-rounded spinning">progress_activity</span>
        </div>
        <div v-else-if="youtubeDiscoveryShelves.length > 0" class="discovery-stack">
          <section v-for="shelf in youtubeDiscoveryShelves" :key="shelf.key" class="discovery-shelf">
            <div class="discovery-header">
              <div>
                <h2 class="section-title">{{ shelf.title }}</h2>
                <p>{{ shelf.subtitle }}</p>
              </div>
            </div>
            <div class="discovery-row">
              <div v-for="item in shelf.items" :key="item.id" class="discovery-card" @click="playDiscoveryItem(item)">
                <div class="discovery-cover">
                  <BilibiliCoverImage v-if="item.cover_url" :src="item.cover_url" loading="lazy" />
                  <span v-else class="material-symbols-rounded filled">music_note</span>
                </div>
                <div class="discovery-title">{{ item.title }}</div>
                <div class="discovery-meta">{{ item.artist }}</div>
              </div>
            </div>
          </section>
        </div>
      </template>
    </template>

    <BiliPartsDialog
      v-model:open="showBiliPartsDialog"
      :video="dialogVideo"
      :initial-select-all="dialogSelectAll"
      @play-part="handleDialogPlayPart"
      @play-all="handleDialogPlayAll"
      @add-to-playlist="handleDialogAddToPlaylist"
    />
    <AddToPlaylistDialog
      v-model:open="showAddToPlaylistDialog"
      :tracks="tracksForPlaylist"
    />
  </div>
</template>

<style scoped lang="scss">
.explore-view { padding: 20px 28px 32px; }

.page-title {
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.5px;
  margin-bottom: 20px;
}

/* 搜索栏 */
.search-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  height: 48px;
  background: var(--md-surface-container-high);
  border-radius: var(--radius-xl);
  border: 2px solid transparent;
  transition: background var(--duration-short), border-color var(--duration-short), box-shadow var(--duration-medium);
  margin-bottom: 16px;

  &.focused {
    background: var(--md-surface-container-highest);
    border-color: var(--md-primary);
    box-shadow: 0 0 0 4px rgba(208, 188, 255, 0.08);
  }

  .search-icon {
    color: var(--md-on-surface-variant);
    font-size: 22px;
    flex-shrink: 0;
  }

  input {
    flex: 1;
    border: none;
    background: none;
    color: var(--md-on-surface);
    font-size: 14px;
    outline: none;
    font-family: inherit;

    &::placeholder { color: var(--md-on-surface-variant); }
  }
}

.clear-btn {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-variant); }
}

/* 三平台 Tab */
.platform-tabs {
  display: flex;
  gap: 0;
  margin-bottom: 20px;
  border-bottom: 1px solid var(--md-outline-variant);
}

.platform-tab {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 12px 0;
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  border-bottom: 2px solid transparent;
  border-radius: var(--radius-md, 12px) var(--radius-md, 12px) 0 0;
  transition: color var(--duration-short), border-color var(--duration-short);
  cursor: pointer;
  user-select: none;
  position: relative;

  &:hover {
    color: var(--md-on-surface);
    background: var(--md-surface-container);
  }

  &.active {
    color: var(--md-primary);
    border-bottom-color: var(--md-primary);

    .tab-icon {
      background: var(--md-primary);
    }
  }
}

.tab-icon {
  display: block;
  width: 20px;
  height: 20px;
  background: var(--md-on-surface-variant);
  mask-size: contain;
  mask-repeat: no-repeat;
  mask-position: center;
  -webkit-mask-size: contain;
  -webkit-mask-repeat: no-repeat;
  -webkit-mask-position: center;
  flex-shrink: 0;
  transition: background var(--duration-short);

  &.large {
    width: 36px;
    height: 36px;
  }
}

.tab-label {
  white-space: nowrap;
}

/* Tag 选择区 */
.tag-section {
  margin-bottom: 20px;
}

.tag-flow {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}

.tag-chip {
  height: 32px;
  padding: 0 14px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface);
  color: var(--md-on-surface);
  cursor: pointer;
  transition: background var(--duration-short), border-color var(--duration-short), color var(--duration-short);
  user-select: none;

  &:hover {
    background: var(--md-surface-container-high);
    border-color: var(--md-outline);
  }

  &.active {
    background: var(--md-secondary-container);
    color: var(--md-on-secondary-container);
    border-color: var(--md-secondary);
  }
}

.expand-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--md-primary);
  padding: 4px 8px;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background var(--duration-short);

  &:hover {
    background: color-mix(in srgb, var(--md-primary) 8%, transparent);
  }
}

/* 歌单网格 */
.playlist-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 14px;
}

.playlist-card {
  cursor: pointer;
  border-radius: var(--radius-md);
  overflow: hidden;
  transition: transform var(--duration-short) var(--ease-standard);

  &:hover { transform: translateY(-2px); }
}

.playlist-cover {
  aspect-ratio: 1;
  border-radius: var(--radius-md);
  background: var(--md-surface-variant);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }

  .material-symbols-rounded {
    font-size: 32px;
    opacity: 0.4;
  }
}

.playlist-name {
  font-size: 12px;
  font-weight: 500;
  margin-top: 6px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.playlist-count {
  font-size: 11px;
  color: var(--md-on-surface-variant);
  margin-top: 2px;
}


/* 多平台默认发现 */
.platform-hero {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 18px 20px;
  margin-bottom: 18px;
  border-radius: 24px;
  background:
    radial-gradient(circle at 14% 18%, color-mix(in srgb, var(--platform-color) 24%, transparent), transparent 36%),
    var(--md-surface-container);
  border: 1px solid color-mix(in srgb, var(--platform-color) 26%, var(--md-outline-variant));

  &.bilibili { --platform-color: #00a1d6; }
  &.youtube { --platform-color: #ff0033; }

  .tab-icon { background: var(--platform-color); }

  h2 {
    font-size: 18px;
    font-weight: 800;
    margin-bottom: 3px;
  }

  p {
    font-size: 13px;
    color: var(--md-on-surface-variant);
  }
}

.discovery-stack {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.discovery-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 10px;

  p {
    margin-top: 2px;
    font-size: 12px;
    color: var(--md-on-surface-variant);
  }
}

.discovery-row {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(132px, 1fr));
  gap: 14px 12px;
}

.discovery-card {
  min-width: 0;
  cursor: pointer;
  border-radius: 14px;
  transition: transform var(--duration-short) var(--ease-standard);

  &:hover { transform: translateY(-2px); }
}

.discovery-cover {
  aspect-ratio: 1;
  border-radius: 14px;
  overflow: hidden;
  background: var(--md-surface-variant);
  display: flex;
  align-items: center;
  justify-content: center;

  &.wide { aspect-ratio: 16 / 9; }

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }

  .material-symbols-rounded { opacity: 0.45; }
}

.discovery-title {
  margin-top: 7px;
  font-size: 12px;
  font-weight: 700;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.discovery-meta {
  margin-top: 2px;
  font-size: 11px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 空状态 */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 60px 0;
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
  opacity: 0.6;
}

.empty-title {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 6px;
  color: var(--md-on-surface-variant);
}

.empty-desc {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  opacity: 0.6;
}

/* 加载 & 搜索结果 */
.loading-state {
  display: flex;
  justify-content: center;
  padding: 40px 0;
  color: var(--md-on-surface-variant);
}

.spinning {
  font-size: 32px;
  animation: spin 1s linear infinite;
}

@keyframes spin { to { transform: rotate(360deg); } }

.search-results {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.result-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  border-radius: var(--radius-lg);
  cursor: pointer;
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container); }
  &:active { transform: scale(0.99); }
}

.result-cover {
  width: 44px;
  height: 44px;
  border-radius: var(--radius-sm);
  background: var(--md-surface-container-high);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
  color: var(--md-on-surface-variant);

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
}

.result-info {
  flex: 1;
  min-width: 0;
}

.result-title {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-meta {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.result-source {
  font-size: 11px;
  font-weight: 500;
  color: var(--md-primary);
  padding: 2px 8px;
  border-radius: var(--radius-full);
  background: color-mix(in srgb, var(--md-primary) 10%, transparent);
  text-transform: capitalize;
  flex-shrink: 0;
}

.result-duration {
  font-size: 12px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

/* 左右分栏与分P面板 */
.result-action-btn {
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  cursor: pointer;
  padding: 6px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  transition: background var(--duration-short), color var(--duration-short);

  &:hover {
    background: var(--md-surface-container-highest);
    color: var(--md-primary);
  }

  .material-symbols-rounded {
    font-size: 20px;
  }
}
.aggregate-sources{display:flex;gap:16px;padding:8px 16px}.aggregate-sources label{cursor:pointer}
</style>
