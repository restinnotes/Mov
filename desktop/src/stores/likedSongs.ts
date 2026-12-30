import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import type { TrackInfo } from '@/stores/player'
import { trackPlaybackIdentityKey } from '@/modules/playback/biliParts'
import { useRecommendStore } from '@/stores/recommend'
import { useToastStore } from '@/stores/toast'
import i18n from '@/i18n'
import { createLogger } from '@/utils/logger'

const log = createLogger('liked-songs')

interface PlaylistInfo {
  id: number
  name: string
}

const DEFAULT_LIKED_PLAYLIST_NAME = '我喜欢的音乐'
const LIKED_PLAYLIST_NAMES = [
  DEFAULT_LIKED_PLAYLIST_NAME,
  '我喜歡的音樂',
  'お気に入りの曲',
  'Liked Songs',
  'My Favorite Music',
]

export const useLikedSongsStore = defineStore('likedSongs', () => {
  const likedPlaylistId = ref<number | null>(null)
  const likedTrackIds = ref<Set<string>>(new Set())
  const likedPlaylistKeyByIdentity = new Map<string, string>()
  const isLoading = ref(false)
  const isReady = ref(false)

  let loadPromise: Promise<void> | null = null
  let unlistenPlaylistsChanged: UnlistenFn | null = null

  function trackLikeIdentity(track?: TrackInfo | null): string {
    if (!track?.id) return ''
    return trackPlaybackIdentityKey(track) || track.id
  }

  function backendTrackLikeIdentity(raw: any): string {
    const id = String(raw?.id || '')
    if (!id) return ''
    const normalized: TrackInfo = {
      id,
      title: String(raw?.title || ''),
      artist: String(raw?.artist || ''),
      album: String(raw?.album || ''),
      durationMs: Number(raw?.duration_ms || raw?.durationMs || 0),
      coverUrl: String(raw?.cover_url || raw?.coverUrl || ''),
      audioUrl: String(raw?.url || raw?.audioUrl || ''),
      source: raw?.source || inferTrackSource(id),
      syncPayload: raw?.sync_payload ?? raw?.syncPayload ?? undefined,
      playlistKey: raw?.playlist_key ?? raw?.playlistKey ?? undefined,
    }
    return trackPlaybackIdentityKey(normalized) || id
  }

  function inferTrackSource(trackId: string) {
    if (trackId.startsWith('netease:')) return 'netease'
    if (trackId.startsWith('qq:')) return 'qq'
    if (trackId.startsWith('bilibili:')) return 'bilibili'
    if (trackId.startsWith('youtube:')) return 'youtube'
    return 'local'
  }

  function toBackendTrack(track: TrackInfo) {
    return {
      id: track.id,
      title: track.title,
      artist: track.artist,
      album: track.album || '',
      duration_ms: track.durationMs || 0,
      cover_url: track.coverUrl || null,
      url: track.audioUrl || '',
      source: inferTrackSource(track.id),
      added_at: Math.max(0, Math.round(track.addedAt || 0)),
      sync_payload: track.syncPayload ?? null,
      playlist_key: track.playlistKey ?? null,
    }
  }

  function getNeteaseSongId(track: TrackInfo) {
    if (!track.id.startsWith('netease:')) return null
    const id = Number.parseInt(track.id.replace('netease:', ''), 10)
    return Number.isFinite(id) ? id : null
  }

  function setTrackLiked(identityKey: string, liked: boolean, playlistKey?: string) {
    if (!identityKey) return
    const next = new Set(likedTrackIds.value)
    if (liked) {
      next.add(identityKey)
      if (playlistKey) likedPlaylistKeyByIdentity.set(identityKey, playlistKey)
    } else {
      next.delete(identityKey)
      likedPlaylistKeyByIdentity.delete(identityKey)
    }
    likedTrackIds.value = next
  }

  async function loadLikedPlaylist() {
    if (loadPromise) return loadPromise

    loadPromise = (async () => {
      isLoading.value = true
      try {
        const playlists = await invoke<PlaylistInfo[]>('list_playlists')
        const liked = playlists.find(p => LIKED_PLAYLIST_NAMES.includes(p.name))
        if (!liked) {
          likedPlaylistId.value = null
          likedTrackIds.value = new Set()
          likedPlaylistKeyByIdentity.clear()
          return
        }

        likedPlaylistId.value = liked.id
        const tracks = await invoke<Array<any>>('get_playlist_tracks', { id: liked.id })
        const nextSet = new Set<string>()
        likedPlaylistKeyByIdentity.clear()
        for (const raw of tracks) {
          const identityKey = backendTrackLikeIdentity(raw)
          if (!identityKey) continue
          nextSet.add(identityKey)
          const removalKey = String(raw?.playlist_key || raw?.id || '')
          if (removalKey) likedPlaylistKeyByIdentity.set(identityKey, removalKey)
        }
        likedTrackIds.value = nextSet
      } catch (e) {
        log.error('loadLikedPlaylist:', e)
      } finally {
        isReady.value = true
        isLoading.value = false
        loadPromise = null
      }
    })()

    return loadPromise
  }

  async function ensureLikedPlaylist() {
    await loadLikedPlaylist()
    if (likedPlaylistId.value !== null) return likedPlaylistId.value

    const created = await invoke<PlaylistInfo>('create_playlist', { name: DEFAULT_LIKED_PLAYLIST_NAME })
    likedPlaylistId.value = created.id
    likedTrackIds.value = new Set()
    likedPlaylistKeyByIdentity.clear()
    return created.id
  }

  function isTrackLiked(track?: TrackInfo | null) {
    const identityKey = trackLikeIdentity(track)
    if (!identityKey) return false
    return likedTrackIds.value.has(identityKey)
  }

  async function toggleTrack(track?: TrackInfo | null) {
    if (!track?.id) return false

    await loadLikedPlaylist()
    const identityKey = trackLikeIdentity(track)
    const shouldLike = !isTrackLiked(track)
    const neteaseSongId = getNeteaseSongId(track)

    try {
      if (shouldLike) {
        const playlistId = await ensureLikedPlaylist()
        await invoke('add_to_playlist', { playlistId, track: toBackendTrack(track) })
        setTrackLiked(identityKey, true, track.playlistKey || track.id)
      } else if (likedPlaylistId.value !== null) {
        const removalKey = likedPlaylistKeyByIdentity.get(identityKey) || track.playlistKey || track.id
        await invoke('remove_from_playlist', {
          playlistId: likedPlaylistId.value,
          trackId: removalKey,
        })
        setTrackLiked(identityKey, false)
      }
      if (neteaseSongId !== null) {
        // 网易云端红心上报失败（会话失效/业务码非 200）不能静默：本地已收藏但云端未同步，
        // 两端红心会无提示地漂移，明确提示用户（CL-2）
        useRecommendStore()
          .toggleLikeSong(neteaseSongId, shouldLike)
          .then((ok) => {
            if (!ok) {
              useToastStore().show(
                (i18n.global as any).t('player.like_cloud_sync_failed'),
                'info',
              )
            }
          })
          .catch(() => {
            useToastStore().show(
              (i18n.global as any).t('player.like_cloud_sync_failed'),
              'info',
            )
          })
      }
      return true
    } catch (e) {
      log.error('toggleLikedTrack:', e)
      await loadLikedPlaylist()
      return false
    }
  }

  async function start() {
    if (!unlistenPlaylistsChanged) {
      try {
        unlistenPlaylistsChanged = await listen('playlists-changed', () => {
          loadLikedPlaylist()
        })
      } catch (e) {
        log.error('listen playlists-changed for liked songs:', e)
      }
    }
    await loadLikedPlaylist()
  }

  function stop() {
    if (unlistenPlaylistsChanged) {
      unlistenPlaylistsChanged()
      unlistenPlaylistsChanged = null
    }
  }

  return {
    likedPlaylistId,
    likedTrackIds,
    isLoading,
    isReady,
    loadLikedPlaylist,
    isTrackLiked,
    toggleTrack,
    start,
    stop,
  }
})
