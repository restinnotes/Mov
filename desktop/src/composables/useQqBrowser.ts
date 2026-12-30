import { computed, ref, watch, type Ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import type { SearchResult } from '@/stores/search'
import type { QqEntitlementStatus, SearchEntitlements } from '@/modules/search/entitlement'
import { sortItemsByPlayability } from '@/modules/search/aggregateRanking'

export const qqKinds = ['song', 'album', 'singer', 'playlist', 'mine'] as const
export interface QqCollection {
  key: string
  numeric: string
  title: string
  artist: string
  cover_url: string
  count: number
  year: string
  kind?: 'album' | 'playlist' | 'singer' | 'mine'
}

export function useQqBrowser(tab: Ref<string>, query: Ref<string>) {
  const kind = ref<typeof qqKinds[number]>('song')
  const albums = ref<QqCollection[]>([])
  const rawTracks = ref<SearchResult[]>([])
  const qqEntitlement = ref<QqEntitlementStatus>('unknown')
  const selected = ref<QqCollection | null>(null)
  const parentSinger = ref<QqCollection | null>(null)
  const singerTab = ref<'songs' | 'albums'>('songs')
  const singerAlbums = ref<QqCollection[]>([])
  const loading = ref(false)
  const signingIn = ref(false)
  const error = ref('')
  const more = ref(false)
  const enabled = computed(() => tab.value === 'qq')
  const isViewingSinger = computed(() => selected.value?.kind === 'singer')
  const tracks = computed<SearchResult[]>(() => {
    if (selected.value || kind.value !== 'song') return rawTracks.value
    return sortItemsByPlayability(rawTracks.value, { qq: qqEntitlement.value, netease: 'unknown' })
  })
  let version = 0
  let page = 0
  let suppressNextReset = false

  async function refreshQqEntitlement(force = false) {
    try {
      const res = await invoke<SearchEntitlements>('get_search_entitlements', { force, sources: ['qq'] })
      if (res && typeof res.qq === 'string') {
        qqEntitlement.value = res.qq
      }
    } catch {
      qqEntitlement.value = 'unknown'
    }
  }

  async function load() {
    const detail = selected.value
    const q = detail?.key ?? query.value.trim()
    if (!enabled.value || (!q && kind.value !== 'mine')) return
    const request = ++version
    error.value = ''
    loading.value = true
    try {
      let name: string
      let targetPage: number
      if (detail) {
        const detailKind = detail.kind ?? (kind.value === 'album' ? 'album' : kind.value === 'singer' ? 'singer' : 'playlist')
        if (detailKind === 'singer') {
          name = singerTab.value === 'albums' ? 'singerAlbums' : 'singerSongs'
          targetPage = page + 1
        } else {
          name = detailKind === 'album' ? 'albumTracks' : 'playlistTracks'
          targetPage = 1
        }
      } else {
        name = kind.value
        targetPage = page + 1
      }
      const data = await invoke<{ items: Array<SearchResult | QqCollection>; more: boolean }>('qq_browse', {
        kind: name,
        query: q,
        page: targetPage,
      })
      if (request !== version) return
      if (detail) {
        const detailKind = detail.kind ?? (kind.value === 'album' ? 'album' : kind.value === 'singer' ? 'singer' : 'playlist')
        if (detailKind === 'singer') {
          if (singerTab.value === 'albums') {
            const seen = new Set(singerAlbums.value.map(a => a.key))
            const before = singerAlbums.value.length
            for (const item of data.items as QqCollection[]) {
              if (!seen.has(item.key)) {
                seen.add(item.key)
                singerAlbums.value.push({ ...item, kind: 'album' })
              }
            }
            page++
            more.value = data.more && singerAlbums.value.length > before
          } else {
            const seen = new Set(rawTracks.value.map(t => t.id))
            const before = rawTracks.value.length
            for (const item of data.items as SearchResult[]) {
              if (!seen.has(item.id)) {
                seen.add(item.id)
                rawTracks.value.push(item)
              }
            }
            page++
            more.value = data.more && rawTracks.value.length > before
          }
          return
        }
        rawTracks.value = data.items as SearchResult[]
        more.value = false
        return
      }
      const before = rawTracks.value.length + albums.value.length
      const ids = new Set(rawTracks.value.map(t => t.id))
      const mids = new Set(albums.value.map(a => a.key))
      const numeric = new Set(albums.value.map(a => a.numeric))
      for (const item of data.items) {
        if ('key' in item) {
          if (mids.has(item.key) || (item.numeric && item.numeric !== '0' && numeric.has(item.numeric))) continue
          mids.add(item.key)
          numeric.add(item.numeric)
          albums.value.push({ ...item, kind: item.kind ?? (kind.value === 'song' ? undefined : kind.value) })
        } else if (!ids.has(item.id)) {
          ids.add(item.id)
          rawTracks.value.push(item)
        }
      }
      page++
      more.value = data.more && rawTracks.value.length + albums.value.length > before
    } catch (e) {
      if (request === version) error.value = String(e).includes('qq_expired') ? 'expired' : 'error'
    } finally {
      if (request === version) loading.value = false
    }
  }

  function open(item: QqCollection | null) {
    version++
    if (item === null && parentSinger.value && selected.value?.kind !== 'singer') {
      // Back from singer's album -> return to singer view
      const backSinger = parentSinger.value
      parentSinger.value = null
      selected.value = backSinger
      rawTracks.value = []
      singerAlbums.value = []
      page = 0
      more.value = false
      error.value = ''
      loading.value = false
      void load()
      return
    }
    if (item && selected.value?.kind === 'singer' && item.kind === 'album') {
      parentSinger.value = selected.value
    } else if (item === null) {
      parentSinger.value = null
    }
    selected.value = item
    rawTracks.value = []
    singerAlbums.value = []
    if (item?.kind === 'singer') {
      singerTab.value = 'songs'
    }
    page = 0
    more.value = false
    error.value = ''
    loading.value = false
    if (item) void load()
  }

  function setSingerTab(nextTab: 'songs' | 'albums') {
    if (singerTab.value === nextTab) return
    singerTab.value = nextTab
    version++
    rawTracks.value = []
    singerAlbums.value = []
    page = 0
    more.value = false
    error.value = ''
    if (selected.value?.kind === 'singer') void load()
  }

  function openSinger(mid: string, name: string) {
    const cleanMid = mid.trim()
    if (!cleanMid) return
    suppressNextReset = true
    parentSinger.value = null
    kind.value = 'singer'
    const item: QqCollection = {
      key: cleanMid,
      numeric: '',
      title: name || cleanMid,
      artist: '',
      cover_url: `https://y.gtimg.cn/music/photo_new/T001R300x300M000${cleanMid}.jpg`,
      count: 0,
      year: '',
      kind: 'singer',
    }
    open(item)
  }

  async function signIn() {
    if (signingIn.value) return
    signingIn.value = true
    const request = version
    try {
      await invoke<string>('login_qq')
      void refreshQqEntitlement(true)
      if (!enabled.value || (request !== version && kind.value !== 'mine')) return
      open(null)
      albums.value = []
      page = 0
      more.value = false
      await load()
    } catch (e) {
      if (request === version && !String(e).includes('QQ login cancelled')) error.value = 'invalid'
    } finally {
      signingIn.value = false
    }
  }

  watch([enabled, kind, () => kind.value === 'mine' ? '' : query.value.trim()], (_, __, cleanup) => {
    if (suppressNextReset && enabled.value && selected.value?.kind === 'singer') {
      suppressNextReset = false
      void load()
      return
    }
    suppressNextReset = false
    parentSinger.value = null
    open(null)
    albums.value = []
    page = 0
    more.value = false
    if (!enabled.value) return
    void refreshQqEntitlement(false)
    const timer = setTimeout(load, 240)
    cleanup(() => clearTimeout(timer))
  }, { immediate: true })

  return {
    kind,
    albums,
    tracks,
    selected,
    isViewingSinger,
    singerTab,
    singerAlbums,
    loading,
    error,
    more,
    open,
    openSinger,
    setSingerTab,
    load,
    signingIn,
    signIn,
  }
}
