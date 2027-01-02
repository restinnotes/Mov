<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { usePlayerStore } from '@/stores/player'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { useTrackGainStore } from '@/stores/trackGain'
import { gainToSliderPct, sliderPctToGain } from '@/utils/volumeCurve'
import { classicalRecordingCredit } from '@/modules/classical/presentation'
import { hasOriginal, openOriginal } from '@/modules/sourceInspector/openOriginal'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { resolveTrackSource, resolveYouTubeWatchUrl } from '@/utils/trackSource'
import { openUrl } from '@tauri-apps/plugin-opener'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from './MovIcon.vue'
import MovPlaybackModeButton from './MovPlaybackModeButton.vue'
import MovDownloadButton from './MovDownloadButton.vue'
import MovSourceMark from './MovSourceMark.vue'
import MovVolumePopover from './MovVolumePopover.vue'

const emit = defineEmits<{ expand: [] }>()

const { t } = useI18n()
const player = usePlayerStore()
const liked = useLikedSongsStore()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()
const trackGain = useTrackGainStore()

const draggingSeek = ref<number | null>(null)
const prevVolume = ref(0.46)
const showVolumePopover = ref(false)

const currentTrack = computed(() => player.hasPlaybackSession ? player.currentTrack : null)
const coverUrl = computed(() => getTrackCoverUrl(currentTrack.value))
const isLiked = computed(() => liked.isTrackLiked(currentTrack.value))
const currentSource = computed(() => resolveTrackSource(currentTrack.value))
const canOpenBili = computed(() => hasOriginal(currentTrack.value))
const youtubeUrl = computed(() => resolveYouTubeWatchUrl(currentTrack.value))

const footerDisplay = computed(() => {
  const track = currentTrack.value
  if (!track) return null
  const credit = classicalRecordingCredit(track)
  return {
    title: classical.displayTitleForTrack(track),
    subtitle: credit.uploader || track.artist || 'Mov.',
  }
})

function openYouTubeOriginal() {
  if (youtubeUrl.value) void openUrl(youtubeUrl.value).catch(() => {})
}

