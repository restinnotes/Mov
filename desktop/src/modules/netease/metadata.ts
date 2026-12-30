import { tr } from '../../i18n/translate.ts'

export interface NeteaseTrackLike {
  id?: string | null
  album?: string | null
  coverUrl?: string | null
  source?: string | null
  fee?: number | null
  syncPayload?: Record<string, unknown> | null
}

export interface NeteaseAccessTag {
  kind: 'vip' | 'paid'
  badge: string
  label: string
  description: string
}

export interface NeteaseArtistRef {
  id: number
  name: string
}

export interface NeteaseAlbumRef {
  id: number
  name: string
  coverUrl: string
}

export interface NeteaseTrackMetadata {
  album: NeteaseAlbumRef | null
  artists: NeteaseArtistRef[]
  fee: number | null
}

const METADATA_CACHE_LIMIT = 200
const metadataCache = new Map<number, NeteaseTrackMetadata>()
const inflightRequests = new Map<number, Promise<NeteaseTrackMetadata>>()

function cacheSet(songId: number, value: NeteaseTrackMetadata) {
  if (metadataCache.has(songId)) metadataCache.delete(songId)
  metadataCache.set(songId, value)
  if (metadataCache.size > METADATA_CACHE_LIMIT) {
    const oldest = metadataCache.keys().next().value
    if (oldest !== undefined) metadataCache.delete(oldest)
  }
}

export function clearNeteaseTrackMetadataCache() {
  metadataCache.clear()
  inflightRequests.clear()
}

function displayNeteaseAlbumName(album: string): string {
  if (album.startsWith('Bilibili|') || album === 'Bilibili') return 'Bilibili'
  if (album.startsWith('Netease')) return album.replace(/^Netease/, '').trim() || album
  return album.trim()
}

function normalizeCoverUrl(value: unknown): string {
  if (typeof value !== 'string') return ''
  const trimmed = value.trim()
  if (!trimmed) return ''
  if (trimmed.startsWith('http://')) return `https://${trimmed.slice('http://'.length)}`
  return trimmed
}

function parsePositiveId(value: unknown): number | null {
  if (typeof value === 'number') {
    return Number.isSafeInteger(value) && value > 0 ? value : null
  }
  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!/^\d+$/.test(trimmed)) return null
    const num = Number(trimmed)
    return Number.isSafeInteger(num) && num > 0 ? num : null
  }
  return null
}

function isBasicNeteaseSource(track?: NeteaseTrackLike | null): boolean {
  if (!track) return false
  const src = (track.source || '').toLowerCase()
  const id = (track.id || '').toLowerCase()
  const albumPrefix = (track.album || '').split('|')[0].trim().toLowerCase()
  return src === 'netease' || id.startsWith('netease:') || albumPrefix === 'netease'
}

/**
 * 判断曲目是否为可导航到网易云专辑/歌手的网易云来源。
 * 兼容标准 `netease:<id>`、syncPayload 元数据、以及带网易云封面/专辑前缀的曲目。
 */
export function isNeteaseTrack(track?: NeteaseTrackLike | null): boolean {
  if (!track) return false
  if (isBasicNeteaseSource(track)) return true
  const payload = track.syncPayload
  if (payload && typeof payload === 'object') {
    const channelId = String(payload.channelId ?? '').trim().toLowerCase()
    if (channelId === 'netease') return true
    if (channelId && channelId !== 'netease') return false
  }
  const cover = (track.coverUrl || '').toLowerCase()
  if (cover.includes('music.126.net') && extractNeteaseSongId(track) !== null) {
    return true
  }
  return false
}

/**
 * 提取网易云单曲的数字 ID。
 */
