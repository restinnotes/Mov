import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { useAuthStore } from './auth'
import { useToastStore } from './toast'
import type { TrackInfo } from './player'
import { toBackendTrack } from '@/modules/lyrics/syncTrackPayload'

export interface BiliMusicUpdateItem {
  bvid: string
  aid: number
  title: string
  author: string
  authorMid: number
  authorAvatar: string
  cover: string
  durationMs: number
  pubdate: number
  partitionName: string
}

export interface RecentBrowsedItem {
  key: string
  title: string
  coverUrl: string
  subtitle: string
  route: { name: string; params?: Record<string, string | number>; query?: Record<string, string> }
  visitedAt: number
}

export interface RailPlaylistItem {
  id: number
  name: string
  track_count: number
  modified_at: number
  cover_url: string | null
}

export interface OriginalTitleTarget {
  track: TrackInfo
  submissionTitle?: string | null
  uploader?: string | null
}

const FEED_CACHE_KEY = 'mov:bili-music-updates-v1'
const BROWSED_CACHE_KEY = 'mov:recent-browsed-v1'
const RAIL_SLIM_KEY = 'mov:rail-slim'
const MAX_BROWSED = 12

const LIKED_NAMES = ['我喜欢的音乐', '我喜歡的音樂', 'Liked Songs', 'My Favorite Music']
const LOCAL_NAMES = ['本地文件', '本地音乐', 'Local Files', 'Local Music']

