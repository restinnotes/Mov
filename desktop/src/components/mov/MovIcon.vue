<script setup lang="ts">
import { computed } from 'vue'

const PATHS: Record<string, string> = {
  home: 'M3 10.5 12 3l9 7.5v9A1.5 1.5 0 0 1 19.5 21H15v-7H9v7H4.5A1.5 1.5 0 0 1 3 19.5Z',
  compass: 'M21.5 12a9.5 9.5 0 1 1-19 0 9.5 9.5 0 1 1 19 0 M15.9 8.1l-2.3 5.5-5.5 2.3 2.3-5.5Z',
  lib: 'M4 4v16M9 4v16M14 5l4-1 3.8 15-4 1Z',
  heart: 'M20.4 5.8a5.5 5.5 0 0 0-7.8 0l-.6.7-.6-.7a5.5 5.5 0 1 0-7.8 7.8L12 21l8.4-7.4a5.5 5.5 0 0 0 0-7.8Z',
  download: 'M12 3v12m-5-5 5 5 5-5M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4',
  stats: 'M4 20V10m5.3 10V4m5.4 16v-7m5.3 7V7',
  equal: 'M3 10v4m4.5-8v12M12 3v18m4.5-14v10M21 10v4',
  plus: 'M12 5v14M5 12h14',
  left: 'M15 5l-7 7 7 7',
  right: 'M9 5l7 7-7 7',
  down: 'M5 9l7 7 7-7',
  up: 'M5 15l7-7 7 7',
  close: 'M6 6l12 12M18 6 6 18',
  search: 'M17.5 10.5a7 7 0 1 1-14 0 7 7 0 1 1 14 0M16 16l5 5',
  moon: 'M20.7 14A9 9 0 1 1 10 3.2 8 8 0 0 0 20.7 14Z M18 3v5m-2.5-2.5h5',
  gear: 'M10 2h4l.7 2.6 2 .9 2.5-1.1 2 3.6-1.9 1.9v4.2l1.9 1.9-2 3.6-2.5-1.1-2 .9L14 22h-4l-.7-2.6-2-.9-2.5 1.1-2-3.6 1.9-1.9V9.9L2.8 8l2-3.6 2.5 1.1 2-.9Z M15.5 12a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0',
  history: 'M3 5v5h5M3.3 10A9 9 0 1 1 4 16m8-9v5l3 2',
  folder: 'M3 5h7l2 2h9v12H3Z',
  filter: 'M3 7h4m4 0h10M3 17h10m4 0h4M11 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M17 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  panel: 'M4 4h16a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1Zm11 0v16',
  play: 'M6 3.7Q6 2.4 7.2 3.1L21 11.3Q22 12 21 12.7L7.2 21Q6 21.6 6 20.3Z',
  pause: 'M6 4h4v16H6zM14 4h4v16h-4z',
  next: 'M4 4v16l12-8zM17 4h2.5v16H17z',
  prev: 'M20 4v16L8 12zM7 4H4.5v16H7z',
  loop: 'M17 2l3 3-3 3M20 5H7a4 4 0 0 0-4 4v2m4 11-3-3 3-3M4 19h13a4 4 0 0 0 4-4v-2',
  loopOne: 'M17 1.5l3 3-3 3M20 4.5H7a4 4 0 0 0-4 4V11M7 22.5l-3-3 3-3M4 19.5h13a4 4 0 0 0 4-4V13M10 10l2.5-2v8',
  shuffle: 'M3 6h2c5 0 8 12 13 12h3m-3-3 3 3-3 3M3 18h2c2 0 3-1 4-2.5M15 7q1-1 3-1h3m-3-3 3 3-3 3',
  volume: 'M3 9v6h4l5 4V5L7 9ZM16 8a6 6 0 0 1 0 8m3-11a10 10 0 0 1 0 14',
  mute: 'M3 9v6h4l5 4V5L7 9ZM16 9l6 6m0-6-6 6',
  queue: 'M3 6h18M3 12h11M3 18h8m5-4v7l5-3.5z',
  addlist: 'M3 6h18M3 12h9M3 18h7m7-5v8m-4-4h8',
  full: 'M4 9V4h5m6 0h5v5M4 15v5h5m6 0h5v-5',
  check: 'M4 12l5 5L20 6',
  copy: 'M8 8h12v13H8zM4 16V3h12v2',
  refresh: 'M20 4v6h-6M4 20v-6h6M20 10A8 8 0 0 0 5 8m-1 6a8 8 0 0 0 15 2',
  grid: 'M4 4h6v6H4Zm10 0h6v6h-6ZM4 14h6v6H4Zm10 0h6v6h-6Z',
  upload: 'M6 3h12M4 7h16M3 11h18v10H3Zm7 3 4 2-4 2Z',
  target: 'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0 M12 2v4m0 12v4M2 12h4m12 0h4 M14 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  comment: 'M4 4h16a1 1 0 0 1 1 1v12H9l-5 4v-4H3V5a1 1 0 0 1 1-1ZM7 9h10M7 13h6',
  clock: 'M20 14a8 8 0 1 1-16 0 8 8 0 1 1 16 0M10 2h4M12 10v4l3 2M18 8l2-2',
  smart: 'M9 4H3m8 5H3m6 5H3m4 5H3M17 3c0 5-2 8-6 9 4 1 6 4 6 9 0-5 2-8 6-9-4-1-6-4-6-9Z',
  bookmark: 'M6 4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v17l-6-4-6 4z',
  book: 'M4 19.5A2.5 2.5 0 0 1 6.5 17H20M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2Z',
  dots: 'M5 12h.4m6.4 0h.4m6.4 0h.4',
  list: 'M9 6h12M9 12h12M9 18h12M3 6h1M3 12h1M3 18h1',
  out: 'M19 19H5V5h7V3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7h-2zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3z',
  sort: 'M5 10l3-3 3 3m2 4 3 3 3-3',
  info: 'M12 21a9 9 0 1 1 0-18 9 9 0 0 1 0 18ZM12 11v5m0-8h.01',
  album: 'M12 21a9 9 0 1 1 0-18 9 9 0 0 1 0 18ZM12 15a3 3 0 1 1 0-6 3 3 0 0 1 0 6Z',
  artist: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM4.5 20a7.5 7.5 0 0 1 15 0',
  trash: 'M4 6h16M9 6V3h6v3M6 6l1 14h10l1-14M10 10v6m4-6v6',
  grip: 'M5 10h14M5 14h14',
  queueEnd: 'M4 5h10M4 11h7M4 17h6M18 7v12m-4-4 4 4 4-4',
  minus: 'M5 12h14',
  restore: 'M3 12a9 9 0 1 0 3-6.7L3 8m0-5v5h5',
}

const FILLED_KEYS = new Set(['play', 'pause', 'prev', 'next', 'out'])

const props = withDefaults(defineProps<{
  name: string
  filled?: boolean
  size?: number
}>(), {
  filled: false,
  size: 19,
})

const d = computed(() => PATHS[props.name] || '')
const isFill = computed(() => props.filled || FILLED_KEYS.has(props.name))
</script>

<template>
  <svg
    class="mov-svg"
    viewBox="0 0 24 24"
    :style="{ width: `${size}px`, height: `${size}px` }"
    aria-hidden="true"
  >
    <path
      :d="d"
      :fill="isFill ? 'currentColor' : 'none'"
      :stroke="isFill ? 'none' : 'currentColor'"
      stroke-linecap="round"
      stroke-linejoin="round"
      stroke-width="1.8"
    />
  </svg>
</template>

<style scoped>
.mov-svg {
  flex: none;
  display: inline-block;
  vertical-align: middle;
}
</style>
