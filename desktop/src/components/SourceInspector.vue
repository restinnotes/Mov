<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import {
  extractTrackBvid,
  extractTrackCid,
  extractVideoTitle,
  fetchBiliVideoPages,
} from '@/modules/playback/biliParts'
import {
  hasYouTubeOriginal,
  openOriginal,
  openYouTubeOriginal,
  videoTarget,
} from '@/modules/sourceInspector/openOriginal'
import {
  extractKnownNeteaseFee,
  isNeteaseTrack,
  navigateToNeteaseAlbum,
  navigateToNeteaseArtist,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
  resolveNeteaseAccessTag,
  resolveNeteaseTrackMetadata,
  type NeteaseArtistRef,
  type NeteaseTrackMetadata,
} from '@/modules/netease/navigation'
import { displayAlbum, usePlayerStore } from '@/stores/player'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import { useToastStore } from '@/stores/toast'
import { splitTimestampSegments } from '@/modules/markers'
import QueuePanel from './QueuePanel.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import type { BiliCommentItem } from '@/modules/sourceInspector/types'

const props = defineProps<{
  /** 全屏播放页模式：启用 820px 以下紧凑简介网格与章节/队列并排布局 */
  inListen?: boolean
}>()

const { t, locale } = useI18n()
const router = useRouter()
const player = usePlayerStore()
const ws = useMovWorkspaceStore()
const inspector = useSourceInspectorStore()
const toast = useToastStore()

const EST_ROW_HEIGHT = 172
const OVERSCAN_ROWS = 6
const BOTTOM_PRELOAD_PX = 640

const scrollEl = ref<HTMLElement | null>(null)
const scrollTop = ref(0)
const rowHeights = ref<number[]>([])
const observedRowEls = new Map<number, HTMLElement>()
let scrollRaf = 0

const items = computed(() => inspector.commentList.items)
const durationMs = computed(() => player.currentTrack?.durationMs ?? 0)

const offsets = computed(() => {
  const list = items.value
  const heights = rowHeights.value
  const result = new Array<number>(list.length + 1)
  result[0] = 0
  for (let i = 0; i < list.length; i += 1) {
    result[i + 1] = result[i] + (heights[i] || EST_ROW_HEIGHT)
  }
  return result
})

const totalHeight = computed(() => offsets.value[offsets.value.length - 1] ?? 0)

function findStartIndex(offset: number): number {
  const table = offsets.value
  let low = 0
  let high = table.length - 1
  while (low < high) {
    const mid = (low + high + 1) >> 1
    if (table[mid] <= offset) low = mid
    else high = mid - 1
  }
  return Math.min(low, Math.max(0, items.value.length - 1))
}

const visibleRange = computed(() => {
  const el = scrollEl.value
  const viewHeight = el?.clientHeight ?? 800
  const top = Math.max(0, scrollTop.value - OVERSCAN_ROWS * EST_ROW_HEIGHT)
  const bottom = scrollTop.value + viewHeight + OVERSCAN_ROWS * EST_ROW_HEIGHT
  const start = Math.max(0, findStartIndex(top) - 0)
  let end = start
  const table = offsets.value
  while (end < items.value.length && table[end] < bottom) end += 1
  return { start, end: Math.min(items.value.length, end + 1) }
})

const visibleRows = computed(() =>
  items.value.slice(visibleRange.value.start, visibleRange.value.end).map((item, offset) => ({
    item,
    index: visibleRange.value.start + offset,
    top: offsets.value[visibleRange.value.start + offset] ?? 0,
  })),
)

function onScroll() {
  if (scrollRaf) return
  scrollRaf = requestAnimationFrame(() => {
    scrollRaf = 0
    const el = scrollEl.value
    if (!el) return
    scrollTop.value = el.scrollTop
    // 接近底部自动加载下一页
    if (el.scrollTop + el.clientHeight > el.scrollHeight - BOTTOM_PRELOAD_PX) {
      inspector.loadMore()
    }
  })
}

function measureRowHeight(el: HTMLElement, entry?: ResizeObserverEntry): number {
  const borderBox = entry?.borderBoxSize
  if (borderBox && borderBox.length > 0 && borderBox[0].blockSize > 0) {
    return Math.max(56, Math.ceil(borderBox[0].blockSize))
  }
  const rectHeight = el.getBoundingClientRect().height
  return Math.max(56, Math.ceil(rectHeight || el.offsetHeight || EST_ROW_HEIGHT))
}

// 行高测量：按完整 border-box 高度（含 padding 与 border）测量，避免评论行重叠
const rowObserver = new ResizeObserver(entries => {
  let changed = false
  for (const entry of entries) {
    const el = entry.target as HTMLElement
    const index = Number(el.dataset.rowIndex || -1)
    if (index < 0) continue
    const height = measureRowHeight(el, entry)
    if (Math.abs((rowHeights.value[index] || EST_ROW_HEIGHT) - height) > 1) {
      rowHeights.value[index] = height
      changed = true
    }
  }
  if (changed) rowHeights.value = [...rowHeights.value]
})

function observeRow(el: Element | null, index: number) {
  const prev = observedRowEls.get(index)
  if (prev && prev !== el) {
    rowObserver.unobserve(prev)
    observedRowEls.delete(index)
  }
  if (!(el instanceof HTMLElement)) return
  el.dataset.rowIndex = String(index)
  observedRowEls.set(index, el)
  rowObserver.observe(el)
}

function unobserveAll() {
  rowObserver.disconnect()
  observedRowEls.clear()
}

// 切歌或切换排序：释放旧测量与滚动位置
watch(
  () => [inspector.identityKey, inspector.commentSort],
  () => {
    unobserveAll()
    rowHeights.value = []
    scrollTop.value = 0
    if (scrollEl.value) scrollEl.value.scrollTop = 0
    void nextTick(() => {
      scrollTop.value = scrollEl.value?.scrollTop ?? 0
    })
  },
)

watch(
  () => items.value.length,
  () => {
    const el = scrollEl.value
    if (el && el.scrollTop + el.clientHeight > el.scrollHeight - BOTTOM_PRELOAD_PX) {
      inspector.loadMore()
    }
  },
)

onMounted(() => {
  scrollTop.value = scrollEl.value?.scrollTop ?? 0
})

onUnmounted(() => {
  if (scrollRaf) cancelAnimationFrame(scrollRaf)
  unobserveAll()
})

function seekTo(positionMs: number) {
  if (!Number.isFinite(positionMs) || positionMs < 0) return
  void player.seekTo(Math.round(positionMs))
}

function commentSegments(message: string) {
  return splitTimestampSegments(message, durationMs.value || null)
}

function descSegments(desc: string) {
  return splitTimestampSegments(desc, durationMs.value || null)
}

