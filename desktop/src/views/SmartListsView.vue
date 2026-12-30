<script setup lang="ts">
import { trackRowBindings } from '@/modules/playback/trackRow'
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { returnToParent } from '@/utils/returnToParent'
import { invoke } from '@tauri-apps/api/core'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { useHistoryStore } from '@/stores/history'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import { useClassicalCatalogStore, getObservedBiliEvidence } from '@/stores/classicalCatalog'
import { extractTrackBvid, extractTrackCid, extractVideoTitle, trackPlaybackIdentityKey } from '@/modules/playback/biliParts'
import { toBackendTrack } from '@/modules/lyrics/syncTrackPayload'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import { resolveTrackSource } from '@/utils/trackSource'
import { formatTrackDuration } from '@/utils/timeFormat'
import {
  prepareSmartSources,
  sortSmartTopics,
  formatTopicDisplayLabel,
  formatTopicPlaylistTitle,
  formatTopicSearchQuery,
  mergeListeningSources,
  type ListeningTrackItem,
  type SmartPlaylistTopic,
  type SmartSortMode,
  type SmartTopicDimension,
} from '@/modules/classical/smartPlaylists'
import { classicalRecordingCredit, classicalRecordingRowText } from '@/modules/classical/presentation'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import NeteaseVipBadge from '@/components/mov/NeteaseVipBadge.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import ClassicalReview from '@/components/ClassicalReview.vue'
import MovCoachHint from '@/components/mov/MovCoachHint.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

const { t } = useI18n()
const stats = usePlaybackStatsStore()
const history = useHistoryStore()
const player = usePlayerStore()
const likes = useLikedSongsStore()
const ws = useMovWorkspaceStore()
const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)
const toast = useToastStore()
const classical = useClassicalCatalogStore()
const route = useRoute()
const router = useRouter()

const catalogLoading = ref(true)
const activeDimension = ref<'all' | SmartTopicDimension>('all')
const sortMode = ref<SmartSortMode>('listenTime')
const listSearch = ref('')
const detailSearch = ref('')
const savingKeys = ref<Set<string>>(new Set())

function dimensionLabel(dim: SmartTopicDimension): string {
  switch (dim) {
    case 'composer': return t('home.dim_composer')
    case 'performer': return t('home.dim_performer')
    case 'work': return t('home.dim_work')
  }
}

onMounted(async () => {
  void ws.refreshRailPlaylists()
  await Promise.all([
    classical.ensureLoaded(),
    stats.flushAndRefresh(),
  ])
  catalogLoading.value = false
})

watch(() => route.query.topic, () => {
  recordingActions.value?.cancel()
  detailSearch.value = ''
})

const mergedSources = computed<ListeningTrackItem[]>(() =>
  mergeListeningSources(stats.summaries.all.items, history.entries),
)

const smartSources = computed(() => {
  void classical.evidenceGeneration
  return classical.compiled ? prepareSmartSources(mergedSources.value, classical.compiled, getObservedBiliEvidence) : null
})

const allTopics = computed<SmartPlaylistTopic[]>(() => {
  const sources = mergedSources.value
  if (!sources.length) return []
  if (smartSources.value) {
    const classicalTopics = sortSmartTopics(smartSources.value, sortMode.value)
    if (classicalTopics.length > 0) return classicalTopics
  }
  // 兜底：若听歌记录全为非古典曲目（或词典未命中），按收听频次整理，保证不空白
  const fallback: SmartPlaylistTopic[] = []
  const frequent = sources.filter(s => s.playCount > 1 || s.listenMs >= 180_000)
  if (frequent.length > 0) {
    fallback.push({
      key: 'fallback:frequent',
      dimension: 'work',
      entityId: 'frequent',
      name: t('smart.frequently_replayed'),
      totalListenMs: frequent.reduce((sum, s) => sum + s.listenMs, 0),
      totalPlays: frequent.reduce((sum, s) => sum + s.playCount, 0),
      tracks: [...frequent].sort((a, b) => b.listenMs - a.listenMs || b.playCount - a.playCount),
      coverUrl: frequent.find(s => s.track.coverUrl)?.track.coverUrl || '',
    })
  }
  if (sources.length > 0) {
    fallback.push({
      key: 'fallback:heard',
      dimension: 'work',
      entityId: 'heard',
      name: t('home.all_heard'),
      totalListenMs: sources.reduce((sum, s) => sum + s.listenMs, 0),
      totalPlays: sources.reduce((sum, s) => sum + s.playCount, 0),
      tracks: [...sources].sort((a, b) => b.lastPlayedAt - a.lastPlayedAt || b.listenMs - a.listenMs),
      coverUrl: sources.find(s => s.track.coverUrl)?.track.coverUrl || '',
    })
  }
  return fallback
})

