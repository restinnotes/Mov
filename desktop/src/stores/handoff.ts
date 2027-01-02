import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { invoke } from '@tauri-apps/api/core'
import { normalizeTrack, usePlayerStore, type TrackInfo } from './player'
import { useHistoryStore } from './history'
import { useSyncStore } from './sync'
import { trackPlaybackIdentityKey } from '@/modules/playback/biliParts'
import {
  deriveDeterministicTrackCoverUrl,
  estimatePlayback,
  extractHandoffTrackCoverUrl,
  type Checkpoint,
} from '@/modules/playback/handoff'

function isDemoStubActive(): boolean {
  const env = (import.meta as { env?: Record<string, unknown> }).env
  return env?.VITE_MOV_DEMO_STUB === 'true' ||
    (Boolean(env?.DEV) && typeof window !== 'undefined' &&
      new URLSearchParams(window.location.search).get('demoStub') === '1')
}

interface Remote extends Checkpoint {
  deviceId: string
  device: string
  sessionId: string
  track: TrackInfo
}

interface Result {
  serverTime: number
  accepted?: boolean
  playback?: Remote | null
}

export const useHandoffStore = defineStore('handoff', () => {
  const player = usePlayerStore()
  const history = useHistoryStore()
  const sync = useSyncStore()
  const account = computed(() => sync.webdav.autoSync && sync.webdav.handoff && sync.isMovCloudConnected &&
    sync.webdav.vault !== 'locked' && sync.webdav.vault !== 'pending'
    ? sync.webdav.username : '')
  const deviceId = localStorage.getItem('mov:device') || crypto.randomUUID()
  localStorage.setItem('mov:device', deviceId)
  const remote = ref<Remote | null>(null)
  const now = ref(Date.now())
  let offset = 0
  let lastRead = 0
  let readVersion = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  let retry: ReturnType<typeof setTimeout> | undefined
  let ticker: ReturnType<typeof setInterval> | undefined
  let session: {
    id: string
    key: string
    startedAt: number
    sequence: number
    claimed: boolean
    lost: boolean
    failed?: boolean
    ended?: boolean
  } | undefined
  const key = () => player.currentTrack ? trackPlaybackIdentityKey(player.currentTrack) : ''
  const estimate = computed(() => remote.value &&
    estimatePlayback(remote.value, remote.value.track.durationMs, now.value + offset))

  function show(value: Remote | null) {
    clearInterval(ticker)
    now.value = Date.now()
    remote.value = value
    if (estimate.value?.live) {
      ticker = setInterval(() => {
        now.value = Date.now()
        const expired = !estimate.value?.live
        if (expired) clearInterval(ticker)
        if (document.hasFocus() && (expired || Date.now() - lastRead >= 60000)) void refresh(expired)
      }, 1000)
    }
  }

  function setDemoRemote(value: Remote | null) {
    if (!isDemoStubActive()) return
    offset = 0
    show(value)
  }

  function enrichRemoteTrackCover(rawTrack: TrackInfo): TrackInfo {
    const normalized = normalizeTrack(rawTrack)
    if (normalized.coverUrl) return normalized
    const targetKey = trackPlaybackIdentityKey(normalized)
    const queueMatch = (player.queue || []).find(t =>
      (trackPlaybackIdentityKey(t) === targetKey || t.id === normalized.id) && t.coverUrl,
    )
    if (queueMatch?.coverUrl) return { ...normalized, coverUrl: queueMatch.coverUrl }
    const historyMatch = (history.entries || []).find(entry =>
      (trackPlaybackIdentityKey(entry.track) === targetKey || entry.track.id === normalized.id)
      && entry.track.coverUrl,
    )
    if (historyMatch?.track.coverUrl) return { ...normalized, coverUrl: historyMatch.track.coverUrl }
    const deterministic = deriveDeterministicTrackCoverUrl(normalized)
    return deterministic ? { ...normalized, coverUrl: deterministic } : normalized
  }

  async function refresh(force = false) {
    if (isDemoStubActive()) return
    if (!account.value || (!force && Date.now() - lastRead < 15000)) return
    const version = ++readVersion
    lastRead = Date.now()
    try {
      const result = await invoke<Result>('mov_playback', { account: account.value })
      if (version !== readVersion) return
      offset = result.serverTime - Date.now()
      const item = result.playback
      show(item && item.deviceId !== deviceId && item.status !== 'ended'
        ? { ...item, track: enrichRemoteTrackCover(item.track) } : null)
    } catch { if (version === readVersion) show(null) }
  }

  async function send(status: Checkpoint['status'], isRetry = false) {
    const s = session
    const track = player.currentTrack
    if (!account.value || !s || s.lost || !track || key() !== s.key || (s.ended && status !== 'ended')) return
    clearTimeout(retry)
    retry = undefined
    const sequence = ++s.sequence
    const update = {
      device: 'desktop', deviceId, sessionId: s.id, startedAt: s.startedAt,
      claim: !s.claimed, sequence, status, speed: player.playbackSpeed,
      positionMs: status === 'ended' ? 0 : Math.max(0, Math.round(player.currentRenderedPosition())),
    }
    try {
      const coverUrl = extractHandoffTrackCoverUrl(track)
      const result = await invoke<Result>('mov_playback', {
        account: account.value, update,
        track: {
          id: track.id, title: track.title, artist: track.artist, album: track.album,
          duration_ms: Math.round(player.durationMs || track.durationMs || 0),
          source: track.source || track.id.split(':')[0], url: '',
          cover_url: coverUrl || null,
          sync_payload: track.syncPayload,
        },
      })
      if (session !== s || s.sequence !== sequence) return
      offset = result.serverTime - Date.now()
      if (result.accepted) {
        s.failed = false
        s.claimed = true
        ++readVersion
        show(null)
      } else {
        s.lost = true
        void refresh(true)
      }
    } catch {
      if (session === s && sequence === s.sequence) {
        s.failed = true
        if (!isRetry) retry = setTimeout(() => void send(status, true), 30000)
      }
    }
  }

  function schedule(delay: number) {
    clearTimeout(timer)
    clearTimeout(retry)
    timer = setTimeout(function publish() {
      if (!session || session.ended || session.lost || session.key !== key()) return
      void send(player.isPlaying ? 'playing' : 'paused')
      if (player.isPlaying) timer = setTimeout(publish, 60000)
    }, delay)
  }

  function reset() {
    session = undefined
    clearTimeout(timer)
    clearTimeout(retry)
  }

  function start() {
    reset()
    if (!account.value || !player.currentTrack || !/^(netease|qq|youtube|bilibili):/.test(player.currentTrack.id)) return
    session = { key: key(), id: crypto.randomUUID(), startedAt: Date.now() + offset, sequence: 0, claimed: false, lost: false }
    schedule(3000)
  }

  function ended() {
    if (session) session.ended = true
    void send('ended')
    clearTimeout(timer)
  }

  function online() {
    if (session?.ended && session.failed) void send('ended')
    else if (session?.failed && !session.lost && !session.ended) schedule(0)
    else void refresh(true)
  }

  function focus() { void refresh() }

  function connect() {
    const stopAccount = watch(account, () => {
      reset()
      ++readVersion
      offset = lastRead = 0
      show(null)
      void refresh(true)
      if (player.isPlaying) start()
    }, { immediate: true })
    let lastPlaying = player.isPlaying
    const stopState = watch([key, () => player.isPlaying, () => player.isLoadingAudio], () => {
      const playing = player.isPlaying
      if (player.isLoadingAudio) return
      const resumedFromPause = playing && !lastPlaying
      lastPlaying = playing
      if (
        session?.key !== key()
        || (session?.ended && playing)
        || (session?.lost && resumedFromPause)
      ) {
        reset()
      }
      if (session?.ended) return
      if (!session && playing) start()
      else if (session) schedule(0)
    })
    const stopSeek = watch(() => player.lastSeekCommand.seq, () => {
      if (session && !session.ended && !player.isLoadingAudio) schedule(2000)
    })
    const stopSpeed = watch(() => player.playbackSpeed, () => {
      if (session && player.isPlaying) schedule(0)
    })
    window.addEventListener('focus', focus)
    window.addEventListener('online', online)
    window.addEventListener('mov:ended', ended)
    return () => {
      stopAccount()
      stopState()
      stopSeek()
      stopSpeed()
      reset()
      ++readVersion
      show(null)
      window.removeEventListener('focus', focus)
      window.removeEventListener('online', online)
      window.removeEventListener('mov:ended', ended)
    }
  }

  let demoPlayTicker: ReturnType<typeof setInterval> | undefined

  async function takeOver() {
    const selected = remote.value
    if (!selected) return
    if (isDemoStubActive()) {
      const resumeMs = estimate.value?.resumeMs ?? Math.max(0, selected.positionMs - 3000)
      show(null)
      player.currentTrack = selected.track
      player.hasPlaybackSession = true
      player.durationMs = selected.track.durationMs || 1_800_000
      player.positionMs = resumeMs
      player.interpolatedPositionMs = resumeMs
      player.isPlaying = true
      clearInterval(demoPlayTicker)
      demoPlayTicker = setInterval(() => {
        if (player.isPlaying) {
          const next = Math.min(player.durationMs, player.positionMs + 1000)
          player.positionMs = next
          player.interpolatedPositionMs = next
        }
      }, 1000)
      return
    }
    await refresh(true)
    if (!remote.value || remote.value.sessionId !== selected.sessionId || !estimate.value) return
    reset()
    player.playPreservingQueue(remote.value.track, estimate.value.resumeMs)
  }

  async function flush() {
    clearTimeout(timer)
    if (session && !session.ended) await Promise.race([send('paused'), new Promise(resolve => setTimeout(resolve, 1500))])
  }

  return { connect, remote, estimate, takeOver, flush, refresh, setDemoRemote }
})