export function extractNeteaseSongId(track?: NeteaseTrackLike | null): number | null {
  if (!track) return null
  const rawId = (track.id || '').trim()
  if (rawId.toLowerCase().startsWith('netease:')) {
    const parsed = parsePositiveId(rawId.slice('netease:'.length))
    if (parsed !== null) return parsed
  }
  const payload = track.syncPayload
  if (payload && typeof payload === 'object') {
    const channelId = String(payload.channelId ?? '').trim().toLowerCase()
    const isExplicitlyOther = Boolean(channelId) && channelId !== 'netease'
    if (!isExplicitlyOther) {
      const fromAudioId = parsePositiveId(payload.audioId)
      if (fromAudioId !== null) return fromAudioId
      const fromId = parsePositiveId(payload.id)
      if (fromId !== null && (channelId === 'netease' || isBasicNeteaseSource(track))) {
        return fromId
      }
      const fromMatched = parsePositiveId(payload.matchedSongId)
      if (fromMatched !== null && (channelId === 'netease' || isBasicNeteaseSource(track))) {
        return fromMatched
      }
    }
  }
  return null
}

export function extractKnownNeteaseAlbum(track?: NeteaseTrackLike | null): NeteaseAlbumRef | null {
  if (!track || !isNeteaseTrack(track)) return null
  const payload = track.syncPayload
  const albumId = parsePositiveId(payload?.albumId ?? payload?.album_id)
  if (albumId === null) return null
  return {
    id: albumId,
    name: displayNeteaseAlbumName(track.album || ''),
    coverUrl: track.coverUrl || '',
  }
}

function parseNonNegativeInt(value: unknown): number | null {
  if (typeof value === 'number') {
    return Number.isSafeInteger(value) && value >= 0 ? value : null
  }
  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!/^\d+$/.test(trimmed)) return null
    const num = Number(trimmed)
    return Number.isSafeInteger(num) && num >= 0 ? num : null
  }
  return null
}

/**
 * 解析网易云原始 JSON 的 privileges 数组为 songId -> fee 映射。
 */
export function parseNeteasePrivilegeFeeMap(root: any): Map<number, number> {
  const map = new Map<number, number>()
  const list = Array.isArray(root?.privileges) ? root.privileges : []
  for (const item of list) {
    const id = parsePositiveId(item?.id)
    const fee = parseNonNegativeInt(item?.fee)
    if (id !== null && fee !== null) map.set(id, fee)
  }
  return map
}

/**
 * 从网易云歌曲 JSON 对象解析 fee 字段（1 = VIP 歌曲，4 = 付费专辑，0/8 = 免费或可听标准音质）。
 */
export function parseNeteaseSongFee(song: any, privilegeFee?: number | null): number | null {
  const candidates = [
    parseNonNegativeInt(song?.fee),
    parseNonNegativeInt(song?.privilege?.fee),
    parseNonNegativeInt(privilegeFee),
  ].filter((v): v is number => v !== null)
  return candidates.find(v => v === 1 || v === 4) ?? candidates[0] ?? null
}

export function extractKnownNeteaseFee(track?: NeteaseTrackLike | null): number | null {
  if (!track) return null
  const direct = parseNonNegativeInt(track.fee)
  const payload = track.syncPayload
  const fromPayload = payload && typeof payload === 'object'
    ? parseNonNegativeInt(payload.neteaseFee ?? payload.fee)
    : null
  const candidates = [direct, fromPayload].filter((v): v is number => v !== null)
  return candidates.find(v => v === 1 || v === 4) ?? candidates[0] ?? null
}

export function resolveNeteaseAccessTag(
  input?: number | NeteaseTrackLike | null,
): NeteaseAccessTag | null {
  const fee = typeof input === 'number'
    ? parseNonNegativeInt(input)
    : extractKnownNeteaseFee(input)
  if (fee === 1) {
    return {
      kind: 'vip',
      badge: 'VIP',
      label: tr('netease.vip_label', 'NetEase VIP track'),
      description: tr('netease.vip_desc', 'NetEase VIP track — non-members may only hear a preview or cannot play in full'),
    }
  }
  if (fee === 4) {
    return {
      kind: 'paid',
      badge: tr('netease.paid_badge', 'Paid'),
      label: tr('netease.paid_label', 'NetEase paid album track'),
      description: tr('netease.paid_desc', 'Paid NetEase album track — requires album purchase for full playback'),
    }
  }
  return null
}

