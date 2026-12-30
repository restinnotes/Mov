import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { AUTH_CHANGED_EVENT, useAuthStore } from './auth'
import { useToastStore } from './toast'
import type { TrackInfo } from './player'
import type { NeteaseArtistRef } from '@/modules/netease/navigation'
import { LIKED_NAMES, LOCAL_NAMES, displayPlaylistName } from '@/modules/library/shelves'
import { toBackendTrack } from '@/modules/lyrics/syncTrackPayload'
import { t } from '@/i18n'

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
  custom_cover_url?: string | null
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
const FEED_REFRESH_TTL_MS = 10 * 60_000

function isDemoStubActive(): boolean {
  return import.meta.env.VITE_MOV_DEMO_STUB === 'true' ||
    (import.meta.env.DEV && typeof window !== 'undefined' &&
      new URLSearchParams(window.location.search).get('demoStub') === '1')
}

export const useMovWorkspaceStore = defineStore('movWorkspace', () => {
  const railSlim = ref(localStorage.getItem(RAIL_SLIM_KEY) === '1')
  const sidePanelOpen = ref(false)
  const listenOpen = ref(false)
  const showSleepModal = ref(false)
  const showOnboardingModal = ref(false)
  const showSaveTrackModal = ref(false)
  const saveModalTracks = ref<TrackInfo[]>([])
  const showOriginalTitleModal = ref(false)
  const originalTitleTarget = ref<OriginalTitleTarget | null>(null)
  const showArtistPickerModal = ref(false)
  const artistPickerCandidates = ref<NeteaseArtistRef[]>([])

  // 左侧歌单列表
  const railPlaylists = ref<RailPlaylistItem[]>([])
  const dragTracks = ref<TrackInfo[]>([])

  // 首页「更新」：B 站关注 UP 主音乐区投稿
  const feedItems = ref<BiliMusicUpdateItem[]>([])
  const feedOffset = ref('')
  const feedHasMore = ref(false)
  const feedLoading = ref(false)
  const feedError = ref<string | null>(null)
  const feedExpired = ref(false)
  const feedLastLoadedAt = ref(0)
  const focusedAuthors = ref<string[]>([])
  function toggleFocusedAuthor(name: string) {
    const idx = focusedAuthors.value.indexOf(name)
    if (idx >= 0) {
      focusedAuthors.value = focusedAuthors.value.filter(a => a !== name)
    } else {
      focusedAuthors.value = [...focusedAuthors.value, name]
    }
  }
  function clearFocusedAuthors() {
    focusedAuthors.value = []
  }
  let feedRequestSeq = 0

  // 首页「最近浏览」
  const recentBrowsed = ref<RecentBrowsedItem[]>([])

  let unlistenPlaylists: UnlistenFn | null = null
  let initialized = false

  const auth = useAuthStore()

  function resetMusicUpdates(clearCache = false) {
    feedRequestSeq += 1
    feedItems.value = []
    feedOffset.value = ''
    feedHasMore.value = false
    feedLoading.value = false
    feedError.value = null
    feedExpired.value = false
    feedLastLoadedAt.value = 0
    focusedAuthors.value = []
    if (clearCache) {
      try { localStorage.removeItem(FEED_CACHE_KEY) } catch { /* ignore */ }
    }
  }

  function handleBiliAuthChanged(event: Event) {
    const platform = (event as CustomEvent)?.detail?.platform
    if (platform !== 'bilibili') return
    if (!auth.bilibili.loggedIn) {
      resetMusicUpdates(true)
    } else {
      // 同账号重新登录后解除过期态，允许立即重新拉取
      feedRequestSeq += 1
      feedLoading.value = false
      feedExpired.value = false
      feedError.value = null
      feedOffset.value = ''
      feedLastLoadedAt.value = 0
    }
  }

  watch(
    () => [auth.bilibili.loggedIn, auth.bilibili.nickname] as const,
    ([loggedIn, nickname], [prevLoggedIn, prevNickname]) => {
      if (!loggedIn) {
        if (prevLoggedIn || feedItems.value.length > 0 || feedExpired.value) {
          resetMusicUpdates(true)
        }
        return
      }
      if (prevNickname && nickname && prevNickname !== nickname) {
        resetMusicUpdates(true)
      }
    },
  )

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

  function openNeteaseArtistPicker(artists: NeteaseArtistRef[]) {
    if (!artists.length) return
    artistPickerCandidates.value = artists
    showArtistPickerModal.value = true
  }

  function closeNeteaseArtistPicker() {
    showArtistPickerModal.value = false
    artistPickerCandidates.value = []
  }

  function persistRecentBrowsed(list: RecentBrowsedItem[]) {
    try {
      localStorage.setItem(BROWSED_CACHE_KEY, JSON.stringify(list))
    } catch {
      try {
        // 自定义封面可能是较大的 base64 data URL；超配额时剥离本地歌单的内联封面，启动后会由 railPlaylists 自动补回
        const slim = list.map(entry =>
          entry.key.startsWith('local:') && entry.coverUrl.startsWith('data:')
            ? { ...entry, coverUrl: '' }
            : entry,
        )
        localStorage.setItem(BROWSED_CACHE_KEY, JSON.stringify(slim))
      } catch { /* ignore */ }
    }
  }

  function syncBrowsedFromRailPlaylists(playlists: RailPlaylistItem[]) {
    if (!recentBrowsed.value.length) return
    const byKey = new Map<string, RailPlaylistItem>()
    for (const pl of playlists) {
      byKey.set(`local:${pl.id}`, pl)
    }
    let changed = false
    const next = recentBrowsed.value.map((entry) => {
      const pl = byKey.get(entry.key)
      if (!pl) return entry
      const nextTitle = displayPlaylistName(pl.name, t)
      const nextCover = pl.cover_url || ''
      const nextSubtitle = t('mov.track_count_short', { count: pl.track_count })
      if (
        entry.title === nextTitle
        && entry.coverUrl === nextCover
        && entry.subtitle === nextSubtitle
      ) {
        return entry
      }
      changed = true
      return {
        ...entry,
        title: nextTitle,
        coverUrl: nextCover,
        subtitle: nextSubtitle,
      }
    })
    if (changed) {
      recentBrowsed.value = next
      persistRecentBrowsed(next)
    }
  }

  function recordBrowsed(item: Omit<RecentBrowsedItem, 'visitedAt'>) {
    const next: RecentBrowsedItem[] = [
      { ...item, visitedAt: Date.now() },
      ...recentBrowsed.value.filter(entry => entry.key !== item.key),
    ].slice(0, MAX_BROWSED)
    recentBrowsed.value = next
    persistRecentBrowsed(next)
  }

  function removeBrowsed(key: string) {
    recentBrowsed.value = recentBrowsed.value.filter(entry => entry.key !== key)
    persistRecentBrowsed(recentBrowsed.value)
  }

  function refreshAfterWrite() {
    if (!unlistenPlaylists) void refreshRailPlaylists()
  }

  async function refreshRailPlaylists() {
    if (isDemoStubActive()) return
    try {
      const raw = await invoke<RailPlaylistItem[]>('list_playlists')
      const liked: RailPlaylistItem[] = []
      const normal: RailPlaylistItem[] = []
      for (const pl of raw) {
        if (LIKED_NAMES.includes(pl.name)) liked.push(pl)
        else if (!LOCAL_NAMES.includes(pl.name)) normal.push(pl)
      }
      normal.sort((a, b) => (b.modified_at || 0) - (a.modified_at || 0))
      railPlaylists.value = [...liked, ...normal]
      syncBrowsedFromRailPlaylists(railPlaylists.value)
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
      useToastStore().show(playlistName ? t('workspace.saved_to_named', { name: playlistName }) : t('workspace.saved_to_playlist'))
      refreshAfterWrite()
    } catch (e: any) {
      useToastStore().error(e?.toString() || t('workspace.save_failed'))
    }
  }

  function isBiliLoginError(error: unknown): boolean {
    const text = String(error || '')
    return text.includes('BILI_LOGIN_REQUIRED') || text.includes('BILI_RADAR_LOGIN_REQUIRED')
  }

  async function ensureMusicUpdatesLoaded() {
    if (isDemoStubActive()) return
    if (!auth.bilibili.loggedIn || feedLoading.value || feedExpired.value) return
    const fresh = feedLastLoadedAt.value > 0
      && Date.now() - feedLastLoadedAt.value < FEED_REFRESH_TTL_MS
      && feedItems.value.length > 0
    if (fresh) return
    await refreshMusicUpdates(true)
  }

  async function refreshMusicUpdates(force = false) {
    if (isDemoStubActive()) return
    if (!auth.bilibili.loggedIn) {
      resetMusicUpdates(true)
      return
    }
    if (feedLoading.value) return
    const fresh = feedLastLoadedAt.value > 0
      && Date.now() - feedLastLoadedAt.value < FEED_REFRESH_TTL_MS
      && feedItems.value.length > 0
      && Boolean(feedOffset.value)
    if (!force && fresh) return

    const seq = ++feedRequestSeq
    feedLoading.value = true
    feedError.value = null
    feedExpired.value = false
    try {
      const page = await invoke<{ items: BiliMusicUpdateItem[]; offset: string; hasMore: boolean }>(
        'get_bili_music_updates',
        { offset: null, targetCount: 18 },
      )
      if (seq !== feedRequestSeq) return
      if (page.items.length > 0 || force || feedItems.value.length === 0) {
        feedItems.value = page.items
        try {
          localStorage.setItem(FEED_CACHE_KEY, JSON.stringify(page.items.slice(0, 18)))
        } catch { /* ignore */ }
      }
      feedOffset.value = page.offset || ''
      feedHasMore.value = Boolean(page.hasMore)
      feedLastLoadedAt.value = Date.now()
    } catch (e: any) {
      if (seq !== feedRequestSeq) return
      if (isBiliLoginError(e)) {
        feedExpired.value = true
        feedItems.value = []
        feedOffset.value = ''
        feedHasMore.value = false
        feedLastLoadedAt.value = 0
        feedError.value = t('feed.bili_expired')
        try { localStorage.removeItem(FEED_CACHE_KEY) } catch { /* ignore */ }
      } else {
        // 刷新失败不清空已有缓存（对齐手机端）
        feedError.value = e?.toString() || t('workspace.feed_fetch_failed')
      }
    } finally {
      if (seq === feedRequestSeq) feedLoading.value = false
    }
  }

  async function loadMoreMusicUpdates() {
    if (!auth.bilibili.loggedIn || feedLoading.value || !feedHasMore.value || !feedOffset.value) return
    const seq = ++feedRequestSeq
    feedLoading.value = true
    feedError.value = null
    try {
      const page = await invoke<{ items: BiliMusicUpdateItem[]; offset: string; hasMore: boolean }>(
        'get_bili_music_updates',
        { offset: feedOffset.value, targetCount: 12 },
      )
      if (seq !== feedRequestSeq) return
      const byBvid = new Map<string, BiliMusicUpdateItem>()
      for (const item of [...feedItems.value, ...page.items]) {
        if (!byBvid.has(item.bvid)) byBvid.set(item.bvid, item)
      }
      feedItems.value = Array.from(byBvid.values()).sort((a, b) => b.pubdate - a.pubdate)
      feedOffset.value = page.offset || ''
      feedHasMore.value = Boolean(page.hasMore)
    } catch (e: any) {
      if (seq !== feedRequestSeq) return
      if (isBiliLoginError(e)) {
        feedExpired.value = true
        feedItems.value = []
        feedOffset.value = ''
        feedHasMore.value = false
        feedError.value = t('feed.bili_expired')
      } else {
        feedError.value = e?.toString() || t('workspace.feed_more_failed')
      }
    } finally {
      if (seq === feedRequestSeq) feedLoading.value = false
    }
  }

  async function init() {
    if (initialized) return
    initialized = true
    loadCaches()
    if (typeof window !== 'undefined') {
      window.addEventListener(AUTH_CHANGED_EVENT, handleBiliAuthChanged)
    }
    void refreshRailPlaylists()
    try {
      unlistenPlaylists = await listen('playlists-changed', () => {
        void refreshRailPlaylists()
      })
    } catch { /* ignore */ }
  }

  function dispose() {
    if (typeof window !== 'undefined') {
      window.removeEventListener(AUTH_CHANGED_EVENT, handleBiliAuthChanged)
    }
    if (unlistenPlaylists) {
      unlistenPlaylists()
      unlistenPlaylists = null
    }
    initialized = false
  }

  return {
    refreshAfterWrite,
    railSlim,
    sidePanelOpen,
    listenOpen,
    showSleepModal,
    showOnboardingModal,
    showSaveTrackModal,
    saveModalTracks,
    showOriginalTitleModal,
    originalTitleTarget,
    showArtistPickerModal,
    artistPickerCandidates,
    railPlaylists,
    dragTracks,
    feedItems,
    feedOffset,
    feedHasMore,
    feedLoading,
    feedError,
    feedExpired,
    focusedAuthors,
    toggleFocusedAuthor,
    clearFocusedAuthors,
    recentBrowsed,
    toggleRail,
    setSidePanel,
    toggleSidePanel,
    openSaveDialog,
    openOriginalTitleDialog,
    closeOriginalTitleDialog,
    openNeteaseArtistPicker,
    closeNeteaseArtistPicker,
    recordBrowsed,
    removeBrowsed,
    refreshRailPlaylists,
    addTracksToPlaylist,
    ensureMusicUpdatesLoaded,
    refreshMusicUpdates,
    loadMoreMusicUpdates,
    resetMusicUpdates,
    init,
    dispose,
  }
})
