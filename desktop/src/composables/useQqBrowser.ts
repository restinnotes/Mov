import { computed, ref, watch, type Ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import type { SearchResult } from '@/stores/search'

export const qqKinds = ['song', 'album', 'playlist', 'mine'] as const
interface Collection {
  key: string
  numeric: string
  title: string
  artist: string
  cover_url: string
  count: number
  year: string
}

export function useQqBrowser(tab: Ref<string>, query: Ref<string>) {
  const kind = ref<typeof qqKinds[number]>('song')
  const albums = ref<Collection[]>([])
  const tracks = ref<SearchResult[]>([])
  const selected = ref<Collection | null>(null)
  const loading = ref(false)
  const signingIn = ref(false)
  const error = ref('')
  const more = ref(false)
  const enabled = computed(() => tab.value === 'qq')
  let version = 0
  let page = 0

  async function load() {
    const detail = selected.value
    const q = detail?.key ?? query.value.trim()
    if (!enabled.value || (!q && kind.value !== 'mine')) return
    const request = ++version
    error.value = ''
    loading.value = true
    try {
      const name = detail ? kind.value === 'album' ? 'albumTracks' : 'playlistTracks' : kind.value
      const data = await invoke<{ items: Array<SearchResult | Collection>; more: boolean }>('qq_browse', {
        kind: name, query: q, page: detail ? 1 : page + 1,
      })
      if (request !== version) return
      if (detail) {
        tracks.value = data.items as SearchResult[]
        return
      }
      const before = tracks.value.length + albums.value.length
      const ids = new Set(tracks.value.map(t => t.id))
      const mids = new Set(albums.value.map(a => a.key))
      const numeric = new Set(albums.value.map(a => a.numeric))
      for (const item of data.items) {
        if ('key' in item) {
          if (mids.has(item.key) || (item.numeric && item.numeric !== '0' && numeric.has(item.numeric))) continue
          mids.add(item.key)
          numeric.add(item.numeric)
          albums.value.push(item)
        } else if (!ids.has(item.id)) {
          ids.add(item.id)
          tracks.value.push(item)
        }
      }
      page++
      more.value = data.more && tracks.value.length + albums.value.length > before
    } catch (e) {
      if (request === version) error.value = String(e).includes('qq_expired') ? 'expired' : 'error'
    } finally {
      if (request === version) loading.value = false
    }
  }

  function open(album: Collection | null) {
    version++
    selected.value = album
    tracks.value = []
    error.value = ''
    loading.value = false
    if (album) void load()
  }

  async function signIn() {
    if (signingIn.value) return
    signingIn.value = true
    const request = version
    try {
      await invoke<string>('login_qq')
      if (!enabled.value || (request !== version && kind.value !== 'mine')) return
      // A different account may have signed in. Discard the previous account's rows.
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
    open(null)
    albums.value = []
    page = 0
    more.value = false
    if (!enabled.value) return
    const timer = setTimeout(load, 240)
    cleanup(() => clearTimeout(timer))
  }, { immediate: true })

  return { kind, albums, tracks, selected, loading, error, more, open, load, signingIn, signIn }
}
