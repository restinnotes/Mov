<script setup lang="ts">
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import MovSyncStatusPill from '@/components/mov/MovSyncStatusPill.vue'
import { extractTrackBvid } from '@/modules/playback/biliParts'
import { displayPlaylistName } from '@/modules/library/shelves'
import { computed, onActivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'

defineOptions({ name: 'HomeView' })

import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useLibraryStore } from '@/stores/library'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import { useRecommendStore } from '@/stores/recommend'
import { useHandoffStore } from '@/stores/handoff'
import { useHistoryStore } from '@/stores/history'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { useMovWorkspaceStore, type BiliMusicUpdateItem, type RecentBrowsedItem } from '@/stores/movWorkspace'
import { useClassicalCatalogStore, getObservedBiliEvidence } from '@/stores/classicalCatalog'
import {
  formatTopicDisplayLabel,
  mergeListeningSources,
  prepareSmartSources,
  sortSmartTopics,
  type SmartPlaylistTopic,
  type SmartTopicDimension,
} from '@/modules/classical/smartPlaylists'
import { extractTrackCid } from '@/modules/playback/biliParts'
import {
  biliNormalizedPlaylistRow,
  classicalRecentWorks,
  recentRecordingText,
  type ClassicalRecentPlayback,
} from '@/modules/classical/presentation'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'
import { formatTrackDuration } from '@/utils/timeFormat'
import { resolveTrackSource } from '@/utils/trackSource'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const router = useRouter()
const player = usePlayerStore()
const library = useLibraryStore()
const auth = useAuthStore()
const settings = useSettingsStore()
const recommend = useRecommendStore()
const history = useHistoryStore()
const handoff = useHandoffStore()
const stats = usePlaybackStatsStore()
const ws = useMovWorkspaceStore()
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
  const list = ws.focusedAuthors.length
    ? ws.feedItems.filter(item => ws.focusedAuthors.includes(item.author))
    : ws.feedItems
  return list.slice(0, 4)
})

const { t } = useI18n()
const focusedAuthorLabel = computed(() => {
  if (ws.focusedAuthors.length === 0) return ''
  if (ws.focusedAuthors.length === 1) return ws.focusedAuthors[0]
  return t('home.selected_authors_count', { count: ws.focusedAuthors.length })
})

function smartDimLabel(dim: SmartTopicDimension): string {
  switch (dim) {
    case 'composer': return t('home.dim_composer')
    case 'performer': return t('home.dim_performer')
    case 'work': return t('home.dim_work')
  }
}

const homeSmartTopics = computed<SmartPlaylistTopic[]>(() => {
  void classical.evidenceGeneration
  const merged = mergeListeningSources(stats.summaries.all.items, history.entries)
  if (!merged.length) return []
  if (classical.compiled) {
    const topics = sortSmartTopics(prepareSmartSources(merged, classical.compiled, getObservedBiliEvidence), 'listenTime')
    if (topics.length > 0) return topics.slice(0, 4)
  }
  return [{
    key: 'fallback:heard',
    dimension: 'work',
    entityId: 'heard',
    name: t('home.all_heard'),
    totalListenMs: merged.reduce((sum, s) => sum + s.listenMs, 0),
    totalPlays: merged.reduce((sum, s) => sum + s.playCount, 0),
    tracks: [...merged].sort((a, b) => b.lastPlayedAt - a.lastPlayedAt || b.listenMs - a.listenMs),
    coverUrl: merged.find(s => s.track.coverUrl)?.track.coverUrl || '',
  }]
})

function smartTopicLabel(topic: SmartPlaylistTopic): string {
  return formatTopicDisplayLabel(topic, classical.language)
}

function smartTopicMeta(topic: SmartPlaylistTopic): string {
  const parts: string[] = [smartDimLabel(topic.dimension), t('mov.track_count_short', { count: topic.tracks.length })]
  const mins = Math.round(topic.totalListenMs / 60000)
  if (mins >= 60) {
    parts.push(t('home.dur_hm_short', { h: Math.floor(mins / 60), m: mins % 60 }))
  } else if (mins > 0) {
    parts.push(t('open_stats.dur_minutes', { n: mins }))
  }
  return parts.join(' · ')
}

function openSmartTopic(topic: SmartPlaylistTopic) {
  void router.push({ name: 'smart', query: { topic: topic.key } })
}

