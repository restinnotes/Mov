<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useMovWorkspaceStore, type BiliMusicUpdateItem } from '@/stores/movWorkspace'
import { useAuthStore } from '@/stores/auth'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { biliNormalizedPlaylistRow } from '@/modules/classical/presentation'
import { openOriginal } from '@/modules/sourceInspector/openOriginal'
import {
  fetchBiliVideoPages,
  buildBiliPartTracks,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { formatTrackDuration } from '@/utils/timeFormat'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const router = useRouter()
const ws = useMovWorkspaceStore()
const auth = useAuthStore()
const player = usePlayerStore()
const toast = useToastStore()
const classical = useClassicalCatalogStore()

function feedRowDisplay(item: BiliMusicUpdateItem) {
  const fields = classical.displayForTitle(item.title)
  const row = biliNormalizedPlaylistRow(fields, item.author)
  const metaParts = [row.composer, row.performer, row.recordingInfo, row.uploader].filter(
    (s): s is string => Boolean(s),
  )
  return {
    title: row.title || item.title,
    meta: metaParts.join(' · ') || item.author,
  }
}

const showAuthorPicker = ref(false)
const showPartsDialog = ref(false)
const dialogVideo = ref<any | null>(null)
const dialogSelectAll = ref(false)

const authors = computed(() => {
  const seen = new Map<string, number>()
  for (const item of ws.feedItems) {
    if (!item.author) continue
    seen.set(item.author, (seen.get(item.author) || 0) + 1)
  }
  return Array.from(seen.entries()).map(([name, count]) => ({ name, count }))
})

const filteredItems = computed(() =>
  ws.focusedAuthor
    ? ws.feedItems.filter(item => item.author === ws.focusedAuthor)
    : ws.feedItems,
)

function feedItemToTrack(item: BiliMusicUpdateItem): TrackInfo {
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

function formatPubDate(ts: number): string {
  if (!ts) return ''
  const diffSec = Math.max(0, Math.floor(Date.now() / 1000) - ts)
  if (diffSec < 3600) return `${Math.max(1, Math.floor(diffSec / 60))} 分钟前`
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)} 小时前`
  if (diffSec < 86400 * 7) return `${Math.floor(diffSec / 86400)} 天前`
  const d = new Date(ts * 1000)
  return `${d.getMonth() + 1}-${String(d.getDate()).padStart(2, '0')}`
}

async function playFeedItem(item: BiliMusicUpdateItem) {
  const pages = await fetchBiliVideoPages(item.bvid)
  if (pages.length > 1) {
    dialogVideo.value = {
      id: `bilibili:${item.bvid}`,
      title: item.title,
      artist: item.author,
      duration_ms: item.durationMs,
      cover_url: item.cover,
      source: 'bilibili',
    }
    dialogSelectAll.value = false
    showPartsDialog.value = true
    return
  }
  const track = feedItemToTrack(item)
  if (pages.length === 1) {
    track.album = `Bilibili|${pages[0].cid}|${item.bvid}|${item.title}`
    track.syncPayload = { bvid: item.bvid, avid: item.aid, page: 1, subAudioId: String(pages[0].cid) }
  }
  player.playPreservingQueue(track)
}

function playFeedItemDirect(item: BiliMusicUpdateItem) {
  player.playPreservingQueue(feedItemToTrack(item))
}

function queueFeedItemNext(item: BiliMusicUpdateItem) {
  player.addToQueueNext(feedItemToTrack(item))
  toast.show('已加入下一首播放')
}

async function addFeedItem(item: BiliMusicUpdateItem) {
  const pages = await fetchBiliVideoPages(item.bvid)
  if (pages.length > 1) {
    dialogVideo.value = {
      id: `bilibili:${item.bvid}`,
      title: item.title,
      artist: item.author,
      duration_ms: item.durationMs,
      cover_url: item.cover,
      source: 'bilibili',
    }
    dialogSelectAll.value = true
    showPartsDialog.value = true
    return
  }
  ws.openSaveDialog(feedItemToTrack(item))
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

onMounted(() => {
  if (auth.bilibili.loggedIn && ws.feedItems.length === 0) {
    void ws.refreshMusicUpdates()
  }
})
</script>

<template>
  <div class="mov-feed-page">
    <div class="feed-head">
      <div>
        <button class="back-link" @click="router.push({ name: 'home' })">
          <MovIcon name="left" :size="16" />
          <span>返回首页</span>
        </button>
        <h1>音乐区投稿</h1>
        <p class="feed-sub">已关注 B 站 UP 主最新音乐区视频投稿（自动按音乐分区过滤）</p>
      </div>
      <div class="feed-actions">
        <button class="pill-btn" :class="{ on: Boolean(ws.focusedAuthor) }" @click="showAuthorPicker = true">
          <MovIcon name="filter" :size="15" />
          <span>{{ ws.focusedAuthor || '筛选 UP 主' }}</span>
        </button>
        <button v-if="ws.focusedAuthor" class="pill-btn" @click="ws.focusedAuthor = ''">全部 UP</button>
        <button class="pill-btn" :disabled="ws.feedLoading" @click="ws.refreshMusicUpdates(true)">
          <MovIcon name="refresh" :size="15" />
          <span>{{ ws.feedLoading ? '刷新中…' : '刷新' }}</span>
        </button>
      </div>
    </div>

    <div v-if="!auth.bilibili.loggedIn" class="feed-empty">
      <p>登录 B 站账号后，这里会同步展示你关注 UP 主的最新音乐区投稿。</p>
      <button class="gold-btn" @click="router.push({ name: 'settings' })">前往账号设置</button>
    </div>

    <div v-else-if="ws.feedError && filteredItems.length === 0" class="feed-empty">
      <p>{{ ws.feedError }}</p>
      <button class="gold-btn" @click="ws.refreshMusicUpdates(true)">重试</button>
    </div>

    <div v-else-if="filteredItems.length === 0 && !ws.feedLoading" class="feed-empty">
      <p>{{ ws.focusedAuthor ? `「${ws.focusedAuthor}」暂无最新音乐区投稿` : '暂无关注 UP 主的音乐区投稿' }}</p>
    </div>

    <div v-else class="feed-list">
      <div
        v-for="item in filteredItems"
        :key="item.bvid"
        class="feed-row"
        @click="playFeedItem(item)"
        @contextmenu.prevent="ws.openOriginalTitleDialog(feedItemToTrack(item), { submissionTitle: item.title, uploader: item.author })"
      >
        <div class="feed-thumb">
          <BilibiliCoverImage v-if="item.cover" :src="`${item.cover}@220w_138h_1c.webp`" loading="lazy">
            <MovIcon name="equal" :size="20" />
          </BilibiliCoverImage>
          <span v-if="item.durationMs > 0" class="thumb-dur">{{ formatTrackDuration(item.durationMs) }}</span>
        </div>
        <div class="feed-body">
          <div class="feed-title mov-cut2" :title="item.title">{{ feedRowDisplay(item).title }}</div>
          <div class="feed-meta">
            <span>{{ feedRowDisplay(item).meta }}</span>
            <span v-if="item.partitionName">· {{ item.partitionName }}</span>
            <span v-if="item.pubdate">· {{ formatPubDate(item.pubdate) }}</span>
          </div>
        </div>
        <div class="feed-ops">
          <button
            class="row-icon-btn"
            title="查看原标题"
            @click.stop="ws.openOriginalTitleDialog(feedItemToTrack(item), { submissionTitle: item.title, uploader: item.author })"
          >
            <MovIcon name="info" :size="15" />
          </button>
          <button
            class="mov-clip-link mini"
            title="打开 B 站原视频"
            @click.stop="openOriginal(feedItemToTrack(item))"
          >
            <MovSourceMark source="bilibili" :size="15" />
          </button>
          <button
            class="row-icon-btn"
            title="下一首播放"
            @click.stop="queueFeedItemNext(item)"
          >
            <MovIcon name="queue" :size="15" />
          </button>
          <button
            class="row-icon-btn"
            title="收藏到歌单"
            @click.stop="addFeedItem(item)"
          >
            <MovIcon name="addlist" :size="15" />
          </button>
          <button
            class="play-mini-btn"
            title="直接播放（保留当前队列）"
            @click.stop="playFeedItemDirect(item)"
          >
            <MovIcon name="play" :size="14" />
          </button>
        </div>
      </div>

      <div v-if="ws.feedHasMore" class="feed-more-wrap">
        <button class="pill-btn" :disabled="ws.feedLoading" @click="ws.loadMoreMusicUpdates()">
          {{ ws.feedLoading ? '加载中…' : '加载更多投稿' }}
        </button>
      </div>
    </div>

    <!-- 筛选 UP 主弹层 -->
    <Teleport to="body">
      <div v-if="showAuthorPicker" class="mov-modal-backdrop" @click.self="showAuthorPicker = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>按 UP 主筛选</h3>
            <button class="mov-modal-close" @click="showAuthorPicker = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="author-list mov-scroll">
            <button
              class="author-option"
              :class="{ active: !ws.focusedAuthor }"
              @click="ws.focusedAuthor = ''; showAuthorPicker = false"
            >
              <span>全部 UP 主</span>
              <small>{{ ws.feedItems.length }}</small>
            </button>
            <button
              v-for="a in authors"
              :key="a.name"
              class="author-option"
              :class="{ active: ws.focusedAuthor === a.name }"
              @click="ws.focusedAuthor = a.name; showAuthorPicker = false"
            >
              <span class="mov-trunc">{{ a.name }}</span>
              <small>{{ a.count }}</small>
            </button>
          </div>
        </div>
      </div>
    </Teleport>

    <BiliPartsDialog
      v-model:open="showPartsDialog"
      :video="dialogVideo"
      :initial-select-all="dialogSelectAll"
      @play-part="handleDialogPlayPart"
      @play-all="handleDialogPlayAll"
      @add-to-playlist="handleDialogAddToPlaylist"
    />
  </div>
</template>

<style scoped lang="scss">
.mov-feed-page {
  padding: clamp(24px, 3vh, 38px) var(--mov-side-pad) 48px;
  max-width: 1120px;
}

.feed-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 22px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--mov-line);

  h1 {
    margin: 8px 0 6px;
    font: 600 clamp(24px, 2.2vw, 32px)/1.18 var(--mov-serif);
    color: var(--mov-text);
  }
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--mov-sub);
  background: none;
  border: 0;
  padding: 0;
  cursor: pointer;

  &:hover { color: var(--mov-gold); }
}

.feed-sub {
  margin: 0;
  font-size: 13px;
  color: var(--mov-sub);
}

.feed-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.pill-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: 7px;
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 13px;
  cursor: pointer;

  &:hover:not(:disabled),
  &.on {
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);
  }

  &:disabled { opacity: 0.5; cursor: default; }
}

.gold-btn {
  height: 36px;
  padding: 0 18px;
  border-radius: 8px;
  border: 0;
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;

  &:hover { filter: brightness(1.06); }
}

.feed-empty {
  padding: 64px 20px;
  text-align: center;
  color: var(--mov-sub);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
}

.feed-list {
  display: flex;
  flex-direction: column;
}

.feed-row {
  display: grid;
  grid-template-columns: 124px minmax(0, 1fr) auto;
  gap: 16px;
  align-items: center;
  padding: 11px 10px;
  border-bottom: 1px solid var(--mov-line);
  border-radius: 7px;
  cursor: pointer;
  transition: background 0.14s;

  &:hover {
    background: var(--mov-hover);
  }
}

.feed-thumb {
  position: relative;
  width: 124px;
  aspect-ratio: 16 / 10;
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

.thumb-dur {
  position: absolute;
  right: 5px;
  bottom: 5px;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(14, 12, 10, 0.78);
  color: #f4ece3;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.feed-body {
  min-width: 0;
}

.feed-title {
  font-size: 14.5px;
  font-weight: 500;
  line-height: 1.38;
  color: var(--mov-text);
}

.feed-meta {
  margin-top: 6px;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 12.5px;
  color: var(--mov-sub);
}

.feed-ops {
  display: flex;
  align-items: center;
  gap: 6px;
}

.row-icon-btn {
  width: 30px;
  height: 30px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: none;
  border: 0;
  color: var(--mov-sub);
  cursor: pointer;

  &:hover {
    background: var(--mov-tint);
    color: var(--mov-gold);
  }
}

.play-mini-btn {
  width: 32px;
  height: 32px;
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

.feed-more-wrap {
  display: flex;
  justify-content: center;
  padding-top: 20px;
}

.author-list {
  max-height: 55vh;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.author-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 7px;
  border: 1px solid var(--mov-line);
  background: var(--mov-base);
  color: var(--mov-low);
  font-size: 13.5px;
  cursor: pointer;

  &:hover,
  &.active {
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);
  }

  small {
    color: var(--mov-sub);
    font-variant-numeric: tabular-nums;
  }
}
</style>
