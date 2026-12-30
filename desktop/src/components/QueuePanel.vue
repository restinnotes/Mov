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
import { groupConsecutiveBiliRuns, type BiliQueueRow } from '@/modules/playback/biliParts'

const props = defineProps<{
  /** 嵌入右栏 Tab 时为 true：去掉抽屉定位/遮罩/关闭按钮，完全撑开透明嵌入 */
  embedded?: boolean
}>()

const emit = defineEmits<{ close: [] }>()
const router = useRouter()
const player = usePlayerStore()
const trackDownload = useTrackDownload()
const ws = useMovWorkspaceStore()
const toast = useToastStore()
const classical = useClassicalCatalogStore()
const { t } = useI18n()

const queueListRef = ref<HTMLElement | null>(null)

function scrollToCurrent(behavior: ScrollBehavior = 'auto') {
  const el = queueListRef.value?.querySelector('.qi-item.active, .queue-item.active')
  if (el) el.scrollIntoView({ block: 'nearest', behavior })
}

onMounted(() => {
  if (!props.embedded) {
    document.addEventListener('keydown', handleEscKeydown)
  }
  // 打开即定位到当前播放项，不再固定在列表顶部
  void nextTick(() => scrollToCurrent())
})

onUnmounted(() => {
  if (!props.embedded) {
    document.removeEventListener('keydown', handleEscKeydown)
  }
})

watch(
  () => player.queueIndex,
  () => {
    void nextTick(() => scrollToCurrent('smooth'))
  },
)

const collapsedGroups = ref<Set<string>>(new Set())
function toggleGroup(groupKey: string) {
  const next = new Set(collapsedGroups.value)
  if (next.has(groupKey)) {
    next.delete(groupKey)
  } else {
    next.add(groupKey)
  }
  collapsedGroups.value = next
}

function queueTrackDisplay(track: TrackInfo) {
  const fields = classical.displayForTrack(track)
  const credit = classicalRecordingCredit(track)
  const row = classicalRecordingRowText(fields, {
    fallbackPerformer: credit.performer,
    uploader: credit.uploader,
  })
  const performer = row.performer?.toLowerCase() === credit.uploader?.toLowerCase() ? null : row.performer
  const metaParts = [row.composer, performer, row.recordingInfo].filter((s): s is string => Boolean(s))
  return {
    title: row.title || track.title,
    meta: metaParts.join(' · ') || credit.platform || '',
    composer: row.composer || '',
    catalogue: fields.catalogue || '',
    performer: performer || '',
  }
}

const query = ref('')
const allRows = computed(() => groupConsecutiveBiliRuns(player.queue))
const groupFirstIndexByKey = computed(() => {
  const map = new Map<string, number>()
  for (const row of allRows.value) {
    if (row.type === 'group') map.set(row.groupKey, row.firstQueueIndex)
  }
  return map
})

