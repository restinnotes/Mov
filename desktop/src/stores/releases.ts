import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { openUrl } from '@tauri-apps/plugin-opener'
import { useToastStore } from './toast'
import { t } from '@/i18n'

const OFFICIAL_DOWNLOAD_ORIGINS = [
  'https://mov.restinnotes.me/',
  'https://mov-download.pages.dev/',
] as const

interface Manifest {
  current: string
  latest: { build: number; version: string; notes: string; url?: string }
  siteUrl?: string
}

export const useReleasesStore = defineStore('releases', () => {
  const automatic = ref(localStorage.getItem('mov:updates') !== 'off')
  const busy = ref(false)
  const status = ref('')
  const available = ref(false)
  const downloadUrl = ref<string>(OFFICIAL_DOWNLOAD_ORIGINS[0])
  watch(automatic, enabled => localStorage.setItem('mov:updates', enabled ? 'on' : 'off'))

  async function download() {
    try { await openUrl(downloadUrl.value) }
    catch { useToastStore().error(t('releases.open_failed')) }
  }

  async function check(manual = false) {
    if (busy.value || (!manual && (!automatic.value ||
      Date.now() - Number(localStorage.getItem('mov:last-check')) < 86400000))) return
    busy.value = true
    try {
      const { current, latest, siteUrl } = await invoke<Manifest>('mov_check_update')
      if (!latest || !Number.isSafeInteger(latest.build) || !/^\d{12}$/.test(String(latest.build)) ||
        typeof latest.version !== 'string' || !/^\d{12}$/.test(current)) throw Error()
      if (siteUrl && OFFICIAL_DOWNLOAD_ORIGINS.includes(siteUrl as (typeof OFFICIAL_DOWNLOAD_ORIGINS)[number])) {
        downloadUrl.value = siteUrl
      }
      localStorage.setItem('mov:last-check', String(Date.now()))
      available.value = latest.build > Number(current)
      status.value = available.value
        ? t('releases.new_version', { version: latest.version, notes: (latest.notes || '').slice(0, 350) })
        : t('releases.up_to_date')
      if (available.value && (manual || automatic.value)) {
        useToastStore().show(t('releases.download_toast', { version: latest.version }), 'info', {
          duration: 9000, action: { label: t('releases.open_website'), handler: download },
        })
      }
    } catch {
      if (manual) status.value = t('releases.check_failed')
    } finally { busy.value = false }
  }
  return { automatic, busy, status, available, check, download }
})
