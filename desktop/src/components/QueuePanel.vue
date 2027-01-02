<script setup lang="ts">
import { useTrackDownload } from '@/stores/trackDownload'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { externalVideoLabel, hasExternalVideo, openExternalVideo } from '@/modules/sourceInspector/openOriginal'
import { storedPart } from '@/modules/sourceInspector/originalVideo'
import {
  isNeteaseTrack,
  openNeteaseTrackAlbum,
  openNeteaseTrackArtist,
} from '@/modules/netease/navigation'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { useMovWorkspaceStore } from '@/stores/movWorkspace'
import { useToastStore } from '@/stores/toast'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { classicalRecordingCredit, classicalRecordingRowText } from '@/modules/classical/presentation'
import { useI18n } from 'vue-i18n'
import BilibiliCoverImage from './BilibiliCoverImage.vue'
import BiliPartsDialog from './BiliPartsDialog.vue'
import MovIcon from './mov/MovIcon.vue'
import MovSourceMark from './mov/MovSourceMark.vue'
import NeteaseVipBadge from './mov/NeteaseVipBadge.vue'
import { resolveTrackSource } from '@/utils/trackSource'
import ContextMenu from '@/components/ui/ContextMenu.vue'
import {
  createContextMenuItem,
  createContextMenuSeparator,
  type ContextMenuActionItem,
  type ContextMenuItem,
  type ContextMenuPosition,
} from '@/utils/contextMenu'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'
import {
  buildBiliPartTracks,
  extractTrackBvid,
  extractTrackCid,
  groupConsecutiveBiliRuns,
  type BiliQueueRow,
  type BiliQueueRowGroupHeader,
  type BiliQueueRowSong,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import {
  computeQueueRangeReorderTargetIndex,
  hasSplitBiliGroupRuns,
} from '@/modules/playback/playbackQueue'
import { usePointerListReorder } from '@/composables/usePointerListReorder'
import { useResolvedDarkTheme } from '@/composables/useResolvedDarkTheme'

const props = defineProps<{
  /** 嵌入右栏时为 true：去掉抽屉定位/遮罩/关闭按钮，完全撑开透明嵌入 */
  embedded?: boolean
  /** 全屏窄窗且与章节并排显示时，进一步收敛工具栏与行内控件 */
  compactWithChapters?: boolean
}>()

const emit = defineEmits<{ close: [] }>()
const router = useRouter()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const ws = useMovWorkspaceStore()
const { isDark } = useResolvedDarkTheme()
const toast = useToastStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const queueListRef = ref<HTMLElement | null>(null)
const searchInputRef = ref<HTMLInputElement | null>(null)
const searchTriggerRef = ref<HTMLButtonElement | null>(null)
const clearCancelBtnRef = ref<HTMLButtonElement | null>(null)

const searching = ref(false)
const query = ref('')
const isFiltering = computed(() => query.value.trim().length > 0)
const canReorder = computed(() => !isFiltering.value && player.queue.length > 1)

const collapsedGroups = ref<Set<string>>(new Set())
const hiddenSearchGroups = ref<Set<string>>(new Set())
let knownGroupKeys = new Set<string>()
let lastAutoExpandedGroupKey: string | null = null

const clearConfirmOpen = ref(false)

const partsDialogOpen = ref(false)
const partsDialogVideo = ref<TrackInfo | null>(null)

function activeCollapsedSet(): Set<string> {
  return isFiltering.value ? hiddenSearchGroups.value : collapsedGroups.value
}

function isGroupCollapsed(groupKey: string): boolean {
  return activeCollapsedSet().has(groupKey)
}

function groupHasCurrent(header: BiliQueueRowGroupHeader): boolean {
  return player.queueIndex >= header.firstQueueIndex
    && player.queueIndex < header.firstQueueIndex + header.count
}

const DESKTOP_QUEUE_WINDOW_THRESHOLD = 8
const DESKTOP_QUEUE_WINDOW_BEFORE = 1
const DESKTOP_QUEUE_WINDOW_AFTER = 4

function visibleGroupItems(entry: { header: BiliQueueRowGroupHeader; items: BiliQueueRowSong[] }): BiliQueueRowSong[] {
  const items = entry.items
  // 搜索过滤中、短分组、或非当前播放分组均保持完整渲染；
  // 超长活跃多 P 分组在队列里只展示当前附近的相邻分 P，完整列表直接点抬头「全部分 P」。
  if (
    isFiltering.value
    || items.length <= DESKTOP_QUEUE_WINDOW_THRESHOLD
    || !groupHasCurrent(entry.header)
  ) {
    return items
  }
  const activeOffset = items.findIndex(r => r.queueIndex === player.queueIndex)
  const center = activeOffset >= 0 ? activeOffset : 0
  const windowSize = Math.min(items.length, DESKTOP_QUEUE_WINDOW_BEFORE + 1 + DESKTOP_QUEUE_WINDOW_AFTER)
  const maxStart = Math.max(0, items.length - windowSize)
  const start = Math.max(0, Math.min(center - DESKTOP_QUEUE_WINDOW_BEFORE, maxStart))
  return items.slice(start, start + windowSize)
}

function isGroupCollapsedCurrent(header: BiliQueueRowGroupHeader): boolean {
  return isGroupCollapsed(header.groupKey) && groupHasCurrent(header)
}

function expandGroupContaining(queueIndex: number) {
  if (queueIndex < 0) return
  const row = allRows.value.find(
    (r): r is BiliQueueRowSong => r.type === 'song' && r.queueIndex === queueIndex,
  )
  if (!row?.groupKey) return
  if (collapsedGroups.value.has(row.groupKey)) {
    const next = new Set(collapsedGroups.value)
    next.delete(row.groupKey)
    collapsedGroups.value = next
  }
  if (hiddenSearchGroups.value.has(row.groupKey)) {
    const next = new Set(hiddenSearchGroups.value)
    next.delete(row.groupKey)
    hiddenSearchGroups.value = next
  }
}

function scrollToCurrent(behavior: ScrollBehavior = 'auto', force = false) {
  const list = queueListRef.value
  if (!list) return
  const current = list.querySelector<HTMLElement>(
    '.qi-item.active, .queue-item.active, .qi-group-header.is-current',
  )
  if (!current) return
  const stickyHeaderHeight = current.classList.contains('qi-group-header')
    ? 0
    : current.closest('.qi-group')?.querySelector<HTMLElement>('.qi-group-header')?.offsetHeight ?? 0
  const listRect = list.getBoundingClientRect()
  const itemRect = current.getBoundingClientRect()
  const relTop = itemRect.top - listRect.top
  const needsScroll = force
    || relTop < stickyHeaderHeight
    || relTop + current.offsetHeight > list.clientHeight
  if (!needsScroll) return
  const targetTop = Math.max(0, list.scrollTop + relTop - stickyHeaderHeight)
  if (behavior === 'smooth') {
    list.scrollTo({ top: targetTop, behavior: 'smooth' })
  } else {
    list.scrollTop = targetTop
  }
}

async function toggleGroup(groupKey: string, event?: Event) {
  const list = queueListRef.value
  const triggerEl = event?.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const headerEl = triggerEl?.closest<HTMLElement>('.qi-group-header')
    ?? list?.querySelector<HTMLElement>(`[data-group-key="${CSS.escape(groupKey)}"]`)
  const prevTop = headerEl?.getBoundingClientRect().top

  const targetRef = isFiltering.value ? hiddenSearchGroups : collapsedGroups
  const next = new Set(targetRef.value)
  if (next.has(groupKey)) next.delete(groupKey)
  else next.add(groupKey)
  targetRef.value = next

  if (list && prevTop !== undefined) {
    await nextTick()
    const nextHeader = list.querySelector<HTMLElement>(`[data-group-key="${CSS.escape(groupKey)}"]`)
    if (nextHeader) {
      list.scrollTop += nextHeader.getBoundingClientRect().top - prevTop
    }
  }
}

function openSearch() {
  closeQueueContextMenu()
  searching.value = true
  void nextTick(() => {
    searchInputRef.value?.focus()
    searchInputRef.value?.select()
  })
}

function closeSearch(refocus = true) {
  searching.value = false
  query.value = ''
  hiddenSearchGroups.value = new Set()
  void nextTick(() => {
    scrollToCurrent('auto')
    if (refocus) searchTriggerRef.value?.focus({ preventScroll: true })
  })
}

function computeQueueTrackDisplay(track: TrackInfo) {
  const isBili = resolveTrackSource(track) === 'bilibili'
  const fields = classical.displayForTrack(track)
  const credit = classicalRecordingCredit(track)
  const row = classicalRecordingRowText(fields, {
    fallbackPerformer: credit.performer,
    uploader: credit.uploader,
  })
  const performer = row.performer?.toLowerCase() === credit.uploader?.toLowerCase() ? null : row.performer
  const metaParts = [row.composer, performer, row.recordingInfo].filter((s): s is string => Boolean(s))
  return {
    title: isBili ? (fields.headline || track.title) : (row.title || track.title),
    meta: isBili ? '' : (metaParts.join(' · ') || credit.platform || ''),
    composer: row.composer || '',
    catalogue: fields.catalogue || '',
    performer: performer || '',
  }
}

const queueTrackDisplayCache = computed(() => {
  void classical.compiled
  void classical.review
  void classical.evidenceGeneration
  void classical.language
  return new WeakMap<TrackInfo, ReturnType<typeof computeQueueTrackDisplay>>()
})

function queueTrackDisplay(track: TrackInfo) {
  const cache = queueTrackDisplayCache.value
  const hit = cache.get(track)
  if (hit) return hit
  const computedDisplay = computeQueueTrackDisplay(track)
  cache.set(track, computedDisplay)
  return computedDisplay
}

let nextTrackDragToken = 1
const trackDragTokens = new WeakMap<TrackInfo, number>()
const queueDragKeys = computed(() => {
  const seen = new Map<number, number>()
  return player.queue.map(track => {
    let token = trackDragTokens.get(track)
    if (token === undefined) {
      token = nextTrackDragToken++
      trackDragTokens.set(track, token)
    }
    const occurrence = seen.get(token) ?? 0
    seen.set(token, occurrence + 1)
    return occurrence === 0 ? `q:${token}` : `q:${token}#${occurrence}`
  })
})
const indexByDragKey = computed(() => {
  const map = new Map<string, number>()
  queueDragKeys.value.forEach((key, index) => map.set(key, index))
  return map
})

function queueRowDragKey(index: number): string {
  return queueDragKeys.value[index] ?? `q:idx:${index}`
}

function groupDragKey(groupKey: string): string {
  return `g:${groupKey}`
}

function isGroupBeingDragged(groupKey: string): boolean {
  return queueDragKey.value === groupDragKey(groupKey)
}

let pendingGroupExpansion: { index: number; expanded: boolean } | null = null

const {
  dragKey: queueDragKey,
  dragOverKey: queueDragOverKey,
  dragInsertPosition: queueDragInsertPosition,
  dragLandingKey: queueDragLandingKey,
  dragUnderGlassKeys: queueDragUnderGlassKeys,
  dragGlassActive: queueDragGlassActive,
  dropIndicatorVisible: queueDropIndicatorVisible,
  dropIndicatorY: queueDropIndicatorY,
  dropIndicatorSnap: queueDropIndicatorSnap,
  dragItemStyle: queueDragItemStyle,
  startDrag: startQueueDrag,
  cancelDrag: cancelQueueDrag,
  refreshSnapshot: refreshQueueDrag,
} = usePointerListReorder({
  listRef: queueListRef,
  itemSelector: (key) =>
    key?.startsWith('g:')
      ? '.qi-group, .qi-list > .qi-item, .queue-list > .queue-item'
      : '.qi-item, .queue-item, .qi-group-header.is-collapsed',
  getScrollContainer: () => queueListRef.value,
  canDrag: () => canReorder.value,
  onReorder: (fromKey, toKey, position) => {
    const resolveRange = (key: string): { start: number; count: number; groupKey?: string } | null => {
      if (key.startsWith('g:')) {
        const gKey = key.slice(2)
        const header = groupHeaderByKey.value.get(gKey)
        if (!header) return null
        return { start: header.firstQueueIndex, count: header.count, groupKey: gKey }
      }
      const idx = indexByDragKey.value.get(key)
      if (idx === undefined || idx < 0) return null
      return { start: idx, count: 1 }
    }
    const fromRange = resolveRange(fromKey)
    const toRange = resolveRange(toKey)
    if (!fromRange || !toRange) return
    const destStart = computeQueueRangeReorderTargetIndex(
      player.queue.length,
      fromRange.start,
      fromRange.count,
      toRange.start,
      toRange.count,
      position,
    )
    if (destStart === null) return
    suppressNextAutoScroll = true
    if (fromRange.groupKey) {
      const wasExpanded = !isGroupCollapsed(fromRange.groupKey)
      const targetGroupExpanded = toRange.groupKey ? !isGroupCollapsed(toRange.groupKey) : false
      const fromHeader = groupHeaderByKey.value.get(fromRange.groupKey)
      const toHeader = toRange.groupKey ? groupHeaderByKey.value.get(toRange.groupKey) : undefined
      const mergedWithSameExpanded = Boolean(
        fromHeader && toHeader && fromHeader.bvid === toHeader.bvid && targetGroupExpanded,
      )
      pendingGroupExpansion = { index: destStart, expanded: wasExpanded || mergedWithSameExpanded }
    }
    const moved = fromRange.count > 1
      ? player.moveQueueRange(fromRange.start, fromRange.count, destStart)
      : player.moveQueueItem(fromRange.start, destStart)
    if (!moved) {
      pendingGroupExpansion = null
      suppressNextAutoScroll = false
      return
    }
    void nextTick(() => {
      suppressNextAutoScroll = false
    })
  },
})

function startGroupDrag(event: PointerEvent, header: BiliQueueRowGroupHeader) {
  if (!canReorder.value) return
  closeQueueContextMenu()
  const list = queueListRef.value
  const triggerEl = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const headerEl = triggerEl?.closest<HTMLElement>('.qi-group-header')
    ?? list?.querySelector<HTMLElement>(`[data-group-key="${CSS.escape(header.groupKey)}"]`)
  const prevTop = headerEl?.getBoundingClientRect().top
  const key = groupDragKey(header.groupKey)
  startQueueDrag(event, key)
  void nextTick(() => {
    if (queueDragKey.value !== key) return
    if (list && prevTop !== undefined) {
      const nextHeader = list.querySelector<HTMLElement>(`[data-group-key="${CSS.escape(header.groupKey)}"]`)
      if (nextHeader) {
        const delta = nextHeader.getBoundingClientRect().top - prevTop
        if (Math.abs(delta) > 0.5) {
          list.scrollTop += delta
        }
      }
    }
    refreshQueueDrag()
  })
}

let suppressNextAutoScroll = false
watch(
  () => player.queueIndex,
  (nextIndex, prevIndex) => {
    if (suppressNextAutoScroll || queueDragKey.value !== null) {
      suppressNextAutoScroll = false
      return
    }
    if (nextIndex !== prevIndex && nextIndex >= 0) {
      expandGroupContaining(nextIndex)
    }
    void nextTick(() => scrollToCurrent('smooth'))
  },
)

watch(query, () => {
  if (queueDragKey.value !== null) cancelQueueDrag()
  hiddenSearchGroups.value = new Set()
  if (queueListRef.value) queueListRef.value.scrollTop = 0
})

const allRows = computed(() => groupConsecutiveBiliRuns(player.queue))

watch(
  [allRows, () => player.queueIndex],
  ([rows, currentIdx]) => {
    const validGroupKeys = new Set<string>()
    let activeGroupKey: string | null = null
    for (const row of rows) {
      if (row.type === 'group') {
        validGroupKeys.add(row.groupKey)
      } else if (row.queueIndex === currentIdx && row.groupKey) {
        activeGroupKey = row.groupKey
      }
    }
    const next = new Set<string>()
    for (const key of collapsedGroups.value) {
      if (validGroupKeys.has(key)) next.add(key)
    }
    // 新增多 P 分组默认折叠，仅展开当前正在播放的那一组；保留用户手动展开/折叠状态。
    for (const key of validGroupKeys) {
      if (!knownGroupKeys.has(key) && key !== activeGroupKey) {
        next.add(key)
      }
    }
    // 切歌进入另一组时，自动展开新激活的组。
    if (activeGroupKey && activeGroupKey !== lastAutoExpandedGroupKey) {
      next.delete(activeGroupKey)
    }
    // 整组拖拽或合并后，继承原分组的展开/折叠状态（不因 groupKey 变化而意外折叠，也不折叠已展开的合并目标组）。
    if (pendingGroupExpansion) {
      const targetIdx = pendingGroupExpansion.index
      const wantExpanded = pendingGroupExpansion.expanded
      pendingGroupExpansion = null
      const targetRow = rows.find(
        (r): r is BiliQueueRowSong => r.type === 'song' && r.queueIndex === targetIdx,
      )
      if (targetRow?.groupKey) {
        if (wantExpanded) next.delete(targetRow.groupKey)
        else if (!knownGroupKeys.has(targetRow.groupKey)) next.add(targetRow.groupKey)
      }
    }
    lastAutoExpandedGroupKey = activeGroupKey
    knownGroupKeys = validGroupKeys
    if (
      next.size !== collapsedGroups.value.size
      || [...next].some(k => !collapsedGroups.value.has(k))
    ) {
      collapsedGroups.value = next
    }
  },
  { immediate: true },
)
const groupHeaderByKey = computed(() => {
  const map = new Map<string, BiliQueueRowGroupHeader>()
  for (const row of allRows.value) {
    if (row.type === 'group') map.set(row.groupKey, row)
  }
  return map
})

const splitBiliBvids = computed(() => {
  const split = new Set<string>()
  const checked = new Set<string>()
  for (const row of allRows.value) {
    if (row.type !== 'group' || checked.has(row.bvid)) continue
    checked.add(row.bvid)
    if (hasSplitBiliGroupRuns(player.queue, row.bvid, extractTrackBvid)) {
      split.add(row.bvid)
    }
  }
  return split
})

const groupFirstIndexByKey = computed(() => {
  const map = new Map<string, number>()
  for (const row of allRows.value) {
    if (row.type === 'group') map.set(row.groupKey, row.firstQueueIndex)
  }
  return map
})

function queuePartLabel(row: BiliQueueRowSong): string | null {
  if (!row.groupKey) return null
  const explicit = storedPart(row.track)
  if (explicit) return `P${explicit}`
  const firstIndex = groupFirstIndexByKey.value.get(row.groupKey)
  if (firstIndex !== undefined) return `P${row.queueIndex - firstIndex + 1}`
  return null
}

function ungroupedPartLabel(track: TrackInfo): string | null {
  const part = storedPart(track)
  return part && part > 1 ? `P${part}` : null
}

const queueRows = computed<BiliQueueRow[]>(() => {
  const word = query.value.trim()
  if (!word) return allRows.value
  const found = new Set<string>()
  const songs = allRows.value.filter((r): r is BiliQueueRowSong => {
    if (r.type !== 'song') return false
    const p = storedPart(r.track)
    const d = queueTrackDisplay(r.track)
    const match = classical.matchesQuery(word, r.track, [
      r.track.title,
      d.title,
      d.meta,
      d.composer,
      d.performer,
      d.catalogue,
      p ? `P${p}` : '',
    ])
    if (match && r.groupKey) found.add(r.groupKey)
    return match
  })
  const visible = new Set<BiliQueueRow>(songs)
  return allRows.value.filter(r => (r.type === 'group' ? found.has(r.groupKey) : visible.has(r)))
})

type QueueDisplayEntry =
  | { type: 'single'; row: BiliQueueRowSong }
  | { type: 'group'; header: BiliQueueRowGroupHeader; items: BiliQueueRowSong[] }

const displayEntries = computed<QueueDisplayEntry[]>(() => {
  const entries: QueueDisplayEntry[] = []
  let activeGroup: { type: 'group'; header: BiliQueueRowGroupHeader; items: BiliQueueRowSong[] } | null = null
  for (const row of queueRows.value) {
    if (row.type === 'group') {
      activeGroup = { type: 'group', header: row, items: [] }
      entries.push(activeGroup)
    } else if (row.groupKey && activeGroup && activeGroup.header.groupKey === row.groupKey) {
      activeGroup.items.push(row)
    } else {
      activeGroup = null
      entries.push({ type: 'single', row })
    }
  }
  return entries
})

const matchedTrackCount = computed(() =>
  queueRows.value.reduce((acc, row) => acc + (row.type === 'song' ? 1 : 0), 0),
)

function locate() {
  if (player.queueIndex < 0) return
  searching.value = false
  query.value = ''
  hiddenSearchGroups.value = new Set()
  expandGroupContaining(player.queueIndex)
  void nextTick(() => scrollToCurrent('smooth', true))
}

const partsDialogGroupRange = ref<{ start: number; end: number } | null>(null)

function openGroupParts(header: BiliQueueRowGroupHeader) {
  closeQueueContextMenu()
  const firstTrack = player.queue[header.firstQueueIndex]
  if (!firstTrack) return
  partsDialogVideo.value = firstTrack
  partsDialogGroupRange.value = {
    start: header.firstQueueIndex,
    end: header.firstQueueIndex + header.count,
  }
  partsDialogOpen.value = true
}

function onPartsPlayPart(page: BiliVideoPageItem, allPages: BiliVideoPageItem[]) {
  const video = partsDialogVideo.value
  if (!video) return
  const bvid = extractTrackBvid(video)
  if (!bvid) return
  const range = partsDialogGroupRange.value
  let existingIdx = -1
  if (range) {
    const start = Math.max(0, range.start)
    const end = Math.min(player.queue.length, range.end)
    for (let i = start; i < end; i += 1) {
      const track = player.queue[i]
      if (extractTrackBvid(track) === bvid && extractTrackCid(track) === page.cid) {
        existingIdx = i
        break
      }
    }
  }
  if (existingIdx < 0) {
    existingIdx = player.queue.findIndex(
      track => extractTrackBvid(track) === bvid && extractTrackCid(track) === page.cid,
    )
  }
  if (existingIdx >= 0) {
    expandGroupContaining(existingIdx)
    player.jumpTo(existingIdx)
    return
  }
  const built = buildBiliPartTracks(bvid, video, allPages)
  const chosen = built.find(t => extractTrackCid(t) === page.cid) ?? built[0]
  if (chosen) {
    player.playPreservingQueue(chosen, undefined, false)
  }
}

function onPartsPlayAll(allPages: BiliVideoPageItem[]) {
  const video = partsDialogVideo.value
  if (!video || !allPages.length) return
  const bvid = extractTrackBvid(video)
  if (!bvid) return
  const tracks = buildBiliPartTracks(bvid, video, allPages)
  if (tracks.length) player.playAll(tracks)
}

function onPartsAddToPlaylist(selectedPages: BiliVideoPageItem[]) {
  const video = partsDialogVideo.value
  if (!video || !selectedPages.length) return
  const bvid = extractTrackBvid(video)
  if (!bvid) return
  const allSelected = buildBiliPartTracks(bvid, video, selectedPages)
  if (allSelected.length) ws.openSaveDialog(allSelected)
}

// ESC 处理（确认弹层 > 抽屉关闭）
function handleDocumentKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || event.defaultPrevented) return
  if (clearConfirmOpen.value) {
    event.preventDefault()
    event.stopPropagation()
    clearConfirmOpen.value = false
    return
  }
  if (!props.embedded) {
    event.preventDefault()
    emit('close')
  }
}

