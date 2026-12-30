import { tr } from '../../i18n/translate.ts'

// Unified playlist link recognizer for Desktop (mirrors Android ExploreLinkRecognizer.kt).
// Extracts and classifies share URLs / share text for YouTube, YouTube Music, Bilibili, NetEase, and QQ Music.

export type PlaylistLinkTarget =
  | { kind: 'youtube-playlist'; playlistId: string; browseId: string }
  | { kind: 'netease-playlist'; id: string }
  | { kind: 'bili-favorite'; mediaId: string }
  | { kind: 'bili-video'; bvid: string }
  | { kind: 'qq-playlist'; id: string }

const HTTP_URL_RE = /https?:\/\/[^\s]+/i
const BVID_RE = /BV[0-9A-Za-z]{10}/
const BILI_MEDIA_LIST_RE = /\/medialist\/(?:detail|play)\/(?:ml)?(\d+)/i
const QQ_PLAYLIST_PATH_RE = /\/(?:playlist|playsquare)\/(\d+)/i

function extractHttpUrl(input: string): string | null {
  const trimmed = input.trim()
  if (!trimmed) return null
  const match = trimmed.match(HTTP_URL_RE)
  if (!match) return null
  return match[0].replace(/[。，,.）)】\]\}》>]+$/u, '') || null
}

function normalizeYouTubeBrowseId(playlistId: string): string {
  const trimmed = playlistId.trim()
  if (trimmed.startsWith('VL') || trimmed.startsWith('MP') || trimmed.startsWith('FE')) {
    return trimmed
  }
  return `VL${trimmed}`
}

export function recognizePlaylistLink(input: string): PlaylistLinkTarget | null {
  const rawUrl = extractHttpUrl(input)
  if (!rawUrl) return null
  let parsed: URL
  try {
    parsed = new URL(rawUrl)
  } catch {
    return null
  }
  const host = parsed.hostname.toLowerCase()

  // YouTube / YouTube Music playlist (handles both music.youtube.com/playlist?list=... and youtube.com/watch?v=...&list=...)
  if (host === 'youtu.be' || host.endsWith('youtube.com') || host.endsWith('youtube-nocookie.com')) {
    const listId = parsed.searchParams.get('list')?.trim()
    if (listId && /^[A-Za-z0-9_-]{2,}$/.test(listId)) {
      return {
        kind: 'youtube-playlist',
        playlistId: listId,
        browseId: normalizeYouTubeBrowseId(listId),
      }
    }
    return null
  }

  // NetEase Cloud Music playlist (supports both ?id=... and #/playlist?id=...)
  if (host.endsWith('music.163.com')) {
    const hash = parsed.hash || ''
    const hashPath = hash.split('?')[0].toLowerCase()
    const hashQuery = hash.includes('?') ? new URLSearchParams(hash.slice(hash.indexOf('?') + 1)) : null
    const pathLower = parsed.pathname.toLowerCase()
    const id = parsed.searchParams.get('id') || hashQuery?.get('id') || ''
    if (/^\d+$/.test(id) && (pathLower.includes('/playlist') || hashPath.includes('/playlist'))) {
      return { kind: 'netease-playlist', id }
    }
    return null
  }

  // Bilibili favorite folder or multi-part video
  if (host.endsWith('bilibili.com')) {
    const mediaMatch = parsed.pathname.match(BILI_MEDIA_LIST_RE)
    if (mediaMatch) {
      return { kind: 'bili-favorite', mediaId: mediaMatch[1] }
    }
    if (host === 'space.bilibili.com' && parsed.pathname.includes('/favlist')) {
      const fid = parsed.searchParams.get('fid')?.replace(/^ml/i, '') || ''
      if (/^\d+$/.test(fid)) {
        return { kind: 'bili-favorite', mediaId: fid }
      }
    }
    const bvidMatch = rawUrl.match(BVID_RE)
    if (bvidMatch) {
      return { kind: 'bili-video', bvid: bvidMatch[0] }
    }
    return null
  }

  // QQ Music playlist
  if (host.endsWith('y.qq.com') || host.endsWith('qq.com')) {
    const pathMatch = parsed.pathname.match(QQ_PLAYLIST_PATH_RE)
    const id = pathMatch?.[1] || parsed.searchParams.get('id') || parsed.searchParams.get('disstid') || ''
    if (/^\d+$/.test(id)) {
      return { kind: 'qq-playlist', id }
    }
  }

  return null
}

export function playlistLinkLabel(target: PlaylistLinkTarget): string {
  switch (target.kind) {
    case 'youtube-playlist': return tr('playlist_link.youtube_playlist', 'Public YouTube playlist')
    case 'netease-playlist': return tr('playlist_link.netease_playlist', 'NetEase playlist')
    case 'bili-favorite': return tr('playlist_link.bili_favorite', 'Bilibili collection')
    case 'bili-video': return tr('playlist_link.bili_video', 'Bilibili video / multi-part')
    case 'qq-playlist': return tr('playlist_link.qq_playlist', 'QQ Music playlist')
  }
}