const dimensionCounts = computed(() => {
  const counts = { all: allTopics.value.length, composer: 0, performer: 0, work: 0 }
  for (const t of allTopics.value) counts[t.dimension] += 1
  return counts
})

function topicLabel(topic: SmartPlaylistTopic): string {
  return formatTopicDisplayLabel(topic, classical.language)
}

function smartTrackDisplay(item: ListeningTrackItem) {
  const fields = classical.displayForTrack(item.track)
  const credit = classicalRecordingCredit(item.track)
  const row = classicalRecordingRowText(fields, {
    fallbackPerformer: credit.performer,
    uploader: credit.uploader,
    includeComposer: selectedTopic.value?.dimension !== 'composer',
  })
  const parts: string[] = []
  if (row.composer) parts.push(row.composer)
  if (row.performer) parts.push(row.performer)
  if (row.recordingInfo) parts.push(row.recordingInfo)
  const subTitle = extractVideoTitle(item.track)
  if (subTitle && subTitle !== item.track.title && !row.title.toLowerCase().includes(subTitle.toLowerCase())) {
    parts.push(subTitle)
  }
  if (!row.performer && row.uploader) parts.push(row.uploader)
  const dur = formatListenDuration(item.listenMs)
  if (dur) parts.push(t('smart.listened_duration', { dur }))
  if (item.playCount > 0) parts.push(t('smart.play_count_short', { count: item.playCount }))
  return {
    title: row.title || item.track.title,
    meta: parts.join(' · '),
  }
}

const visibleTopics = computed(() => {
  let list = allTopics.value
  if (activeDimension.value !== 'all') {
    list = list.filter(t => t.dimension === activeDimension.value)
  }
  const q = listSearch.value.trim()
  if (q) {
    list = list.filter(t =>
      classical.matchesText(q, [t.name, topicLabel(t), t.composerName]),
    )
  }
  return list
})

const selectedTopic = computed<SmartPlaylistTopic | null>(() => {
  const key = typeof route.query.topic === 'string'
    ? route.query.topic
    : (typeof route.query.list === 'string' ? route.query.list : '')
  if (!key) return null
  return allTopics.value.find(t => t.key === key || t.name === key) || null
})

const detailTracks = computed<ListeningTrackItem[]>(() => {
  const topic = selectedTopic.value
  if (!topic) return []
  const q = detailSearch.value.trim()
  if (!q) return topic.tracks
  return topic.tracks.filter(item => {
    const d = smartTrackDisplay(item)
    return classical.matchesQuery(q, item.track, [d.title, d.meta, extractVideoTitle(item.track)])
  })
})

function findSavedPlaylist(topic: SmartPlaylistTopic) {
  const title = formatTopicPlaylistTitle(topic).trim().toLowerCase()
  const rawName = topic.name.trim().toLowerCase()
  return ws.railPlaylists.find((p) => {
    const name = p.name.trim().toLowerCase()
    return name === title || name === rawName
  }) ?? null
}

function isTopicSaved(topic: SmartPlaylistTopic): boolean {
  return findSavedPlaylist(topic) !== null
}

function formatListenDuration(ms: number): string {
  const totalSec = Math.floor(Math.max(0, ms) / 1000)
  const totalMin = Math.floor(totalSec / 60)
  const hours = Math.floor(totalMin / 60)
  const mins = totalMin % 60
  if (hours > 0) return `${hours}h ${mins}m`
  if (totalMin > 0) return `${totalMin}m`
  if (totalSec > 0) return `${totalSec}s`
  return ''
}

