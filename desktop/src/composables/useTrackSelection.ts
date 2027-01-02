import { computed, ref, type ComputedRef, type Ref } from 'vue'
import { extractTrackCid } from '../modules/sourceInspector/identity.ts'

export interface SelectableTrackItem {
  id: string
  playlistKey?: string
  album?: string
  syncPayload?: Record<string, unknown> | null
}

export function trackSelectionKey(item: SelectableTrackItem): string {
  const playlistKey = item.playlistKey?.trim()
  if (playlistKey) return playlistKey
  const cid = extractTrackCid(item)
  if (cid && cid > 0) return `${item.id}#cid:${cid}`
  return item.id
}

export function useTrackSelection<T extends SelectableTrackItem>(
  allItems: Ref<T[]>,
  visibleItems: ComputedRef<T[]> | Ref<T[]>,
  {
    keepModeWhenEmpty = false,
    getKey = trackSelectionKey,
  }: {
    keepModeWhenEmpty?: boolean
    getKey?: (item: T) => string
  } = {},
) {
  const selectionMode = ref(false)
  const selectedIds = ref<Set<string>>(new Set())
  const resolveKey = (target: string | T) => (typeof target === 'string' ? target : getKey(target))
  const selectedItems = computed(() => allItems.value.filter(item => selectedIds.value.has(getKey(item))))
  const visibleSelectedCount = computed(() => visibleItems.value.filter(item => selectedIds.value.has(getKey(item))).length)
  const allVisibleSelected = computed(() => visibleItems.value.length > 0 && visibleSelectedCount.value === visibleItems.value.length)

  function isSelected(item: T): boolean {
    return selectedIds.value.has(getKey(item))
  }

  function enterSelectionMode(item?: T) {
    selectionMode.value = true
    if (item) {
      selectedIds.value = new Set(selectedIds.value).add(getKey(item))
    }
  }

  function leaveSelectionMode() {
    selectionMode.value = false
    selectedIds.value = new Set()
  }

  function toggleSelected(target: string | T) {
    const key = resolveKey(target)
    const next = new Set(selectedIds.value)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    selectedIds.value = next
    if (!keepModeWhenEmpty && selectionMode.value && next.size === 0) selectionMode.value = false
  }

  function toggleSelectAllVisible() {
    const next = new Set(selectedIds.value)
    if (allVisibleSelected.value) {
      for (const item of visibleItems.value) next.delete(getKey(item))
    } else {
      for (const item of visibleItems.value) next.add(getKey(item))
    }
    selectedIds.value = next
    if (next.size > 0) selectionMode.value = true
  }

  function invertSelectionVisible() {
    const next = new Set(selectedIds.value)
    for (const item of visibleItems.value) {
      const key = getKey(item)
      if (next.has(key)) next.delete(key)
      else next.add(key)
    }
    selectedIds.value = next
    selectionMode.value = next.size > 0 || (keepModeWhenEmpty && selectionMode.value)
  }

  function pruneSelection() {
    const validIds = new Set(allItems.value.map(item => getKey(item)))
    selectedIds.value = new Set([...selectedIds.value].filter(id => validIds.has(id)))
    if ((!keepModeWhenEmpty || !validIds.size) && selectionMode.value && selectedIds.value.size === 0) selectionMode.value = false
  }

  return {
    selectionMode,
    selectedIds,
    selectedItems,
    visibleSelectedCount,
    allVisibleSelected,
    itemKey: getKey,
    isSelected,
    enterSelectionMode,
    leaveSelectionMode,
    toggleSelected,
    toggleSelectAllVisible,
    invertSelectionVisible,
    pruneSelection,
  }
}