function handleWindowResize() {
  if (queueContextMenuOpen.value) closeQueueContextMenu()
}

onMounted(() => {
  document.addEventListener('keydown', handleDocumentKeydown, true)
  window.addEventListener('resize', handleWindowResize)
  // 打开即定位到当前播放项，不再固定在列表顶部
  void nextTick(() => scrollToCurrent('auto', true))
})

onUnmounted(() => {
  document.removeEventListener('keydown', handleDocumentKeydown, true)
  window.removeEventListener('resize', handleWindowResize)
})

const queueContextMenuOpen = ref(false)
const queueContextMenuPosition = ref<ContextMenuPosition>({ x: 0, y: 0 })
const queueContextMenuKind = ref<'track' | 'group'>('track')
const queueContextMenuIndex = ref(-1)
const menuTarget = ref<TrackInfo | null>(null)
const menuGroupHeader = ref<BiliQueueRowGroupHeader | null>(null)
const menuAnchorEl = ref<HTMLElement | null>(null)

const queueContextMenuHeader = computed(() => {
  if (queueContextMenuKind.value === 'group') {
    return menuGroupHeader.value?.title ?? ''
  }
  const idx = queueContextMenuIndex.value
  const targetTrack = idx >= 0 ? player.queue[idx] : null
  if (!targetTrack) return ''
  const songRow = allRows.value.find(
    (r): r is BiliQueueRowSong => r.type === 'song' && r.queueIndex === idx,
  )
  const part = songRow ? (queuePartLabel(songRow) ?? ungroupedPartLabel(targetTrack)) : ungroupedPartLabel(targetTrack)
  const title = queueTrackDisplay(targetTrack).title
  return [part, title].filter(Boolean).join('　')
})

