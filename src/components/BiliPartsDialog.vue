<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  fetchBiliVideoPages,
  extractTrackBvid,
  extractVideoTitle,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import type { TrackInfo } from '@/stores/player'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'

const props = defineProps<{
  open: boolean
  video: any | null
  initialSelectAll?: boolean
}>()

const emit = defineEmits<{
  'update:open': [value: boolean]
  'play-part': [page: BiliVideoPageItem, allPages: BiliVideoPageItem[]]
  'play-all': [allPages: BiliVideoPageItem[]]
  'add-to-playlist': [pages: BiliVideoPageItem[]]
}>()

const { t } = useI18n()

const pages = ref<BiliVideoPageItem[]>([])
const isLoading = ref(false)
const selectedPages = ref<Set<number>>(new Set())

watch(
  () => [props.open, props.video],
  async ([open, video]) => {
    if (!open || !video) {
      pages.value = []
      selectedPages.value = new Set()
      return
    }

    const bvid = extractTrackBvid(video) || String(video.id || '').replace(/^bilibili:/, '')
    if (!bvid) return

    isLoading.value = true
    pages.value = []
    selectedPages.value = new Set()

    try {
      const result = await fetchBiliVideoPages(bvid)
      pages.value = result
      if (props.initialSelectAll) {
        selectedPages.value = new Set(result.map(p => p.page))
      }
    } finally {
      isLoading.value = false
    }
  },
  { immediate: true },
)

const allSelected = computed(() => {
  return pages.value.length > 0 && selectedPages.value.size === pages.value.length
})

function toggleSelectAll() {
  if (allSelected.value) {
    selectedPages.value = new Set()
  } else {
    selectedPages.value = new Set(pages.value.map(p => p.page))
  }
}

function toggleSelect(pageNo: number) {
  const next = new Set(selectedPages.value)
  if (next.has(pageNo)) {
    next.delete(pageNo)
  } else {
    next.add(pageNo)
  }
  selectedPages.value = next
}

function onPartClick(page: BiliVideoPageItem) {
  emit('play-part', page, pages.value)
  emit('update:open', false)
}

function onPlayAllClick() {
  emit('play-all', pages.value)
  emit('update:open', false)
}

function onAddToPlaylistClick() {
  const selected = pages.value.filter(p => selectedPages.value.has(p.page))
  if (selected.length === 0) return
  emit('add-to-playlist', selected)
  emit('update:open', false)
}

function close() {
  emit('update:open', false)
}

const videoTitle = computed(() => {
  if (!props.video) return ''
  return extractVideoTitle(props.video) || props.video.title || ''
})
</script>

<template>
  <Teleport to="body">
    <Transition name="parts-dialog-fade">
      <div v-if="props.open" class="bpd-overlay" @click="close">
        <div class="bpd-modal" @click.stop>
          <!-- 弹窗顶栏 -->
          <div class="bpd-header">
            <div class="bpd-header-title">
              <span class="material-symbols-rounded bpd-icon">video_library</span>
              <div class="bpd-title-text">
                <h3>{{ videoTitle }}</h3>
                <span class="bpd-count">
                  {{ pages.length > 0 ? `共 ${pages.length} 个分P` : '分P读取中...' }}
                </span>
              </div>
            </div>
            <button class="bpd-close-btn" @click="close">
              <span class="material-symbols-rounded">close</span>
            </button>
          </div>

          <!-- 操作条 -->
          <div v-if="pages.length > 1" class="bpd-actions">
            <button class="bpd-btn bpd-btn--primary" @click="onPlayAllClick">
              <span class="material-symbols-rounded">play_arrow</span>
              <span>全部播放</span>
            </button>
            <button class="bpd-btn" @click="toggleSelectAll">
              <span class="material-symbols-rounded">
                {{ allSelected ? 'check_box' : 'check_box_outline_blank' }}
              </span>
              <span>{{ allSelected ? '取消全选' : '全选' }}</span>
            </button>
            <button
              class="bpd-btn"
              :disabled="selectedPages.size === 0"
              @click="onAddToPlaylistClick"
            >
              <span class="material-symbols-rounded">playlist_add</span>
              <span>{{ selectedPages.size > 0 ? `加入歌单 (${selectedPages.size})` : '加入歌单' }}</span>
            </button>
          </div>

          <!-- 列表区 -->
          <div v-if="isLoading" class="bpd-loading">
            <span class="material-symbols-rounded spinning">progress_activity</span>
            <span>正在读取分P与时长...</span>
          </div>

          <div v-else-if="pages.length === 0" class="bpd-empty">
            <p>未能读取到分P信息</p>
          </div>

          <div v-else class="bpd-list">
            <div
              v-for="page in pages"
              :key="page.cid"
              class="bpd-item"
              @click="onPartClick(page)"
            >
              <label class="bpd-checkbox-wrap" @click.stop>
                <input
                  type="checkbox"
                  :checked="selectedPages.has(page.page)"
                  @change="toggleSelect(page.page)"
                />
              </label>
              <span class="bpd-num">P{{ page.page }}</span>
              <span class="bpd-item-title">{{ page.part || `第 ${page.page} 部分` }}</span>
              <span class="bpd-item-duration">{{ formatDuration(page.duration * 1000) }}</span>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped lang="scss">
