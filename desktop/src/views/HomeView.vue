<script setup lang="ts">
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import { extractTrackBvid } from '@/modules/playback/biliParts'
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'

defineOptions({ name: 'HomeView' })

import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useLibraryStore } from '@/stores/library'
import { useAuthStore } from '@/stores/auth'
import { useRecommendStore } from '@/stores/recommend'
import { useHandoffStore } from '@/stores/handoff'
import { useHistoryStore } from '@/stores/history'
import { useBiliRadarStore } from '@/stores/biliRadar'
import { useMovWorkspaceStore, type BiliMusicUpdateItem, type RecentBrowsedItem } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import {
  biliNormalizedPlaylistRow,
  classicalRecentWorks,
  recentRecordingText,
  type ClassicalRecentPlayback,
} from '@/modules/classical/presentation'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import { formatTrackDuration } from '@/utils/timeFormat'
import { resolveTrackSource } from '@/utils/trackSource'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const router = useRouter()
const player = usePlayerStore()
const library = useLibraryStore()
const auth = useAuthStore()
const recommend = useRecommendStore()
const history = useHistoryStore()
const handoff = useHandoffStore()
const ws = useMovWorkspaceStore()
const radar = useBiliRadarStore()
const classical = useClassicalCatalogStore()

const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)

// 首页「更新」UP 主筛选弹层
const showAuthorPicker = ref(false)

const feedAuthors = computed(() => {
  const counts = new Map<string, number>()
  for (const item of ws.feedItems) {
    if (!item.author) continue
    counts.set(item.author, (counts.get(item.author) || 0) + 1)
  }
  return Array.from(counts.entries()).map(([name, count]) => ({ name, count }))
})

const homeFeedItems = computed(() => {
  const list = ws.focusedAuthor
    ? ws.feedItems.filter(item => item.author === ws.focusedAuthor)
    : ws.feedItems
  return list.slice(0, 4)
})

const homeRadarItems = computed(() => radar.items.slice(0, 4))

function playAllRadar() {
  if (!radar.items.length) return
  void player.playAll(radar.items.map(feedItemToTrack))
}

// 首页「最近浏览」分页（每页 3 张）
const browsedPage = ref(0)
const fallbackBrowsed = computed<RecentBrowsedItem[]>(() => {
  const items: RecentBrowsedItem[] = []
  for (const pl of recommend.userPlaylists.bilibili || []) {
    items.push({
      key: `bili:${pl.id}`,
      title: pl.name,
      coverUrl: pl.coverUrl || '',
      subtitle: pl.trackCount ? `B 站收藏 · ${pl.trackCount} 项` : 'B 站收藏夹',
      route: { name: 'bili-playlist', params: { mediaId: pl.id } },
      visitedAt: 0,
    })
  }
  for (const pl of recommend.userPlaylists.netease || []) {
    items.push({
      key: `netease:${pl.id}`,
      title: pl.name,
      coverUrl: pl.coverUrl || '',
      subtitle: pl.trackCount ? `网易云 · ${pl.trackCount} 首` : '网易云歌单',
      route: { name: 'netease-playlist', params: { id: pl.id } },
      visitedAt: 0,
    })
  }
  for (const pl of recommend.userPlaylists.youtube || []) {
    items.push({
      key: `youtube:${pl.id}`,
      title: pl.name,
      coverUrl: pl.coverUrl || '',
      subtitle: 'YouTube 歌单',
      route: { name: 'youtube-playlist', params: { browseId: pl.id } },
      visitedAt: 0,
    })
  }
  return items.slice(0, 12)
})

const browsedAll = computed<RecentBrowsedItem[]>(() =>
  ws.recentBrowsed.length > 0 ? ws.recentBrowsed : fallbackBrowsed.value,
)
const browsedTotalPages = computed(() => Math.max(1, Math.ceil(browsedAll.value.length / 3)))
const browsedVisible = computed(() => {
  const page = Math.min(browsedPage.value, browsedTotalPages.value - 1)
  return browsedAll.value.slice(page * 3, page * 3 + 3)
})

watch(browsedTotalPages, (total) => {
  if (browsedPage.value >= total) browsedPage.value = Math.max(0, total - 1)
})

