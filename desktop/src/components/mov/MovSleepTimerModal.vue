<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { usePlayerStore } from '@/stores/player'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import MovIcon from './MovIcon.vue'

const { t } = useI18n()
const player = usePlayerStore()
const ws = useMovWorkspaceStore()
const toast = useToastStore()

const PRESETS = [15, 30, 45, 60, 90, 120] as const
const sliderMinutes = ref(30)

const isCountdownMode = computed(() =>
  player.sleepTimerMode === 'countdown' || player.sleepTimerMode === 'countdown_finish_current',
)

const sliderPct = computed(() => ((sliderMinutes.value - 5) / (120 - 5)) * 100)

const activeProgressPct = computed(() => {
  if (!isCountdownMode.value || player.sleepTimerTotalSeconds <= 0) return 0
  return Math.max(
    0,
    Math.min(100, (player.sleepRemainingSeconds / player.sleepTimerTotalSeconds) * 100),
  )
})

function formatClock(ms: number): string {
  const d = new Date(ms)
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function formatCountdown(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds))
  const h = Math.floor(safe / 3600)
  const m = Math.floor((safe % 3600) / 60)
  const s = safe % 60
  if (h > 0) return `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

const activeModeLabel = computed(() => {
  switch (player.sleepTimerMode) {
    case 'countdown':
      return t('sleep.mode_countdown')
    case 'countdown_finish_current':
      return t('sleep.mode_countdown_finish')
    case 'end_of_track':
      return t('sleep.mode_end_of_track')
    case 'end_of_queue':
      return t('sleep.mode_end_of_queue')
    default:
      return ''
  }
})

const activeEtaText = computed(() => {
  if (!isCountdownMode.value || player.sleepTimerEndMs <= 1) return ''
  const time = formatClock(player.sleepTimerEndMs)
  return player.sleepTimerMode === 'countdown_finish_current'
    ? t('sleep.eta_finish', { time })
    : t('sleep.eta_pause', { time })
})

const selectedEtaText = computed(() =>
  formatClock(Date.now() + sliderMinutes.value * 60_000),
)

function startCountdown() {
  const mins = sliderMinutes.value
  const finishCurrent = player.sleepTimerFinishCurrentOnExpiry
  player.startSleepTimer(mins, finishCurrent)
  toast.show(
    finishCurrent
      ? t('sleep.toast_countdown_finish', { mins })
      : t('sleep.toast_countdown', { mins }),
  )
  ws.showSleepModal = false
}

function startFinishCurrent() {
  player.startSleepTimerEndOfTrack()
  toast.show(t('sleep.toast_end_of_track'))
  ws.showSleepModal = false
}

function startFinishQueue() {
  player.startSleepTimerEndOfQueue()
  toast.show(t('sleep.toast_end_of_queue'))
  ws.showSleepModal = false
}

function extendMinutes(delta: number) {
  player.extendSleepTimer(delta)
  toast.show(t('sleep.toast_extended', { mins: delta }))
}

function cancelTimer() {
  player.cancelSleepTimer()
  toast.show(t('sleep.toast_cancelled'))
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="ws.showSleepModal"
      class="mov-modal-backdrop"
      @click.self="ws.showSleepModal = false"
    >
      <div class="sleep-card" role="dialog" aria-modal="true" :aria-label="t('mov.sleep_timer')">
        <div class="sleep-head">
          <div class="sleep-head-title">
            <MovIcon name="clock" :size="18" />
            <h3>{{ t('mov.sleep_timer') }}</h3>
          </div>
          <button class="mov-modal-close" :title="t('original_title.close_esc')" @click="ws.showSleepModal = false">
            <MovIcon name="close" :size="18" />
          </button>
        </div>

        <!-- 运行中状态卡片 -->
        <div v-if="player.isSleepTimerActive" class="sleep-status">
          <div class="status-top">
            <span class="status-dot" />
            <span class="status-label">{{ activeModeLabel }}</span>
          </div>

          <div v-if="isCountdownMode" class="status-countdown-row">
            <strong class="status-time">{{ formatCountdown(player.sleepRemainingSeconds) }}</strong>
            <span class="status-eta">{{ activeEtaText }}</span>
          </div>

          <div v-if="isCountdownMode" class="status-bar">
            <div class="status-bar-fill" :style="{ width: `${activeProgressPct}%` }" />
          </div>

          <div class="status-actions">
            <button v-if="isCountdownMode" class="status-btn" @click="extendMinutes(10)">
              {{ t('sleep.extend_10') }}
            </button>
            <button class="status-btn danger" @click="cancelTimer">
              {{ t('sleep.cancel_timer') }}
            </button>
          </div>
        </div>

        <!-- 倒计时设定区（对齐手机端 5~120 分钟滑块 + 预设） -->
        <section class="sleep-section">
          <div class="section-head">
            <span class="section-title">{{ t('sleep.section_countdown') }}</span>
            <span class="section-eta">{{ t('sleep.eta_simple', { time: selectedEtaText }) }}</span>
          </div>

          <div class="preset-grid">
            <button
              v-for="m in PRESETS"
              :key="m"
              class="preset-chip"
              :class="{ active: sliderMinutes === m }"
              @click="sliderMinutes = m"
            >
              {{ m >= 60 && m % 60 === 0 ? t('sleep.preset_hours', { n: m / 60 }) : t('sleep.preset_mins', { n: m }) }}
            </button>
          </div>

          <div class="slider-box">
            <div class="slider-value-row">
              <strong>{{ sliderMinutes }}</strong>
              <span>{{ t('sleep.minutes_unit') }}</span>
            </div>
            <input
              v-model.number="sliderMinutes"
              type="range"
              class="mov-range sleep-range"
              :aria-label="t('sleep.slider_aria')"
              min="5"
              max="120"
              step="5"
              :style="{ '--p': `${sliderPct}%` }"
            />
            <div class="slider-ticks">
              <span>{{ t('sleep.preset_mins', { n: 5 }) }}</span>
              <span>{{ t('sleep.preset_mins', { n: 30 }) }}</span>
              <span>{{ t('sleep.preset_mins', { n: 60 }) }}</span>
              <span>{{ t('sleep.preset_mins', { n: 90 }) }}</span>
              <span>{{ t('sleep.preset_mins', { n: 120 }) }}</span>
            </div>
          </div>

          <label class="finish-toggle">
            <input
              type="checkbox"
              :checked="player.sleepTimerFinishCurrentOnExpiry"
              @change="player.setSleepTimerFinishCurrentOnExpiry(($event.target as HTMLInputElement).checked)"
            />
            <span>{{ t('sleep.mode_countdown_finish') }}</span>
          </label>

          <button class="start-btn" @click="startCountdown">
            <MovIcon name="clock" :size="15" />
            <span>{{ t('sleep.start_countdown', { mins: sliderMinutes }) }}</span>
          </button>
        </section>

        <!-- 其他模式 -->
        <section class="sleep-section">
          <div class="section-head">
            <span class="section-title">{{ t('sleep.section_by_playback') }}</span>
          </div>
          <div class="mode-list">
            <button
              class="mode-btn"
              :class="{ active: player.sleepTimerMode === 'end_of_track' }"
              @click="startFinishCurrent"
            >
              <MovIcon name="next" :size="15" />
              <div class="mode-copy">
                <strong>{{ t('sleep.mode_end_of_track') }}</strong>
                <small>{{ t('sleep.end_of_track_desc') }}</small>
              </div>
              <MovIcon v-if="player.sleepTimerMode === 'end_of_track'" name="check" :size="16" class="mode-check" />
            </button>

            <button
              class="mode-btn"
              :class="{ active: player.sleepTimerMode === 'end_of_queue' }"
              @click="startFinishQueue"
            >
              <MovIcon name="queue" :size="15" />
              <div class="mode-copy">
                <strong>{{ t('sleep.mode_end_of_queue') }}</strong>
                <small>{{ t('sleep.end_of_queue_desc') }}</small>
              </div>
              <MovIcon v-if="player.sleepTimerMode === 'end_of_queue'" name="check" :size="16" class="mode-check" />
            </button>
          </div>
        </section>
      </div>
    </div>
  </Teleport>
</template>

<style scoped lang="scss">
.sleep-card {
  width: min(430px, 92vw);
  max-height: min(86vh, 680px);
  overflow-y: auto;
  background: var(--mov-surface);
  color: var(--mov-text);
  border: 1px solid var(--mov-line);
  border-radius: 12px;
  padding: 18px 20px 20px;
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.58);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.sleep-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.sleep-head-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--mov-gold);

  h3 {
    margin: 0;
    font: 600 17px/1.2 var(--mov-serif);
    color: var(--mov-text);
  }
}

.sleep-status {
  padding: 13px 14px;
  border-radius: var(--mov-radius-card);
  background: color-mix(in srgb, var(--mov-gold) 10%, var(--mov-base));
  border: 1px solid color-mix(in srgb, var(--mov-gold) 32%, transparent);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.status-top {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--mov-gold);
  font-weight: 500;
}

.status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--mov-gold);
  box-shadow: 0 0 8px var(--mov-gold);
  flex: none;
}

.status-countdown-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.status-time {
  font-size: 28px;
  line-height: 1;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.02em;
  color: var(--mov-text);
}

.status-eta {
  font-size: 12px;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.status-bar {
  height: 4px;
  border-radius: 99px;
  background: color-mix(in srgb, var(--mov-text) 12%, transparent);
  overflow: hidden;
}

.status-bar-fill {
  height: 100%;
  border-radius: 99px;
  background: var(--mov-gold);
  transition: width 0.4s linear;
}

.status-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.status-btn {
  height: 30px;
  padding: 0 12px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-surface);
  color: var(--mov-low);
  font-size: 12.5px;
  cursor: pointer;

  &:hover {
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    color: var(--mov-gold);
  }

  &.danger {
    margin-left: auto;
    color: var(--md-error);
    border-color: color-mix(in srgb, var(--md-error) 32%, transparent);

    &:hover {
      background: color-mix(in srgb, var(--md-error) 12%, transparent);
      border-color: color-mix(in srgb, var(--md-error) 55%, transparent);
    }
  }
}

.sleep-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.section-title {
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.05em;
  color: var(--mov-gold);
}

.section-eta {
  font-size: 12px;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.preset-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 7px;
}

.preset-chip {
  height: 34px;
  border-radius: var(--mov-radius-control);
  border: 1px solid var(--mov-line);
  background: var(--mov-base);
  color: var(--mov-low);
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }

  &.active {
    background: var(--mov-tint);
    border-color: color-mix(in srgb, var(--mov-gold) 52%, transparent);
    color: var(--mov-gold);
    font-weight: 600;
  }
}

.slider-box {
  padding: 10px 12px 9px;
  border-radius: 8px;
  background: var(--mov-base);
  border: 1px solid var(--mov-line);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.slider-value-row {
  display: flex;
  align-items: baseline;
  justify-content: center;
  gap: 4px;

  strong {
    font-size: 24px;
    line-height: 1.1;
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--mov-text);
  }

  span {
    font-size: 12.5px;
    color: var(--mov-sub);
  }
}

.sleep-range {
  width: 100%;
}

.slider-ticks {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;
}

.finish-toggle {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--mov-low);
  cursor: pointer;
  user-select: none;

  input {
    accent-color: var(--mov-gold);
    width: 15px;
    height: 15px;
    cursor: pointer;
  }
}

.start-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: 38px;
  border-radius: 8px;
  border: 0;
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;

  &:hover {
    filter: brightness(1.06);
  }
}

.mode-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.mode-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 10px 12px;
  border-radius: 8px;
  border: 1px solid var(--mov-line);
  background: var(--mov-base);
  color: var(--mov-low);
  text-align: left;
  cursor: pointer;
  transition: background 0.14s, color 0.14s, border-color 0.14s;

  &:hover,
  &.active {
    background: var(--mov-tint);
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    color: var(--mov-gold);
  }
}

.mode-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;

  strong {
    font-size: 13.5px;
    font-weight: 500;
    color: var(--mov-text);
  }

  small {
    font-size: 12px;
    color: var(--mov-sub);
  }
}

.mode-btn.active .mode-copy strong {
  color: var(--mov-gold);
}

.mode-check {
  color: var(--mov-gold);
  flex: none;
}
</style>
