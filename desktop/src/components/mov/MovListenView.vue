<script setup lang="ts">
import { isMacPlatform as isMac } from '@/modules/shortcuts/platform'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { invoke } from '@tauri-apps/api/core'
import { getCurrentWindow } from '@tauri-apps/api/window'
import { usePlayerStore, displayAlbum } from '@/stores/player'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import { useToastStore } from '@/stores/toast'
import { useTrackGainStore } from '@/stores/trackGain'
import { useSettingsStore } from '@/stores/settings'
import { useCoverPalette } from '@/composables/useCoverPalette'
import { useResolvedDarkTheme } from '@/composables/useResolvedDarkTheme'
import {
  isCoverBlurBackgroundMode,
  isHyperBackgroundMode,
  resolveCoverBlurRadiusPx,
} from '@/modules/playback/nowPlayingVisual'
import { gainToSliderPct, sliderPctToGain } from '@/utils/volumeCurve'
import { classicalPlayerTitle, classicalRecordingCredit } from '@/modules/classical/presentation'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { hasOriginal, hasYouTubeOriginal, openExternalVideo } from '@/modules/sourceInspector/openOriginal'
import { storedPart } from '@/modules/sourceInspector/originalVideo'
import {
  loadCoverAspectOverrides,
  resolveEffectiveCoverFullMode,
  saveCoverAspectOverrides,
  updateCoverAspectOverride,
  type CoverAspectMode,
} from '@/modules/playback/coverAspect'
import { extractTrackBvid } from '@/modules/playback/biliParts'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import { resolveTrackSource } from '@/utils/trackSource'
import {
  createContextMenuItem,
  type ContextMenuActionItem,
  type ContextMenuItem,
} from '@/utils/contextMenu'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import CoverBlurBackground from '@/components/CoverBlurBackground.vue'
import HyperBackground from '@/components/HyperBackground.vue'
import SourceInspector from '@/components/SourceInspector.vue'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import MovIcon from './MovIcon.vue'
import MovPlaybackModeButton from './MovPlaybackModeButton.vue'
import MovDownloadButton from './MovDownloadButton.vue'
import MovSourceMark from './MovSourceMark.vue'
import MovVolumePopover from './MovVolumePopover.vue'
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
const settings = useSettingsStore()

const appWindow = getCurrentWindow()

const draggingSeek = ref<number | null>(null)
const prevVolume = ref(0.68)
const sourceInspectorRef = ref<InstanceType<typeof SourceInspector> | null>(null)

const coverAspectOverrides = ref<Record<string, CoverAspectMode>>(loadCoverAspectOverrides())

const coverMenu = ref({ open: false, x: 0, y: 0 })
const showCoverPreview = ref(false)
const showCoverPreviewMenu = ref(false)

const { isDark } = useResolvedDarkTheme()
const track = computed(() => player.currentTrack)
const coverUrl = computed(() => getTrackCoverUrl(track.value))
const { paletteResult, shaderColors, solidAccentBg: coverSolidAccentBg } = useCoverPalette(coverUrl, isDark)
const solidAccentBg = computed(() =>
  settings.dynamicColor
    ? coverSolidAccentBg.value
    : (isDark.value ? 'var(--mov-base, rgb(22, 22, 22))' : 'var(--mov-base, rgb(247, 243, 237))'),
)
const bgMode = computed(() => settings.nowPlayingBackgroundMode)
const useHyperBg = computed(() => isHyperBackgroundMode(bgMode.value))
const useCoverBlurBg = computed(() => isCoverBlurBackgroundMode(bgMode.value) && Boolean(coverUrl.value))
const coverBlurRadiusPx = computed(() => resolveCoverBlurRadiusPx(settings.coverBlurAmount))
const coverBlurDarkenAlpha = computed(() => Math.min(Math.max(settings.coverBlurDarken, 0), 0.8))
const currentCoverModeKey = computed<string | null>(() => {
  const tItem = track.value
  if (!tItem) return null
  const bvid = extractTrackBvid(tItem)
  if (bvid) return `bilibili:${bvid}`
  const albumId = Number((tItem.syncPayload as Record<string, unknown> | undefined)?.albumId ?? 0)
  const src = (tItem.source || '').toLowerCase()
  if (albumId > 0 && (src === 'netease' || src === 'qq')) {
    return `${src}:album:${albumId}`
  }
  return tItem.id || null
})
const coverFullMode = computed(() =>
  resolveEffectiveCoverFullMode(settings.coverAspectMode, currentCoverModeKey.value, coverAspectOverrides.value),
)
const coverMenuItems = computed<ContextMenuItem[]>(() => [
  createContextMenuItem(
    coverFullMode.value ? t('player.cover_mode_to_square') : t('player.cover_mode_to_full'),
    { id: 'toggle-cover-mode', icon: coverFullMode.value ? 'box' : 'aspect_ratio' },
  ),
  createContextMenuItem(t('player.view_cover'), { id: 'view-cover', icon: 'image' }),
  createContextMenuItem(t('player.save_cover'), { id: 'save-cover', icon: 'save' }),
])

