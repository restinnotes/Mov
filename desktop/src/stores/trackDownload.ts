import { defineStore } from 'pinia'
import { shallowRef } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import i18n from '@/i18n'
import { downloadKey } from '@/modules/download/identity'
import { canonicalizePlaybackTrack, isRemotePlaybackTrack } from '@/modules/playback/playbackSource'
import { extractTrackBvid, extractTrackCid } from '@/modules/sourceInspector/identity'
import { createContextMenuItem } from '@/utils/contextMenu'
import { useDownloadStore } from './download'
import type { TrackInfo } from './player'
import { useToastStore } from './toast'

// All entry points share the same task and the same part picker.
export const useTrackDownload = defineStore('track-download', () => {
  const downloads = useDownloadStore()
  const toast = useToastStore()
  const partsTarget = shallowRef<TrackInfo | null>(null)
  const t = (key: string) => i18n.global.t(key)

  function actionFor(input?: TrackInfo | null) {
    if (!input || !isRemotePlaybackTrack(input)) return null
    const track = canonicalizePlaybackTrack(input)
    const key = downloadKey(track)
    const task = downloads.downloading.get(key)
    const file = downloads.getDownloadedTrack(key)
    if (task) {
      const active = task.status === 'resolving' || task.status === 'downloading'
      const progress = task.totalBytes && task.progress != null ? task.progress + '%' : ''
      const status = t('download.' + (task.status === 'error' ? 'download_failed' : task.status))
      return {
        label: active ? [t('download.cancel_task'), progress || status].join(' · ') : status,
        icon: 'close', disabled: !active, progress, task, track, key,
      }
    }
    if (downloads.isDownloading(key)) {
      return { label: t('download.downloaded'), icon: 'check', disabled: true, track, key }
    }
    return {
      label: file ? t('download.downloaded') + ' · ' + t('download.open_folder') : t('download.download'),
      icon: file ? 'check' : 'download', disabled: false, file, track, key,
    }
  }

  function menuItems(track?: TrackInfo | null) {
    const action = actionFor(track)
    return action ? [createContextMenuItem(action.label, {
      id: 'download', icon: action.icon === 'check' ? 'folder_open' : action.icon, disabled: action.disabled,
    })] : []
  }

  async function activate(input: TrackInfo) {
    const action = actionFor(input)
    if (!action || action.disabled) return
    if (action.task) {
      await downloads.cancelDownload(action.key)
    } else if (action.file) {
      try {
        await invoke('reveal_file', { path: action.file.filePath })
      } catch {
        toast.error(t('download.reveal_failed'))
        await downloads.loadDownloads()
      }
    } else if (extractTrackBvid(action.track) && !extractTrackCid(action.track)) {
      partsTarget.value = action.track
    } else {
      await downloads.downloadTrack(action.track)
    }
  }

  return { partsTarget, actionFor, menuItems, activate }
})
