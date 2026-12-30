<script setup lang="ts">
import { isMacPlatform as isMac, primaryShortcut } from '@/modules/shortcuts/platform'
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { getCurrentWindow } from '@tauri-apps/api/window'
import type { UnlistenFn } from '@tauri-apps/api/event'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { usePlayerStore } from '@/stores/player'
import MovIcon from './MovIcon.vue'

const { t } = useI18n()
const emit = defineEmits<{ search: [] }>()
const route = useRoute()
const router = useRouter()
const ws = useMovWorkspaceStore()
const player = usePlayerStore()

const isMaximized = ref(false)
let unlistenResize: UnlistenFn | null = null
const appWindow = getCurrentWindow()

const ROUTE_TITLE_KEYS: Record<string, string> = {
  home: 'mov.nav_home',
  explore: 'mov.nav_explore',
  library: 'mov.nav_library',
  smart: 'mov.nav_smart',
  recent: 'mov.nav_recent',
  'playback-stats': 'mov.nav_stats',
  'music-feed': 'mov.route_feed',
  'bili-radar': 'mov.route_radar',
  settings: 'mov.nav_settings',
  downloads: 'mov.nav_downloads',
  'local-playlist': 'mov.route_local_playlist',
  'bili-playlist': 'mov.route_bili_playlist',
  'bili-uploader': 'mov.route_bili_uploader',
  'netease-playlist': 'mov.route_netease_playlist',
  'netease-album': 'mov.route_netease_album',
  'netease-artist': 'mov.route_netease_artist',
  'youtube-playlist': 'mov.route_youtube_playlist',
  'favorite-playlist': 'mov.route_favorite_playlist',
  debug: 'mov.route_debug',
}