function formatCount(value?: number | null): string {
  if (value === undefined || value === null || !Number.isFinite(value) || value < 0) return '–'
  if (locale.value.startsWith('zh') || locale.value.startsWith('ja')) {
    if (value >= 100_000_000) return `${(value / 100_000_000).toFixed(1)}${t('common.hundred_million')}`
    if (value >= 10_000) return `${(value / 10_000).toFixed(1)}${t('common.ten_thousand')}`
    return String(value)
  }
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`
  if (value >= 1_000) return `${(value / 1_000).toFixed(1)}K`
  return String(value)
}

function formatDate(pubdate: number): string {
  if (!pubdate || pubdate <= 0) return '–'
  try {
    return new Date(pubdate * 1000).toLocaleDateString()
  } catch {
    return '–'
  }
}

function formatTime(timestamp: number): string {
  if (!timestamp || timestamp <= 0) return ''
  try {
    return new Date(timestamp * 1000).toLocaleString()
  } catch {
    return ''
  }
}

function formatChapterTime(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds))
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  return h > 0
    ? `${h}:${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`
    : `${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`
}

const activeChapterIndex = computed(() => {
  const list = inspector.chapters
  if (!list.length) return -1
  const currentSec = Math.floor((player.interpolatedPositionMs || 0) / 1000)
  let active = -1
  for (let i = 0; i < list.length; i += 1) {
    if (list[i].startSeconds <= currentSec) active = i
    else break
  }
  return active
})

const hasChapters = computed(() => inspector.isBilibili && inspector.chapters.length > 0)
const descEl = ref<HTMLElement | null>(null)
const descToggleBtnRef = ref<HTMLButtonElement | null>(null)
const chaptersListRef = ref<HTMLElement | null>(null)

const expandedDesc = ref(false)
const commentsOpen = ref(false)
const part = ref<number | null>(null)
const currentPartOriginal = ref<string | null>(null)
const showingOriginalPart = ref(false)
const originalCommentIds = ref<Set<string>>(new Set())
const commentInput = ref('')
const displayedInfo = computed(() => inspector.displayedInfo)
const submissionTitle = computed(() => displayedInfo.value?.title || extractVideoTitle(player.currentTrack) || '')

function toggleExpandedDesc() {
  expandedDesc.value = !expandedDesc.value
  void nextTick(() => {
    descToggleBtnRef.value?.focus({ preventScroll: true })
  })
}

function locateCurrentChapter() {
  const sc = chaptersListRef.value
  if (!sc) return
  const cur = sc.querySelector<HTMLElement>('.chapter-row.active')
  if (cur) {
    sc.scrollTop = Math.max(0, cur.offsetTop - (sc.clientHeight - cur.offsetHeight) / 2)
  }
}

defineExpose({ locateCurrentChapter })
const currentPartDisplay = computed(() => {
  if (showingOriginalPart.value && currentPartOriginal.value) return currentPartOriginal.value
  return player.currentTrack?.title || ''
})
const hasOriginalPart = computed(() => {
  const orig = currentPartOriginal.value?.trim()
  const cur = player.currentTrack?.title?.trim()
  return Boolean(orig && cur && orig !== cur)
})

function hasOriginalComment(item: BiliCommentItem): boolean {
  const orig = item.originalMessage?.trim()
  return Boolean(orig && orig !== item.message.trim())
}

function commentDisplayText(item: BiliCommentItem): string {
  if (hasOriginalComment(item) && originalCommentIds.value.has(item.rpid)) {
    return item.originalMessage!
  }
  return item.message
}

function toggleOriginalComment(rpid: string) {
  const next = new Set(originalCommentIds.value)
  if (next.has(rpid)) next.delete(rpid)
  else next.add(rpid)
  originalCommentIds.value = next
}

const isNeteaseCurrent = computed(() => isNeteaseTrack(player.currentTrack))
const isQqCurrent = computed(() => inspector.isQq)
const isYouTubeCurrent = computed(() => hasYouTubeOriginal(player.currentTrack))
const composerPlaceholder = computed(() => {
  if (inspector.replyTarget) return t('source.replyPlaceholder', { name: inspector.replyTarget.targetUserName })
  if (inspector.isNetease) return t('source.neteaseCommentPlaceholder')
  if (inspector.isQq) return t('source.qqCommentPlaceholder')
  return t('source.commentPlaceholder')
})

async function submitComment() {
  const text = commentInput.value.trim()
  if (!text || inspector.sending) return
  const wasReply = !!inspector.replyTarget
  const res = await inspector.sendComment(text)
  if (res.ok) {
    commentInput.value = ''
    toast.show(wasReply ? t('source.replySent') : t('source.commentSent'))
  } else {
    toast.show(res.error || t('source.sendCommentFailed'))
  }
}
const neteaseMeta = ref<NeteaseTrackMetadata>({ album: null, artists: [], fee: null })
const neteaseAccessTag = computed(() =>
  resolveNeteaseAccessTag(neteaseMeta.value.fee ?? extractKnownNeteaseFee(player.currentTrack)),
)
const neteaseAlbumDisplay = computed(() => {
  if (neteaseMeta.value.album?.name) return neteaseMeta.value.album.name
  const raw = player.currentTrack?.album || ''
  return raw ? displayAlbum(raw) : ''
})
let version = 0
watch(() => player.currentTrack, async track => {
  const token = ++version
  const priorKey = inspector.identityKey
  const savedDescScroll = expandedDesc.value && descEl.value ? descEl.value.scrollTop : 0
  inspector.bindTrack(track)
  if (priorKey !== inspector.identityKey) {
    commentsOpen.value = false
    expandedDesc.value = false
    commentInput.value = ''
    originalCommentIds.value = new Set()
    if (descEl.value) descEl.value.scrollTop = 0
  } else if (savedDescScroll > 0) {
    void nextTick(() => {
      if (descEl.value) descEl.value.scrollTop = savedDescScroll
    })
  }
  part.value = null
  showingOriginalPart.value = false
  const payloadOrigPart = typeof track?.syncPayload?.originalPart === 'string'
    ? track.syncPayload.originalPart.trim()
    : ''
  currentPartOriginal.value = payloadOrigPart || null
  neteaseMeta.value = { album: null, artists: [], fee: null }
  if (!track) return
  if (inspector.isBilibili) {
    try {
      const target = await videoTarget(track)
      if (token === version) part.value = target.page
    } catch { /* A missing source page is unknown, never the visible queue index. */ }
    if (!currentPartOriginal.value) {
      const bvid = extractTrackBvid(track)
      const cid = extractTrackCid(track)
      if (bvid) {
        try {
          const pages = await fetchBiliVideoPages(bvid)
          if (token === version && pages.length > 1) {
            const matched = (cid ? pages.find(p => p.cid === cid) : null)
              || (part.value ? pages.find(p => p.page === part.value) : null)
            if (matched?.originalPart?.trim()) {
              currentPartOriginal.value = matched.originalPart.trim()
            }
          }
        } catch { /* ignore */ }
      }
    }
  } else if (isNeteaseTrack(track)) {
    try {
      const meta = await resolveNeteaseTrackMetadata(track)
      if (token === version) neteaseMeta.value = meta
    } catch { /* fallback click handlers still retry on demand */ }
  }
}, { immediate: true })

function openNeteaseAlbum() {
  if (neteaseMeta.value.album) {
    void navigateToNeteaseAlbum(neteaseMeta.value.album.id, router, ws)
    return
  }
  void openNeteaseTrackAlbum(player.currentTrack, router, ws, toast)
}

function openNeteaseArtist(artist?: NeteaseArtistRef) {
  if (artist) {
    void navigateToNeteaseArtist(artist, router, ws)
    return
  }
  void openNeteaseTrackArtist(player.currentTrack, router, ws, toast)
}
function openComments() {
  commentsOpen.value = true
  scrollTop.value = 0
  inspector.requestComments()
  void nextTick(() => {
    if (scrollEl.value) scrollEl.value.scrollTop = 0
    scrollTop.value = scrollEl.value?.scrollTop ?? 0
  })
}
const commentTotal = computed(() => inspector.commentList.total)
const replyOf = (rpid: string) => inspector.replyThreads[rpid]
</script>

<template>
  <section class="si" :class="{ 'si--listen': props.inListen }" :aria-label="t('source.panelLabel')">
    <header
      class="source-summary"
      :class="{ expanded: expandedDesc, 'has-chapters': hasChapters }"
      data-testid="source-summary"
    >
      <div class="source-heading" :class="{ 'source-heading--bili': inspector.isBilibili }">
        <h3 v-if="inspector.isBilibili" class="source-title source-title--inline" :title="submissionTitle">{{ submissionTitle }}</h3>
        <h2 v-else>{{ isYouTubeCurrent ? 'YouTube' : (isNeteaseCurrent ? t('source.netease') : (isQqCurrent ? t('qq.source') : t('source.trackSource'))) }}</h2>
        <span v-if="!inspector.isBilibili" class="source-heading-grow" />
        <div v-if="inspector.isBilibili" class="source-top-actions">
          <button
            v-if="inspector.info?.isTranslated"
            type="button"
            class="source-top-link"
            :disabled="inspector.originalInfoLoading"
            @click="inspector.toggleOriginalInfo()"
          >
            <span>{{ inspector.originalInfoLoading ? t('source.loadingOriginal') : (inspector.showingOriginalInfo ? t('source.showTranslation') : t('source.viewOriginal')) }}</span>
          </button>
          <button
            type="button"
            class="source-top-link"
            @click="openComments()"
          >
            <MovIcon name="comment" :size="15" />
            <span>{{ (displayedInfo?.statReply ?? commentTotal) > 0 ? `${t('source.comments')} ${formatCount(displayedInfo?.statReply ?? commentTotal)}` : t('source.comments') }}</span>
          </button>
          <button
            type="button"
            class="source-top-link"
            :title="t('source.openBiliOriginal')"
            @click="openOriginal(player.currentTrack)"
          >
            <MovIcon name="out" :size="15" />
            <span>{{ t('source.originalVideo') }}</span>
          </button>
        </div>
        <button v-else-if="isYouTubeCurrent" type="button" class="source-top-link" @click="openYouTubeOriginal(player.currentTrack)">
          <MovIcon name="out" :size="15" />
          <span>{{ t('source.openYouTubeOriginal') }}</span>
        </button>
        <button v-else-if="isNeteaseCurrent" type="button" class="source-top-link" @click="openNeteaseAlbum">
          <MovIcon name="album" :size="15" />
          <span>{{ t('source.viewAlbum') }}</span>
        </button>
      </div>
      <template v-if="inspector.isBilibili">
        <div v-if="hasOriginalPart" class="source-current">
          <b v-if="part">P{{ part }}</b>
          <span>{{ currentPartDisplay }}</span>
          <button
            type="button"
            class="si-orig-toggle"
            @click="showingOriginalPart = !showingOriginalPart"
          >{{ showingOriginalPart ? t('source.translated') : t('source.original') }}</button>
        </div>
        <div
          v-if="displayedInfo?.desc"
          id="si-description"
          ref="descEl"
          class="source-desc mov-scroll"
          :class="{ expanded: expandedDesc }"
          :tabindex="expandedDesc ? 0 : -1"
        >
          <template v-for="(seg, i) in descSegments(displayedInfo.desc)" :key="i">
            <button v-if="seg.positionMs !== null" type="button" class="si-timestamp" @click="seekTo(seg.positionMs)">{{ seg.text }}</button>
            <template v-else>{{ seg.text }}</template>
          </template>
        </div>
        <p v-else-if="inspector.infoStatus === 'error'" class="source-status">{{ t('source.introLoadFailed') }} <button type="button" @click="inspector.retryInfo()">{{ t('source.retry') }}</button></p>
        <p v-else-if="inspector.infoStatus === 'loading'" class="source-status">{{ t('source.loadingIntro') }}</p>
        <button
          v-if="displayedInfo?.desc"
          ref="descToggleBtnRef"
          type="button"
          class="desc-toggle"
          aria-controls="si-description"
          :aria-expanded="expandedDesc"
          @click="toggleExpandedDesc"
        >
          <span>{{ expandedDesc ? t('source.collapseIntro') : t('source.fullIntro') }}</span>
          <MovIcon :name="expandedDesc ? 'up' : 'down'" :size="15" />
        </button>
      </template>
      <template v-else-if="isYouTubeCurrent">
        <h3 class="source-title" :title="player.currentTrack?.title">{{ player.currentTrack?.title }}</h3>
        <div class="source-facts">
          <span v-if="player.currentTrack?.artist">{{ player.currentTrack.artist }}</span>
          <span v-if="player.currentTrack?.album">{{ displayAlbum(player.currentTrack.album) }}</span>
        </div>
      </template>
      <template v-else-if="isNeteaseCurrent">
        <div class="source-netease-meta">
          <div v-if="neteaseAccessTag" class="source-netease-vip">
            <NeteaseVipBadge :fee="neteaseMeta.fee ?? extractKnownNeteaseFee(player.currentTrack)" />
            <span>{{ neteaseAccessTag.description }}</span>
          </div>
          <div class="source-netease-row">
            <span class="source-netease-label">{{ t('source.album') }}</span>
            <button type="button" class="source-netease-link" @click="openNeteaseAlbum">
              <MovIcon name="album" :size="14" />
              <span>{{ neteaseAlbumDisplay || t('source.viewBelongingAlbum') }}</span>
            </button>
          </div>
          <div class="source-netease-row">
            <span class="source-netease-label">{{ t('source.artist') }}</span>
            <div v-if="neteaseMeta.artists.length > 0" class="source-netease-artists">
              <button
                v-for="artist in neteaseMeta.artists"
                :key="artist.id"
                type="button"
                class="source-netease-link"
                @click="openNeteaseArtist(artist)"
              >
                <MovIcon name="artist" :size="14" />
                <span>{{ artist.name }}</span>
              </button>
            </div>
            <button
              v-else
              type="button"
              class="source-netease-link"
              @click="openNeteaseArtist()"
            >
              <MovIcon name="artist" :size="14" />
              <span>{{ player.currentTrack?.artist || t('source.viewArtist') }}</span>
            </button>
          </div>
          <div class="source-facts">
            <button type="button" @click="openComments()">{{ t('source.comments') }}<span v-if="commentTotal > 0"> · {{ formatCount(commentTotal) }}</span></button>
          </div>
        </div>
      </template>
      <template v-else-if="isQqCurrent">
        <h3 class="source-title" :title="player.currentTrack?.title">{{ player.currentTrack?.title }}</h3>
        <div class="source-facts">
          <span v-if="player.currentTrack?.artist">{{ player.currentTrack.artist }}</span>
          <span v-if="player.currentTrack?.album">{{ displayAlbum(player.currentTrack.album) }}</span>
          <button type="button" @click="openComments()">{{ t('source.comments') }}<span v-if="commentTotal > 0"> · {{ formatCount(commentTotal) }}</span></button>
        </div>
      </template>
      <p v-else class="source-status">{{ player.currentTrack?.artist || t('source.noIntroAvailable') }}</p>
    </header>
    <div class="si-lists" :class="{ 'has-chapters': hasChapters }">
      <section
        v-if="hasChapters"
        class="source-chapters"
        :aria-label="t('source.chapters')"
      >
        <div class="chapters-header">
          <h2 class="chapters-title">{{ t('source.chapters') }}</h2>
          <span class="chapters-pos">
            {{ activeChapterIndex >= 0 ? `${activeChapterIndex + 1} / ${inspector.chapters.length}` : inspector.chapters.length }}
          </span>
          <span class="chapters-grow" />
          <button
            type="button"
            class="chapters-locate-btn"
            :title="t('source.locateCurrentChapter')"
            :aria-label="t('source.locateCurrentChapter')"
            :disabled="activeChapterIndex < 0"
            @click="locateCurrentChapter"
          >
            <MovIcon name="target" :size="15" />
          </button>
        </div>
        <div ref="chaptersListRef" class="chapters-list mov-scroll">
          <button
            v-for="(chapter, idx) in inspector.chapters"
            :key="`${chapter.startSeconds}-${idx}`"
            type="button"
            class="chapter-row"
            :class="{ active: idx === activeChapterIndex }"
            :title="chapter.label"
            @click="seekTo(chapter.startSeconds * 1000)"
          >
            <time class="chapter-time">{{ formatChapterTime(chapter.startSeconds) }}</time>
            <span class="chapter-label">{{ chapter.label }}</span>
          </button>
        </div>
      </section>
      <div class="si-queue">
        <QueuePanel embedded :compact-with-chapters="props.inListen && hasChapters" />
      </div>
    </div>
    <aside v-if="commentsOpen && inspector.hasComments" class="comment-overlay" :aria-label="t('source.comments')">
      <div class="source-heading">
        <div class="comment-overlay-title">
          <h2>{{ t('source.comments') }}</h2>
          <div v-if="!inspector.isBilibili" class="comment-sort-tabs">
            <button
              type="button"
              class="comment-sort-tab"
              :class="{ active: inspector.commentSort === 'featured' }"
              @click="inspector.setCommentSort('featured')"
            >{{ t('source.sortFeatured') }}</button>
            <button
              type="button"
              class="comment-sort-tab"
              :class="{ active: inspector.commentSort === 'latest' }"
              @click="inspector.setCommentSort('latest')"
            >{{ t('source.sortLatest') }}</button>
          </div>
        </div>
        <button type="button" class="comment-close-btn" @click="commentsOpen=false" :aria-label="t('source.closeComments')">{{ t('common.close') }} ×</button>
      </div>
      <div ref="scrollEl" class="si-list mov-scroll" @scroll="onScroll">
      <!-- 2. 评论区 -->
      <div v-if="inspector.commentsStatus === 'INITIAL_LOADING'" class="si-empty">
        <span class="material-symbols-rounded spinning">progress_activity</span>
        <p>{{ t('source.loading') }}</p>
      </div>

      <div v-else-if="inspector.commentsStatus === 'ERROR' && items.length === 0" class="si-empty">
        <span class="material-symbols-rounded">error</span>
        <p>{{ t('source.loadFailed') }}</p>
        <button class="si-retry-btn" @click="inspector.retry()">{{ t('source.retry') }}</button>
      </div>

      <div v-else-if="items.length === 0" class="si-empty">
        <span class="material-symbols-rounded">forum</span>
        <p>{{ t('source.noComments') }}</p>
      </div>

      <div v-else class="si-viewport" :style="{ height: `${totalHeight}px` }">
        <article
          v-for="row in visibleRows"
          :key="row.item.rpid"
          :ref="(el) => observeRow(el as Element | null, row.index)"
          class="si-comment"
          :style="{ transform: `translateY(${row.top}px)` }"
        >
          <img
            v-if="row.item.avatar"
            class="si-avatar"
            :src="row.item.avatar"
            referrerpolicy="no-referrer"
            alt=""
            loading="lazy"
          />
          <span v-else class="si-avatar si-avatar--fallback material-symbols-rounded">person</span>
          <div class="si-comment-body">
            <div class="si-comment-head">
              <span class="si-uname">{{ row.item.uname || t('source.anonymous') }}</span>
              <span class="si-ctime">{{ formatTime(row.item.ctime) }}</span>
            </div>
            <p class="si-message">
              <template v-for="(seg, i) in commentSegments(commentDisplayText(row.item))" :key="i">
                <button
                  v-if="seg.positionMs !== null"
                  class="si-timestamp"
                  @click="seekTo(seg.positionMs)"
                >{{ seg.text }}</button>
                <template v-else>{{ seg.text }}</template>
              </template>
            </p>
            <div class="si-comment-foot">
              <span class="si-like">
                <span class="material-symbols-rounded">thumb_up</span>
                {{ formatCount(row.item.like) }}
              </span>
              <button
                v-if="hasOriginalComment(row.item)"
                type="button"
                class="si-reply-toggle"
                @click="toggleOriginalComment(row.item.rpid)"
              >
                {{ originalCommentIds.has(row.item.rpid) ? t('source.translated') : t('source.original') }}
              </button>
              <button
                v-if="row.item.rcount > 0 || (row.item.repliesPreview?.length ?? 0) > 0"
                class="si-reply-toggle"
                @click="inspector.toggleReplies(row.item)"
              >
                {{
                  replyOf(row.item.rpid) && replyOf(row.item.rpid)!.status !== 'collapsed'
                    ? t('source.hideReplies')
                    : t('source.viewReplies', { count: Math.max(row.item.rcount, row.item.repliesPreview?.length ?? 0) })
                }}
              </button>
              <button
                class="si-reply-toggle"
                @click="inspector.setReplyTarget({ rootRpid: row.item.rpid, parentRpid: row.item.rpid, targetUserName: row.item.uname || t('source.anonymous') })"
              >{{ t('source.reply') }}</button>
            </div>

            <!-- 回复预览（线程尚未建立时的前排回复兜底展示；用户手动收起后不再重复显示） -->
            <div
              v-if="row.item.repliesPreview?.length && !replyOf(row.item.rpid)"
              class="si-replies"
            >
              <div
                v-for="preview in row.item.repliesPreview"
                :key="preview.rpid"
                class="si-reply"
              >
                <div class="si-reply-head">
                  <span class="si-uname">{{ preview.uname || t('source.anonymous') }}</span>
                  <span v-if="preview.ctime" class="si-ctime">{{ formatTime(preview.ctime) }}</span>
                  <button
                    v-if="hasOriginalComment(preview)"
                    type="button"
                    class="si-orig-toggle"
                    @click="toggleOriginalComment(preview.rpid)"
                  >{{ originalCommentIds.has(preview.rpid) ? t('source.translated') : t('source.original') }}</button>
                </div>
                <p class="si-message">
                  <template v-for="(seg, i) in commentSegments(commentDisplayText(preview))" :key="i">
                    <button
                      v-if="seg.positionMs !== null"
                      class="si-timestamp"
                      @click="seekTo(seg.positionMs)"
                    >{{ seg.text }}</button>
                    <template v-else>{{ seg.text }}</template>
                  </template>
                </p>
              </div>
            </div>

            <!-- 回复区（默认自动展开，先展示自带预览再无缝补全楼中楼） -->
            <div
              v-if="replyOf(row.item.rpid) && replyOf(row.item.rpid)!.status !== 'collapsed'"
              class="si-replies"
            >
              <div
                v-for="reply in replyOf(row.item.rpid)!.items"
                :key="reply.rpid"
                class="si-reply"
              >
                <div class="si-reply-head">
                  <span class="si-uname">{{ reply.uname || t('source.anonymous') }}</span>
                  <span v-if="reply.ctime" class="si-ctime">{{ formatTime(reply.ctime) }}</span>
                  <button
                    v-if="hasOriginalComment(reply)"
                    type="button"
                    class="si-orig-toggle"
                    @click="toggleOriginalComment(reply.rpid)"
                  >{{ originalCommentIds.has(reply.rpid) ? t('source.translated') : t('source.original') }}</button>
                </div>
                <p class="si-message">
                  <template v-for="(seg, i) in commentSegments(commentDisplayText(reply))" :key="i">
                    <button
                      v-if="seg.positionMs !== null"
                      class="si-timestamp"
                      @click="seekTo(seg.positionMs)"
                    >{{ seg.text }}</button>
                    <template v-else>{{ seg.text }}</template>
                  </template>
                </p>
              </div>
              <div
                v-if="replyOf(row.item.rpid)!.status === 'loading'"
                class="si-reply-state"
              >
                <span class="material-symbols-rounded spinning">progress_activity</span>
                <span>{{ t('source.loadingReplies') }}</span>
              </div>
              <div
                v-else-if="replyOf(row.item.rpid)!.status === 'error'"
                class="si-reply-state"
              >
                <span>{{ t('source.loadFailed') }}</span>
                <button class="si-retry-btn si-retry-btn--small" @click="inspector.retryReplies(row.item)">
                  {{ t('source.retry') }}
                </button>
              </div>
              <button
                v-if="replyOf(row.item.rpid)!.hasMore && replyOf(row.item.rpid)!.status === 'ready'"
                class="si-reply-more"
                @click="inspector.loadMoreReplies(row.item.rpid)"
              >
                {{ t('source.loadMoreReplies') }}
              </button>
              <div v-if="replyOf(row.item.rpid)!.status === 'loading_more'" class="si-reply-state">
                <span class="material-symbols-rounded spinning">progress_activity</span>
              </div>
            </div>
          </div>
        </article>
      </div>

      <div class="si-list-footer">
        <div v-if="inspector.commentsStatus === 'LOADING_MORE'" class="si-footer-state">
          <span class="material-symbols-rounded spinning">progress_activity</span>
          <span>{{ t('source.loadingMore') }}</span>
        </div>
        <div v-else-if="inspector.commentsStatus === 'END' && items.length > 0" class="si-footer-state si-footer-state--end">
          <span>{{ t('source.noMore') }}</span>
        </div>
        <div v-else-if="inspector.commentsStatus === 'ERROR' && items.length > 0" class="si-footer-state">
          <span>{{ t('source.loadFailed') }}</span>
          <button class="si-retry-btn si-retry-btn--small" @click="inspector.loadMore()">{{ t('source.retry') }}</button>
        </div>
      </div>
    </div>
      <form class="comment-composer" @submit.prevent="submitComment">
        <div v-if="inspector.replyTarget" class="comment-reply-chip">
          <span>{{ t('source.replyingTo', { name: inspector.replyTarget.targetUserName }) }}</span>
          <button type="button" @click="inspector.setReplyTarget(null)">{{ t('common.cancel') }}</button>
        </div>
        <div class="comment-composer-row">
          <input
            v-model="commentInput"
            type="text"
            class="comment-composer-input"
            :placeholder="composerPlaceholder"
            :disabled="inspector.sending"
          />
          <button
            type="submit"
            class="comment-composer-send"
            :disabled="!commentInput.trim() || inspector.sending"
          >{{ inspector.sending ? t('source.sending') : t('source.send') }}</button>
        </div>
      </form>
    </aside>
  </section>
</template>

<style scoped>
.si {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border-left: 1px solid rgba(255, 255, 255, 0.08);
  padding-left: 16px;
}

.si-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 0;
  flex-shrink: 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  margin-bottom: 8px;
}

.si-header-left {
  display: flex;
  align-items: center;
  gap: 4px;
}

.si-tab {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: none;
  background: transparent;
  color: rgba(255, 255, 255, 0.6);
  font-size: 13px;
  font-weight: 500;
  padding: 6px 10px;
  border-radius: 8px;
  cursor: pointer;
  white-space: nowrap;
}
.si-tab:hover { background: rgba(255, 255, 255, 0.08); color: #fff; }
.si-tab--active { background: rgba(255, 255, 255, 0.12); color: #fff; }
.si-tab-icon { font-size: 17px; }

.si-queue {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding-right: 8px;
}

.si-header-icon {
  font-size: 18px;
  color: var(--md-primary, #9d8df0);
}

.si-header-title {
  font-size: 14px;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.9);
}

.si-badge {
  font-size: 11px;
  font-weight: 500;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  color: rgba(255, 255, 255, 0.7);
}

.si-icon-btn {
  border: none;
  background: transparent;
  color: rgba(255, 255, 255, 0.6);
  border-radius: 8px;
  padding: 6px;
  cursor: pointer;
  display: flex;
}
.si-icon-btn:hover { background: rgba(255, 255, 255, 0.08); color: #fff; }
.si-icon-btn .material-symbols-rounded { font-size: 20px; }

.si-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 4px 10px 4px 2px;
}

.si-intro-card {
  padding: 12px 14px;
  margin-bottom: 12px;
  background: rgba(255, 255, 255, 0.04);
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.si-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
  margin: 0 0 6px;
  color: #fff;
}

.si-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.65);
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.si-owner {
  color: rgba(255, 255, 255, 0.9);
  font-weight: 500;
}

.si-dot { opacity: 0.4; }

.si-play-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--md-primary, #9d8df0);

  .material-symbols-rounded {
    font-size: 14px;
  }
}

.si-desc {
  font-size: 12.5px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  color: rgba(255, 255, 255, 0.8);
  margin: 0 0 10px;
}

.si-source-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: transparent;
  color: rgba(255, 255, 255, 0.85);
  border-radius: 6px;
  padding: 4px 10px;
  cursor: pointer;
  font-size: 11.5px;
}
.si-source-btn:hover { background: rgba(255, 255, 255, 0.08); }
.si-source-btn .material-symbols-rounded { font-size: 14px; }

.si-divider {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.7);
  padding: 6px 0 10px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  margin-bottom: 8px;

  .material-symbols-rounded {
    font-size: 16px;
    color: var(--md-primary, #9d8df0);
  }
}

.si-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 40px 16px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  text-align: center;
}
.si-empty .material-symbols-rounded { font-size: 32px; }

.si-retry-btn {
  border: 1px solid var(--mov-line, var(--md-outline-variant));
  background: var(--mov-hover, rgba(128, 128, 128, 0.1));
  color: var(--mov-text, var(--md-on-surface));
  border-radius: 8px;
  padding: 6px 16px;
  cursor: pointer;
  font-size: 13px;
}
.si-retry-btn:hover { background: var(--mov-tint, rgba(128, 128, 128, 0.16)); }
.si-retry-btn--small { padding: 2px 10px; font-size: 11px; }

.si-viewport { position: relative; }

.si-comment {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  box-sizing: border-box;
  display: flex;
  gap: 12px;
  padding: 16px 6px 16px 2px;
  border-bottom: 1px solid var(--mov-line, var(--md-outline-variant));
}

.si-avatar { width: 36px; height: 36px; margin-top: 2px; border-radius: 50%; object-fit: cover; flex-shrink: 0; }
.si-avatar--fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--mov-surface, var(--md-surface-container-high));
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-size: 22px;
}

.si-comment-body { flex: 1; min-width: 0; }
.si-comment-head { display: flex; align-items: baseline; flex-wrap: wrap; gap: 6px 10px; margin-bottom: 6px; }
.si-uname { font-size: 13.5px; font-weight: 600; color: var(--mov-text, var(--md-on-surface)); }
.si-ctime { font-size: 11.5px; color: var(--mov-sub, var(--md-on-surface-variant)); opacity: 0.76; }

.si-message {
  font-size: 13.5px;
  line-height: 1.72;
  color: var(--mov-text, var(--md-on-surface));
  opacity: 0.92;
  margin: 0 0 10px;
  word-break: break-word;
  white-space: pre-wrap;
}

.si-timestamp {
  border: none;
  background: var(--mov-tint, color-mix(in srgb, var(--md-primary) 18%, transparent));
  color: var(--mov-gold, var(--md-primary));
  border-radius: 4px;
  padding: 0 5px;
  margin: 0 1px;
  cursor: pointer;
  font-size: inherit;
  line-height: inherit;
}
.si-timestamp:hover { background: var(--mov-gold, var(--md-primary)); color: var(--mov-gold-ink, var(--md-on-primary)); }

.si-comment-foot { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 16px; }
.si-like { display: inline-flex; align-items: center; gap: 5px; font-size: 12px; color: var(--mov-sub, var(--md-on-surface-variant)); }
.si-like .material-symbols-rounded { font-size: 14px; }

.si-reply-toggle {
  border: none;
  background: transparent;
  color: var(--mov-gold, var(--md-primary));
  font-size: 12.5px;
  cursor: pointer;
  padding: 2px 0;
}
.si-reply-toggle:hover { text-decoration: underline; text-underline-offset: 3px; }

.si-replies {
  margin-top: 12px;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--mov-hover, rgba(128, 128, 128, 0.06));
  border-left: 2px solid color-mix(in srgb, var(--mov-gold, var(--md-primary)) 48%, transparent);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.si-reply + .si-reply {
  padding-top: 10px;
  border-top: 1px solid var(--mov-line, var(--md-outline-variant));
}
.si-reply .si-uname { font-size: 12.5px; }
.si-reply .si-message { margin: 0; font-size: 13px; line-height: 1.62; }
.si-reply-head { display: flex; align-items: baseline; flex-wrap: wrap; gap: 4px 8px; margin-bottom: 4px; }
.si-orig-toggle {
  margin-left: 6px;
  border: 0;
  background: transparent;
  color: var(--mov-gold, var(--md-primary));
  font-size: 11.5px;
  cursor: pointer;
  padding: 0;
  opacity: 0.85;
}
.si-orig-toggle:hover { opacity: 1; text-decoration: underline; }
.si-reply-state {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.si-reply-more {
  align-self: flex-start;
  border: none;
  background: transparent;
  color: var(--mov-gold, var(--md-primary));
  font-size: 12px;
  cursor: pointer;
  padding: 0;
}
.si-reply-more:hover { text-decoration: underline; }

.si-list-footer { padding: 12px 0 24px; }
.si-footer-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 12px;
  color: var(--mov-sub, var(--md-on-surface-variant));
}
.si-footer-state--end { opacity: 0.7; }
.spinning { animation: si-spin 1s linear infinite; }
@keyframes si-spin { to { transform: rotate(360deg); } }

.si {
  position: relative;
  width: 100%;
  min-width: 0;
  padding: 0 0 0 20px;
  color: var(--mov-text, var(--np-on-surface, var(--md-on-surface)));
  user-select: text;
}
.source-summary {
  flex: none;
  min-height: 0;
  padding: 4px 6px 14px;
  position: relative;
  border-bottom: 1px solid var(--mov-line, var(--md-outline-variant));
}
.source-heading,
.source-facts {
  display: flex;
  align-items: center;
  gap: 14px;
}
.source-heading--bili {
  align-items: flex-start;
  margin-bottom: 6px;
}
.source-title--inline {
  flex: 1;
  min-width: 0;
  margin: 0;
}
.source-heading--bili .source-top-actions {
  flex-shrink: 0;
  padding-top: 4px;
}
.source-heading h2 {
  margin: 0;
  font: 600 18px/1.35 var(--mov-serif, Georgia, "Noto Serif CJK SC", serif);
  color: var(--mov-text, var(--md-on-surface));
}
.source-heading-grow {
  flex: 1;
}
.source-top-actions {
  display: inline-flex;
  align-items: center;
  gap: 18px;
  flex: none;
}
.source-top-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--mov-gold, var(--np-primary, var(--md-primary)));
  font-size: 13px;
  background: none;
  border: 0;
  padding: 2px 0;
  cursor: pointer;
  white-space: nowrap;
}
.source-top-link:hover:not(:disabled) {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.source-top-link:disabled {
  opacity: 0.55;
  cursor: default;
}
.source-heading button:focus-visible,
.source-facts button:focus-visible,
.source-status button:focus-visible,
.desc-toggle:focus-visible,
.chapters-locate-btn:focus-visible,
.chapter-row:focus-visible {
  outline: 2px solid var(--mov-gold, var(--md-primary));
  outline-offset: -2px;
}
.source-facts button,
.source-status button {
  color: var(--mov-gold, var(--np-primary, var(--md-primary)));
  background: none;
  border: 0;
  padding: 4px 0;
  cursor: pointer;
}
.source-title {
  margin: 12px 0 7px;
  font: 600 20px/1.4 var(--mov-serif, Georgia, "Noto Serif CJK SC", serif);
  color: var(--mov-text, var(--md-on-surface));
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  overflow-wrap: anywhere;
  text-wrap: pretty;
}
.source-current,
.source-facts,
.source-status {
  font-size: 13px;
  line-height: 1.5;
  color: var(--mov-sub, var(--np-on-surface-variant, var(--md-on-surface-variant)));
}
.source-current {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}
.source-current b {
  color: var(--mov-gold, var(--np-primary, var(--md-primary)));
}
.source-desc {
  margin: 0;
  font-size: 14px;
  line-height: 1.65;
  color: var(--mov-low, var(--np-on-surface-variant, var(--md-on-surface-variant)));
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  user-select: text;
  overflow: hidden;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 4;
}
.source-desc.expanded {
  display: block;
  overflow-y: auto;
  max-height: clamp(96px, calc(85vh - 391px), 340px);
  padding-right: 6px;
}
.source-summary.has-chapters .source-desc.expanded {
  max-height: clamp(46px, calc(80vh - 460px), 180px);
}
.source-desc:focus-visible {
  outline: 1px solid var(--mov-gold, var(--md-primary));
  outline-offset: 2px;
}
.desc-toggle {
  margin-top: 7px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 22px;
  padding: 0;
  border: 0;
  background: none;
  color: var(--mov-gold, var(--np-primary, var(--md-primary)));
  font-size: 13px;
  cursor: pointer;
}
.desc-toggle:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.source-facts { flex-wrap:wrap; gap:4px 14px; }
.source-facts span { overflow-wrap:anywhere; }
.source-netease-meta { display:flex; flex-direction:column; gap:8px; margin-top:10px; }
.source-netease-vip {
  display:flex;
  align-items:center;
  gap:8px;
  padding:6px 10px;
  border-radius:7px;
  background:rgba(217, 59, 59, 0.1);
  border:1px solid rgba(224, 75, 75, 0.28);
  font-size:12px;
  line-height:1.45;
  color:var(--np-on-surface,var(--md-on-surface));
}
.source-netease-row { display:flex; align-items:flex-start; gap:10px; font-size:13px; line-height:1.45; }
.source-netease-label { flex:none; min-width:30px; padding-top:4px; font-size:12px; color:var(--np-on-surface-variant,var(--md-on-surface-variant)); }
.source-netease-artists { display:flex; flex-wrap:wrap; gap:6px; min-width:0; }
.source-netease-link {
  display:inline-flex;
  align-items:center;
  gap:5px;
  max-width:100%;
  padding:3px 9px;
  border-radius:6px;
  border:1px solid var(--mov-line, var(--md-outline-variant));
  background:var(--mov-hover, rgba(128, 128, 128, 0.06));
  color:var(--mov-gold, var(--np-primary, var(--md-primary)));
  font-size:12.5px;
  line-height:1.35;
  text-align:left;
  cursor:pointer;
  transition:background 0.14s, border-color 0.14s;
}
.source-netease-link span { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.source-netease-link:hover {
  background:var(--mov-tint, color-mix(in srgb, var(--md-primary) 12%, transparent));
  border-color:var(--mov-gold, var(--np-primary, var(--md-primary)));
}
.comment-overlay {
  position: absolute;
  inset: 0;
  padding: 16px 18px 14px;
  border-radius: 14px;
  border: 1px solid var(--mov-line, var(--md-outline-variant));
  background: var(--mov-panel-bg, var(--md-surface-container));
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.28);
  z-index: 10;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.comment-overlay > .source-heading {
  justify-content: space-between;
  padding-bottom: 12px;
  margin-bottom: 4px;
  border-bottom: 1px solid var(--mov-line, var(--md-outline-variant));
}
.comment-close-btn {
  flex: none;
  height: 30px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--mov-line, var(--md-outline-variant));
  background: var(--mov-hover, rgba(128, 128, 128, 0.06));
  color: var(--mov-low, var(--md-on-surface-variant));
  font-size: 12.5px;
  cursor: pointer;
  transition: background 0.14s, color 0.14s, border-color 0.14s;
}
.comment-close-btn:hover {
  background: var(--mov-tint, color-mix(in srgb, var(--md-primary) 12%, transparent));
  border-color: color-mix(in srgb, var(--mov-gold, var(--md-primary)) 45%, transparent);
  color: var(--mov-gold, var(--md-primary));
}
.comment-overlay-title { display:flex; align-items:center; gap:10px; }
.comment-sort-tabs { display:inline-flex; gap:4px; }
.comment-sort-tab {
  border:0;
  background:transparent;
  color:var(--np-on-surface-variant, var(--md-on-surface-variant));
  font-size:12.5px;
  padding:3px 10px;
  border-radius:999px;
  cursor:pointer;
}
.comment-sort-tab.active {
  background:var(--mov-tint, color-mix(in srgb, var(--md-primary) 16%, transparent));
  color:var(--mov-gold, var(--md-primary));
  font-weight:600;
}
.comment-composer {
  flex:none;
  padding-top:12px;
  margin-top:6px;
  border-top:1px solid var(--mov-line, var(--md-outline-variant));
  display:flex;
  flex-direction:column;
  gap:8px;
}
.comment-reply-chip {
  display:flex;
  align-items:center;
  justify-content:space-between;
  font-size:12px;
  color:var(--mov-gold, var(--md-primary));
}
.comment-reply-chip button {
  border:0;
  background:transparent;
  color:var(--np-on-surface-variant, var(--md-on-surface-variant));
  cursor:pointer;
  font-size:12px;
}
.comment-composer-row { display:flex; gap:10px; align-items:center; }
.comment-composer-input {
  flex:1;
  min-width:0;
  height:36px;
  padding:0 14px;
  border-radius:999px;
  border:1px solid var(--mov-line, var(--md-outline-variant));
  background:var(--mov-hover, rgba(128, 128, 128, 0.06));
  color:var(--mov-text, var(--np-on-surface, var(--md-on-surface)));
  font-size:13px;
}
.comment-composer-send {
  flex:none;
  height:36px;
  padding:0 16px;
  border-radius:999px;
  border:0;
  background:var(--mov-gold, var(--md-primary));
  color:var(--mov-gold-ink, var(--md-on-primary));
  font-size:12.5px;
  font-weight:600;
  cursor:pointer;
}
.comment-composer-send:disabled { opacity:0.45; cursor:not-allowed; }

.si-lists {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  min-width: 0;
}

.source-chapters {
  flex: none;
  min-width: 0;
  padding: 0 0 12px;
  border-bottom: 1px solid var(--mov-line, var(--md-outline-variant));
}
.chapters-header {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 46px;
  padding: 0 6px;
}
.chapters-title {
  margin: 0;
  font: 600 18px/1.35 var(--mov-serif, Georgia, "Noto Serif CJK SC", serif);
  color: var(--mov-text, var(--md-on-surface));
}
.chapters-pos {
  font-size: 13px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-variant-numeric: tabular-nums;
}
.chapters-grow {
  flex: 1;
}
.chapters-locate-btn {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  border: 0;
  background: transparent;
  color: var(--mov-sub, var(--md-on-surface-variant));
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.chapters-locate-btn:hover:not(:disabled) {
  background: var(--mov-hover, rgba(255, 255, 255, 0.08));
  color: var(--mov-gold, var(--md-primary));
}
.chapters-locate-btn:disabled {
  opacity: 0.35;
  cursor: default;
}
.chapters-list {
  position: relative;
  display: flex;
  flex-direction: column;
  max-height: clamp(88px, 24vh, 240px);
  overflow-y: auto;
  min-height: 0;
}
.chapter-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  height: 33px;
  flex: none;
  padding: 0 12px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--mov-text, var(--md-on-surface));
  text-align: left;
  cursor: pointer;
  transition: background 140ms ease, color 140ms ease;
}
.chapter-row:hover {
  background: var(--mov-hover, rgba(255, 255, 255, 0.064));
}
.chapter-row.active {
  background: color-mix(in srgb, var(--mov-gold, var(--md-primary)) 13%, transparent);
}
.chapter-row.active .chapter-time,
.chapter-row.active .chapter-label {
  color: var(--mov-gold, var(--md-primary));
  font-weight: 600;
}
.chapter-time {
  flex: none;
  width: 54px;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--mov-sub, var(--md-on-surface-variant));
}
.chapter-label {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.si-queue {
  flex: 1;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 0;
}

@media (min-width: 821px) and (max-height: 720px) {
  .si.si--listen .source-summary {
    padding: 0 4px 7px;
  }
  .si.si--listen .source-title {
    font-size: 16px;
    line-height: 1.3;
    margin: 6px 0;
  }
  .si.si--listen .source-desc {
    line-height: 1.45;
  }
  .si.si--listen .source-summary.has-chapters .source-desc.expanded {
    max-height: clamp(44px, calc(76vh - 395px), 125px);
  }
  .si.si--listen .chapters-header {
    min-height: 36px;
  }
  .si.si--listen .source-chapters {
    padding-bottom: 5px;
  }
  .si.si--listen .chapters-list {
    max-height: clamp(66px, calc(80vh - 380px), 132px);
  }
}

@media (max-width: 820px) {
  .si.si--listen .source-summary {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    padding: 0 2px 8px;
    gap: 4px 8px;
  }
  .si.si--listen .source-heading {
    grid-row: 1;
    grid-column: 2;
    gap: 10px;
  }
  .si.si--listen .source-heading h2,
  .si.si--listen .source-heading-grow {
    display: none;
  }
  .si.si--listen .source-top-actions {
    gap: 12px;
  }
  .si.si--listen .source-top-link {
    font-size: 12px;
    gap: 4px;
  }
  .si.si--listen .source-title {
    grid-area: 1 / 1;
    font-size: 15px;
    line-height: 1.3;
    margin: 0;
    display: block;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .si.si--listen .source-desc {
    grid-area: 2 / 1 / 3 / -1;
    padding-right: 84px;
    font-size: 12px;
    line-height: 19px;
  }
  .si.si--listen .source-summary:not(.expanded) .source-desc {
    -webkit-line-clamp: 1;
  }
  .si.si--listen .desc-toggle {
    grid-area: 2 / 2;
    justify-self: end;
    margin: 0;
    font-size: 12px;
  }
  .si.si--listen .source-summary.expanded .source-heading {
    display: none;
  }
  .si.si--listen .source-summary.expanded .desc-toggle {
    grid-area: 1 / 2;
  }
  .si.si--listen .source-summary.expanded .source-desc,
  .si.si--listen .source-summary.expanded.has-chapters .source-desc {
    grid-area: 2 / 1 / 3 / -1;
    padding-right: 4px;
    max-height: clamp(56px, calc(100vh - 485px), 220px);
  }
  .si.si--listen .source-status,
  .si.si--listen .source-facts,
  .si.si--listen .source-netease-meta {
    grid-column: 1 / -1;
  }

  .si.si--listen .si-lists.has-chapters {
    display: grid;
    grid-template-columns: 43% minmax(0, 1fr);
    gap: 10px;
    grid-template-rows: minmax(0, 1fr);
  }
  .si.si--listen .si-lists.has-chapters .source-chapters {
    border-bottom: none;
    border-right: 1px solid var(--mov-line, var(--md-outline-variant));
    padding: 0 9px 0 0;
    display: flex;
    flex-direction: column;
    min-height: 0;
  }
  .si.si--listen .si-lists.has-chapters .chapters-list {
    flex: 1;
    max-height: none;
  }
  .si.si--listen .chapters-header {
    min-height: 36px;
    gap: 6px;
    padding: 0 3px;
  }
  .si.si--listen .chapters-title {
    font-size: 15px;
  }
  .si.si--listen .chapters-pos {
    font-size: 12px;
  }
  .si.si--listen .chapter-row {
    gap: 7px;
    height: 34px;
    padding: 0 5px;
  }
  .si.si--listen .chapter-time {
    width: 38px;
    font-size: 11.5px;
  }
  .si.si--listen .chapter-label {
    font-size: 12px;
  }
}
</style>
