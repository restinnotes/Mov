<script setup lang="ts">
import { useTrackDownload } from '@/stores/trackDownload'
import { computed, onBeforeUnmount, onDeactivated, ref, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import { useBiliPartsActivation } from '@/composables/useBiliPartsActivation'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import BiliPartsDialog from '@/components/BiliPartsDialog.vue'
import { createContextMenuItem, type ContextMenuActionItem } from '@/utils/contextMenu'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useToastStore } from '@/stores/toast'
import { externalVideoLabel, hasExternalVideo, openExternalVideo } from '@/modules/sourceInspector/openOriginal'
import {
  buildBiliPartTracks, extractTrackBvid, extractTrackCid, type BiliVideoPageItem,
} from '@/modules/playback/biliParts'

const { t } = useI18n()
const props = defineProps<{ playSingle?: (track: TrackInfo, parts?: TrackInfo[]) => void }>()
const ws = useMovWorkspaceStore()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const toast = useToastStore()
const menu = ref({ open: false, x: 0, y: 0 })
const target = shallowRef<TrackInfo>()
const showParts = ref(false)
const selectAll = ref(false)
const { pending, prepare, resolve, cancel: cancelParts } = useBiliPartsActivation()
let expanded: TrackInfo[] = []

function cancel() {
  cancelParts()
  menu.value.open = false
}
onBeforeUnmount(cancel)
onDeactivated(() => { cancel(); showParts.value = false })

function play(track: TrackInfo) {
  cancel()
  player.playSearchResult(track)
}

async function activate(track: TrackInfo, save = false) {
  cancel()
  if (save) {
    ws.openSaveDialog(track)
    return
  }
  const bvid = extractTrackBvid(track)
  if (bvid && !extractTrackCid(track)) {
    const intent = player.claimManualPlaybackIntent()
    const pages = await resolve(bvid)
    if (!pages) return
    if (!player.isManualPlaybackIntentCurrent(intent)) return
    if (pages.length > 1) {
      target.value = track
      expanded = buildBiliPartTracks(bvid, track, pages)
      selectAll.value = false
      showParts.value = true
      return
    }
    if (pages.length === 1 && !extractTrackCid(track)) {
      const part = buildBiliPartTracks(bvid, track, pages)[0]
      track = { ...track, album: part.album, syncPayload: { ...track.syncPayload, ...part.syncPayload } }
    }
  }
  if (props.playSingle) props.playSingle(track)
  else play(track)
}

function openMenu(e: MouseEvent, track: TrackInfo) {
  cancel()
  target.value = track
  menu.value = { open: true, x: e.clientX, y: e.clientY }
}
const items = computed(() => {
  const track = target.value
  if (!track) return []
  const entries = [
    createContextMenuItem(t('mov.action_play_now'), { id: 'play', icon: 'play_arrow' }),
    createContextMenuItem(t('mov.action_play_next'), { id: 'next', icon: 'queue_play_next' }),
    createContextMenuItem(t('mov.action_add_queue_end'), { id: 'end', icon: 'queue_music' }),
    createContextMenuItem(t('mov.action_save_playlist'), { id: 'save', icon: 'playlist_add' }),
    ...trackDownload.menuItems(track),
  ]
  if (hasExternalVideo(track)) entries.push(
    createContextMenuItem(externalVideoLabel(track), { id: 'external', icon: 'open_in_new' }),
  )
  return entries
})
function choose(item: ContextMenuActionItem) {
  menu.value.open = false
  const track = target.value
  if (!track) return
  switch (item.id) {
    case 'download':
      void trackDownload.activate(track)
      break
    case 'play': play(track); break
    case 'end':
      toast.show(player.addTracksToQueueEnd([track]) ? t('mov.toast_added_queue_end') : t('mov.toast_already_in_queue'))
      break
    case 'next':
      player.addToQueueNext(track)
      toast.show(t('mov.toast_added_play_next'))
      break
    case 'save': void activate(track, true); break
    case 'external': void openExternalVideo(track); break
  }
}
function playPart(page: BiliVideoPageItem) {
  const part = expanded.find(track => extractTrackCid(track) === page.cid)
  if (part && props.playSingle) props.playSingle(part, expanded)
  else if (part) play(part)
}
function playAll() {
  if (expanded.length) void player.playAll(expanded, expanded[0].id, undefined, extractTrackCid(expanded[0]))
}
function saveParts(pages: BiliVideoPageItem[]) {
  const chosen = new Set(pages.map(p => p.cid))
  const parts = expanded.filter(track => chosen.has(extractTrackCid(track) ?? 0))
  if (parts.length) ws.openSaveDialog(parts)
}
defineExpose({ activate, openMenu, cancel, pending, prepare })
</script>

<template>
  <ContextMenu v-model:open="menu.open" :x="menu.x" :y="menu.y" :items="items" @click="choose" />
  <BiliPartsDialog v-model:open="showParts" :video="target" :initial-select-all="selectAll"
    @play-part="playPart" @play-all="playAll" @add-to-playlist="saveParts" />
</template>
