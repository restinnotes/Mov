<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { invoke } from '@tauri-apps/api/core'
import { openUrl } from '@tauri-apps/plugin-opener'
import type { BiliMusicUpdateItem } from '@/stores/movWorkspace'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useToastStore } from '@/stores/toast'
import { biliNormalizedPlaylistRow } from '@/modules/classical/presentation'
import { formatTrackDuration } from '@/utils/timeFormat'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'

interface BiliUploaderProfile {
  mid: number
  name: string
  faceUrl: string
  sign: string
  topPhotoUrl: string
}

interface BiliUploaderVideoPage {
  page: number
  pageSize: number
  total: number
  hasMore: boolean
  items: BiliMusicUpdateItem[]
}

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const player = usePlayerStore()
const classical = useClassicalCatalogStore()
const toast = useToastStore()
const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)

const mid = computed(() => Number(route.params.mid || 0))
const fallbackName = computed(() => typeof route.query.name === 'string' ? route.query.name : '')
const profile = ref<BiliUploaderProfile | null>(null)
const items = ref<BiliMusicUpdateItem[]>([])
const total = ref(0)
const page = ref(1)
const hasMore = ref(false)
const order = ref<'pubdate' | 'click' | 'stow'>('pubdate')
const keyword = ref('')
const submittedKeyword = ref('')
const loading = ref(false)
const loadingMore = ref(false)
const error = ref('')
let profileRequestId = 0
let videosRequestId = 0

const displayName = computed(() => profile.value?.name || fallbackName.value || `UID ${mid.value}`)

function rowDisplay(item: BiliMusicUpdateItem) {
  const fields = classical.displayForTitle(item.title)
  const row = biliNormalizedPlaylistRow(fields, item.author || displayName.value)
  const metaParts = [row.composer, row.performer, row.recordingInfo].filter((s): s is string => Boolean(s))
  return {
    title: row.title || item.title,
    meta: metaParts.join(' · ') || item.author || displayName.value,
  }
}

function toTrack(item: BiliMusicUpdateItem): TrackInfo {
  return {
    id: `bilibili:${item.bvid}`,
    title: item.title,
    artist: item.author || displayName.value,
    album: `Bilibili|0|${item.bvid}|${item.title}`,
    durationMs: item.durationMs,
    coverUrl: item.cover || '',
    audioUrl: '',
    source: 'bilibili',
    syncPayload: { bvid: item.bvid, avid: item.aid },
  }
}

