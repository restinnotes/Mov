// Source Inspector 共享类型（简介 / 评论）。
// 评论分页状态必须显式建模，禁止用 items.isEmpty 推断。

export interface BiliSourceInfoPage {
  page: number
  cid: number
  part: string
  duration: number
  originalPart?: string
}

export interface BiliSourceInfo {
  bvid: string
  avid: number
  title: string
  owner: string
  ownerMid: number
  pubdate: number
  desc: string
  cover: string
  cid: number
  duration: number
  tname: string
  statView: number
  statDanmaku: number
  statReply: number
  statFavorite: number
  statCoin: number
  statShare: number
  statLike: number
  isTranslated?: boolean
  originalTitle?: string
  pages?: BiliSourceInfoPage[]
}

export interface BiliChapterItem {
  label: string
  startSeconds: number
  endSeconds?: number | null
}

export interface BiliCommentItem {
  rpid: string
  mid: number
  uname: string
  avatar: string
  ctime: number
  message: string
  like: number
  rcount: number
  root?: string
  parent?: string
  repliesPreview?: BiliCommentItem[]
  originalMessage?: string
}

export interface BiliCommentPage {
  comments: BiliCommentItem[]
  pageNum: number
  pageSize: number
  total: number
  hasMore: boolean
  /** 主楼 cursor 翻页：0 表示到末尾；楼中楼仍用 pn（后端 nextCursor 恒 0） */
  nextCursor: number
  /** 网易云 / QQ 字符串游标 */
  cursor?: string
}

export type CommentProvider = 'bilibili' | 'netease' | 'qq'
export type CommentSort = 'featured' | 'latest'

export interface ReplyTarget {
  rootRpid: string
  parentRpid: string
  targetUserName: string
}

/** 简介加载状态 */
export type SourceInfoStatus = 'idle' | 'loading' | 'ready' | 'error'

/**
 * 评论列表分页状态机：
 * - INITIAL_LOADING: 第一页加载中（空列表骨架）
 * - READY: 有数据、可继续翻页
 * - LOADING_MORE: 翻页加载中（保留已有数据）
 * - END: 已到末尾
 * - ERROR: 加载失败（保留已有数据；空列表时展示整区错误）
 * - IDLE: 当前曲目非 Bilibili，无需加载
 */
export type CommentListStatus =
  | 'IDLE'
  | 'INITIAL_LOADING'
  | 'READY'
  | 'LOADING_MORE'
  | 'END'
  | 'ERROR'

export type ReplyListStatus = 'collapsed' | 'loading' | 'ready' | 'loading_more' | 'end' | 'error'

export interface ReplyThreadState {
  status: ReplyListStatus
  items: BiliCommentItem[]
  page: number
  hasMore: boolean
  cursor?: string
  /** 每个楼中楼独立 generation，禁止全局 replyGeneration */
  generation: number
}
