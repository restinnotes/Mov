<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { usePlayerStore } from '@/stores/player'
import MovIcon from './MovIcon.vue'

defineProps<{ mode: 'shuffle' | 'repeat'; size: number }>()
const { t } = useI18n()
const player = usePlayerStore()
const repeat = computed(() => ({
  off: { label: t('mov.repeat_off'), action: t('mov.repeat_off_action') },
  all: { label: t('mov.repeat_all'), action: t('mov.repeat_all_action') },
  one: { label: t('mov.repeat_one'), action: t('mov.repeat_one_action') },
})[player.repeatMode])
</script>

<template>
  <button
    v-if="mode === 'shuffle'"
    type="button"
    class="icon-btn mov-mode mov-shuffle"
    :aria-label="t('mov.shuffle')"
    :aria-pressed="player.shuffleEnabled"
    :title="player.shuffleEnabled ? t('mov.shuffle_on_title') : t('mov.shuffle_off_title')"
    @click="player.toggleShuffle()"
  >
    <MovIcon name="shuffle" :size="size" />
  </button>
  <button
    v-else
    type="button"
    class="icon-btn mov-mode mov-repeat"
    :aria-label="repeat.label"
    :aria-pressed="player.repeatMode !== 'off'"
    :title="t('mov.repeat_tooltip', { label: repeat.label, action: repeat.action })"
    @click="player.toggleRepeatMode()"
  >
    <MovIcon :name="player.repeatMode === 'one' ? 'loopOne' : 'loop'" :size="size + 2" />
  </button>
</template>

<style scoped>
/* 保持选中底色，避免父组件的通用悬停样式盖住开关状态。 */
.mov-mode[aria-pressed="true"],
.mov-mode[aria-pressed="true"]:hover:not(:disabled) {
  background: var(--mov-gold);
  color: var(--mov-gold-ink);
  border-radius: 10px;
}

.mov-mode[aria-pressed="true"] :deep(path) {
  stroke-width: 2.3;
}

.mov-mode:focus-visible {
  outline: 2px solid var(--mov-gold);
  outline-offset: 2px;
}
</style>