function queuePartLabel(row: Extract<BiliQueueRow, { type: 'song' }>): string | null {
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
const queueRows = computed(() => {
  const word = query.value.trim()
  if (!word) return allRows.value
  const found = new Set<string>()
  const songs = allRows.value.filter(r => {
    if (r.type !== 'song') return false
    const p = storedPart(r.track)
    const d = queueTrackDisplay(r.track)
    const match = classical.matchesQuery(word, r.track, [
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
  const visible = new Set(songs)
  return allRows.value.filter(r => r.type === 'group' ? found.has(r.groupKey) : visible.has(r))
})
function locate() {
  query.value=''
  const row = allRows.value.find(r=>r.type==='song' && r.queueIndex === player.queueIndex)
  if (row?.type === 'song' && row.groupKey && collapsedGroups.value.has(row.groupKey)) toggleGroup(row.groupKey)
  void nextTick(()=>scrollToCurrent())
}

// ESC 只在浮层模式消费事件
function handleEscKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || event.defaultPrevented) return
  event.preventDefault()
  emit('close')
}

const queueContextMenuOpen = ref(false)
const queueContextMenuPosition = ref<ContextMenuPosition>({ x: 0, y: 0 })
const queueContextMenuIndex = ref(-1)
const menuTarget = ref<TrackInfo | null>(null)

const queueContextMenuItems = computed<readonly ContextMenuItem[]>(() => {
  const targetTrack = queueContextMenuIndex.value >= 0 ? player.queue[queueContextMenuIndex.value] : null
  if (!targetTrack) return []

  return [
    createContextMenuItem(t('player.play_all'), {
      id: 'play',
      icon: 'play_arrow',
    }),
    createContextMenuItem(t('player.play_next'), {
      id: 'play-next',
      icon: 'queue_play_next',
    }),
    createContextMenuItem(t('player.add_to_queue'), {
      id: 'queue-end',
      icon: 'add_to_queue',
    }),
    ...(isNeteaseTrack(targetTrack)
      ? [
          createContextMenuItem('查看专辑', { id: 'view-album', icon: 'album' }),
          createContextMenuItem('查看歌手', { id: 'view-artist', icon: 'person' }),
        ]
      : []),
    ...(hasExternalVideo(targetTrack) ? [createContextMenuItem(externalVideoLabel(targetTrack), {id:'original', icon:'open_in_new'})] : []),
    ...trackDownload.menuItems(targetTrack),
    createContextMenuSeparator('queue-actions'),
    createContextMenuItem(t('common.delete'), {
      id: 'remove',
      icon: 'delete',
      danger: true,
    }),
  ]
})

function playFromQueue(index: number) {
  player.jumpTo(index)
}

function removeFromQueue(index: number) {
  player.removeFromQueue(index)
}

function clearQueue() {
  player.clearQueue()
}

function openQueueContextMenu(event: MouseEvent, index: number) {
  const target = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  const rect = target?.getBoundingClientRect()
  const isMoreButton = event.type === 'click' && rect

  queueContextMenuPosition.value = isMoreButton
    ? { x: rect.right, y: rect.bottom }
    : { x: event.clientX, y: event.clientY }
  menuTarget.value = player.queue[index] ?? null
  queueContextMenuIndex.value = index
  queueContextMenuOpen.value = true
}

function closeQueueContextMenu() {
  queueContextMenuOpen.value = false
  queueContextMenuIndex.value = -1
}

function handleQueueContextMenuClick(item: ContextMenuActionItem) {
  const track = menuTarget.value
  if (!track) return
  const index = player.queue.indexOf(track)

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
    case 'original': void openExternalVideo(track); break
    case 'play':
      player.jumpTo(index)
      break
    case 'play-next':
      player.addToQueueNext(track)
      break
    case 'queue-end':
      player.addToQueueEnd(track)
      break
    case 'remove':
      if (index >= 0) removeFromQueue(index)
      break
  }
}
</script>

<template>
  <!-- 1. 嵌入右栏 Tab 模式：100% 撑开，透明背景，与 SourceInspector / 播放页完全融为一体 -->
  <div v-if="props.embedded" class="qi-embedded-wrap">
    <div class="qi-embedded-toolbar">
      <strong>播放队列</strong><span class="qi-embedded-count">{{ player.queueIndex >= 0 ? player.queueIndex+1 : 0 }} / {{ player.queue.length }}</span>
      <div style="flex: 1" />
      <input v-model="query" class="mov-queue-filter" type="search" aria-label="搜索队列" placeholder="搜索队列" />
      <button class="qi-clear-btn" @click="locate" aria-label="定位当前项" title="定位当前项"><span class="material-symbols-rounded">my_location</span></button>
      <button v-if="player.canRestoreQueue" class="qi-clear-btn" title="恢复上一个播放队列" aria-label="恢复上一个播放队列" @click="player.restorePreviousQueue()">
        <span class="material-symbols-rounded">restore</span>
      </button>
      <button v-if="player.queue.length > 0" class="qi-clear-btn" @click="clearQueue">
        <span class="material-symbols-rounded">delete_sweep</span>
        <span>{{ t('player.clear_queue') }}</span>
      </button>
    </div>

    <div v-if="player.queue.length === 0" class="qi-empty">
      <span class="material-symbols-rounded">queue_music</span>
      <p>{{ t('player.no_queue') }}</p>
    </div>

    <p v-else-if="query && !queueRows.length" class="qi-empty">没有匹配的队列项目</p>
    <div v-else ref="queueListRef" class="qi-list">
      <template v-for="row in queueRows" :key="row.type === 'group' ? row.groupKey : row.track.id + row.queueIndex">
        <!-- 分 P 合集大标题（仅合集头显示封面，子分 P 不重复显示封面，对齐手机端） -->
        <div
          v-if="row.type === 'group'"
          class="qi-group-header"
          @click="toggleGroup(row.groupKey)"
        >
          <div class="qi-group-cover">
            <BilibiliCoverImage v-if="row.coverUrl" :src="row.coverUrl" loading="lazy">
              <span class="material-symbols-rounded filled">music_note</span>
            </BilibiliCoverImage>
            <span v-else class="material-symbols-rounded filled">music_note</span>
            <MovSourceMark source="bilibili" badge />
          </div>
          <div class="qi-group-copy">
            <span class="qi-group-title" :title="row.title">{{ row.title }}</span>
            <span class="qi-group-sub">
              {{ row.count }} P<template v-if="row.totalDurationMs > 0"> · {{ formatDuration(row.totalDurationMs) }}</template>
            </span>
          </div>
          <span class="material-symbols-rounded qi-group-arrow">
            {{ collapsedGroups.has(row.groupKey) ? 'chevron_right' : 'expand_more' }}
          </span>
        </div>

        <!-- 歌曲行 -->
        <div
          v-else-if="query || !row.groupKey || !collapsedGroups.has(row.groupKey)"
          class="qi-item"
          :class="{
            active: row.queueIndex === player.queueIndex,
            'qi-item--grouped': Boolean(row.groupKey),
          }"
          @click="playFromQueue(row.queueIndex)"
          @contextmenu.prevent.stop="openQueueContextMenu($event, row.queueIndex)"
        >
          <div v-if="row.groupKey" class="qi-index">
            <div v-if="row.queueIndex === player.queueIndex && player.isPlaying" class="equalizer-bars">
              <span class="bar" /><span class="bar" /><span class="bar" />
            </div>
            <span v-else class="qi-num">{{ queuePartLabel(row) }}</span>
          </div>
          <div v-if="!row.groupKey" class="qi-cover">
            <BilibiliCoverImage v-if="row.track.coverUrl" :src="row.track.coverUrl" loading="lazy">
              <span class="material-symbols-rounded filled">music_note</span>
            </BilibiliCoverImage>
            <span v-else class="material-symbols-rounded filled">music_note</span>
            <MovSourceMark :source="resolveTrackSource(row.track)" badge />
          </div>
          <div class="qi-info">
            <div class="qi-title-row">
              <span class="qi-title" :title="row.track.title">{{ queueTrackDisplay(row.track).title }}</span>
              <NeteaseVipBadge :track="row.track" />
            </div>
            <div v-if="queueTrackDisplay(row.track).meta || (!row.groupKey && ungroupedPartLabel(row.track))" class="qi-meta">
              <span v-if="!row.groupKey && ungroupedPartLabel(row.track)">{{ ungroupedPartLabel(row.track) }}<template v-if="queueTrackDisplay(row.track).meta"> · </template></span>{{ queueTrackDisplay(row.track).meta }}
            </div>
          </div>
          <div class="qi-duration">{{ formatDuration(row.track.durationMs) }}</div>
          <button class="qi-more" :title="t('player.more_options')" @click.stop="openQueueContextMenu($event, row.queueIndex)">
            <span class="material-symbols-rounded">more_vert</span>
          </button>
          <button class="qi-remove" @click.stop="removeFromQueue(row.queueIndex)">
            <span class="material-symbols-rounded">close</span>
          </button>
        </div>
      </template>
    </div>

    <ContextMenu
      v-model:open="queueContextMenuOpen"
      :x="queueContextMenuPosition.x"
      :y="queueContextMenuPosition.y"
      :items="queueContextMenuItems"
      @click="handleQueueContextMenuClick"
      @close="closeQueueContextMenu"
    />
  </div>

  <!-- 2. 普通浮层抽屉模式 (非嵌入时作为独立弹窗使用) -->
  <div v-else class="queue-overlay" @click.self="emit('close')">
    <div class="queue-panel">
      <header class="queue-header">
        <h3>{{ t('player.queue') }}</h3>
        <span class="queue-count">{{ player.queue.length }}</span>
        <div style="flex: 1" />
        <button v-if="player.canRestoreQueue" class="queue-clear" title="恢复上一个播放队列" aria-label="恢复上一个播放队列" @click="player.restorePreviousQueue()">
          <span class="material-symbols-rounded">restore</span>
        </button>
        <button v-if="player.queue.length > 0" class="queue-clear" @click="clearQueue">
          {{ t('player.clear_queue') }}
        </button>
        <button class="queue-close" @click="emit('close')">
          <span class="material-symbols-rounded">close</span>
        </button>
      </header>

      <div v-if="player.queue.length === 0" class="queue-empty">
        <span class="material-symbols-rounded" style="font-size: 36px; opacity: 0.2">queue_music</span>
        <p>{{ t('player.no_queue') }}</p>
      </div>

      <div v-else ref="queueListRef" class="queue-list">
        <template v-for="row in queueRows" :key="row.type === 'group' ? row.groupKey : row.track.id + row.queueIndex">
          <div
            v-if="row.type === 'group'"
            class="qi-group-header"
            @click="toggleGroup(row.groupKey)"
          >
            <div class="qi-group-cover">
              <BilibiliCoverImage v-if="row.coverUrl" :src="row.coverUrl" loading="lazy">
                <span class="material-symbols-rounded filled">music_note</span>
              </BilibiliCoverImage>
              <span v-else class="material-symbols-rounded filled">music_note</span>
              <MovSourceMark source="bilibili" badge />
            </div>
            <div class="qi-group-copy">
              <span class="qi-group-title" :title="row.title">{{ row.title }}</span>
              <span class="qi-group-sub">
                {{ row.count }} P<template v-if="row.totalDurationMs > 0"> · {{ formatDuration(row.totalDurationMs) }}</template>
              </span>
            </div>
            <span class="material-symbols-rounded qi-group-arrow">
              {{ collapsedGroups.has(row.groupKey) ? 'chevron_right' : 'expand_more' }}
            </span>
          </div>

          <div
            v-else-if="query || !row.groupKey || !collapsedGroups.has(row.groupKey)"
            class="queue-item"
            :class="{
              active: row.queueIndex === player.queueIndex,
              'queue-item--grouped': Boolean(row.groupKey),
            }"
            @click="playFromQueue(row.queueIndex)"
            @contextmenu.prevent.stop="openQueueContextMenu($event, row.queueIndex)"
          >
            <div v-if="row.groupKey" class="qi-index">
              <div v-if="row.queueIndex === player.queueIndex && player.isPlaying" class="equalizer-bars"><span class="bar"/><span class="bar"/><span class="bar"/></div>
              <span v-else class="qi-num">{{ queuePartLabel(row) }}</span>
            </div>
            <div v-if="!row.groupKey" class="qi-cover">
              <BilibiliCoverImage v-if="row.track.coverUrl" :src="row.track.coverUrl" loading="lazy">
                <span class="material-symbols-rounded filled">music_note</span>
              </BilibiliCoverImage>
              <span v-else class="material-symbols-rounded filled">music_note</span>
              <MovSourceMark :source="resolveTrackSource(row.track)" badge />
            </div>
            <div class="qi-info">
              <div class="qi-title-row">
              <span class="qi-title" :title="row.track.title">{{ queueTrackDisplay(row.track).title }}</span>
              <NeteaseVipBadge :track="row.track" />
            </div>
              <div v-if="queueTrackDisplay(row.track).meta || (!row.groupKey && ungroupedPartLabel(row.track))" class="qi-meta">
                <span v-if="!row.groupKey && ungroupedPartLabel(row.track)">{{ ungroupedPartLabel(row.track) }}<template v-if="queueTrackDisplay(row.track).meta"> · </template></span>{{ queueTrackDisplay(row.track).meta }}
              </div>
            </div>
            <div class="qi-duration">{{ formatDuration(row.track.durationMs) }}</div>
            <button class="qi-more" :title="t('player.more_options')" @click.stop="openQueueContextMenu($event, row.queueIndex)">
              <span class="material-symbols-rounded">more_vert</span>
            </button>
            <button class="qi-remove" @click.stop="removeFromQueue(row.queueIndex)">
              <span class="material-symbols-rounded">close</span>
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
      @click="handleQueueContextMenuClick"
      @close="closeQueueContextMenu"
    />
  </div>