const queueContextMenuItems = computed<readonly ContextMenuItem[]>(() => {
  if (queueContextMenuKind.value === 'group') {
    const header = menuGroupHeader.value
    if (!header) return []
    const isSplit = splitBiliBvids.value.has(header.bvid)
    const isAlreadyAtEnd = header.firstQueueIndex + header.count >= player.queue.length
    return [
      ...(isSplit
        ? [
            createContextMenuItem(t('player.merge_split_group'), {
              id: 'merge-group',
              icon: 'call_merge',
            }),
          ]
        : []),
      createContextMenuItem(t('player.all_parts'), {
        id: 'all-parts',
        icon: 'format_list_numbered',
      }),
      createContextMenuItem(t('player.move_to_queue_end'), {
        id: 'group-to-end',
        icon: 'playlist_play',
        disabled: isAlreadyAtEnd,
      }),
      createContextMenuSeparator('group-actions'),
      createContextMenuItem(t('mov.remove_group'), {
        id: 'remove-group',
        icon: 'remove',
        danger: true,
      }),
    ]
  }
  const idx = queueContextMenuIndex.value
  const targetTrack = idx >= 0 ? player.queue[idx] : null
  if (!targetTrack) return []

  const isCurrent = idx === player.queueIndex
  const isAlreadyNext = player.shuffleEnabled
    ? player.isScheduledNext(idx)
    : idx === player.queueIndex + 1
  const isAlreadyLast = idx === player.queue.length - 1

  return [
    createContextMenuItem(t('mov.play'), {
      id: 'play',
      icon: 'play_arrow',
    }),
    createContextMenuItem(t('player.play_next'), {
      id: 'play-next',
      icon: 'queue_play_next',
      disabled: isCurrent || isAlreadyNext,
    }),
    createContextMenuItem(t('player.move_to_queue_end'), {
      id: 'queue-end',
      icon: 'playlist_play',
      disabled: isCurrent || isAlreadyLast,
    }),
    ...(isNeteaseTrack(targetTrack)
      ? [
          createContextMenuItem(t('source.viewAlbum'), { id: 'view-album', icon: 'album' }),
          createContextMenuItem(t('source.viewArtist'), { id: 'view-artist', icon: 'person' }),
        ]
      : []),
    ...(hasExternalVideo(targetTrack)
      ? [createContextMenuItem(externalVideoLabel(targetTrack), { id: 'original', icon: 'open_in_new' })]
      : []),
    ...trackDownload.menuItems(targetTrack),
    createContextMenuSeparator('queue-actions'),
    createContextMenuItem(t('player.remove_from_queue'), {
      id: 'remove',
      icon: 'remove',
      danger: true,
    }),
  ]
})

function playFromQueue(index: number) {
  player.jumpTo(index)
}

function requestRemoveFromQueue(index: number) {
  if (player.queue.length <= 1) {
    requestClearQueue()
    return
  }
  player.removeFromQueue(index)
}

function requestClearQueue() {
  if (player.queue.length === 0) return
  closeQueueContextMenu()
  clearConfirmOpen.value = true
  void nextTick(() => {
    clearCancelBtnRef.value?.focus({ preventScroll: true })
  })
}

function confirmClearQueue() {
  clearConfirmOpen.value = false
  searching.value = false
  query.value = ''
  hiddenSearchGroups.value = new Set()
  player.clearQueue()
  ws.listenOpen = false
}

function moveTrackNext(index: number) {
  if (index < 0 || index >= player.queue.length) return
  if (index === player.queueIndex) return
  suppressNextAutoScroll = true
  player.scheduleQueueItemNext(index)
  void nextTick(() => { suppressNextAutoScroll = false })
}

function moveTrackToEnd(index: number) {
  const last = player.queue.length - 1
  if (index < 0 || index >= last || index === player.queueIndex) return
  suppressNextAutoScroll = true
  player.moveQueueItem(index, last)
  void nextTick(() => { suppressNextAutoScroll = false })
}

function mergeGroup(header: BiliQueueRowGroupHeader) {
  const wasExpanded = !isGroupCollapsed(header.groupKey)
  suppressNextAutoScroll = true
  const result = player.mergeSplitBiliGroup(header.bvid, header.firstQueueIndex)
  if (!result) {
    suppressNextAutoScroll = false
    return
  }
  pendingGroupExpansion = { index: result.mergedStart, expanded: wasExpanded }
  void nextTick(() => { suppressNextAutoScroll = false })
}

function moveGroupToEnd(header: BiliQueueRowGroupHeader) {
  const destStart = player.queue.length - header.count
  if (destStart <= header.firstQueueIndex) return
  const wasExpanded = !isGroupCollapsed(header.groupKey)
  suppressNextAutoScroll = true
  pendingGroupExpansion = { index: destStart, expanded: wasExpanded }
  const moved = player.moveQueueRange(header.firstQueueIndex, header.count, destStart)
  if (!moved) {
    pendingGroupExpansion = null
    suppressNextAutoScroll = false
    return
  }
  void nextTick(() => { suppressNextAutoScroll = false })
}

function requestRemoveGroup(header: BiliQueueRowGroupHeader) {
  if (header.count >= player.queue.length) {
    requestClearQueue()
    return
  }
  player.removeQueueRange(header.firstQueueIndex, header.count)
}

function openGroupContextMenu(event: MouseEvent, header: BiliQueueRowGroupHeader) {
  const target = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const isMoreButton = event.type === 'click' && target !== null
  if (
    isMoreButton
    && queueContextMenuOpen.value
    && queueContextMenuKind.value === 'group'
    && menuGroupHeader.value?.groupKey === header.groupKey
  ) {
    closeQueueContextMenu(true)
    return
  }

  const headerEl = target?.closest<HTMLElement>('.qi-group-header') ?? null
  const moreBtn = isMoreButton ? target : headerEl?.querySelector<HTMLElement>('.qi-more') ?? null
  const rect = target?.getBoundingClientRect()

  queueContextMenuKind.value = 'group'
  queueContextMenuPosition.value = isMoreButton && rect
    ? { x: rect.right, y: rect.bottom + 4 }
    : { x: event.clientX, y: event.clientY }
  menuGroupHeader.value = header
  menuTarget.value = null
  menuAnchorEl.value = moreBtn
  queueContextMenuIndex.value = -1
  queueContextMenuOpen.value = true
}

