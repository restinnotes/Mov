import { defineStore } from 'pinia'
import { t } from '@/i18n'
import { ref } from 'vue'
import { convertFileSrc, invoke } from '@tauri-apps/api/core'
import type { TrackInfo } from './player'
import { useSettingsStore } from './settings'
import { createLogger } from '@/utils/logger'

const log = createLogger('library')

const SCAN_DIRS_KEY = 'neri:scan_dirs'
const LEGACY_LAST_SCAN_DIR_KEY = 'neri:last_scan_dir'

function normalizeDirPath(dir: string): string {
  return dir.trim().replace(/[\\/]+$/, '')
}

function loadSavedScanDirs(): string[] {
  try {
    const raw = localStorage.getItem(SCAN_DIRS_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed)) {
        const cleaned = parsed.map(d => normalizeDirPath(String(d || ''))).filter(Boolean)
        if (cleaned.length > 0) return [...new Set(cleaned)]
      }
    }
  } catch { /* ignore */ }
  const legacy = normalizeDirPath(localStorage.getItem(LEGACY_LAST_SCAN_DIR_KEY) || '')
  return legacy ? [legacy] : []
}

function saveScanDirs(dirs: string[]) {
  try {
    localStorage.setItem(SCAN_DIRS_KEY, JSON.stringify(dirs))
    if (dirs.length > 0) {
      localStorage.setItem(LEGACY_LAST_SCAN_DIR_KEY, dirs[dirs.length - 1])
    } else {
      localStorage.removeItem(LEGACY_LAST_SCAN_DIR_KEY)
    }
  } catch { /* ignore */ }
}

export const useLibraryStore = defineStore('library', () => {
  const tracks = ref<TrackInfo[]>([])
  const lastScannedTracks = ref<TrackInfo[]>([])
  const isScanning = ref(false)
  const scanError = ref<string | null>(null)
  const scanSkipped = ref<{ path: string; reason: string }[]>([])
  const scannedDirs = ref<string[]>(loadSavedScanDirs())
  const lastScanDir = ref<string | null>(
    scannedDirs.value.length > 1
      ? t('library.folders_summary', { count: scannedDirs.value.length, last: scannedDirs.value[scannedDirs.value.length - 1] })
      : scannedDirs.value[0] || null,
  )

  function updateLastScanDirLabel() {
    const dirs = scannedDirs.value
    if (dirs.length === 0) lastScanDir.value = null
    else if (dirs.length === 1) lastScanDir.value = dirs[0]
    else lastScanDir.value = t('library.folders_summary', { count: dirs.length, last: dirs[dirs.length - 1] })
  }

  function mapBackendTracks(rawTracks: any[]): TrackInfo[] {
    return (rawTracks || []).map(t => ({
      id: t.id,
      title: t.title,
      artist: t.artist,
      album: t.album,
      durationMs: t.duration_ms,
      coverUrl: toDisplayableCoverUrl(t.cover_url),
      audioUrl: t.url,
    }))
  }

  async function scanDirectory(dir: string) {
    const normalized = normalizeDirPath(dir)
    if (!normalized) return
    isScanning.value = true
    scanError.value = null
    scanSkipped.value = []

    try {
      const settings = useSettingsStore()
      const results = await invoke<{ tracks: any[]; skipped: { path: string; reason: string }[] }>('scan_music_directory', {
        dir: normalized,
        nameTemplate: settings.downloadNameTemplate || null,
      })
      scanSkipped.value = results.skipped || []

      const currentDirTracks = mapBackendTracks(results.tracks)
      lastScannedTracks.value = currentDirTracks

      // 叠加保留其他已导入目录的曲目，仅替换当前目录内曲目，避免选第二个文件夹清空第一个
      const dirLower = normalized.toLowerCase()
      const isUnderCurrentDir = (t: TrackInfo) => {
        const p = String(t.audioUrl || t.id.replace(/^local:/, '')).replace(/\//g, '\\').toLowerCase()
        const prefix = dirLower.replace(/\//g, '\\')
        return p === prefix || p.startsWith(prefix + '\\')
      }
      const otherTracks = tracks.value.filter(t => !isUnderCurrentDir(t))
      const seenIds = new Set(otherTracks.map(t => t.id))
      tracks.value = [...otherTracks, ...currentDirTracks.filter(t => !seenIds.has(t.id))]

      const existingIdx = scannedDirs.value.findIndex(d => d.toLowerCase() === dirLower)
      if (existingIdx >= 0) {
        scannedDirs.value.splice(existingIdx, 1)
      }
      scannedDirs.value.push(normalized)
      saveScanDirs(scannedDirs.value)
      updateLastScanDirLabel()
    } catch (e: any) {
      scanError.value = String(e)
      log.error('Scan failed:', e)
    } finally {
      isScanning.value = false
    }
  }

  function toDisplayableCoverUrl(value?: string | null) {
    if (!value) return ''
    if (/^(https?:|asset:|data:|blob:)/i.test(value)) return value
    return convertFileSrc(value)
  }

  // 启动时恢复全部已保存的扫描路径（顺序叠加，互不覆盖）
  async function restoreLastScan() {
    const dirs = [...scannedDirs.value]
    for (const dir of dirs) {
      await scanDirectory(dir)
    }
  }

  return {
    tracks, lastScannedTracks, isScanning, scanError, scanSkipped, scannedDirs, lastScanDir,
    scanDirectory, restoreLastScan,
  }
})
