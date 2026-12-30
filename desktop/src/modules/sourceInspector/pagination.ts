// 评论分页纯状态机（无 IO，可单测）：
// - page1 成功 -> READY/END；pageN 成功 -> 追加去重 -> READY/END
// - 失败永不清空已有 items；ERROR 时 UI 按有无 items 分别展示整区错误 / 底部重试条
// - 切歌由调用方重置 state（本模块无 generation 概念，generation 由 store 持有）

import type { BiliCommentItem, BiliCommentPage, CommentListStatus } from './types'

export interface CommentListState {
  status: CommentListStatus
  items: BiliCommentItem[]
  page: number
  pageSize: number
  total: number
  hasMore: boolean
  /** 传给后端的下一页 cursor；0 = 第一页 / 到末尾 */
  nextCursor: number
  /** 网易云 / QQ 字符串游标 */
  cursor?: string
}

export function initialCommentListState(): CommentListState {
  return { status: 'IDLE', items: [], page: 0, pageSize: 20, total: 0, hasMore: false, nextCursor: 0, cursor: '' }
}

export function startInitialLoad(pageSize = 20): CommentListState {
  return { ...initialCommentListState(), status: 'INITIAL_LOADING', pageSize }
}

export function applyCommentPageSuccess(
  state: CommentListState,
  page: BiliCommentPage,
): CommentListState {
  const seen = new Set(state.items.map(item => item.rpid))
  const merged = [...state.items]
  for (const comment of page.comments) {
    if (!comment.rpid || seen.has(comment.rpid)) continue
    seen.add(comment.rpid)
    merged.push(comment)
  }
  return {
    ...state,
    status: page.hasMore ? 'READY' : 'END',
    items: merged,
    page: state.page + 1,
    pageSize: page.pageSize,
    total: page.total,
    hasMore: page.hasMore,
    nextCursor: page.nextCursor,
    cursor: page.cursor ?? '',
  }
}

export function applyCommentPageFailure(state: CommentListState): CommentListState {
  return { ...state, status: 'ERROR' }
}

/** 是否允许触发下一页（含 ERROR 后的重试）。调用方另需 in-flight 互斥。 */
export function canLoadCommentMore(state: CommentListState): boolean {
  if (!state.hasMore) return false
  return state.status === 'READY' || state.status === 'ERROR'
}

export function markCommentLoadingMore(state: CommentListState): CommentListState {
  if (state.status !== 'READY' && state.status !== 'ERROR') return state
  return { ...state, status: 'LOADING_MORE' }
}
