import { canonicalizePlaybackTrack, getPlaybackSourceAdapter } from '../modules/playback/playbackSource.ts'
import { downloadKey } from '../modules/download/identity.ts'
import { extractTrackCid } from '../modules/sourceInspector/identity.ts'
import { defineStore } from 'pinia'
import { ref, computed, reactive } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { listen } from '@tauri-apps/api/event'
import type { TrackInfo } from './player'
import { useSettingsStore } from './settings'
import { useToastStore } from './toast'
import i18n from '@/i18n'
import { createLogger } from '@/utils/logger'
import {
  consumeResolvingCancellation,
  markResolvingTasksCancelled,
} from '@/modules/download/downloadCancellation'

const log = createLogger('download')

export interface DownloadedTrack {
  id: string
  title: string
  artist: string
  album: string
  durationMs: number
  coverUrl: string | null
  source: string
  filePath: string
  fileSize: number
  downloadedAt: number
}

interface DownloadValidationResult {
  tracks: any[]
  removed_count?: number
  removedCount?: number
  integrity_mismatch_count?: number
  integrityMismatchCount?: number
}

export interface ActiveDownloadTask {
  trackId: string
  title: string
  artist: string
  source: string
  status: 'resolving' | 'downloading' | 'cancelling' | 'cancelled' | 'error' | 'already_exists'
  progress?: number
  downloadedBytes?: number
  totalBytes?: number
  message?: string
}