function setCurrentCoverFullMode(full: boolean) {
  const key = currentCoverModeKey.value
  if (!key) return
  const next = updateCoverAspectOverride(coverAspectOverrides.value, key, full, settings.coverAspectMode)
  coverAspectOverrides.value = next
  saveCoverAspectOverrides(next)
  showCoverPreviewMenu.value = false
  toast.show(full ? t('player.cover_full_set') : t('player.cover_square_set'), 'info')
}

function openCoverMenu(e: MouseEvent) {
  if (!coverUrl.value) return
  e.preventDefault()
  coverMenu.value = { open: true, x: e.clientX, y: e.clientY }
}

function openCoverPreview() {
  if (!coverUrl.value) {
    toast.show(t('player.cover_none'), 'info')
    return
  }
  showCoverPreviewMenu.value = false
  showCoverPreview.value = true
}

function closeCoverPreview() {
  showCoverPreviewMenu.value = false
  showCoverPreview.value = false
}

async function saveCoverArt() {
  const url = coverUrl.value
  if (!url) {
    toast.show(t('player.cover_none'), 'info')
    return
  }
  try {
    const { save } = await import('@tauri-apps/plugin-dialog')
    const baseName = (playerTitle.value?.headline || track.value?.title || 'cover')
      .replace(/[\\/:*?"<>|]/g, '_')
      .slice(0, 80)
    const filePath = await save({
      defaultPath: `${baseName || 'cover'}.jpg`,
      filters: [{ name: 'Image', extensions: ['jpg', 'png', 'webp'] }],
    })
    if (!filePath) return

    const response = await fetch(url, { referrerPolicy: 'no-referrer' })
    const blob = await response.blob()
    const arrayBuffer = await blob.arrayBuffer()
    await invoke('save_file_bytes', {
      path: filePath,
      data: Array.from(new Uint8Array(arrayBuffer)),
    })
    toast.success(t('player.cover_saved'))
  } catch {
    toast.error(t('player.cover_save_failed'))
  }
}

function handleCoverMenuClick(item: ContextMenuActionItem) {
  coverMenu.value.open = false
  if (item.id === 'toggle-cover-mode') {
    setCurrentCoverFullMode(!coverFullMode.value)
  } else if (item.id === 'view-cover') {
    openCoverPreview()
  } else if (item.id === 'save-cover') {
    void saveCoverArt()
  }
}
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
const volumePct = computed(() => gainToSliderPct(player.volume || 0))
const trackGain = useTrackGainStore()
const boostPct = computed(() => trackGain.currentTrackBoostPct)
const showVolumePopover = ref(false)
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
  const pct = Number((e.target as HTMLInputElement).value)
  const v = sliderPctToGain(pct)
  if (v > 0) prevVolume.value = v
  if (pct < 100) {
    if (trackGain.currentTrackBoostPct > 100) trackGain.resetTrackBoost()
    showVolumePopover.value = false
  }
  void player.setVolume(v)
}

function toggleMute() {
  if (player.volume > 0) {
    prevVolume.value = player.volume
    if (trackGain.currentTrackBoostPct > 100) trackGain.resetTrackBoost()
    showVolumePopover.value = false
    void player.setVolume(0)
  } else {
    void player.setVolume(prevVolume.value || 0.46)
  }
}

watch(() => trackGain.activeKey, () => {
  showVolumePopover.value = false
})

function minimize() { appWindow.minimize().catch(() => {}) }
function toggleMaximize() { appWindow.toggleMaximize().catch(() => {}) }
function closeWin() { appWindow.close().catch(() => {}) }
</script>

<template>
  <section id="mov-listen" :class="{ 'is-light': !isDark }" :aria-label="t('listen.page_label')">
    <!-- 播放页背景层（纯色强调 / 封面模糊 / 柔和流光 / 全效流光，对齐手机端） -->
    <div class="listen-bg-layer" :style="{ background: solidAccentBg }">
      <HyperBackground
        v-if="useHyperBg"
        :mode="bgMode"
        :is-playing="player.isPlaying"
        :active="ws.listenOpen"
        :colors="shaderColors"
        :light-offset="paletteResult?.lightOffset ?? 0"
        :saturate-offset="paletteResult?.saturateOffset ?? 0"
        :light-mode="!isDark"
      />
      <CoverBlurBackground
        v-else-if="useCoverBlurBg"
        :cover-url="coverUrl"
        :blur-amount="coverBlurRadiusPx"
        :darken-alpha="coverBlurDarkenAlpha"
        :light-mode="!isDark"
      />
    </div>
    <div class="listen-scrim" :class="{ 'listen-scrim--hyper': useHyperBg, 'listen-scrim--solid': !useHyperBg && !useCoverBlurBg }" />

    <!-- 顶栏 -->
    <header class="listen-top" data-tauri-drag-region>
      <button class="back-btn" :title="t('listen.back_title')" data-tauri-drag-region="false" @click="emit('close')">
        <MovIcon name="down" :size="20" />
        <span>{{ t('listen.collapse') }}</span>
      </button>

      <div class="origin mov-trunc" data-tauri-drag-region>
        <span data-tauri-drag-region>{{ t('mov.now_playing') }}</span>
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

      <div class="top-right" data-tauri-drag-region>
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
        <div
          class="sleeve"
          :class="{ 'sleeve--full': coverFullMode && Boolean(coverUrl) }"
          :title="coverUrl ? t('player.view_cover_desc') : undefined"
          @contextmenu="openCoverMenu"
        >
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
              :title="playerTitle?.headline || track?.title"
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
            <button
              v-if="volumePct >= 100 || boostPct > 100 || showVolumePopover"
              type="button"
              class="boost-pill"
              data-vol-popover-trigger
              :class="{ active: boostPct > 100 || showVolumePopover }"
              :title="t('mov.volume_boost_title')"
              @click.stop="showVolumePopover = !showVolumePopover"
            >
              {{ boostPct > 100 ? `${boostPct}%` : '+' }}
            </button>
            <MovVolumePopover
              v-if="showVolumePopover"
              placement="above"
              :theme="isDark ? 'dark' : 'surface'"
              @close="showVolumePopover = false"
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

    <ContextMenu
      v-model:open="coverMenu.open"
      :x="coverMenu.x"
      :y="coverMenu.y"
      :items="coverMenuItems"
      :dark-surface="isDark"
      @click="handleCoverMenuClick"
    />

    <Teleport to="body">
      <div
        v-if="showCoverPreview && coverUrl"
        class="mov-cover-preview-overlay"
        @click="closeCoverPreview"
      >
        <div class="mov-cover-preview-bar" @click.stop>
          <div class="mov-cover-preview-title">{{ playerTitle?.headline || track?.title || t('player.view_cover') }}</div>
          <div class="mov-cover-preview-actions">
            <div class="mov-cover-preview-menu-wrap">
              <button
                type="button"
                class="mov-cover-preview-btn"
                :title="t('player.cover_settings')"
                @click.stop="showCoverPreviewMenu = !showCoverPreviewMenu"
              >
                <span class="material-symbols-rounded">more_vert</span>
              </button>
              <div v-if="showCoverPreviewMenu" class="mov-cover-preview-menu" @click.stop>
                <div class="mov-cover-preview-menu-label">{{ t('player.cover_style_label') }}</div>
                <button type="button" class="mov-cover-preview-menu-item" @click="setCurrentCoverFullMode(false)">
                  <span class="material-symbols-rounded">{{ !coverFullMode ? 'check' : '' }}</span>
                  <span>{{ t('player.cover_square') }}</span>
                </button>
                <button type="button" class="mov-cover-preview-menu-item" @click="setCurrentCoverFullMode(true)">
                  <span class="material-symbols-rounded">{{ coverFullMode ? 'check' : '' }}</span>
                  <span>{{ t('player.cover_full') }}</span>
                </button>
                <div class="mov-cover-preview-menu-sep" />
                <button type="button" class="mov-cover-preview-menu-item" @click="showCoverPreviewMenu = false; saveCoverArt()">
                  <span class="material-symbols-rounded">download</span>
                  <span>{{ t('player.save_cover') }}</span>
                </button>
              </div>
            </div>
            <button
              type="button"
              class="mov-cover-preview-btn"
              data-cover-preview-close
              :title="t('common.close')"
              @click="closeCoverPreview"
            >
              <span class="material-symbols-rounded">close</span>
            </button>
          </div>
        </div>
        <BilibiliCoverImage
          :src="coverUrl"
          class="mov-cover-preview-img"
          @click.stop
        />
      </div>
    </Teleport>
  </section>
</template>

<style scoped lang="scss">
#mov-listen {
  position: fixed;
  inset: 0;
  z-index: 40;
  background: var(--mov-base, #161616);
  color: var(--mov-text);
  display: grid;
  grid-template-rows: 48px minmax(0, 1fr);
  overflow: hidden;
  isolation: isolate;
  will-change: transform;
  backface-visibility: hidden;
  contain: layout paint style;
  --mov-text: #f4f2ee;
  --mov-low: rgba(244, 242, 238, 0.88);
  --mov-sub: rgba(244, 242, 238, 0.68);
  --mov-base: #161616;
  --mov-surface: #222222;
  --mov-hover: rgba(255, 255, 255, 0.068);
  --mov-tint: color-mix(in srgb, var(--mov-cover-primary, var(--mov-accent, #ffbc83)) 14%, transparent);
  --mov-listen-group-bg: color-mix(in srgb, var(--mov-cover-primary, var(--mov-accent, #ffbc83)) 8%, rgba(28, 28, 28, 0.92));
  --mov-line: rgba(255, 255, 255, 0.13);
  --mov-gold: var(--mov-cover-primary, var(--mov-accent, #ffbc83));
  --mov-gold-ink: var(--mov-cover-on-primary, var(--mov-accent-ink, #351f0c));
  --md-primary: var(--mov-cover-primary, var(--mov-accent, #ffbc83));
  --md-on-surface: #f4f2ee;
  --md-on-surface-variant: rgba(244, 242, 238, 0.68);
  --md-outline-variant: rgba(255, 255, 255, 0.15);
  --md-surface-container: rgba(24, 24, 24, 0.92);
  --md-surface-container-high: #282828;
  --md-surface-container-highest: #343434;
  --mov-panel-bg: rgba(20, 20, 20, 0.94);
  --listen-btn-bg: rgba(22, 22, 24, 0.62);
  --listen-btn-bg-hover: rgba(34, 34, 38, 0.82);
  --listen-btn-border: rgba(255, 255, 255, 0.14);
  --listen-pill-border: rgba(255, 255, 255, 0.22);
  --listen-pill-bg: rgba(255, 255, 255, 0.05);
  --listen-pill-hover: rgba(255, 255, 255, 0.12);
  --listen-icon-hover: rgba(255, 255, 255, 0.08);
  --listen-sleeve-bg: rgba(255, 255, 255, 0.06);
  --listen-sleeve-icon: rgba(255, 255, 255, 0.35);
  --listen-sleeve-shadow: 0 25px 58px rgba(0, 0, 0, 0.44), 0 3px 12px rgba(0, 0, 0, 0.2);
  --listen-headline: #f6f4f0;
  --listen-time: rgba(244, 242, 238, 0.78);
  --listen-warn: #e8a346;
  --listen-warn-border: rgba(232, 163, 70, 0.65);

  &.is-light {
    --mov-text: #221c17;
    --mov-low: rgba(34, 28, 23, 0.84);
    --mov-sub: rgba(34, 28, 23, 0.60);
    --mov-base: #f7f3ed;
    --mov-surface: rgba(255, 252, 248, 0.78);
    --mov-hover: rgba(34, 28, 23, 0.06);
    --mov-gold: var(--mov-dynamic-gold, var(--mov-accent, #9a5b22));
    --mov-gold-ink: var(--mov-dynamic-gold-ink, var(--mov-accent-ink, #fffaf5));
    --mov-tint: color-mix(in srgb, var(--mov-gold) 13%, transparent);
    --mov-listen-group-bg: color-mix(in srgb, var(--mov-gold) 7%, rgba(255, 252, 248, 0.84));
    --mov-line: rgba(34, 28, 23, 0.12);
    --md-primary: var(--mov-gold);
    --md-on-primary: var(--mov-gold-ink);
    --md-on-surface: #221c17;
    --md-on-surface-variant: rgba(34, 28, 23, 0.62);
    --md-outline-variant: rgba(34, 28, 23, 0.14);
    --md-surface-container: rgba(255, 252, 248, 0.92);
    --md-surface-container-high: #efe9e0;
    --md-surface-container-highest: #e4ddd3;
    --mov-panel-bg: rgba(248, 244, 238, 0.95);
    --listen-btn-bg: rgba(255, 252, 248, 0.76);
    --listen-btn-bg-hover: rgba(255, 252, 248, 0.96);
    --listen-btn-border: rgba(34, 28, 23, 0.14);
    --listen-pill-border: rgba(34, 28, 23, 0.20);
    --listen-pill-bg: rgba(34, 28, 23, 0.05);
    --listen-pill-hover: rgba(34, 28, 23, 0.10);
    --listen-icon-hover: rgba(34, 28, 23, 0.07);
    --listen-sleeve-bg: rgba(34, 28, 23, 0.06);
    --listen-sleeve-icon: rgba(34, 28, 23, 0.36);
    --listen-sleeve-shadow: 0 20px 44px rgba(34, 24, 14, 0.18), 0 3px 10px rgba(34, 24, 14, 0.09);
    --listen-headline: #1c1612;
    --listen-time: rgba(34, 28, 23, 0.66);
    --listen-warn: #b26a00;
    --listen-warn-border: rgba(178, 106, 0, 0.55);
  }
}

.listen-bg-layer {
  position: absolute;
  inset: 0;
  z-index: 0;
  overflow: hidden;
  pointer-events: none;
  transition: background 0.52s ease;
}

.listen-scrim {
  position: absolute;
  inset: 0;
  z-index: 1;
  background:
    linear-gradient(105deg, rgba(0, 0, 0, 0.14) 0%, rgba(0, 0, 0, 0.28) 38%, rgba(0, 0, 0, 0.68) 72%, rgba(0, 0, 0, 0.82)),
    linear-gradient(transparent 18%, rgba(0, 0, 0, 0.50));
  pointer-events: none;
}

.listen-scrim--hyper {
  background:
    linear-gradient(105deg, rgba(0, 0, 0, 0.08) 0%, rgba(0, 0, 0, 0.18) 38%, rgba(0, 0, 0, 0.58) 72%, rgba(0, 0, 0, 0.74)),
    linear-gradient(transparent 22%, rgba(0, 0, 0, 0.40));
}

.listen-scrim--solid {
  background:
    linear-gradient(105deg, rgba(0, 0, 0, 0.04) 0%, rgba(0, 0, 0, 0.16) 40%, rgba(0, 0, 0, 0.44) 100%),
    linear-gradient(transparent 20%, rgba(0, 0, 0, 0.42));
}

#mov-listen.is-light {
  .listen-scrim {
    background:
      linear-gradient(105deg, rgba(247, 243, 237, 0.10) 0%, rgba(247, 243, 237, 0.26) 40%, rgba(247, 243, 237, 0.66) 76%, rgba(247, 243, 237, 0.82)),
      linear-gradient(transparent 24%, rgba(247, 243, 237, 0.34));
  }

  .listen-scrim--hyper {
    background:
      linear-gradient(105deg, rgba(247, 243, 237, 0.06) 0%, rgba(247, 243, 237, 0.18) 42%, rgba(247, 243, 237, 0.56) 78%, rgba(247, 243, 237, 0.74)),
      linear-gradient(transparent 26%, rgba(247, 243, 237, 0.28));
  }

  .listen-scrim--solid {
    background:
      linear-gradient(105deg, rgba(255, 252, 248, 0.04) 0%, rgba(247, 243, 237, 0.16) 44%, rgba(247, 243, 237, 0.42) 100%),
      linear-gradient(transparent 24%, rgba(247, 243, 237, 0.26));
  }
}

.listen-top {
  position: relative;
  z-index: 2;
  display: grid;
  grid-template-columns: 1fr minmax(0, 2fr) 1fr;
  align-items: center;
  padding: 0 0 0 12px;
  color: var(--mov-low);
  user-select: none;
}

html.platform-mac .listen-top {
  padding-inline: max(24px, var(--mov-traffic-inset));
}

/* 宽屏固定在左下角，对齐底栏封面展开热区；无 backdrop-filter 防 WebGL 收起过渡闪跳 */
.back-btn {
  position: fixed;
  left: clamp(16px, 1.8vw, 32px);
  bottom: clamp(18px, 2.4vh, 28px);
  z-index: 12;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  color: var(--mov-low);
  padding: 8px 14px;
  border-radius: 10px;
  background: var(--listen-btn-bg);
  border: 1px solid var(--listen-btn-border);
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.15s, border-color 0.15s, color 0.15s;

  &:hover {
    background: var(--listen-btn-bg-hover);
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    color: var(--mov-gold);
  }
}

.origin {
  grid-column: 2;
  text-align: center;
  font-size: 13.5px;
  color: var(--mov-low);

  > span:first-child {
    font-size: 12px;
    color: var(--mov-sub);
    letter-spacing: 0.8px;
  }

  .origin-text {
    margin-left: 10px;
    font-size: 13.5px;
    color: var(--mov-low);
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
      background: var(--listen-icon-hover);
      color: var(--mov-gold);
    }
  }
}

.top-right {
  grid-column: 3;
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
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;

  &:hover { background: var(--listen-icon-hover); color: var(--mov-text); }
  &.win-close:hover { background: #c42b1c; color: #fff; }
}

/* 精炼两栏：永远保持两栏避免布局跳动，吃满宽屏与纵向空间 */
.listen-body {
  position: relative;
  z-index: 2;
  width: min(94vw, 1720px);
  margin: 0 auto;
  display: grid;
  grid-template-columns: clamp(340px, 33vw, 450px) minmax(0, 1fr);
  gap: clamp(24px, 3.6vw, 56px);
  align-items: center;
  height: 100%;
  min-height: 0;
  padding: 6px 16px 16px;
}

.spin {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-width: 0;
  min-height: 0;
  width: 100%;
  justify-self: center;
}

@media (min-width: 821px) and (max-height: 760px) {
  .spin {
    padding-bottom: 48px;
  }
}

.sleeve {
  width: min(88%, 400px, 42vh);
  aspect-ratio: 1;
  border-radius: clamp(12px, 2vh, 22px);
  overflow: hidden;
  background: var(--listen-sleeve-bg);
  box-shadow: var(--listen-sleeve-shadow);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--listen-sleeve-icon);
  flex: none;

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }

  &.sleeve--full {
    width: auto;
    height: auto;
    max-width: min(100%, 440px);
    max-height: min(400px, 42vh);
    aspect-ratio: auto;
    background: transparent;

    :deep(img) {
      width: auto;
      height: auto;
      max-width: min(100%, 440px);
      max-height: min(400px, 42vh);
      object-fit: contain;
    }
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
    color: var(--listen-headline);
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
    color: var(--mov-low);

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
    background: color-mix(in srgb, var(--mov-gold) 72%, transparent);
    transform: translateX(-50%);
  }

  .time {
    font-size: 12px;
    color: var(--listen-time);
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
    color: var(--mov-gold);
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
  color: var(--mov-low);

  .vol-group,
  .tool-group {
    position: relative;
    display: flex;
    align-items: center;
    gap: 6px;
  }

  .vol-range {
    width: clamp(80px, 8.5vw, 140px);
  }

  .boost-pill {
    min-width: 24px;
    height: 22px;
    padding: 0 6px;
    border-radius: 999px;
    border: 1px solid var(--listen-pill-border);
    background: transparent;
    color: var(--listen-time);
    font-size: 11px;
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    line-height: 1;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;
    flex: none;

    &:hover {
      border-color: var(--mov-gold);
      color: var(--mov-gold);
    }

    &.active {
      border-color: color-mix(in srgb, var(--mov-gold) 55%, transparent);
      background: color-mix(in srgb, var(--mov-gold) 14%, transparent);
      color: var(--mov-gold);
    }

    &.warn {
      border-color: var(--listen-warn-border);
      color: var(--listen-warn);
    }
  }
}

.icon-btn {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;

  &:hover:not(:disabled) {
    background: var(--listen-icon-hover);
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
  border: 1px solid var(--listen-pill-border);
  background: var(--listen-pill-bg);
  color: var(--mov-low);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  white-space: nowrap;

  &:hover:not(:disabled) {
    background: var(--listen-pill-hover);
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
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;

  &:hover {
    background: var(--listen-icon-hover);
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
  height: 100%;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-self: stretch;
  padding-top: 6px;

  :deep(.si) {
    padding-left: 0;
    border-left: 0;
  }
}

@media (min-width: 821px) and (max-width: 1040px) {
  .np-tools .vol-range { display: none; }
}

@media (max-width: 820px) {
  .back-btn {
    position: static;
    grid-column: 1;
    justify-self: start;
    padding: 6px 10px;
    border-radius: 8px;
    background: none;
    border: 0;
    backdrop-filter: none;
  }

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

    &.sleeve--full {
      width: 76px;
      height: 76px;
      max-width: 76px;
      max-height: 76px;
      background: var(--listen-sleeve-bg);

      :deep(img) {
        width: 100%;
        height: 100%;
        max-width: 100%;
        max-height: 100%;
        object-fit: contain;
      }
    }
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

<style lang="scss">
.mov-cover-preview-overlay {
  position: fixed;
  inset: 0;
  z-index: 2600;
  background: rgba(0, 0, 0, 0.88);
  backdrop-filter: blur(18px);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.mov-cover-preview-bar {
  position: fixed;
  top: 18px;
  left: 50%;
  transform: translateX(-50%);
  width: min(760px, calc(100vw - 40px));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 10px 8px 18px;
  border-radius: 22px;
  background: rgba(22, 22, 22, 0.84);
  border: 1px solid rgba(255, 255, 255, 0.14);
  color: #f4f2ee;
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.4);
}

.mov-cover-preview-title {
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.mov-cover-preview-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.mov-cover-preview-btn {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: none;
  background: rgba(255, 255, 255, 0.12);
  color: #f4f2ee;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;

  &:hover {
    background: rgba(255, 255, 255, 0.22);
  }
}

.mov-cover-preview-menu-wrap {
  position: relative;
}

.mov-cover-preview-menu {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  min-width: 170px;
  padding: 6px;
  border-radius: 14px;
  background: rgba(26, 26, 26, 0.96);
  border: 1px solid rgba(255, 255, 255, 0.14);
  box-shadow: 0 14px 36px rgba(0, 0, 0, 0.5);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.mov-cover-preview-menu-label {
  padding: 6px 10px 4px;
  font-size: 11px;
  color: rgba(244, 242, 238, 0.58);
}

.mov-cover-preview-menu-item {
  width: 100%;
  padding: 8px 10px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #f4f2ee;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  text-align: left;

  .material-symbols-rounded {
    width: 18px;
    font-size: 17px;
  }

  &:hover {
    background: rgba(255, 255, 255, 0.12);
  }
}

.mov-cover-preview-menu-sep {
  height: 1px;
  background: rgba(255, 255, 255, 0.12);
  margin: 4px 6px;
}

.mov-cover-preview-img {
  max-width: min(88vw, 1080px);
  max-height: calc(100vh - 120px);
  border-radius: 18px;
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.6);
  object-fit: contain;
}
</style>
