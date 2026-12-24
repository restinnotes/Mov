<script setup lang="ts">
import { computed, ref } from 'vue'

const props = withDefaults(defineProps<{
  progress: number
  activeColor?: string
  inactiveColor?: string
}>(), {
  activeColor: '#fff',
  inactiveColor: 'rgba(255,255,255,0.35)',
})

const emit = defineEmits<{
  seek: [progress: number]
  preview: [progress: number]
  'preview-end': []
}>()

const containerRef = ref<HTMLDivElement>()
const isDragging = ref(false)
const dragProgress = ref(0)
const currentProgress = computed(() => isDragging.value ? dragProgress.value : props.progress)

function clamp01(value: number) {
  return Math.max(0, Math.min(1, value))
}

function updateDragProgress(event: PointerEvent) {
  const element = containerRef.value
  if (!element) return false
  const rect = element.getBoundingClientRect()
  if (rect.width <= 0) return false
  dragProgress.value = clamp01((event.clientX - rect.left) / rect.width)
  return true
}

function handlePointerDown(event: PointerEvent) {
  event.preventDefault()
  event.stopPropagation()
  if (!updateDragProgress(event)) return
  isDragging.value = true
  containerRef.value?.setPointerCapture(event.pointerId)
  emit('preview', dragProgress.value)
}

function handlePointerMove(event: PointerEvent) {
  if (!isDragging.value || !updateDragProgress(event)) return
  emit('preview', dragProgress.value)
}

function handlePointerUp(event: PointerEvent) {
  if (!isDragging.value) return
  updateDragProgress(event)
  const progress = dragProgress.value
  isDragging.value = false
  containerRef.value?.releasePointerCapture(event.pointerId)
  emit('seek', progress)
  emit('preview-end')
}
</script>

<template>
  <div
    ref="containerRef"
    class="playback-progress-slider"
    :style="{ '--progress-active-color': activeColor, '--progress-inactive-color': inactiveColor }"
    @pointerdown="handlePointerDown"
    @pointermove="handlePointerMove"
    @pointerup="handlePointerUp"
    @pointercancel="handlePointerUp"
  >
    <div class="progress-track">
      <div class="progress-fill" :style="{ width: `${currentProgress * 100}%` }" />
    </div>
    <div
      class="progress-thumb"
      :class="{ dragging: isDragging }"
      :style="{ left: `${currentProgress * 100}%` }"
    />
  </div>
</template>

<style scoped>
.playback-progress-slider {
  position: relative;
  width: 100%;
  height: 8px;
  cursor: pointer;
  touch-action: none;
}

.playback-progress-slider::before {
  content: '';
  position: absolute;
  inset: -12px 0;
}

.progress-track,
.progress-fill {
  position: absolute;
  top: 50%;
  height: 3px;
  border-radius: 999px;
  transform: translateY(-50%);
}

.progress-track {
  left: 0;
  right: 0;
  background: var(--progress-inactive-color);
}

.progress-fill {
  left: 0;
  background: var(--progress-active-color);
}

.progress-thumb {
  position: absolute;
  top: 50%;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--progress-active-color);
  box-shadow: 0 0 4px rgba(255, 255, 255, 0.3);
  transform: translate(-50%, -50%);
  transition: width 150ms, height 150ms;
  pointer-events: none;
}

.progress-thumb.dragging {
  width: 12px;
  height: 12px;
}
</style>