function playSmartTopic(topic: SmartPlaylistTopic) {
  const rows = topic.tracks.map(i => i.track)
  if (!rows.length) return
  const first = rows[0]
  void player.playAll(rows, first.id, first.playlistKey, extractTrackCid(first))
}

// 首页「最近浏览」分页（每页 3 张）
const browsedPage = ref(0)
const fallbackBrowsed = computed<RecentBrowsedItem[]>(() => {
  const items: RecentBrowsedItem[] = []
  if (settings.bilibiliEnabled) {
    for (const pl of recommend.userPlaylists.bilibili || []) {
      items.push({
        key: `bili:${pl.id}`,
        title: pl.name,
        coverUrl: pl.coverUrl || '',
        subtitle: pl.trackCount ? t('home.bili_fav_count', { count: pl.trackCount }) : t('home.bili_fav_folder'),
        route: { name: 'bili-playlist', params: { mediaId: pl.id } },
        visitedAt: 0,
      })
    }
  }
  if (settings.neteaseEnabled) {
    for (const pl of recommend.userPlaylists.netease || []) {
      items.push({
        key: `netease:${pl.id}`,
        title: pl.name,
        coverUrl: pl.coverUrl || '',
        subtitle: pl.trackCount ? t('home.netease_pl_count', { count: pl.trackCount }) : t('home.netease_pl'),
        route: { name: 'netease-playlist', params: { id: pl.id } },
        visitedAt: 0,
      })
    }
  }
  if (settings.youtubeEnabled) {
    for (const pl of recommend.userPlaylists.youtube || []) {
      items.push({
        key: `youtube:${pl.id}`,
        title: pl.name,
        coverUrl: pl.coverUrl || '',
        subtitle: t('home.youtube_pl'),
        route: { name: 'youtube-playlist', params: { browseId: pl.id } },
        visitedAt: 0,
      })
    }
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

function openRecentItemMenu(
  e: MouseEvent,
  item: { recording: ClassicalRecentPlayback; track: TrackInfo },
) {
  recordingActions.value?.openMenu(e, item.track, {
    onRemove: () => history.removeTracks(item.recording.groupTracks),
  })
}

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
  if (diffSec < 3600) return t('time.minutes_ago', { n: Math.max(1, Math.floor(diffSec / 60)) })
  if (diffSec < 86400) return t('time.hours_ago', { n: Math.floor(diffSec / 3600) })
  if (diffSec < 86400 * 7) return t('time.days_ago', { n: Math.floor(diffSec / 86400) })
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
    title: displayPlaylistName(pl.name, t),
    coverUrl: pl.cover_url || '',
    subtitle: t('mov.track_count_short', { count: pl.track_count }),
    route: { name: 'local-playlist', params: { id: pl.id } },
  })
  void router.push({ name: 'local-playlist', params: { id: pl.id } })
}

function syncBiliHomePanels() {
  if (!auth.bilibili.loggedIn) return
  if (settings.bilibiliEnabled) {
    if (!recommend.userPlaylists.bilibili?.length) void recommend.fetchUserPlaylists('bilibili')
    void ws.ensureMusicUpdatesLoaded()
  }
}

let deferredCatalogTimer: ReturnType<typeof setTimeout> | null = null
let deferredCatalogIdleId: number | null = null

function cancelDeferredCatalogLoad() {
  if (deferredCatalogTimer !== null) {
    clearTimeout(deferredCatalogTimer)
    deferredCatalogTimer = null
  }
  if (deferredCatalogIdleId !== null && typeof window !== 'undefined' && 'cancelIdleCallback' in window) {
    ;(window as Window & { cancelIdleCallback: (id: number) => void }).cancelIdleCallback(deferredCatalogIdleId)
    deferredCatalogIdleId = null
  }
}

function scheduleDeferredCatalogLoad() {
  if (classical.compiled || classical.loading) return
  if (deferredCatalogTimer !== null || deferredCatalogIdleId !== null) return
  const hasListeningData = stats.summaries.all.items.length > 0 || history.entries.length > 0
  if (!hasListeningData) return
  // 延后到首屏绘制并稳定后的浏览器空闲期再解析古典词典，避免阻塞冷启动主线程
  deferredCatalogTimer = setTimeout(() => {
    deferredCatalogTimer = null
    const run = () => {
      deferredCatalogIdleId = null
      if (!classical.compiled && !classical.loading) {
        void classical.ensureLoaded()
      }
    }
    if (typeof window !== 'undefined' && 'requestIdleCallback' in window) {
      deferredCatalogIdleId = (
        window as Window & { requestIdleCallback: (cb: () => void, opts?: { timeout: number }) => number }
      ).requestIdleCallback(run, { timeout: 2000 })
    } else {
      run()
    }
  }, 1500)
}

