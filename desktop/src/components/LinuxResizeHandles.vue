<script setup lang="ts">
// Frameless GTK3 windows on Linux (X11 & Wayland) lose native edge-resize hit testing
// when decorations are disabled. Invisible outer-edge handles delegate resizing back
// to the window manager / Wayland compositor via Tauri's startResizeDragging().
import { onMounted, onUnmounted, ref } from 'vue'
import { getCurrentWindow } from '@tauri-apps/api/window'
import type { UnlistenFn } from '@tauri-apps/api/event'

type ResizeDirection =
  | 'North'
  | 'South'
  | 'East'
  | 'West'
  | 'NorthEast'
  | 'NorthWest'
  | 'SouthEast'
  | 'SouthWest'

const HANDLES: Array<{ dir: ResizeDirection; cls: string }> = [
  { dir: 'North', cls: 'edge-n' },
  { dir: 'South', cls: 'edge-s' },
  { dir: 'East', cls: 'edge-e' },
  { dir: 'West', cls: 'edge-w' },
  { dir: 'NorthWest', cls: 'corner-nw' },
  { dir: 'NorthEast', cls: 'corner-ne' },
  { dir: 'SouthWest', cls: 'corner-sw' },
  { dir: 'SouthEast', cls: 'corner-se' },
]

const appWindow = getCurrentWindow()
const active = ref(true)
let disposed = false
let unlistenResize: UnlistenFn | null = null

async function syncVisibility() {
  try {
    const [maximized, fullscreen] = await Promise.all([
      appWindow.isMaximized(),
      appWindow.isFullscreen(),
    ])
    if (!disposed) active.value = !maximized && !fullscreen
  } catch {
    // Non-Tauri preview or unsupported WM query: keep handles harmlessly hidden or inactive.
  }
}

function beginResize(event: MouseEvent, direction: ResizeDirection) {
  if (event.button !== 0) return
  event.preventDefault()
  appWindow.startResizeDragging(direction).catch(() => {})
}

onMounted(async () => {
  try {
    const stop = await appWindow.onResized(() => { void syncVisibility() })
    if (disposed) {
      stop()
      return
    }
    unlistenResize = stop
  } catch {
    // Browser preview without Tauri event bridge.
  }
  void syncVisibility()
})

onUnmounted(() => {
  disposed = true
  unlistenResize?.()
  unlistenResize = null
})
</script>

<template>
  <div v-if="active" class="linux-resize-layer" aria-hidden="true">
    <div
      v-for="handle in HANDLES"
      :key="handle.dir"
      class="linux-resize-handle"
      :class="handle.cls"
      data-tauri-drag-region="false"
      @mousedown="beginResize($event, handle.dir)"
    />
  </div>
</template>

<style scoped>
.linux-resize-layer {
  position: fixed;
  inset: 0;
  z-index: 10000;
  pointer-events: none;
}

.linux-resize-handle {
  position: absolute;
  pointer-events: auto;
}

.edge-n { top: 0; left: 8px; right: 8px; height: 4px; cursor: ns-resize; }
.edge-s { bottom: 0; left: 8px; right: 8px; height: 4px; cursor: ns-resize; }
.edge-w { left: 0; top: 8px; bottom: 8px; width: 4px; cursor: ew-resize; }
.edge-e { right: 0; top: 8px; bottom: 8px; width: 4px; cursor: ew-resize; }

.corner-nw { top: 0; left: 0; width: 8px; height: 8px; cursor: nwse-resize; }
.corner-ne { top: 0; right: 0; width: 8px; height: 8px; cursor: nesw-resize; }
.corner-sw { bottom: 0; left: 0; width: 8px; height: 8px; cursor: nesw-resize; }
.corner-se { bottom: 0; right: 0; width: 10px; height: 10px; cursor: nwse-resize; }
</style>