function openQueueContextMenu(event: MouseEvent, index: number) {
  const target = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const isMoreButton = event.type === 'click' && target !== null
  if (
    isMoreButton
    && queueContextMenuOpen.value
    && queueContextMenuKind.value === 'track'
    && queueContextMenuIndex.value === index
  ) {
    closeQueueContextMenu(true)
    return
  }

  const rowEl = target?.closest<HTMLElement>('.qi-item, .queue-item') ?? null
  const moreBtn = isMoreButton ? target : rowEl?.querySelector<HTMLElement>('.qi-more') ?? null
  const rect = target?.getBoundingClientRect()

  queueContextMenuKind.value = 'track'
  queueContextMenuPosition.value = isMoreButton && rect
    ? { x: rect.right, y: rect.bottom + 4 }
    : { x: event.clientX, y: event.clientY }
  menuGroupHeader.value = null
  menuTarget.value = player.queue[index] ?? null
  menuAnchorEl.value = moreBtn
  queueContextMenuIndex.value = index
  queueContextMenuOpen.value = true
}

function openQueueContextMenuFromKeyboard(index: number, event: KeyboardEvent) {
  const rowEl = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const moreBtn = rowEl?.querySelector<HTMLElement>('.qi-more') ?? rowEl
  const rect = moreBtn?.getBoundingClientRect()
  queueContextMenuKind.value = 'track'
  queueContextMenuPosition.value = rect
    ? { x: rect.right, y: rect.bottom + 4 }
    : { x: 16, y: 16 }
  menuGroupHeader.value = null
  menuTarget.value = player.queue[index] ?? null
  menuAnchorEl.value = moreBtn
  queueContextMenuIndex.value = index
  queueContextMenuOpen.value = true
}

function handleRowKeydown(event: KeyboardEvent, index: number) {
  if (event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10')) {
    event.preventDefault()
    event.stopPropagation()
    openQueueContextMenuFromKeyboard(index, event)
    return
  }
  if (event.target === event.currentTarget && (event.key === 'Enter' || event.key === ' ')) {
    event.preventDefault()
    playFromQueue(index)
  }
}

function closeQueueContextMenu(refocus = false) {
  const anchor = menuAnchorEl.value
  queueContextMenuOpen.value = false
  queueContextMenuIndex.value = -1
  menuGroupHeader.value = null
  menuAnchorEl.value = null
  if (refocus && anchor?.isConnected) {
    void nextTick(() => anchor.focus({ preventScroll: true }))
  }
}

function handleQueueContextMenuClick(item: ContextMenuActionItem) {
  if (queueContextMenuKind.value === 'group') {
    const header = menuGroupHeader.value
    if (!header) return
    switch (item.id) {
      case 'merge-group':
        mergeGroup(header)
        break
      case 'all-parts':
        openGroupParts(header)
        break
      case 'group-to-end':
        moveGroupToEnd(header)
        break
      case 'remove-group':
        requestRemoveGroup(header)
        break
    }
    return
  }
  const track = menuTarget.value
  const index = queueContextMenuIndex.value >= 0 && player.queue[queueContextMenuIndex.value] === track
    ? queueContextMenuIndex.value
    : (track ? player.queue.indexOf(track) : -1)
  if (!track || index < 0) return

  switch (item.id) {
    case 'download':
      void trackDownload.activate(track)
      break
    case 'view-album':
      if (!props.embedded) emit('close')
      void openNeteaseTrackAlbum(track, router, ws, toast)
      break
    case 'view-artist':
      if (!props.embedded) emit('close')
      void openNeteaseTrackArtist(track, router, ws, toast)
      break
    case 'original':
      void openExternalVideo(track)
      break
    case 'play':
      player.jumpTo(index)
      break
    case 'play-next':
      moveTrackNext(index)
      break
    case 'queue-end':
      moveTrackToEnd(index)
      break
    case 'remove':
      requestRemoveFromQueue(index)
      break
  }
}

function onListScroll() {
  if (queueContextMenuOpen.value) closeQueueContextMenu()
}
</script>

