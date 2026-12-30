<script setup lang="ts">
import { watch } from 'vue'
import { useMovCoachHint } from '@/composables/useMovCoachHint'
import MovIcon from '@/components/mov/MovIcon.vue'

const props = withDefaults(defineProps<{
  hintKey: string
  text: string
  active?: boolean
  durationMs?: number
  actionLabel?: string
}>(), {
  active: true,
  durationMs: 7500,
})

const emit = defineEmits<{
  action: []
  dismiss: []
}>()

const hint = useMovCoachHint(props.hintKey, () => props.active, props.durationMs, false)

watch(hint.visible, (now, prev) => {
  if (prev && !now) emit('dismiss')
})

function onAction() {
  hint.dismiss()
  emit('action')
}
</script>

<template>
  <Transition name="fade">
    <div
      v-if="hint.visible.value"
      class="mov-coach-banner"
      role="status"
      @click="hint.dismiss()"
    >
      <MovIcon name="info" :size="15" class="coach-icon" />
      <span class="coach-text">{{ text }}</span>
      <button
        v-if="actionLabel"
        type="button"
        class="coach-action"
        @click.stop="onAction"
      >
        {{ actionLabel }}
      </button>
      <MovIcon name="close" :size="14" class="coach-close" />
    </div>
  </Transition>
</template>

<style scoped lang="scss">
.mov-coach-banner {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  margin: 0 0 12px;
  border-radius: var(--mov-radius-card, 12px);
  background: color-mix(in srgb, var(--mov-gold) 14%, var(--mov-surface));
  border: 1px solid color-mix(in srgb, var(--mov-gold) 32%, transparent);
  color: var(--mov-text);
  font-size: 12.5px;
  line-height: 1.4;
  cursor: pointer;
  max-width: 100%;
}

.coach-icon {
  font-size: 16px;
  color: var(--mov-gold);
  flex: none;
}

.coach-text {
  flex: 1;
  min-width: 0;
}

.coach-action {
  flex: none;
  padding: 2px 8px;
  border-radius: var(--mov-radius-control, 8px);
  font-size: 12px;
  font-weight: 600;
  color: var(--mov-gold);
  background: color-mix(in srgb, var(--mov-gold) 14%, transparent);
  border: 1px solid color-mix(in srgb, var(--mov-gold) 32%, transparent);
  cursor: pointer;
  transition: background 0.14s, color 0.14s;

  &:hover {
    background: var(--mov-gold);
    color: var(--mov-gold-ink);
  }
}

.coach-close {
  font-size: 15px;
  color: var(--mov-sub);
  flex: none;
}
</style>