function toBiliThumb(url?: string | null, suffix = '@120w_120h_1c.webp'): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  if (!/\.(hdslb|biliimg)\.com/i.test(raw) || raw.includes('@')) return raw
  return `${raw}${suffix}`
}

function topicMonogram(topic: SmartPlaylistTopic): string {
  const trimmed = topic.name.trim()
  if (!trimmed) return 'M'
  const parts = trimmed.split(/\s+/)
  if (parts.length >= 2 && /^[A-Za-z]/.test(parts[0])) {
    return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase()
  }
  return trimmed.slice(0, 2).toUpperCase()
}

function topicSubtitle(topic: SmartPlaylistTopic): string {
  const parts: string[] = [dimensionLabel(topic.dimension)]
  if (topic.dimension === 'work' && topic.composerName) {
    parts.push(topic.composerName)
  }
  parts.push(t('mov.track_count_short', { count: topic.tracks.length }))
  const dur = formatListenDuration(topic.totalListenMs)
  if (dur) parts.push(dur)
  if (topic.totalPlays > 0) parts.push(t('open_stats.plays_count', { count: topic.totalPlays }))
  return parts.join(' · ')
}

function openTopic(topic: SmartPlaylistTopic) {
  void router.push({ name: 'smart', query: { topic: topic.key } })
}

function playTopic(topic: SmartPlaylistTopic, shuffle = false) {
  const rows = topic.tracks.map(i => i.track)
  if (!rows.length) return
  if (shuffle) {
    player.shufflePlay(rows)
  } else {
    const first = rows[0]
    player.playAll(rows, first.id, first.playlistKey, extractTrackCid(first))
  }
}

function playDetailList(shuffle = false) {
  const rows = detailTracks.value.map(i => i.track)
  if (!rows.length) return
  const key = detailSearch.value.trim() ? '' : route.fullPath
  if (shuffle) player.shufflePlay(rows, key)
  else player.playSourceList(rows, key)
}

function playTrackFromDetail(track: TrackInfo, parts?: TrackInfo[]) {
  const rows = selectedTopic.value?.tracks.map(i => i.track) ?? []
  const index = rows.findIndex(row => row === track ||
    trackPlaybackIdentityKey(row) === trackPlaybackIdentityKey(track) ||
    (!extractTrackCid(row) && !!extractTrackBvid(row) && extractTrackBvid(row) === extractTrackBvid(track)))
  if (index < 0) return
  rows.splice(index, 1, ...(parts ?? [track]))
  player.playListRow(rows, track, route.fullPath)
}

function activateDetail(track: TrackInfo) {
  if (extractTrackBvid(track) && !extractTrackCid(track)) {
    void recordingActions.value?.activate(track)
  } else {
    recordingActions.value?.cancel()
    playTrackFromDetail(track)
  }
}

function searchTopicInExplore(topic: SmartPlaylistTopic) {
  void router.push({ name: 'explore', query: { q: formatTopicSearchQuery(topic) } })
}

async function saveTopicAsPlaylist(topic: SmartPlaylistTopic) {
  if (savingKeys.value.has(topic.key)) return
  const existing = findSavedPlaylist(topic)
  if (existing) {
    const nextSet = new Set(savingKeys.value)
    nextSet.add(topic.key)
    savingKeys.value = nextSet
    try {
      await invoke('delete_playlist', { id: existing.id })
      await ws.refreshRailPlaylists()
      toast.show(t('smart.unsaved_toast', { name: existing.name }))
    } catch (e: any) {
      toast.error(e?.toString() || t('smart.unsave_failed'))
    } finally {
      const cleaned = new Set(savingKeys.value)
      cleaned.delete(topic.key)
      savingKeys.value = cleaned
    }
    return
  }
  const tracks = topic.tracks.map(i => i.track)
  if (!tracks.length) return
  const nextSet = new Set(savingKeys.value)
  nextSet.add(topic.key)
  savingKeys.value = nextSet
  try {
    const playlistTitle = formatTopicPlaylistTitle(topic)
    const created = await invoke<{ id: number; name: string }>('create_playlist', { name: playlistTitle })
    await invoke('add_tracks_to_playlist', {
      playlistId: created.id,
      tracks: tracks.map(toBackendTrack),
    })
    await ws.refreshRailPlaylists()
    toast.show(t('smart.saved_toast', { name: created.name, count: tracks.length }))
  } catch (e: any) {
    toast.error(e?.toString() || t('smart.save_failed'))
  } finally {
    const cleaned = new Set(savingKeys.value)
    cleaned.delete(topic.key)
    savingKeys.value = cleaned
  }
}