<template>
  <!-- 1. 嵌入右栏模式：与 SourceInspector / 播放页融为一体 -->
  <div
    v-if="props.embedded"
    class="qi-embedded-wrap"
    :class="{ 'qi-compact-chapters': props.compactWithChapters }"
  >
    <div class="qi-embedded-toolbar">
      <template v-if="searching">
        <input
          ref="searchInputRef"
          v-model="query"
          class="mov-queue-filter"
          type="search"
          :aria-label="t('player.search_queue')"
          :placeholder="t('player.search_queue')"
          @keydown.escape.prevent.stop="closeSearch(true)"
        />
        <button
          type="button"
          class="qi-tool-btn"
          data-queue-search-close
          :title="t('player.exit_search')"
          :aria-label="t('player.exit_search')"
          @click="closeSearch(true)"
        >
          <MovIcon name="close" :size="15" />
        </button>
      </template>
      <template v-else>
        <h2 class="qi-heading">{{ t('player.queue') }}</h2>
        <span class="qi-embedded-count">
          {{ player.queueIndex >= 0 ? player.queueIndex + 1 : 0 }} / {{ player.queue.length }}
        </span>
        <span class="qi-toolbar-grow" />
        <button
          ref="searchTriggerRef"
          type="button"
          class="qi-tool-btn"
          data-queue-search-trigger
          :title="`${t('player.search_queue')} (Ctrl+F)`"
          :aria-label="t('player.search_queue')"
          :disabled="player.queue.length === 0"
          @click="openSearch()"
        >
          <MovIcon name="search" :size="15" />
        </button>
      </template>

      <button
        type="button"
        class="qi-tool-btn"
        :title="t('player.locate_current_item')"
        :aria-label="t('player.locate_current_item')"
        :disabled="player.queueIndex < 0"
        @click="locate"
      >
        <MovIcon name="target" :size="15" />
      </button>

      <button
        v-if="player.canRestoreQueue"
        type="button"
        class="qi-tool-btn"
        :title="t('player.restore_previous_queue')"
        :aria-label="t('player.restore_previous_queue')"
        @click="player.restorePreviousQueue()"
      >
        <MovIcon name="restore" :size="15" />
      </button>

      <button
        v-if="player.queue.length > 0"
        type="button"
        class="qi-clear-btn"
        :title="t('player.clear_queue')"
        :aria-label="t('player.clear_queue')"
        @click="requestClearQueue"
      >
        <MovIcon name="trash" :size="15" class="qi-clear-icon" />
        <span>{{ t('player.clear_queue') }}</span>
      </button>
    </div>

    <div v-if="player.queue.length === 0" class="qi-empty">
      <span class="material-symbols-rounded">queue_music</span>
      <p>{{ t('player.no_queue') }}</p>
    </div>

    <p v-else-if="isFiltering && !displayEntries.length" class="qi-empty">
      {{ t('player.no_matching_queue') }}
    </p>

    <div
      v-else
      ref="queueListRef"
      class="qi-list mov-scroll"
      :class="{ 'is-dragging': queueDragKey !== null }"
      @scroll.passive="onListScroll"
    >
      <div
        class="queue-drop-indicator"
        :class="{ visible: queueDropIndicatorVisible, snap: queueDropIndicatorSnap }"
        :style="{ transform: `translate3d(0, ${queueDropIndicatorY}px, 0)` }"
        aria-hidden="true"
      />
      <template v-for="entry in displayEntries" :key="entry.type === 'group' ? entry.header.groupKey : queueRowDragKey(entry.row.queueIndex)">
        <!-- 多分 P 合集分组 -->
        <section
          v-if="entry.type === 'group'"
          class="qi-group"
          :class="{
            dragging: isGroupBeingDragged(entry.header.groupKey),
            'glass-active': queueDragGlassActive && isGroupBeingDragged(entry.header.groupKey),
            landing: queueDragLandingKey === groupDragKey(entry.header.groupKey),
            'drag-under-glass': queueDragUnderGlassKeys.has(groupDragKey(entry.header.groupKey)),
            'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(groupDragKey(entry.header.groupKey)),
            'drag-over-before': queueDragOverKey === groupDragKey(entry.header.groupKey) && queueDragInsertPosition === 'before',
            'drag-over-after': queueDragOverKey === groupDragKey(entry.header.groupKey) && queueDragInsertPosition === 'after',
          }"
          :data-drag-key="groupDragKey(entry.header.groupKey)"
          :style="queueDragItemStyle(groupDragKey(entry.header.groupKey))"
        >
          <div
            class="qi-group-header"
            :class="{
              'is-current': isGroupCollapsedCurrent(entry.header),
              'is-collapsed': isGroupCollapsed(entry.header.groupKey),
            }"
            :data-group-key="entry.header.groupKey"
            :data-drag-key="isGroupCollapsed(entry.header.groupKey) ? groupDragKey(entry.header.groupKey) : undefined"
            :aria-current="isGroupCollapsedCurrent(entry.header) ? 'true' : undefined"
            @click="toggleGroup(entry.header.groupKey, $event)"
            @contextmenu.prevent.stop="openGroupContextMenu($event, entry.header)"
          >
            <div class="qi-group-cover">
              <BilibiliCoverImage v-if="entry.header.coverUrl" :src="entry.header.coverUrl" loading="lazy">
                <span class="material-symbols-rounded filled">music_note</span>
              </BilibiliCoverImage>
              <span v-else class="material-symbols-rounded filled">music_note</span>
            </div>
            <div class="qi-group-copy">
              <strong class="qi-group-title" :title="entry.header.title">{{ entry.header.title }}</strong>
              <div class="qi-group-sub-row">
                <small class="qi-group-sub">
                  {{ t('player.parts_count_label', { count: entry.header.count }) }}<template v-if="entry.header.totalDurationMs > 0"> · {{ formatDuration(entry.header.totalDurationMs) }}</template>
                </small>
                <button
                  type="button"
                  class="qi-show-parts"
                  @click.stop="openGroupParts(entry.header)"
                >
                  {{ t('player.all_parts') }}
                </button>
              </div>
            </div>
            <span
              v-if="canReorder"
              class="qi-drag-handle"
              role="button"
              tabindex="-1"
              :aria-label="t('player.drag_group_to_reorder')"
              :title="t('player.drag_group_to_reorder')"
              @pointerdown.stop="startGroupDrag($event, entry.header)"
              @click.stop
            >
              <MovIcon name="grip" :size="15" />
            </span>
            <button
              type="button"
              class="qi-more"
              aria-haspopup="menu"
              :aria-expanded="queueContextMenuOpen && queueContextMenuKind === 'group' && menuGroupHeader?.groupKey === entry.header.groupKey"
              :aria-label="t('player.more_actions_for', { name: entry.header.title })"
              :title="t('player.more_options')"
              @click.stop="openGroupContextMenu($event, entry.header)"
            >
              <MovIcon name="dots" :size="15" class="qi-dots-vert" />
            </button>
            <button
              type="button"
              class="qi-group-chevron"
              :aria-expanded="!isGroupCollapsed(entry.header.groupKey)"
              :aria-label="entry.header.title"
              @click.stop="toggleGroup(entry.header.groupKey, $event)"
            >
              <MovIcon :name="isGroupCollapsed(entry.header.groupKey) ? 'down' : 'up'" :size="15" />
            </button>
          </div>

          <template v-if="!isGroupCollapsed(entry.header.groupKey) && !isGroupBeingDragged(entry.header.groupKey)">
            <div
              v-for="row in visibleGroupItems(entry)"
              :key="queueRowDragKey(row.queueIndex)"
              class="qi-item qi-item--grouped"
              :class="{
                active: row.queueIndex === player.queueIndex,
                dragging: queueDragKey === queueRowDragKey(row.queueIndex),
                'glass-active': queueDragGlassActive && queueDragKey === queueRowDragKey(row.queueIndex),
                landing: queueDragLandingKey === queueRowDragKey(row.queueIndex),
                'drag-under-glass': queueDragUnderGlassKeys.has(queueRowDragKey(row.queueIndex)),
                'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(queueRowDragKey(row.queueIndex)),
                'drag-over-before': queueDragOverKey === queueRowDragKey(row.queueIndex) && queueDragInsertPosition === 'before',
                'drag-over-after': queueDragOverKey === queueRowDragKey(row.queueIndex) && queueDragInsertPosition === 'after',
              }"
              :data-drag-key="queueRowDragKey(row.queueIndex)"
              :style="queueDragItemStyle(queueRowDragKey(row.queueIndex))"
              :aria-current="row.queueIndex === player.queueIndex ? 'true' : undefined"
              tabindex="0"
              @click="playFromQueue(row.queueIndex)"
              @contextmenu.prevent.stop="openQueueContextMenu($event, row.queueIndex)"
              @keydown="handleRowKeydown($event, row.queueIndex)"
            >
              <span class="qi-part-num">{{ queuePartLabel(row) }}</span>
              <div class="qi-info">
                <div class="qi-title-row">
                  <span class="qi-title" :title="queueTrackDisplay(row.track).title">{{ queueTrackDisplay(row.track).title }}</span>
                  <NeteaseVipBadge :track="row.track" />
                </div>
              </div>
              <time class="qi-duration">{{ formatDuration(row.track.durationMs) }}</time>
              <span
                v-if="canReorder"
                class="qi-drag-handle"
                role="button"
                tabindex="-1"
                :aria-label="t('common.drag_to_reorder')"
                :title="t('common.drag_to_reorder')"
                @pointerdown.stop="startQueueDrag($event, queueRowDragKey(row.queueIndex))"
                @click.stop
              >
                <MovIcon name="grip" :size="15" />
              </span>
              <button
                type="button"
                class="qi-more"
                aria-haspopup="menu"
                :aria-expanded="queueContextMenuOpen && queueContextMenuIndex === row.queueIndex"
                :aria-label="t('player.more_actions_for', { name: queuePartLabel(row) || row.track.title })"
                :title="t('player.more_options')"
                @click.stop="openQueueContextMenu($event, row.queueIndex)"
              >
                <MovIcon name="dots" :size="15" class="qi-dots-vert" />
              </button>
              <button
                type="button"
                class="qi-remove"
                :aria-label="t('player.remove_from_queue_for', { name: queuePartLabel(row) || row.track.title })"
                :title="t('player.remove_from_queue')"
                @click.stop="requestRemoveFromQueue(row.queueIndex)"
              >
                <MovIcon name="close" :size="14" />
              </button>
            </div>
          </template>
        </section>

        <!-- 单条录音行 -->
        <div
          v-else
          class="qi-item"
          :class="{
            active: entry.row.queueIndex === player.queueIndex,
            dragging: queueDragKey === queueRowDragKey(entry.row.queueIndex),
            'glass-active': queueDragGlassActive && queueDragKey === queueRowDragKey(entry.row.queueIndex),
            landing: queueDragLandingKey === queueRowDragKey(entry.row.queueIndex),
            'drag-under-glass': queueDragUnderGlassKeys.has(queueRowDragKey(entry.row.queueIndex)),
            'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(queueRowDragKey(entry.row.queueIndex)),
            'drag-over-before': queueDragOverKey === queueRowDragKey(entry.row.queueIndex) && queueDragInsertPosition === 'before',
            'drag-over-after': queueDragOverKey === queueRowDragKey(entry.row.queueIndex) && queueDragInsertPosition === 'after',
          }"
          :data-drag-key="queueRowDragKey(entry.row.queueIndex)"
          :style="queueDragItemStyle(queueRowDragKey(entry.row.queueIndex))"
          :aria-current="entry.row.queueIndex === player.queueIndex ? 'true' : undefined"
          tabindex="0"
          @click="playFromQueue(entry.row.queueIndex)"
          @contextmenu.prevent.stop="openQueueContextMenu($event, entry.row.queueIndex)"
          @keydown="handleRowKeydown($event, entry.row.queueIndex)"
        >
          <div class="qi-cover">
            <BilibiliCoverImage v-if="entry.row.track.coverUrl" :src="entry.row.track.coverUrl" loading="lazy">
              <span class="material-symbols-rounded filled">music_note</span>
            </BilibiliCoverImage>
            <span v-else class="material-symbols-rounded filled">music_note</span>
          </div>
          <div class="qi-info">
            <div class="qi-title-row">
              <span class="qi-title" :title="queueTrackDisplay(entry.row.track).title">{{ queueTrackDisplay(entry.row.track).title }}</span>
              <NeteaseVipBadge :track="entry.row.track" />
            </div>
            <div v-if="queueTrackDisplay(entry.row.track).meta || ungroupedPartLabel(entry.row.track)" class="qi-meta">
              <span v-if="ungroupedPartLabel(entry.row.track)">{{ ungroupedPartLabel(entry.row.track) }}<template v-if="queueTrackDisplay(entry.row.track).meta"> · </template></span>{{ queueTrackDisplay(entry.row.track).meta }}
            </div>
          </div>
          <time class="qi-duration">{{ formatDuration(entry.row.track.durationMs) }}</time>
          <span
            v-if="canReorder"
            class="qi-drag-handle"
            role="button"
            tabindex="-1"
            :aria-label="t('common.drag_to_reorder')"
            :title="t('common.drag_to_reorder')"
            @pointerdown.stop="startQueueDrag($event, queueRowDragKey(entry.row.queueIndex))"
            @click.stop
          >
            <MovIcon name="grip" :size="15" />
          </span>
          <button
            type="button"
            class="qi-more"
            aria-haspopup="menu"
            :aria-expanded="queueContextMenuOpen && queueContextMenuIndex === entry.row.queueIndex"
            :aria-label="t('player.more_actions_for', { name: entry.row.track.title })"
            :title="t('player.more_options')"
            @click.stop="openQueueContextMenu($event, entry.row.queueIndex)"
          >
            <MovIcon name="dots" :size="15" class="qi-dots-vert" />
          </button>
          <button
            type="button"
            class="qi-remove"
            :aria-label="t('player.remove_from_queue_for', { name: entry.row.track.title })"
            :title="t('player.remove_from_queue')"
            @click.stop="requestRemoveFromQueue(entry.row.queueIndex)"
          >
            <MovIcon name="close" :size="14" />
          </button>
        </div>
      </template>
    </div>

    <ContextMenu
      v-model:open="queueContextMenuOpen"
      :x="queueContextMenuPosition.x"
      :y="queueContextMenuPosition.y"
      :items="queueContextMenuItems"
      :header="queueContextMenuHeader"
      :dark-surface="ws.listenOpen && isDark"
      @click="handleQueueContextMenuClick"
      @close="closeQueueContextMenu(true)"
    />
  </div>

  <!-- 2. 普通浮层抽屉模式 (非嵌入时作为独立弹窗使用) -->
  <div v-else class="queue-overlay" @click.self="emit('close')">
    <div class="queue-panel">
      <header class="queue-header">
        <h3>{{ t('player.queue') }}</h3>
        <span class="queue-count">{{ player.queue.length }}</span>
        <div style="flex: 1" />
        <button
          v-if="player.canRestoreQueue"
          type="button"
          class="queue-clear"
          :title="t('player.restore_previous_queue')"
          :aria-label="t('player.restore_previous_queue')"
          @click="player.restorePreviousQueue()"
        >
          <MovIcon name="restore" :size="16" />
        </button>
        <button v-if="player.queue.length > 0" type="button" class="queue-clear" @click="requestClearQueue">
          {{ t('player.clear_queue') }}
        </button>
        <button type="button" class="queue-close" @click="emit('close')">
          <span class="material-symbols-rounded">close</span>
        </button>
      </header>

      <div v-if="player.queue.length === 0" class="queue-empty">
        <span class="material-symbols-rounded" style="font-size: 36px; opacity: 0.2">queue_music</span>
        <p>{{ t('player.no_queue') }}</p>
      </div>

      <div
        v-else
        ref="queueListRef"
        class="queue-list mov-scroll"
        :class="{ 'is-dragging': queueDragKey !== null }"
        @scroll.passive="onListScroll"
      >
        <div
          class="queue-drop-indicator"
          :class="{ visible: queueDropIndicatorVisible, snap: queueDropIndicatorSnap }"
          :style="{ transform: `translate3d(0, ${queueDropIndicatorY}px, 0)` }"
          aria-hidden="true"
        />
        <template v-for="entry in displayEntries" :key="entry.type === 'group' ? entry.header.groupKey : queueRowDragKey(entry.row.queueIndex)">
          <section
            v-if="entry.type === 'group'"
            class="qi-group"
            :class="{
              dragging: isGroupBeingDragged(entry.header.groupKey),
              'glass-active': queueDragGlassActive && isGroupBeingDragged(entry.header.groupKey),
              landing: queueDragLandingKey === groupDragKey(entry.header.groupKey),
              'drag-under-glass': queueDragUnderGlassKeys.has(groupDragKey(entry.header.groupKey)),
              'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(groupDragKey(entry.header.groupKey)),
              'drag-over-before': queueDragOverKey === groupDragKey(entry.header.groupKey) && queueDragInsertPosition === 'before',
              'drag-over-after': queueDragOverKey === groupDragKey(entry.header.groupKey) && queueDragInsertPosition === 'after',
            }"
            :data-drag-key="groupDragKey(entry.header.groupKey)"
            :style="queueDragItemStyle(groupDragKey(entry.header.groupKey))"
          >
            <div
              class="qi-group-header"
              :class="{
                'is-current': isGroupCollapsedCurrent(entry.header),
                'is-collapsed': isGroupCollapsed(entry.header.groupKey),
              }"
              :data-group-key="entry.header.groupKey"
              :data-drag-key="isGroupCollapsed(entry.header.groupKey) ? groupDragKey(entry.header.groupKey) : undefined"
              :aria-current="isGroupCollapsedCurrent(entry.header) ? 'true' : undefined"
              @click="toggleGroup(entry.header.groupKey, $event)"
              @contextmenu.prevent.stop="openGroupContextMenu($event, entry.header)"
            >
              <div class="qi-group-cover">
                <BilibiliCoverImage v-if="entry.header.coverUrl" :src="entry.header.coverUrl" loading="lazy">
                  <span class="material-symbols-rounded filled">music_note</span>
                </BilibiliCoverImage>
                <span v-else class="material-symbols-rounded filled">music_note</span>
              </div>
              <div class="qi-group-copy">
                <strong class="qi-group-title" :title="entry.header.title">{{ entry.header.title }}</strong>
                <div class="qi-group-sub-row">
                  <small class="qi-group-sub">
                    {{ t('player.parts_count_label', { count: entry.header.count }) }}<template v-if="entry.header.totalDurationMs > 0"> · {{ formatDuration(entry.header.totalDurationMs) }}</template>
                  </small>
                  <button
                    type="button"
                    class="qi-show-parts"
                    @click.stop="openGroupParts(entry.header)"
                  >
                    {{ t('player.all_parts') }}
                  </button>
                </div>
              </div>
              <span
                v-if="canReorder"
                class="qi-drag-handle"
                role="button"
                tabindex="-1"
                :aria-label="t('player.drag_group_to_reorder')"
                :title="t('player.drag_group_to_reorder')"
                @pointerdown.stop="startGroupDrag($event, entry.header)"
                @click.stop
              >
                <MovIcon name="grip" :size="15" />
              </span>
              <button
                type="button"
                class="qi-more"
                aria-haspopup="menu"
                :aria-expanded="queueContextMenuOpen && queueContextMenuKind === 'group' && menuGroupHeader?.groupKey === entry.header.groupKey"
                :title="t('player.more_options')"
                @click.stop="openGroupContextMenu($event, entry.header)"
              >
                <MovIcon name="dots" :size="15" class="qi-dots-vert" />
              </button>
              <button
                type="button"
                class="qi-group-chevron"
                :aria-expanded="!isGroupCollapsed(entry.header.groupKey)"
                :aria-label="entry.header.title"
                @click.stop="toggleGroup(entry.header.groupKey, $event)"
              >
                <MovIcon :name="isGroupCollapsed(entry.header.groupKey) ? 'down' : 'up'" :size="15" />
              </button>
            </div>

            <template v-if="!isGroupCollapsed(entry.header.groupKey) && !isGroupBeingDragged(entry.header.groupKey)">
              <div
                v-for="row in visibleGroupItems(entry)"
                :key="queueRowDragKey(row.queueIndex)"
                class="queue-item queue-item--grouped"
                :class="{
                  active: row.queueIndex === player.queueIndex,
                  dragging: queueDragKey === queueRowDragKey(row.queueIndex),
                  'glass-active': queueDragGlassActive && queueDragKey === queueRowDragKey(row.queueIndex),
                  landing: queueDragLandingKey === queueRowDragKey(row.queueIndex),
                  'drag-under-glass': queueDragUnderGlassKeys.has(queueRowDragKey(row.queueIndex)),
                  'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(queueRowDragKey(row.queueIndex)),
                  'drag-over-before': queueDragOverKey === queueRowDragKey(row.queueIndex) && queueDragInsertPosition === 'before',
                  'drag-over-after': queueDragOverKey === queueRowDragKey(row.queueIndex) && queueDragInsertPosition === 'after',
                }"
                :data-drag-key="queueRowDragKey(row.queueIndex)"
                :style="queueDragItemStyle(queueRowDragKey(row.queueIndex))"
                tabindex="0"
                @click="playFromQueue(row.queueIndex)"
                @contextmenu.prevent.stop="openQueueContextMenu($event, row.queueIndex)"
                @keydown="handleRowKeydown($event, row.queueIndex)"
              >
                <span class="qi-part-num">{{ queuePartLabel(row) }}</span>
                <div class="qi-info">
                  <div class="qi-title-row">
                    <span class="qi-title" :title="queueTrackDisplay(row.track).title">{{ queueTrackDisplay(row.track).title }}</span>
                    <NeteaseVipBadge :track="row.track" />
                  </div>
                </div>
                <time class="qi-duration">{{ formatDuration(row.track.durationMs) }}</time>
                <span
                  v-if="canReorder"
                  class="qi-drag-handle"
                  role="button"
                  tabindex="-1"
                  :aria-label="t('common.drag_to_reorder')"
                  :title="t('common.drag_to_reorder')"
                  @pointerdown.stop="startQueueDrag($event, queueRowDragKey(row.queueIndex))"
                  @click.stop
                >
                  <MovIcon name="grip" :size="15" />
                </span>
                <button
                  type="button"
                  class="qi-more"
                  aria-haspopup="menu"
                  :aria-expanded="queueContextMenuOpen && queueContextMenuIndex === row.queueIndex"
                  :title="t('player.more_options')"
                  @click.stop="openQueueContextMenu($event, row.queueIndex)"
                >
                  <MovIcon name="dots" :size="15" class="qi-dots-vert" />
                </button>
                <button
                  type="button"
                  class="qi-remove"
                  :title="t('player.remove_from_queue')"
                  @click.stop="requestRemoveFromQueue(row.queueIndex)"
                >
                  <MovIcon name="close" :size="14" />
                </button>
              </div>
            </template>
          </section>

          <div
            v-else
            class="queue-item"
            :class="{
              active: entry.row.queueIndex === player.queueIndex,
              dragging: queueDragKey === queueRowDragKey(entry.row.queueIndex),
              'glass-active': queueDragGlassActive && queueDragKey === queueRowDragKey(entry.row.queueIndex),
              landing: queueDragLandingKey === queueRowDragKey(entry.row.queueIndex),
              'drag-under-glass': queueDragUnderGlassKeys.has(queueRowDragKey(entry.row.queueIndex)),
              'drag-under-glass-active': queueDragGlassActive && queueDragUnderGlassKeys.has(queueRowDragKey(entry.row.queueIndex)),
              'drag-over-before': queueDragOverKey === queueRowDragKey(entry.row.queueIndex) && queueDragInsertPosition === 'before',
              'drag-over-after': queueDragOverKey === queueRowDragKey(entry.row.queueIndex) && queueDragInsertPosition === 'after',
            }"
            :data-drag-key="queueRowDragKey(entry.row.queueIndex)"
            :style="queueDragItemStyle(queueRowDragKey(entry.row.queueIndex))"
            tabindex="0"
            @click="playFromQueue(entry.row.queueIndex)"
            @contextmenu.prevent.stop="openQueueContextMenu($event, entry.row.queueIndex)"
            @keydown="handleRowKeydown($event, entry.row.queueIndex)"
          >
            <div class="qi-cover">
              <BilibiliCoverImage v-if="entry.row.track.coverUrl" :src="entry.row.track.coverUrl" loading="lazy">
                <span class="material-symbols-rounded filled">music_note</span>
              </BilibiliCoverImage>
              <span v-else class="material-symbols-rounded filled">music_note</span>
              <MovSourceMark :source="resolveTrackSource(entry.row.track)" badge />
            </div>
            <div class="qi-info">
              <div class="qi-title-row">
                <span class="qi-title" :title="queueTrackDisplay(entry.row.track).title">{{ queueTrackDisplay(entry.row.track).title }}</span>
                <NeteaseVipBadge :track="entry.row.track" />
              </div>
              <div v-if="queueTrackDisplay(entry.row.track).meta || ungroupedPartLabel(entry.row.track)" class="qi-meta">
                <span v-if="ungroupedPartLabel(entry.row.track)">{{ ungroupedPartLabel(entry.row.track) }}<template v-if="queueTrackDisplay(entry.row.track).meta"> · </template></span>{{ queueTrackDisplay(entry.row.track).meta }}
              </div>
            </div>
            <time class="qi-duration">{{ formatDuration(entry.row.track.durationMs) }}</time>
            <span
              v-if="canReorder"
              class="qi-drag-handle"
              role="button"
              tabindex="-1"
              :aria-label="t('common.drag_to_reorder')"
              :title="t('common.drag_to_reorder')"
              @pointerdown.stop="startQueueDrag($event, queueRowDragKey(entry.row.queueIndex))"
              @click.stop
            >
              <MovIcon name="grip" :size="15" />
            </span>
            <button
              type="button"
              class="qi-more"
              aria-haspopup="menu"
              :aria-expanded="queueContextMenuOpen && queueContextMenuIndex === entry.row.queueIndex"
              :title="t('player.more_options')"
              @click.stop="openQueueContextMenu($event, entry.row.queueIndex)"
            >
              <MovIcon name="dots" :size="15" class="qi-dots-vert" />
            </button>
            <button
              type="button"
              class="qi-remove"
              :title="t('player.remove_from_queue')"
              @click.stop="requestRemoveFromQueue(entry.row.queueIndex)"
            >
              <MovIcon name="close" :size="14" />
            </button>
          </div>
        </template>
      </div>
    </div>

    <ContextMenu
      v-model:open="queueContextMenuOpen"
      :x="queueContextMenuPosition.x"
      :y="queueContextMenuPosition.y"
      :items="queueContextMenuItems"
      :header="queueContextMenuHeader"
      :dark-surface="ws.listenOpen && isDark"
      @click="handleQueueContextMenuClick"
      @close="closeQueueContextMenu(true)"
    />
  </div>

  <!-- 独立「全部分 P」弹窗（对齐手机端） -->
  <BiliPartsDialog
    v-model:open="partsDialogOpen"
    :video="partsDialogVideo"
    @play-part="onPartsPlayPart"
    @play-all="onPartsPlayAll"
    @add-to-playlist="onPartsAddToPlaylist"
  />

  <!-- 清空队列二次确认（对齐手机端，并提示搜索筛选状态） -->
  <Teleport to="body">
    <div v-if="clearConfirmOpen" class="mov-modal-backdrop qi-clear-backdrop" @click.self="clearConfirmOpen = false">
      <div
        class="mov-modal-card qi-clear-dialog"
        :class="{ 'qi-clear-dialog--dark': ws.listenOpen && isDark }"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="qi-clear-title"
        aria-describedby="qi-clear-detail"
        @click.stop
      >
        <h2 id="qi-clear-title">{{ t('player.clear_queue_title') }}</h2>
        <p id="qi-clear-detail" class="qi-clear-detail">
          {{
            isFiltering
              ? t('player.clear_queue_filtered_msg', { matched: matchedTrackCount, total: player.queue.length })
              : t('player.clear_queue_msg', { total: player.queue.length })
          }}
        </p>
        <p class="qi-clear-note">{{ t('player.clear_queue_safe_note') }}</p>
        <footer class="qi-clear-actions">
          <button
            ref="clearCancelBtnRef"
            type="button"
            class="qi-dialog-btn"
            @click="clearConfirmOpen = false"
          >
            {{ t('common.cancel') }}
          </button>
          <button
            type="button"
            class="qi-dialog-btn qi-dialog-btn--danger"
            @click="confirmClearQueue"
          >
            {{ t('player.clear_queue_confirm') }}
          </button>
        </footer>
      </div>
    </div>
  </Teleport>
