<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { extractVideoTitle } from '@/modules/playback/biliParts'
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

const { t } = useI18n()
const router = useRouter()
const player = usePlayerStore()
const ws = useMovWorkspaceStore()
const inspector = useSourceInspectorStore()
const toast = useToastStore()

const EST_ROW_HEIGHT = 148
const OVERSCAN_ROWS = 6
const BOTTOM_PRELOAD_PX = 640

const scrollEl = ref<HTMLElement | null>(null)
const scrollTop = ref(0)
const rowHeights = ref<number[]>([])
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

// 行高测量：仅当变化 >1px 才更新
const rowObserver = new ResizeObserver(entries => {
  let changed = false
  for (const entry of entries) {
    const index = Number((entry.target as HTMLElement).dataset.rowIndex || -1)
    if (index < 0) continue
    const height = Math.max(48, Math.round(entry.contentRect.height))
    if (Math.abs((rowHeights.value[index] || EST_ROW_HEIGHT) - height) > 1) {
      rowHeights.value[index] = height
      changed = true
    }
  }
  if (changed) rowHeights.value = [...rowHeights.value]
})

function observeRow(el: Element | null, index: number) {
  if (!(el instanceof HTMLElement)) return
  el.dataset.rowIndex = String(index)
  rowObserver.observe(el)
}

function unobserveAll() {
  rowObserver.disconnect()
}

