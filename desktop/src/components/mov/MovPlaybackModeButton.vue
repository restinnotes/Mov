<script setup lang="ts">
import { computed } from 'vue'
import { usePlayerStore } from '@/stores/player'
import MovIcon from './MovIcon.vue'

defineProps<{ mode: 'shuffle' | 'repeat'; size: number }>()
const player = usePlayerStore()
const repeat = computed(() => ({
  off: { label: '循环已关闭', action: '开启列表循环' },
  all: { label: '列表循环', action: '切换到单曲循环' },
  one: { label: '单曲循环', action: '关闭循环' },
})[player.repeatMode])
</script>

<template>
  <button
    v-if="mode === 'shuffle'"
    type="button"
    class="icon-btn mov-mode mov-shuffle"
    aria-label="随机播放"
    aria-keyshortcuts="S"
    :aria-pressed="player.shuffleEnabled"
    :title="player.shuffleEnabled ? '随机播放已开启，点击关闭 (S)' : '随机播放已关闭，点击开启 (S)'"
    @click="player.toggleShuffle()"
  >
    <MovIcon name="shuffle" :size="size" />
  </button>
  <button
    v-else
    type="button"
    class="icon-btn mov-mode mov-repeat"
    :aria-label="repeat.label"
    aria-keyshortcuts="R"
    :aria-pressed="player.repeatMode !== 'off'"
    :title="`${repeat.label}，点击${repeat.action} (R)`"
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