</template>

<style scoped lang="scss">
/* 1. 嵌入右栏模式 */
.qi-embedded-wrap {
  width: 100%;
  height: 100%;
  flex: 1;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: transparent;
  box-sizing: border-box;
}

.qi-embedded-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 48px;
  padding: 0 6px;
  flex-shrink: 0;
}

.qi-heading {
  margin: 0;
  font: 600 18px/1.35 var(--mov-serif, Georgia, "Noto Serif CJK SC", serif);
  color: var(--mov-text, var(--md-on-surface));
  white-space: nowrap;
}

.qi-embedded-count {
  font-size: 13px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.qi-toolbar-grow {
  flex: 1;
}

.mov-queue-filter {
  flex: 1;
  min-width: 0;
  font: inherit;
  font-size: 13px;
  color: var(--mov-text, var(--md-on-surface));
  border: 1px solid var(--mov-line, var(--md-outline-variant));
  background: transparent;
  border-radius: 6px;
  padding: 5px 8px;

  &::placeholder {
    color: var(--mov-sub, var(--md-on-surface-variant));
  }

  &:focus {
    outline: none;
    border-color: var(--mov-gold, var(--md-primary));
  }
}

.qi-tool-btn {
  width: 28px;
  height: 28px;
  flex: none;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--mov-sub, var(--md-on-surface-variant));
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background 140ms, color 140ms;

  &:hover:not(:disabled) {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-text, var(--md-on-surface));
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }

  &:disabled {
    opacity: 0.35;
    cursor: default;
  }
}