// 切歌：释放旧测量与滚动位置
watch(
  () => inspector.identityKey,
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
  if (value >= 100_000_000) return `${(value / 100_000_000).toFixed(1)}亿`
  if (value >= 10_000) return `${(value / 10_000).toFixed(1)}万`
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

const chaptersCollapsed = ref(false)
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

const expandedDesc = ref(false)
const commentsOpen = ref(false)
const part = ref<number | null>(null)
const isNeteaseCurrent = computed(() => isNeteaseTrack(player.currentTrack))
const isYouTubeCurrent = computed(() => hasYouTubeOriginal(player.currentTrack))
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
  inspector.bindTrack(track)
  if (priorKey !== inspector.identityKey) { commentsOpen.value = false; expandedDesc.value = false }
  part.value = null
  neteaseMeta.value = { album: null, artists: [], fee: null }
  if (!track) return
  if (inspector.isBilibili) {
    try {
      const target = await videoTarget(track)
      if (token === version) part.value = target.page
    } catch { /* A missing source page is unknown, never the visible queue index. */ }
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
  inspector.requestComments()
}
const commentTotal = computed(() => inspector.commentList.total)
const replyOf = (rpid: string) => inspector.replyThreads[rpid]
</script>

<template>
  <section class="si" aria-label="Source Inspector">
    <header class="source-summary" data-testid="source-summary">
      <div class="source-heading">
        <h2>{{ inspector.isBilibili ? '投稿简介' : (isYouTubeCurrent ? 'YouTube' : (isNeteaseCurrent ? '网易云音乐' : '曲目来源')) }}</h2>
        <button v-if="inspector.isBilibili" class="external" @click="openOriginal(player.currentTrack)">
          <MovIcon name="out" :size="14" />
          <span>打开 B 站原视频</span>
        </button>
        <button v-else-if="isYouTubeCurrent" class="external" @click="openYouTubeOriginal(player.currentTrack)">
          <MovIcon name="out" :size="14" />
          <span>打开 YouTube 原视频</span>
        </button>
        <button v-else-if="isNeteaseCurrent" class="external" @click="openNeteaseAlbum">
          <MovIcon name="album" :size="14" />
          <span>查看专辑</span>
        </button>
      </div>
      <template v-if="inspector.isBilibili">
        <h3 class="source-title">{{ inspector.info?.title || extractVideoTitle(player.currentTrack) }}</h3>
        <div class="source-current"><b v-if="part">P{{ part }}</b> {{ player.currentTrack?.title }}</div>
        <p v-if="inspector.info?.desc" class="source-desc" :class="{ expanded: expandedDesc }">
          <template v-for="(seg,i) in descSegments(inspector.info.desc)" :key="i">
            <button v-if="seg.positionMs !== null" class="si-timestamp" @click="seekTo(seg.positionMs)">{{ seg.text }}</button>
            <template v-else>{{ seg.text }}</template>
          </template>
        </p>
        <p v-else-if="inspector.infoStatus === 'error'" class="source-status">简介未载入 <button @click="inspector.retryInfo()">重试</button></p>
        <p v-else-if="inspector.infoStatus === 'loading'" class="source-status">正在读取简介…</p>
        <div class="source-facts">
          <span v-if="inspector.info?.owner">UP · {{ inspector.info.owner }}</span>
          <time v-if="inspector.info?.pubdate">{{ formatDate(inspector.info.pubdate) }}</time>
          <button v-if="inspector.info?.desc" @click="expandedDesc = !expandedDesc">{{ expandedDesc ? '收起简介' : '完整简介' }}</button>
          <button @click="openComments()">评论<span v-if="(inspector.info?.statReply ?? commentTotal) > 0"> · {{ formatCount(inspector.info?.statReply ?? commentTotal) }}</span></button>
        </div>
      </template>
      <template v-else-if="isYouTubeCurrent">
        <h3 class="source-title">{{ player.currentTrack?.title }}</h3>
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
            <span class="source-netease-label">专辑</span>
            <button type="button" class="source-netease-link" @click="openNeteaseAlbum">
              <MovIcon name="album" :size="14" />
              <span>{{ neteaseAlbumDisplay || '查看所属专辑' }}</span>
            </button>
          </div>
          <div class="source-netease-row">
            <span class="source-netease-label">歌手</span>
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
              <span>{{ player.currentTrack?.artist || '查看歌手' }}</span>
            </button>
          </div>
        </div>
      </template>
      <p v-else class="source-status">{{ player.currentTrack?.artist || '当前来源未提供投稿简介' }}</p>
    </header>
    <section
      v-if="inspector.isBilibili && inspector.chapters.length > 0"
      class="source-chapters"
      aria-label="章节"
    >
      <div class="chapters-header">
        <button
          type="button"
          class="chapters-toggle"
          @click="chaptersCollapsed = !chaptersCollapsed"
        >
          <span class="chapters-title">章节</span>
          <span class="chapters-count">{{ inspector.chapters.length }}</span>
          <span class="material-symbols-rounded chapters-chevron" :class="{ collapsed: chaptersCollapsed }">expand_more</span>
        </button>
      </div>
      <div v-if="!chaptersCollapsed" class="chapters-list">
        <button
          v-for="(chapter, idx) in inspector.chapters"
          :key="`${chapter.startSeconds}-${idx}`"
          type="button"
          class="chapter-row"
          :class="{ active: idx === activeChapterIndex }"
          @click="seekTo(chapter.startSeconds * 1000)"
        >
          <span class="chapter-time">{{ formatChapterTime(chapter.startSeconds) }}</span>
          <span class="chapter-label">{{ chapter.label }}</span>
        </button>
      </div>
    </section>
    <div class="si-queue"><QueuePanel embedded /></div>
    <aside v-if="commentsOpen && inspector.isBilibili" class="comment-overlay" aria-label="评论">
      <div class="source-heading"><h2>评论</h2><button @click="commentsOpen=false" aria-label="关闭评论">关闭 ×</button></div>
      <div ref="scrollEl" class="si-list" @scroll="onScroll">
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
              <template v-for="(seg, i) in commentSegments(row.item.message)" :key="i">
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
                v-if="row.item.rcount > 0"
                class="si-reply-toggle"
                @click="inspector.toggleReplies(row.item)"
              >
                {{
                  replyOf(row.item.rpid) && replyOf(row.item.rpid)!.status !== 'collapsed'
                    ? t('source.hideReplies')
                    : t('source.viewReplies', { count: row.item.rcount })
                }}
              </button>
            </div>

            <!-- 回复区（默认自动拉取并展开） -->
            <div
              v-if="replyOf(row.item.rpid) && replyOf(row.item.rpid)!.status !== 'collapsed'"
              class="si-replies"
            >
              <div
                v-if="replyOf(row.item.rpid)!.status === 'loading'"
                class="si-reply-state"
              >
                <span class="material-symbols-rounded spinning">progress_activity</span>
                <span>加载回复中...</span>
              </div>
              <div
                v-else-if="replyOf(row.item.rpid)!.status === 'error' && replyOf(row.item.rpid)!.items.length === 0"
                class="si-reply-state"
              >
                <span>{{ t('source.loadFailed') }}</span>
                <button class="si-retry-btn si-retry-btn--small" @click="inspector.toggleReplies(row.item); inspector.toggleReplies(row.item)">
                  {{ t('source.retry') }}
                </button>
              </div>
              <template v-else>
                <div
                  v-for="reply in replyOf(row.item.rpid)!.items"
                  :key="reply.rpid"
                  class="si-reply"
                >
                  <span class="si-uname">{{ reply.uname || t('source.anonymous') }}</span>
                  <p class="si-message">
                    <template v-for="(seg, i) in commentSegments(reply.message)" :key="i">
                      <button
                        v-if="seg.positionMs !== null"
                        class="si-timestamp"
                        @click="seekTo(seg.positionMs)"
                      >{{ seg.text }}</button>
                      <template v-else>{{ seg.text }}</template>
                    </template>
                  </p>
                </div>
                <button
                  v-if="replyOf(row.item.rpid)!.hasMore && (replyOf(row.item.rpid)!.status === 'ready' || replyOf(row.item.rpid)!.status === 'error')"
                  class="si-reply-more"
                  @click="inspector.loadMoreReplies(row.item.rpid)"
                >
                  {{ t('source.loadMoreReplies') }}
                </button>
                <div v-if="replyOf(row.item.rpid)!.status === 'loading_more'" class="si-reply-state">
                  <span class="material-symbols-rounded spinning">progress_activity</span>
                </div>
              </template>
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
  padding-right: 8px;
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
  color: rgba(255, 255, 255, 0.5);
  text-align: center;
}
.si-empty .material-symbols-rounded { font-size: 32px; }

