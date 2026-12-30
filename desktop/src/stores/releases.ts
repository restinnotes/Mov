import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { openUrl } from '@tauri-apps/plugin-opener'
import { useToastStore } from './toast'
import { detectPlatform } from '../modules/shortcuts/platform.ts'

interface Manifest {
  current: string
  platform?: 'macos' | 'windows' | 'linux'
  latest: { build: number; version: string; notes?: string } | null
}

export const useReleasesStore = defineStore('releases', () => {
  const automatic = ref(localStorage.getItem('mov:updates') !== 'off')
  const busy = ref(false)
  const status = ref('')
  const available = ref(false)
  watch(automatic, enabled => localStorage.setItem('mov:updates', enabled ? 'on' : 'off'))

  async function download() {
    try { await openUrl('https://mov-download.pages.dev/') }
    catch { useToastStore().error('无法打开下载页') }
  }

  async function check(manual = false) {
    if (busy.value || (!manual && (!automatic.value ||
      Date.now() - Number(localStorage.getItem('mov:last-check')) < 86400000))) return
    busy.value = true
    try {
      const { current, platform, latest } = await invoke<Manifest>('mov_check_update')
      const host = detectPlatform()
      // Older non-Mac builds omitted platform. Never treat that Windows-era
      // response as a Mac release; new Rust builds identify their native target.
      if ((host === 'mac' || platform !== undefined)
        && platform !== (host === 'mac' ? 'macos' : host)) throw Error()
      if (latest === null) {
        available.value = false
        status.value = '当前平台暂无已发布版本信息'
        localStorage.setItem('mov:last-check', String(Date.now()))
        return
      }
      if (!latest || !Number.isSafeInteger(latest.build) || !/^\d{12}$/.test(String(latest.build)) ||
        typeof latest.version !== 'string' || !/^\d{12}$/.test(current)) throw Error()
      localStorage.setItem('mov:last-check', String(Date.now()))
      available.value = latest.build > Number(current)
      status.value = available.value
        ? '发现新版本 ' + latest.version + ' · ' + (latest.notes || '').slice(0, 350)
        : '已是最新版本'
      if (available.value && (manual || automatic.value)) {
        useToastStore().show('Mov. ' + latest.version + ' 已可下载', 'info', {
          duration: 9000, action: { label: '打开官网', handler: download },
        })
      }
    } catch {
      available.value = false
      if (manual || status.value) status.value = '暂时无法获取版本信息，请稍后重试'
    } finally { busy.value = false }
  }
  return { automatic, busy, status, available, check, download }
})