.qi-clear-btn {
  height: 28px;
  border: 0;
  background: transparent;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-size: 13px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0 6px;
  border-radius: 6px;
  white-space: nowrap;
  flex: none;
  transition: background 140ms, color 140ms;

  &:hover {
    color: var(--md-error);
    background: color-mix(in srgb, var(--md-error) 12%, transparent);
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }
}

.qi-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex: 1;
  gap: 10px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-size: 13px;
  padding: 36px 0;

  .material-symbols-rounded {
    font-size: 32px;
  }
}

.qi-list {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  overflow-anchor: none;
  scroll-padding-top: 56px;
  display: flex;
  flex-direction: column;
  padding: 0 0 20px 0;
  width: 100%;

  &.is-dragging {
    user-select: none;
  }
}

/* 注意：.qi-group 必须保持 position: static，以保证拖拽排序中 row.offsetTop 仍以 .qi-list 为参照 */
.qi-group + .qi-group,
.qi-item + .qi-group,
.qi-group + .qi-item,
.queue-item + .qi-group,
.qi-group + .queue-item {
  margin-top: 4px;
}

.qi-group-header {
  position: sticky;
  top: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 10px;
  cursor: pointer;
  border-radius: 7px;
  background: var(--mov-listen-group-bg, color-mix(in srgb, var(--mov-gold, var(--mov-accent, #ffbc83)) 8%, var(--mov-surface, #222222)));
  user-select: none;
  width: 100%;
  box-sizing: border-box;
  transition: background 140ms;

  &:hover {
    background: color-mix(in srgb, var(--mov-gold, var(--mov-accent, #ffbc83)) 12%, var(--mov-listen-group-bg, var(--mov-surface, #222222)));
  }

  &.is-current .qi-group-title {
    color: var(--mov-gold, var(--md-primary));

    &::before {
      content: '';
      display: inline-block;
      width: 7px;
      height: 7px;
      background: currentColor;
      border-radius: 50%;
      vertical-align: 2px;
      margin-right: 7px;
    }
  }
}

.qi-group-cover {
  position: relative;
  width: 36px;
  height: 36px;
  border-radius: 5px;
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--mov-surface, var(--md-surface-container-high));

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }

  .material-symbols-rounded {
    font-size: 18px;
    color: var(--mov-sub, var(--md-on-surface-variant));
  }
}

.qi-group-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.qi-group-title {
  display: block;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.3;
  color: var(--mov-text, var(--md-on-surface));
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.qi-group-sub-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex-wrap: wrap;
}

.qi-group-sub {
  font-size: 12px;
  line-height: 16px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.qi-show-parts {
  border: 0;
  background: none;
  padding: 0 4px;
  color: var(--mov-gold, var(--md-primary));
  font-size: 12px;
  line-height: 18px;
  cursor: pointer;
  white-space: nowrap;
  border-radius: 4px;

  &:hover {
    text-decoration: underline;
    text-underline-offset: 3px;
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -1px;
  }
}

.qi-group-chevron {
  width: 26px;
  height: 26px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--mov-sub, var(--md-on-surface-variant));
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  cursor: pointer;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-text, var(--md-on-surface));
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }
}

.qi-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 42px;
  padding: 4px 4px 4px 10px;
  border-radius: 7px;
  cursor: pointer;
  scroll-margin-block: 1px;
  transition: background 140ms, transform 170ms cubic-bezier(0.2, 0, 0, 1);
  width: 100%;
  box-sizing: border-box;

  &:hover,
  &:focus-within {
    background: var(--mov-hover, rgba(255, 255, 255, 0.055));
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }

  &.active,
  &.active:hover {
    background: color-mix(in srgb, var(--mov-gold, var(--md-primary)) 14%, transparent);

    .qi-part-num,
    .qi-title,
    .qi-duration {
      color: var(--mov-gold, var(--md-primary));
      font-weight: 600;
    }
  }

  &.qi-item--grouped {
    margin-left: 12px;
    width: calc(100% - 12px);
  }
}

.qi-part-num {
  width: 28px;
  text-align: center;
  flex-shrink: 0;
  font-size: 13px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-variant-numeric: tabular-nums;
}

.qi-cover {
  position: relative;
  width: 34px;
  height: 34px;
  border-radius: 5px;
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--mov-surface, rgba(255, 255, 255, 0.08));

  :deep(img) {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }

  .material-symbols-rounded {
    font-size: 18px;
    color: var(--mov-sub, var(--md-on-surface-variant));
  }
}

.qi-info {
  flex: 1;
  min-width: 0;
}

.qi-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  .qi-title {
    min-width: 0;
  }
}

.qi-title {
  font-size: 14px;
  font-weight: 400;
  color: var(--mov-text, var(--md-on-surface));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qi-meta {
  font-size: 11.5px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  margin-top: 1px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qi-duration {
  font-size: 13px;
  color: var(--mov-sub, var(--md-on-surface-variant));
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.qi-drag-handle,
.qi-more,
.qi-remove {
  width: 28px;
  height: 28px;
  border-radius: 5px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mov-sub, var(--md-on-surface-variant));
  background: transparent;
  border: 0;
  flex-shrink: 0;
  transition: background 140ms, color 140ms, opacity 140ms;
}

.qi-drag-handle {
  opacity: 0.65;
  cursor: grab;
  touch-action: none;
  user-select: none;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.1));
    color: var(--mov-text, var(--md-on-surface));
    opacity: 1;
  }

  &:active {
    cursor: grabbing;
    opacity: 1;
  }
}

.qi-more {
  cursor: pointer;

  &:hover,
  &[aria-expanded='true'] {
    background: var(--mov-hover, rgba(255, 255, 255, 0.12));
    color: var(--mov-text, var(--md-on-surface));
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }
}

.qi-dots-vert {
  transform: rotate(90deg);
}

.qi-remove {
  cursor: pointer;
  opacity: 0;

  &:hover {
    color: var(--md-error);
    background: color-mix(in srgb, var(--md-error) 12%, transparent);
  }

  &:focus-visible {
    opacity: 1;
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: -2px;
  }
}

.qi-item:is(:hover, :focus-within) .qi-remove,
.queue-item:is(:hover, :focus-within) .qi-remove {
  opacity: 1;
}

/* 拖拽动效与落点指示 */
.qi-list.is-dragging .qi-group-header,
.queue-list.is-dragging .qi-group-header {
  position: relative;
}

.qi-group {
  border-radius: 7px;
  transition: transform 170ms cubic-bezier(0.2, 0, 0, 1);
}

.qi-group.dragging {
  position: relative;
  z-index: 6;
  opacity: 0.96;
  transform: translate3d(0, var(--drag-offset, 0px), 0) scale(1.012);
  box-shadow:
    0 14px 32px rgba(0, 0, 0, 0.24),
    0 3px 10px color-mix(in srgb, var(--np-primary, var(--md-primary)) 14%, transparent);
  transition:
    box-shadow 180ms cubic-bezier(0.2, 0, 0, 1),
    opacity 180ms cubic-bezier(0.2, 0, 0, 1);
}

.qi-group.drag-under-glass {
  will-change: filter, opacity;
}

.qi-group.drag-under-glass-active {
  filter: blur(2px) saturate(0.85);
  opacity: 0.72;
}

.qi-group.landing {
  animation: qi-drag-landing 320ms cubic-bezier(0.2, 0, 0, 1) both;
}

