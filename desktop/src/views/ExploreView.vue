<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useRoute } from 'vue-router'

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
import { openOriginal } from '@/modules/sourceInspector/openOriginal'
import { openUrl } from '@tauri-apps/plugin-opener'
import { resolveTrackSource, resolveYouTubeWatchUrl } from '@/utils/trackSource'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import {
  fetchBiliVideoPages,
  getCachedBiliVideoPageCount,
  buildBiliPartTracks,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const route = useRoute()
const { t } = useI18n()
const searchStore = useSearchStore()
const player = usePlayerStore()
const toast = useToastStore()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()

type Provider = 'bilibili' | 'netease' | 'youtube'
type PlatformTab = 'aggregate' | Provider

const PROVIDERS: Provider[] = ['bilibili', 'netease', 'youtube']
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

const platformTabs: Array<{ key: PlatformTab; label: string }> = [
  { key: 'aggregate', label: '聚合' },
  { key: 'bilibili', label: 'B 站' },
  { key: 'netease', label: '网易云' },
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
  for (const r of searchStore.results) {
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

let searchTimer: ReturnType<typeof setTimeout> | null = null
watch([searchQuery, activeTab, selectedSources], ([q, tab, sources], _, onCleanup) => {
  if (searchTimer) clearTimeout(searchTimer)
  searchStore.clear()
  const trimmed = q.trim()
  if (!trimmed) return
  searchTimer = setTimeout(() => {
    recordSearchHistory(trimmed)
    void searchStore.search(trimmed, tab, tab === 'aggregate' ? sources : undefined)
  }, 240)
  onCleanup(() => { if (searchTimer) clearTimeout(searchTimer) })
})

watch(selectedSources, (sources) => {
  try { localStorage.setItem(AGG_SOURCES_KEY, JSON.stringify(sources)) } catch { /* ignore */ }
})

watch(() => route.query.platform, (platform) => {
  if (typeof platform === 'string' && PLATFORM_KEYS.includes(platform as PlatformTab)) {
    activeTab.value = platform as PlatformTab
  }
})

function retrySearch() {
  const q = searchQuery.value.trim()
  if (!q) return
  void searchStore.search(q, activeTab.value, activeTab.value === 'aggregate' ? selectedSources.value : undefined)
}

async function onResultClick(r: SearchResult) {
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
  player.playPreservingQueue(searchResultToTrack(r))
}

function playResultDirect(r: SearchResult) {
  player.playPreservingQueue(searchResultToTrack(r))
}

function queueResultNext(r: SearchResult) {
  player.addToQueueNext(searchResultToTrack(r))
  toast.show('已加入下一首播放')
}

function openResultExternal(r: SearchResult) {
  const track = searchResultToTrack(r)
  if (r.source === 'bilibili' || r.id.startsWith('bilibili:')) {
    void openOriginal(track)
    return
  }
  const yt = resolveYouTubeWatchUrl(track)
  if (yt) void openUrl(yt).catch(() => {})
}

async function onAddToPlaylistClick(r: SearchResult) {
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
        placeholder="搜索作品、作曲家、演奏者或分 P"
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
      <button class="sources-btn" @click="showSourcesModal = true">
        <MovIcon name="filter" :size="15" />
        <span>聚合来源 ({{ selectedSources.map(platformLabel).join(' · ') }})</span>
      </button>
    </div>

    <!-- 部分来源失败提示 -->
    <div v-if="isSearching && searchStore.failed.length > 0" class="partial-banner" role="status">
      <span>暂未取得 {{ searchStore.failed.map(platformLabel).join('、') }} 的结果</span>
      <button class="retry-btn" @click="retrySearch">重试</button>
    </div>

    <!-- 古典多语言扩展检索提示 -->
    <div v-if="isSearching && searchStore.expandedQueries.length > 1" class="expanded-hint">
      <span>已同步扩展检索：</span>
      <span v-for="q in searchStore.expandedQueries.slice(1)" :key="q" class="expanded-chip">{{ q }}</span>
    </div>

    <!-- 搜索中 -->
    <div v-if="searchStore.isSearching" class="state-box">
      <p>正在检索曲库…</p>
    </div>

    <!-- 分组搜索结果 -->
    <div v-else-if="isSearching && groupedResults.length > 0" class="result-groups">
      <section v-for="group in groupedResults" :key="group.source" class="result-group">
        <div class="group-head">
          <MovSourceMark :source="group.source" :size="17" colored />
          <h2>{{ group.label }}</h2>
          <span class="group-count">{{ group.items.length }} 条结果</span>
        </div>

        <div class="group-list">
          <div
            v-for="r in group.items"
            :key="`${r.source}:${r.id}`"
            class="result-row"
            @click="onResultClick(r)"
            @contextmenu.prevent="ws.openOriginalTitleDialog(searchResultToTrack(r))"
          >
            <div class="result-cover">
              <BilibiliCoverImage v-if="r.cover_url" :src="toBiliThumb(r.cover_url)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark :source="r.source" badge />
            </div>

            <div class="result-info">
              <div class="result-title mov-trunc" :title="r.title">{{ searchRowDisplay(r).title }}</div>
              <div class="result-meta mov-trunc">
                <span>{{ searchRowDisplay(r).subtitle || r.artist }}</span>
                <span v-if="r.play_count !== undefined && r.play_count !== null && r.play_count >= 0">
                  · {{ formatCount(r.play_count) }} 播放
                </span>
                <button
                  v-if="knownPartCount(r)"
                  type="button"
                  class="parts-count-btn"
                  title="查看分 P 列表"
                  @click.stop="openPartsForResult(r)"
                >
                  <span>{{ knownPartCount(r) }} P</span>
                  <MovIcon name="down" :size="12" />
                </button>
              </div>
            </div>

            <div class="result-dur">{{ formatDuration(r.duration_ms) }}</div>

            <div class="result-ops">
              <button
                class="op-icon"
                title="查看原标题"
                @click.stop="ws.openOriginalTitleDialog(searchResultToTrack(r))"
              >
                <MovIcon name="info" :size="15" />
              </button>
              <button
                v-if="r.source === 'bilibili' || r.id.startsWith('bilibili:') || r.source === 'youtube' || r.id.startsWith('youtube:')"
                class="mov-clip-link mini"
                :title="r.source === 'youtube' || r.id.startsWith('youtube:') ? '打开 YouTube 原视频' : '打开 B 站原视频'"
                @click.stop="openResultExternal(r)"
              >
                <MovIcon name="out" :size="15" />
              </button>
              <button
                class="op-icon"
                title="下一首播放"
                @click.stop="queueResultNext(r)"
              >
                <MovIcon name="queue" :size="15" />
              </button>
              <button
                class="op-icon"
                title="收藏到歌单"
                @click.stop="onAddToPlaylistClick(r)"
              >
                <MovIcon name="addlist" :size="15" />
              </button>
              <button
                class="play-dot"
                title="直接播放（保留当前队列）"
                @click.stop="playResultDirect(r)"
              >
                <MovIcon name="play" :size="13" />
              </button>
            </div>
          </div>
        </div>
      </section>
    </div>

    <!-- 无搜索结果 -->
    <div v-else-if="isSearching && searchStore.results.length === 0" class="state-box">
      <p>{{ t('explore.empty_desc') }}</p>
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

      <section class="idle-hint">
        <p>可按作品号（如 BWV 1007、Op. 27 No. 2）、指挥、演奏者或 B 站多 P 合集关键词检索。</p>
        <p class="idle-sub">聚合模式下将按来源分别展示，点击多 P 视频可挑选单个乐章或整部加入队列。</p>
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

.result-row {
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

.result-ops {
  display: flex;
  align-items: center;
  gap: 4px;
}

.op-icon {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub);
  background: none;
  border: 0;
  cursor: pointer;

  &:hover {
    background: var(--mov-tint);
    color: var(--mov-gold);
  }
}

.play-dot {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 0;
  background: var(--mov-tint);
  color: var(--mov-gold);
  cursor: pointer;

  &:hover {
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
  }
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

.idle-hint {
  padding: 20px 22px;
  border-radius: 9px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  font-size: 13.5px;
  color: var(--mov-low);
  line-height: 1.6;

  p { margin: 0; }
  .idle-sub {
    margin-top: 6px;
    font-size: 12.5px;
    color: var(--mov-sub);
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