.si-retry-btn {
  border: 1px solid rgba(255, 255, 255, 0.2);
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  border-radius: 8px;
  padding: 6px 16px;
  cursor: pointer;
  font-size: 13px;
}
.si-retry-btn:hover { background: rgba(255, 255, 255, 0.14); }
.si-retry-btn--small { padding: 2px 10px; font-size: 11px; }

.si-viewport { position: relative; }

.si-comment {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  display: flex;
  gap: 10px;
  padding: 10px 4px 10px 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  content-visibility: auto;
  contain-intrinsic-size: auto 148px;
}

.si-avatar { width: 36px; height: 36px; border-radius: 50%; object-fit: cover; flex-shrink: 0; }
.si-avatar--fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.1);
  color: rgba(255, 255, 255, 0.6);
  font-size: 22px;
}

.si-comment-body { flex: 1; min-width: 0; }
.si-comment-head { display: flex; align-items: baseline; gap: 8px; }
.si-uname { font-size: 13px; font-weight: 500; color: var(--md-on-surface); }
.si-ctime { font-size: 11px; color: var(--md-on-surface-variant); opacity: 0.72; }

.si-message {
  font-size: 13px;
  line-height: 1.65;
  color: var(--md-on-surface);
  opacity: 0.9;
  margin: 4px 0;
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

.si-comment-foot { display: flex; align-items: center; gap: 12px; }
.si-like { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: var(--md-on-surface-variant); }
.si-like .material-symbols-rounded { font-size: 14px; }

.si-reply-toggle {
  border: none;
  background: transparent;
  color: var(--mov-gold, var(--md-primary));
  font-size: 12px;
  cursor: pointer;
  padding: 0;
}
.si-reply-toggle:hover { text-decoration: underline; }

.si-replies {
  margin-top: 8px;
  padding-left: 10px;
  border-left: 2px solid var(--md-outline-variant);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.si-reply .si-message { margin: 2px 0 0; font-size: 12px; }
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
  color: rgba(255, 255, 255, 0.5);
}
.si-footer-state--end { opacity: 0.7; }
.spinning { animation: si-spin 1s linear infinite; }
@keyframes si-spin { to { transform: rotate(360deg); } }

.si { position:relative; width:100%; min-width:0; padding:0 0 0 20px; color:var(--np-on-surface,var(--md-on-surface)); }
.source-summary { flex:none; max-height:43%; overflow:auto; margin:0 0 12px; padding:4px 4px 14px; border-bottom:1px solid var(--md-outline-variant); }
.source-heading,.source-facts { display:flex; align-items:center; gap:12px; }
.source-heading { justify-content:space-between; }
.source-heading h2 { margin:0; font-size:16px; font-weight:650; }
.source-heading button,.source-facts button,.source-status button { color:var(--np-primary,var(--md-primary)); background:none; border:0; padding:5px 0; cursor:pointer; }
.source-heading .external { display:inline-flex; align-items:center; gap:6px; padding:5px 10px; border:1px solid var(--md-outline); border-radius:6px; white-space:nowrap; font-size:12.5px; }
.source-title { margin:12px 0 6px; font-family:Georgia,"Noto Serif CJK SC",serif; font-size:clamp(17px,1.4vw,23px); line-height:1.28; overflow-wrap:anywhere; }
.source-current,.source-facts,.source-status,.source-desc { font-size:13px; line-height:1.5; color:var(--np-on-surface-variant,var(--md-on-surface-variant)); }
.source-current b { color:var(--np-primary,var(--md-primary)); }
.source-desc { margin:8px 0; white-space:pre-line; overflow:hidden; display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; }
.source-desc.expanded { display:block; }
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
  border:1px solid var(--md-outline-variant);
  background:rgba(255,255,255,0.04);
  color:var(--mov-gold, var(--np-primary, var(--md-primary)));
  font-size:12.5px;
  line-height:1.35;
  text-align:left;
  cursor:pointer;
  transition:background 0.14s, border-color 0.14s;
}
.source-netease-link span { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.source-netease-link:hover {
  background:rgba(255,255,255,0.1);
  border-color:var(--mov-gold, var(--np-primary, var(--md-primary)));
}
.comment-overlay { position:absolute; inset:0; padding:12px; background:var(--mov-panel-bg,var(--md-surface-container)); z-index:3; display:flex; flex-direction:column; min-height:0; }
.source-chapters {
  flex: none;
  margin: 0 0 10px;
  padding: 0 4px 10px;
  border-bottom: 1px solid var(--md-outline-variant);
}
.chapters-header {
  display: flex;
  align-items: center;
  margin-bottom: 4px;
}
.chapters-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  background: none;
  border: 0;
  padding: 2px 0;
  color: var(--np-on-surface, var(--md-on-surface));
  cursor: pointer;
}
.chapters-title {
  font-size: 13.5px;
  font-weight: 600;
}
.chapters-count {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--mov-tint, color-mix(in srgb, var(--md-primary) 16%, transparent));
  color: var(--mov-gold, var(--md-primary));
  font-variant-numeric: tabular-nums;
}
.chapters-chevron {
  font-size: 17px;
  color: var(--np-on-surface-variant, var(--md-on-surface-variant));
  transition: transform 160ms ease;
}
.chapters-chevron.collapsed {
  transform: rotate(-90deg);
}
.chapters-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 176px;
  overflow-y: auto;
  padding-right: 4px;
}
.chapter-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  width: 100%;
  text-align: left;
  background: transparent;
  border: 0;
  border-radius: 6px;
  padding: 6px 8px;
  cursor: pointer;
  color: var(--np-on-surface, var(--md-on-surface));
  transition: background 140ms ease, color 140ms ease;
}
.chapter-row:hover {
  background: var(--mov-hover, rgba(255, 255, 255, 0.08));
}
.chapter-row.active {
  background: var(--mov-tint, color-mix(in srgb, var(--md-primary) 16%, transparent));
}
.chapter-row.active .chapter-label {
  color: var(--mov-gold, var(--md-primary));
  font-weight: 600;
}
.chapter-time {
  flex: none;
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--mov-gold, var(--md-primary));
  min-width: 40px;
}
.chapter-label {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  line-height: 1.38;
  overflow-wrap: anywhere;
}
.si-queue { padding:0; }
</style>