export function extractKnownNeteaseArtists(track?: NeteaseTrackLike | null): NeteaseArtistRef[] {
  if (!track || !isNeteaseTrack(track)) return []
  const payload = track.syncPayload
  const rawList = payload?.neteaseArtists ?? payload?.artistsMeta ?? payload?.artists_meta
  if (!Array.isArray(rawList)) return []
  const seen = new Set<number>()
  const out: NeteaseArtistRef[] = []
  for (const item of rawList) {
    if (!item || typeof item !== 'object') continue
    const id = parsePositiveId((item as Record<string, unknown>).id)
    const name = String((item as Record<string, unknown>).name ?? '').trim()
    if (id === null || !name || seen.has(id)) continue
    seen.add(id)
    out.push({ id, name })
  }
  return out
}

export function parseNeteaseSongDetailMetadata(
  detail: any,
  fallbackAlbumName = '',
  fallbackCoverUrl = '',
): NeteaseTrackMetadata {
  const song = detail?.songs?.[0]
  if (!song || typeof song !== 'object') {
    return { album: null, artists: [], fee: null }
  }

  const rawAlbum = song.al || song.album
  const albumId = parsePositiveId(rawAlbum?.id)
  const album: NeteaseAlbumRef | null = albumId !== null
    ? {
        id: albumId,
        name: String(rawAlbum?.name ?? '').trim() || displayNeteaseAlbumName(fallbackAlbumName),
        coverUrl: normalizeCoverUrl(rawAlbum?.picUrl) || normalizeCoverUrl(fallbackCoverUrl),
      }
    : null

  const rawArtists = Array.isArray(song.ar)
    ? song.ar
    : Array.isArray(song.artists)
      ? song.artists
      : []
  const seen = new Set<number>()
  const artists: NeteaseArtistRef[] = []
  for (const a of rawArtists) {
    const id = parsePositiveId(a?.id)
    const name = String(a?.name ?? '').trim()
    if (id === null || !name || seen.has(id)) continue
    seen.add(id)
    artists.push({ id, name })
  }

  const privilegeFees = parseNeteasePrivilegeFeeMap(detail)
  const songId = parsePositiveId(song.id)
  const fee = parseNeteaseSongFee(song, songId !== null ? privilegeFees.get(songId) : null)

  return { album, artists, fee }
}

/**
 * 解析单曲的网易云专辑与歌手信息（优先使用已知 syncPayload 和内存缓存，缺失时调用 fetcher）。
 */
export async function resolveNeteaseTrackMetadataWithFetcher(
  track: NeteaseTrackLike | null | undefined,
  fetcher: (songId: number) => Promise<any>,
): Promise<NeteaseTrackMetadata> {
  if (!track || !isNeteaseTrack(track)) {
    return { album: null, artists: [], fee: null }
  }

  const knownAlbum = extractKnownNeteaseAlbum(track)
  const knownArtists = extractKnownNeteaseArtists(track)
  const knownFee = extractKnownNeteaseFee(track)
  const songId = extractNeteaseSongId(track)

  if (knownAlbum && knownArtists.length > 0) {
    return { album: knownAlbum, artists: knownArtists, fee: knownFee }
  }
  if (songId === null) {
    return { album: knownAlbum, artists: knownArtists, fee: knownFee }
  }

  const cached = metadataCache.get(songId)
  if (cached) {
    return {
      album: cached.album ?? knownAlbum,
      artists: cached.artists.length > 0 ? cached.artists : knownArtists,
      fee: cached.fee ?? knownFee,
    }
  }

  let pending = inflightRequests.get(songId)
  if (!pending) {
    pending = fetcher(songId)
      .then((detail) => {
        const parsed = parseNeteaseSongDetailMetadata(detail, track.album || '', track.coverUrl || '')
        const merged: NeteaseTrackMetadata = {
          album: parsed.album ?? knownAlbum,
          artists: parsed.artists.length > 0 ? parsed.artists : knownArtists,
          fee: parsed.fee ?? knownFee,
        }
        if (merged.album || merged.artists.length > 0 || merged.fee !== null) {
          cacheSet(songId, merged)
        }
        return merged
      })
      .finally(() => {
        inflightRequests.delete(songId)
      })
    inflightRequests.set(songId, pending)
  }

  return pending
}
