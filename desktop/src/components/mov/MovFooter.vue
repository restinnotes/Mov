<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch, nextTick } from 'vue'
import { usePlayerStore } from '@/stores/player'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { classicalRecordingCredit } from '@/modules/classical/presentation'
import { hasOriginal, openOriginal } from '@/modules/sourceInspector/openOriginal'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { resolveTrackSource, resolveYouTubeWatchUrl } from '@/utils/trackSource'
import { openUrl } from '@tauri-apps/plugin-opener'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'
import MovIcon from './MovIcon.vue'
import MovSourceMark from './MovSourceMark.vue'

const emit = defineEmits<{ expand: [] }>()

const player = usePlayerStore()
const liked = useLikedSongsStore()
const ws = useMovWorkspaceStore()
const classical = useClassicalCatalogStore()

const draggingSeek = ref<number | null>(null)
const prevVolume = ref(0.68)

const currentTrack = computed(() => player.hasPlaybackSession ? player.currentTrack : null)
const coverUrl = computed(() => getTrackCoverUrl(currentTrack.value))
const isLiked = computed(() => liked.isTrackLiked(currentTrack.value))
const currentSource = computed(() => resolveTrackSource(currentTrack.value))
const canOpenBili = computed(() => hasOriginal(currentTrack.value))
const youtubeUrl = computed(() => resolveYouTubeWatchUrl(currentTrack.value))

const nowTextRef = ref<HTMLElement | null>(null)
const titleMeasureRef = ref<HTMLElement | null>(null)
const isTitleOverflowing = ref(false)
let titleResizeObserver: ResizeObserver | null = null

const rawFooterDisplay = computed(() => {
  const track = currentTrack.value
  if (!track) return null
  const credit = classicalRecordingCredit(track)
  return {
    title: track.title || '',
    subtitle: credit.uploader || track.artist || 'Mov.',
  }
})

// 03 折叠迷你栏：仅在实测原题溢出、非用户自定义标题且能从原题中提取可信连续曲目片段时，
// 才单独显示该片段并隐藏第二行；宽够或不可靠时保持原题自然展示。
const overflowWorkExcerpt = computed<string | null>(() => {
  const track = currentTrack.value
  if (!track) return null
  const rawTitle = (track.title || '').trim()
  if (!rawTitle) return null
  const fields = classical.displayForTrack(track)
  if (fields.level === 'ORIGINAL') return null
  if (fields.rawTitle && fields.rawTitle.trim() !== rawTitle) return null
  const candidate = fields.headline?.trim()
  if (!candidate || candidate.length < 2 || candidate.length >= rawTitle.length) return null
  const idx = rawTitle.indexOf(candidate)
  if (idx >= 0) {
    return rawTitle.slice(idx, idx + candidate.length)
  }
  return null
})

function measureTitleOverflow() {
  const container = nowTextRef.value
  const measurer = titleMeasureRef.value
  if (!container || !measurer || !currentTrack.value) {
    isTitleOverflowing.value = false
    return
  }
  const available = container.clientWidth
  const needed = measurer.scrollWidth
  isTitleOverflowing.value = available > 0 && needed > available + 1
}

const useCompactWorkExcerpt = computed(() =>
  isTitleOverflowing.value && Boolean(overflowWorkExcerpt.value),
)

const footerDisplay = computed(() => {
  const raw = rawFooterDisplay.value
  if (!raw) return null
  if (useCompactWorkExcerpt.value && overflowWorkExcerpt.value) {
    return {
      title: overflowWorkExcerpt.value,
      subtitle: '',
    }
  }
  return raw
})

watch(() => currentTrack.value?.title, () => {
  void nextTick(measureTitleOverflow)
})

onMounted(() => {
  if (typeof ResizeObserver !== 'undefined') {
    titleResizeObserver = new ResizeObserver(() => measureTitleOverflow())
    if (nowTextRef.value) titleResizeObserver.observe(nowTextRef.value)
  }
  void nextTick(measureTitleOverflow)
})

onBeforeUnmount(() => {
  titleResizeObserver?.disconnect()
  titleResizeObserver = null
})

function openYouTubeOriginal() {
  if (youtubeUrl.value) void openUrl(youtubeUrl.value).catch(() => {})
}