function trackMetaLine(item: ListeningTrackItem): string {
  const parts: string[] = []
  const subTitle = extractVideoTitle(item.track)
  if (item.track.artist) parts.push(item.track.artist)
  if (subTitle && subTitle !== item.track.title) parts.push(subTitle)
  const dur = formatListenDuration(item.listenMs)
  if (dur) parts.push(t('smart.listened_duration', { dur }))
  if (item.playCount > 0) parts.push(t('smart.play_count_short', { count: item.playCount }))
  return parts.join(' · ')
}

const isBusy = computed(() => (stats.loading || catalogLoading.value) && allTopics.value.length === 0)
</script>

<template>
  <div class="mov-smart">
    <!-- 详情视图：单个智能歌单 -->
    <template v-if="selectedTopic">
      <button class="back-link" @click="returnToParent(router, 'smart')">
        <MovIcon name="left" :size="15" />
        <span>{{ t('smart.back_to_smart') }}</span>
      </button>

      <header class="detail-hero">
        <div class="hero-cover">
          <BilibiliCoverImage v-if="selectedTopic.coverUrl" :src="toBiliThumb(selectedTopic.coverUrl, '@320w_320h_1c.webp')">
            <span class="monogram lg">{{ topicMonogram(selectedTopic) }}</span>
          </BilibiliCoverImage>
          <span v-else class="monogram lg">{{ topicMonogram(selectedTopic) }}</span>
        </div>

        <div class="hero-copy">
          <span class="dim-pill">{{ dimensionLabel(selectedTopic.dimension) }}</span>
          <h1 class="detail-title">{{ topicLabel(selectedTopic) }}</h1>
          <p class="detail-meta">{{ topicSubtitle(selectedTopic) }}</p>

          <div class="detail-actions">
            <button class="primary-btn" @click="playDetailList(false)">
              <MovIcon name="play" :size="15" />
              <span>{{ t('feed.play_all') }}</span>
            </button>
            <button class="ghost-btn" @click="playDetailList(true)">
              <MovIcon name="shuffle" :size="15" />
              <span>{{ t('mov.shuffle') }}</span>
            </button>
            <button
              class="ghost-btn"
              :class="{ saved: isTopicSaved(selectedTopic) }"
              :title="isTopicSaved(selectedTopic) ? t('smart.unsave_playlist_title') : t('smart.save_playlist_title')"
              :disabled="savingKeys.has(selectedTopic.key)"
              @click="saveTopicAsPlaylist(selectedTopic)"
            >
              <MovIcon name="bookmark" :filled="isTopicSaved(selectedTopic)" :size="15" />
              <span>{{ isTopicSaved(selectedTopic) ? t('smart.saved_to_playlist') : t('smart.save_as_playlist') }}</span>
            </button>
            <button class="ghost-btn" @click="searchTopicInExplore(selectedTopic)">
              <MovIcon name="search" :size="15" />
              <span>{{ t('smart.explore_more') }}</span>
            </button>
          </div>
        </div>
      </header>

      <div class="detail-search">
        <MovIcon name="search" :size="15" />
        <input v-model="detailSearch" type="search" :placeholder="t('smart.filter_tracks_placeholder')" :aria-label="t('smart.filter_tracks_aria')" />
        <button v-if="detailSearch" class="clear-btn" @click="detailSearch = ''">
          <MovIcon name="close" :size="14" />
        </button>
      </div>

      <div v-if="!detailTracks.length" class="empty-box">
        <p>{{ t('smart.no_matching_tracks') }}</p>
      </div>

      <div v-else class="track-list">
        <div
          v-for="item in detailTracks"
          :key="item.canonicalKey"
          class="track-row"
          :class="{ playing: player.currentTrack && trackPlaybackIdentityKey(player.currentTrack) === trackPlaybackIdentityKey(item.track) }"
          v-bind="trackRowBindings(() => activateDetail(item.track))"
          @pointerdown.left="recordingActions?.prepare(extractTrackCid(item.track) ? null : extractTrackBvid(item.track))"
          @contextmenu.prevent="recordingActions?.openMenu($event, item.track)"
        >
          <div class="row-cover">
            <BilibiliCoverImage v-if="item.track.coverUrl" :src="toBiliThumb(item.track.coverUrl)" loading="lazy">
              <MovIcon name="equal" :size="15" />
            </BilibiliCoverImage>
            <MovIcon v-else name="equal" :size="15" />
            <MovSourceMark :source="resolveTrackSource(item.track)" badge />
          </div>

          <div class="row-info">
            <div class="row-title-line">
              <span class="row-title mov-trunc" :title="item.track.title">{{ smartTrackDisplay(item).title }}</span>
              <NeteaseVipBadge :track="item.track" />
            </div>
            <div class="row-meta mov-trunc" :title="smartTrackDisplay(item).meta">{{ smartTrackDisplay(item).meta }}</div>
          </div>

          <span class="row-dur">{{ formatTrackDuration(item.track.durationMs) }}</span>

          <div class="row-ops">
            <button
              v-if="isNeteaseTrack(item.track)"
              class="op-btn"
              :title="t('source.viewAlbum')"
              @click.stop="openNeteaseTrackAlbum(item.track, router, ws, toast)"
            >
              <MovIcon name="album" :size="15" />
            </button>
            <button
              v-if="isNeteaseTrack(item.track)"
              class="op-btn"
              :title="t('source.viewArtist')"
              @click.stop="openNeteaseTrackArtist(item.track, router, ws, toast)"
            >
              <MovIcon name="artist" :size="15" />
            </button>
            <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === extractTrackBvid(item.track)"
              @open="recordingActions?.openMenu($event, item.track)" />
            <button
              class="op-btn"
              :class="{ on: likes.isTrackLiked(item.track) }"
              :title="t('mov.like')"
              @click.stop="likes.toggleTrack(item.track)"
            >
              <MovIcon name="heart" :filled="likes.isTrackLiked(item.track)" :size="15" />
            </button>
          </div>
        </div>
      </div>
    </template>

    <!-- 列表视图：按作曲家 / 演奏者 / 作品分类的智能歌单 -->
    <template v-else>
      <header class="mov-page-head smart-head">
        <div>
          <h1 class="mov-page-title">{{ t('mov.nav_smart') }}</h1>
          <p class="page-sub">{{ t('smart.subtitle') }}</p>
        </div>
        <ClassicalReview />
        <div class="sort-pills" role="group" :aria-label="t('smart.sort_aria')">
          <button
            class="sort-pill"
            :class="{ on: sortMode === 'listenTime' }"
            @click="sortMode = 'listenTime'"
          >{{ t('smart.sort_listen_time') }}</button>
          <button
            class="sort-pill"
            :class="{ on: sortMode === 'playCount' }"
            @click="sortMode = 'playCount'"
          >{{ t('smart.sort_play_count') }}</button>
        </div>
      </header>
      <MovCoachHint
        hint-key="smart_review_v1"
        :active="allTopics.length > 0"
        :text="t('smart.coach_review_hint')"
      />

      <div class="toolbar">
        <div class="dim-tabs" role="tablist">
          <button
            v-for="tab in ([
              { key: 'all', label: t('home.view_all') },
              { key: 'composer', label: t('home.dim_composer') },
              { key: 'performer', label: t('home.dim_performer') },
              { key: 'work', label: t('home.dim_work') },
            ] as const)"
            :key="tab.key"
            class="dim-tab"
            :class="{ on: activeDimension === tab.key }"
            role="tab"
            :aria-selected="activeDimension === tab.key"
            @click="activeDimension = tab.key"
          >
            <span>{{ tab.label }}</span>
            <small>{{ dimensionCounts[tab.key] }}</small>
          </button>
        </div>

        <div class="list-search">
          <MovIcon name="search" :size="15" />
          <input v-model="listSearch" type="search" :placeholder="t('smart.search_placeholder')" :aria-label="t('smart.search_aria')" />
          <button v-if="listSearch" class="clear-btn" @click="listSearch = ''">
            <MovIcon name="close" :size="14" />
          </button>
        </div>
      </div>

      <div v-if="isBusy" class="empty-box">
        <p>{{ t('smart.analyzing_history') }}</p>
      </div>

      <div v-else-if="!visibleTopics.length" class="empty-box">
        <p>{{ allTopics.length ? t('smart.no_matching_topics') : t('smart.empty_history') }}</p>
      </div>

      <div v-else class="topic-list">
        <div
          v-for="topic in visibleTopics"
          :key="topic.key"
          class="topic-row"
          @click="openTopic(topic)"
        >
          <div class="topic-cover">
            <BilibiliCoverImage v-if="topic.coverUrl" :src="toBiliThumb(topic.coverUrl)" loading="lazy">
              <span class="monogram">{{ topicMonogram(topic) }}</span>
            </BilibiliCoverImage>
            <span v-else class="monogram">{{ topicMonogram(topic) }}</span>
          </div>

          <div class="topic-info">
            <div class="topic-name mov-trunc" :title="topicLabel(topic)">{{ topicLabel(topic) }}</div>
            <div class="topic-sub mov-trunc">{{ topicSubtitle(topic) }}</div>
          </div>

          <div class="topic-ops">
            <button
              class="op-btn"
              :title="t('smart.play_directly')"
              @click.stop="playTopic(topic, false)"
            >
              <MovIcon name="play" :size="14" />
            </button>
            <button
              class="op-btn"
              :class="{ on: isTopicSaved(topic) }"
              :title="isTopicSaved(topic) ? t('smart.unsave_short') : t('smart.save_playlist_title')"
              :disabled="savingKeys.has(topic.key)"
              @click.stop="saveTopicAsPlaylist(topic)"
            >
              <MovIcon name="bookmark" :filled="isTopicSaved(topic)" :size="15" />
            </button>
            <MovIcon name="right" :size="16" class="chevron" />
          </div>
        </div>
      </div>
    </template>
    <MovRecordingActions ref="recordingActions" :play-single="playTrackFromDetail" />
  </div>