const durationMs = computed(() => Math.max(0, player.durationMs || currentTrack.value?.durationMs || 0))
const displayPosMs = computed(() => draggingSeek.value ?? player.interpolatedPositionMs)
const progressPct = computed(() => durationMs.value > 0 ? Math.min(100, (displayPosMs.value / durationMs.value) * 100) : 0)
const volumePct = computed(() => gainToSliderPct(player.volume || 0))
const boostPct = computed(() => trackGain.currentTrackBoostPct)
const footerSleepBadge = computed(() => {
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
</script>

<template>
  <footer id="mov-footer">
    <!-- 左：当前曲目（点击展开独立播放页） -->
    <button
      class="now-btn"
      :disabled="!currentTrack"
      :title="currentTrack ? t('mov.expand_player_hint', { title: footerDisplay?.title || currentTrack.title }) : t('mov.nothing_playing_title')"
      @click="currentTrack && emit('expand')"
    >
      <span class="now-pic">
        <BilibiliCoverImage v-if="coverUrl" :src="coverUrl">
          <MovIcon name="equal" :size="20" />
        </BilibiliCoverImage>
        <MovIcon v-else name="equal" :size="20" />
        <MovSourceMark v-if="currentTrack" :source="currentSource" badge />
      </span>
      <span class="now-text">
        <span class="now-title mov-trunc">{{ footerDisplay ? footerDisplay.title : t('mov.not_playing') }}</span>
        <span class="now-meta mov-trunc">{{ footerDisplay ? footerDisplay.subtitle : t('mov.pick_recording_hint') }}</span>
      </span>
    </button>

    <!-- 中：播放控制 + 进度条 -->
    <div class="bar-center">
      <div class="controls">
        <MovPlaybackModeButton mode="shuffle" :size="18" />
        <button class="icon-btn" :title="t('mov.prev_track')" :disabled="!currentTrack" @click="player.previous()">
          <MovIcon name="prev" :size="19" />
        </button>
        <button
          class="major-btn"
          :class="{ loading: player.isLoadingAudioSlow }"
          :title="player.isLoadingAudio ? t('mov.loading_audio') : (player.isPlaying ? t('mov.pause') : t('mov.play'))"
          :aria-busy="player.isLoadingAudio || undefined"
          :disabled="!currentTrack"
          @click="player.togglePlayPause()"
        >
          <span v-if="player.isLoadingAudioSlow" class="btn-spinner" aria-hidden="true" />
          <MovIcon v-else :name="player.isPlaying ? 'pause' : 'play'" :size="20" />
        </button>
        <button class="icon-btn" :title="t('mov.next_track')" :disabled="!currentTrack" @click="player.next()">
          <MovIcon name="next" :size="19" />
        </button>
        <MovPlaybackModeButton mode="repeat" :size="18" />
      </div>
      <div class="scrub">
        <span class="time">{{ fmtMs(displayPosMs) }}</span>
        <input
          type="range"
          class="mov-range scrub-range"
          :aria-label="t('mov.seek_bar')"
          :min="0"
          :max="Math.max(1, durationMs)"
          :value="displayPosMs"
          :disabled="!currentTrack || durationMs <= 0"
          :style="{ '--p': `${progressPct}%` }"
          @input="onSeekInput"
          @change="onSeekCommit"
        />
        <span class="time">{{ fmtMs(durationMs) }}</span>
      </div>
    </div>

    <!-- 右：下载 / 喜欢 / 音量 / B站外跳 / 定位 / 展开播放页 -->
    <div class="util">
      <MovDownloadButton :track="currentTrack" />
      <button
        class="icon-btn"
        :class="{ on: isLiked }"
        :title="t('mov.like')"
        :disabled="!currentTrack"
        @click="currentTrack && liked.toggleTrack(currentTrack)"
      >
        <MovIcon name="heart" :filled="isLiked" :size="18" />
      </button>
      <div class="vol-wrap">
        <button class="icon-btn" :title="t('mov.mute')" @click="toggleMute">
          <MovIcon :name="volumePct > 0 ? 'volume' : 'mute'" :size="18" />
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
          theme="surface"
          @close="showVolumePopover = false"
        />
      </div>
      <span class="util-divider" />
      <button
        v-if="canOpenBili"
        class="icon-btn"
        :title="t('mov.open_bili_video')"
        @click="openOriginal(currentTrack)"
      >
        <MovIcon name="out" :size="17" />
      </button>
      <button
        v-else-if="youtubeUrl"
        class="icon-btn"
        :title="t('mov.open_youtube_video')"
        @click="openYouTubeOriginal"
      >
        <MovIcon name="out" :size="17" />
      </button>
      <button
        v-if="player.isSleepTimerActive"
        class="sleep-pill"
        :title="t('mov.sleep_timer')"
        @click="ws.showSleepModal = true"
      >
        <MovIcon name="clock" :size="15" />
        <span>{{ footerSleepBadge }}</span>
      </button>
      <button
        class="icon-btn"
        :class="{ on: ws.sidePanelOpen }"
        :title="t('mov.info_and_queue')"
        :disabled="!currentTrack"
        @click="ws.toggleSidePanel()"
      >
        <MovIcon name="queue" :size="18" />
      </button>
      <button
        class="icon-btn"
        :title="t('mov.open_player_shortcut')"
        :disabled="!currentTrack"
        @click="currentTrack && emit('expand')"
      >
        <MovIcon name="up" :size="18" />
      </button>
    </div>
  </footer>
</template>

<style scoped lang="scss">
#mov-footer {
  grid-column: 1 / -1;
  grid-row: 3;
  height: 100%;
  padding: 0 clamp(16px, 1.8vw, 36px);
  display: grid;
  grid-template-columns: 30% 40% 30%;
  align-items: center;
  background: var(--mov-footer-bg);
  border-top: 1px solid var(--mov-line);
  z-index: 6;
  user-select: none;
}

.now-btn {
  display: flex;
  align-items: center;
  gap: 13px;
  min-width: 0;
  justify-content: flex-start;
  padding: 4px 12px 4px 0;
  text-align: left;
  background: none;
  border: 0;
  cursor: pointer;

  &:disabled {
    cursor: default;
    opacity: 0.65;
  }

  &:not(:disabled):hover .now-title {
    color: var(--mov-gold);
  }
}

.now-pic {
  position: relative;
  width: clamp(46px, 6vh, 62px);
  height: clamp(46px, 6vh, 62px);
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

.now-text {
  position: relative;
  min-width: 0;
  flex: 1;
}



.now-title {
  font-size: 14px;
  font-weight: 500;
  color: var(--mov-text);
  transition: color 0.15s;
}

.now-meta {
  font-size: 12.5px;
  color: var(--mov-sub);
  margin-top: 3px;
}

.bar-center {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-width: 0;
}

.controls {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 16px;
}

.icon-btn {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;
  transition: background 0.15s, color 0.15s;

  &:hover:not(:disabled) {
    background: var(--mov-hover);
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

.major-btn {
  width: 39px;
  height: 39px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  border: 0;
  cursor: pointer;
  flex: none;
  transition: filter 0.15s, transform 0.12s;

  &:hover:not(:disabled) {
    filter: brightness(1.08);
  }

  &:active:not(:disabled) {
    transform: scale(0.96);
  }

  &:disabled {
    opacity: 0.4;
    cursor: default;
  }

  &.loading {
    cursor: progress;
  }
}

.btn-spinner {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  border: 2px solid color-mix(in srgb, var(--mov-gold-ink) 28%, transparent);
  border-top-color: var(--mov-gold-ink);
  animation: mov-btn-spin 0.75s linear infinite;
}

@keyframes mov-btn-spin {
  to { transform: rotate(360deg); }
}

.scrub {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 4px;
}

.scrub-range {
  flex: 1;
}

.time {
  font-size: 12px;
  min-width: 36px;
  text-align: center;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.util {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 5px;
  min-width: 0;
}

.vol-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.vol-range {
  width: clamp(64px, 6.2vw, 108px);
}

.boost-pill {
  min-width: 24px;
  height: 22px;
  padding: 0 6px;
  border-radius: 999px;
  border: 1px solid var(--mov-line);
  background: transparent;
  color: var(--mov-sub);
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  line-height: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex: none;
  transition: border-color 0.15s, color 0.15s, background 0.15s;

  &:hover {
    border-color: var(--mov-gold);
    color: var(--mov-gold);
  }

  &.active {
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    background: var(--mov-tint);
    color: var(--mov-gold);
  }

  &.warn {
    border-color: rgba(232, 163, 70, 0.55);
    color: #e8a346;

    :global(html.light-theme) & {
      border-color: rgba(178, 106, 0, 0.5);
      color: #9a5b00;
    }
  }
}

.util-divider {
  width: 1px;
  height: 18px;
  background: var(--mov-line);
  margin: 0 5px;
  flex: none;
}

.sleep-pill {
  height: 28px;
  padding: 0 9px;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, var(--mov-gold) 35%, transparent);
  background: var(--mov-tint);
  color: var(--mov-gold);
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
  flex: none;

  &:hover {
    filter: brightness(1.08);
  }
}

@media (max-width: 1120px) {
  .vol-range,
  .util-divider {
    display: none;
  }
}

@media (max-width: 920px) {
  .util { gap: 1px; }
  .util .icon-btn { width: 29px; }
  .util .sleep-pill span { display: none; }
  .util .sleep-pill { padding: 0 5px; }
  .controls { gap: 6px; }
}
</style>
