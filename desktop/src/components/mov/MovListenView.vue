<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { getCurrentWindow } from '@tauri-apps/api/window'
import { usePlayerStore, displayAlbum } from '@/stores/player'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import { useToastStore } from '@/stores/toast'
import { classicalPlayerTitle, classicalRecordingCredit } from '@/modules/classical/presentation'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { hasOriginal, hasYouTubeOriginal, openExternalVideo } from '@/modules/sourceInspector/openOriginal'
import { storedPart } from '@/modules/sourceInspector/originalVideo'
import { extractTrackBvid } from '@/modules/playback/biliParts'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import { resolveTrackSource } from '@/utils/trackSource'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import SourceInspector from '@/components/SourceInspector.vue'
import MovIcon from './MovIcon.vue'
import MovPlaybackModeButton from './MovPlaybackModeButton.vue'
import MovDownloadButton from './MovDownloadButton.vue'
import MovSourceMark from './MovSourceMark.vue'
import NeteaseVipBadge from './NeteaseVipBadge.vue'

const emit = defineEmits<{ close: [] }>()

const { t } = useI18n()
const router = useRouter()
const player = usePlayerStore()
const liked = useLikedSongsStore()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()
const inspector = useSourceInspectorStore()
const toast = useToastStore()

const isMac = /Mac|iPhone|iPad/.test(
  (navigator as any).userAgentData?.platform || navigator.platform || navigator.userAgent,
)
const appWindow = getCurrentWindow()

const draggingSeek = ref<number | null>(null)
const prevVolume = ref(0.68)
const sourceInspectorRef = ref<InstanceType<typeof SourceInspector> | null>(null)