</template>

<style scoped lang="scss">
/* 1. 嵌入右栏模式 (100% 宽度，透明背景，样式完全对齐 SourceInspector) */
.qi-embedded-wrap {
  width: 100%;
  height: 100%;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: transparent;
  padding-right: 8px;
  box-sizing: border-box;
}

.qi-embedded-toolbar {
  display: flex;
  align-items: center;
  padding: 4px 4px 10px;
  flex-shrink: 0;
  border-bottom: 1px solid var(--md-outline-variant);
  margin-bottom: 6px;
}

.qi-embedded-count {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.qi-clear-btn {
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  font-size: 12px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border-radius: 6px;
  transition: background 150ms, color 150ms;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-gold, var(--md-primary));
  }

  .material-symbols-rounded {
    font-size: 16px;
  }
}

.qi-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex: 1;
  gap: 10px;
  color: var(--md-on-surface-variant);
  font-size: 13px;
  padding: 40px 0;

  .material-symbols-rounded {
    font-size: 32px;
  }
}

.qi-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 4px 0 24px 0;
  width: 100%;
}

.qi-group-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  margin: 8px 0 4px;
  cursor: pointer;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.06);
  user-select: none;
  width: 100%;
  box-sizing: border-box;
  transition: background 150ms;

  &:hover {
    background: rgba(255, 255, 255, 0.08);
  }

  .qi-group-cover {
    position: relative;
    width: 44px;
    height: 44px;
    border-radius: 7px;
    overflow: hidden;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    background: var(--mov-surface, rgba(255, 255, 255, 0.08));

    .material-symbols-rounded {
      font-size: 20px;
      color: var(--md-on-surface-variant);
    }
  }

  .qi-group-copy {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .qi-group-arrow {
    font-size: 18px;
    color: var(--md-on-surface-variant);
    flex-shrink: 0;
  }

  .qi-group-title {
    font-size: 13px;
    font-weight: 600;
    color: var(--md-on-surface);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .qi-group-sub {
    font-size: 11.5px;
    color: var(--md-on-surface-variant);
    font-variant-numeric: tabular-nums;
  }
}

.qi-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 150ms;
  width: 100%;
  box-sizing: border-box;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.06));
  }

  &.active {
    background: var(--mov-tint, rgba(255, 255, 255, 0.12));
    .qi-title {
      color: var(--mov-gold, var(--md-primary));
      font-weight: 600;
    }
  }

  &.qi-item--grouped {
    margin-left: 14px;
    padding-left: 10px;
    border-left: 2px solid var(--md-outline-variant);
    border-radius: 0 8px 8px 0;
    width: calc(100% - 14px);
  }
}

