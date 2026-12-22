<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  fetchBiliVideoPages,
  extractTrackBvid,
  extractVideoTitle,
  type BiliVideoPageItem,
} from '@/modules/playback/biliParts'
import { biliPartCatalogue } from '@/modules/classical/biliCredits'
import { createBiliVideoPartPresentation, type BiliVideoPartPresentation } from '@/modules/classical/presentation'
import { useClassicalCatalogStore } from '@/stores/classicalCatalog'
import { formatTrackDuration as formatDuration } from '@/utils/timeFormat'
import MovSourceMark from '@/components/mov/MovSourceMark.vue'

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

const classical = useClassicalCatalogStore()

const pages = ref<BiliVideoPageItem[]>([])
const isLoading = ref(false)
const selectedPages = ref<Set<number>>(new Set())
const query = ref('')
const showOriginalTitles = ref(false)

watch(
  () => [props.open, props.video],
  async ([open, video]) => {
    if (!open || !video) {
      pages.value = []
      selectedPages.value = new Set()
      query.value = ''
      showOriginalTitles.value = false
      return
    }

    const bvid = extractTrackBvid(video) || String(video.id || '').replace(/^bilibili:/, '')
    if (!bvid) return

    isLoading.value = true
    pages.value = []
    selectedPages.value = new Set()
    query.value = ''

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

const videoTitle = computed(() => {
  if (!props.video) return ''
  return extractVideoTitle(props.video) || props.video.title || ''
})

interface PartRow {
  page: BiliVideoPageItem
  presentation: BiliVideoPartPresentation
}

// 对齐手机端 BiliVideoPartsSheet：用相邻分P目录编号继承 + RecognitionEngine + ClassicalDisplayNormalizer 规范化每个分P
const allRows = computed<PartRow[]>(() => {
  const list = pages.value
  if (!list.length) return []
  const parent = videoTitle.value
  const titlesByPage = new Map<number, string>()
  for (const p of list) {
    if (p.page > 0) titlesByPage.set(p.page, p.part || '')
  }
  return list.map((page, index) => {
    const pageNumber = page.page > 0 ? page.page : index + 1
    const rawTitle = (page.part || '').trim() || `第 ${pageNumber} 部分`
    const inheritedCat = biliPartCatalogue(rawTitle, pageNumber, () => titlesByPage)
    const display = classical.displayForTitle(rawTitle, {
      parentTitle: parent,
      partIndex: pageNumber,
      partCatalogue: inheritedCat,
    })
    return {
      page,
      presentation: createBiliVideoPartPresentation(pageNumber, rawTitle, display),
    }
  })
})

const visibleRows = computed<PartRow[]>(() => {
  const q = query.value.trim()
  if (!q) return allRows.value
  return allRows.value.filter(r =>
    r.presentation.matches(q) ||
    classical.matchesText(q, [
      r.presentation.title,
      r.presentation.details,
      r.presentation.rawTitle,
      videoTitle.value,
      `P${r.page.page}`,
    ]),
  )
})

const allVisibleSelected = computed(() => {
  return visibleRows.value.length > 0 && visibleRows.value.every(r => selectedPages.value.has(r.page.page))
})

function toggleSelectVisible() {
  const next = new Set(selectedPages.value)
  if (allVisibleSelected.value) {
    for (const r of visibleRows.value) next.delete(r.page.page)
  } else {
    for (const r of visibleRows.value) next.add(r.page.page)
  }
  selectedPages.value = next
}

function toggleSelect(pageNo: number) {
  const next = new Set(selectedPages.value)
  if (next.has(pageNo)) next.delete(pageNo)
  else next.add(pageNo)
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
</script>

<template>
  <Teleport to="body">
    <Transition name="parts-dialog-fade">
      <div v-if="props.open" class="bpd-overlay" @click="close">
        <div class="bpd-modal" @click.stop>
          <!-- 弹窗顶栏 -->
          <div class="bpd-header">
            <div class="bpd-header-title">
              <MovSourceMark source="bilibili" :size="22" colored class="bpd-icon" />
              <div class="bpd-title-text">
                <h3 :title="videoTitle">{{ videoTitle }}</h3>
                <span class="bpd-count">
                  {{ pages.length > 0 ? `共 ${pages.length} 个分P` : '分P读取中...' }}
                </span>
              </div>
            </div>
            <button
              v-if="pages.length > 0"
              class="bpd-chip"
              :class="{ active: showOriginalTitles }"
              title="切换显示原题或规范化曲名"
              @click="showOriginalTitles = !showOriginalTitles"
            >
              原题
            </button>
            <button class="bpd-close-btn" @click="close">
              <span class="material-symbols-rounded">close</span>
            </button>
          </div>

          <!-- 搜索 + 操作条（对齐手机端：可按规范名、作曲家、演奏者、原题或分P号检索） -->
          <div v-if="pages.length > 1" class="bpd-toolbar">
            <div class="bpd-search">
              <span class="material-symbols-rounded">search</span>
              <input
                v-model="query"
                type="search"
                placeholder="搜分P号、曲名、作品编号、演奏者或原题…"
              />
              <button v-if="query" class="bpd-search-clear" @click="query = ''">
                <span class="material-symbols-rounded">close</span>
              </button>
            </div>
            <div class="bpd-actions">
              <button class="bpd-btn bpd-btn--primary" @click="onPlayAllClick">
                <span class="material-symbols-rounded">play_arrow</span>
                <span>全部播放</span>
              </button>
              <button class="bpd-btn" @click="toggleSelectVisible">
                <span class="material-symbols-rounded">
                  {{ allVisibleSelected ? 'check_box' : 'check_box_outline_blank' }}
                </span>
                <span>{{ allVisibleSelected ? '取消全选' : '全选' }}</span>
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
          </div>

          <!-- 列表区 -->
          <div v-if="isLoading" class="bpd-loading">
            <span class="material-symbols-rounded spinning">progress_activity</span>
            <span>正在读取分P与时长...</span>
          </div>

          <div v-else-if="pages.length === 0" class="bpd-empty">
            <p>未能读取到分P信息</p>
          </div>

          <div v-else-if="visibleRows.length === 0" class="bpd-empty">
            <p>没有匹配的分P</p>
          </div>

          <div v-else class="bpd-list">
            <div
              v-for="row in visibleRows"
              :key="row.page.cid"
              class="bpd-item"
              @click="onPartClick(row.page)"
            >
              <label class="bpd-checkbox-wrap" @click.stop>
                <input
                  type="checkbox"
                  :checked="selectedPages.has(row.page.page)"
                  @change="toggleSelect(row.page.page)"
                />
              </label>
              <span class="bpd-num">P{{ row.presentation.pageNumber }}</span>
              <div class="bpd-item-copy">
                <template v-if="showOriginalTitles">
                  <div class="bpd-item-title" :title="row.presentation.rawTitle">{{ row.presentation.rawTitle }}</div>
                  <div v-if="row.presentation.hasDistinctRawTitle" class="bpd-item-sub">
                    {{ row.presentation.title }}
                  </div>
                </template>
                <template v-else>
                  <div class="bpd-item-title" :title="row.presentation.rawTitle">{{ row.presentation.title }}</div>
                  <div
                    v-if="row.presentation.display.performer || row.presentation.details"
                    class="bpd-item-sub"
                  >
                    {{ [row.presentation.display.performer, row.presentation.details].filter(Boolean).join(' · ') }}
                  </div>
                  <div v-if="row.presentation.hasDistinctRawTitle" class="bpd-item-raw" :title="row.presentation.rawTitle">
                    原题：{{ row.presentation.rawTitle }}
                  </div>
                </template>
              </div>
              <span class="bpd-item-duration">{{ formatDuration(row.page.duration * 1000) }}</span>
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
  width: min(100%, 680px);
  max-height: 82vh;
  background: var(--mov-panel-bg, var(--md-surface-container, #221f26));
  border: 1px solid var(--mov-line, var(--md-outline-variant, rgba(255, 255, 255, 0.12)));
  border-radius: 16px;
  box-shadow: 0 18px 44px rgba(0, 0, 0, 0.52);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: var(--mov-text, #fff);
}

.bpd-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 16px 20px 12px;
  border-bottom: 1px solid var(--mov-line, rgba(255, 255, 255, 0.08));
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
  color: var(--mov-gold, var(--md-primary, #9d8df0));
  flex-shrink: 0;
}

.bpd-title-text {
  flex: 1;
  min-width: 0;

  h3 {
    font-size: 15px;
    font-weight: 600;
    color: var(--mov-text, #fff);
    margin: 0 0 2px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.bpd-count {
  font-size: 11.5px;
  color: var(--mov-sub, var(--md-on-surface-variant, rgba(255, 255, 255, 0.6)));
}

.bpd-chip {
  height: 28px;
  padding: 0 11px;
  border-radius: 999px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.16));
  background: transparent;
  color: var(--mov-sub, rgba(255, 255, 255, 0.72));
  font-size: 12px;
  cursor: pointer;
  flex-shrink: 0;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
    color: var(--mov-text, #fff);
  }

  &.active {
    background: var(--mov-tint, rgba(255, 193, 140, 0.16));
    border-color: color-mix(in srgb, var(--mov-gold, #ffc18c) 45%, transparent);
    color: var(--mov-gold, #ffc18c);
    font-weight: 500;
  }
}

.bpd-close-btn {
  border: none;
  background: transparent;
  color: var(--mov-sub, rgba(255, 255, 255, 0.6));
  cursor: pointer;
  padding: 6px;
  border-radius: 50%;
  display: flex;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.1));
    color: var(--mov-text, #fff);
  }
}

.bpd-toolbar {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 20px 10px;
  border-bottom: 1px solid var(--mov-line, rgba(255, 255, 255, 0.06));
}

.bpd-search {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.12));
  background: var(--mov-hover, rgba(255, 255, 255, 0.05));
  color: var(--mov-sub, rgba(255, 255, 255, 0.6));

  .material-symbols-rounded {
    font-size: 17px;
  }

  input {
    flex: 1;
    min-width: 0;
    border: 0;
    background: transparent;
    outline: none;
    color: var(--mov-text, #fff);
    font-size: 13px;

    &::placeholder {
      color: var(--mov-sub, rgba(255, 255, 255, 0.5));
    }
  }
}

.bpd-search-clear {
  border: 0;
  background: none;
  color: inherit;
  cursor: pointer;
  display: inline-flex;
  padding: 2px;
}

.bpd-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.bpd-btn {
  border: 1px solid var(--mov-line, rgba(255, 255, 255, 0.15));
  background: var(--mov-surface, rgba(255, 255, 255, 0.06));
  color: var(--mov-text, #fff);
  border-radius: 8px;
  padding: 6px 12px;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.12));
  }

  &--primary {
    background: var(--mov-gold, var(--md-primary, #6750a4));
    color: var(--mov-gold-ink, #1b1613);
    border-color: transparent;
    font-weight: 600;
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
  color: var(--mov-sub, rgba(255, 255, 255, 0.6));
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
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 120ms;

  &:hover {
    background: var(--mov-hover, rgba(255, 255, 255, 0.08));
  }
}

.bpd-checkbox-wrap {
  display: flex;
  align-items: center;
  margin-top: 2px;
  cursor: pointer;

  input[type="checkbox"] {
    cursor: pointer;
    accent-color: var(--mov-gold, var(--md-primary, #9d8df0));
    width: 16px;
    height: 16px;
  }
}

.bpd-num {
  font-size: 11px;
  font-weight: 700;
  color: var(--mov-gold, var(--md-primary, #9d8df0));
  background: var(--mov-tint, rgba(157, 141, 240, 0.15));
  padding: 2px 6px;
  border-radius: 4px;
  flex-shrink: 0;
  margin-top: 1px;
  font-variant-numeric: tabular-nums;
}

.bpd-item-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.bpd-item-title {
  font-size: 13.5px;
  color: var(--mov-text, rgba(255, 255, 255, 0.92));
  line-height: 1.4;
  word-break: break-word;
}

.bpd-item-sub {
  font-size: 12px;
  color: var(--mov-sub, rgba(255, 255, 255, 0.65));
  font-variant-numeric: tabular-nums;
}

.bpd-item-raw {
  font-size: 11.5px;
  color: var(--mov-sub, rgba(255, 255, 255, 0.5));
  opacity: 0.78;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bpd-item-duration {
  font-size: 12px;
  color: var(--mov-sub, rgba(255, 255, 255, 0.5));
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
  margin-top: 2px;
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