const track = computed(() => player.currentTrack)
const coverUrl = computed(() => getTrackCoverUrl(track.value))
const isLiked = computed(() => liked.isTrackLiked(track.value))
const durationMs = computed(() => Math.max(0, player.durationMs || track.value?.durationMs || 0))
const displayPosMs = computed(() => draggingSeek.value ?? player.interpolatedPositionMs)
const progressPct = computed(() => durationMs.value > 0 ? Math.min(100, (displayPosMs.value / durationMs.value) * 100) : 0)
const chapterTicks = computed(() => {
  if (!inspector.isBilibili || !inspector.chapters.length || durationMs.value <= 0) return []
  return inspector.chapters
    .map(ch => ({
      label: ch.label,
      startSeconds: ch.startSeconds,
      pct: Math.min(100, Math.max(0, ((ch.startSeconds * 1000) / durationMs.value) * 100)),
    }))
    .filter(t => t.pct > 0.5 && t.pct < 99.5)
})
const currentChapterLabel = computed(() => {
  if (!inspector.isBilibili || !inspector.chapters.length) return ''
  const sec = Math.floor(displayPosMs.value / 1000)
  let current = ''
  for (const ch of inspector.chapters) {
    if (ch.startSeconds <= sec) current = ch.label
    else break
  }
  return current
})
const volumePct = computed(() => Math.round((player.volume || 0) * 100))
const hasTimer = computed(() => player.isSleepTimerActive)
const sleepBadgeText = computed(() => {
  if (!player.isSleepTimerActive) return ''
  if (player.sleepTimerMode === 'end_of_track') return t('mov.sleep_end_of_track_short')
  if (player.sleepTimerMode === 'end_of_queue') return t('mov.sleep_end_of_queue_short')
  const sec = Math.max(0, player.sleepRemainingSeconds)
  const h = Math.floor(sec / 3600)
  const m = Math.floor((sec % 3600) / 60)
  const s = sec % 60
  return h > 0
    ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
    : `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
})

const currentSource = computed(() => resolveTrackSource(track.value))
const isNeteaseCurrent = computed(() => isNeteaseTrack(track.value))
const canOpenBili = computed(() => hasOriginal(track.value))
const canOpenYouTube = computed(() => hasYouTubeOriginal(track.value))
const canOpenByline = computed(() => canOpenBili.value || canOpenYouTube.value || isNeteaseCurrent.value)

// 对齐手机端 BBPlayerPlaybackContent：作品、作曲家、演奏者与录音资料分层展示，B 站 UP 前置图标，网易云等跟在署名后
const displayFields = computed(() => (track.value ? classical.displayForTrack(track.value) : null))
const playerTitle = computed(() => (displayFields.value ? classicalPlayerTitle(displayFields.value) : null))
const trackCredit = computed(() => (track.value ? classicalRecordingCredit(track.value) : null))
const verifiedUploader = computed(() => {
  if (currentSource.value !== 'bilibili') return null
  return inspector.info?.owner?.trim() || trackCredit.value?.uploader || track.value?.artist?.trim() || null
})
const displayPerformer = computed(() => {
  if (playerTitle.value?.performer) return playerTitle.value.performer
  if (currentSource.value !== 'bilibili') return trackCredit.value?.performer || null
  return null
})
const displaySecondaryByline = computed(() => {
  if (currentSource.value === 'bilibili') return verifiedUploader.value || 'Bilibili'
  if (currentSource.value === 'youtube' && trackCredit.value?.platform) return trackCredit.value.platform
  const artist = track.value?.artist?.trim()
  if (artist && (!displayPerformer.value || artist.toLowerCase() !== displayPerformer.value.toLowerCase())) {
    return artist
  }
  return null
})
const sourceMarkBeforeCredit = computed(() =>
  currentSource.value === 'bilibili' || currentSource.value === 'youtube',
)
const showSourceMarkOnPerformer = computed(() =>
  currentSource.value !== 'unknown'
  && !sourceMarkBeforeCredit.value
  && !displaySecondaryByline.value
  && Boolean(displayPerformer.value),
)
const fallbackSourceLabel = computed(() => {
  if (currentSource.value === 'netease') return t('source.netease')
  if (currentSource.value === 'qq') return t('qq.source')
  if (currentSource.value === 'local') return t('original_title.local_file')
  if (currentSource.value === 'youtube') return 'YouTube'
  if (currentSource.value === 'bilibili') return 'Bilibili'
  return ''
})

function openOriginalTitle() {
  if (!track.value) return
  ws.openOriginalTitleDialog(track.value, {
    submissionTitle: inspector.isBilibili ? inspector.info?.title : undefined,
    uploader: verifiedUploader.value,
  })
}

function openSourceExternal() {
  if (isNeteaseCurrent.value) {
    void openNeteaseTrackArtist(track.value, router, ws, toast)
    return
  }
  if (currentSource.value === 'bilibili') {
    const ownerMid = inspector.info?.ownerMid
    if (ownerMid && ownerMid > 0) {
      ws.listenOpen = false
      ws.setSidePanel(false)
      void router.push({
        name: 'bili-uploader',
        params: { mid: ownerMid },
        query: verifiedUploader.value ? { name: verifiedUploader.value } : undefined,
      })
      return
    }
  }
  void openExternalVideo(track.value)
}

function openCurrentNeteaseAlbum() {
  if (!isNeteaseCurrent.value) return
  void openNeteaseTrackAlbum(track.value, router, ws, toast)
}

function openCurrentNeteaseArtist() {
  if (!isNeteaseCurrent.value) return
  void openNeteaseTrackArtist(track.value, router, ws, toast)
}

const originText = computed(() => {
  if (currentSource.value === 'bilibili') {
    const partNo = storedPart(track.value)
    const bvid = extractTrackBvid(track.value)
    const sameBvidCount = bvid
      ? player.queue.reduce((acc, item) => acc + (extractTrackBvid(item) === bvid ? 1 : 0), 0)
      : 0
    if (partNo && (partNo > 1 || sameBvidCount > 1)) return `P${partNo}`
    return ''
  }
  const alb = track.value?.album ? displayAlbum(track.value.album) : ''
  return alb || track.value?.artist || t('listen.current_queue')
})

function fmtMs(ms: number): string {
  const s = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  return (h > 0 ? `${h}:` : '') + `${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`
}

function onSeekInput(e: Event) {
  draggingSeek.value = Number((e.target as HTMLInputElement).value)
}

function onSeekCommit(e: Event) {
  const val = Number((e.target as HTMLInputElement).value)
  draggingSeek.value = null
  void player.seekTo(val)
}

function onVolumeInput(e: Event) {
  const v = Number((e.target as HTMLInputElement).value) / 100
  if (v > 0) prevVolume.value = v
  void player.setVolume(v)
}

function toggleMute() {
  if (player.volume > 0) {
    prevVolume.value = player.volume
    void player.setVolume(0)
  } else {
    void player.setVolume(prevVolume.value || 0.68)
  }
}

function minimize() { appWindow.minimize().catch(() => {}) }
function toggleMaximize() { appWindow.toggleMaximize().catch(() => {}) }
function closeWin() { appWindow.close().catch(() => {}) }
</script>

<template>
  <section id="mov-listen" :aria-label="t('listen.page_label')">
    <!-- 封面动态氛围背景 -->
    <div
      class="listen-bg"
      :style="coverUrl ? { backgroundImage: `url(${coverUrl})` } : undefined"
    />
    <div class="listen-scrim" />

    <!-- 顶栏 -->
    <header class="listen-top" data-tauri-drag-region>
      <button class="back-btn" :title="t('listen.back_title')" data-tauri-drag-region="false" @click="emit('close')">
        <MovIcon name="down" :size="20" />
        <span>{{ t('listen.collapse') }}</span>
      </button>

      <div class="origin mov-trunc" data-tauri-drag-region>
        <span>{{ t('mov.now_playing') }}</span>
        <button
          v-if="isNeteaseCurrent"
          type="button"
          class="origin-link"
          :title="t('listen.view_netease_album')"
          data-tauri-drag-region="false"
          @click="openCurrentNeteaseAlbum"
        >{{ originText }}</button>
        <span v-else-if="originText" class="origin-text">{{ originText }}</span>
      </div>

      <div class="top-right" data-tauri-drag-region="false">
        <div v-if="!isMac" class="win-controls">
          <button class="win-btn" type="button" :title="t('mov.win_minimize')" @click="minimize">
            <svg width="11" height="11" viewBox="0 0 12 12"><rect x="1.5" y="5.5" width="9" height="1" fill="currentColor" /></svg>
          </button>
          <button class="win-btn" type="button" :title="t('mov.win_maximize')" @click="toggleMaximize">
            <svg width="11" height="11" viewBox="0 0 12 12"><rect x="2" y="2" width="8" height="8" fill="none" stroke="currentColor" stroke-width="1" /></svg>
          </button>
          <button class="win-btn win-close" type="button" :title="t('mov.win_close')" @click="closeWin">
            <svg width="11" height="11" viewBox="0 0 12 12">
              <line x1="2" y1="2" x2="10" y2="10" stroke="currentColor" stroke-width="1.1" />
              <line x1="10" y1="2" x2="2" y2="10" stroke="currentColor" stroke-width="1.1" />
            </svg>
          </button>
        </div>
      </div>
    </header>

    <!-- 沉浸式左右两栏主体（43% / 57%） -->
    <div class="listen-body">
      <div class="spin">
        <div class="sleeve">
          <BilibiliCoverImage v-if="coverUrl" :src="coverUrl">
            <MovIcon name="equal" :size="48" />
          </BilibiliCoverImage>
          <MovIcon v-else name="equal" :size="48" />
        </div>

        <div class="np-meta">
          <div v-if="playerTitle?.composer" class="who">
            <span class="mov-trunc">{{ playerTitle.composer }}</span>
          </div>
          <div class="title-row">
            <h1
              class="np-headline"
              :title="track?.title"
              @contextmenu.prevent="openOriginalTitle"
            >{{ playerTitle?.headline || track?.title || t('mov.not_playing') }}</h1>
            <button
              class="icon-btn"
              :class="{ on: isLiked }"
              :title="t('mov.like')"
              :disabled="!track"
              @click="track && liked.toggleTrack(track)"
            >
              <MovIcon name="heart" :filled="isLiked" :size="22" />
            </button>
          </div>
          <p
            v-if="displayPerformer"
            class="artist"
            :class="{ clickable: isNeteaseCurrent }"
            :title="isNeteaseCurrent ? t('listen.view_artist_named', { name: displayPerformer }) : displayPerformer"
            @click="isNeteaseCurrent && openCurrentNeteaseArtist()"
          >
            <span class="artist-text">{{ displayPerformer }}</span>
            <MovSourceMark v-if="showSourceMarkOnPerformer" :source="currentSource" :size="14" class="credit-mark" />
            <NeteaseVipBadge v-if="showSourceMarkOnPerformer && isNeteaseCurrent" :track="track" />
          </p>
          <p v-if="playerTitle?.details" class="np-details" :title="playerTitle.details">{{ playerTitle.details }}</p>
          <p
            v-if="displaySecondaryByline"
            class="np-byline"
            :class="{ clickable: canOpenByline }"
            :title="isNeteaseCurrent ? t('listen.view_artist_named', { name: displaySecondaryByline }) : (canOpenYouTube ? t('mov.open_youtube_video') : (canOpenBili ? (inspector.info?.ownerMid ? t('listen.view_uploader_named', { name: displaySecondaryByline }) : t('mov.open_bili_video')) : displaySecondaryByline))"
            @click="canOpenByline && openSourceExternal()"
          >
            <MovSourceMark v-if="currentSource !== 'unknown' && sourceMarkBeforeCredit" :source="currentSource" :size="14" class="credit-mark" />
            <span class="mov-trunc">{{ displaySecondaryByline }}</span>
            <MovSourceMark v-if="currentSource !== 'unknown' && !sourceMarkBeforeCredit" :source="currentSource" :size="14" class="credit-mark" />
            <NeteaseVipBadge v-if="isNeteaseCurrent" :track="track" />
          </p>
          <p
            v-else-if="!showSourceMarkOnPerformer && currentSource !== 'unknown' && fallbackSourceLabel"
            class="np-byline"
            :class="{ clickable: canOpenByline }"
            :title="canOpenYouTube ? t('mov.open_youtube_video') : (canOpenBili ? t('mov.open_bili_video') : undefined)"
            @click="canOpenByline && openSourceExternal()"
          >
            <MovSourceMark v-if="sourceMarkBeforeCredit" :source="currentSource" :size="14" class="credit-mark" />
            <span class="mov-trunc">{{ fallbackSourceLabel }}</span>
            <MovSourceMark v-if="!sourceMarkBeforeCredit" :source="currentSource" :size="14" class="credit-mark" />
            <NeteaseVipBadge v-if="isNeteaseCurrent" :track="track" />
          </p>
        </div>

        <div class="np-transport">
          <div class="scrub">
            <div class="scrub-track-wrap">
              <input
                type="range"
                class="mov-range scrub-input"
                :aria-label="t('mov.seek_bar')"
                :min="0"
                :max="Math.max(1, durationMs)"
                :value="displayPosMs"
                :disabled="!track || durationMs <= 0"
                :style="{ '--p': `${progressPct}%` }"
                @input="onSeekInput"
                @change="onSeekCommit"
              />
              <div v-if="chapterTicks.length" class="scrub-ticks" aria-hidden="true">
                <span
                  v-for="(tick, idx) in chapterTicks"
                  :key="`${tick.startSeconds}-${idx}`"
                  class="scrub-tick"
                  :style="{ left: `${tick.pct}%` }"
                  :title="tick.label"
                />
              </div>
            </div>
            <span class="time left">{{ fmtMs(displayPosMs) }}</span>
            <button
              v-if="currentChapterLabel"
              type="button"
              class="chapter-now mov-trunc"
              :title="currentChapterLabel"
              @click="sourceInspectorRef?.locateCurrentChapter()"
            >{{ currentChapterLabel }}</button>
            <span class="time right">{{ fmtMs(durationMs) }}</span>
          </div>

          <div class="controls">
            <MovPlaybackModeButton mode="shuffle" :size="21" />
            <button class="icon-btn" :title="t('mov.prev_track')" @click="player.previous()">
              <MovIcon name="prev" :size="22" />
            </button>
            <button
              class="major-btn"
              :class="{ loading: player.isLoadingAudioSlow }"
              :title="player.isLoadingAudio ? t('mov.loading_audio') : (player.isPlaying ? t('mov.pause') : t('mov.play'))"
              :aria-busy="player.isLoadingAudio || undefined"
              @click="player.togglePlayPause()"
            >
              <span v-if="player.isLoadingAudioSlow" class="btn-spinner" aria-hidden="true" />
              <MovIcon v-else :name="player.isPlaying ? 'pause' : 'play'" :size="26" />
            </button>
            <button class="icon-btn" :title="t('mov.next_track')" @click="player.next()">
              <MovIcon name="next" :size="22" />
            </button>
            <MovPlaybackModeButton mode="repeat" :size="21" />
          </div>
        </div>

        <div class="np-tools">
          <div class="vol-group">
            <button class="icon-btn" :title="t('mov.mute')" @click="toggleMute">
              <MovIcon :name="volumePct > 0 ? 'volume' : 'mute'" :size="19" />
            </button>
            <input
              type="range"
              class="mov-range vol-range"
              :aria-label="t('mov.volume')"
              min="0"
              max="100"
              :value="volumePct"
              :style="{ '--p': `${volumePct}%` }"
              @input="onVolumeInput"
            />
          </div>
          <div class="tool-group">
            <MovDownloadButton :track="track" />
            <button
              v-if="isNeteaseCurrent"
              class="icon-btn"
              :title="t('listen.view_netease_album')"
              @click="openCurrentNeteaseAlbum"
            >
              <MovIcon name="album" :size="19" />
            </button>
            <button
              v-if="isNeteaseCurrent"
              class="icon-btn"
              :title="t('listen.view_netease_artist')"
              @click="openCurrentNeteaseArtist"
            >
              <MovIcon name="artist" :size="19" />
            </button>
            <button class="icon-btn" :title="t('mov.action_save_playlist')" :disabled="!track" @click="track && ws.openSaveDialog(track)">
              <MovIcon name="addlist" :size="19" />
            </button>
            <button
              class="timer-btn"
              :class="{ on: hasTimer }"
              :title="t('mov.sleep_timer')"
              @click="ws.showSleepModal = true"
            >
              <MovIcon name="clock" :size="19" />
              <span v-if="sleepBadgeText" class="timer-badge">{{ sleepBadgeText }}</span>
            </button>
          </div>
        </div>
      </div>

      <!-- 右栏：投稿简介 + 章节 + 独立滚动播放队列（同屏常驻，不切换） -->
      <div class="np-right">
        <SourceInspector ref="sourceInspectorRef" in-listen />
      </div>
    </div>
  </section>
</template>

<style scoped lang="scss">
#mov-listen {
  position: fixed;
  inset: 0;
  z-index: 40;
  background: #1b1613;
  color: #fff5ea;
  display: grid;
  grid-template-rows: clamp(54px, 7.2vh, 72px) minmax(0, 1fr);
  overflow: hidden;
  isolation: isolate;
  --mov-text: #fff5ea;
  --mov-low: #e4d8ca;
  --mov-sub: #c9b8a8;
  --mov-base: #1b1613;
  --mov-surface: #26201c;
  --mov-hover: rgba(255, 255, 255, 0.068);
  --mov-tint: color-mix(in srgb, var(--mov-cover-primary, #ffc18c) 14%, transparent);
  --mov-listen-group-bg: color-mix(in srgb, var(--mov-cover-primary, #ffc18c) 8%, #201b17);
  --mov-line: rgba(255, 228, 202, 0.14);
  --mov-gold: var(--mov-cover-primary, #ffc18c);
  --mov-gold-ink: var(--mov-cover-on-primary, #351f0c);
  --md-primary: var(--mov-cover-primary, #ffc18c);
  --md-on-surface: #fff5ea;
  --md-on-surface-variant: #c9b8a8;
  --md-outline-variant: rgba(255, 228, 202, 0.16);
  --md-surface-container: rgba(30, 24, 20, 0.92);
  --md-surface-container-high: #2d2722;
  --md-surface-container-highest: #3a322c;
  --mov-panel-bg: rgba(26, 21, 18, 0.96);
}

.listen-bg {
  position: absolute;
  inset: -22%;
  z-index: -2;
  background-position: center 42%;
  background-size: cover;
  filter: blur(95px) saturate(1.12);
  opacity: 0.48;
  pointer-events: none;
}

.listen-scrim {
  position: absolute;
  inset: 0;
  z-index: -1;
  background:
    linear-gradient(105deg, rgba(36, 24, 18, 0.35) 0%, rgba(37, 26, 20, 0.48) 30%, rgba(27, 22, 19, 0.85) 72%, rgba(23, 19, 17, 0.94)),
    linear-gradient(transparent 15%, rgba(21, 15, 11, 0.78));
  pointer-events: none;
}

.listen-top {
  display: grid;
  grid-template-columns: 1fr minmax(0, 2fr) 1fr;
  align-items: center;
  padding: 0 0 0 24px;
  color: #e4d8ca;
  user-select: none;
}

.back-btn {
  justify-self: start;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  color: #e7d6c7;
  padding: 6px 10px;
  border-radius: 8px;
  background: none;
  border: 0;
  cursor: pointer;
  white-space: nowrap;

  &:hover {
    background: rgba(255, 255, 255, 0.08);
    color: var(--mov-gold);
  }
}

.origin {
  text-align: center;
  font-size: 13.5px;
  color: #e7d6c7;

  > span:first-child {
    font-size: 12px;
    color: var(--mov-sub);
    letter-spacing: 0.8px;
  }

  .origin-text {
    margin-left: 10px;
    font-size: 13.5px;
    color: #e7d6c7;
    letter-spacing: 0;
  }

  .origin-link {
    margin-left: 10px;
    background: none;
    border: 0;
    padding: 2px 6px;
    border-radius: 6px;
    font: inherit;
    color: inherit;
    cursor: pointer;
    transition: background 0.14s, color 0.14s;

    &:hover {
      background: rgba(255, 255, 255, 0.08);
      color: var(--mov-gold);
    }
  }
}

.top-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  height: 100%;
}

.win-controls {
  display: flex;
  align-items: stretch;
  height: 100%;
  margin-left: 4px;
}

.win-btn {
  width: 44px;
  height: 100%;
  border-radius: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #e4d8ca;
  background: none;
  border: 0;
  cursor: pointer;

  &:hover { background: rgba(255, 255, 255, 0.09); color: #fff; }
  &.win-close:hover { background: #c42b1c; color: #fff; }
}

.listen-body {
  width: min(88vw, 1440px);
  margin: 0 auto;
  display: grid;
  grid-template-columns: minmax(0, 43fr) minmax(0, 57fr);
  gap: clamp(28px, 6vw, 88px);
  align-items: center;
  height: 100%;
  min-height: 0;
  padding: 4px 16px 3.5vh;
}

.spin {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-width: 0;
  min-height: 0;
  width: min(100%, 490px);
  justify-self: center;
}

.sleeve {
  width: min(84%, 332px, 36vh);
  aspect-ratio: 1;
  border-radius: clamp(12px, 2vh, 22px);
  overflow: hidden;
  background: rgba(255, 255, 255, 0.06);
  box-shadow: 0 25px 58px rgba(16, 8, 3, 0.42), 0 3px 12px rgba(19, 9, 5, 0.18);
  display: flex;
  align-items: center;
  justify-content: center;
  color: rgba(255, 255, 255, 0.35);
  flex: none;

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.np-meta {
  width: 100%;
  margin-top: clamp(14px, 2.2vh, 26px);

  .who {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    color: var(--mov-gold);
    font-size: 11px;
    letter-spacing: 1.8px;
    text-transform: uppercase;
    font-weight: 600;
  }

  .title-row {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    margin: 6px 0 6px;
  }

  .np-headline {
    flex: 1;
    min-width: 0;
    margin: 0;
    font: 600 clamp(19px, min(1.85vw, 2.75vh), 28px)/1.24 var(--mov-serif);
    letter-spacing: -0.3px;
    text-wrap: pretty;
    overflow-wrap: anywhere;
    color: #fff5ea;
    display: -webkit-box;
    -webkit-line-clamp: 4;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }

  .artist {
    margin: 0;
    display: flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
    font-size: clamp(13.5px, 1.55vh, 16px);
    line-height: 1.38;
    color: #ecdccc;

    &.clickable {
      cursor: pointer;

      &:hover {
        color: var(--mov-gold);
      }
    }
  }

  .artist-text {
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    word-break: break-word;
  }

  .np-details {
    margin: 4px 0 0;
    font-size: 12.5px;
    line-height: 1.4;
    color: var(--mov-sub);
    font-variant-numeric: tabular-nums;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }

  .np-byline {
    margin: 4px 0 0;
    display: inline-flex;
    align-items: center;
    gap: 6px;
    max-width: 100%;
    font-size: 13px;
    color: var(--mov-sub);
    opacity: 0.9;

    &.clickable {
      cursor: pointer;

      &:hover {
        color: var(--mov-gold);
        opacity: 1;
      }
    }
  }

  .credit-mark {
    opacity: 0.86;
    flex: none;
  }
}

.np-transport {
  width: 100%;
  margin-top: clamp(12px, 2.2vh, 26px);

  .scrub {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr) auto;
    align-items: center;
    gap: 4px 10px;
  }

  .scrub-track-wrap {
    grid-row: 1;
    grid-column: 1 / -1;
    position: relative;
    display: flex;
    align-items: center;
  }

  .scrub-input {
    width: 100%;
    position: relative;
    z-index: 2;
  }

  .scrub-ticks {
    position: absolute;
    left: 6px;
    right: 6px;
    top: 50%;
    height: 10px;
    transform: translateY(-50%);
    pointer-events: none;
    z-index: 1;
  }

  .scrub-tick {
    position: absolute;
    top: 1px;
    width: 2px;
    height: 8px;
    border-radius: 1px;
    background: color-mix(in srgb, var(--mov-gold, #e5c38b) 72%, transparent);
    transform: translateX(-50%);
  }

  .time {
    font-size: 12px;
    color: #dcc9b8;
    font-variant-numeric: tabular-nums;
    &.left { grid-column: 1; text-align: left; }
    &.right { grid-column: 3; text-align: right; }
  }

  .chapter-now {
    grid-column: 2;
    justify-self: center;
    max-width: 100%;
    text-align: center;
    font-size: 12px;
    color: var(--mov-gold, #e5c38b);
    opacity: 0.92;
    background: none;
    border: 0;
    padding: 0 4px;
    border-radius: 4px;
    cursor: pointer;

    &:hover {
      opacity: 1;
      text-decoration: underline;
      text-underline-offset: 3px;
    }

    &:focus-visible {
      outline: 2px solid var(--mov-gold);
      outline-offset: 1px;
    }
  }

  .controls {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: clamp(12px, 1.8vh, 24px) 2% 0;
  }

  .major-btn {
    width: clamp(48px, 6.8vh, 66px);
    height: clamp(48px, 6.8vh, 66px);
    border-radius: 50%;
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
    display: inline-flex;
    align-items: center;
    justify-content: center;
    border: 0;
    cursor: pointer;
    box-shadow: 0 5px 18px rgba(30, 14, 7, 0.2);

    &:hover { filter: brightness(1.08); }

    &.loading { cursor: progress; }
  }

  .btn-spinner {
    width: 22px;
    height: 22px;
    border-radius: 50%;
    border: 2.5px solid color-mix(in srgb, var(--mov-gold-ink) 28%, transparent);
    border-top-color: var(--mov-gold-ink);
    animation: mov-listen-spin 0.75s linear infinite;
  }
}

@keyframes mov-listen-spin {
  to { transform: rotate(360deg); }
}

.np-tools {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  gap: 8px;
  margin-top: clamp(12px, 2vh, 24px);
  color: #e0cdbc;

  .vol-group,
  .tool-group {
    display: flex;
    align-items: center;
    gap: 6px;
  }

  .vol-range {
    width: clamp(80px, 8.5vw, 140px);
  }
}

.icon-btn {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #e8d8c8;
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;

  &:hover:not(:disabled) {
    background: rgba(255, 255, 255, 0.08);
    color: var(--mov-gold);
  }

  &.on {
    color: var(--mov-gold);
  }

  &:disabled {
    opacity: 0.35;
    cursor: default;
  }
}

.text-pill-btn {
  height: 28px;
  padding: 0 10px;
  border-radius: 999px;
  border: 1px solid rgba(255, 228, 202, 0.22);
  background: rgba(255, 255, 255, 0.05);
  color: #e8d8c8;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  white-space: nowrap;

  &:hover:not(:disabled) {
    background: rgba(255, 255, 255, 0.12);
    border-color: color-mix(in srgb, var(--mov-gold) 55%, transparent);
    color: var(--mov-gold);
  }

  &:disabled {
    opacity: 0.35;
    cursor: default;
  }
}

.timer-btn {
  min-width: 36px;
  height: 36px;
  padding: 0 8px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  color: #e8d8c8;
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;

  &:hover {
    background: rgba(255, 255, 255, 0.08);
    color: var(--mov-gold);
  }

  &.on {
    color: var(--mov-gold);
    background: color-mix(in srgb, var(--mov-gold) 14%, transparent);
  }
}

.timer-badge {
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.01em;
}

.np-right {
  height: min(82vh, 920px);
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-self: center;

  :deep(.si) {
    padding-left: 0;
    border-left: 0;
  }
}

@media (min-width: 821px) and (max-width: 1040px) {
  .np-tools .vol-range { display: none; }
}

@media (max-width: 820px) {
  .listen-body {
    display: flex;
    flex-direction: column;
    overflow: hidden;
    align-items: stretch;
    gap: 14px;
    padding: 4px 16px 14px;
  }

  .spin {
    flex: none;
    width: 100%;
    max-width: 100%;
    display: grid;
    grid-template-columns: 76px minmax(0, 1fr);
    column-gap: 14px;
    row-gap: 10px;
    align-items: center;
  }

  .sleeve {
    width: 76px;
    height: 76px;
    grid-row: 1;
    grid-column: 1;
    border-radius: 10px;
  }

  .np-meta {
    grid-row: 1;
    grid-column: 2;
    margin-top: 0;
    min-width: 0;

    .title-row {
      margin: 2px 0 4px;
      gap: 6px;
    }

    .np-headline {
      font-size: clamp(16px, 2.8vw, 20px);
      line-height: 1.26;
      -webkit-line-clamp: 2;
    }

    .artist {
      font-size: 13px;
    }

    .np-details,
    .np-byline {
      -webkit-line-clamp: 1;
      font-size: 12px;
    }
  }

  .np-transport {
    grid-row: 2;
    grid-column: 1 / -1;
    margin-top: 0;

    .controls {
      margin: 6px 2% 0;
    }

    .major-btn {
      width: 44px;
      height: 44px;
    }
  }

  .np-tools {
    grid-row: 3;
    grid-column: 1 / -1;
    margin-top: 0;
  }

  .np-right {
    width: 100%;
    height: auto;
    flex: 1 1 0%;
    min-height: 0;
  }
}
</style>
