import { useAuthStore } from '@/stores/auth'
import { useAccountBindingStore } from '@/stores/accountBinding'
import { useBiliRadarStore } from '@/stores/biliRadar'
import { useHandoffStore } from '@/stores/handoff'
import { useHistoryStore } from '@/stores/history'
import { useMovWorkspaceStore, type BiliMusicUpdateItem } from '@/stores/movWorkspace'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useSyncStore } from '@/stores/sync'
import {
  usePlaybackStatsStore,
  type StatsPeriod,
  type StatsSummary,
  type TrackStat,
} from '@/stores/playbackStats'
import { useRecommendStore } from '@/stores/recommend'
import { useSettingsStore } from '@/stores/settings'
import { applyMetadataLanguage, localizeEntityName } from '@/modules/classical/metadataLanguage'
import { applyTheme } from '@/utils/theme'

interface StubVideo {
  bvid: string
  aid: number
  cid: number
  uploaderMid: number
  uploaderName: string
  durationSec: number
  pubdate: number
  title: string
  coverUrl: string
}

interface StubData {
  demoAccountMid: number
  feedVideos: StubVideo[]
  radarBatches: StubVideo[][]
  handoff: {
    device: string
    deviceId: string
    sessionId: string
    positionMs: number
    status: 'playing' | 'paused' | 'ended'
    speed: number
    track: {
      id: string
      title: string
      rawTitle: string
      artist: string
      album: string
      durationMs: number
      coverUrl: string
      source: string
      bvid: string
      aid: number
      cid: number
    }
  }
  statsTracks: Array<{
    key: string
    name: string
    artist: string
    composer?: string
    performer?: string
    work?: string
    coverUrl: string
    durationMs: number
    listenTimeMs?: number
    playCount?: number
    recentDaysAgo: number
  }>
  playlists: Array<{
    id: number
    name: string
    subtitle: string
    coverUrl: string
    totalCount?: number
    items?: Array<{
      id: string
      title: string
      artist: string
      album: string
      source: string
      bvid?: string
      aid?: number
      cid?: number
      durationMs: number
      coverUrl: string
    }>
    bvids: string[]
  }>
  mixedQueue?: Array<{
    id: string
    title: string
    artist: string
    album: string
    source: string
    bvid?: string
    aid?: number
    cid?: number
    durationMs: number
    coverUrl: string
  }>
  richStats?: {
    tracks: Array<{
      identityKey: string
      id: number
      albumId: number
      name: string
      artist: string
      album: string
      coverUrl: string
      durationMs: number
      totalListenMs: number
      playCount: number
      firstPlayedAt: number
      lastPlayedAt: number
      source: string
    }>
    buckets: Array<{
      dayStartAt: number
      identityKey: string
      id: number
      albumId: number
      name: string
      artist: string
      album: string
      coverUrl: string
      durationMs: number
      totalListenMs: number
      playCount: number
      firstPlayedAt: number
      lastPlayedAt: number
    }>
  }
}

/**
 * Pure local zero-login classical demo stub for Windows frontend previews.
 * Disabled in all production builds unless VITE_MOV_DEMO_STUB === 'true'.
 */
export function isDesktopDemoStub(): boolean {
  if (import.meta.env.VITE_MOV_DEMO_STUB === 'true') return true
  if (import.meta.env.DEV && typeof window !== 'undefined') {
    return new URLSearchParams(window.location.search).get('demoStub') === '1'
  }
  return false
}

export function isDesktopDemoOnboarding(): boolean {
  if (!isDesktopDemoStub()) return false
  if (typeof window !== 'undefined') {
    return new URLSearchParams(window.location.search).get('demoOnboarding') === '1'
  }
  return false
}

let cachedStub: StubData | null = null
let radarBatchIdx = 0

async function loadStubData(): Promise<StubData> {
  if (cachedStub) return cachedStub
  // Demo fixtures live outside the checkout and are optional for normal builds.
  const [load] = Object.values(import.meta.glob<StubData>(
    '../../../tools/demo-stub/stub_data.json', { import: 'default' },
  ))
  if (!load) throw new Error('Demo mode requires tools/demo-stub/stub_data.json')
  cachedStub = await load()
  return cachedStub
}

function mapVideo(v: StubVideo): BiliMusicUpdateItem {
  return {
    bvid: v.bvid,
    aid: v.aid,
    title: v.title,
    author: v.uploaderName,
    authorMid: v.uploaderMid,
    authorAvatar: '',
    cover: v.coverUrl,
    durationMs: v.durationSec * 1000,
    pubdate: v.pubdate,
    partitionName: '古典音乐',
  }
}