const durationMs = computed(() => Math.max(0, player.durationMs || currentTrack.value?.durationMs || 0))
const displayPosMs = computed(() => draggingSeek.value ?? player.interpolatedPositionMs)
const progressPct = computed(() => durationMs.value > 0 ? Math.min(100, (displayPosMs.value / durationMs.value) * 100) : 0)
const volumePct = computed(() => Math.round((player.volume || 0) * 100))
const footerSleepBadge = computed(() => {
  if (!player.isSleepTimerActive) return ''
  if (player.sleepTimerMode === 'end_of_track') return '曲末'
  if (player.sleepTimerMode === 'end_of_queue') return '列末'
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
</script>

<template>
  <footer id="mov-footer">
    <!-- 左：当前曲目（点击展开独立播放页） -->
    <button
      class="now-btn"
      :disabled="!currentTrack"
      :title="currentTrack ? `${currentTrack.title} · 展开播放页 (Ctrl+P)` : '暂无播放'"
      @click="currentTrack && emit('expand')"
    >
      <span class="now-pic">
        <BilibiliCoverImage v-if="coverUrl" :src="coverUrl">
          <MovIcon name="equal" :size="20" />
        </BilibiliCoverImage>
        <MovIcon v-else name="equal" :size="20" />
        <MovSourceMark v-if="currentTrack" :source="currentSource" badge />
      </span>
      <span ref="nowTextRef" class="now-text">
        <span ref="titleMeasureRef" class="now-title-measure" aria-hidden="true">{{ rawFooterDisplay?.title || '' }}</span>
        <span class="now-title mov-trunc">{{ footerDisplay ? footerDisplay.title : '未在播放' }}</span>
        <span v-if="!useCompactWorkExcerpt" class="now-meta mov-trunc">{{ footerDisplay ? footerDisplay.subtitle : '选择一首录音开始聆听' }}</span>
      </span>
    </button>

    <!-- 中：播放控制 + 进度条 -->
    <div class="bar-center">
      <div class="controls">
        <button class="icon-btn" :class="{ on: player.shuffleEnabled }" title="随机播放" @click="player.toggleShuffle()">
          <MovIcon name="shuffle" :size="18" />
        </button>
        <button class="icon-btn" title="上一首" :disabled="!currentTrack" @click="player.previous()">
          <MovIcon name="prev" :size="19" />
        </button>
        <button
          class="major-btn"
          :class="{ loading: player.isLoadingAudioSlow }"
          :title="player.isLoadingAudio ? '正在加载音频…' : (player.isPlaying ? '暂停' : '播放')"
          :aria-busy="player.isLoadingAudio || undefined"
          :disabled="!currentTrack"
          @click="player.togglePlayPause()"
        >
          <span v-if="player.isLoadingAudioSlow" class="btn-spinner" aria-hidden="true" />
          <MovIcon v-else :name="player.isPlaying ? 'pause' : 'play'" :size="20" />
        </button>
        <button class="icon-btn" title="下一首" :disabled="!currentTrack" @click="player.next()">
          <MovIcon name="next" :size="19" />
        </button>
        <button
          class="icon-btn"
          :class="{ on: player.repeatMode !== 'off' }"
          :title="player.repeatMode === 'one' ? '单曲循环' : player.repeatMode === 'all' ? '列表循环' : '循环关闭'"
          @click="player.toggleRepeatMode()"
        >
          <MovIcon name="loop" :size="18" />
        </button>
      </div>
      <div class="scrub">
        <span class="time">{{ fmtMs(displayPosMs) }}</span>
        <input
          type="range"
          class="mov-range scrub-range"
          aria-label="播放进度"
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

    <!-- 右：喜欢 / 音量 / B站外跳 / 定位 / 展开播放页 -->
    <div class="util">
      <button
        class="icon-btn"
        :class="{ on: isLiked }"
        title="喜欢"
        :disabled="!currentTrack"
        @click="currentTrack && liked.toggleTrack(currentTrack)"
      >
        <MovIcon name="heart" :filled="isLiked" :size="18" />
      </button>
      <button class="icon-btn" title="静音" @click="toggleMute">
        <MovIcon :name="volumePct > 0 ? 'volume' : 'mute'" :size="18" />
      </button>
      <input
        type="range"
        class="mov-range vol-range"
        aria-label="音量"
        min="0"
        max="100"
        :value="volumePct"
        :style="{ '--p': `${volumePct}%` }"
        @input="onVolumeInput"
      />
      <span class="util-divider" />
      <button
        v-if="canOpenBili"
        class="icon-btn"
        title="打开 B 站原视频"
        @click="openOriginal(currentTrack)"
      >
        <MovIcon name="out" :size="17" />
      </button>
      <button
        v-else-if="youtubeUrl"
        class="icon-btn"
        title="打开 YouTube 原视频"
        @click="openYouTubeOriginal"
      >
        <MovIcon name="out" :size="17" />
      </button>
      <button
        v-if="player.isSleepTimerActive"
        class="sleep-pill"
        title="睡眠定时器"
        @click="ws.showSleepModal = true"
      >
        <MovIcon name="clock" :size="15" />
        <span>{{ footerSleepBadge }}</span>
      </button>
      <button
        class="icon-btn"
        :class="{ on: ws.sidePanelOpen }"
        title="简介与队列 (Q)"
        :disabled="!currentTrack"
        @click="ws.toggleSidePanel()"
      >
        <MovIcon name="queue" :size="18" />
      </button>
      <button
        class="icon-btn"
        title="打开播放页 (Ctrl+P)"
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
  border-radius: 6px;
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

.now-title-measure {
  position: absolute;
  left: 0;
  top: 0;
  visibility: hidden;
  pointer-events: none;
  white-space: nowrap;
  font-size: 14px;
  font-weight: 500;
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

.vol-range {
  width: clamp(64px, 6.2vw, 108px);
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

@media (max-width: 900px) {
  .vol-range,
  .util-divider {
    display: none;
  }
}
</style>