export const useDownloadStore = defineStore('download', () => {
  const downloads = ref<DownloadedTrack[]>([])
  const downloading = ref<Map<string, ActiveDownloadTask>>(new Map())
  const activeDownloads = computed(() => Array.from(downloading.value.values()))

  // resolving 阶段的请求 token 集合，后端尚无任务时先在前端取消（DL-7）
  const resolvingCancelled = new Set<string>()
  let resolvingTokenSequence = 0
  const resolvingRequestTokens = new Map<string, string>()

  let eventsInitialized = false
  let eventsGeneration = 0
  const terminalCleanupTimers = new Map<string, ReturnType<typeof setTimeout>>()

  let unlistenProgress: (() => void) | null = null
  let unlistenDirFallback: (() => void) | null = null

  function initEvents() {
    if (eventsInitialized) return
    eventsInitialized = true
    const generation = ++eventsGeneration

    // 保存 UnlistenFn 并在 HMR dispose 时反注册, 避免 dev 下模块热重载重复挂监听
    // 导致重复 toast / 重复 loadDownloads（DL-13）
    if (import.meta.hot) {
      import.meta.hot.dispose(() => {
        if (eventsGeneration !== generation) return
        eventsInitialized = false
        eventsGeneration += 1
        unlistenProgress?.()
        unlistenDirFallback?.()
        unlistenProgress = null
        unlistenDirFallback = null
      })
    }

    const progressListening = listen<{ trackId: string; status: string; fileSize?: number; message?: string; downloadedBytes?: number; totalBytes?: number }>(
      'download-progress',
      (e) => {
        const { trackId, status, message, downloadedBytes, totalBytes } = e.payload
        const toast = useToastStore()
        const current = downloading.value.get(trackId)

        if (status === 'start') {
          clearTerminalCleanup(trackId)
          downloading.value = new Map(downloading.value.set(trackId, {
            trackId,
            title: current?.title || trackId,
            artist: current?.artist || '',
            source: current?.source || '',
            status: 'downloading',
            progress: current?.progress,
            downloadedBytes: current?.downloadedBytes,
            totalBytes: current?.totalBytes,
          }))
        } else if (status === 'downloading') {
          clearTerminalCleanup(trackId)
          const progress = totalBytes && totalBytes > 0
            ? Math.max(0, Math.min(100, Math.round((downloadedBytes || 0) / totalBytes * 100)))
            : undefined

          downloading.value = new Map(downloading.value.set(trackId, {
            trackId,
            title: current?.title || trackId,
            artist: current?.artist || '',
            source: current?.source || '',
            status: 'downloading',
            progress,
            downloadedBytes: downloadedBytes ?? current?.downloadedBytes,
            totalBytes: totalBytes ?? current?.totalBytes,
          }))
        } else if (status === 'complete') {
          clearTerminalCleanup(trackId)
          downloading.value.delete(trackId)
          downloading.value = new Map(downloading.value)
          handleCompletedDownload(trackId, toast)
        } else if (status === 'error') {
          setTaskTerminalStatus(trackId, 'error', message)
          toast.error((i18n.global as any).t('download.download_failed') + (message ? `: ${message}` : ''))
        } else if (status === 'cancelled') {
          setTaskTerminalStatus(trackId, 'cancelled')
          toast.show((i18n.global as any).t('download.cancelled'), 'info')
        } else if (status === 'already_exists') {
          setTaskTerminalStatus(trackId, 'already_exists')
          toast.show((i18n.global as any).t('download.already_exists'), 'info')
        }
      },
    )
    void progressListening
      .then((un) => {
        if (eventsGeneration === generation && eventsInitialized) {
          unlistenProgress = un
        } else {
          un()
        }
      })
      .catch((error) => log.error('Register download progress listener failed:', error))

    // 自定义下载目录不可用回退默认目录时提示用户（DL-11），避免以为文件落在所选目录
    const fallbackListening = listen<{ requestedDir: string }>('download-dir-fallback', () => {
      const toast = useToastStore()
      toast.show((i18n.global as any).t('download.dir_fallback'), 'info')
    })
    void fallbackListening
      .then((un) => {
        if (eventsGeneration === generation && eventsInitialized) {
          unlistenDirFallback = un
        } else {
          un()
        }
      })
      .catch((error) => log.error('Register download fallback listener failed:', error))
  }

  function clearTerminalCleanup(trackId: string) {
    const timer = terminalCleanupTimers.get(trackId)
    if (timer) {
      clearTimeout(timer)
      terminalCleanupTimers.delete(trackId)
    }
  }

  function setTaskStatus(trackId: string, status: ActiveDownloadTask['status'], message?: string) {
    const current = downloading.value.get(trackId)
    downloading.value = new Map(downloading.value.set(trackId, {
      trackId,
      title: current?.title || trackId,
      artist: current?.artist || '',
      source: current?.source || '',
      status,
      progress: current?.progress,
      downloadedBytes: current?.downloadedBytes,
      totalBytes: current?.totalBytes,
      message,
    }))
  }

  function setTaskTerminalStatus(trackId: string, status: Extract<ActiveDownloadTask['status'], 'cancelled' | 'error' | 'already_exists'>, message?: string) {
    clearTerminalCleanup(trackId)
    setTaskStatus(trackId, status, message)
    const timer = setTimeout(() => {
      terminalCleanupTimers.delete(trackId)
      const current = downloading.value.get(trackId)
      if (current?.status === status) {
        downloading.value.delete(trackId)
        downloading.value = new Map(downloading.value)
      }
    }, status === 'error' ? 3500 : 1800)
    terminalCleanupTimers.set(trackId, timer)
  }

  // A burst of completion events shares one manifest validation. A completion
  // arriving during validation starts a new batch so its record cannot be missed.
  const finishing = reactive(new Set<string>())
  let completions: string[] = []
  function handleCompletedDownload(trackId: string, toast: ReturnType<typeof useToastStore>) {
    if (finishing.has(trackId)) return
    finishing.add(trackId)
    completions.push(trackId)
    if (completions.length > 1) return
    setTimeout(async () => {
      const batch = completions
      completions = []
      await loadDownloads()
      for (const id of batch) finishing.delete(id)
      const t = i18n.global.t
      const downloaded = getDownloadedTrack(batch[0])
      if (batch.length === 1 && downloaded?.filePath) {
        toast.success(t('download.downloaded'), {
          duration: 6000,
          action: {
            label: t('download.open_folder'),
            handler: async () => {
              await invoke('reveal_file', { path: downloaded.filePath })
            },
          },
        })
      } else {
        toast.success(t('download.downloaded') + ' · ' + t('player.track_count', { count: batch.length }))
      }
    }, 300)
  }

  async function loadDownloads() {
    try {
      const result = await invoke<DownloadValidationResult>('validate_downloads')
      const raw = result.tracks || []
      downloads.value = (raw || []).map((t: any) => ({
        id: t.id,
        title: t.title,
        artist: t.artist,
        album: t.album,
        durationMs: t.duration_ms,
        coverUrl: t.cover_url || null,
        source: t.source,
        filePath: t.file_path,
        fileSize: t.file_size,
        downloadedAt: t.downloaded_at,
      }))
      const removedCount = result.removed_count ?? result.removedCount ?? 0
      if (removedCount > 0) {
        const toast = useToastStore()
        toast.show((i18n.global as any).t('download.missing_cleaned', { count: removedCount }), 'info')
      }
      const mismatchCount = result.integrity_mismatch_count
        ?? result.integrityMismatchCount
        ?? 0
      if (mismatchCount > 0) {
        const toast = useToastStore()
        toast.show(
          (i18n.global as any).t('download.integrity_mismatch', { count: mismatchCount }),
          'info',
        )
      }
    } catch (e) {
      log.error('Load downloads failed:', e)
    }
  }

  /**
   * 下载曲目：先解析音频 URL（按来源分支），再调用后端下载
   */
  async function downloadTrack(input: TrackInfo, options: { batch?: boolean } = {}) {
    const track = canonicalizePlaybackTrack(input)
    const adapter = getPlaybackSourceAdapter(track)
    if (!adapter) {
      if (!options.batch) useToastStore().error(i18n.global.t('player.not_available'))
      return
    }
    const key = downloadKey(track)
    initEvents()
    const toast = useToastStore()

    if (isDownloaded(key)) {
      if (!options.batch) toast.success(i18n.global.t('download.downloaded'))
      return
    }

    if (isDownloading(key)) {
      return // 正在下载中
    }

    const source = adapter.kind
    const requestToken = `${key}:${++resolvingTokenSequence}`
    resolvingRequestTokens.set(key, requestToken)
    downloading.value = new Map(downloading.value.set(key, {
      trackId: key,
      title: track.title,
      artist: track.artist,
      source,
      status: 'resolving',
      progress: 0,
      downloadedBytes: 0,
    }))
    if (!options.batch) toast.show(i18n.global.t('download.downloading'))

    try {
      // The playback adapter may enrich metadata. Keep those mutations out of the queue.
      const resolved = await adapter.resolve(
        { ...track, syncPayload: { ...track.syncPayload } }, useSettingsStore(), {},
      )
      // 解析期间被取消则不再启动后端下载（DL-7）
      if (consumeResolvingCancellation(resolvingCancelled, requestToken)) {
        if (resolvingRequestTokens.get(key) === requestToken) {
          resolvingRequestTokens.delete(key)
          downloading.value.delete(key)
        }
        return
      }
      if (!resolved?.url) throw new Error(i18n.global.t('player.not_available'))
      if (resolved.isPreview) throw new Error(i18n.global.t('download.preview_only'))

      const cid = source === 'bilibili' ? extractTrackCid(track) : null
      const album = cid && !track.album?.startsWith(`Bilibili|${cid}|`)
        ? `Bilibili|${cid}` : track.album || ''
      await invoke('download_track', {
        url: resolved.url,
        fallbackUrls: resolved.candidateUrls?.length ? resolved.candidateUrls : null,
        trackId: key,
        title: track.title,
        artist: track.artist,
        album,
        durationMs: track.durationMs,
        coverUrl: track.coverUrl || null,
        source,
        downloadDir: useSettingsStore().downloadDir || null,
        nameTemplate: useSettingsStore().downloadNameTemplate || null,
      })

      // 取消可能与启动命令并发发生，命令返回后再消费一次 token，
      // 确保后端任务已注册后仍能收到取消请求
      if (consumeResolvingCancellation(resolvingCancelled, requestToken)) {
        try {
          await invoke('cancel_download', { trackId: key })
        } catch (cancelError) {
          log.error('Cancel download after launch failed:', cancelError)
        }
      }
      if (resolvingRequestTokens.get(key) === requestToken) {
        resolvingRequestTokens.delete(key)
      }
    } catch (e: any) {
      const cancelled = resolvingCancelled.delete(requestToken)
      if (resolvingRequestTokens.get(key) !== requestToken) return
      resolvingRequestTokens.delete(key)
      downloading.value.delete(key)
      if (cancelled) return
      log.error('Download failed:', e)
      const rawMsg = typeof e === 'string' ? e : e?.message || String(e)
      const lowerMsg = rawMsg.toLowerCase()
      const qqErrorKey = lowerMsg.includes('qq_preview')
        ? 'download.preview_only'
        : lowerMsg.includes('qq_vip')
          ? 'download.qq_vip'
          : lowerMsg.includes('qq_expired')
            ? 'download.qq_expired'
            : lowerMsg.includes('qq_unavailable')
              ? 'download.qq_unavailable'
              : null
      const msg = qqErrorKey ? (i18n.global as any).t(qqErrorKey) : rawMsg
      if (!rawMsg.includes('already downloaded') && !lowerMsg.includes('cancelled') && !lowerMsg.includes('canceled')) {
        toast.error((i18n.global as any).t('download.download_failed') + `: ${msg}`)
      }
    }
  }

  function downloadTracks(tracks: TrackInfo[]) {
    const targets = new Map<string, TrackInfo>()
    for (const input of tracks) {
      const track = canonicalizePlaybackTrack(input)
      if (!getPlaybackSourceAdapter(track)) continue
      const key = downloadKey(track)
      if (!isDownloaded(key) && !isDownloading(key)) targets.set(key, track)
    }
    const toast = useToastStore()
    if (!targets.size) {
      toast.show(i18n.global.t('download.nothing_new'))
      return
    }
    if (targets.size > 1) toast.show(i18n.global.t('download.active_tasks', { count: targets.size }))
    for (const track of targets.values()) void downloadTrack(track, { batch: targets.size > 1 })
  }

  async function deleteDownload(trackId: string, options: { silent?: boolean } = {}) {
    try {
      await invoke('delete_download', { trackId })
      downloads.value = downloads.value.filter(t => t.id !== trackId)
      if (!options.silent) {
        const toast = useToastStore()
        toast.success((i18n.global as any).t('download.deleted'))
      }
    } catch (e) {
      log.error('Delete download failed:', e)
    }
  }

  async function redownloadTrack(track: TrackInfo) {
    const key = downloadKey(track)
    if (isDownloading(key)) return
    if (isDownloaded(key)) {
      await deleteDownload(key, { silent: true })
    }
    await downloadTrack(track)
  }

  function isDownloaded(trackId: string): boolean {
    return downloads.value.some(t => t.id === trackId)
  }

  function isDownloading(trackId: string): boolean {
    return downloading.value.has(trackId) || finishing.has(trackId)
  }

  function getDownloadedTrack(trackId: string): DownloadedTrack | undefined {
    return downloads.value.find(t => t.id === trackId)
  }

  async function cancelDownload(trackId: string) {
    const current = downloading.value.get(trackId)
    const resolvingToken = resolvingRequestTokens.get(trackId)
    if (current?.status === 'cancelling') return true

    try {
      if (current) {
        setTaskStatus(trackId, 'cancelling')
      }
      const cancelled = await invoke<boolean>('cancel_download', { trackId })
      if (cancelled) {
        return true
      }
      // 后端查无任务：任务仍处于 resolving 阶段（URL 解析中）。标记取消，
      // 待解析完成时跳过后端下载，而不是误报取消失败（DL-7）
      if (
        current?.status === 'resolving'
        && resolvingToken
        && resolvingRequestTokens.get(trackId) === resolvingToken
      ) {
        resolvingCancelled.add(resolvingToken)
        setTaskTerminalStatus(trackId, 'cancelled')
        return true
      }
      if (current) {
        setTaskTerminalStatus(trackId, 'error', (i18n.global as any).t('download.cancel_failed'))
      }
    } catch (e) {
      log.error('Cancel download failed:', e)
      if (current) {
        setTaskTerminalStatus(trackId, 'error', (i18n.global as any).t('download.cancel_failed'))
      }
    }
    return false
  }

  async function cancelAllDownloads() {
    const toast = useToastStore()
    const visibleActiveCount = Array.from(downloading.value.values())
      .filter(task => task.status === 'resolving' || task.status === 'downloading')
      .length
    const resolvingIds = markResolvingTasksCancelled(
      downloading.value.values(),
      resolvingCancelled,
      trackId => resolvingRequestTokens.get(trackId),
    )
    try {
      const cancelled = await invoke<number>('cancel_all_downloads')
      for (const { trackId, token } of resolvingIds) {
        if (
          resolvingRequestTokens.get(trackId) === token
          && downloading.value.get(trackId)?.status === 'resolving'
        ) {
          setTaskTerminalStatus(trackId, 'cancelled')
        }
      }
      if (cancelled > 0) {
        const next = new Map(downloading.value)
        for (const [trackId, task] of next.entries()) {
          if (task.status === 'downloading') {
            next.set(trackId, { ...task, status: 'cancelling' })
          }
        }
        downloading.value = next
      }
      // 后端任务可能在快照和 cancel_all_downloads 之间注册，按可见任务数去重计数
      const totalCancelled = Math.max(cancelled, visibleActiveCount)
      toast.show(
        totalCancelled > 0
          ? (i18n.global as any).t('download.cancelled_count', { count: totalCancelled })
          : (i18n.global as any).t('settings.no_active_downloads'),
        'info',
      )
    } catch (e) {
      log.error('Cancel downloads failed:', e)
      for (const { trackId, token } of resolvingIds) {
        if (
          resolvingRequestTokens.get(trackId) === token
          && downloading.value.get(trackId)?.status === 'resolving'
        ) {
          setTaskTerminalStatus(trackId, 'cancelled')
        }
      }
      toast.error((i18n.global as any).t('download.cancel_failed'))
    }
  }

  return {
    downloads,
    downloading,
    activeDownloads,
    loadDownloads,
    downloadTrack,
    downloadTracks,
    redownloadTrack,
    deleteDownload,
    isDownloaded,
    isDownloading,
    getDownloadedTrack,
    cancelDownload,
    cancelAllDownloads,
    initEvents,
  }
})
