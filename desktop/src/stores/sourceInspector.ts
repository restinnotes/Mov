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
import { t } from '@/i18n'
import {
  extractBiliSourceIdentity,
  extractCommentSourceIdentity,
  type CommentSourceIdentity,
  type SourceTrackLike,
} from '@/modules/sourceInspector/identity'
import { observeBiliSourceInfo } from '@/stores/classicalCatalog'
import { seedBiliVideoPagesCache } from '@/modules/playback/biliParts'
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
  CommentProvider,
  CommentSort,
  ReplyTarget,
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
  const provider = ref<CommentProvider | null>(null)
  const sourceId = ref<string>('')
  const oid = ref<number | null>(null)
  const commentSort = ref<CommentSort>('featured')
  const replyTarget = ref<ReplyTarget | null>(null)
  const sending = ref(false)

  const info = ref<BiliSourceInfo | null>(null)
  const infoStatus = ref<SourceInfoStatus>('idle')
  const showingOriginalInfo = ref(false)
  const originalInfo = ref<BiliSourceInfo | null>(null)
  const originalInfoLoading = ref(false)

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
  let currentCommentIdentity: CommentSourceIdentity | null = null
  const MAX_CONCURRENT_AUTO_REPLIES = 3
  let activeAutoReplyCount = 0
  const pendingAutoReplies: Array<{ generation: number; trackGen: number; key: string; rpid: string }> = []

  const isBilibili = computed(() => provider.value === 'bilibili')
  const isNetease = computed(() => provider.value === 'netease')
  const isQq = computed(() => provider.value === 'qq')
  const hasComments = computed(() => provider.value !== null)
  const commentsStatus = computed<CommentListStatus>(() => commentList.value.status)
  const displayedInfo = computed<BiliSourceInfo | null>(() =>
    showingOriginalInfo.value && originalInfo.value ? originalInfo.value : info.value,
  )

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
    if (value.bvid && value.pages && value.pages.length > 0) {
      seedBiliVideoPagesCache(value.bvid, value.pages)
    }
    const canonicalTitle = value.isTranslated
      ? (value.originalTitle?.trim() || '')
      : value.title?.trim()
    observeBiliSourceInfo({
      bvid: value.bvid,
      avid: value.avid,
      title: canonicalTitle || undefined,
      owner: value.owner,
      desc: value.isTranslated ? undefined : value.desc,
      pages: value.pages,
    })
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

  async function fetchCommentPage(generation: number, key: string, targetOid: number, cursor: number, strCursor = '') {
    if (commentsBusy) return
    const activeProvider = provider.value
    if (!activeProvider) return
    commentsBusy = true
    try {
      let page: BiliCommentPage
      if (activeProvider === 'bilibili') {
        page = await invoke<BiliCommentPage>('get_bili_comments', {
          oid: targetOid,
          cursor,
          ps: COMMENT_PAGE_SIZE,
          mode: commentSort.value === 'latest' ? 2 : 3,
        })
      } else if (activeProvider === 'netease') {
        page = await invoke<BiliCommentPage>('get_netease_comments', {
          songId: Number(sourceId.value),
          featured: commentSort.value === 'featured',
          pageNum: commentList.value.page + 1,
          pageSize: COMMENT_PAGE_SIZE,
          cursor: strCursor,
        })
      } else {
        page = await invoke<BiliCommentPage>('get_qq_comments', {
          songMid: sourceId.value,
          featured: commentSort.value === 'featured',
          pageNum: commentList.value.page + 1,
          pageSize: COMMENT_PAGE_SIZE,
          cursor: strCursor,
        })
      }
      if (generation !== trackGeneration || identityKey.value !== key) return
      commentList.value = applyCommentPageSuccess(commentList.value, page)
      if (commentList.value.page <= 1 && commentSort.value === 'featured') rememberFirstPage(key, page)
      autoExpandReplies(page.comments, generation, key)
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
    const commentId = extractCommentSourceIdentity(track)
    const identity = commentId?.bili ?? null
    const key = commentId ? commentId.key : null
    if (key === identityKey.value) {
      // 同一个 BV 切换不同分 P 时，视频简介/评论复用，但章节必须按新分 P 的 cid 刷新
      if (identity && key) {
        currentIdentity = identity
        if (infoStatus.value === 'error') {
          retryInfo()
        }
        const resolvedCid = identity.cid || info.value?.cid || null
        bindPartChapters(key, identity.bvid || info.value?.bvid || null, identity.avid || info.value?.avid || null, resolvedCid)
      }
      return
    }

    currentCommentIdentity = commentId
    currentIdentity = identity
    requestedComments = false
    commentsBusy = false
    trackGeneration += 1
    const generation = trackGeneration
    identityKey.value = key
    provider.value = commentId?.provider ?? null
    sourceId.value = commentId?.sourceId ?? ''
    commentSort.value = 'featured'
    replyTarget.value = null
    sending.value = false
    replyThreads.value = {}
    pendingAutoReplies.length = 0
    showingOriginalInfo.value = false
    originalInfo.value = null
    originalInfoLoading.value = false

    if (!commentId || !key) {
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

    const cached = inspectorCache.get(key)

    if (commentId.provider === 'bilibili' && identity) {
      oid.value = identity.avid
      collapsed.value = false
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
    } else {
      oid.value = null
      info.value = null
      infoStatus.value = 'idle'
      chaptersGeneration += 1
      chaptersPartKey.value = null
      chapters.value = []
      chaptersStatus.value = 'idle'
    }

    if (cached?.firstPage) {
      commentList.value = applyCommentPageSuccess(startInitialLoad(COMMENT_PAGE_SIZE), cached.firstPage)
    } else {
      commentList.value = initialCommentListState()
    }
  }

  function requestComments() {
    requestedComments = true
    const key = identityKey.value
    const activeProvider = provider.value
    if (!key || !activeProvider) return
    if (commentList.value.status !== 'IDLE') {
      if (commentList.value.items.length > 0) {
        autoExpandReplies(commentList.value.items, trackGeneration, key)
      }
      return
    }
    commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
    if (activeProvider === 'bilibili') {
      const target = oid.value || info.value?.avid
      if (target) {
        oid.value = target
        void fetchCommentPage(trackGeneration, key, target, 0)
      } else if (infoStatus.value === 'error') {
        commentList.value = applyCommentPageFailure(commentList.value)
      }
    } else {
      void fetchCommentPage(trackGeneration, key, 0, 0, '')
    }
  }

  function setCommentSort(next: CommentSort) {
    const key = identityKey.value
    const activeProvider = provider.value
    if (!key || !activeProvider || commentSort.value === next) return
    commentSort.value = next
    trackGeneration += 1
    const gen = trackGeneration
    commentsBusy = false
    replyThreads.value = {}
    pendingAutoReplies.length = 0
    commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
    requestedComments = true
    const target = oid.value || info.value?.avid || 0
    void fetchCommentPage(gen, key, target, 0, '')
  }

  function retryInfo() {
    if (currentIdentity && infoStatus.value !== 'loading') {
      infoStatus.value = 'loading'
      showingOriginalInfo.value = false
      originalInfo.value = null
      originalInfoLoading.value = false
      void fetchSourceInfo(trackGeneration, currentIdentity.key, currentIdentity.bvid, currentIdentity.avid)
    }
  }

  async function toggleOriginalInfo() {
    if (!isBilibili.value || !currentIdentity || !info.value?.isTranslated) return
    if (showingOriginalInfo.value) {
      showingOriginalInfo.value = false
      return
    }
    if (originalInfo.value) {
      showingOriginalInfo.value = true
      return
    }
    if (originalInfoLoading.value) return
    const gen = trackGeneration
    const key = identityKey.value
    if (!key) return
    originalInfoLoading.value = true
    try {
      const result = await invoke<BiliSourceInfo>('get_bili_source_info', {
        bvid: currentIdentity.bvid,
        avid: currentIdentity.avid,
        bypassTranslation: true,
      })
      if (gen !== trackGeneration || identityKey.value !== key) return
      originalInfo.value = result
      showingOriginalInfo.value = true
    } catch {
      // keep translated view if original fetch fails
    } finally {
      if (gen === trackGeneration) originalInfoLoading.value = false
    }
  }

  function invalidateTranslationCache() {
    inspectorCache.clear()
    chapterCache.clear()
    showingOriginalInfo.value = false
    originalInfo.value = null
    originalInfoLoading.value = false
    if (isBilibili.value && currentIdentity && identityKey.value) {
      trackGeneration += 1
      const gen = trackGeneration
      const key = identityKey.value
      infoStatus.value = 'loading'
      void fetchSourceInfo(gen, key, currentIdentity.bvid, currentIdentity.avid)
      if (requestedComments && oid.value && oid.value > 0) {
        commentsBusy = false
        replyThreads.value = {}
        commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
        void fetchCommentPage(gen, key, oid.value, 0)
      }
    }
  }

  /** 滚动到底部自动加载下一页；失败保留已有数据并可重试。 */
  function loadMore() {
    const key = identityKey.value
    const activeProvider = provider.value
    if (!key || !activeProvider) return
    if (activeProvider === 'bilibili' && (!oid.value || oid.value <= 0)) return
    if (commentsBusy || !canLoadCommentMore(commentList.value)) return
    commentList.value = markCommentLoadingMore(commentList.value)
    void fetchCommentPage(
      trackGeneration,
      key,
      oid.value ?? 0,
      commentList.value.nextCursor,
      commentList.value.cursor ?? '',
    )
  }

  /** 第一页失败后的整区重试；有数据时退化为 loadMore；简介失败时一并重拉简介。 */
  function retry() {
    const key = identityKey.value
    const activeProvider = provider.value
    if (!key || !activeProvider) return
    if (commentList.value.items.length) { loadMore(); return }
    if (commentsBusy) return
    requestedComments = true
    commentList.value = startInitialLoad(COMMENT_PAGE_SIZE)
    if (activeProvider === 'bilibili') {
      if (oid.value) void fetchCommentPage(trackGeneration, key, oid.value, 0)
      else retryInfo()
    } else {
      void fetchCommentPage(trackGeneration, key, 0, 0, '')
    }
  }

  function pumpAutoReplies() {
    while (activeAutoReplyCount < MAX_CONCURRENT_AUTO_REPLIES && pendingAutoReplies.length > 0) {
      const task = pendingAutoReplies.shift()!
      if (task.trackGen !== trackGeneration || identityKey.value !== task.key) continue
      const thread = replyThreads.value[task.rpid]
      if (!thread || thread.generation !== task.generation || thread.status !== 'loading') continue
      activeAutoReplyCount += 1
      void fetchReplyPage(task.generation, task.key, task.rpid, 1, '').finally(() => {
        activeAutoReplyCount = Math.max(0, activeAutoReplyCount - 1)
        pumpAutoReplies()
      })
    }
  }

  function autoExpandReplies(comments: BiliCommentItem[], gen: number, key: string) {
    if (gen !== trackGeneration || identityKey.value !== key) return
    const activeProvider = provider.value
    if (!activeProvider) return
    for (const item of comments) {
      const rpid = item.rpid
      if (!rpid || replyThreads.value[rpid]) continue
      const preview = item.repliesPreview ?? []
      if (item.rcount <= 0 && preview.length === 0) continue

      if (activeProvider === 'qq') {
        if (preview.length > 0) {
          replyThreads.value = {
            ...replyThreads.value,
            [rpid]: {
              status: 'end',
              items: [...preview],
              page: 1,
              hasMore: false,
              cursor: '',
              generation: 1,
            },
          }
        }
        continue
      }

      if (activeProvider === 'bilibili' && preview.length > 0 && preview.length >= item.rcount) {
        replyThreads.value = {
          ...replyThreads.value,
          [rpid]: {
            status: 'end',
            items: [...preview],
            page: 1,
            hasMore: false,
            cursor: '',
            generation: 1,
          },
        }
        continue
      }

      if (item.rcount <= 0) {
        replyThreads.value = {
          ...replyThreads.value,
          [rpid]: {
            status: 'end',
            items: [...preview],
            page: 1,
            hasMore: false,
            cursor: '',
            generation: 1,
          },
        }
        continue
      }

      replyThreads.value = {
        ...replyThreads.value,
        [rpid]: {
          status: 'loading',
          items: [...preview],
          page: 0,
          hasMore: true,
          cursor: '',
          generation: 1,
        },
      }
      pendingAutoReplies.push({ generation: 1, trackGen: gen, key, rpid })
    }
    pumpAutoReplies()
  }

  async function fetchReplyPage(threadGeneration: number, key: string, rpid: string, pageNum: number, cursor = '') {
    const activeProvider = provider.value
    if (!activeProvider) return
    let page: BiliCommentPage
    try {
      if (activeProvider === 'bilibili') {
        const targetOid = oid.value
        if (!targetOid || targetOid <= 0) return
        page = await invoke<BiliCommentPage>('get_bili_comment_replies', {
          oid: targetOid,
          root: rpid,
          pn: pageNum,
          ps: REPLY_PAGE_SIZE,
        })
      } else if (activeProvider === 'netease') {
        page = await invoke<BiliCommentPage>('get_netease_comment_replies', {
          songId: Number(sourceId.value),
          parentCommentId: rpid,
          pageSize: REPLY_PAGE_SIZE,
          cursor,
        })
      } else {
        return
      }
    } catch {
      const current = replyThreads.value[rpid]
      if (!current || current.generation !== threadGeneration || identityKey.value !== key) return
      replyThreads.value = { ...replyThreads.value, [rpid]: { ...current, status: 'error' } }
      return
    }
    const current = replyThreads.value[rpid]
    if (!current || current.generation !== threadGeneration || identityKey.value !== key) return
    let merged: BiliCommentItem[]
    if (pageNum === 1 && page.comments.length > 0) {
      const seen = new Set<string>()
      merged = []
      for (const item of page.comments) {
        if (!item.rpid || seen.has(item.rpid)) continue
        seen.add(item.rpid)
        merged.push(item)
      }
    } else {
      const seen = new Set(current.items.map(item => item.rpid))
      merged = [...current.items]
      for (const item of page.comments) {
        if (!item.rpid || seen.has(item.rpid)) continue
        seen.add(item.rpid)
        merged.push(item)
      }
    }
    replyThreads.value = {
      ...replyThreads.value,
      [rpid]: {
        ...current,
        status: page.hasMore ? 'ready' : 'end',
        items: merged,
        page: page.pageNum,
        hasMore: page.hasMore,
        cursor: page.cursor ?? '',
      },
    }
  }

  /** 楼中楼按需加载；每个 root 独立 generation；收起保留本视频会话内数据，切歌释放。 */
  function toggleReplies(comment: BiliCommentItem) {
    const key = identityKey.value
    const activeProvider = provider.value
    const preview = comment.repliesPreview ?? []
    if (!key || !activeProvider || (comment.rcount <= 0 && preview.length === 0)) return
    const rpid = comment.rpid
    const existing = replyThreads.value[rpid]
    if (existing && existing.status !== 'collapsed') {
      replyThreads.value = { ...replyThreads.value, [rpid]: { ...existing, status: 'collapsed' } }
      return
    }
    if (existing && existing.items.length > 0 && existing.page > 0) {
      replyThreads.value = {
        ...replyThreads.value,
        [rpid]: { ...existing, status: existing.hasMore ? 'ready' : 'end' },
      }
      return
    }
    if (activeProvider === 'qq' || (activeProvider === 'bilibili' && preview.length > 0 && preview.length >= comment.rcount)) {
      replyThreads.value = {
        ...replyThreads.value,
        [rpid]: {
          status: 'end',
          items: [...preview],
          page: 1,
          hasMore: false,
          cursor: '',
          generation: (existing?.generation ?? 0) + 1,
        },
      }
      return
    }
    const generation = (existing?.generation ?? 0) + 1
    replyThreads.value = {
      ...replyThreads.value,
      [rpid]: { status: 'loading', items: [...preview], page: 0, hasMore: true, cursor: '', generation },
    }
    void fetchReplyPage(generation, key, rpid, 1, '')
  }

  function retryReplies(comment: BiliCommentItem) {
    const key = identityKey.value
    const activeProvider = provider.value
    if (!key || !activeProvider || activeProvider === 'qq') return
    const rpid = comment.rpid
    const existing = replyThreads.value[rpid]
    const generation = (existing?.generation ?? 0) + 1
    const baseItems = existing?.items?.length ? existing.items : (comment.repliesPreview ?? [])
    replyThreads.value = {
      ...replyThreads.value,
      [rpid]: {
        status: 'loading',
        items: [...baseItems],
        page: 0,
        hasMore: true,
        cursor: '',
        generation,
      },
    }
    void fetchReplyPage(generation, key, rpid, 1, '')
  }

  function loadMoreReplies(rpid: string) {
    const key = identityKey.value
    const thread = replyThreads.value[rpid]
    if (!key || !thread || thread.status === 'loading' || thread.status === 'loading_more') return
    if (!thread.hasMore || (thread.status !== 'ready' && thread.status !== 'error')) return
    replyThreads.value = { ...replyThreads.value, [rpid]: { ...thread, status: 'loading_more' } }
    void fetchReplyPage(thread.generation, key, rpid, thread.page + 1, thread.cursor ?? '')
  }

  function setReplyTarget(target: ReplyTarget | null) {
    replyTarget.value = target
  }

  async function sendComment(message: string): Promise<{ ok: boolean; error?: string }> {
    const trimmed = message.trim()
    const activeProvider = provider.value
    if (!trimmed || !activeProvider || sending.value) {
      return { ok: false, error: t('source.commentNotSupported') }
    }
    const gen = trackGeneration
    const target = replyTarget.value
    const biliOid = oid.value || info.value?.avid || 0
    if (activeProvider === 'bilibili' && biliOid <= 0) {
      return { ok: false, error: t('source.videoInfoMissing') }
    }
    sending.value = true
    try {
      const created = activeProvider === 'bilibili'
        ? await invoke<BiliCommentItem>('send_bili_comment', {
            oid: biliOid,
            message: trimmed,
            rootRpid: target?.rootRpid ?? null,
            parentRpid: target?.parentRpid ?? null,
          })
        : activeProvider === 'netease'
          ? await invoke<BiliCommentItem>('send_netease_comment', {
              songId: Number(sourceId.value),
              content: trimmed,
              parentCommentId: target?.parentRpid ?? target?.rootRpid ?? null,
            })
          : await invoke<BiliCommentItem>('send_qq_comment', {
              songMid: sourceId.value,
              content: trimmed,
              rootCommentId: target?.rootRpid ?? null,
              parentCommentId: target?.parentRpid ?? null,
            })
      if (gen !== trackGeneration) return { ok: true }
      if (!target) {
        commentList.value = {
          ...commentList.value,
          status: commentList.value.status === 'IDLE' ? 'END' : commentList.value.status,
          total: commentList.value.total > 0 ? commentList.value.total + 1 : 1,
          items: [created, ...commentList.value.items.filter(item => item.rpid !== created.rpid)],
        }
      } else {
        const parentItem = commentList.value.items.find(item => item.rpid === target.rootRpid)
        const existing = replyThreads.value[target.rootRpid]
        const baseItems = existing && existing.items.length > 0
          ? existing.items
          : (parentItem?.repliesPreview ?? [])
        replyThreads.value = {
          ...replyThreads.value,
          [target.rootRpid]: {
            status: existing?.hasMore ? 'ready' : 'end',
            items: [...baseItems.filter(item => item.rpid !== created.rpid), created],
            page: existing?.page ?? 1,
            hasMore: existing?.hasMore ?? false,
            cursor: existing?.cursor ?? '',
            generation: existing?.generation ?? 1,
          },
        }
        if (parentItem) {
          commentList.value = {
            ...commentList.value,
            items: commentList.value.items.map(item =>
              item.rpid === target.rootRpid ? { ...item, rcount: item.rcount + 1 } : item,
            ),
          }
        }
      }
      replyTarget.value = null
      return { ok: true }
    } catch (err) {
      const messageText = err instanceof Error ? err.message : String(err)
      return { ok: false, error: messageText || t('source.sendCommentFailed') }
    } finally {
      if (gen === trackGeneration) sending.value = false
    }
  }

  return {
    collapsed,
    panelTab,
    identityKey,
    provider,
    sourceId,
    oid,
    commentSort,
    replyTarget,
    sending,
    info,
    displayedInfo,
    infoStatus,
    showingOriginalInfo,
    originalInfo,
    originalInfoLoading,
    chapters,
    chaptersStatus,
    commentList,
    replyThreads,
    isBilibili,
    isNetease,
    isQq,
    hasComments,
    commentsStatus,
    setCollapsed,
    setPanelTab,
    bindTrack,
    requestComments,
    setCommentSort,
    retryInfo,
    toggleOriginalInfo,
    invalidateTranslationCache,
    loadMore,
    retry,
    toggleReplies,
    retryReplies,
    loadMoreReplies,
    setReplyTarget,
    sendComment,
  }
})
