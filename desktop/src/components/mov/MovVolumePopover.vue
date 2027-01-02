<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { usePlayerStore } from '@/stores/player'
import { useSettingsStore } from '@/stores/settings'
import { MAX_BOOST_PCT, MIN_BOOST_PCT, useTrackGainStore } from '@/stores/trackGain'
import { formatGainDb } from '@/utils/volumeCurve'

const props = withDefaults(defineProps<{
  placement?: 'above' | 'below'
  theme?: 'surface' | 'dark'
}>(), {
  placement: 'above',
  theme: 'surface',
})

const emit = defineEmits<{ close: [] }>()

const { t } = useI18n()
const player = usePlayerStore()
const settings = useSettingsStore()
const trackGain = useTrackGainStore()

const rootRef = ref<HTMLElement | null>(null)

const boostPct = computed(() => trackGain.currentTrackBoostPct)
const boostProgressPct = computed(() =>
  ((boostPct.value - MIN_BOOST_PCT) / (MAX_BOOST_PCT - MIN_BOOST_PCT)) * 100,
)
const boostDbLabel = computed(() => formatGainDb(trackGain.currentTrackBoost))
const hasTrack = computed(() => !!player.currentTrack)
const normBadge = computed(() => {
  if (!settings.normalizeVolume) return ''
  if (trackGain.currentLoudnessInfo?.integratedLufs == null) {
    return trackGain.isAnalyzing ? '…' : '0.0 dB'
  }
  const db = trackGain.currentNormalizationDb
  if (Math.abs(db) < 0.05) return '0.0 dB'
  return `${db > 0 ? '+' : ''}${db.toFixed(1)} dB`
})

function onBoostInput(e: Event) {
  const pct = Number((e.target as HTMLInputElement).value)
  trackGain.setTrackBoostPct(pct, player.currentTrack)
}

function resetBoost() {
  trackGain.resetTrackBoost(player.currentTrack)
}

function toggleNormalizeVolume() {
  settings.normalizeVolume = !settings.normalizeVolume
}

function onDocPointerDown(e: PointerEvent) {
  const target = e.target as Node | null
  if (!rootRef.value || !target) return
  if (rootRef.value.contains(target)) return
  if (target instanceof Element && target.closest('[data-vol-popover-trigger]')) return
  emit('close')
}

function onKeyDown(e: KeyboardEvent) {
  if (e.key === 'Escape') emit('close')
}

onMounted(() => {
  document.addEventListener('pointerdown', onDocPointerDown, true)
  document.addEventListener('keydown', onKeyDown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onDocPointerDown, true)
  document.removeEventListener('keydown', onKeyDown)
})
</script>

<template>
  <div
    ref="rootRef"
    class="mov-vol-popover"
    :class="[`is-${props.placement}`, `is-${props.theme}`]"
    role="dialog"
    :aria-label="t('mov.volume_boost_title')"
    @click.stop
  >
    <div class="pop-section">
      <div class="pop-head">
        <span class="pop-label">{{ t('mov.vol_track_boost') }}</span>
        <div class="pop-right">
          <span class="pop-val">
            {{ boostPct }}% · {{ boostDbLabel }}
          </span>
          <button
            v-if="boostPct > 100"
            type="button"
            class="reset-btn"
            :title="t('mov.vol_reset')"
            @click="resetBoost"
          >
            {{ t('mov.vol_reset') }}
          </button>
        </div>
      </div>

      <input
        type="range"
        class="mov-range pop-range"
        :min="MIN_BOOST_PCT"
        :max="MAX_BOOST_PCT"
        step="1"
        :disabled="!hasTrack"
        :value="boostPct"
        :style="{ '--p': `${boostProgressPct}%` }"
        @input="onBoostInput"
      />
    </div>

    <div class="pop-divider" />

    <div
      class="pop-norm-row"
      role="switch"
      :aria-checked="settings.normalizeVolume"
      tabindex="0"
      @click="toggleNormalizeVolume"
      @keydown.enter.prevent="toggleNormalizeVolume"
      @keydown.space.prevent="toggleNormalizeVolume"
    >
      <div class="pop-norm-text">
        <div class="pop-norm-head">
          <span class="pop-label">{{ t('settings.normalize') }}</span>
          <span v-if="normBadge" class="pop-meta-val">{{ normBadge }}</span>
        </div>
        <span class="pop-norm-sub">{{ t('settings.normalize_desc') }}</span>
      </div>
      <span class="pop-switch" :class="{ on: settings.normalizeVolume }" aria-hidden="true">
        <span class="pop-switch-thumb" />
      </span>
    </div>
  </div>
</template>

<style scoped lang="scss">
.mov-vol-popover {
  position: absolute;
  right: 0;
  width: 248px;
  padding: 13px 14px;
  border-radius: 14px;
  background: var(--mov-surface);
  border: 1px solid var(--mov-line);
  box-shadow: 0 14px 36px rgba(0, 0, 0, 0.28);
  color: var(--mov-text);
  z-index: 40;
  user-select: none;

  &.is-above {
    bottom: calc(100% + 10px);
  }

  &.is-below {
    top: calc(100% + 10px);
  }

  &.is-dark {
    background: rgba(24, 21, 18, 0.94);
    border-color: rgba(255, 240, 224, 0.14);
    color: #f3eae0;
    backdrop-filter: blur(18px);
  }
}

.pop-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.pop-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}

.pop-label {
  font-weight: 500;
}

.pop-right {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.pop-val {
  font-size: 11.5px;
  color: var(--mov-sub);
  font-variant-numeric: tabular-nums;

  .is-dark & {
    color: rgba(235, 220, 204, 0.72);
  }
}

.reset-btn {
  padding: 1px 6px;
  border-radius: 6px;
  border: 1px solid var(--mov-line);
  background: transparent;
  color: var(--mov-gold);
  font-size: 11px;
  cursor: pointer;

  &:hover {
    background: var(--mov-hover);
  }
}

.pop-range {
  width: 100%;
}

.pop-divider {
  height: 1px;
  margin: 11px 0;
  background: var(--mov-line);

  .is-dark & {
    background: rgba(255, 240, 224, 0.12);
  }
}

.pop-norm-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 2px 0;
  cursor: pointer;

  &:hover .pop-label {
    color: var(--mov-gold);
  }
}

.pop-norm-text {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.pop-norm-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}

.pop-norm-sub {
  font-size: 10.5px;
  line-height: 1.35;
  color: var(--mov-sub);

  .is-dark & {
    color: rgba(235, 220, 204, 0.62);
  }
}

.pop-switch {
  position: relative;
  flex: none;
  width: 32px;
  height: 18px;
  border-radius: 999px;
  background: rgba(128, 128, 128, 0.32);
  transition: background 0.16s ease;

  &.on {
    background: var(--mov-gold);
  }
}

.pop-switch-thumb {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 14px;
  height: 14px;
  border-radius: 999px;
  background: var(--mov-base, #1b1714);
  transition: transform 0.16s ease, background 0.16s ease;

  .is-dark & {
    background: #1b1714;
  }

  .pop-switch.on & {
    transform: translateX(14px);
    background: var(--mov-gold-ink, #1b1714);
  }
}

.pop-meta-val {
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: var(--mov-gold);
}
</style>