const crumb = computed(() => {
  const key = ROUTE_TITLE_KEYS[String(route.name || 'home')]
  return key ? t(key) : 'Mov.'
})
const hasTimer = computed(() => player.isSleepTimerActive)
const sleepBadgeText = computed(() => {
  if (!player.isSleepTimerActive) return ''
  if (player.sleepTimerMode === 'end_of_track') return t('mov.sleep_end_of_track_short')
  if (player.sleepTimerMode === 'end_of_queue') return t('mov.sleep_end_of_queue_short')
  const sec = Math.max(0, player.sleepRemainingSeconds)
  const h = Math.floor(sec / 3600)
  const m = Math.floor((sec % 3600) / 60)
  const s = sec % 60
  return h > 0
    ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
    : `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
})

let disposed = false
let stateRead = 0
async function refreshWindowState() {
  const read = ++stateRead
  try {
    const state = isMac ? await appWindow.isFullscreen() : await appWindow.isMaximized()
    if (disposed || read !== stateRead) return
    if (isMac) document.documentElement.classList.toggle('mac-fullscreen', state === true)
    else isMaximized.value = state
  } catch { /* Stay in the safe windowed layout without a native bridge. */ }
}

// Vue Router updates the history entry before afterEach, including on popstate.
const historyState = ref(router.options.history.state)
const stopHistorySync = router.afterEach(() => {
  historyState.value = router.options.history.state
})
onUnmounted(stopHistorySync)

function minimize() { appWindow.minimize().catch(() => {}) }
function toggleMaximize() { appWindow.toggleMaximize().then(refreshWindowState).catch(() => {}) }
function close() { appWindow.close().catch(() => {}) }

onMounted(async () => {
  try {
    const stop = await appWindow.onResized(refreshWindowState)
    if (disposed) { stop(); return }
    unlistenResize = stop
  } catch { /* Browser previews have no native resize event. */ }
  void refreshWindowState()
})

onUnmounted(() => {
  disposed = true
  unlistenResize?.()
  if (isMac) document.documentElement.classList.remove('mac-fullscreen')
})
</script>

<template>
  <header id="mov-top" data-tauri-drag-region>
    <button class="top-icon-btn flip" :title="t('mov.toggle_rail')" data-tauri-drag-region="false" @click="ws.toggleRail()">
      <MovIcon name="panel" :size="18" />
    </button>
    <span class="top-divider" data-tauri-drag-region />
    <button class="top-icon-btn" :title="t('mov.nav_back')" data-tauri-drag-region="false" :disabled="!historyState.back" @click="router.back()">
      <MovIcon name="left" :size="18" />
    </button>
    <button class="top-icon-btn" :title="t('mov.nav_forward')" data-tauri-drag-region="false" :disabled="!historyState.forward" @click="router.forward()">
      <MovIcon name="right" :size="18" />
    </button>
    <span class="top-crumb" data-tauri-drag-region>{{ crumb }}</span>

    <div class="top-spacer" data-tauri-drag-region />

    <button class="global-search-btn" :title="t('mov.global_search_title')" data-tauri-drag-region="false" @click="emit('search')">
      <MovIcon name="search" :size="16" />
      <span class="global-search-label">{{ t('mov.global_search_placeholder') }}</span>
      <kbd>{{ primaryShortcut('K') }}</kbd>
    </button>

    <button
      class="top-icon-btn"
      :class="{ on: hasTimer, 'timer-pill': hasTimer }"
      :title="t('mov.sleep_timer')"
      data-tauri-drag-region="false"
      @click="ws.showSleepModal = true"
    >
      <MovIcon name="clock" :size="18" />
      <span v-if="sleepBadgeText" class="top-timer-badge">{{ sleepBadgeText }}</span>
    </button>

    <button
      v-if="player.hasPlaybackSession"
      class="top-icon-btn"
      :class="{ on: ws.sidePanelOpen }"
      :title="t('mov.queue_and_info')"
      data-tauri-drag-region="false"
      @click="ws.toggleSidePanel()"
    >
      <MovIcon name="queue" :size="18" />
    </button>

    <div v-if="!isMac" class="win-controls" data-tauri-drag-region="false">
      <button class="win-btn" type="button" :title="t('mov.win_minimize')" @click="minimize">
        <svg width="11" height="11" viewBox="0 0 12 12"><rect x="1.5" y="5.5" width="9" height="1" fill="currentColor" /></svg>
      </button>
      <button class="win-btn" type="button" :title="isMaximized ? t('mov.win_restore') : t('mov.win_maximize')" @click="toggleMaximize">
        <svg v-if="!isMaximized" width="11" height="11" viewBox="0 0 12 12"><rect x="2" y="2" width="8" height="8" fill="none" stroke="currentColor" stroke-width="1" /></svg>
        <svg v-else width="11" height="11" viewBox="0 0 12 12">
          <rect x="3.5" y="1.8" width="6.7" height="6.7" fill="none" stroke="currentColor" stroke-width="1" />
          <rect x="1.8" y="3.5" width="6.7" height="6.7" fill="var(--mov-base)" stroke="currentColor" stroke-width="1" />
        </svg>
      </button>
      <button class="win-btn win-close" type="button" :title="t('mov.win_close')" @click="close">
        <svg width="11" height="11" viewBox="0 0 12 12">
          <line x1="2" y1="2" x2="10" y2="10" stroke="currentColor" stroke-width="1.1" />
          <line x1="10" y1="2" x2="2" y2="10" stroke="currentColor" stroke-width="1.1" />
        </svg>
      </button>
    </div>
  </header>
</template>

<style scoped lang="scss">
#mov-top {
  grid-row: 1;
  grid-column: 2 / -1;
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 0 0 0 var(--mov-side-pad);
  border-bottom: 1px solid var(--mov-line);
  background: var(--mov-base);
  user-select: none;
  z-index: 4;
  min-width: 0;
}

html.platform-mac #mov-top { padding-inline-end: var(--mov-side-pad); }

.top-icon-btn {
  width: 30px;
  height: 30px;
  border-radius: var(--mov-radius-control);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  flex: none;
  transition: background 0.15s, color 0.15s;

  &:disabled {
    opacity: 0.35;
    cursor: default;
  }

  &:enabled:hover {
    background: var(--mov-hover);
    color: var(--mov-gold);
  }

  &.on {
    color: var(--mov-gold);
    background: var(--mov-tint);
  }

  &.flip :deep(svg) {
    transform: scaleX(-1);
  }
}

.top-divider {
  width: 1px;
  height: 15px;
  background: var(--mov-line);
  margin: 0 6px;
  flex: none;
}

.top-crumb {
  margin-left: 10px;
  font-size: 13px;
  color: var(--mov-low);
  white-space: nowrap;
}

.top-spacer {
  flex: 1;
  min-width: 12px;
  height: 100%;
}

.global-search-btn {
  height: 32px;
  background: var(--mov-hover);
  border: 1px solid var(--mov-line);
  border-radius: var(--mov-radius-control);
  padding: 0 10px;
  gap: 9px;
  color: var(--mov-sub);
  width: clamp(200px, 23vw, 380px);
  font-size: 13px;
  margin-right: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: flex-start;
  cursor: pointer;
  transition: border-color 0.15s, color 0.15s;

  &:hover {
    border-color: color-mix(in srgb, var(--mov-gold) 45%, transparent);
    color: var(--mov-low);
  }

  kbd {
    font: 11px var(--font-family);
    border: 1px solid var(--mov-line);
    padding: 1px 5px;
    border-radius: var(--mov-radius-badge);
    margin-left: auto;
    color: var(--mov-sub);
  }
}

.global-search-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.top-icon-btn.timer-pill {
  width: auto;
  padding: 0 9px;
  gap: 5px;
  border-radius: 999px;
  background: var(--mov-tint);
}

.top-timer-badge {
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.win-controls {
  display: flex;
  align-items: stretch;
  height: 100%;
  margin-left: 10px;
  flex: none;
}

.win-btn {
  width: 44px;
  height: 100%;
  border-radius: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-low);
  background: none;
  border: 0;
  cursor: pointer;
  transition: background 0.12s, color 0.12s;

  &:hover {
    background: var(--mov-hover);
    color: var(--mov-text);
  }

  &.win-close:hover {
    background: #c42b1c;
    color: #fff;
  }
}

@media (max-width: 860px) {
  .global-search-btn {
    width: auto;
    .global-search-label,
    kbd {
      display: none;
    }
  }
}
</style>