.qi-group.drag-over-before {
  transform: translate3d(0, 5px, 0);
}

.qi-group.drag-over-after {
  transform: translate3d(0, -5px, 0);
}

.qi-item.dragging,
.queue-item.dragging {
  z-index: 6;
  opacity: 0.96;
  transform: translate3d(0, var(--drag-offset, 0px), 0) scale(1.012);
  background: color-mix(in srgb, var(--md-surface-container-highest) 18%, transparent);
  box-shadow:
    0 14px 32px rgba(0, 0, 0, 0.22),
    0 3px 10px color-mix(in srgb, var(--np-primary, var(--md-primary)) 12%, transparent);
  transition:
    background 180ms cubic-bezier(0.2, 0, 0, 1),
    box-shadow 180ms cubic-bezier(0.2, 0, 0, 1),
    opacity 180ms cubic-bezier(0.2, 0, 0, 1);

  &::before {
    content: '';
    position: absolute;
    inset: 0;
    border-radius: inherit;
    pointer-events: none;
    z-index: -1;
    opacity: 0;
    background: color-mix(in srgb, var(--md-surface-container-highest) 34%, transparent);
    box-shadow:
      inset 0 1px 0 rgba(255, 255, 255, 0.3),
      inset 0 -1px 0 rgba(255, 255, 255, 0.1);
    backdrop-filter: blur(0) saturate(1);
    -webkit-backdrop-filter: blur(0) saturate(1);
    transition:
      opacity 180ms cubic-bezier(0.2, 0, 0, 1),
      backdrop-filter 180ms cubic-bezier(0.2, 0, 0, 1),
      -webkit-backdrop-filter 180ms cubic-bezier(0.2, 0, 0, 1);
  }
}

.qi-item.dragging.glass-active::before,
.queue-item.dragging.glass-active::before {
  opacity: 1;
  backdrop-filter: blur(22px) saturate(1.35);
  -webkit-backdrop-filter: blur(22px) saturate(1.35);
}

.qi-item.drag-under-glass,
.queue-item.drag-under-glass {
  will-change: filter, opacity;
}

.qi-item.drag-under-glass-active,
.queue-item.drag-under-glass-active {
  filter: blur(2px) saturate(0.85);
  opacity: 0.72;
}

.qi-item.landing,
.queue-item.landing {
  animation: qi-drag-landing 320ms cubic-bezier(0.2, 0, 0, 1) both;
}

.qi-item.drag-over-before,
.queue-item.drag-over-before {
  transform: translate3d(0, 5px, 0);
}

.qi-item.drag-over-after,
.queue-item.drag-over-after {
  transform: translate3d(0, -5px, 0);
}

.queue-drop-indicator {
  position: absolute;
  top: 0;
  left: 8px;
  right: 8px;
  z-index: 4;
  height: 3px;
  border-radius: var(--radius-full, 999px);
  background: color-mix(in srgb, var(--mov-gold, var(--md-primary)) 90%, white);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--mov-gold, var(--md-primary)) 16%, transparent);
  opacity: 0;
  pointer-events: none;
  transition:
    transform 170ms cubic-bezier(0.2, 0, 0, 1),
    opacity 120ms ease-out;

  &.visible {
    opacity: 1;
  }

  &.snap {
    transition: opacity 120ms ease-out;
  }
}

@keyframes qi-drag-landing {
  0% {
    box-shadow:
      0 14px 32px rgba(0, 0, 0, 0.22),
      0 3px 10px color-mix(in srgb, var(--np-primary, var(--md-primary)) 12%, transparent);
  }
  100% {
    box-shadow: none;
  }
}

/* 响应式：中等窗口隐藏悬停快速移除，保留「…」菜单与拖动手柄 */
@media (max-width: 1000px) {
  .qi-embedded-wrap .qi-remove {
    display: none;
  }
  .qi-clear-btn {
    font-size: 12px;
    gap: 3px;
    padding: 0 4px;
  }
  .qi-embedded-wrap .qi-drag-handle,
  .qi-embedded-wrap .qi-more {
    width: 26px;
    height: 26px;
  }
}

@media (min-width: 821px) and (max-height: 720px) {
  .qi-embedded-toolbar {
    min-height: 36px;
  }
  .qi-item {
    min-height: 38px;
  }
}

/* 响应式：小窗 (<= 820px) 紧凑排布；若与章节并排则隐藏拖动手柄与清空图标以留出曲名空间 */
@media (max-width: 820px) {
  .qi-embedded-toolbar {
    min-height: 36px;
    gap: 4px;
    padding: 0 3px;
  }
  .qi-heading {
    font-size: 15px;
  }
  .qi-embedded-count {
    font-size: 12px;
  }
  .qi-list {
    scroll-padding-top: 40px;
  }
  .qi-group-header {
    gap: 8px;
    padding: 4px 6px;
  }
  .qi-group-cover {
    width: 28px;
    height: 28px;
  }
  .qi-group-title {
    font-size: 12px;
    line-height: 17px;
  }
  .qi-group-sub,
  .qi-show-parts {
    font-size: 11px;
    line-height: 15px;
  }
  .qi-item {
    gap: 7px;
    min-height: 34px;
    padding: 2px 2px 2px 5px;

    &.qi-item--grouped {
      margin-left: 6px;
      width: calc(100% - 6px);
    }
  }
  .qi-part-num {
    width: 22px;
    font-size: 12px;
  }
  .qi-cover {
    width: 25px;
    height: 25px;
  }
  .qi-title {
    font-size: 12px;
  }
  .qi-duration {
    font-size: 11.5px;
  }
  .qi-group + .qi-group,
  .qi-item + .qi-group,
  .qi-group + .qi-item {
    margin-top: 2px;
  }

  .qi-compact-chapters .qi-drag-handle {
    display: none;
  }
  .qi-compact-chapters .qi-embedded-toolbar {
    gap: 3px;
  }
  .qi-compact-chapters .qi-clear-btn {
    padding: 0 3px;
  }
  .qi-compact-chapters .qi-clear-icon {
    display: none;
  }
  .qi-compact-chapters .mov-queue-filter {
    font-size: 12px;
    padding: 4px 6px;
  }
}

/* 2. 独立浮层抽屉模式 */
.queue-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.4);
  z-index: 250;
  display: flex;
  justify-content: flex-end;
}

.queue-panel {
  width: 380px;
  max-width: 90vw;
  height: 100%;
  background: var(--md-surface-container);
  display: flex;
  flex-direction: column;
  box-shadow: -4px 0 24px rgba(0, 0, 0, 0.3);
  animation: slide-in 250ms var(--ease-decelerate);
}

@keyframes slide-in {
  from { transform: translateX(100%); }
  to { transform: translateX(0); }
}

.queue-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 16px 20px;
  border-bottom: 1px solid var(--md-outline-variant);
  flex-shrink: 0;

  h3 {
    font-size: 18px;
    font-weight: 600;
  }
}

.queue-count {
  font-size: 12px;
  font-weight: 600;
  color: var(--md-on-primary);
  background: var(--md-primary);
  padding: 2px 8px;
  border-radius: var(--radius-full);
  min-width: 24px;
  text-align: center;
}

.queue-clear {
  font-size: 12px;
  font-weight: 500;
  color: var(--md-error, #ffb4ab);
  background: transparent;
  border: 0;
  cursor: pointer;
  padding: 6px 10px;
  border-radius: var(--radius-full);
  transition: background var(--duration-short);

  &:hover { background: color-mix(in srgb, var(--md-error, #ffb4ab) 10%, transparent); }
}

.queue-close {
  width: 36px;
  height: 36px;
  border-radius: var(--radius-full);
  border: 0;
  background: transparent;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  cursor: pointer;
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-high); }
}

.queue-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex: 1;
  gap: 10px;
  color: var(--md-on-surface-variant);
  font-size: 14px;
}

.queue-list {
  position: relative;
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
  scroll-padding-top: 56px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px;

  &.is-dragging {
    user-select: none;
  }
}

.queue-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: var(--mov-radius-row, var(--radius-sm));
  cursor: pointer;
  transition: background var(--duration-short), transform 170ms cubic-bezier(0.2, 0, 0, 1);

  &:hover { background: var(--md-surface-container-high); }
  &.active { background: color-mix(in srgb, var(--md-primary) 10%, transparent); }
  &.active .qi-title,
  &.active .qi-part-num { color: var(--md-primary); font-weight: 600; }

  &.queue-item--grouped {
    margin-left: 12px;
    width: calc(100% - 12px);
  }
}

/* 3. 清空队列二次确认弹窗 */
.qi-clear-backdrop {
  z-index: 1200;
  background: rgba(9, 6, 5, 0.62);
}

.qi-clear-dialog {
  width: min(390px, 88vw);
  padding: 22px 24px;
  border-radius: 12px;
  border: 1px solid color-mix(in srgb, var(--mov-text) 16%, transparent);

  &--dark {
    --mov-surface: #242424;
    --mov-text: #f4f2ee;
    --mov-sub: rgba(244, 242, 238, 0.68);
    --mov-hover: rgba(255, 255, 255, 0.1);
    --mov-gold: var(--mov-cover-primary, var(--mov-accent, #ffbc83));
    background: #242424;
    color: #f4f2ee;
    border-color: rgba(255, 255, 255, 0.16);
    box-shadow: 0 12px 38px rgba(0, 0, 0, 0.62);
  }

  h2 {
    margin: 0 0 12px;
    font: 600 20px/1.3 var(--mov-serif, Georgia, "Noto Serif CJK SC", serif);
    color: var(--mov-text);
  }
}

.qi-clear-detail {
  margin: 0;
  font-size: 14px;
  line-height: 1.65;
  color: var(--mov-text);
}

.qi-clear-note {
  margin: 8px 0 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--mov-sub);
}

.qi-clear-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 22px;
}

.qi-dialog-btn {
  padding: 8px 17px;
  border: 1px solid color-mix(in srgb, var(--mov-text) 28%, transparent);
  border-radius: 7px;
  background: transparent;
  color: var(--mov-text);
  font: inherit;
  font-size: 13.5px;
  cursor: pointer;
  transition: background 140ms, filter 140ms;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.1));
  }

  &:focus-visible {
    outline: 2px solid var(--mov-gold, var(--md-primary));
    outline-offset: 2px;
  }

  &--danger {
    background: var(--md-error);
    color: var(--md-on-error);
    border-color: transparent;
    font-weight: 600;

    &:hover {
      filter: brightness(1.06);
    }
  }
}
</style>