.bpd-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.65);
  backdrop-filter: blur(8px);
  z-index: 1100;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.bpd-modal {
  width: min(100%, 640px);
  max-height: 80vh;
  background: var(--md-surface-container, #221f26);
  border: 1px solid var(--md-outline-variant, rgba(255, 255, 255, 0.12));
  border-radius: 20px;
  box-shadow: 0 16px 40px rgba(0, 0, 0, 0.5);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.bpd-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.bpd-header-title {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1;
  min-width: 0;
}

.bpd-icon {
  font-size: 24px;
  color: var(--md-primary, #9d8df0);
  flex-shrink: 0;
}

.bpd-title-text {
  flex: 1;
  min-width: 0;

  h3 {
    font-size: 15px;
    font-weight: 600;
    color: #fff;
    margin: 0 0 2px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.bpd-count {
  font-size: 11.5px;
  color: var(--md-on-surface-variant, rgba(255, 255, 255, 0.6));
}

.bpd-close-btn {
  border: none;
  background: transparent;
  color: rgba(255, 255, 255, 0.6);
  cursor: pointer;
  padding: 6px;
  border-radius: 50%;
  display: flex;

  &:hover {
    background: rgba(255, 255, 255, 0.1);
    color: #fff;
  }
}

.bpd-actions {
  display: flex;
  gap: 8px;
  padding: 12px 20px 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
}

.bpd-btn {
  border: 1px solid rgba(255, 255, 255, 0.15);
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  border-radius: 8px;
  padding: 6px 12px;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;

  &:hover {
    background: rgba(255, 255, 255, 0.14);
  }

  &--primary {
    background: var(--md-primary, #6750a4);
    border-color: transparent;
  }

  &:disabled {
    opacity: 0.35;
    cursor: not-allowed;
  }

  .material-symbols-rounded {
    font-size: 16px;
  }
}

.bpd-loading,
.bpd-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 48px 20px;
  color: rgba(255, 255, 255, 0.6);
  font-size: 13px;
}

.bpd-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 8px 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.bpd-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 120ms;

  &:hover {
    background: rgba(255, 255, 255, 0.08);
  }
}

.bpd-checkbox-wrap {
  display: flex;
  align-items: center;
  cursor: pointer;

  input[type="checkbox"] {
    cursor: pointer;
    accent-color: var(--md-primary, #9d8df0);
    width: 16px;
    height: 16px;
  }
}

.bpd-num {
  font-size: 11px;
  font-weight: 700;
  color: var(--md-primary, #9d8df0);
  background: rgba(157, 141, 240, 0.15);
  padding: 1px 6px;
  border-radius: 4px;
  flex-shrink: 0;
}

.bpd-item-title {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.9);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.bpd-item-duration {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.5);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.parts-dialog-fade-enter-active,
.parts-dialog-fade-leave-active {
  transition: opacity 180ms ease;
}
.parts-dialog-fade-enter-from,
.parts-dialog-fade-leave-to {
  opacity: 0;
}
</style>
