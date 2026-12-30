<script setup lang="ts">
import { ref, computed, nextTick, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { normalizeTrack, usePlayerStore } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { isMacPlatform } from '@/modules/shortcuts/platform'
import { connectMacDesktop, queueWithOpenFiles, type OpenFileBatch } from '@/modules/macos/desktopBridge'
import { useDownloadStore } from '@/stores/download'
import { useTrackDownload } from '@/stores/trackDownload'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { installGlobalShortcuts } from '@/modules/shortcuts/globalShortcuts'
import { useHandoffStore } from '@/stores/handoff'
import { useReleasesStore } from '@/stores/releases'
import { useOpenStatsStore } from '@/stores/openStats'
import { syncFrequencyDelayMs, useSyncStore } from '@/stores/sync'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import { HISTORY_CHANGED_EVENT, useHistoryStore } from '@/stores/history'
import { useLikedSongsStore } from '@/stores/likedSongs'
import {
  isDesktopOnboardingDone,
  markDesktopOnboardingDone,
  shouldShowDesktopOnboarding,
} from '@/modules/onboarding/movOnboarding'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { invoke } from '@tauri-apps/api/core'
import { convertFileSrc } from '@tauri-apps/api/core'
import { getCurrentWindow } from '@tauri-apps/api/window'
import AppToast from '@/components/AppToast.vue'
import AddToPlaylistDialog from '@/components/AddToPlaylistDialog.vue'
import MovRail from '@/components/mov/MovRail.vue'
import MovTopBar from '@/components/mov/MovTopBar.vue'
import MovFooter from '@/components/mov/MovFooter.vue'
import MovSidePanel from '@/components/mov/MovSidePanel.vue'
import MovListenView from '@/components/mov/MovListenView.vue'
import MovSleepTimerModal from '@/components/mov/MovSleepTimerModal.vue'
import MovOnboardingModal from '@/components/mov/MovOnboardingModal.vue'
import MovOriginalTitleModal from '@/components/mov/MovOriginalTitleModal.vue'
import MovNeteaseArtistPickerModal from '@/components/mov/MovNeteaseArtistPickerModal.vue'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { setLocale } from '@/i18n'
import { applyTheme } from '@/utils/theme'
import { applyThemeColor } from '@/utils/themeColor'
import { getTrackCoverUrl } from '@/utils/trackCover'
import { applyDynamicColorFromCover, clearDynamicColor, reapplyDynamicColorForTheme } from '@/utils/colorExtractor'
import { hasVisiblePlaybackSession } from '@/modules/playback/playbackRequest'

if (isMacPlatform) document.documentElement.classList.add('platform-mac')

const player = usePlayerStore()
const downloads = useDownloadStore()
const trackDownload = useTrackDownload()
const settingsStore = useSettingsStore()
const likedSongs = useLikedSongsStore()
const ws = useMovWorkspaceStore()
const route = useRoute()
const router = useRouter()
let volumeBeforeMute = 0.5
let uninstallShortcuts: (() => void) | null = null
const contentRef = ref<HTMLElement | null>(null)
const hasMiniPlayer = computed(() => hasVisiblePlaybackSession(
  player.hasPlaybackSession,
  player.currentTrack?.id,
))
function openNowPlaying() {
  if (!hasMiniPlayer.value) return
  ws.setSidePanel(false)
  ws.listenOpen = true
}

function closeNowPlaying() {
  ws.listenOpen = false
}

let pendingSearchFocus = false
function focusRequestedSearch() {
  if (!pendingSearchFocus || route.name !== 'explore') return
  const input = document.querySelector<HTMLInputElement>('[data-shortcut-search]')
  if (!input) return
  pendingSearchFocus = false
  input.focus()
  input.select()
}

function requestGlobalSearch() {
  pendingSearchFocus = true
  closeNowPlaying()
  ws.setSidePanel(false)
  void router.push({ name: 'explore' }).then(async () => {
    if (route.name !== 'explore') { pendingSearchFocus = false; return }
    await nextTick()
    // For an out-in route transition the input may not exist until @after-enter.
    focusRequestedSearch()
  }).catch(() => { pendingSearchFocus = false })
}

const bgImageStyle = computed(() => {
  const uri = settingsStore.backgroundImageUri
  if (!uri) return null
  const src = uri.startsWith('http') ? uri : convertFileSrc(uri)
  return {
    backgroundImage: `url("${src}")`,
    filter: `blur(${settingsStore.backgroundImageBlur}px)`,
    opacity: settingsStore.backgroundImageAlpha,
  }
})

// 对齐 Android：数据变更后短暂延迟，给连续操作留出合并时间
const DEBOUNCE_SYNC_MS = 5_000
const PERIODIC_SYNC_MS = 60 * 60 * 1000
let debounceSyncTimer: ReturnType<typeof setTimeout> | null = null
let historyBatchedTimer: ReturnType<typeof setTimeout> | null = null
let periodicSyncTimer: ReturnType<typeof setInterval> | null = null
let unlistenPlaylistChanged: UnlistenFn | null = null
let unlistenCloseRequested: UnlistenFn | null = null

function handleBeforeUnload() {
  player.flushPlayerState()
  // 结算最后一段收听，否则关窗前听的时长会丢
  void usePlaybackStatsStore().flushFinal()
}

// 关窗流程标志位：flush 完成后 destroy，二次进入直接放行避免死循环
let stopHandoff: (() => void) | undefined
let stopOpenStats: (() => void) | undefined
let closeFlushDone = false
let macDesktop: ReturnType<typeof connectMacDesktop> | undefined

async function flushForQuit() {
  player.flushPlayerState()
  await Promise.allSettled([usePlaybackStatsStore().flushFinal(), useHandoffStore().flush()])
}

function openNativeView(help = false) {
  closeNowPlaying()
  ws.setSidePanel(false)
  void router.push({ name: 'settings', hash: help ? '#guide' : '' })
}

function attachMacDesktop() {
  const toast = useToastStore()
  return connectMacDesktop({
    listen: (name, callback) => listen(name, callback, { target: 'main' }),
    take: () => invoke<OpenFileBatch<Record<string, unknown>>>('macos_take_open_files'),
    opened: ({ tracks, skipped }) => {
      const opened = queueWithOpenFiles(player.queue, tracks.map(normalizeTrack))
      if (opened) player.playAll(opened.queue, opened.firstId)
      if (skipped.length) {
        const item = skipped[0]
        const name = item.path.split('/').pop() || '文件'
        toast.show(`已跳过 ${skipped.length} 项：${name}（${item.reason}）`, 'info', 6000)
      }
    },
    settings: () => openNativeView(),
    help: () => openNativeView(true),
    flush: flushForQuit,
    completeQuit: () => invoke('macos_complete_quit'),
    failed: which => toast.error(which === 'open' ? '无法读取待打开的文件，请重试' : '暂时无法连接 macOS 菜单'),
  })
}

async function handleCloseRequested(event: { preventDefault: () => void }) {
  if (closeFlushDone) return
  event.preventDefault()
  closeFlushDone = true
  try {
    // 同步保存播放器状态 + 等待统计落盘后再真正关窗
    await flushForQuit()
  } catch {
    // 落盘失败不阻塞退出
  }
  try {
    await getCurrentWindow().destroy()
  } catch {
    // destroy 不可用时退回 close（此时标志位已放行）
    void getCurrentWindow().close().catch(() => {})
  }
}

function scheduleDebouncedSync() {
  const syncStore = useSyncStore()
  // 同步进行中不调度
  if (syncStore.isSyncing) return

  if (debounceSyncTimer) clearTimeout(debounceSyncTimer)
  debounceSyncTimer = setTimeout(() => {
    debounceSyncTimer = null
    void syncStore.syncAuto(true)
  }, DEBOUNCE_SYNC_MS)
}

let pendingFullHistory = false
function triggerSilentSync() {
  const syncStore = useSyncStore()
  if (syncStore.isSyncing) {
    if (!historyBatchedTimer) historyBatchedTimer = setTimeout(() => {
      historyBatchedTimer = null
      triggerSilentSync()
    }, DEBOUNCE_SYNC_MS)
    return
  }
  const full = pendingFullHistory
  pendingFullHistory = false
  if (full) void syncStore.syncAuto(true)
  else if (syncStore.github.configured && syncStore.github.autoSync) void syncStore.syncGitHub(true)
}

function scheduleHistorySync(event: Event) {
  const type = (event as CustomEvent).detail?.type
  if (type === 'sync') return
  const syncStore = useSyncStore()
  const progressOnly = type === 'progress' && syncStore.isMovCloudConnected
  if (progressOnly && !(syncStore.github.configured && syncStore.github.autoSync)) return

  if (!(
    (syncStore.github.configured && syncStore.github.autoSync) ||
    (syncStore.webdav.configured && syncStore.webdav.autoSync)
  )) return

  pendingFullHistory ||= !progressOnly
  // Coalesce rapid track switches and scrubbing before sending the library snapshot.
  const delay = syncFrequencyDelayMs(syncStore.syncFrequency) ||
    (type === 'record' && syncStore.isMovCloudConnected ? DEBOUNCE_SYNC_MS : 0)
  if (delay === 0) {
    if (historyBatchedTimer) clearTimeout(historyBatchedTimer)
    historyBatchedTimer = null
    triggerSilentSync()
    return
  }

  if (historyBatchedTimer) return
  historyBatchedTimer = setTimeout(() => {
    historyBatchedTimer = null
    triggerSilentSync()
  }, delay)
}

// 滚动位置保持（UI-009）：.content 是各路由共享的滚动容器，keep-alive 只缓存组件状态、
// 不保存该容器的 scrollTop。这里在离开时按 route.name 记录、进入时恢复：
// keep-alive 页（home/explore/library）恢复原滚动，其余页归零，避免"新页从上一页偏移量开始"
const KEEP_ALIVE_ROUTE_NAMES = ['home', 'explore', 'library']
const _scrollPositions = new Map<string, number>()
let _prevRouteName = route.name as string | undefined
watch(() => route.fullPath, async () => {
  // flush:'pre'——此刻 DOM 尚未切换，contentRef.scrollTop 仍是离开页的真实滚动量
  if (_prevRouteName && contentRef.value) {
    _scrollPositions.set(_prevRouteName, contentRef.value.scrollTop)
  }
  const entering = route.name as string | undefined
  if (entering !== 'explore') pendingSearchFocus = false
  _prevRouteName = entering
  await nextTick()
  requestAnimationFrame(() => {
    if (!contentRef.value) return
    const restore = entering && KEEP_ALIVE_ROUTE_NAMES.includes(entering)
      ? _scrollPositions.get(entering) ?? 0
      : 0
    contentRef.value.scrollTo({ top: restore, left: 0 })
  })
}, { flush: 'pre' })

// 动态取色：跟随封面主题色。解析当前深浅色，供令牌生成使用
function resolveDynamicIsDark(): boolean {
  const mode = settingsStore.darkMode
  if (mode === 'dark') return true
  if (mode === 'light') return false
  return window.matchMedia('(prefers-color-scheme: dark)').matches
}

// 开关、深浅色或封面变化时重算；关闭或无封面则还原预设主题色
watch(
  () => [
    settingsStore.dynamicColor,
    settingsStore.darkMode,
    player.hasPlaybackSession ? getTrackCoverUrl(player.currentTrack) : '',
  ] as const,
  ([enabled, , cover], [prevEnabled, , prevCover]) => {
    // 圆形扩散中由 theme 路径同步重算，避免圆外提前换色
    if (document.documentElement.classList.contains('theme-ripple-active')) return
    const dark = resolveDynamicIsDark()
    if (!enabled || !cover) {
      clearDynamicColor(dark)
      return
    }
    if (prevEnabled && cover === prevCover && reapplyDynamicColorForTheme(dark)) {
      return
    }
    void applyDynamicColorFromCover(cover as string, dark)
  },
)

// 启动时初始化：加载同步配置 + 检查登录状态 + 自动同步
onMounted(async () => {
  downloads.initEvents()
  void downloads.loadDownloads()
  const syncStore = useSyncStore()
  const authStore = useAuthStore()
  window.addEventListener('beforeunload', handleBeforeUnload)
  window.addEventListener('pagehide', handleBeforeUnload)
  if (isMacPlatform) {
    // Cmd+W/red closes to the Dock without destroying playback. Rust owns close;
    // only an actual Quit requests the async persistence handshake.
    player.initMediaCommands()
    macDesktop = attachMacDesktop()
  } else {
    try {
      unlistenCloseRequested = await getCurrentWindow().onCloseRequested(handleCloseRequested)
    } catch { /* Browser previews rely on pagehide/beforeunload. */ }
  }

  // Rust 配置是启动后的规范来源，本地影子只负责首屏快速显示
  // 播放统计要在任何播放发生之前接上，否则首曲不计数
  usePlaybackStatsStore().attach()
  uninstallShortcuts = installGlobalShortcuts({
    togglePlay: () => void player.togglePlayPause(),
    next: () => void player.next(),
    previous: () => void player.previous(),
    seekBy: (deltaMs) => {
      if (!player.hasPlaybackSession) return
      const target = Math.max(0, Math.min(player.durationMs, player.positionMs + deltaMs))
      void player.seekTo(target)
    },
    adjustVolume: (delta) => {
      void player.setVolume(Math.max(0, Math.min(1, player.volume + delta)))
    },
    toggleMute: () => {
      if (player.volume > 0) {
        volumeBeforeMute = player.volume
        void player.setVolume(0)
      } else {
        void player.setVolume(volumeBeforeMute || 0.5)
      }
    },
    toggleNowPlaying: () => {
      const opened = ws.listenOpen
      if (opened) void closeNowPlaying()
      else if (player.hasPlaybackSession) void openNowPlaying()
    },
    expandDetail: () => {
      const opened = ws.listenOpen
      // ↑：详情页关闭时展开它；已打开时按旧行为调高音量
      if (!opened && player.hasPlaybackSession) void openNowPlaying()
      else void player.setVolume(Math.max(0, Math.min(1, player.volume + 0.05)))
    },
    collapseDetail: () => {
      const opened = ws.listenOpen
      // ↓：详情页打开时收起它；已收起时按旧行为调低音量
      if (opened) void closeNowPlaying()
      else void player.setVolume(Math.max(0, Math.min(1, player.volume - 0.05)))
    },
    toggleInspectorTab: () => {
      if (!player.hasPlaybackSession) return
      const opened = ws.listenOpen
      if (opened) document.querySelector<HTMLInputElement>('.mov-queue-filter')?.focus()
      else ws.toggleSidePanel()
    },
    closeOverlay: () => {
      if (ws.showOnboardingModal) {
        markDesktopOnboardingDone()
        ws.showOnboardingModal = false
        return true
      }
      if (ws.showArtistPickerModal) { ws.closeNeteaseArtistPicker(); return true }
      if (ws.showOriginalTitleModal) { ws.closeOriginalTitleDialog(); return true }
      if (ws.showSleepModal) { ws.showSleepModal = false; return true }
      const commentClose = document.querySelector<HTMLButtonElement>('.comment-overlay .source-heading button')
      if (commentClose) { commentClose.click(); return true }
      if (ws.sidePanelOpen) { ws.setSidePanel(false); return true }
      if (!ws.listenOpen) return false
      closeNowPlaying()
      return true
    },
    focusLocal: () => {
      const panelOpen = ws.listenOpen || ws.sidePanelOpen
      const input=document.querySelector<HTMLInputElement>(panelOpen ? '.mov-queue-filter' : 'main [data-shortcut-local],main input[type=search],main .search-bar input,main input[type=text]')
      if (!input) return false
      input.focus(); input.select(); return true
    },
    focusSearch: requestGlobalSearch,
    toggleShuffle: () => player.toggleShuffle(),
    cycleRepeat: () => player.toggleRepeatMode(),
    // 覆盖所有实际存在的弹层根类；旧选择器 .dialog-overlay/.m3-dialog-scrim 均不存在，
    // 导致弹层打开时全局播放快捷键仍生效（UI-002）
    isOverlayOpen: () => document.querySelector(
      '.m3-dialog-overlay, .atp-overlay, .bpd-overlay, .lt-overlay, .notif-overlay, .debug-dialog-overlay, .mov-modal-backdrop, .dialog-overlay, .open-stats-overlay, .context-menu-overlay, dialog[open]',
    ) !== null,
  })

  await settingsStore.hydrate()
  applyTheme(settingsStore.darkMode, false)
  applyThemeColor(settingsStore.themeColor, undefined, false)
  // 首屏在预设主题之后应用动态取色，避免被 applyThemeColor 覆盖
  if (settingsStore.dynamicColor) {
    const cover = player.hasPlaybackSession ? getTrackCoverUrl(player.currentTrack) : ''
    if (cover) void applyDynamicColorFromCover(cover, resolveDynamicIsDark())
  }
  setLocale(settingsStore.locale, false)
  await player.applyPersistedSettings()
  void macDesktop?.playerReady()
  if (route.name === 'home' && settingsStore.defaultScreen !== 'home') {
    await router.replace({ name: settingsStore.defaultScreen })
  }
  try {
    await invoke('set_bypass_proxy', { bypass: settingsStore.bypassProxy })
  } catch {
    // 浏览器开发模式没有 Rust bridge 时忽略
  }

  // 并行加载
  await Promise.allSettled([
    syncStore.loadConfigs(),
    authStore.checkStatus(),
    likedSongs.start(),
    ws.init(),
  ])

  // 首次启动新手引导（老用户升级已有账号/历史时静默跳过，避免打扰）
  if (!isDesktopOnboardingDone()) {
    let hasQqAuth = false
    try {
      const qqId = await invoke<string>('qq_account', { action: 'status', input: null })
      hasQqAuth = Boolean(qqId)
    } catch {
      hasQqAuth = false
    }
    const historyStore = useHistoryStore()
    const shouldShow = shouldShowDesktopOnboarding({
      completed: false,
      hasMovCloud: syncStore.isMovCloudConnected || syncStore.webdav.configured,
      hasAnyPlatformAuth: authStore.isAnyLoggedIn || hasQqAuth,
      hasPlayHistory: historyStore.entries.length > 0,
    })
    if (shouldShow) {
      ws.showOnboardingModal = true
    } else {
      markDesktopOnboardingDone()
    }
  }

  if (authStore.bilibili.loggedIn) {
    if (ws.feedItems.length > 0) {
      // 已有本地缓存时错峰刷新，避免冷启动瞬间并发大量 B 站接口与首播抢占风控配额
      window.setTimeout(() => { void ws.ensureMusicUpdatesLoaded() }, 2_000)
    } else {
      void ws.ensureMusicUpdatesLoaded()
    }
  }

  watch(() => authStore.bilibili.loggedIn, (loggedIn) => {
    if (loggedIn) void ws.ensureMusicUpdatesLoaded()
  })

  stopHandoff = useHandoffStore().connect()
  stopOpenStats = useOpenStatsStore().connect()
  window.addEventListener('online', syncStore.reconnect)
  void useReleasesStore().check()
  periodicSyncTimer = setInterval(() => {
    void syncStore.syncAuto(true)
  }, PERIODIC_SYNC_MS)

  // 自动同步（配置开启且已配置），静默模式
  void syncStore.syncAuto(true)

  // 监听后端 playlists-changed 事件，防抖触发自动同步
  unlistenPlaylistChanged = await listen('playlists-changed', () => {
    scheduleDebouncedSync()
  })

  // 监听前端播放历史变更事件，触发历史自动同步
  window.addEventListener(HISTORY_CHANGED_EVENT, scheduleHistorySync as EventListener)
})

onUnmounted(() => {
  window.removeEventListener('online', useSyncStore().reconnect)
  macDesktop?.dispose()
  stopHandoff?.()
  stopOpenStats?.()
  player.flushPlayerState()
  uninstallShortcuts?.()
  uninstallShortcuts = null
  window.removeEventListener('beforeunload', handleBeforeUnload)
  window.removeEventListener('pagehide', handleBeforeUnload)
  if (debounceSyncTimer) clearTimeout(debounceSyncTimer)
  if (historyBatchedTimer) clearTimeout(historyBatchedTimer)
  if (periodicSyncTimer) clearInterval(periodicSyncTimer)
  ws.dispose()
  likedSongs.stop()
  window.removeEventListener(HISTORY_CHANGED_EVENT, scheduleHistorySync as EventListener)
  if (unlistenPlaylistChanged) unlistenPlaylistChanged()
  if (unlistenCloseRequested) unlistenCloseRequested()
})
</script>

<template>
  <!-- Mov. Classical 桌面端布局（严格对齐 Mov-desktop.html 3×3 Grid） -->
  <div
    id="mov-shell"
    :class="{
      'rail-slim': ws.railSlim,
      'side-open': ws.sidePanelOpen && hasMiniPlayer,
    }"
  >
    <div v-if="bgImageStyle" class="app-bg-image" :style="bgImageStyle" />

    <MovRail />
    <MovTopBar @search="requestGlobalSearch" />

    <main id="mov-content" ref="contentRef" class="mov-scroll">
      <router-view v-slot="{ Component, route }">
        <transition name="fade" mode="out-in" @after-enter="focusRequestedSearch">
          <keep-alive :include="['HomeView', 'ExploreView', 'LibraryView']">
            <component :is="Component" :key="route.path" />
          </keep-alive>
        </transition>
      </router-view>
    </main>

    <MovSidePanel v-if="ws.sidePanelOpen && hasMiniPlayer" />

    <MovFooter @expand="openNowPlaying()" />

    <transition name="slide-up">
      <MovListenView
        v-if="ws.listenOpen && hasMiniPlayer"
        @close="closeNowPlaying()"
      />
    </transition>

    <!-- 睡眠定时器弹层 -->
    <MovSleepTimerModal />
    <!-- 首次启动新手引导 -->
    <MovOnboardingModal />
    <BiliPartsDialog v-if="trackDownload.partsTarget" open download-only
      :video="trackDownload.partsTarget" @update:open="trackDownload.partsTarget = null" />

    <!-- 查看原标题弹层 -->
    <MovOriginalTitleModal />

    <!-- 多歌手选择弹层（网易云） -->
    <MovNeteaseArtistPickerModal />

    <!-- 全局「收藏到歌单」弹窗 -->
    <AddToPlaylistDialog
      v-model:open="ws.showSaveTrackModal"
      :tracks="ws.saveModalTracks"
    />

    <AppToast />
  </div>