export const useMovWorkspaceStore = defineStore('movWorkspace', () => {
  const railSlim = ref(localStorage.getItem(RAIL_SLIM_KEY) === '1')
  const sidePanelOpen = ref(false)
  const listenOpen = ref(false)
  const showSleepModal = ref(false)
  const showSaveTrackModal = ref(false)
  const saveModalTracks = ref<TrackInfo[]>([])
  const showOriginalTitleModal = ref(false)
  const originalTitleTarget = ref<OriginalTitleTarget | null>(null)

  // 左侧歌单列表
  const railPlaylists = ref<RailPlaylistItem[]>([])
  const dragTracks = ref<TrackInfo[]>([])

  // 首页「新更新」：B 站关注 UP 主音乐区投稿
  const feedItems = ref<BiliMusicUpdateItem[]>([])
  const feedOffset = ref('')
  const feedHasMore = ref(false)
  const feedLoading = ref(false)
  const feedError = ref<string | null>(null)
  const focusedAuthor = ref('')

  // 首页「最近浏览」
  const recentBrowsed = ref<RecentBrowsedItem[]>([])

  let unlistenPlaylists: UnlistenFn | null = null
  let initialized = false

  function loadCaches() {
    try {
      const rawFeed = localStorage.getItem(FEED_CACHE_KEY)
      if (rawFeed) {
        const parsed = JSON.parse(rawFeed)
        if (Array.isArray(parsed)) feedItems.value = parsed
      }
    } catch { /* ignore */ }
    try {
      const rawBrowsed = localStorage.getItem(BROWSED_CACHE_KEY)
      if (rawBrowsed) {
        const parsed = JSON.parse(rawBrowsed)
        if (Array.isArray(parsed)) recentBrowsed.value = parsed
      }
    } catch { /* ignore */ }
  }

  function toggleRail() {
    railSlim.value = !railSlim.value
    try { localStorage.setItem(RAIL_SLIM_KEY, railSlim.value ? '1' : '0') } catch { /* ignore */ }
  }

  function setSidePanel(open: boolean) {
    sidePanelOpen.value = open
  }

  function toggleSidePanel() {
    sidePanelOpen.value = !sidePanelOpen.value
  }

  function openSaveDialog(tracks: TrackInfo | TrackInfo[]) {
    saveModalTracks.value = Array.isArray(tracks) ? tracks : [tracks]
    showSaveTrackModal.value = true
  }

  function openOriginalTitleDialog(
    track: TrackInfo,
    extra?: { submissionTitle?: string | null; uploader?: string | null },
  ) {
    originalTitleTarget.value = {
      track,
      submissionTitle: extra?.submissionTitle ?? null,
      uploader: extra?.uploader ?? null,
    }
    showOriginalTitleModal.value = true
  }

  function closeOriginalTitleDialog() {
    showOriginalTitleModal.value = false
  }

  function recordBrowsed(item: Omit<RecentBrowsedItem, 'visitedAt'>) {
    const next: RecentBrowsedItem[] = [
      { ...item, visitedAt: Date.now() },
      ...recentBrowsed.value.filter(entry => entry.key !== item.key),
    ].slice(0, MAX_BROWSED)
    recentBrowsed.value = next
    try { localStorage.setItem(BROWSED_CACHE_KEY, JSON.stringify(next)) } catch { /* ignore */ }
  }

  function removeBrowsed(key: string) {
    recentBrowsed.value = recentBrowsed.value.filter(entry => entry.key !== key)
    try { localStorage.setItem(BROWSED_CACHE_KEY, JSON.stringify(recentBrowsed.value)) } catch { /* ignore */ }
  }

  async function refreshRailPlaylists() {
    try {
      const raw = await invoke<RailPlaylistItem[]>('list_playlists')
      const liked: RailPlaylistItem[] = []
      const localFiles: RailPlaylistItem[] = []
      const normal: RailPlaylistItem[] = []
      for (const pl of raw) {
        if (LIKED_NAMES.includes(pl.name)) liked.push(pl)
        else if (LOCAL_NAMES.includes(pl.name)) localFiles.push(pl)
        else normal.push(pl)
      }
      normal.sort((a, b) => (b.modified_at || 0) - (a.modified_at || 0))
      railPlaylists.value = [...liked, ...normal, ...localFiles]
    } catch { /* ignore */ }
  }

  async function addTracksToPlaylist(playlistId: number, tracks: TrackInfo[], playlistName?: string) {
    if (!tracks.length) return
    try {
      if (tracks.length === 1) {
        await invoke('add_to_playlist', { playlistId, track: toBackendTrack(tracks[0]) })
      } else {
        await invoke('add_tracks_to_playlist', {
          playlistId,
          tracks: tracks.map(toBackendTrack),
        })
      }
      useToastStore().show(playlistName ? `已收藏到「${playlistName}」` : '已收藏到歌单')
      void refreshRailPlaylists()
    } catch (e: any) {
      useToastStore().error(e?.toString() || '收藏失败')
    }
  }

  async function refreshMusicUpdates(force = false) {
    const auth = useAuthStore()
    if (!auth.bilibili.loggedIn) {
      feedError.value = null
      return
    }
    if (feedLoading.value) return
    if (!force && feedItems.value.length > 0 && feedOffset.value) return

    feedLoading.value = true
    feedError.value = null
    try {
      const page = await invoke<{ items: BiliMusicUpdateItem[]; offset: string; hasMore: boolean }>(
        'get_bili_music_updates',
        { offset: null, targetCount: 18 },
      )
      if (page.items.length > 0 || feedItems.value.length === 0) {
        feedItems.value = page.items
        try {
          localStorage.setItem(FEED_CACHE_KEY, JSON.stringify(page.items.slice(0, 18)))
        } catch { /* ignore */ }
      }
      feedOffset.value = page.offset || ''
      feedHasMore.value = Boolean(page.hasMore)
    } catch (e: any) {
      // 刷新失败不清空已有缓存（对齐手机端）
      feedError.value = e?.toString() || '获取音乐区动态失败'
    } finally {
      feedLoading.value = false
    }
  }

  async function loadMoreMusicUpdates() {
    if (feedLoading.value || !feedHasMore.value || !feedOffset.value) return
    feedLoading.value = true
    try {
      const page = await invoke<{ items: BiliMusicUpdateItem[]; offset: string; hasMore: boolean }>(
        'get_bili_music_updates',
        { offset: feedOffset.value, targetCount: 12 },
      )
      const byBvid = new Map<string, BiliMusicUpdateItem>()
      for (const item of [...feedItems.value, ...page.items]) {
        if (!byBvid.has(item.bvid)) byBvid.set(item.bvid, item)
      }
      feedItems.value = Array.from(byBvid.values()).sort((a, b) => b.pubdate - a.pubdate)
      feedOffset.value = page.offset || ''
      feedHasMore.value = Boolean(page.hasMore)
    } catch { /* keep existing */ }
    finally {
      feedLoading.value = false
    }
  }

  async function init() {
    if (initialized) return
    initialized = true
    loadCaches()
    void refreshRailPlaylists()
    try {
      unlistenPlaylists = await listen('playlists-changed', () => {
        void refreshRailPlaylists()
      })
    } catch { /* ignore */ }
  }

  function dispose() {
    if (unlistenPlaylists) {
      unlistenPlaylists()
      unlistenPlaylists = null
    }
    initialized = false
  }

  return {
    railSlim,
    sidePanelOpen,
    listenOpen,
    showSleepModal,
    showSaveTrackModal,
    saveModalTracks,
    showOriginalTitleModal,
    originalTitleTarget,
    railPlaylists,
    dragTracks,
    feedItems,
    feedOffset,
    feedHasMore,
    feedLoading,
    feedError,
    focusedAuthor,
    recentBrowsed,
    toggleRail,
    setSidePanel,
    toggleSidePanel,
    openSaveDialog,
    openOriginalTitleDialog,
    closeOriginalTitleDialog,
    recordBrowsed,
    removeBrowsed,
    refreshRailPlaylists,
    addTracksToPlaylist,
    refreshMusicUpdates,
    loadMoreMusicUpdates,
    init,
    dispose,
  }
})
