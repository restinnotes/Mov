<script setup lang="ts">
import { computed } from 'vue'
import { formatMarkerTimestamp } from '@/modules/markers'

const props = withDefaults(defineProps<{
  markers?: Array<{ id: string; positionMs: number; label: string | null }>
  durationMs?: number
  currentPositionMs?: number
}>(), {
  markers: () => [],
  durationMs: 0,
  currentPositionMs: 0,
})

const emit = defineEmits<{
  seek: [positionMs: number]
}>()

const activeMarkerId = computed(() => {
  let active: string | null = null
  for (const marker of props.markers) {
    if (marker.positionMs > props.currentPositionMs) break
    active = marker.id
  }
  return active
})

function markerPercent(positionMs: number) {
  if (props.durationMs <= 0) return 0
  return Math.max(0, Math.min(1, positionMs / props.durationMs)) * 100
}
</script>

<template>
  <div class="marker-overlay" aria-label="Playback markers">
    <button
      v-for="marker in markers"
      :key="marker.id"
      class="marker-overlay-line"
      :class="{ active: marker.id === activeMarkerId }"
      :style="{ left: `${markerPercent(marker.positionMs)}%` }"
      :title="`${marker.label || 'Marker'} · ${formatMarkerTimestamp(marker.positionMs)}`"
      type="button"
      :aria-label="`${marker.label || 'Marker'} · ${formatMarkerTimestamp(marker.positionMs)}`"
      @pointerdown.stop
      @click.stop="emit('seek', marker.positionMs)"
    />
  </div>
</template>

<style scoped>
.marker-overlay {
  position: absolute;
  inset: 0;
  z-index: 2;
  pointer-events: none;
}

.marker-overlay-line {
  position: absolute;
  top: -5px;
  bottom: -5px;
  width: 2px;
  padding: 0;
  border: 0;
  border-radius: 2px;
  background: #f6c453;
  cursor: pointer;
  pointer-events: auto;
  transform: translateX(-1px);
}

.marker-overlay-line.active {
  top: -7px;
  bottom: -7px;
  width: 3px;
  background: #ffe29a;
}

.marker-overlay-line:hover,
.marker-overlay-line:focus-visible {
  width: 4px;
  background: #ffe29a;
  outline: none;
  box-shadow: 0 0 0 3px rgba(246, 196, 83, 0.22);
}
</style>