</template>

<style scoped lang="scss">
.app-bg-image {
  position: fixed;
  inset: 0;
  z-index: 0;
  background-size: cover;
  background-position: center;
  background-repeat: no-repeat;
  pointer-events: none;
  /* scale slightly to hide blur edges */
  transform: scale(1.1);
}

/* Mov. Desktop 3×3 网格主壳（严格对齐 Mov-desktop.html） */
#mov-shell {
  width: 100%;
  height: 100%;
  display: grid;
  grid-template-columns: clamp(198px, 15.65vw, 256px) minmax(0, 1fr) auto;
  grid-template-rows: 60px minmax(0, 1fr) clamp(82px, 10.2vh, 96px);
  background: var(--mov-base);
  color: var(--mov-text);
  overflow: hidden;
  position: relative;
  isolation: isolate;
  /* 将子视图中的 M3 语义色映射到 Mov. 暖黑/暖白纸面体系 */
  --md-background: var(--mov-base);
  --md-surface: var(--mov-base);
  --md-surface-container-low: var(--mov-rail-bg);
  --md-surface-container: var(--mov-surface);
  --md-surface-container-high: color-mix(in srgb, var(--mov-surface) 88%, var(--mov-text) 6%);
  --md-surface-container-highest: color-mix(in srgb, var(--mov-surface) 80%, var(--mov-text) 10%);
  --md-on-surface: var(--mov-text);
  --md-on-surface-variant: var(--mov-sub);
  --md-outline-variant: var(--mov-line);
  --md-outline: color-mix(in srgb, var(--mov-text) 20%, transparent);
  --md-primary: var(--mov-gold);
  --md-on-primary: var(--mov-gold-ink);
  --md-primary-container: var(--mov-tint);
  --md-on-primary-container: var(--mov-gold);
  --titlebar-height: 0px;
  --mini-player-height: 0px;
}

#mov-shell.rail-slim {
  grid-template-columns: 72px minmax(0, 1fr) auto;
}

#mov-content {
  grid-row: 2;
  grid-column: 2;
  min-height: 0;
  min-width: 0;
  overflow-y: auto;
  overflow-x: hidden;
  position: relative;
  z-index: 2;
  background: var(--mov-base);
}

@media (max-width: 820px) {
  #mov-shell {
    grid-template-columns: 72px minmax(0, 1fr) auto;
  }
}
</style>