</template>

<style scoped lang="scss">
.mov-smart {
  max-width: 1120px;
  padding: var(--mov-page-top) var(--mov-side-pad) 56px;
  color: var(--mov-text);
}

.smart-head > :first-child { margin-right: auto; }

.page-sub {
  margin: 6px 0 0;
  font-size: var(--mov-sub-size);
  color: var(--mov-sub);
}

.sort-pills {
  display: inline-flex;
  padding: 3px;
  border-radius: var(--mov-radius-control);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
}

.sort-pill {
  padding: 5px 12px;
  border-radius: 6px;
  font-size: var(--mov-sub-size);
  color: var(--mov-sub);
  background: none;
  border: 0;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;

  &:hover {
    color: var(--mov-text);
  }

  &.on {
    background: var(--mov-tint);
    color: var(--mov-gold);
    font-weight: 500;
  }
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.dim-tabs {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.dim-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 13px;
  cursor: pointer;
  transition: background 0.15s, color 0.15s, border-color 0.15s;

  small {
    font-size: var(--mov-row-meta-size);
    color: var(--mov-sub);
    font-variant-numeric: tabular-nums;
  }

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }

  &.on {
    background: var(--mov-tint);
    color: var(--mov-gold);
    border-color: color-mix(in srgb, var(--mov-gold) 40%, transparent);
    font-weight: 500;

    small {
      color: var(--mov-gold);
    }
  }
}

