<script setup lang="ts">
import MovRowMenu from '@/components/mov/MovRowMenu.vue'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { returnToParent } from '@/utils/returnToParent'
import { useBiliRadarStore } from '@/stores/biliRadar'
import { useMovWorkspaceStore, type BiliMusicUpdateItem } from '@/stores/movWorkspace'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { biliNormalizedPlaylistRow } from '@/modules/classical/presentation'
import MovRecordingActions from '@/components/mov/MovRecordingActions.vue'
import { formatTrackDuration } from '@/utils/timeFormat'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from '@/components/mov/MovIcon.vue'
import MovCoachHint from '@/components/mov/MovCoachHint.vue'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'
import { trackRowBindings } from '@/modules/playback/trackRow'

const { t } = useI18n()
const router = useRouter()
const route = useRoute()
const isRadar = computed(() => route.name === 'bili-radar')
const radar = useBiliRadarStore()
const player = usePlayerStore()
const ws = useMovWorkspaceStore()
const auth = useAuthStore()
const settings = useSettingsStore()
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
const recordingActions = ref<InstanceType<typeof MovRecordingActions> | null>(null)

const authors = computed(() => {
  const seen = new Map<string, number>()
  for (const item of ws.feedItems) {
    if (!item.author) continue
    seen.set(item.author, (seen.get(item.author) || 0) + 1)
  }
  return Array.from(seen.entries()).map(([name, count]) => ({ name, count }))
})

const filteredItems = computed(() => {
  if (isRadar.value) return radar.items
  return ws.focusedAuthors.length
    ? ws.feedItems.filter(item => ws.focusedAuthors.includes(item.author))
    : ws.feedItems
})

const filterLabel = computed(() => {
  if (ws.focusedAuthors.length === 0) return t('home.filter_uploaders')
  if (ws.focusedAuthors.length === 1) return ws.focusedAuthors[0]
  return t('home.selected_authors_count', { count: ws.focusedAuthors.length })
})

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
  if (diffSec < 3600) return t('time.minutes_ago', { n: Math.max(1, Math.floor(diffSec / 60)) })
  if (diffSec < 86400) return t('time.hours_ago', { n: Math.floor(diffSec / 3600) })
  if (diffSec < 86400 * 7) return t('time.days_ago', { n: Math.floor(diffSec / 86400) })
  const d = new Date(ts * 1000)
  return `${d.getMonth() + 1}-${String(d.getDate()).padStart(2, '0')}`
}

const radarBatchKey = computed(() =>
  isRadar.value && radar.items.length
    ? `${radar.items.length}:${radar.items.map(item => item.bvid).join(',')}`
    : '',
)

watch(radarBatchKey, (next, prev) => {
  if (!isRadar.value || !prev || !next || next === prev) return
  const scroller = document.getElementById('mov-content')
  if (scroller && scroller.scrollTop > 8) {
    scroller.scrollTo({ top: 0, behavior: 'smooth' })
  }
})

watch(
  [() => auth.bilibili.loggedIn, () => settings.bilibiliEnabled, isRadar],
  ([loggedIn, biliEnabled, radarMode]) => {
    if (!loggedIn || !biliEnabled) return
    if (radarMode) {
      void radar.ensureLoaded()
    } else {
      void ws.ensureMusicUpdatesLoaded()
    }
  },
  { immediate: true },
)
</script>

