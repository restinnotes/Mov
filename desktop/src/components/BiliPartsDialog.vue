<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDownloadStore } from '@/stores/download'
import {
  buildBiliPartTracks,
  fetchBiliVideoPagesDetailed,
  extractTrackBvid,
  extractTrackCid,
  extractVideoTitle,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { usePlayerStore } from '@/stores/player'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const props = defineProps<{
  open: boolean
  video: any | null
  initialSelectAll?: boolean
  initialSelectionMode?: boolean
  downloadOnly?: boolean
  initialQuery?: string
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  'play-part': [page: BiliVideoPageItem, allPages: BiliVideoPageItem[]]
  'play-all': [allPages: BiliVideoPageItem[]]
  'add-to-playlist': [pages: BiliVideoPageItem[]]
}>()

const { t } = useI18n()
const classical = useClassicalCatalogStore()
const player = usePlayerStore()
const downloads = useDownloadStore()

type LoadState = 'idle' | 'loading' | 'ok' | 'empty' | 'error'

const pages = ref<BiliVideoPageItem[]>([])
const loadState = ref<LoadState>('idle')
const loadError = ref('')
const selectionMode = ref(false)
const selectedPages = ref<Set<number>>(new Set())
const query = ref('')
const titleExpanded = ref(false)
const showAllOriginal = ref(false)
const originalPartCids = ref<Set<number>>(new Set())
const listRef = ref<HTMLElement | null>(null)
let fetchToken = 0

function handleEscapeKeydown(event: KeyboardEvent) {
  if (!props.open || event.key !== 'Escape' || event.defaultPrevented) return
  event.preventDefault()
  event.stopPropagation()
  close()
}

onMounted(() => {
  document.addEventListener('keydown', handleEscapeKeydown, true)
})

onBeforeUnmount(() => {
  fetchToken++
  document.removeEventListener('keydown', handleEscapeKeydown, true)
})

const activeBvid = computed(() => {
  if (!props.video) return ''
  return extractTrackBvid(props.video) || String(props.video.id || '').replace(/^bilibili:/, '')
})

const videoTitle = computed(() => {
  if (!props.video) return ''
  return extractVideoTitle(props.video) || props.video.title || ''
})

const videoCover = computed(() => {
  const v = props.video
  if (!v) return ''
  const raw = String(v.cover_url || v.coverUrl || v.cover || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}@160w_160h_1c.webp`
})

const currentCid = computed(() => {
  const track = player.currentTrack
  if (!track || !activeBvid.value) return null
  if (extractTrackBvid(track) !== activeBvid.value) return null
  return extractTrackCid(track)
})

async function loadPages() {
  const bvid = activeBvid.value
  if (!bvid) {
    pages.value = []
    loadState.value = 'empty'
    loadError.value = ''
    return
  }

  const token = ++fetchToken
  loadState.value = 'loading'
  loadError.value = ''
  pages.value = []
  selectedPages.value = new Set()

  const result = await fetchBiliVideoPagesDetailed(bvid)
  if (token !== fetchToken) return

  if (result.status === 'error') {
    pages.value = []
    loadState.value = 'error'
    loadError.value = result.error || t('bili_parts.load_error_hint')
    return
  }

  if (result.status === 'empty' || result.pages.length === 0) {
    pages.value = []
    loadState.value = 'empty'
    return
  }

  pages.value = result.pages
  loadState.value = 'ok'
  if (props.downloadOnly && result.pages.length === 1) {
    void downloads.downloadTrack(reviewTracks.value[0])
    close()
    return
  }
  if (props.initialSelectAll) {
    selectionMode.value = true
    selectedPages.value = new Set(result.pages.map(p => p.page))
  }
}

watch(
  () => [props.open, props.video],
  ([open, video]) => {
    if (!open || !video) {
      fetchToken++
      pages.value = []
      loadState.value = 'idle'
      loadError.value = ''
      selectionMode.value = false
      selectedPages.value = new Set()
      query.value = ''
      titleExpanded.value = false
      showAllOriginal.value = false
      originalPartCids.value = new Set()
      return
    }
    selectionMode.value = Boolean(props.initialSelectAll || props.initialSelectionMode || props.downloadOnly)
    query.value = (props.initialQuery || '').trim()
    titleExpanded.value = false
    showAllOriginal.value = false
    originalPartCids.value = new Set()
    void loadPages()
  },
  { immediate: true },
)

interface PartRow {
  page: BiliVideoPageItem
  pageNumber: number
  rawTitle: string
  originalTitle: string | null
  searchText: string
}

// 07 方案 A：前台始终保留分 P 原始标题，单 P 展示稿件标题，后台识别仅用于搜索匹配
const allRows = computed<PartRow[]>(() => {
  const isSinglePart = pages.value.length === 1
  return pages.value.map((page, index) => {
    const pageNumber = page.page > 0 ? page.page : index + 1
    const rawTitle = isSinglePart
      ? (videoTitle.value || (page.part || '').trim() || t('bili_parts.part_fallback', { n: pageNumber }))
      : ((page.part || '').trim() || t('bili_parts.part_fallback', { n: pageNumber }))
    const orig = isSinglePart ? '' : (page.originalPart || '').trim()
    const originalTitle = orig && orig !== rawTitle ? orig : null
    return {
      page,
      pageNumber,
      rawTitle,
      originalTitle,
      searchText: `${rawTitle} ${originalTitle || ''} P${pageNumber} ${pageNumber}`,
    }
  })
})

const hasTranslatedParts = computed(() => allRows.value.some(r => Boolean(r.originalTitle)))

function isShowingOriginalRow(row: PartRow): boolean {
  if (!row.originalTitle) return false
  const toggled = originalPartCids.value.has(row.page.cid)
  return showAllOriginal.value ? !toggled : toggled
}

function displayRowTitle(row: PartRow): string {
  return isShowingOriginalRow(row) && row.originalTitle ? row.originalTitle : row.rawTitle
}

function toggleAllOriginalParts() {
  showAllOriginal.value = !showAllOriginal.value
  originalPartCids.value = new Set()
}

function toggleRowOriginal(cid: number) {
  const next = new Set(originalPartCids.value)
  if (next.has(cid)) next.delete(cid)
  else next.add(cid)
  originalPartCids.value = next
}

const reviewTracks = computed(() => props.video ? buildBiliPartTracks(activeBvid.value, {
  ...props.video, coverUrl: props.video.coverUrl || props.video.cover_url || props.video.cover || '',
}, pages.value) : [])
const visibleRows = computed<PartRow[]>(() => {
  const q = query.value.trim()
  if (!q) return allRows.value
  const lower = q.toLowerCase()
  return allRows.value.filter((r,i) =>
    r.searchText.toLowerCase().includes(lower) ||
    classical.matchesQuery(q, reviewTracks.value[i], [r.rawTitle, videoTitle.value, `P${r.pageNumber}`]),
  )
})

const isFiltering = computed(() => query.value.trim().length > 0)

const statusText = computed(() => {
  if (loadState.value === 'loading') return t('bili_parts.loading')
  if (loadState.value === 'error') return t('bili_parts.load_failed')
  if (loadState.value === 'empty') return t('bili_parts.empty')
  if (pages.value.length > 0) {
    if (selectionMode.value) {
      return isFiltering.value
        ? t('bili_parts.status_filter_selected', { total: pages.value.length, matched: visibleRows.value.length, selected: selectedPages.value.size })
        : t('bili_parts.status_selected', { total: pages.value.length, selected: selectedPages.value.size })
    }
    return isFiltering.value
      ? t('bili_parts.status_filter', { total: pages.value.length, matched: visibleRows.value.length })
      : t('bili_parts.status_total', { total: pages.value.length })
  }
  return ''
})

const allVisibleSelected = computed(() => {
  return visibleRows.value.length > 0 && visibleRows.value.every(r => selectedPages.value.has(r.page.page))
})

function toggleSelectionMode() {
  if (selectionMode.value) {
    selectionMode.value = false
    selectedPages.value = new Set()
  } else {
    selectionMode.value = true
  }
}

function toggleSelectVisible() {
  const next = new Set(selectedPages.value)
  if (allVisibleSelected.value) {
    for (const r of visibleRows.value) next.delete(r.page.page)
  } else {
    for (const r of visibleRows.value) next.add(r.page.page)
  }
  selectedPages.value = next
}

function toggleSelect(pageNo: number) {
  const next = new Set(selectedPages.value)
  if (next.has(pageNo)) next.delete(pageNo)
  else next.add(pageNo)
  selectedPages.value = next
}

function onPartClick(page: BiliVideoPageItem) {
  if (selectionMode.value) {
    toggleSelect(page.page)
    return
  }
  emit('play-part', page, pages.value)
  emit('update:open', false)
}

function onPlayAllClick() {
  emit('play-all', pages.value)
  emit('update:open', false)
}

function onCollectAllClick() {
  if (pages.value.length === 0) return
  emit('add-to-playlist', pages.value)
  emit('update:open', false)
}

function onAddToPlaylistClick() {
  const selected = pages.value.filter(p => selectedPages.value.has(p.page))
  if (selected.length === 0) return
  emit('add-to-playlist', selected)
  emit('update:open', false)
}

function queueSelected(next: boolean) {
  const tracks = reviewTracks.value.filter((_, i) => selectedPages.value.has(pages.value[i].page))
  if (!tracks.length) return
  if (next) player.addTracksToQueueNext(tracks)
  else player.addTracksToQueueEnd(tracks)
  close()
}

function downloadSelected() {
  // Build from the full list first so a single selection keeps its part title.
  const tracks = reviewTracks.value.filter((_, i) => selectedPages.value.has(pages.value[i].page))
  if (!tracks.length) return
  downloads.downloadTracks(tracks)
  close()
}

function locateCurrentPart() {
  if (currentCid.value === null) return
  query.value = ''
  requestAnimationFrame(() => {
    const el = listRef.value?.querySelector<HTMLElement>('[data-current-part="true"]')
    el?.scrollIntoView({ block: 'center' })
  })
}

function close() {
  fetchToken++
  emit('update:open', false)
}
</script>

<template>
  <Teleport to="body">
    <Transition name="parts-dialog-fade">
      <div v-if="props.open" class="bpd-overlay" @click="close">
        <div class="bpd-modal" role="dialog" aria-modal="true" :aria-label="videoTitle || t('bili_parts.select_parts')" @click.stop>
          <!-- 07 方案 A：唱片式选集顶栏（小封面 + 投稿原题 + 状态） -->
          <div class="bpd-header">
            <div class="bpd-cover">
              <BilibiliCoverImage v-if="videoCover" :src="videoCover" loading="eager">
                <MovSourceMark source="bilibili" :size="20" colored />
              </BilibiliCoverImage>
              <MovSourceMark v-else source="bilibili" :size="20" colored />
              <MovSourceMark source="bilibili" badge />
            </div>
            <div class="bpd-title-text">
              <h3
                :class="{ expanded: titleExpanded }"
                :title="videoTitle"
                @click="titleExpanded = !titleExpanded"
              >
                {{ videoTitle }}
              </h3>
              <span class="bpd-count" :class="{ error: loadState === 'error' }">{{ statusText }}</span>
            </div>
            <button
              v-if="loadState === 'ok' && hasTranslatedParts"
              type="button"
              class="bpd-mode-btn"
              :class="{ active: showAllOriginal }"
              @click="toggleAllOriginalParts"
            >
              {{ showAllOriginal ? t('source.showTranslation') : t('source.viewOriginal') }}
            </button>
            <button
              v-if="!downloadOnly && loadState === 'ok' && pages.length > 1"
              type="button"
              class="bpd-mode-btn"
              :class="{ active: selectionMode }"
              @click="toggleSelectionMode"
            >
              {{ selectionMode ? t('bili_parts.done') : t('common.multi_select') }}
            </button>
            <button type="button" class="bpd-close-btn" :title="t('common.close')" :aria-label="t('common.close')" @click="close">
              <MovIcon name="close" :size="18" />
            </button>
          </div>

          <!-- 搜索条 -->
          <div v-if="loadState === 'ok' && pages.length > 1" class="bpd-search-row">
            <div class="bpd-search">
              <MovIcon name="search" :size="16" />
              <input
                v-model="query"
                type="search"
                :placeholder="t('bili_parts.search_placeholder')"
              />
              <button v-if="query" type="button" class="bpd-search-clear" :title="t('bili_parts.clear_search')" @click="query = ''">
                <MovIcon name="close" :size="14" />
              </button>
            </div>
            <button
              v-if="currentCid !== null"
              type="button"
              class="bpd-locate-btn"
              :title="t('bili_parts.locate_current_title')"
              @click="locateCurrentPart"
            >
              <MovIcon name="target" :size="15" />
              <span>{{ t('bili_parts.locate') }}</span>
            </button>
          </div>

          <!-- 状态区：加载中 / 请求失败 / 暂无分 P / 搜索无匹配 -->
          <div v-if="loadState === 'loading'" class="bpd-state">
            <span class="bpd-spinner" aria-hidden="true" />
            <span>{{ t('bili_parts.loading_detail') }}</span>
          </div>

          <div v-else-if="loadState === 'error'" class="bpd-state">
            <p class="bpd-state-title">{{ t('bili_parts.load_failed_title') }}</p>
            <p class="bpd-state-desc">{{ loadError }}</p>
            <button type="button" class="bpd-btn bpd-btn--primary" @click="loadPages">
              <MovIcon name="refresh" :size="14" />
              <span>{{ t('bili_parts.reload') }}</span>
            </button>
          </div>

          <div v-else-if="loadState === 'empty' || pages.length === 0" class="bpd-state">
            <p class="bpd-state-title">{{ t('bili_parts.empty_detail') }}</p>
          </div>

          <div v-else-if="visibleRows.length === 0" class="bpd-state">
            <p class="bpd-state-title">{{ t('bili_parts.no_match', { query: query.trim() }) }}</p>
            <button type="button" class="bpd-btn" @click="query = ''">
              <span>{{ t('bili_parts.clear_search') }}</span>
            </button>
          </div>

          <!-- 曲目单：普通态无复选框，点击整行即播；多选态显示复选框 -->
          <div v-else ref="listRef" class="bpd-list">
            <div
              v-for="row in visibleRows"
              :key="row.page.cid"
              class="bpd-item"
              :class="{
                current: currentCid !== null && row.page.cid === currentCid,
                selected: selectionMode && selectedPages.has(row.page.page),
              }"
              :data-current-part="currentCid !== null && row.page.cid === currentCid ? 'true' : undefined"
              @click="onPartClick(row.page)"
            >
              <span v-if="selectionMode" class="bpd-check" :class="{ checked: selectedPages.has(row.page.page) }">
                <MovIcon v-if="selectedPages.has(row.page.page)" name="check" :size="13" />
              </span>
              <span class="bpd-num">
                <MovIcon
                  v-if="!selectionMode && currentCid !== null && row.page.cid === currentCid"
                  name="equal"
                  :size="13"
                />
                <template v-else>P{{ row.pageNumber }}</template>
              </span>
              <div class="bpd-item-title" :title="displayRowTitle(row)">{{ displayRowTitle(row) }}</div>
              <button
                v-if="row.originalTitle"
                type="button"
                class="bpd-orig-btn"
                @click.stop="toggleRowOriginal(row.page.cid)"
              >{{ isShowingOriginalRow(row) ? t('source.translated') : t('source.original') }}</button>
              <span class="bpd-item-duration">{{ formatDuration(row.page.duration * 1000) }}</span>
            </div>
          </div>

          <!-- 底部操作栏（明确区分操作对象和数量） -->
          <div v-if="loadState === 'ok' && pages.length > 1" class="bpd-footer">
            <template v-if="selectionMode">
              <button type="button" class="bpd-btn" :disabled="visibleRows.length === 0" @click="toggleSelectVisible">
                <span>
                  {{
                    allVisibleSelected
                      ? (isFiltering ? t('bili_parts.deselect_matched', { count: visibleRows.length }) : t('common.deselect_all'))
                      : (isFiltering ? t('bili_parts.select_matched', { count: visibleRows.length }) : t('bili_parts.select_all_count', { count: visibleRows.length }))
                  }}
                </span>
              </button>
              <div class="bpd-footer-spacer" />
              <template v-if="!downloadOnly">
                <button class="bpd-btn" type="button" :disabled="!selectedPages.size" @click="queueSelected(true)">{{ t('player.play_next') }}</button>
                <button class="bpd-btn" type="button" :disabled="!selectedPages.size" @click="queueSelected(false)">{{ t('player.add_to_queue') }}</button>
              </template>
              <button
                type="button"
                class="bpd-btn"
                :class="{ 'bpd-btn--primary': downloadOnly }"
                :disabled="selectedPages.size === 0"
                @click="downloadSelected"
              >
                <MovIcon name="download" :size="15" />
                <span>{{ selectedPages.size ? `${t('download.download')} · ${selectedPages.size}` : t('download.download') }}</span>
              </button>
              <button
                v-if="!downloadOnly"
                type="button"
                class="bpd-btn bpd-btn--primary"
                :disabled="selectedPages.size === 0"
                @click="onAddToPlaylistClick"
              >
                <MovIcon name="addlist" :size="15" />
                <span>{{ selectedPages.size > 0 ? `${t('player.add_to_playlist')} · ${selectedPages.size}` : t('player.add_to_playlist') }}</span>
              </button>
            </template>
            <template v-else>
              <button type="button" class="bpd-btn" @click="onPlayAllClick">
                <MovIcon name="play" :size="13" />
                <span>{{ t('bili_parts.play_all_count', { count: pages.length }) }}</span>
              </button>
              <div class="bpd-footer-spacer" />
              <button type="button" class="bpd-btn bpd-btn--primary" @click="onCollectAllClick">
                <MovIcon name="addlist" :size="15" />
                <span>{{ t('bili_parts.collect_all') }}</span>
              </button>
            </template>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped lang="scss">
.bpd-overlay {
  position: fixed;
  inset: 0;
  background: rgba(11, 9, 8, 0.72);
  -webkit-backdrop-filter: blur(6px);
  backdrop-filter: blur(6px);
  z-index: 1100;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.bpd-modal {
  width: min(100%, 640px);
  max-height: 84vh;
  background: var(--mov-surface, #1d1a17);
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.12));
  border-radius: var(--mov-radius-card, 12px);
  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.56);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: var(--mov-text, #f5ece2);
}

.bpd-header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px 16px 14px 18px;
  border-bottom: 1px solid var(--mov-line, rgba(255, 255, 255, 0.08));
}

.bpd-cover {
  position: relative;
  width: 48px;
  height: 48px;
  border-radius: var(--mov-radius-artwork, 8px);
  overflow: hidden;
  flex: none;
  background: var(--mov-base, #141210);
  display: flex;
  align-items: center;
  justify-content: center;

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.bpd-title-text {
  flex: 1;
  min-width: 0;

  h3 {
    font: 600 15px/1.32 var(--mov-serif, inherit);
    color: var(--mov-text, #f5ece2);
    margin: 0 0 3px;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    cursor: pointer;

    &.expanded {
      display: block;
    }
  }
}

.bpd-count {
  font-size: 12px;
  color: var(--mov-sub, rgba(245, 236, 226, 0.62));
  font-variant-numeric: tabular-nums;

  &.error {
    color: var(--md-error);
  }
}

.bpd-mode-btn {
  height: 30px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.14));
  background: transparent;
  color: var(--mov-low, #e6d8c9);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  flex: none;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-text, #fff);
  }

  &.active {
    background: var(--mov-tint, rgba(229, 195, 139, 0.16));
    border-color: color-mix(in srgb, var(--mov-gold, #e5c38b) 48%, transparent);
    color: var(--mov-gold, #e5c38b);
  }
}

.bpd-close-btn {
  width: 32px;
  height: 32px;
  border: none;
  background: transparent;
  color: var(--mov-sub, rgba(245, 236, 226, 0.62));
  cursor: pointer;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-text, #fff);
  }
}

.bpd-search-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-bottom: 1px solid var(--mov-line, rgba(255, 255, 255, 0.06));
}

.bpd-search {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.12));
  background: var(--mov-base, rgba(0, 0, 0, 0.2));
  color: var(--mov-sub, rgba(245, 236, 226, 0.62));

  input {
    flex: 1;
    min-width: 0;
    border: 0;
    background: transparent;
    outline: none;
    color: var(--mov-text, #f5ece2);
    font-size: 13px;

    &::placeholder {
      color: var(--mov-sub, rgba(245, 236, 226, 0.5));
    }
  }
}

.bpd-search-clear {
  border: 0;
  background: none;
  color: inherit;
  cursor: pointer;
  display: inline-flex;
  padding: 2px;

  &:hover {
    color: var(--mov-text, #fff);
  }
}

.bpd-locate-btn {
  height: 34px;
  padding: 0 11px;
  border-radius: 8px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.12));
  background: transparent;
  color: var(--mov-low, #e6d8c9);
  font-size: 12.5px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
  flex: none;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-gold, #e5c38b);
  }
}

.bpd-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 48px 24px;
  color: var(--mov-sub, rgba(245, 236, 226, 0.62));
  font-size: 13.5px;
  text-align: center;
}

.bpd-state-title {
  margin: 0;
  color: var(--mov-low, #e6d8c9);
  font-size: 14px;
  font-weight: 500;
}

.bpd-state-desc {
  margin: 0;
  font-size: 12.5px;
  color: var(--mov-sub, rgba(245, 236, 226, 0.62));
  max-width: 420px;
  word-break: break-word;
}

.bpd-spinner {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: 2px solid var(--mov-line, rgba(255, 255, 255, 0.16));
  border-top-color: var(--mov-gold, #e5c38b);
  animation: bpd-spin 0.8s linear infinite;
}

@keyframes bpd-spin {
  to { transform: rotate(360deg); }
}

.bpd-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px 10px;
}

.bpd-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 10px;
  border-radius: 8px;
  cursor: pointer;
  border-bottom: 1px solid color-mix(in srgb, var(--mov-line, rgba(255, 255, 255, 0.08)) 55%, transparent);
  transition: background 120ms;

  &:last-child {
    border-bottom-color: transparent;
  }

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.06));
  }

  &.current {
    background: var(--mov-tint, rgba(229, 195, 139, 0.12));

    .bpd-num,
    .bpd-item-title {
      color: var(--mov-gold, #e5c38b);
    }
  }

  &.selected {
    background: var(--mov-tint, rgba(229, 195, 139, 0.16));
  }
}

.bpd-check {
  width: 17px;
  height: 17px;
  border-radius: 5px;
  border: 1.5px solid var(--mov-sub, rgba(245, 236, 226, 0.55));
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  color: var(--mov-gold-ink, var(--mov-accent-ink, #351f0c));
  transition: background 120ms, border-color 120ms;

  &.checked {
    background: var(--mov-gold, var(--mov-accent, #ffbc83));
    border-color: var(--mov-gold, var(--mov-accent, #ffbc83));
  }
}

.bpd-num {
  width: 34px;
  flex: none;
  font-size: 12px;
  color: var(--mov-sub, rgba(245, 236, 226, 0.58));
  font-variant-numeric: tabular-nums;
  display: inline-flex;
  align-items: center;
  justify-content: flex-start;
}

.bpd-item-title {
  flex: 1;
  min-width: 0;
  font-size: 13.5px;
  color: var(--mov-text, #f5ece2);
  line-height: 1.42;
  word-break: break-word;
}

.bpd-item-duration {
  font-size: 12px;
  color: var(--mov-sub, rgba(245, 236, 226, 0.56));
  font-variant-numeric: tabular-nums;
  flex: none;
}

.bpd-orig-btn {
  flex: none;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.14));
  background: transparent;
  color: var(--mov-gold, #e5c38b);
  border-radius: 999px;
  padding: 2px 8px;
  font-size: 11px;
  cursor: pointer;

  &:hover {
    background: var(--mov-tint, rgba(229, 195, 139, 0.16));
  }
}

.bpd-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 11px 18px;
  border-top: 1px solid var(--mov-line, rgba(255, 255, 255, 0.08));
  background: var(--mov-rail-bg, var(--mov-base, #171412));
}

.bpd-footer-spacer {
  flex: 1;
}


.bpd-btn {
  height: 32px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.14));
  background: var(--mov-surface, rgba(255, 255, 255, 0.05));
  color: var(--mov-text, #f5ece2);
  border-radius: 8px;
  padding: 0 13px;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;

  &:hover:not(:disabled) {
    background: var(--mov-hover, rgba(255, 255, 255, 0.1));
  }

  &--primary {
    background: var(--mov-gold, var(--mov-accent, #ffbc83));
    color: var(--mov-gold-ink, var(--mov-accent-ink, #351f0c));
    border-color: transparent;
    font-weight: 600;

    &:hover:not(:disabled) {
      filter: brightness(1.06);
      background: var(--mov-gold, var(--mov-accent, #ffbc83));
    }
  }

  &:disabled {
    opacity: 0.35;
    cursor: not-allowed;
  }
}

.parts-dialog-fade-enter-active,
.parts-dialog-fade-leave-active {
  transition: opacity 180ms ease;
}
.parts-dialog-fade-enter-from,
.parts-dialog-fade-leave-to {
  opacity: 0;
}
</style>