.qi-index {
  width: 24px;
  text-align: center;
  flex-shrink: 0;
}

.qi-num {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  font-weight: 500;
}

.qi-cover {
  position: relative;
  width: 36px;
  height: 36px;
  border-radius: 6px;
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--mov-surface, rgba(255, 255, 255, 0.08));

  .material-symbols-rounded {
    font-size: 18px;
    color: var(--md-on-surface-variant);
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
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qi-meta {
  font-size: 11px;
  color: var(--md-on-surface-variant);
  margin-top: 1px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.qi-duration {
  font-size: 12px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.qi-more,
.qi-remove {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
  background: transparent;
  border: none;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 150ms, color 150ms;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.1));
    color: var(--md-on-surface);
  }

  .material-symbols-rounded {
    font-size: 18px;
  }
}

/* 2. 独立浮层抽屉模式 (备用) */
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
  color: var(--md-error, #FFB4AB);
  padding: 6px 12px;
  border-radius: var(--radius-full);
  transition: background var(--duration-short);

  &:hover { background: color-mix(in srgb, var(--md-error, #FFB4AB) 10%, transparent); }
}

.queue-close {
  width: 36px;
  height: 36px;
  border-radius: var(--radius-full);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--md-on-surface-variant);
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
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.queue-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background var(--duration-short);

  &:hover { background: var(--md-surface-container-high); }
  &.active { background: color-mix(in srgb, var(--md-primary) 10%, transparent); }
  &.active .qi-title { color: var(--md-primary); }

  &.queue-item--grouped {
    margin-left: 14px;
    padding-left: 8px;
    border-left: 2px solid var(--md-outline-variant, rgba(255, 255, 255, 0.12));
    border-radius: 0 var(--radius-md) var(--radius-md) 0;
  }
}

/* 动效与等律条 */
.equalizer-bars {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 2px;
  height: 14px;
  width: 14px;
  margin: 0 auto;
}

.equalizer-bars .bar {
  width: 2.5px;
  background: var(--md-primary, #9d8df0);
  border-radius: 1px;
  animation: eq-bounce 1s ease-in-out infinite alternate;

  &:nth-child(1) { height: 60%; animation-delay: 0.1s; }
  &:nth-child(2) { height: 100%; animation-delay: 0.3s; }
  &:nth-child(3) { height: 40%; animation-delay: 0.2s; }
}

@keyframes eq-bounce {
  0% { transform: scaleY(0.3); }
  100% { transform: scaleY(1); }
}
.qi-embedded-toolbar { gap:8px; flex-wrap:wrap; }
.mov-queue-filter { width:clamp(72px,9vw,148px); min-width:0; font:inherit; font-size:13px; color:var(--np-on-surface,var(--md-on-surface)); border:1px solid var(--md-outline-variant); background:transparent; border-radius:5px; padding:5px 8px; }
.qi-embedded-wrap .qi-item.active { background:color-mix(in srgb,var(--np-primary,var(--md-primary)) 18%,transparent); }
.qi-embedded-wrap .qi-item.active .qi-title { color:var(--np-primary,var(--md-primary)); }
</style>