<template>
  <div class="mov-feed-page">
    <div class="feed-head" :class="{ 'is-radar': isRadar }">
      <div>
        <button class="back-link" @click="returnToParent(router, 'home')">
          <MovIcon name="left" :size="16" />
          <span>{{ t('feed.back_home') }}</span>
        </button>
        <h1>{{ isRadar ? t('mov.route_radar') : t('mov.route_feed') }}</h1>
        <p class="feed-sub">{{ isRadar ? t('feed.radar_sub') : t('feed.updates_sub') }}</p>
        <p v-if="isRadar && radar.message && radar.items.length" class="feed-sub" role="status">{{ radar.message }}</p>
      </div>
      <div v-if="isRadar" class="feed-actions">
        <button v-if="radar.items.length" class="gold-btn" @click="player.playAll(radar.items.map(feedItemToTrack))">
          {{ t('feed.play_all') }}
        </button>
        <button v-if="auth.bilibili.loggedIn && !radar.expired" class="pill-btn" :disabled="radar.loading" @click="radar.refresh()">
          <MovIcon name="refresh" :size="15" :class="{ 'is-spinning': radar.loading }" />
          {{ radar.loading ? t('feed.filtering') : (radar.failed ? t('settings.retry') : t('feed.another_batch')) }}
        </button>
      </div>
      <div v-else class="feed-actions">
        <button
          class="pill-btn"
          :class="{ on: ws.focusedAuthors.length > 0 }"
          :disabled="!auth.bilibili.loggedIn || authors.length === 0"
          @click="showAuthorPicker = true"
        >
          <MovIcon name="filter" :size="15" />
          <span>{{ filterLabel }}</span>
        </button>
        <button v-if="ws.focusedAuthors.length" class="pill-btn" @click="ws.clearFocusedAuthors()">{{ t('home.all_followed') }}</button>
        <button class="pill-btn" :disabled="ws.feedLoading || !auth.bilibili.loggedIn" @click="ws.refreshMusicUpdates(true)">
          <MovIcon name="refresh" :size="15" />
          <span>{{ ws.feedLoading ? t('feed.refreshing') : t('account_binding.refresh') }}</span>
        </button>
      </div>
    </div>

    <MovCoachHint
      v-if="isRadar"
      hint-key="explore_for_you_v1"
      :active="isRadar && settings.bilibiliEnabled"
      :text="t('feed.radar_coach')"
    />

    <div v-if="!settings.bilibiliEnabled" class="feed-empty">
      <p>{{ t('feed.bili_disabled') }}</p>
      <button class="gold-btn" @click="router.push({ name: 'settings' })">{{ t('player.go_to_settings') }}</button>
    </div>

    <div v-else-if="!auth.bilibili.loggedIn" class="feed-empty">
      <p v-if="isRadar">{{ t('feed.radar_login_prompt') }}</p>
      <p v-else>{{ t('feed.updates_login_prompt') }}</p>
      <button class="gold-btn" @click="router.push({ name: 'settings' })">{{ t('home.go_account_settings') }}</button>
    </div>

    <div v-else-if="isRadar && !radar.items.length" class="feed-empty" role="status">
      <p>{{ radar.loading ? t('feed.radar_loading') : (radar.message || t('feed.radar_fallback')) }}</p>
      <button v-if="radar.expired" class="gold-btn" @click="router.push({ name: 'settings' })">{{ t('feed.relogin_bili') }}</button>
      <button v-else-if="!radar.loading" class="gold-btn" @click="radar.refresh()">
        {{ radar.failed ? t('settings.retry') : t('feed.another_batch') }}
      </button>
    </div>

    <div v-else-if="!isRadar && ws.feedExpired" class="feed-empty" role="status">
      <p>{{ ws.feedError || t('feed.bili_expired') }}</p>
      <button class="gold-btn" @click="router.push({ name: 'settings' })">{{ t('feed.relogin_bili') }}</button>
    </div>

    <div v-else-if="!isRadar && ws.feedError && filteredItems.length === 0" class="feed-empty">
      <p>{{ ws.feedError }}</p>
      <button class="gold-btn" @click="ws.refreshMusicUpdates(true)">{{ t('settings.retry') }}</button>
    </div>

    <div v-else-if="filteredItems.length === 0 && !ws.feedLoading" class="feed-empty">
      <p>{{ ws.focusedAuthors.length ? t('home.feed_empty_filtered') : t('home.feed_empty') }}</p>
      <button v-if="ws.focusedAuthors.length" class="gold-btn" @click="ws.clearFocusedAuthors()">{{ t('home.show_all_followed') }}</button>
      <button v-else class="gold-btn" @click="ws.refreshMusicUpdates(true)">{{ t('bili_parts.reload') }}</button>
    </div>

    <div v-else-if="filteredItems.length === 0 && ws.feedLoading" class="feed-empty">
      <p>{{ t('home.feed_loading') }}</p>
    </div>

    <div v-else class="feed-list">
      <div
        v-for="item in filteredItems"
        :key="item.bvid"
        class="feed-row"
        v-bind="trackRowBindings(() => recordingActions?.activate(feedItemToTrack(item)))"
        @pointerdown.left="recordingActions?.prepare(item.bvid)"
        @contextmenu.prevent="recordingActions?.openMenu($event, feedItemToTrack(item))"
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
        <MovRowMenu :busy="!!recordingActions?.pending && recordingActions.pending === item.bvid"
          @open="recordingActions?.openMenu($event, feedItemToTrack(item))" />
      </div>

      <div v-if="!isRadar && ws.feedHasMore" class="feed-more-wrap">
        <button class="pill-btn" :disabled="ws.feedLoading" @click="ws.loadMoreMusicUpdates()">
          {{ ws.feedLoading ? t('feed.loading_more') : t('feed.load_more_uploads') }}
        </button>
      </div>
      <div v-else-if="isRadar && auth.bilibili.loggedIn && !radar.expired" class="feed-more-wrap">
        <button class="pill-btn" :disabled="radar.loading" @click="radar.refresh()">
          <MovIcon name="refresh" :size="15" :class="{ 'is-spinning': radar.loading }" />
          {{ radar.loading ? t('feed.filtering') : (radar.failed ? t('settings.retry') : t('feed.another_batch')) }}
        </button>
      </div>
    </div>

    <!-- 筛选 UP 主弹层 -->
    <Teleport to="body">
      <div v-if="showAuthorPicker" class="mov-modal-backdrop" @click.self="showAuthorPicker = false">
        <div class="mov-modal-card">
          <div class="mov-modal-head">
            <h3>{{ ws.focusedAuthors.length ? t('home.filter_uploaders_selected', { count: ws.focusedAuthors.length }) : t('home.filter_uploaders') }}</h3>
            <button class="mov-modal-close" @click="showAuthorPicker = false">
              <MovIcon name="close" :size="18" />
            </button>
          </div>
          <div class="author-list mov-scroll">
            <button
              class="author-option"
              :class="{ active: ws.focusedAuthors.length === 0 }"
              @click="ws.clearFocusedAuthors()"
            >
              <span>{{ t('home.all_followed') }}</span>
              <small>{{ ws.feedItems.length }}</small>
            </button>
            <button
              v-for="a in authors"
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
    font: 600 var(--mov-page-title-size)/1.2 var(--mov-serif);
    color: var(--mov-text);
  }

  &.is-radar {
    position: sticky;
    top: 0;
    z-index: 10;
    margin-top: -14px;
    padding-top: 14px;
    background: var(--mov-base);
  }
}

.is-spinning {
  animation: feed-spin 0.9s linear infinite;
}

@keyframes feed-spin {
  to { transform: rotate(360deg); }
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
  border-radius: var(--mov-radius-control);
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
  border-radius: var(--mov-radius-control);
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
  &:focus { outline: none; background: var(--mov-tint); }
  &:focus-visible { outline: 1px solid var(--mov-gold); outline-offset: -1px; }
  display: grid;
  grid-template-columns: 124px minmax(0, 1fr) 28px;
  gap: 16px;
  align-items: center;
  padding: 11px 10px;
  border-bottom: 1px solid var(--mov-line);
  border-radius: var(--mov-radius-row);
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

.thumb-dur {
  position: absolute;
  right: 5px;
  bottom: 5px;
  padding: 1px 5px;
  border-radius: var(--mov-radius-badge);
  background: rgba(14, 12, 10, 0.78);
  color: #f4ece3;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.feed-body {
  min-width: 0;
}

.feed-title {
  font-size: var(--mov-row-title-size);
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
  font-size: var(--mov-row-meta-size);
  color: var(--mov-sub);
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
</style>
