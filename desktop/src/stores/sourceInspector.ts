// Source Inspector store：Bilibili 简介 / 评论。
//
// 约束落地：
// - 播放优先：所有请求 fire-and-forget，失败只影响本区；切歌用 generation 丢弃旧响应。
// - 只预加载第一页；后续页随滚动加载；分页失败不清空已有数据。
// - 缓存有界：LRU 最多 5 个 BVID，只存 source info + 第一页；后续页/楼中楼切歌即释。
// - 楼中楼按需、按 root 独立 generation。
// - 不订阅高频播放进度；不进 GitHub/WebDAV 同步；collapsed 只存 localStorage。

import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { invoke } from '@tauri-apps/api/core'
import {
  extractBiliSourceIdentity,
  type SourceTrackLike,
} from '@/modules/sourceInspector/identity'
import { observeBiliSourceInfo } from '@/stores/classicalCatalog'
import { LruCache } from '@/modules/sourceInspector/lru'
import {
  applyCommentPageFailure,
  applyCommentPageSuccess,
  canLoadCommentMore,
  initialCommentListState,
  markCommentLoadingMore,
  startInitialLoad,
  type CommentListState,
} from '@/modules/sourceInspector/pagination'
import type {
  BiliChapterItem,
  BiliCommentItem,
  BiliCommentPage,
  BiliSourceInfo,
  CommentListStatus,
  ReplyThreadState,
  SourceInfoStatus,
} from '@/modules/sourceInspector/types'

const COMMENT_PAGE_SIZE = 20
const REPLY_PAGE_SIZE = 10
const CACHE_MAX_BVID = 5
const CHAPTER_CACHE_MAX = 20
const COLLAPSED_STORAGE_KEY = 'neri:source-inspector-collapsed'

interface InspectorCacheEntry {
  info: BiliSourceInfo | null
  firstPage: BiliCommentPage | null
}

// 模块级 LRU：store 重建也不丢轻量缓存；上限定死 5。
const inspectorCache = new LruCache<string, InspectorCacheEntry>(CACHE_MAX_BVID)
// 章节按分 P（key:cid）单独缓存，避免同 BV 切分 P 时相互覆盖或重复请求。
const chapterCache = new LruCache<string, BiliChapterItem[]>(CHAPTER_CACHE_MAX)

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(COLLAPSED_STORAGE_KEY) === '1'
  } catch {
    return false
  }
}