export async function rotateDesktopDemoRadar(): Promise<void> {
  if (!isDesktopDemoStub()) return
  const data = await loadStubData()
  if (!data.radarBatches.length) return
  radarBatchIdx = (radarBatchIdx + 1) % data.radarBatches.length
  const radar = useBiliRadarStore()
  radar.items = data.radarBatches[radarBatchIdx].map(mapVideo)
  radar.loading = false
  radar.expired = false
  radar.failed = false
  radar.attempted = true
  radar.message = ''
}

function localizeArtistCredit(artist: string): string {
  return artist
    .split(/(\s*·\s*|\s*\/\s*)/)
    .map(part => (/^\s*[·/]\s*$/.test(part) ? part : localizeEntityName(part.trim(), 'zh')))
    .join('')
}

function localizeTitleZh(title: string, composer?: string, performer?: string): string {
  return applyMetadataLanguage(
    {
      headline: title,
      catalogue: null,
      performer: performer ?? null,
      recordingDate: null,
      movementNote: null,
      rawTitle: title,
      level: 'TITLE',
      composer: composer ?? null,
      note: null,
    },
    'zh',
  ).headline
}

export async function applyDesktopDemoStub(): Promise<void> {
  if (!isDesktopDemoStub()) return
  const data = await loadStubData()
  const now = Date.now()

  const settings = useSettingsStore()
  settings.darkMode = 'dark'
  settings.classicalMetadataLanguage = 'zh'
  applyTheme('dark', false)

  // Apply curated demo AI review entries in memory only (never touches production localStorage)
  try {
    const [loadReview] = Object.values(import.meta.glob(
      '../../../tools/demo-stub/assets/demo_stub_review.json', { import: 'default' },
    ))
    if (loadReview) {
      const { useClassicalCatalogStore } = await import('@/stores/classicalCatalog')
      const catalog = useClassicalCatalogStore()
      catalog.setDemoReviewEntries(await loadReview() as Parameters<typeof catalog.setDemoReviewEntries>[0])
    }
  } catch { /* optional demo fixture */ }

  const auth = useAuthStore()
  auth.bilibili = { loggedIn: true, nickname: '古典乐迷', avatarUrl: null }
  auth.netease = { loggedIn: false, nickname: null, avatarUrl: null }
  auth.youtube = { loggedIn: false, nickname: null, avatarUrl: null }

  const sync = useSyncStore()
  sync.webdav = {
    configured: true,
    serverUrl: 'https://mov-cloud-sync.restinnotes.workers.dev',
    username: 'mov_demo',
    basePath: 'dav',
    autoSync: true,
    lastSyncTime: now - 120_000,
    handoff: true,
    authMode: 'e2ee-v2',
    vault: 'on',
  }

  const accountBinding = useAccountBindingStore()
  accountBinding.applyDemoState({
    account: 'mov_demo',
    keyId: 'demo000000000000000000000000000000000000000000000000000000000000',
    requireDeviceApproval: true,
    currentDeviceTrusted: true,
    canReadSecrets: true,
    deviceCount: 2,
    trustedDeviceCount: 1,
    providers: [
      { provider: 'bilibili', revision: 3, etag: '"demo-bili"', updatedAt: now - 300_000, updatedBy: 'demo-win', hasSealed: true },
      { provider: 'netease', revision: 2, etag: '"demo-netease"', updatedAt: now - 600_000, updatedBy: 'demo-win', hasSealed: true },
      { provider: 'qq', revision: 2, etag: '"demo-qq"', updatedAt: now - 900_000, updatedBy: 'demo-win', hasSealed: true },
      { provider: 'youtube', revision: 1, etag: '"demo-yt"', updatedAt: now - 1_200_000, updatedBy: 'demo-win', hasSealed: true },
    ],
    currentSessionId: 'demo-win-session',
    devices: [
      {
        id: 'demo-win-session',
        deviceName: 'Windows 电脑',
        platform: 'desktop',
        createdAt: now - 86_400_000 * 7,
        lastUsedAt: now - 60_000,
        isCurrent: true,
        credTrusted: true,
        pendingApproval: null,
      },
      {
        id: 'demo-android-session',
        deviceName: 'Mov. Android',
        platform: 'android',
        createdAt: now - 120_000,
        lastUsedAt: now - 30_000,
        isCurrent: false,
        credTrusted: false,
        pendingApproval: {
          verifyCode: '482917',
          publicKey: 'BA==' ,
          createdAt: now - 60_000,
          expiresAt: now + 540_000,
        },
      },
    ],
    hasLocalRecoveryCode: true,
    localKeyMatchesCloud: true,
    syncEnabled: true,
    providerToggles: { bilibili: true, netease: true, qq: true, youtube: true },
    localLoggedIn: { bilibili: true, netease: true, qq: true, youtube: true },
  })

  const ws = useMovWorkspaceStore()
  ws.showOnboardingModal = isDesktopDemoOnboarding()
  ws.feedItems = data.feedVideos.map(mapVideo)
  ws.feedLoading = false
  ws.feedExpired = false
  ws.feedError = null
  ws.railPlaylists = data.playlists.map(p => ({
    id: p.id,
    name: p.name,
    track_count: p.totalCount ?? p.items?.length ?? p.bvids.length,
    modified_at: Math.floor(now / 1000),
    cover_url: p.coverUrl,
  }))
  ws.recentBrowsed = data.playlists.slice(0, 4).map((p, idx) => ({
    key: `demo-pl:${p.id}`,
    title: p.name,
    coverUrl: p.coverUrl,
    subtitle: p.subtitle,
    route: { name: 'local-playlist', params: { id: p.id } },
    visitedAt: now - idx * 3600_000,
  }))

  const recommend = useRecommendStore()
  recommend.userPlaylists.bilibili = []

  const radar = useBiliRadarStore()
  radar.items = (data.radarBatches[0] || []).map(mapVideo)
  radar.loading = false
  radar.expired = false
  radar.failed = false
  radar.attempted = true
  radar.message = ''

  const richTracks = data.richStats?.tracks ?? []
  const richBuckets = data.richStats?.buckets ?? []

  const history = useHistoryStore()
  if (richTracks.length > 0) {
    history.entries = richTracks.slice(0, 200).map((t, idx) => ({
      track: {
        id: t.identityKey,
        title: t.name,
        artist: t.artist,
        album: t.album,
        durationMs: t.durationMs,
        coverUrl: t.coverUrl,
        audioUrl: '',
        source: t.source || 'bilibili',
      },
      playedAt: t.lastPlayedAt || (now - idx * 1800_000),
      resumePositionMs: idx === 0 ? 14 * 60_000 + 32_000 : 0,
    }))
  } else {
    history.entries = data.statsTracks.map((t, idx) => ({
      track: {
        id: `bilibili:${t.key}`,
        title: localizeTitleZh(t.name, t.composer, t.performer),
        artist: localizeArtistCredit(t.artist),
        album: `Bilibili|0|${t.key}|${t.name}`,
        durationMs: t.durationMs,
        coverUrl: t.coverUrl,
        audioUrl: '',
        source: 'bilibili',
        syncPayload: { bvid: t.key },
      },
      playedAt: now - (t.recentDaysAgo * 86_400_000 + idx * 1800_000),
      resumePositionMs: idx === 0 ? 14 * 60_000 + 32_000 : 0,
    }))
  }

  const stats = usePlaybackStatsStore()
  const makeSummary = (period: StatsPeriod, items: TrackStat[], customTrend?: Array<{ label: string; listenMs: number; playCount: number }>): StatsSummary => {
    const totalPlayCount = items.reduce((sum, item) => sum + item.playCount, 0)
    const totalListenMs = items.reduce((sum, item) => sum + item.totalListenMs, 0)
    return {
      period,
      totalPlayCount,
      totalListenMs,
      trackCount: items.length,
      items,
      trend: customTrend ?? [
        { label: '周一', listenMs: Math.round(totalListenMs * 0.12), playCount: Math.max(1, Math.round(totalPlayCount * 0.12)) },
        { label: '周二', listenMs: Math.round(totalListenMs * 0.15), playCount: Math.max(1, Math.round(totalPlayCount * 0.15)) },
        { label: '周三', listenMs: Math.round(totalListenMs * 0.11), playCount: Math.max(1, Math.round(totalPlayCount * 0.11)) },
        { label: '周四', listenMs: Math.round(totalListenMs * 0.18), playCount: Math.max(1, Math.round(totalPlayCount * 0.18)) },
        { label: '周五', listenMs: Math.round(totalListenMs * 0.16), playCount: Math.max(1, Math.round(totalPlayCount * 0.16)) },
        { label: '周六', listenMs: Math.round(totalListenMs * 0.14), playCount: Math.max(1, Math.round(totalPlayCount * 0.14)) },
        { label: '周日', listenMs: Math.round(totalListenMs * 0.14), playCount: Math.max(1, Math.round(totalPlayCount * 0.14)) },
      ],
    }
  }

  if (richTracks.length > 0) {
    const allItems: TrackStat[] = richTracks.map(t => ({
      identityKey: t.identityKey,
      id: t.identityKey,
      name: t.name,
      artist: t.artist,
      album: t.album,
      albumId: String(t.albumId || 0),
      coverUrl: t.coverUrl,
      mediaUri: '',
      durationMs: t.durationMs,
      totalListenMs: t.totalListenMs,
      playCount: t.playCount,
      lastPlayedAt: t.lastPlayedAt,
      firstPlayedAt: t.firstPlayedAt,
    }))
    const aggBuckets = (days: number): TrackStat[] => {
      const cutoff = now - days * 86_400_000
      const map = new Map<string, TrackStat>()
      for (const b of richBuckets) {
        if (b.dayStartAt < cutoff && b.lastPlayedAt < cutoff) continue
        const ex = map.get(b.identityKey)
        if (ex) {
          ex.totalListenMs += b.totalListenMs
          ex.playCount += b.playCount
          ex.lastPlayedAt = Math.max(ex.lastPlayedAt, b.lastPlayedAt)
        } else {
          map.set(b.identityKey, {
            identityKey: b.identityKey,
            id: b.identityKey,
            name: b.name,
            artist: b.artist,
            album: b.album,
            albumId: String(b.albumId || 0),
            coverUrl: b.coverUrl,
            mediaUri: '',
            durationMs: b.durationMs,
            totalListenMs: b.totalListenMs,
            playCount: b.playCount,
            lastPlayedAt: b.lastPlayedAt,
            firstPlayedAt: b.firstPlayedAt,
          })
        }
      }
      return Array.from(map.values()).sort((a, b) => b.totalListenMs - a.totalListenMs)
    }
    const dayItems = aggBuckets(1)
    const weekItems = aggBuckets(7)
    const monthItems = aggBuckets(30)
    const yearItems = aggBuckets(365)
    stats.summaries = {
      day: makeSummary('day', dayItems.length ? dayItems : allItems.slice(0, 8)),
      week: makeSummary('week', weekItems.length ? weekItems : allItems.slice(0, 35)),
      month: makeSummary('month', monthItems.length ? monthItems : allItems.slice(0, 120)),
      year: makeSummary('year', yearItems.length ? yearItems : allItems),
      all: makeSummary('all', allItems),
    }
  } else {
    const statItems: TrackStat[] = data.statsTracks.map((t, idx) => {
      const playedAt = now - (t.recentDaysAgo * 86_400_000 + idx * 1800_000)
      const localizedName = localizeTitleZh(t.name, t.composer, t.performer)
      const localizedArtist = localizeArtistCredit(t.artist)
      return {
        identityKey: `bilibili:${t.key}`,
        id: `bilibili:${t.key}`,
        name: localizedName,
        artist: localizedArtist,
        album: `Bilibili|0|${t.key}|${t.name}`,
        albumId: '0',
        coverUrl: t.coverUrl,
        mediaUri: `bilibili:${t.key}:0`,
        durationMs: t.durationMs,
        totalListenMs: t.listenTimeMs ?? t.durationMs,
        playCount: t.playCount ?? 1,
        lastPlayedAt: playedAt,
        firstPlayedAt: playedAt - 3600_000,
      }
    })
    stats.summaries = {
      day: makeSummary('day', statItems.slice(0, 2)),
      week: makeSummary('week', statItems),
      month: makeSummary('month', statItems),
      year: makeSummary('year', statItems),
      all: makeSummary('all', statItems),
    }
  }
  stats.loading = false

  const handoff = useHandoffStore()
  const h = data.handoff
  handoff.setDemoRemote({
    device: h.device,
    deviceId: h.deviceId,
    sessionId: h.sessionId,
    status: h.status,
    speed: h.speed,
    positionMs: h.positionMs,
    updatedAt: now - 3000,
    track: {
      id: h.track.id,
      title: localizeTitleZh(h.track.rawTitle || h.track.title),
      artist: localizeArtistCredit(h.track.artist),
      album: h.track.album,
      durationMs: h.track.durationMs,
      coverUrl: h.track.coverUrl,
      audioUrl: '',
      source: 'bilibili',
      syncPayload: { bvid: h.track.bvid, avid: h.track.aid, cid: h.track.cid },
    },
  })

  if (typeof window !== 'undefined' && new URLSearchParams(window.location.search).get('demoHero') === '1') {
    const player = usePlayerStore()
    const rawQ = data.mixedQueue ?? data.playlists[0]?.items ?? []
    const queueTracks: TrackInfo[] = rawQ.map((it) => ({
      id: it.id,
      title: it.title,
      artist: it.artist,
      album: it.album,
      durationMs: it.durationMs,
      coverUrl: it.coverUrl,
      audioUrl: '',
      source: it.source,
      syncPayload: it.bvid ? { bvid: it.bvid, avid: it.aid ?? 0, cid: it.cid ?? 0 } : undefined,
    }))
    if (queueTracks.length > 0) {
      player.queue = queueTracks
      player.queueIndex = 0
      player.currentTrack = queueTracks[0]
      player.hasPlaybackSession = true
      player.durationMs = queueTracks[0].durationMs || 228000
      player.positionMs = 42_000
      player.interpolatedPositionMs = 42_000
      player.isPlaying = true
      ws.listenOpen = true
      setInterval(() => {
        if (player.isPlaying) {
          const next = Math.min(player.durationMs, player.positionMs + 1000)
          player.positionMs = next
          player.interpolatedPositionMs = next
        }
      }, 1000)
    }
  }
}