onMounted(() => {
  if (library.tracks.length === 0) library.restoreLastScan()
  void ws.refreshRailPlaylists()
  void stats.flushAndRefresh().then(() => scheduleDeferredCatalogLoad())
  syncBiliHomePanels()
  if (auth.netease.loggedIn && !recommend.userPlaylists.netease?.length) {
    void recommend.fetchUserPlaylists('netease')
  }
  if (auth.youtube.loggedIn && !recommend.userPlaylists.youtube?.length) {
    void recommend.fetchUserPlaylists('youtube')
  }
  scheduleDeferredCatalogLoad()
})

onBeforeUnmount(() => {
  cancelDeferredCatalogLoad()
})

onActivated(() => {
  void handoff.refresh()
  void stats.flushAndRefresh()
  syncBiliHomePanels()
})

watch(() => auth.bilibili.loggedIn, (loggedIn) => {
  if (loggedIn) {
    if (settings.bilibiliEnabled) {
      void recommend.fetchUserPlaylists('bilibili')
      void ws.ensureMusicUpdatesLoaded()
    }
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
      <section v-if="settings.bilibiliEnabled" class="panel">
        <div class="panel-head">
          <div class="panel-title-group">
            <h2>{{ t('mov.route_feed') }}</h2>
            <span v-if="ws.focusedAuthors.length" class="focus-chip" @click="ws.clearFocusedAuthors()">
              {{ focusedAuthorLabel }} ×
            </span>
          </div>
          <div class="panel-ops">
            <button
              class="op-icon"
              :title="t('home.filter_uploaders')"
              :class="{ on: ws.focusedAuthors.length > 0 }"
              :disabled="!auth.bilibili.loggedIn || feedAuthors.length === 0"
              @click="showAuthorPicker = true"
            >
              <MovIcon name="filter" :size="15" />
            </button>
            <button
              class="op-icon"
              :title="t('home.refresh_feed')"
              :disabled="ws.feedLoading || !auth.bilibili.loggedIn"
              @click="ws.refreshMusicUpdates(true)"
            >
              <MovIcon name="refresh" :size="15" />
            </button>
            <button class="more-link" @click="router.push({ name: 'music-feed' })">
              <span>{{ t('home.view_all') }}</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="!auth.bilibili.loggedIn" class="panel-empty">
          <p>{{ t('home.bili_login_prompt') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">{{ t('home.go_account_settings') }}</button>
        </div>

        <div v-else-if="ws.feedExpired" class="panel-empty">
          <p>{{ ws.feedError || t('home.bili_relogin_prompt') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'settings' })">{{ t('home.go_relogin') }}</button>
        </div>

        <div v-else-if="ws.feedLoading && homeFeedItems.length === 0" class="panel-empty">
          <p>{{ t('home.feed_loading') }}</p>
        </div>

        <div v-else-if="homeFeedItems.length === 0 && ws.focusedAuthors.length" class="panel-empty">
          <p>{{ t('home.feed_empty_filtered') }}</p>
          <button class="subtle-btn" @click="ws.clearFocusedAuthors()">{{ t('home.show_all_followed') }}</button>
        </div>

        <div v-else-if="homeFeedItems.length === 0" class="panel-empty">
          <p>{{ ws.feedError || t('home.feed_empty') }}</p>
          <button class="subtle-btn" @click="ws.refreshMusicUpdates(true)">{{ t('bili_parts.reload') }}</button>
        </div>

        <div v-else class="feed-list">
          <div
            v-for="item in homeFeedItems"
            :key="item.bvid"
            class="feed-item"
            v-bind="trackRowBindings(() => recordingActions?.activate(feedItemToTrack(item)))"
            @pointerdown.left="recordingActions?.prepare(item.bvid)"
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

      <!-- 2. 右上：智能歌单（作曲家 / 演奏者 / 作品，对齐安卓首页「智能歌单」） -->
      <section class="panel">
        <div class="panel-head">
          <div class="panel-title-group">
            <h2>{{ t('mov.nav_smart') }}</h2>
          </div>
          <div class="panel-ops">
            <button class="more-link" @click="router.push({ name: 'smart' })">
              <span>{{ t('home.view_all') }}</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="homeSmartTopics.length === 0" class="panel-empty">
          <p>{{ t('home.smart_empty') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'explore' })">{{ t('home.go_explore') }}</button>
        </div>

        <div v-else class="feed-list">
          <div
            v-for="topic in homeSmartTopics"
            :key="topic.key"
            class="feed-item"
            tabindex="0"
            @click="openSmartTopic(topic)"
            @keydown.enter.self.prevent="openSmartTopic(topic)"
          >
            <div class="feed-thumb smart-thumb">
              <BilibiliCoverImage v-if="topic.coverUrl" :src="toBiliThumb(topic.coverUrl, '@200w_125h_1c.webp')" loading="lazy">
                <MovIcon name="smart" :size="16" />
              </BilibiliCoverImage>
              <MovIcon v-else name="smart" :size="16" />
            </div>
            <div class="feed-info">
              <div class="feed-title mov-trunc" :title="smartTopicLabel(topic)">{{ smartTopicLabel(topic) }}</div>
              <div class="feed-meta mov-trunc">{{ smartTopicMeta(topic) }}</div>
            </div>
            <button
              class="op-icon"
              :title="t('home.play_topic')"
              @click.stop="playSmartTopic(topic)"
            >
              <MovIcon name="play" :size="15" />
            </button>
          </div>
        </div>
      </section>

      <!-- 3. 左中：最近播放（紧凑列表 + B 站外链 + 收藏） -->
      <section class="panel">
        <div class="panel-head">
          <div style="display: flex; align-items: center; gap: 8px; min-width: 0;">
            <h2>{{ t('mov.nav_recent') }}</h2>
            <MovSyncStatusPill />
          </div>
          <div class="panel-ops">
            <button class="more-link" @click="router.push({ name: 'recent' })">
              <span>{{ t('home.view_all') }}</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <button v-if="handoff.remote && handoff.estimate" class="handoff" @click="handoff.takeOver()">
          <span class="recent-cover handoff-cover">
            <BilibiliCoverImage
              v-if="handoff.remote.track.coverUrl"
              :src="toBiliThumb(handoff.remote.track.coverUrl, '@120w_120h_1c.webp')"
              loading="lazy"
            >
              <MovIcon name="play" :size="18" />
            </BilibiliCoverImage>
            <MovIcon v-else name="play" :size="18" />
            <span v-if="handoff.remote.track.coverUrl" class="handoff-play-badge">
              <MovIcon name="play" :size="12" />
            </span>
          </span>
          <span class="recent-info">
            <span class="recent-title mov-trunc">{{ handoff.remote.track.title }}</span>
            <span class="recent-meta mov-trunc">
              {{ handoff.estimate.live
                ? t('home.handoff_live', { device: handoff.remote.device === 'android' ? t('home.device_phone') : t('home.device_other_pc'), time: formatTrackDuration(handoff.estimate.positionMs) })
                : t('home.handoff_last', { device: handoff.remote.device === 'android' ? t('home.device_phone') : t('home.device_other_pc'), time: formatTrackDuration(handoff.estimate.positionMs) }) }}
            </span>
          </span>
        </button>
        <div v-if="recentPlayItems.length === 0 && !handoff.remote" class="panel-empty">
          <p>{{ t('home.recent_empty') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'explore' })">{{ t('home.go_explore') }}</button>
        </div>

        <div v-else class="recent-list">
          <div
            v-for="(item, idx) in recentPlayItems"
            :key="`${item.recording.key}:${idx}`"
            class="recent-row"
            :class="{ playing: player.currentTrack?.id === item.track.id }"
            v-bind="trackRowBindings(() => recordingActions?.activate(item.track))"
            @pointerdown.left="recordingActions?.prepare(extractTrackCid(item.track) ? null : extractTrackBvid(item.track))"
            @contextmenu.prevent="openRecentItemMenu($event, item)"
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
                {{ item.subtitle || t('home.unknown_performer') }}
                <template v-if="item.resumePositionMs >= 5000">{{ t('home.resume_at', { time: formatTrackDuration(item.resumePositionMs) }) }}</template>
                <template v-else-if="item.track.durationMs > 0"> · {{ formatTrackDuration(item.track.durationMs) }}</template>
              </div>
            </div>
            <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === extractTrackBvid(item.track)"
              @open="openRecentItemMenu($event, item)" />
          </div>
        </div>
      </section>

      <!-- 4. 右中：最近浏览（3 列卡片 + 翻页） -->
      <section class="panel">
        <div class="panel-head">
          <h2>{{ ws.recentBrowsed.length > 0 ? t('home.recent_browsed') : t('home.collections_and_playlists') }}</h2>
          <div class="panel-ops">
            <button
              class="op-icon"
              :title="t('home.prev_page')"
              :disabled="browsedPage <= 0"
              @click="browsedPage = Math.max(0, browsedPage - 1)"
            >
              <MovIcon name="left" :size="15" />
            </button>
            <button
              class="op-icon"
              :title="t('home.next_page')"
              :disabled="browsedPage >= browsedTotalPages - 1"
              @click="browsedPage = Math.min(browsedTotalPages - 1, browsedPage + 1)"
            >
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="browsedVisible.length === 0" class="panel-empty">
          <p>{{ t('home.browsed_empty') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'library' })">{{ t('home.browse_library') }}</button>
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
          <h2>{{ t('mov.nav_my_playlists') }}</h2>
          <div class="panel-ops">
            <button class="more-link" @click="router.push({ name: 'library' })">
              <span>{{ t('home.view_all') }}</span>
              <MovIcon name="right" :size="15" />
            </button>
          </div>
        </div>

        <div v-if="myPlaylists.length === 0" class="panel-empty">
          <p>{{ t('home.my_playlists_empty') }}</p>
          <button class="subtle-btn" @click="router.push({ name: 'library' })">{{ t('home.open_library') }}</button>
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
            <div class="sq-title mov-trunc" :title="displayPlaylistName(pl.name, t)">{{ displayPlaylistName(pl.name, t) }}</div>
            <div class="sq-sub">{{ t('mov.track_count_short', { count: pl.track_count }) }}</div>
          </button>
        </div>
      </section>
    </div>

    <!-- 按 UP 主筛选弹窗 -->
    <Teleport to="body">
      <div v-if="showAuthorPicker" class="mov-modal-backdrop" @click.self="showAuthorPicker = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>{{ ws.focusedAuthors.length ? t('home.filter_uploaders_selected', { count: ws.focusedAuthors.length }) : t('home.filter_uploaders') }}</h3>
            <button class="mov-modal-close" @click="showAuthorPicker = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="author-picker-list mov-scroll">
            <button
              class="author-option"
              :class="{ active: ws.focusedAuthors.length === 0 }"
              @click="ws.clearFocusedAuthors()"
            >
              <span>{{ t('home.all_followed') }}</span>
              <small>{{ ws.feedItems.length }}</small>
            </button>
            <button
              v-for="a in feedAuthors"
              :key="a.name"
              class="author-option"
              :class="{ active: ws.focusedAuthors.includes(a.name) }"
              @click="ws.toggleFocusedAuthor(a.name)"
            >
              <span class="mov-trunc">{{ ws.focusedAuthors.includes(a.name) ? '✓ ' : '' }}{{ a.name }}</span>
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
    font: 600 var(--mov-section-title-size)/1.2 var(--mov-serif);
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
  border-radius: var(--mov-radius-pill);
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
  border-radius: var(--mov-radius-control);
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
  border-radius: var(--mov-radius-control);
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
  border-radius: var(--mov-radius-card);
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
  border-radius: var(--mov-radius-control);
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
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr) 28px;
  align-items: center;
  gap: 12px;
  padding: 8px 8px;
  border-radius: var(--mov-radius-row);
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
  border-radius: var(--mov-radius-artwork);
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
  font-size: var(--mov-row-title-size);
  font-weight: 500;
  color: var(--mov-text);
}

.feed-meta {
  font-size: var(--mov-row-meta-size);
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
  padding: 10px 12px;
  margin-bottom: 8px;
  text-align: left;
  color: inherit;
  background: color-mix(in srgb, currentColor 6%, transparent);
  border-radius: 12px;
  cursor: pointer;
  &:hover { background: color-mix(in srgb, currentColor 11%, transparent); }
  .recent-info > span { display: block; }
}

.handoff-cover {
  flex: 0 0 44px;
}

.handoff-play-badge {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.34);
  color: #fff;
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.recent-row {
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) 28px;
  align-items: center;
  gap: 12px;
  padding: 7px 8px;
  border-radius: var(--mov-radius-row);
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
  border-radius: var(--mov-radius-artwork);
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
  font-size: var(--mov-row-title-size);
  font-weight: 500;
  color: var(--mov-text);
}

.recent-meta {
  font-size: var(--mov-row-meta-size);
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
  border-radius: var(--mov-radius-control);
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