// 首页「最近播放」前 4 首（严格对齐手机端 classicalRecentWorks：按 BVID/AID 去重聚合、排除正在播放的稿件，并规范化展示）
const recentPlayItems = computed(() => {
  const resumeByTrack = new Map<TrackInfo, number>()
  for (const e of history.entries) {
    resumeByTrack.set(e.track, Math.max(0, Math.round(e.resumePositionMs ?? 0)))
  }
  const works = classicalRecentWorks(
    history.entries.map(e => e.track),
    player.currentTrack,
  ).slice(0, 4)
  return works.map((recording: ClassicalRecentPlayback) => {
    const display = classical.displayForTrack(recording.track)
    const text = recentRecordingText(recording, display, classical.language)
    return {
      recording,
      track: recording.track,
      resumePositionMs: resumeByTrack.get(recording.track) ?? 0,
      title: text.title || recording.title,
      subtitle: text.subtitle || recording.track.artist || '',
    }
  })
})

function feedDisplay(item: BiliMusicUpdateItem) {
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

// 首页「我的歌单」前 6 个
const myPlaylists = computed(() => ws.railPlaylists.slice(0, 6))

function toBiliThumb(url?: string | null, suffix = '@200w_125h_1c.webp'): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}${suffix}`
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

function openBrowsed(item: RecentBrowsedItem) {
  ws.recordBrowsed({
    key: item.key,
    title: item.title,
    coverUrl: item.coverUrl,
    subtitle: item.subtitle,
    route: item.route,
  })
  void router.push(item.route as any)
}

function openLocalPlaylist(pl: { id: number; name: string; track_count: number; cover_url: string | null }) {
  ws.recordBrowsed({
    key: `local:${pl.id}`,
    title: pl.name,
    coverUrl: pl.cover_url || '',
    subtitle: `${pl.track_count} 首`,
    route: { name: 'local-playlist', params: { id: pl.id } },
  })
  void router.push({ name: 'local-playlist', params: { id: pl.id } })
}

function syncBiliHomePanels() {
  if (!auth.bilibili.loggedIn) return
  if (!recommend.userPlaylists.bilibili?.length) void recommend.fetchUserPlaylists('bilibili')
  void ws.ensureMusicUpdatesLoaded()
  void radar.ensureLoaded()
}

onMounted(() => {
  if (library.tracks.length === 0) library.restoreLastScan()
  void ws.refreshRailPlaylists()
  syncBiliHomePanels()
  if (auth.netease.loggedIn && !recommend.userPlaylists.netease?.length) {
    void recommend.fetchUserPlaylists('netease')
  }
  if (auth.youtube.loggedIn && !recommend.userPlaylists.youtube?.length) {
    void recommend.fetchUserPlaylists('youtube')
  }
})

onActivated(() => {
  void handoff.refresh()
  syncBiliHomePanels()
})

watch(() => auth.bilibili.loggedIn, (loggedIn) => {
  if (loggedIn) {
    void recommend.fetchUserPlaylists('bilibili')
    void ws.ensureMusicUpdatesLoaded()
    void radar.ensureLoaded()
  }
})
watch(() => auth.netease.loggedIn, (loggedIn) => {
  if (loggedIn) void recommend.fetchUserPlaylists('netease')
})
watch(() => auth.youtube.loggedIn, (loggedIn) => {
  if (loggedIn) void recommend.fetchUserPlaylists('youtube')
})
</script>

<template>
  <div class="mov-home">
    <div class="dash">
      <!-- 1. 左上：更新（B 站关注 UP 主音乐区投稿，对齐安卓「更新」） -->
      <section class="panel">
        <div class="panel-head">
          <div class="panel-title-group">
            <h2>更新</h2>
            <span v-if="ws.focusedAuthor" class="focus-chip" @click="ws.focusedAuthor = ''">
              {{ ws.focusedAuthor }} ×
            </span>
          </div>
          <div class="panel-ops">
            <button
              class="op-icon"
              title="只看某位 UP 主"
              :class="{ on: Boolean(ws.focusedAuthor) }"
              :disabled="!auth.bilibili.loggedIn || feedAuthors.length === 0"
              @click="showAuthorPicker = true"
            >
              <MovIcon name="filter" :size="15" />
            </button>
            <button
              class="op-icon"
              title="刷新音乐区投稿"
              :disabled="ws.feedLoading || !auth.bilibili.loggedIn"
              @click="ws.refreshMusicUpdates(true)"
            >
              <MovIcon name="refresh" :size="15" />
            </button>
            <button class="more-link" @click="router.push({ name: 'music-feed' })">
              <span>全部</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="!auth.bilibili.loggedIn" class="panel-empty">
          <p>登录哔哩哔哩，查看关注的 UP 主音乐区投稿。</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">前往账号设置</button>
        </div>

        <div v-else-if="ws.feedExpired" class="panel-empty">
          <p>{{ ws.feedError || '请重新登录哔哩哔哩' }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">前往重新登录</button>
        </div>

        <div v-else-if="ws.feedLoading && homeFeedItems.length === 0" class="panel-empty">
          <p>正在获取关注 UP 主的音乐区投稿…</p>
        </div>

        <div v-else-if="homeFeedItems.length === 0 && ws.focusedAuthor" class="panel-empty">
          <p>「{{ ws.focusedAuthor }}」近期暂无音乐区投稿</p>
          <button class="subtle-btn" @click="ws.focusedAuthor = ''">查看全部关注</button>
        </div>

        <div v-else-if="homeFeedItems.length === 0" class="panel-empty">
          <p>{{ ws.feedError || '暂无最新音乐区投稿' }}</p>
          <button class="subtle-btn" @click="ws.refreshMusicUpdates(true)">重新加载</button>
        </div>

        <div v-else class="feed-list">
          <div
            v-for="item in homeFeedItems"
            :key="item.bvid"
            class="feed-item"
            tabindex="0"
            @pointerdown.left="recordingActions?.prepare(item.bvid)"
            @dblclick="recordingActions?.activate(feedItemToTrack(item))"
            @keydown.enter.self.prevent="recordingActions?.activate(feedItemToTrack(item))"
            @contextmenu.prevent="recordingActions?.openMenu($event, feedItemToTrack(item))"
          >
            <div class="feed-thumb">
              <BilibiliCoverImage v-if="item.cover" :src="toBiliThumb(item.cover)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark source="bilibili" badge />
            </div>
            <div class="feed-info">
              <div class="feed-title mov-trunc" :title="item.title">{{ feedDisplay(item).title }}</div>
              <div class="feed-meta mov-trunc">
                {{ feedDisplay(item).meta }}
                <template v-if="item.durationMs > 0"> · {{ formatTrackDuration(item.durationMs) }}</template>
                <template v-if="item.pubdate"> · {{ formatPubDate(item.pubdate) }}</template>
              </div>
            </div>
            <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === item.bvid"
              @open="recordingActions?.openMenu($event, feedItemToTrack(item))" />
          </div>
        </div>
      </section>

      <!-- 2. 右上：推荐（来自 B 站的古典音乐推荐 / 古典雷达，对齐安卓「推荐」） -->
      <section class="panel">
        <div class="panel-head">
          <div class="panel-title-group">
            <h2>推荐</h2>
          </div>
          <div class="panel-ops">
            <button
              v-if="auth.bilibili.loggedIn && radar.items.length > 0"
              class="more-link radar-link"
              @click="playAllRadar"
            >
              全部播放
            </button>
            <button
              class="op-icon"
              title="换一批推荐"
              :disabled="radar.loading || !auth.bilibili.loggedIn"
              @click="radar.refresh()"
            >
              <MovIcon name="refresh" :size="15" />
            </button>
            <button class="more-link" @click="router.push({ name: 'bili-radar' })">
              <span>{{ radar.items.length > 0 ? '全部' : '查看' }}</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="!auth.bilibili.loggedIn" class="panel-empty">
          <p>登录哔哩哔哩，从你的首页推荐与收听历史中发现古典音乐视频。</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">前往账号设置</button>
        </div>

        <div v-else-if="radar.expired" class="panel-empty">
          <p>{{ radar.message || '请重新登录哔哩哔哩' }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">前往重新登录</button>
        </div>

        <div v-else-if="radar.loading && homeRadarItems.length === 0" class="panel-empty">
          <p>正在筛选来自哔哩哔哩的古典音乐推荐…</p>
        </div>

        <div v-else-if="homeRadarItems.length === 0" class="panel-empty">
          <p>{{ radar.message || '来自哔哩哔哩的古典音乐视频' }}</p>
          <button class="subtle-btn" :disabled="radar.loading" @click="radar.refresh()">
            {{ radar.failed ? '重试' : '换一批' }}
          </button>
        </div>

        <div v-else class="feed-list">
          <p v-if="radar.message" class="panel-note" role="status">{{ radar.message }}</p>
          <div
            v-for="item in homeRadarItems"
            :key="item.bvid"
            class="feed-item"
            tabindex="0"
            @pointerdown.left="recordingActions?.prepare(item.bvid)"
            @dblclick="recordingActions?.activate(feedItemToTrack(item))"
            @keydown.enter.self.prevent="recordingActions?.activate(feedItemToTrack(item))"
            @contextmenu.prevent="recordingActions?.openMenu($event, feedItemToTrack(item))"
          >
            <div class="feed-thumb">
              <BilibiliCoverImage v-if="item.cover" :src="toBiliThumb(item.cover)" loading="lazy">
                <MovIcon name="equal" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="16" />
              <MovSourceMark source="bilibili" badge />
            </div>
            <div class="feed-info">
              <div class="feed-title mov-trunc" :title="item.title">{{ feedDisplay(item).title }}</div>
              <div class="feed-meta mov-trunc">
                {{ feedDisplay(item).meta }}
                <template v-if="item.durationMs > 0"> · {{ formatTrackDuration(item.durationMs) }}</template>
                <template v-if="item.pubdate"> · {{ formatPubDate(item.pubdate) }}</template>
              </div>
            </div>
            <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === item.bvid"
              @open="recordingActions?.openMenu($event, feedItemToTrack(item))" />
          </div>
        </div>
      </section>

      <!-- 3. 左中：最近播放（紧凑列表 + B 站外链 + 收藏） -->
      <section class="panel">
        <div class="panel-head">
          <h2>最近播放</h2>
          <div class="panel-ops">
            <button class="more-link" @click="router.push({ name: 'recent' })">
              <span>全部</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <button v-if="handoff.remote && handoff.estimate" class="handoff" @click="handoff.takeOver()">
          <MovIcon name="play" :size="20" />
          <span class="recent-info">
            <span class="recent-title mov-trunc">{{ handoff.remote.track.title }}</span>
            <span class="recent-meta mov-trunc">
              {{ handoff.remote.device === 'android' ? '手机' : '其他电脑' }}{{ handoff.estimate.live ? '正在播放 · 约' : '上次播放 · ' }}{{ formatTrackDuration(handoff.estimate.positionMs) }} · 在此继续
            </span>
          </span>
        </button>
        <div v-if="recentPlayItems.length === 0 && !handoff.remote" class="panel-empty">
          <p>暂无播放记录。去探索页搜索曲目，或从媒体库中点播一首开始聆听。</p>
          <button class="subtle-btn" @click="router.push({ name: 'explore' })">前往探索</button>
        </div>

        <div v-else class="recent-list">
          <div
            v-for="(item, idx) in recentPlayItems"
            :key="`${item.recording.key}:${idx}`"
            class="recent-row"
            :class="{ playing: player.currentTrack?.id === item.track.id }"
            tabindex="0"
            @pointerdown.left="recordingActions?.prepare(extractTrackBvid(item.track))"
            @dblclick="recordingActions?.activate(item.track)"
            @keydown.enter.self.prevent="recordingActions?.activate(item.track)"
            @contextmenu.prevent="recordingActions?.openMenu($event, item.track)"
          >
            <div class="recent-cover">
              <BilibiliCoverImage v-if="item.track.coverUrl" :src="toBiliThumb(item.track.coverUrl, '@120w_120h_1c.webp')" loading="lazy">
                <MovIcon name="equal" :size="15" />
              </BilibiliCoverImage>
              <MovIcon v-else name="equal" :size="15" />
              <MovSourceMark :source="resolveTrackSource(item.track)" badge />
            </div>
            <div class="recent-info">
              <div class="recent-title mov-trunc" :title="item.track.title">{{ item.title }}</div>
              <div class="recent-meta mov-trunc">
                {{ item.subtitle || '未知演奏者' }}
                <template v-if="item.resumePositionMs >= 5000"> · 续播 {{ formatTrackDuration(item.resumePositionMs) }}</template>
                <template v-else-if="item.track.durationMs > 0"> · {{ formatTrackDuration(item.track.durationMs) }}</template>
              </div>
            </div>
            <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === extractTrackBvid(item.track)"
              @open="recordingActions?.openMenu($event, item.track)" />
          </div>
        </div>
      </section>

      <!-- 4. 右中：最近浏览（3 列卡片 + 翻页） -->
      <section class="panel">
        <div class="panel-head">
          <h2>{{ ws.recentBrowsed.length > 0 ? '最近浏览' : '收藏夹与歌单' }}</h2>
          <div class="panel-ops">
            <button
              class="op-icon"
              title="上一页"
              :disabled="browsedPage <= 0"
              @click="browsedPage = Math.max(0, browsedPage - 1)"
            >
              <MovIcon name="left" :size="15" />
            </button>
            <button
              class="op-icon"
              title="下一页"
              :disabled="browsedPage >= browsedTotalPages - 1"
              @click="browsedPage = Math.min(browsedTotalPages - 1, browsedPage + 1)"
            >
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="browsedVisible.length === 0" class="panel-empty">
          <p>打开过的歌单、收藏夹和专辑会固定在这里，方便随时续听。</p>
          <button class="subtle-btn" @click="router.push({ name: 'library' })">浏览媒体库</button>
        </div>

        <div v-else class="card-grid3">
          <button
            v-for="item in browsedVisible"
            :key="item.key"
            class="sq-card"
            @click="openBrowsed(item)"
          >
            <div class="sq-cover">
              <BilibiliCoverImage v-if="item.coverUrl" :src="toBiliThumb(item.coverUrl, '@320w_320h_1c.webp')" loading="lazy">
                <MovIcon name="queue" :size="24" />
              </BilibiliCoverImage>
              <MovIcon v-else name="queue" :size="24" />
            </div>
            <div class="sq-title mov-trunc" :title="item.title">{{ item.title }}</div>
            <div class="sq-sub mov-trunc">{{ item.subtitle }}</div>
          </button>
        </div>
      </section>

      <!-- 5. 底部通栏：我的歌单（6 列方形封面卡） -->
      <section class="panel panel-wide">
        <div class="panel-head">
          <h2>我的歌单</h2>
          <div class="panel-ops">
            <button class="more-link" @click="router.push({ name: 'library' })">
              <span>全部</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="myPlaylists.length === 0" class="panel-empty">
          <p>还没有Mov. 歌单。可以在媒体库中新建歌单，或通过 WebDAV 同步手机端歌单。</p>
          <button class="subtle-btn" @click="router.push({ name: 'library' })">打开媒体库</button>
        </div>

        <div v-else class="card-grid6">
          <button
            v-for="pl in myPlaylists"
            :key="pl.id"
            class="sq-card"
            @click="openLocalPlaylist(pl)"
          >
            <div class="sq-cover">
              <BilibiliCoverImage v-if="pl.cover_url" :src="toBiliThumb(pl.cover_url, '@320w_320h_1c.webp')" loading="lazy">
                <MovIcon name="queue" :size="24" />
              </BilibiliCoverImage>
              <MovIcon v-else name="queue" :size="24" />
            </div>
            <div class="sq-title mov-trunc" :title="pl.name">{{ pl.name }}</div>
            <div class="sq-sub">{{ pl.track_count }} 首</div>
          </button>
        </div>
      </section>
    </div>

    <!-- 按 UP 主筛选弹窗 -->
    <Teleport to="body">
      <div v-if="showAuthorPicker" class="mov-modal-backdrop" @click.self="showAuthorPicker = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>只看某位 UP 主</h3>
            <button class="mov-modal-close" @click="showAuthorPicker = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="author-picker-list mov-scroll">
            <button
              class="author-option"
              :class="{ active: !ws.focusedAuthor }"
              @click="ws.focusedAuthor = ''; showAuthorPicker = false"
            >
              <span>全部关注 UP 主</span>
              <small>{{ ws.feedItems.length }}</small>
            </button>
            <button
              v-for="a in feedAuthors"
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

    <MovRecordingActions ref="recordingActions" />
  </div>
</template>

<style scoped lang="scss">
.mov-home {
  padding: clamp(22px, 3.2vh, 38px) var(--mov-side-pad) 44px;
  user-select: none;
}

.dash {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: clamp(24px, 3vw, 44px) var(--mov-gap);
  align-items: start;
}

.panel {
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.panel-wide {
  grid-column: 1 / -1;
}

.panel-note {
  margin: 0 0 6px;
  padding: 0 8px;
  font-size: 12px;
  color: var(--mov-sub);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 12px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--mov-line);

  h2 {
    margin: 0;
    font: 600 clamp(18px, 1.45vw, 22px)/1.2 var(--mov-serif);
    color: var(--mov-text);
    letter-spacing: -0.2px;
  }
}

.panel-title-group {
  display: flex;
  white-space: nowrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.more-link.radar-link {
  color: var(--mov-gold);
  background: var(--mov-tint);
  padding-inline: 9px;
}

.focus-chip {
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--mov-tint);
  color: var(--mov-gold);
  cursor: pointer;
  white-space: nowrap;
}

.panel-ops {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: none;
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
  transition: background 0.14s, color 0.14s;

  &:hover:not(:disabled),
  &.on {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }

  &:disabled {
    opacity: 0.35;
    cursor: default;
  }
}

.more-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 28px;
  padding: 0 6px 0 8px;
  border-radius: 6px;
  font-size: 12.5px;
  color: var(--mov-sub);
  background: none;
  border: 0;
  cursor: pointer;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }
}

.panel-empty {
  padding: 32px 18px;
  border-radius: 8px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  text-align: center;
  color: var(--mov-sub);
  font-size: 13px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;

  p {
    margin: 0;
    line-height: 1.5;
  }
}

.subtle-btn {
  height: 30px;
  padding: 0 14px;
  border-radius: 6px;
  border: 1px solid color-mix(in srgb, var(--mov-gold) 35%, transparent);
  background: var(--mov-tint);
  color: var(--mov-gold);
  font-size: 12.5px;
  cursor: pointer;

  &:hover {
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
  }
}

/* 左上：新更新列表 */
.feed-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.feed-item {
  user-select: none;
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr) 28px;
  align-items: center;
  gap: 12px;
  padding: 8px 8px;
  border-radius: 7px;
  cursor: pointer;
  transition: background 0.14s;

  &:hover {
    background: var(--mov-hover);
  }
}

.feed-thumb {
  position: relative;
  width: 72px;
  height: 46px;
  border-radius: 5px;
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

.feed-info {
  min-width: 0;
}

.feed-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--mov-text);
}

.feed-meta {
  font-size: 12px;
  color: var(--mov-sub);
  margin-top: 3px;
}

/* 最近浏览：3 列方形封面网格；我的歌单：通栏 6 列网格 */
.card-grid3 {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.card-grid6 {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 14px;
}

.sq-card {
  display: flex;
  flex-direction: column;
  text-align: left;
  background: none;
  border: 0;
  padding: 0;
  cursor: pointer;
  min-width: 0;

  &:hover {
    .sq-cover {
      border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
      transform: translateY(-2px);
    }
    .sq-title {
      color: var(--mov-gold);
    }
  }
}

.sq-cover {
  width: 100%;
  aspect-ratio: 1;
  border-radius: 8px;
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

.sq-title {
  margin-top: 8px;
  font-size: 13px;
  font-weight: 500;
  color: var(--mov-text);
  transition: color 0.14s;
}

.sq-sub {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--mov-sub);
}

/* 左下：最近播放紧凑行 */
.handoff {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 12px;
  margin-bottom: 8px;
  text-align: left;
  color: inherit;
  background: color-mix(in srgb, currentColor 6%, transparent);
  border-radius: 12px;
  cursor: pointer;
  &:hover { background: color-mix(in srgb, currentColor 11%, transparent); }
  .recent-info > span { display: block; }
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.recent-row {
  user-select: none;
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) 28px;
  align-items: center;
  gap: 12px;
  padding: 7px 8px;
  border-radius: 7px;
  cursor: pointer;
  transition: background 0.14s;

  &:hover {
    background: var(--mov-hover);
  }

  &.playing .recent-title {
    color: var(--mov-gold);
  }
}

.recent-cover {
  position: relative;
  width: 44px;
  height: 44px;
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

.recent-info {
  min-width: 0;
}

.recent-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--mov-text);
}

.recent-meta {
  font-size: 12px;
  color: var(--mov-sub);
  margin-top: 3px;
}

.author-picker-list {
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

@media (max-width: 1180px) {
  .card-grid6 {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 1020px) {
  .dash {
    grid-template-columns: 1fr;
  }
}
</style>
