import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { TrackInfo } from './player'
import { extractTrackCid, trackPlaybackIdentityKey } from '@/modules/playback/biliParts'

export interface PlayedEntry {
  track: TrackInfo
  playedAt: number
  resumePositionMs?: number
}

export interface HistoryDeletion {
  track: TrackInfo
  deletedAt: number
}

interface BackendHistoryEntry {
  track?: Record<string, unknown>
  playedAt?: number
  played_at?: number
  resumePositionMs?: number
  resume_position_ms?: number
}

interface BackendHistoryDeletion {
  songId?: string | number
  album?: string
  mediaUri?: string | null
  deletedAt?: number
  deleted_at?: number
}

const STORAGE_KEY = 'neri:play-history'
const DELETIONS_STORAGE_KEY = 'neri:play-history-deletions'
const MAX_ENTRIES = 1000
const MAX_DELETIONS = 2000
export const HISTORY_CHANGED_EVENT = 'mov:history-changed'

function normalizeTrack(raw: any): TrackInfo {
  return {
    id: String(raw?.id ?? ''),
    title: String(raw?.title ?? ''),
    artist: String(raw?.artist ?? ''),
    album: String(raw?.album ?? ''),
    durationMs: Number(raw?.durationMs ?? raw?.duration_ms ?? 0),
    coverUrl: String(raw?.coverUrl ?? raw?.cover_url ?? ''),
    audioUrl: String(raw?.audioUrl ?? raw?.audio_url ?? raw?.url ?? ''),
    source: raw?.source,
    addedAt: Number(raw?.addedAt ?? raw?.added_at ?? 0),
    syncPayload: raw?.syncPayload ?? raw?.sync_payload,
    playlistKey: raw?.playlistKey ?? raw?.playlist_key,
  }
}

function inferSource(track: TrackInfo): string {
  if (track.source) return track.source
  if (track.id.startsWith('netease:')) return 'netease'
  if (track.id.startsWith('qq:')) return 'qq'
  if (track.id.startsWith('bilibili:')) return 'bilibili'
  if (track.id.startsWith('youtube:')) return 'youtube'
  return 'local'
}

async function stableSyncId(value: string): Promise<string> {
  if (!globalThis.crypto?.subtle) return value
  const digest = await globalThis.crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode(value),
  )
  const signed = new DataView(digest).getBigInt64(0)
  return String(signed === 0n ? 1n : signed)
}

async function syncIdentity(track: TrackInfo): Promise<{ songId: string; album: string; mediaUri: string }> {
  const source = inferSource(track)
  const payload = track.syncPayload
  const preservedId = String(payload?.id ?? '').trim()
  if (preservedId && preservedId !== '0' &&
      (typeof payload?.id === 'string' || Number.isSafeInteger(payload?.id))) {
    return {
      songId: preservedId,
      album: String(payload?.album ?? '').trim() || track.album,
      mediaUri: String(payload?.mediaUri ?? payload?.media_uri ?? '').trim(),
    }
  }
  const rawId = track.id.replace(`${source}:`, '')

  if (source === 'netease') {
    return { songId: rawId, album: track.album, mediaUri: '' }
  }
  if (source === 'qq') {
    return {
      songId: await stableSyncId(`qq|${rawId}|`),
      album: track.album,
      mediaUri: '',
    }
  }
  if (source === 'bilibili') {
    const cid = extractTrackCid(track) ?? ''
    return {
      songId: await stableSyncId(`bilibili|${rawId}|${cid}`),
      album: track.album,
      mediaUri: '',
    }
  }
  if (source === 'youtube') {
    return {
      songId: await stableSyncId(rawId),
      album: track.album,
      mediaUri: `ytmusic://video/${encodeURIComponent(rawId)}`,
    }
  }
  return { songId: rawId, album: track.album, mediaUri: '' }
}