function formatDate(ts: number): string {
  if (!ts) return ''
  const d = new Date(ts * 1000)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

async function loadProfile() {
  const currentMid = mid.value
  if (!currentMid) return
  const reqId = ++profileRequestId
  try {
    const res = await invoke<BiliUploaderProfile>('get_bili_uploader_profile', { mid: currentMid })
    if (reqId !== profileRequestId) return
    profile.value = res
  } catch {
    if (reqId !== profileRequestId) return
    profile.value = null
  }
}

async function loadVideos(reset: boolean) {
  const currentMid = mid.value
  if (!currentMid) return
  if (reset) {
    loading.value = true
    loadingMore.value = false
    error.value = ''
    page.value = 1
    items.value = []
  } else {
    if (loading.value || loadingMore.value || !hasMore.value) return
    loadingMore.value = true
  }
  const reqId = ++videosRequestId
  const nextPage = reset ? 1 : page.value + 1
  const queryOrder = order.value
  const queryKeyword = submittedKeyword.value
  try {
    const res = await invoke<BiliUploaderVideoPage>('get_bili_uploader_videos', {
      mid: currentMid,
      page: nextPage,
      pageSize: 24,
      order: queryOrder,
      keyword: queryKeyword,
    })
    if (reqId !== videosRequestId) return
    page.value = res.page
    total.value = res.total
    hasMore.value = res.hasMore
    if (reset) {
      items.value = res.items
    } else {
      const seen = new Set(items.value.map(item => item.bvid))
      items.value = [...items.value, ...res.items.filter(item => !seen.has(item.bvid))]
    }
  } catch (err) {
    if (reqId !== videosRequestId) return
    error.value = String(err || t('uploader.load_failed'))
  } finally {
    if (reqId === videosRequestId) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function submitKeywordSearch() {
  submittedKeyword.value = keyword.value.trim()
  void loadVideos(true)
}

async function openExternalSpace() {
  if (!Number.isInteger(mid.value) || mid.value <= 0) return
  try {
    await openUrl(`https://space.bilibili.com/${mid.value}`)
  } catch (err) {
    toast.error(err instanceof Error ? err.message : t('uploader.open_space_failed'))
  }
}

watch(mid, () => {
  keyword.value = ''
  submittedKeyword.value = ''
  void loadProfile()
  void loadVideos(true)
}, { immediate: true })

watch(order, () => {
  void loadVideos(true)
})
</script>

<template>
  <div class="uploader-page">
    <div class="uploader-head">
      <button class="back-link" type="button" @click="router.back()">
        <MovIcon name="left" :size="16" />
        <span>{{ t('qq.back') }}</span>
      </button>
      <div class="profile-row">
        <div class="avatar">
          <BilibiliCoverImage v-if="profile?.faceUrl" :src="`${profile.faceUrl}@160w_160h_1c.webp`">
            <MovIcon name="artist" :size="24" />
          </BilibiliCoverImage>
          <MovIcon v-else name="artist" :size="24" />
        </div>
        <div class="profile-meta">
          <h1>{{ displayName }}</h1>
          <p v-if="profile?.sign" class="sign">{{ profile.sign }}</p>
          <p v-else class="sign">{{ t('uploader.total_uploads', { count: total || items.length }) }}</p>
        </div>
        <div class="profile-actions">
          <button v-if="items.length" type="button" class="gold-btn" @click="player.playAll(items.map(toTrack))">
            {{ t('feed.play_all') }}
          </button>
          <button type="button" class="pill-btn" @click="openExternalSpace">
            <MovIcon name="out" :size="14" />
            <span>{{ t('uploader.bili_space') }}</span>
          </button>
        </div>
      </div>
    </div>

    <div class="toolbar">
      <div class="order-tabs">
        <button type="button" :class="{ active: order === 'pubdate' }" @click="order = 'pubdate'">{{ t('uploader.sort_latest') }}</button>
        <button type="button" :class="{ active: order === 'click' }" @click="order = 'click'">{{ t('uploader.sort_views') }}</button>
        <button type="button" :class="{ active: order === 'stow' }" @click="order = 'stow'">{{ t('uploader.sort_favs') }}</button>
      </div>
      <form class="search-box" @submit.prevent="submitKeywordSearch">
        <input v-model="keyword" type="search" data-shortcut-local :placeholder="t('uploader.search_placeholder')" />
      </form>
    </div>

    <div v-if="loading" class="state-box">{{ t('uploader.loading_uploads') }}</div>
    <div v-else-if="error && !items.length" class="state-box">
      <p>{{ error }}</p>
      <button type="button" class="gold-btn" @click="loadVideos(true)">{{ t('settings.retry') }}</button>
    </div>
    <div v-else-if="!items.length" class="state-box">{{ t('uploader.empty_uploads') }}</div>

    <div v-else class="video-list">
      <div
        v-for="item in items"
        :key="item.bvid"
        class="video-row"
        v-bind="trackRowBindings(() => recordingActions?.activate(toTrack(item)))"
        @pointerdown.left="recordingActions?.prepare(item.bvid)"
        @contextmenu.prevent="recordingActions?.openMenu($event, toTrack(item))"
      >
        <div class="thumb">
          <BilibiliCoverImage v-if="item.cover" :src="`${item.cover}@220w_138h_1c.webp`" loading="lazy">
            <MovIcon name="equal" :size="16" />
          </BilibiliCoverImage>
          <span v-if="item.durationMs > 0" class="dur">{{ formatTrackDuration(item.durationMs) }}</span>
        </div>
        <div class="body">
          <div class="title mov-cut2" :title="item.title">{{ rowDisplay(item).title }}</div>
          <div class="meta">
            <span>{{ rowDisplay(item).meta }}</span>
            <span v-if="item.pubdate"> · {{ formatDate(item.pubdate) }}</span>
          </div>
        </div>
        <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === item.bvid"
          @open="recordingActions?.openMenu($event, toTrack(item))" />
      </div>

      <div v-if="hasMore" class="more-wrap">
        <button type="button" class="pill-btn" :disabled="loadingMore" @click="loadVideos(false)">
          {{ loadingMore ? t('feed.loading_more') : t('feed.load_more_uploads') }}
        </button>
      </div>
    </div>

    <MovRecordingActions ref="recordingActions" />
  </div>
</template>

<style scoped lang="scss">
.uploader-page {
  padding: 16px var(--mov-side-pad) 40px;
  max-width: 1080px;
}
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--mov-low);
  font-size: 12.5px;
  background: transparent;
  border: 0;
  padding: 0;
  cursor: pointer;
  margin-bottom: 10px;
  &:hover { color: var(--mov-high); }
}
.profile-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.avatar {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  overflow: hidden;
  flex: none;
  background: var(--mov-tint);
  display: grid;
  place-items: center;
  :deep(img) { width: 100%; height: 100%; object-fit: cover; }
}
.profile-meta {
  flex: 1;
  min-width: 180px;
  h1 {
    margin: 0;
    font: 600 var(--mov-page-title-size)/1.18 var(--mov-serif);
    color: var(--mov-text);
  }
  .sign { margin: 2px 0 0; color: var(--mov-low); font-size: var(--mov-sub-size); }
}
.profile-actions { display: flex; gap: 8px; }
.gold-btn, .pill-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 6px 12px;
  border-radius: var(--mov-radius-control);
  font-size: 12.5px;
  cursor: pointer;
}
.gold-btn {
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  border: 0;
  font-weight: 600;
}
.pill-btn {
  background: var(--mov-tint);
  color: var(--mov-text);
  border: 1px solid var(--mov-line);
}
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 14px 0 8px;
  flex-wrap: wrap;
}
.order-tabs {
  display: inline-flex;
  gap: 5px;
  button {
    padding: 4px 10px;
    border-radius: 999px;
    border: 1px solid var(--mov-line);
    background: transparent;
    color: var(--mov-low);
    font-size: 12px;
    cursor: pointer;
    &.active {
      color: var(--mov-gold);
      border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
      background: var(--mov-tint);
    }
  }
}
.search-box input {
  width: 200px;
  padding: 5px 11px;
  border-radius: 999px;
  border: 1px solid var(--mov-line);
  background: var(--mov-tint);
  color: var(--mov-high);
  font-size: 12.5px;
}
.state-box {
  padding: 36px 16px;
  text-align: center;
  color: var(--mov-low);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.video-list { display: flex; flex-direction: column; }
.video-row {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr) 28px;
  gap: 12px;
  align-items: center;
  padding: 6px 6px;
  border-bottom: 1px solid var(--mov-line);
  cursor: pointer;
  border-radius: var(--mov-radius-row);
  &:hover { background: var(--mov-tint); }
}
.thumb {
  position: relative;
  width: 96px;
  aspect-ratio: 16 / 10;
  border-radius: var(--mov-radius-artwork);
  overflow: hidden;
  background: var(--mov-tint);
  :deep(img) { width: 100%; height: 100%; object-fit: cover; }
}
.dur {
  position: absolute;
  right: 4px;
  bottom: 4px;
  padding: 1px 4px;
  border-radius: var(--mov-radius-badge);
  background: rgba(0, 0, 0, 0.72);
  color: #fff;
  font-size: 10.5px;
  line-height: 1.25;
}
.body { min-width: 0; }
.title { font-size: var(--mov-row-title-size); font-weight: 500; line-height: 1.32; color: var(--mov-high); }
.meta { margin-top: 2px; font-size: var(--mov-row-meta-size); color: var(--mov-low); }
.more-wrap { display: flex; justify-content: center; margin-top: 14px; }
</style>