.list-search,
.detail-search {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 36px;
  padding: 0 12px;
  border-radius: var(--mov-radius-control);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  color: var(--mov-sub);
  min-width: 220px;

  input {
    flex: 1;
    min-width: 0;
    background: none;
    border: 0;
    outline: none;
    color: var(--mov-text);
    font-size: 13px;

    &::placeholder {
      color: var(--mov-sub);
    }
  }
}

.detail-search {
  margin: 18px 0 12px;
  max-width: 380px;
}

.clear-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: none;
  border: 0;
  color: var(--mov-sub);
  cursor: pointer;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }
}

.topic-list,
.track-list {
  display: flex;
  flex-direction: column;
}

.topic-row,
.track-row {
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 9px 10px;
  border-radius: 8px;
  border-bottom: 1px solid var(--mov-line);
  cursor: pointer;
  transition: background 0.14s;

  &:hover {
    background: var(--mov-hover);
  }
}

.track-row.playing .row-title {
  color: var(--mov-gold);
}

.topic-cover,
.row-cover {
  position: relative;
  width: 44px;
  height: 44px;
  border-radius: var(--mov-radius-artwork);
  overflow: hidden;
  flex: none;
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

.monogram {
  font: 600 14px/1 var(--mov-serif);
  color: var(--mov-gold);
  letter-spacing: 0.04em;

  &.lg {
    font-size: 36px;
  }
}

.topic-info,
.row-info {
  flex: 1;
  min-width: 0;
}

.row-title-line {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.topic-name,
.row-title {
  font-size: var(--mov-row-title-size);
  font-weight: 500;
  color: var(--mov-text);
}

.topic-sub,
.row-meta {
  margin-top: 3px;
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
}

.topic-ops,
.row-ops {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: none;
}

.op-btn {
  width: 30px;
  height: 30px;
  border-radius: var(--mov-radius-control);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: none;
  border: 0;
  color: var(--mov-sub);
  cursor: pointer;
  transition: background 0.14s, color 0.14s;

  &:hover:not(:disabled) {
    background: var(--mov-tint);
    color: var(--mov-gold);
  }

  &.on {
    color: var(--mov-gold);
  }

  &:disabled {
    opacity: 0.4;
    cursor: default;
  }
}

.chevron {
  color: var(--mov-sub);
  opacity: 0.65;
  margin-left: 2px;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin-bottom: 16px;
  padding: 5px 10px 5px 4px;
  border-radius: var(--mov-radius-control);
  background: none;
  border: 0;
  color: var(--mov-gold);
  font-size: 13.5px;
  cursor: pointer;

  &:hover {
    background: var(--mov-tint);
  }
}

.detail-hero {
  display: flex;
  align-items: center;
  gap: 22px;
  flex-wrap: wrap;
}

.hero-cover {
  width: 124px;
  height: 124px;
  border-radius: var(--mov-radius-card);
  overflow: hidden;
  flex: none;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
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

.hero-copy {
  flex: 1;
  min-width: 240px;
}

.dim-pill {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--mov-radius-pill);
  background: var(--mov-tint);
  color: var(--mov-gold);
  font-size: var(--mov-row-meta-size);
  font-weight: 500;
  margin-bottom: 6px;
}

.detail-title {
  margin: 0;
  font: 600 clamp(22px, 2vw, 28px)/1.22 var(--mov-serif);
  color: var(--mov-text);
}

.detail-meta {
  margin: 6px 0 14px;
  font-size: 13px;
  color: var(--mov-sub);
}

.detail-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.primary-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 16px;
  border-radius: 8px;
  border: 0;
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  transition: filter 0.14s;

  &:hover {
    filter: brightness(1.06);
  }
}

.ghost-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 13px;
  border-radius: 8px;
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 13px;
  cursor: pointer;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &:hover:not(:disabled) {
    background: var(--mov-hover);
    color: var(--mov-text);
  }

  &.saved {
    color: var(--mov-gold);
    border-color: color-mix(in srgb, var(--mov-gold) 40%, transparent);
    background: var(--mov-tint);
  }

  &:disabled {
    opacity: 0.45;
    cursor: default;
  }
}

.row-num {
  width: 24px;
  text-align: right;
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
  flex: none;
}

.row-dur {
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
  min-width: 44px;
  text-align: right;
  flex: none;
}

.empty-box {
  padding: 44px 16px;
  text-align: center;
  color: var(--mov-sub);
  font-size: 13.5px;
  border-radius: var(--mov-radius-card);
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
}
</style>
