import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import {
  type PlaybackMarker,
  type PlaybackMarkerTrack,
  type ParsedTimestampMarker,
  markerImportIdentity,
  sortAndDeduplicateMarkers,
} from '@/modules/markers'

export const usePlaybackMarkersStore = defineStore('playbackMarkers', () => {
  const currentTrack = ref<PlaybackMarkerTrack | null>(null)
  const markers = ref<PlaybackMarker[]>([])
  const isLoading = ref(false)
  const isImportingComments = ref(false)
  let loadedTrackKey = ''

  const loaded = computed(() => loadedTrackKey === currentTrack.value?.trackKey)

  const positionMs = ref(0)
  const currentMarker = computed(() => {
    let active: PlaybackMarker | null = null
    for (const marker of markers.value) {
      if (marker.positionMs > positionMs.value) break
      active = marker
    }
    return active
  })

  function setPosition(position: number) {
    positionMs.value = Math.max(0, Math.round(position))
  }

  async function loadForTrack(track: PlaybackMarkerTrack | null) {
    currentTrack.value = track
    markers.value = []
    loadedTrackKey = ''
    if (!track) return
    isLoading.value = true
    try {
      markers.value = await invoke<PlaybackMarker[]>('get_playback_markers', {
        trackKey: track.trackKey,
        durationMs: track.durationMs,
      })
      loadedTrackKey = track.trackKey
    } catch {
      markers.value = []
    } finally {
      isLoading.value = false
    }
  }

  async function addMarker(positionMs: number, label: string | null = null) {
    const track = currentTrack.value
    if (!track) return null
    const now = Date.now()
    const marker: PlaybackMarker = {
      id: crypto.randomUUID(),
      trackKey: track.trackKey,
      positionMs: Math.round(positionMs),
      label: label?.trim() || null,
      source: 'USER',
      sourceRef: null,
      createdAt: now,
      updatedAt: now,
    }
    const saved = await invoke<boolean>('add_playback_marker', { marker, durationMs: track.durationMs })
    if (saved) markers.value = sortAndDeduplicateMarkers([...markers.value, marker], track.durationMs)
    return saved ? marker : null
  }

  async function updateMarker(marker: PlaybackMarker, patch: Partial<Pick<PlaybackMarker, 'positionMs' | 'label'>>) {
    const track = currentTrack.value
    if (!track || marker.trackKey !== track.trackKey) return false
    const next = { ...marker, ...patch, source: 'USER' as const, sourceRef: null, updatedAt: Date.now() }
    const saved = await invoke<boolean>('update_playback_marker', { marker: next, durationMs: track.durationMs })
    if (saved) markers.value = sortAndDeduplicateMarkers(markers.value.map(item => item.id === marker.id ? next : item), track.durationMs)
    return saved
  }

  async function deleteMarker(marker: PlaybackMarker) {
    const saved = await invoke<boolean>('delete_playback_marker', { trackKey: marker.trackKey, markerId: marker.id })
    if (saved) markers.value = markers.value.filter(item => item.id !== marker.id)
    return saved
  }

  async function replaceViewPointMarkers(nextMarkers: PlaybackMarker[]) {
    const track = currentTrack.value
    if (!track) return
    await invoke('replace_view_point_markers', {
      trackKey: track.trackKey,
      markers: nextMarkers,
      durationMs: track.durationMs,
    })
    markers.value = sortAndDeduplicateMarkers([
      ...markers.value.filter(marker => marker.source !== 'BILIBILI_VIEW_POINT'),
      ...nextMarkers,
    ], track.durationMs)
  }

  async function loadViewPointMarkers() {
    const track = currentTrack.value
    if (!track?.bvid || !track.cid) return
    const nextMarkers = await invoke<PlaybackMarker[]>('get_bilibili_view_point_markers', {
      bvid: track.bvid,
      cid: track.cid,
      trackKey: track.trackKey,
      durationMs: track.durationMs,
    })
    await replaceViewPointMarkers(nextMarkers)
  }

  async function importCommentMarkers(markersToImport: PlaybackMarker[]) {
    const track = currentTrack.value
    if (!track) return
    await invoke('add_imported_markers', { trackKey: track.trackKey, markers: markersToImport, durationMs: track.durationMs })
    const identities = new Set(markersToImport.map(markerImportIdentity))
    markers.value = sortAndDeduplicateMarkers([
      ...markers.value.filter(marker => !identities.has(markerImportIdentity(marker))),
      ...markersToImport,
    ], track.durationMs)
  }

  async function getCommentCandidates(): Promise<Array<{ rpid: string; message: string; markers: ParsedTimestampMarker[] }>> {
    const track = currentTrack.value
    if (!track?.avid) return []
    isImportingComments.value = true
    try {
      return await invoke('get_bilibili_marker_comment_candidates', {
        avid: track.avid,
        durationMs: track.durationMs,
      })
    } finally {
      isImportingComments.value = false
    }
  }

  return {
    currentTrack, markers, positionMs, isLoading, isImportingComments, currentMarker, loaded, loadedTrackKey,
    setPosition, loadForTrack, addMarker, updateMarker, deleteMarker, replaceViewPointMarkers,
    loadViewPointMarkers,
    importCommentMarkers, getCommentCandidates,
  }
})