export const useSourceInspectorStore = defineStore('sourceInspector', () => {
  const collapsed = ref(readCollapsed())
  /** 右栏面板：source = 简介与评论，queue = 播放队列（替代抽屉） */
  const panelTab = ref<'source' | 'queue'>('source')

  const identityKey = ref<string | null>(null)
  const oid = ref<number | null>(null)

  const info = ref<BiliSourceInfo | null>(null)
  const infoStatus = ref<SourceInfoStatus>('idle')

  const chapters = ref<BiliChapterItem[]>([])
  const chaptersStatus = ref<SourceInfoStatus>('idle')
  const chaptersPartKey = ref<string | null>(null)

  const commentList = ref<CommentListState>(initialCommentListState())
  const replyThreads = ref<Record<string, ReplyThreadState>>({})

  // 切歌取消：任何异步响应写入前必须核对 generation。
  let trackGeneration = 0
  let chaptersGeneration = 0
  let commentsBusy = false
  let requestedComments = false
  let currentIdentity: ReturnType<typeof extractBiliSourceIdentity> = null

  const isBilibili = computed(() => identityKey.value !== null)
  const commentsStatus = computed<CommentListStatus>(() => commentList.value.status)

  function setCollapsed(next: boolean) {
    collapsed.value = next
    try {
      localStorage.setItem(COLLAPSED_STORAGE_KEY, next ? '1' : '0')
    } catch {
      // localStorage 不可用时仅内存态
    }
  }

  function setPanelTab(tab: 'source' | 'queue') {
    panelTab.value = tab
  }

  function rememberFirstPage(key: string, page: BiliCommentPage) {
    const entry = inspectorCache.peek(key) || { info: null, firstPage: null }
    inspectorCache.set(key, { ...entry, firstPage: page })
  }

  function rememberInfo(key: string, value: BiliSourceInfo) {
    const entry = inspectorCache.peek(key) || { info: null, firstPage: null }
    inspectorCache.set(key, { ...entry, info: value })
    observeBiliSourceInfo(value)
  }

  async function fetchChapters(
    gen: number,
    partKey: string,
    bvid: string | null,
    avid: number | null,
    cid: number,
  ) {
    try {
      const list = await invoke<BiliChapterItem[]>('get_bili_chapters', {
        bvid,
        avid,
        cid,
      })
      if (gen !== chaptersGeneration || chaptersPartKey.value !== partKey) return
      const normalized = Array.isArray(list) ? list : []
      chapters.value = normalized
      chaptersStatus.value = 'ready'
      chapterCache.set(partKey, normalized)
    } catch {
      if (gen !== chaptersGeneration || chaptersPartKey.value !== partKey) return
      chapters.value = []
      chaptersStatus.value = 'error'
    }
  }

  function bindPartChapters(
    key: string,
    bvid: string | null,
    avid: number | null,
    cid: number | null,
  ) {
    const effectiveCid = cid && cid > 0 ? cid : null
    const nextPartKey = `${key}:${effectiveCid ?? 0}`
    if (nextPartKey === chaptersPartKey.value && chaptersStatus.value !== 'idle') return

    chaptersGeneration += 1
    const gen = chaptersGeneration
    chaptersPartKey.value = nextPartKey

    if (!effectiveCid) {
      chapters.value = []
      chaptersStatus.value = 'idle'
      return
    }

    const cached = chapterCache.get(nextPartKey)
    if (cached) {
      chapters.value = cached
      chaptersStatus.value = 'ready'
      return
    }

    chapters.value = []
    chaptersStatus.value = 'loading'
    void fetchChapters(gen, nextPartKey, bvid, avid, effectiveCid)
  }

  async function fetchSourceInfo(generation: number, key: string, bvid: string | null, avid: number | null) {
    let result: BiliSourceInfo
    try {
      result = await invoke<BiliSourceInfo>('get_bili_source_info', { bvid, avid })
    } catch {
      if (generation !== trackGeneration || identityKey.value !== key) return
      infoStatus.value = 'error'
      if (requestedComments && !oid.value) commentList.value = applyCommentPageFailure(commentList.value)
      return
    }
    if (generation !== trackGeneration || identityKey.value !== key) return
    info.value = result
    infoStatus.value = 'ready'
    rememberInfo(key, result)
    // 如果曲目未自带 cid（例如整稿搜索结果），简介返回默认 cid 后自动补拉章节
    if ((!currentIdentity?.cid || currentIdentity.cid <= 0) && result.cid > 0) {
      bindPartChapters(key, result.bvid || bvid, result.avid || avid, result.cid)
    }
    // avid 缺失时（如只有 bvid）：用简介返回的 avid 补拉第一页评论
    if ((oid.value === null || oid.value <= 0) && result.avid > 0) {
      oid.value = result.avid
      if (requestedComments && commentList.value.status === 'INITIAL_LOADING' && commentList.value.items.length === 0) {
        void fetchCommentPage(generation, key, result.avid, 0)
      }
    }
  }

  async function fetchCommentPage(generation: number, key: string, targetOid: number, cursor: number) {
    if (commentsBusy) return
    commentsBusy = true
    try {
      const page = await invoke<BiliCommentPage>('get_bili_comments', {
        oid: targetOid,
        cursor,
        ps: COMMENT_PAGE_SIZE,
        mode: 3,
      })
      if (generation !== trackGeneration || identityKey.value !== key) return
      commentList.value = applyCommentPageSuccess(commentList.value, page)
      if (commentList.value.page <= 1) rememberFirstPage(key, page)
      // 用户要求：回复默认展开
      for (const item of page.comments) {
        if (item.rcount > 0 && !replyThreads.value[item.rpid]) {
          toggleReplies(item)
        }
      }
    } catch {
      if (generation !== trackGeneration || identityKey.value !== key) return
      // 失败不清空已有 items，UI 按 ERROR 展示重试
      commentList.value = applyCommentPageFailure(commentList.value)
    } finally {
      if (generation === trackGeneration) commentsBusy = false
    }
  }

  /**
   * 绑定当前播放项。切歌（A→B→C）时旧请求的响应会被 generation 丢弃，
   * 最终只允许当前曲目的响应写入。永远不抛错、不影响播放。
   */
  function bindTrack(track: SourceTrackLike | null | undefined) {
    const identity = extractBiliSourceIdentity(track)
    const key = identity ? identity.key : null
    if (key === identityKey.value) {
      // 同一个 BV 切换不同分 P 时，视频简介/评论复用，但章节必须按新分 P 的 cid 刷新
      if (identity && key) {
        currentIdentity = identity
        const resolvedCid = identity.cid || info.value?.cid || null
        bindPartChapters(key, identity.bvid || info.value?.bvid || null, identity.avid || info.value?.avid || null, resolvedCid)
      }
      return
    }

    currentIdentity = identity
    requestedComments = false
    commentsBusy = false
    trackGeneration += 1
    const generation = trackGeneration
    identityKey.value = key
    replyThreads.value = {}

    if (!identity || !key) {
      oid.value = null
      info.value = null
      infoStatus.value = 'idle'
      chaptersGeneration += 1
      chaptersPartKey.value = null
      chapters.value = []
      chaptersStatus.value = 'idle'
      commentList.value = initialCommentListState()
      return
    }

    oid.value = identity.avid
    collapsed.value = false
    const cached = inspectorCache.get(key)

    if (cached?.info) {
      info.value = cached.info
      infoStatus.value = 'ready'
    } else {
      info.value = null
      infoStatus.value = 'loading'
      void fetchSourceInfo(generation, key, identity.bvid, identity.avid)
    }

    const initialCid = identity.cid || cached?.info?.cid || null
    bindPartChapters(key, identity.bvid || cached?.info?.bvid || null, identity.avid || cached?.info?.avid || null, initialCid)

    if (cached?.firstPage) {
      commentList.value = applyCommentPageSuccess(startInitialLoad(COMMENT_PAGE_SIZE), cached.firstPage)
    } else {
      commentList.value = initialCommentListState()
    }
  }

  function requestComments() {
    requestedComments = true
    const key = identityKey.value
    if (!key || commentList.value.status !== 'IDLE') return
    commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
    const target = oid.value || info.value?.avid
    if (target) {
      oid.value = target
      void fetchCommentPage(trackGeneration, key, target, 0)
    } else if (infoStatus.value === 'error') {
      commentList.value = applyCommentPageFailure(commentList.value)
    }
  }

  function retryInfo() {
    if (currentIdentity && infoStatus.value !== 'loading') {
      infoStatus.value = 'loading'
      void fetchSourceInfo(trackGeneration, currentIdentity.key, currentIdentity.bvid, currentIdentity.avid)
    }
  }

  /** 滚动到底部自动加载下一页；失败保留已有数据并可重试。 */
  function loadMore() {
    const key = identityKey.value
    const targetOid = oid.value
    if (!key || !targetOid || targetOid <= 0) return
    if (commentsBusy || !canLoadCommentMore(commentList.value)) return
    commentList.value = markCommentLoadingMore(commentList.value)
    void fetchCommentPage(trackGeneration, key, targetOid, commentList.value.nextCursor)
  }

  /** 第一页失败后的整区重试；有数据时退化为 loadMore；简介失败时一并重拉简介。 */
  function retry() {
    const key = identityKey.value
    const targetOid = oid.value
    if (!key) return
    if (commentList.value.items.length) { loadMore(); return }
    if (commentsBusy) return
    requestedComments = true
    commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
    if (targetOid) void fetchCommentPage(trackGeneration, key, targetOid, 0)
    else retryInfo()
  }

  async function fetchReplyPage(threadGeneration: number, key: string, rpid: string, pageNum: number) {
    const targetOid = oid.value
    if (!targetOid || targetOid <= 0) return
    let page: BiliCommentPage
    try {
      page = await invoke<BiliCommentPage>('get_bili_comment_replies', {
        oid: targetOid,
        root: Number(rpid),
        pn: pageNum,
        ps: REPLY_PAGE_SIZE,
      })
    } catch {
      const current = replyThreads.value[rpid]
      if (!current || current.generation !== threadGeneration || identityKey.value !== key) return
      replyThreads.value = { ...replyThreads.value, [rpid]: { ...current, status: 'error' } }
      return
    }
    const current = replyThreads.value[rpid]
    if (!current || current.generation !== threadGeneration || identityKey.value !== key) return
    const seen = new Set(current.items.map(item => item.rpid))
    const merged = [...current.items]
    for (const item of page.comments) {
      if (!item.rpid || seen.has(item.rpid)) continue
      seen.add(item.rpid)
      merged.push(item)
    }
    replyThreads.value = {
      ...replyThreads.value,
      [rpid]: {
        ...current,
        status: page.hasMore ? 'ready' : 'end',
        items: merged,
        page: page.pageNum,
        hasMore: page.hasMore,
      },
    }
  }

  /** 楼中楼按需加载；每个 root 独立 generation；收起保留本视频会话内数据，切歌释放。 */
  function toggleReplies(comment: BiliCommentItem) {
    const key = identityKey.value
    if (!key || comment.rcount <= 0) return
    const rpid = comment.rpid
    const existing = replyThreads.value[rpid]
    if (existing && existing.status !== 'collapsed') {
      replyThreads.value = { ...replyThreads.value, [rpid]: { ...existing, status: 'collapsed' } }
      return
    }
    if (existing && existing.items.length > 0) {
      replyThreads.value = {
        ...replyThreads.value,
        [rpid]: { ...existing, status: existing.hasMore ? 'ready' : 'end' },
      }
      return
    }
    const generation = (existing?.generation ?? 0) + 1
    replyThreads.value = {
      ...replyThreads.value,
      [rpid]: { status: 'loading', items: [], page: 0, hasMore: true, generation },
    }
    void fetchReplyPage(generation, key, rpid, 1)
  }

  function loadMoreReplies(rpid: string) {
    const key = identityKey.value
    const thread = replyThreads.value[rpid]
    if (!key || !thread || thread.status === 'loading' || thread.status === 'loading_more') return
    if (!thread.hasMore || (thread.status !== 'ready' && thread.status !== 'error')) return
    replyThreads.value = { ...replyThreads.value, [rpid]: { ...thread, status: 'loading_more' } }
    void fetchReplyPage(thread.generation, key, rpid, thread.page + 1)
  }

  return {
    collapsed,
    panelTab,
    identityKey,
    oid,
    info,
    infoStatus,
    chapters,
    chaptersStatus,
    commentList,
    replyThreads,
    isBilibili,
    commentsStatus,
    setCollapsed,
    setPanelTab,
    bindTrack, requestComments, retryInfo,
    loadMore,
    retry,
    toggleReplies,
    loadMoreReplies,
  }
})
