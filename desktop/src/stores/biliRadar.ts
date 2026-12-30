import { invoke } from '@tauri-apps/api/core'
import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { tr } from '@/i18n/translate'
import {
  BiliRadarSession,
  extractRadarSeedBvids,
  rankRadarVideos,
  type RadarHistorySignal,
} from '@/modules/classical/biliRadar'
import { AUTH_CHANGED_EVENT, useAuthStore } from './auth'
import { useHistoryStore } from './history'
import type { BiliMusicUpdateItem } from './movWorkspace'

function isDemoStubActive(): boolean {
  return import.meta.env.VITE_MOV_DEMO_STUB === 'true' ||
    (import.meta.env.DEV && typeof window !== 'undefined' &&
      new URLSearchParams(window.location.search).get('demoStub') === '1')
}

export const useBiliRadarStore = defineStore('biliRadar', () => {
  const auth = useAuthStore()
  const history = useHistoryStore()
  const items = ref<BiliMusicUpdateItem[]>([])
  const loading = ref(false)
  const expired = ref(false)
  const failed = ref(false)
  const attempted = ref(false)
  const message = ref('')
  let session = new BiliRadarSession()
  let verifiedAccount = false
  let seedCursor = 0

  function resetState() {
    session = new BiliRadarSession()
    verifiedAccount = false
    seedCursor = 0
    items.value = []
    loading.value = false
    expired.value = false
    failed.value = false
    attempted.value = false
    message.value = ''
  }

  watch(() => [auth.bilibili.loggedIn, auth.bilibili.nickname], () => {
    if (isDemoStubActive()) return
    resetState()
  }, { flush: 'sync' })

  if (typeof window !== 'undefined') {
    window.addEventListener(AUTH_CHANGED_EVENT, (event: Event) => {
      if ((event as CustomEvent)?.detail?.platform === 'bilibili') {
        resetState()
      }
    })
  }

  function historySignals(): RadarHistorySignal[] {
    return history.entries.map(entry => {
      const payloadBvid = (entry.track.syncPayload as Record<string, unknown> | undefined)?.bvid
      return {
        bvid: typeof payloadBvid === 'string' && payloadBvid
          ? payloadBvid
          : (entry.track.id.startsWith('bilibili:') ? entry.track.id.slice(9) : undefined),
        title: entry.track.title,
        artist: entry.track.artist,
        album: entry.track.album,
      }
    })
  }

  function nextSeeds(signals: RadarHistorySignal[]): string[] {
    const all = extractRadarSeedBvids(signals, 16)
    if (!all.length) return []
    const picked: string[] = []
    for (let i = 0; i < Math.min(2, all.length); i++) {
      picked.push(all[(seedCursor + i) % all.length])
    }
    seedCursor = (seedCursor + picked.length) % all.length
    return picked
  }

  async function ensureLoaded() {
    if (isDemoStubActive()) return
    if (!auth.bilibili.loggedIn || loading.value || expired.value || attempted.value || items.value.length > 0) {
      return
    }
    await refresh()
  }

  async function refresh() {
    if (import.meta.env.DEV || import.meta.env.VITE_MOV_DEMO_STUB === 'true') {
      if (isDemoStubActive()) {
        const { rotateDesktopDemoRadar } = await import('@/demo/movDemoStub')
        await rotateDesktopDemoRadar()
        return
      }
    }
    if (!auth.bilibili.loggedIn || loading.value) return
    const current = session
    loading.value = true
    attempted.value = true
    expired.value = false
    failed.value = false
    message.value = ''
    const signals = historySignals()
    const seeds = nextSeeds(signals)
    let pageCalls = 0
    try {
      const batch = await current.scan(async page => {
        if (current !== session) throw new Error('Bilibili account changed')
        const verifyAccount = !verifiedAccount && pageCalls === 0
        const seedBvids = pageCalls === 0 ? seeds : []
        pageCalls += 1
        const res = await invoke<BiliMusicUpdateItem[]>('get_bili_classical_radar', {
          page,
          verifyAccount,
          seedBvids,
        })
        if (verifyAccount) verifiedAccount = true
        return res
      })
      if (current !== session) return
      const ranked = rankRadarVideos(batch, signals)
      if (ranked.length) items.value = ranked
      else message.value = tr('radar.empty_batch', 'No new classical videos found in this batch. Try refreshing.')
    } catch (error) {
      if (current !== session) return
      const text = String(error || '')
      if (text.includes('BILI_RADAR_LOGIN_REQUIRED') || text.includes('BILI_LOGIN_REQUIRED')) {
        verifiedAccount = false
        expired.value = true
        items.value = []
        message.value = tr('radar.login_expired', 'Bilibili sign-in expired or inactive. Sign in again to refresh recommendations.')
      } else {
        failed.value = true
        message.value = tr('radar.load_failed', 'Failed to load recommendations. Please retry or check your Bilibili login.')
      }
    } finally {
      if (current === session) loading.value = false
    }
  }

  return { items, loading, expired, failed, attempted, message, refresh, ensureLoaded }
})