function toBackendTrack(track: TrackInfo) {
  const cid = inferSource(track) === 'bilibili' ? extractTrackCid(track) : null
  return {
    id: track.id,
    title: track.title,
    artist: track.artist,
    album: track.album,
    duration_ms: Math.max(0, Math.round(track.durationMs || 0)),
    source: inferSource(track),
    url: track.audioUrl || '',
    cover_url: track.coverUrl || null,
    added_at: Math.max(0, Math.round(track.addedAt || 0)),
    sync_payload: cid ? { ...track.syncPayload, subAudioId: String(cid) } : track.syncPayload ?? null,
    playlist_key: track.playlistKey ?? null,
  }
}

function emitHistoryChanged(type: 'record' | 'progress' | 'remove' | 'clear' | 'sync') {
  if (typeof window === 'undefined') return
  window.dispatchEvent(new CustomEvent(HISTORY_CHANGED_EVENT, {
    detail: { type, at: Date.now() },
  }))
}

export const useHistoryStore = defineStore('history', () => {
  const entries = ref<PlayedEntry[]>([])
  const deletions = ref<HistoryDeletion[]>([])
  let mutationVersion = 0

  function save() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(entries.value))
      localStorage.setItem(DELETIONS_STORAGE_KEY, JSON.stringify(deletions.value))
    } catch {
      // 存储失败忽略
    }
  }

  function load() {
    try {
      const rawEntries = localStorage.getItem(STORAGE_KEY)
      const rawDeletions = localStorage.getItem(DELETIONS_STORAGE_KEY)
      const parsedEntries = rawEntries ? JSON.parse(rawEntries) : []
      const parsedDeletions = rawDeletions ? JSON.parse(rawDeletions) : []
      entries.value = Array.isArray(parsedEntries)
        ? parsedEntries
          .map((entry: any) => ({
            track: normalizeTrack(entry?.track),
            playedAt: Number(entry?.playedAt ?? entry?.played_at ?? 0),
            resumePositionMs: Math.max(0, Math.round(Number(entry?.resumePositionMs ?? entry?.resume_position_ms ?? 0) || 0)),
          }))
          .filter((entry: PlayedEntry) => entry.track.id && entry.playedAt > 0)
          .slice(0, MAX_ENTRIES)
        : []
      deletions.value = Array.isArray(parsedDeletions)
        ? parsedDeletions
          .map((deletion: any) => ({
            track: normalizeTrack(deletion?.track),
            deletedAt: Number(deletion?.deletedAt ?? deletion?.deleted_at ?? 0),
          }))
          .filter((deletion: HistoryDeletion) => deletion.track.id && deletion.deletedAt > 0)
          .slice(0, MAX_DELETIONS)
        : []
    } catch {
      entries.value = []
      deletions.value = []
    }
  }

  function record(track: TrackInfo, resumePositionMs?: number) {
    const key = trackPlaybackIdentityKey(track)
    const idx = entries.value.findIndex(entry => trackPlaybackIdentityKey(entry.track) === key)
    const prevEntry = idx >= 0 ? entries.value[idx] : undefined
    const prevResume = Math.max(0, Math.round(prevEntry?.resumePositionMs ?? 0))
    const mergedTrack = !track.coverUrl && prevEntry?.track.coverUrl
      ? { ...track, coverUrl: prevEntry.track.coverUrl }
      : track
    if (idx >= 0) entries.value.splice(idx, 1)
    deletions.value = deletions.value.filter(deletion => trackPlaybackIdentityKey(deletion.track) !== key)
    const nextResume = resumePositionMs !== undefined
      ? Math.max(0, Math.round(resumePositionMs))
      : prevResume
    entries.value.unshift({ track: mergedTrack, playedAt: Date.now(), resumePositionMs: nextResume })
    if (entries.value.length > MAX_ENTRIES) entries.value = entries.value.slice(0, MAX_ENTRIES)
    mutationVersion += 1
    save()
    emitHistoryChanged('record')
  }

  function patchTrackCover(track: TrackInfo, coverUrl: string) {
    const trimmed = coverUrl.trim()
    if (!trimmed) return
    const key = trackPlaybackIdentityKey(track)
    let changed = false
    entries.value = entries.value.map(entry => {
      if (trackPlaybackIdentityKey(entry.track) === key && !entry.track.coverUrl) {
        changed = true
        return { ...entry, track: { ...entry.track, coverUrl: trimmed } }
      }
      return entry
    })
    if (changed) save()
  }

  function getResumePosition(track: TrackInfo | null | undefined): number {
    if (!track) return 0
    const key = trackPlaybackIdentityKey(track)
    const hit = entries.value.find(entry => trackPlaybackIdentityKey(entry.track) === key)
    return Math.max(0, Math.round(hit?.resumePositionMs ?? 0))
  }

  function updateResumePosition(
    track: TrackInfo | null | undefined,
    positionMs: number,
    options?: { emitSync?: boolean; periodic?: boolean },
  ) {
    if (!track || !track.id) return
    const normalizedPos = Math.max(0, Math.round(positionMs))
    const key = trackPlaybackIdentityKey(track)
    const idx = entries.value.findIndex(entry => trackPlaybackIdentityKey(entry.track) === key)
    const existing = idx >= 0 ? entries.value[idx] : null
    if (!existing && (normalizedPos === 0 || deletions.value.some(d => trackPlaybackIdentityKey(d.track) === key))) return
    const prevPos = Math.max(0, Math.round(existing?.resumePositionMs ?? 0))
    if (existing && Math.abs(prevPos - normalizedPos) < 1500 && !(normalizedPos === 0 && prevPos > 0)) {
      return
    }
    const now = Date.now()
    const nextEntry: PlayedEntry = {
      track: existing ? { ...existing.track, ...track } : track,
      playedAt: Math.max(existing?.playedAt ?? 0, now),
      resumePositionMs: normalizedPos,
    }
    if (idx >= 0) entries.value.splice(idx, 1)
    entries.value.unshift(nextEntry)
    if (entries.value.length > MAX_ENTRIES) entries.value = entries.value.slice(0, MAX_ENTRIES)
    mutationVersion += 1
    save()
    if (options?.emitSync !== false) {
      emitHistoryChanged(options?.periodic ? 'progress' : 'record')
    }
  }

  function removeMatching(matches: (track: TrackInfo) => boolean) {
    const removed = entries.value.filter(e => matches(e.track))
    if (!removed.length) return
    const deletedAt = Date.now()
    const keys = new Set(removed.map(e => trackPlaybackIdentityKey(e.track)))
    entries.value = entries.value.filter(e => !matches(e.track))
    deletions.value = [
      ...removed.map(({ track }) => ({ track, deletedAt })),
      ...deletions.value.filter(e => !keys.has(trackPlaybackIdentityKey(e.track))),
    ].slice(0, MAX_DELETIONS)
    mutationVersion += 1
    save()
    emitHistoryChanged('remove')
  }

  function remove(trackId: string, trackKey?: string) {
    removeMatching(track => trackKey
      ? trackPlaybackIdentityKey(track) === trackKey
      : track.id === trackId)
  }

  function removeTracks(tracks: TrackInfo[]) {
    if (!tracks.length) return
    const targetKeys = new Set(tracks.map(track => trackPlaybackIdentityKey(track)).filter(Boolean))
    if (!targetKeys.size) return
    removeMatching(track => targetKeys.has(trackPlaybackIdentityKey(track)))
  }

  function clear() {
    if (entries.value.length === 0) return
    const deletedAt = Date.now()
    const current = entries.value.map(entry => ({ track: entry.track, deletedAt }))
    const currentIds = new Set(current.map(deletion => trackPlaybackIdentityKey(deletion.track)))
    deletions.value = [...current, ...deletions.value.filter(deletion => !currentIds.has(trackPlaybackIdentityKey(deletion.track)))]
      .slice(0, MAX_DELETIONS)
    entries.value = []
    mutationVersion += 1
    save()
    emitHistoryChanged('clear')
  }

  function getSyncSnapshot() {
    return {
      mutationVersion,
      entries: entries.value.map(entry => ({
        track: toBackendTrack(entry.track),
        playedAt: entry.playedAt,
        resumePositionMs: Math.max(0, Math.round(entry.resumePositionMs ?? 0)),
      })),
      deletions: deletions.value.map(deletion => ({
        track: toBackendTrack(deletion.track),
        deletedAt: deletion.deletedAt,
      })),
    }
  }

  async function applySyncPayload(payload: any, expectedMutationVersion?: number): Promise<boolean> {
    if (!payload || typeof payload !== 'object') return false
    if (expectedMutationVersion !== undefined && mutationVersion !== expectedMutationVersion) {
      return false
    }
    const previousEntries = entries.value.map(entry => entry.track)
    const previousDeletions = deletions.value.map(deletion => deletion.track)
    const rawEntries: BackendHistoryEntry[] = Array.isArray(payload.entries) ? payload.entries : []
    const rawDeletions: BackendHistoryDeletion[] = Array.isArray(payload.deletions) ? payload.deletions : []
    const candidates = [...previousEntries, ...previousDeletions]
    // Build once per payload. Keep the original candidate order for legacy partial keys.
    const byId = new Map<string, { track: TrackInfo; album: string; channelAlbum: string; mediaUri: string }[]>()
    if (rawDeletions.length) {
      for (const track of candidates) {
        const { songId, album, mediaUri } = await syncIdentity(track)
        const source = inferSource(track)
        const channelAlbum = source === 'youtube' ? 'youtube_music' : source
        if (!byId.has(songId)) byId.set(songId, [])
        byId.get(songId)!.push({ track, album, channelAlbum, mediaUri })
      }
    }
    if (expectedMutationVersion !== undefined && mutationVersion !== expectedMutationVersion) {
      return false
    }
    const resolvedByKey = new Map<string, HistoryDeletion>()

    for (const rawDeletion of rawDeletions) {
      const deletedAt = Number(rawDeletion.deletedAt ?? rawDeletion.deleted_at ?? 0)
      if (deletedAt <= 0) continue
      const candidate = byId.get(String(rawDeletion.songId ?? ''))?.find(c =>
        (!rawDeletion.album || c.album === rawDeletion.album || c.channelAlbum === rawDeletion.album) &&
        (!rawDeletion.mediaUri || c.mediaUri === rawDeletion.mediaUri))?.track
      if (candidate && candidate.id) {
        const key = trackPlaybackIdentityKey(candidate)
        const existing = resolvedByKey.get(key)
        if (!existing || deletedAt > existing.deletedAt) {
          resolvedByKey.set(key, { track: candidate, deletedAt })
        }
      }
    }
    const resolvedDeletions = Array.from(resolvedByKey.values())

    const nextEntries: PlayedEntry[] = rawEntries
      .map(entry => ({
        track: normalizeTrack(entry.track),
        playedAt: Number(entry.playedAt ?? entry.played_at ?? 0),
        resumePositionMs: Math.max(
          0,
          Math.round(Number(entry.resumePositionMs ?? entry.resume_position_ms ?? 0) || 0),
        ),
      }))
      .filter(entry => entry.track.id && entry.track.title.trim().length > 0 && entry.playedAt > 0)
      .sort((left, right) => right.playedAt - left.playedAt)

    entries.value = nextEntries.slice(0, MAX_ENTRIES)
    deletions.value = resolvedDeletions
      .sort((left, right) => right.deletedAt - left.deletedAt)
      .slice(0, MAX_DELETIONS)
    save()
    emitHistoryChanged('sync')
    return true
  }

  load()

  return {
    entries,
    deletions,
    record,
    patchTrackCover,
    getResumePosition,
    updateResumePosition,
    remove,
    removeTracks,
    clear,
    getSyncSnapshot,
    applySyncPayload,
  }
})
