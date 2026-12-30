import { invoke } from '@tauri-apps/api/core'
import { tr } from '../../i18n/translate'
import { openUrl } from '@tauri-apps/plugin-opener'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { fetchBiliVideoPages } from '@/modules/playback/biliParts'
import { extractYouTubeVideoId, resolveYouTubeWatchUrl } from '@/utils/trackSource'
import { extractBiliSourceIdentity, type SourceTrackLike } from './identity'
import { handoffVideo, resolveVideoTarget } from './originalVideo'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import type { BiliSourceInfo } from './types'

export const hasOriginal = (track?: SourceTrackLike | null) => Boolean(extractBiliSourceIdentity(track))
export const hasYouTubeOriginal = (track?: SourceTrackLike | null) => Boolean(extractYouTubeVideoId(track))
export const hasExternalVideo = (track?: SourceTrackLike | null) => hasOriginal(track) || hasYouTubeOriginal(track)

export function externalVideoLabel(track?: SourceTrackLike | null): string {
  if (hasOriginal(track)) return tr('mov.open_bili_video', 'Open Bilibili video')
  if (hasYouTubeOriginal(track)) return tr('mov.open_youtube_video', 'Open YouTube video')
  return ''
}

export function videoTarget(track: SourceTrackLike) {
  return resolveVideoTarget(track, (bvid, avid) => invoke<BiliSourceInfo>('get_bili_source_info', { bvid, avid }), fetchBiliVideoPages)
}

export async function openOriginal(track?: TrackInfo | null) {
  if (!track || !hasOriginal(track)) return
  const player = usePlayerStore(), inspector = useSourceInspectorStore()
  try {
    await handoffVideo(track, {
      resolve: async t => {
        const target = await videoTarget(t)
        // The source response may supply the aid that was missing in an old saved BVID item.
        const id = extractBiliSourceIdentity(t)
        if (id?.bvid && inspector.info?.bvid === id.bvid && Number.isSafeInteger(inspector.info.avid) && inspector.info.avid > 0)
          target.video = 'av' + inspector.info.avid
        return target
      },
      current: () => ({ track: player.currentTrack, playing: player.isPlaying, positionMs: player.positionMs }),
      open: openUrl, pause: () => player.pause(),
    })
  } catch (e) {
    useToastStore().error(e instanceof Error ? e.message : tr('original_video.open_bili_failed', 'Failed to open Bilibili video'))
  }
}

export async function openYouTubeOriginal(track?: TrackInfo | null) {
  if (!track) return
  const videoId = extractYouTubeVideoId(track)
  if (!videoId) return
  const player = usePlayerStore()
  const activeVideoId = extractYouTubeVideoId(player.currentTrack)
  const same = Boolean(activeVideoId && activeVideoId === videoId)
  const wasPlaying = same && player.isPlaying
  const seconds = same && Number.isFinite(player.positionMs) ? Math.max(0, Math.floor(player.positionMs / 1000)) : 0
  const url = resolveYouTubeWatchUrl(track, seconds)
  if (!url) return
  try {
    await openUrl(url)
    if (wasPlaying && player.isPlaying && extractYouTubeVideoId(player.currentTrack) === videoId) {
      await player.pause()
    }
  } catch (e) {
    useToastStore().error(e instanceof Error ? e.message : tr('original_video.open_yt_failed', 'Failed to open YouTube video'))
  }
}

export async function openExternalVideo(track?: TrackInfo | null) {
  if (!track) return
  if (hasOriginal(track)) {
    await openOriginal(track)
  } else if (hasYouTubeOriginal(track)) {
    await openYouTubeOriginal(track)
  }
}
