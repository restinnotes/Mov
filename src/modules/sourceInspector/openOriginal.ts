import { invoke } from '@tauri-apps/api/core'
import { openUrl } from '@tauri-apps/plugin-opener'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { fetchBiliVideoPages } from '@/modules/playback/biliParts'
import { extractBiliSourceIdentity, type SourceTrackLike } from './identity'
import { handoffVideo, resolveVideoTarget } from './originalVideo'
import { useSourceInspectorStore } from '@/stores/sourceInspector'
import type { BiliSourceInfo } from './types'

export const hasOriginal = (track?: SourceTrackLike | null) => Boolean(extractBiliSourceIdentity(track))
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
    useToastStore().error(e instanceof Error ? e.message : '未能打开原视频，请重试')
  }
}
