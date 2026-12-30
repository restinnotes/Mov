<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import MovIcon from './MovIcon.vue'

const { t } = useI18n()
defineProps<{ busy?: boolean }>()
const emit = defineEmits<{ open: [event: MouseEvent] }>()
</script>

<template>
  <button type="button" class="mov-row-menu" aria-haspopup="menu" :aria-label="t('mov.more_actions')"
    :aria-busy="busy" :title="busy ? t('mov.loading_parts') : t('mov.more_actions_title')"
    @pointerdown.stop @click.stop="emit('open', $event)" @dblclick.stop>
    <span v-if="busy" class="parts-spinner" role="status" :aria-label="t('mov.loading_parts')" />
    <MovIcon v-else name="info" :size="17" />
  </button>
</template>

<style scoped>
.mov-row-menu {
  display: inline-grid;
  place-items: center;
  flex: none;
  width: 28px;
  height: 28px;
  border: 0;
  padding: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--mov-low);
  cursor: pointer;
}
.mov-row-menu:hover, .mov-row-menu:focus-visible, .mov-row-menu[aria-busy="true"] {
  color: var(--mov-gold);
  background: var(--mov-tint);
}
.parts-spinner {
  box-sizing: border-box;
  width: 16px;
  height: 16px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: load-parts .72s linear infinite;
}
@keyframes load-parts { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) {
  .parts-spinner { animation: none; }
}
</style>
