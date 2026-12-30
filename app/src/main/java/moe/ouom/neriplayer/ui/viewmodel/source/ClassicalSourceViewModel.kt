package moe.ouom.neriplayer.ui.viewmodel.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.core.classical.source.BiliOriginalIntro
import moe.ouom.neriplayer.core.classical.source.BiliSourceIntro
import moe.ouom.neriplayer.core.classical.source.BiliSourceRepository
import moe.ouom.neriplayer.core.classical.source.ExternalSourceCommentsRepository
import moe.ouom.neriplayer.core.classical.source.SourceCommentProvider
import moe.ouom.neriplayer.core.classical.source.SourceCommentTarget
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.displayArtist
import moe.ouom.neriplayer.data.model.displayName
import moe.ouom.neriplayer.util.platform.appString

/**
 * Classical Source (-1 page) state holder.
 *
 * Owns only: current Bili source, description, comments (+preload/cache).
 * Knows nothing about Composer/Recording/AI/Library.
 * Never observes playback position: only timestamp taps call seek (handled by UI).
 *
 * Cancellation: every song change bumps [sourceGen] and cancels pending jobs;
 * late arrivals check the generation and never overwrite a newer source.
 * Memory is bounded: comment items are capped, later pages and expanded replies
 * are released on source change; only intro + first page survive in the
 * repository LRU.
 */
class ClassicalSourceViewModel(
    private val repository: BiliSourceRepository = BiliSourceRepository(),
    private val externalComments: ExternalSourceCommentsRepository = ExternalSourceCommentsRepository()
) : ViewModel() {

    companion object {
        /** Upper bound of root comment items kept per source. */
        const val MAX_COMMENT_ITEMS = 200
    }

    sealed interface IntroState {
        data object Loading : IntroState
        data class Ready(val intro: BiliSourceIntro) : IntroState
        data class ExternalReady(val target: SourceCommentTarget) : IntroState
        /** Current song has no supported comment source. */
        data object Empty : IntroState
        data object Error : IntroState
    }

    enum class CommentsLoadState {
        INITIAL_LOADING,
        READY,
        LOADING_MORE,
        END,
        ERROR
    }

    /** 精选 (Bili sort=2) / 最新 (Bili sort=0)，各自独立翻页。 */
    enum class CommentSort(val biliSort: Int) {
        FEATURED(2),
        LATEST(0)
    }

    data class CommentsState(
        val items: List<BiliClient.BiliRichComment> = emptyList(),
        val loadState: CommentsLoadState = CommentsLoadState.INITIAL_LOADING,
        /** Non-fatal page error; items are kept and a retry row is shown. */
        val pageError: String? = null,
        val page: Int = 0,
        val hasMore: Boolean = false
    )

    data class ReplyThreadState(
        val items: List<BiliClient.BiliRichComment> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
        val page: Int = 0,
        val hasMore: Boolean = false
    )

    data class ReplyTarget(
        val rootRpid: String,
        val parentRpid: String,
        val targetUserName: String
    )

    data class SourceUiState(
        val bvid: String = "",
        val aid: Long = 0L,
        val provider: SourceCommentProvider? = null,
        val sourceKey: String = "",
        val sourceId: String = "",
        val externalCursor: String = "",
        val intro: IntroState = IntroState.Empty,
        val commentSort: CommentSort = CommentSort.FEATURED,
        val comments: CommentsState = CommentsState(
            loadState = CommentsLoadState.INITIAL_LOADING
        ),
        val replies: Map<String, ReplyThreadState> = emptyMap(),
        val replyCursors: Map<String, String> = emptyMap(),
        val replyTarget: ReplyTarget? = null,
        val sending: Boolean = false,
        val sendResultEvent: String? = null,
        val showOriginalIntro: Boolean = false,
        val loadingOriginalIntro: Boolean = false,
        val originalIntro: BiliOriginalIntro? = null,
        val originalIntroError: Boolean = false,
        val showingOriginalCommentIds: Set<String> = emptySet()
    )

    private val _uiState = MutableStateFlow(SourceUiState())
    val uiState: StateFlow<SourceUiState> = _uiState

    private var sourceGen = 0L
    private var preloadJob: Job? = null
    private var moreJob: Job? = null
    private var originalIntroJob: Job? = null
    private val replyJobs = mutableMapOf<String, Job>()
    private val originalIntroCache = mutableMapOf<String, BiliOriginalIntro>()

    /**
     * Called when the playing song changes (also fires while the user stays on
     * PLAYER, so the first comment page is preloaded before swiping to SOURCE).
     * Background work only: never blocks playback.
     */
    fun onSongChanged(song: SongItem?) {
        val bvid = song?.biliBvidOrNull()
        val aidHint = song?.audioId?.trim()?.toLongOrNull() ?: 0L
        if (!bvid.isNullOrBlank()) {
            val nextKey = "bilibili:$bvid"
            if (nextKey == _uiState.value.sourceKey) return
            val gen = ++sourceGen
            cancelPending()
            _uiState.value = SourceUiState(
                bvid = bvid,
                aid = aidHint,
                provider = SourceCommentProvider.BILIBILI,
                sourceKey = nextKey,
                sourceId = bvid,
                intro = IntroState.Loading,
                comments = CommentsState(loadState = CommentsLoadState.INITIAL_LOADING)
            )
            preloadJob = viewModelScope.launch {
                val cached = repository.cached(bvid)
                if (cached != null) {
                    if (gen == sourceGen) applySnapshot(gen, cached.intro, cached.firstComments)
                    return@launch
                }
                val snapshot = repository.preload(bvid, aidHint)
                if (gen != sourceGen) return@launch
                if (snapshot == null) {
                    _uiState.value = _uiState.value.copy(intro = IntroState.Error)
                    return@launch
                }
                applySnapshot(gen, snapshot.intro, snapshot.firstComments)
            }
            return
        }

        val recordingSource = song?.movRecordingSource()
        val externalTarget = when (recordingSource) {
            MovRecordingSource.NETEASE -> song.id.takeIf { it > 0L }?.let { songId ->
                SourceCommentTarget(
                    provider = SourceCommentProvider.NETEASE,
                    id = songId.toString(),
                    title = song.displayName(),
                    subtitle = song.displayArtist()
                )
            }
            MovRecordingSource.QQ -> song.audioId?.trim()?.takeIf { it.isNotEmpty() }?.let { mid ->
                SourceCommentTarget(
                    provider = SourceCommentProvider.QQ,
                    id = mid,
                    title = song.displayName(),
                    subtitle = song.displayArtist()
                )
            }
            else -> null
        }

        if (externalTarget == null) {
            sourceGen += 1
            cancelPending()
            _uiState.value = SourceUiState(intro = IntroState.Empty)
            return
        }
        if (externalTarget.key == _uiState.value.sourceKey) return
        val gen = ++sourceGen
        cancelPending()
        _uiState.value = SourceUiState(
            provider = externalTarget.provider,
            sourceKey = externalTarget.key,
            sourceId = externalTarget.id,
            intro = IntroState.ExternalReady(externalTarget),
            comments = CommentsState(loadState = CommentsLoadState.INITIAL_LOADING)
        )
        preloadJob = viewModelScope.launch {
            val cached = externalComments.cachedFirstPage(externalTarget.key)
            val result = cached ?: externalComments.loadComments(
                provider = externalTarget.provider,
                id = externalTarget.id,
                featured = true,
                page = 1
            )
            if (gen != sourceGen) return@launch
            if (result == null) {
                _uiState.value = _uiState.value.copy(
                    comments = CommentsState(loadState = CommentsLoadState.ERROR)
                )
                return@launch
            }
            applyExternalPage(gen, result, page = 1)
        }
    }

    private fun applyExternalPage(
        gen: Long,
        result: moe.ouom.neriplayer.core.classical.source.SourceCommentPage,
        page: Int
    ) {
        if (gen != sourceGen) return
        val items = result.items.distinctBy { it.rpid }.take(MAX_COMMENT_ITEMS)
        _uiState.value = _uiState.value.copy(
            externalCursor = result.nextCursor,
            comments = CommentsState(
                items = items,
                loadState = if (result.hasMore && items.size < MAX_COMMENT_ITEMS) {
                    CommentsLoadState.READY
                } else {
                    CommentsLoadState.END
                },
                page = page,
                hasMore = result.hasMore && items.size < MAX_COMMENT_ITEMS
            )
        )
    }

    private fun applySnapshot(
        gen: Long,
        intro: BiliSourceIntro,
        firstPage: BiliClient.BiliCommentPage?
    ) {
        if (gen != sourceGen) return
        val comments = when {
            firstPage == null -> CommentsState(
                loadState = CommentsLoadState.ERROR,
                pageError = null
            )
            firstPage.items.isEmpty() && !firstPage.hasMore -> CommentsState(
                items = emptyList(),
                loadState = CommentsLoadState.END,
                page = 1,
                hasMore = false
            )
            else -> CommentsState(
                items = firstPage.items.distinctBy { it.rpid }.take(MAX_COMMENT_ITEMS),
                loadState = if (firstPage.hasMore) {
                    CommentsLoadState.READY
                } else {
                    CommentsLoadState.END
                },
                page = 1,
                hasMore = firstPage.hasMore
            )
        }
        _uiState.value = _uiState.value.copy(
            aid = intro.aid,
            intro = IntroState.Ready(intro),
            comments = comments
        )
    }

    private fun cancelPending() {
        preloadJob?.cancel()
        preloadJob = null
        moreJob?.cancel()
        moreJob = null
        originalIntroJob?.cancel()
        originalIntroJob = null
        replyJobs.values.forEach { it.cancel() }
        replyJobs.clear()
    }

    /**
     * Toggle between Bilibili translated intro/description/parts and the original Chinese text.
     * Fetches the original video info on demand and caches it by bvid in ViewModel state.
     */
    fun toggleOriginalIntro() {
        val state = _uiState.value
        val bvid = state.bvid
        if (bvid.isBlank()) return
        if (state.showOriginalIntro) {
            _uiState.value = state.copy(showOriginalIntro = false, originalIntroError = false)
            return
        }
        val cached = state.originalIntro ?: originalIntroCache[bvid]
        if (cached != null) {
            _uiState.value = state.copy(
                originalIntro = cached,
                showOriginalIntro = true,
                loadingOriginalIntro = false,
                originalIntroError = false
            )
            return
        }
        if (state.loadingOriginalIntro) return
        val intro = (state.intro as? IntroState.Ready)?.intro
        if (intro != null && !intro.isTranslated) {
            // Only part titles carry inline originalPart without needing a network request
            _uiState.value = state.copy(showOriginalIntro = true, originalIntroError = false)
            return
        }
        val gen = sourceGen
        _uiState.value = state.copy(loadingOriginalIntro = true, originalIntroError = false)
        originalIntroJob?.cancel()
        originalIntroJob = viewModelScope.launch {
            val loaded = repository.loadOriginalIntro(bvid)
            if (gen != sourceGen) return@launch
            if (loaded != null) {
                originalIntroCache[bvid] = loaded
                _uiState.value = _uiState.value.copy(
                    originalIntro = loaded,
                    showOriginalIntro = true,
                    loadingOriginalIntro = false,
                    originalIntroError = false
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    loadingOriginalIntro = false,
                    originalIntroError = true
                )
            }
        }
    }

    /** Toggle original vs translated text for a single comment or reply (zero network requests). */
    fun toggleCommentOriginal(rpid: String) {
        if (rpid.isBlank()) return
        val current = _uiState.value.showingOriginalCommentIds
        val next = if (rpid in current) current - rpid else current + rpid
        _uiState.value = _uiState.value.copy(showingOriginalCommentIds = next)
    }

    /** Load the next comment page. No-op unless scrolled near the bottom. */
    fun loadMore() {
        val state = _uiState.value
        val comments = state.comments
        val provider = state.provider ?: return
        if (provider == SourceCommentProvider.BILIBILI && state.aid <= 0L) return
        if (provider != SourceCommentProvider.BILIBILI && state.sourceId.isBlank()) return
        if (comments.loadState == CommentsLoadState.INITIAL_LOADING ||
            comments.loadState == CommentsLoadState.LOADING_MORE ||
            comments.loadState == CommentsLoadState.END
        ) {
            return
        }
        if (!comments.hasMore || moreJob?.isActive == true) return
        val gen = sourceGen
        val nextPage = comments.page + 1
        _uiState.value = state.copy(
            comments = comments.copy(
                loadState = CommentsLoadState.LOADING_MORE,
                pageError = null
            )
        )
        moreJob = viewModelScope.launch {
            if (provider == SourceCommentProvider.BILIBILI) {
                val result = repository.loadCommentPage(
                    state.aid,
                    nextPage,
                    sort = state.commentSort.biliSort
                )
                if (gen != sourceGen) return@launch
                val current = _uiState.value.comments
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        comments = current.copy(
                            loadState = CommentsLoadState.ERROR,
                            pageError = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                        )
                    )
                    return@launch
                }
                val merged = (current.items + result.items).distinctBy { it.rpid }.take(MAX_COMMENT_ITEMS)
                val reachedCap = merged.size >= MAX_COMMENT_ITEMS
                _uiState.value = _uiState.value.copy(
                    comments = current.copy(
                        items = merged,
                        loadState = if (!result.hasMore || reachedCap) {
                            CommentsLoadState.END
                        } else {
                            CommentsLoadState.READY
                        },
                        pageError = null,
                        page = nextPage,
                        hasMore = result.hasMore && !reachedCap
                    )
                )
            } else {
                val result = externalComments.loadComments(
                    provider = provider,
                    id = state.sourceId,
                    featured = state.commentSort == CommentSort.FEATURED,
                    page = nextPage,
                    cursor = state.externalCursor
                )
                if (gen != sourceGen) return@launch
                val current = _uiState.value.comments
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        comments = current.copy(
                            loadState = CommentsLoadState.ERROR,
                            pageError = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                        )
                    )
                    return@launch
                }
                val merged = (current.items + result.items).distinctBy { it.rpid }.take(MAX_COMMENT_ITEMS)
                val reachedCap = merged.size >= MAX_COMMENT_ITEMS
                _uiState.value = _uiState.value.copy(
                    externalCursor = result.nextCursor,
                    comments = current.copy(
                        items = merged,
                        loadState = if (!result.hasMore || reachedCap) {
                            CommentsLoadState.END
                        } else {
                            CommentsLoadState.READY
                        },
                        pageError = null,
                        page = nextPage,
                        hasMore = result.hasMore && !reachedCap
                    )
                )
            }
        }
    }

    /** Switch 精选/最新：独立翻页，切换即从第 1 页重载。 */
    fun setCommentSort(sort: CommentSort) {
        val state = _uiState.value
        if (state.sourceKey.isBlank() || state.commentSort == sort) return
        reloadFirstPage(sort)
    }

    /** Retry after a page failure. First-page failure reloads from page 1. */
    fun retry() {
        val state = _uiState.value
        if (state.sourceKey.isBlank()) return
        if (state.comments.items.isEmpty()) {
            reloadFirstPage(state.commentSort)
        } else {
            _uiState.value = state.copy(
                comments = state.comments.copy(
                    loadState = CommentsLoadState.READY,
                    pageError = null
                )
            )
            loadMore()
        }
    }

    private fun reloadFirstPage(sort: CommentSort) {
        val state = _uiState.value
        val provider = state.provider ?: return
        val gen = ++sourceGen
        cancelPending()
        _uiState.value = state.copy(
            commentSort = sort,
            externalCursor = "",
            replies = emptyMap(),
            replyCursors = emptyMap(),
            comments = CommentsState(loadState = CommentsLoadState.INITIAL_LOADING)
        )
        preloadJob = viewModelScope.launch {
            if (provider == SourceCommentProvider.BILIBILI) {
                val result = repository.loadCommentPage(
                    state.aid,
                    page = 1,
                    sort = sort.biliSort
                )
                if (gen != sourceGen) return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        comments = CommentsState(loadState = CommentsLoadState.ERROR)
                    )
                    return@launch
                }
                _uiState.value = _uiState.value.copy(
                    comments = CommentsState(
                        items = result.items.distinctBy { it.rpid }.take(MAX_COMMENT_ITEMS),
                        loadState = if (result.hasMore) {
                            CommentsLoadState.READY
                        } else {
                            CommentsLoadState.END
                        },
                        page = 1,
                        hasMore = result.hasMore
                    )
                )
            } else {
                val result = externalComments.loadComments(
                    provider = provider,
                    id = state.sourceId,
                    featured = sort == CommentSort.FEATURED,
                    page = 1,
                    cursor = ""
                )
                if (gen != sourceGen) return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        comments = CommentsState(loadState = CommentsLoadState.ERROR)
                    )
                    return@launch
                }
                applyExternalPage(gen, result, page = 1)
            }
        }
    }

    /** Expand or collapse the reply thread under [rootRpid]. Replies load on demand. */
    fun toggleReplies(rootRpid: String) {
        val state = _uiState.value
        val provider = state.provider ?: return
        if (rootRpid.isBlank()) return
        if (provider == SourceCommentProvider.BILIBILI && state.aid <= 0L) return
        if (state.replies.containsKey(rootRpid)) {
            replyJobs.remove(rootRpid)?.cancel()
            _uiState.value = state.copy(
                replies = state.replies - rootRpid,
                replyCursors = state.replyCursors - rootRpid
            )
            return
        }
        if (provider == SourceCommentProvider.QQ) {
            val inline = state.comments.items.firstOrNull { it.rpid == rootRpid }?.repliesPreview.orEmpty()
            _uiState.value = state.copy(
                replies = state.replies + (
                    rootRpid to ReplyThreadState(
                        items = inline,
                        loading = false,
                        page = 1,
                        hasMore = false
                    )
                    )
            )
            return
        }
        _uiState.value = state.copy(
            replies = state.replies + (rootRpid to ReplyThreadState(loading = true))
        )
        val gen = sourceGen
        val job = viewModelScope.launch {
            if (provider == SourceCommentProvider.BILIBILI) {
                val result = repository.loadReplies(state.aid, rootRpid, page = 1)
                if (gen != sourceGen) return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        replies = _uiState.value.replies + (
                            rootRpid to ReplyThreadState(
                                loading = false,
                                error = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                            )
                            )
                    )
                    return@launch
                }
                _uiState.value = _uiState.value.copy(
                    replies = _uiState.value.replies + (
                        rootRpid to ReplyThreadState(
                            items = result.items.distinctBy { it.rpid },
                            loading = false,
                            page = 1,
                            hasMore = result.hasMore
                        )
                        )
                )
            } else {
                val result = externalComments.loadReplies(
                    provider = provider,
                    id = state.sourceId,
                    rootCommentId = rootRpid,
                    cursor = ""
                )
                if (gen != sourceGen) return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        replies = _uiState.value.replies + (
                            rootRpid to ReplyThreadState(
                                loading = false,
                                error = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                            )
                            )
                    )
                    return@launch
                }
                _uiState.value = _uiState.value.copy(
                    replies = _uiState.value.replies + (
                        rootRpid to ReplyThreadState(
                            items = result.items.distinctBy { it.rpid },
                            loading = false,
                            page = 1,
                            hasMore = result.hasMore
                        )
                        ),
                    replyCursors = _uiState.value.replyCursors + (rootRpid to result.nextCursor)
                )
            }
        }
        replyJobs[rootRpid] = job
    }

    fun loadMoreReplies(rootRpid: String) {
        val state = _uiState.value
        val provider = state.provider ?: return
        val thread = state.replies[rootRpid] ?: return
        if (thread.loading || !thread.hasMore) return
        if (provider == SourceCommentProvider.BILIBILI && state.aid <= 0L) return
        if (provider == SourceCommentProvider.QQ) return
        if (replyJobs[rootRpid]?.isActive == true) return
        _uiState.value = state.copy(
            replies = state.replies + (rootRpid to thread.copy(loading = true, error = null))
        )
        val gen = sourceGen
        val nextPage = thread.page + 1
        replyJobs[rootRpid] = viewModelScope.launch {
            if (provider == SourceCommentProvider.BILIBILI) {
                val result = repository.loadReplies(state.aid, rootRpid, nextPage)
                if (gen != sourceGen) return@launch
                val current = _uiState.value.replies[rootRpid] ?: return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        replies = _uiState.value.replies + (
                            rootRpid to current.copy(
                                loading = false,
                                error = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                            )
                            )
                    )
                    return@launch
                }
                _uiState.value = _uiState.value.copy(
                    replies = _uiState.value.replies + (
                        rootRpid to current.copy(
                            items = (current.items + result.items).distinctBy { it.rpid },
                            loading = false,
                            page = nextPage,
                            hasMore = result.hasMore
                        )
                        )
                )
            } else {
                val cursor = _uiState.value.replyCursors[rootRpid].orEmpty()
                val result = externalComments.loadReplies(
                    provider = provider,
                    id = state.sourceId,
                    rootCommentId = rootRpid,
                    cursor = cursor
                )
                if (gen != sourceGen) return@launch
                val current = _uiState.value.replies[rootRpid] ?: return@launch
                if (result == null) {
                    _uiState.value = _uiState.value.copy(
                        replies = _uiState.value.replies + (
                            rootRpid to current.copy(
                                loading = false,
                                error = appString(R.string.source_load_failed_retry, "Failed to load, tap to retry")
                            )
                            )
                    )
                    return@launch
                }
                _uiState.value = _uiState.value.copy(
                    replies = _uiState.value.replies + (
                        rootRpid to current.copy(
                            items = (current.items + result.items).distinctBy { it.rpid },
                            loading = false,
                            page = nextPage,
                            hasMore = result.hasMore
                        )
                        ),
                    replyCursors = _uiState.value.replyCursors + (rootRpid to result.nextCursor)
                )
            }
        }
    }

    fun setReplyTarget(target: ReplyTarget?) {
        _uiState.value = _uiState.value.copy(replyTarget = target)
    }

    fun clearSendResultEvent() {
        _uiState.value = _uiState.value.copy(sendResultEvent = null)
    }

    fun sendComment(message: String, onSuccess: () -> Unit = {}) {
        val trimmed = message.trim()
        if (trimmed.isBlank()) return
        val state = _uiState.value
        val provider = state.provider ?: return
        if (provider == SourceCommentProvider.BILIBILI && state.aid <= 0L) return
        if (provider != SourceCommentProvider.BILIBILI && state.sourceId.isBlank()) return
        if (state.sending) return
        val target = state.replyTarget
        val gen = sourceGen
        _uiState.value = state.copy(sending = true, sendResultEvent = null)
        viewModelScope.launch {
            val result = if (provider == SourceCommentProvider.BILIBILI) {
                repository.sendComment(
                    avid = state.aid,
                    message = trimmed,
                    rootRpid = target?.rootRpid,
                    parentRpid = target?.parentRpid
                )
            } else {
                externalComments.sendComment(
                    provider = provider,
                    id = state.sourceId,
                    message = trimmed,
                    rootCommentId = target?.rootRpid,
                    parentCommentId = target?.parentRpid
                )
            }
            if (gen != sourceGen) return@launch
            result.fold(
                onSuccess = { newComment ->
                    val cur = _uiState.value
                    if (target == null) {
                        val updatedComments = cur.comments.copy(
                            items = (listOf(newComment) + cur.comments.items).distinctBy { it.rpid }
                        )
                        _uiState.value = cur.copy(
                            sending = false,
                            replyTarget = null,
                            comments = updatedComments,
                            sendResultEvent = appString(R.string.source_comment_sent, "Comment posted")
                        )
                    } else {
                        val parentItem = cur.comments.items.firstOrNull { it.rpid == target.rootRpid }
                        val thread = cur.replies[target.rootRpid]
                        val baseItems = if (thread != null && thread.items.isNotEmpty()) {
                            thread.items
                        } else {
                            parentItem?.repliesPreview.orEmpty()
                        }
                        val updatedThread = (thread ?: ReplyThreadState()).copy(
                            items = (baseItems + newComment).distinctBy { r -> r.rpid }
                        )
                        val updatedComments = if (parentItem != null) {
                            cur.comments.copy(
                                items = cur.comments.items.map { item ->
                                    if (item.rpid == target.rootRpid) {
                                        item.copy(replyCount = item.replyCount + 1)
                                    } else {
                                        item
                                    }
                                }
                            )
                        } else {
                            cur.comments
                        }
                        _uiState.value = cur.copy(
                            sending = false,
                            replyTarget = null,
                            comments = updatedComments,
                            replies = cur.replies + (target.rootRpid to updatedThread),
                            sendResultEvent = appString(R.string.source_reply_sent, "Reply posted")
                        )
                    }
                    onSuccess()
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        sending = false,
                        sendResultEvent = error.message ?: appString(R.string.source_comment_send_failed, "Failed to send, please try again later")
                    )
                }
            )
        }
    }

    override fun onCleared() {
        cancelPending()
        super.onCleared()
    }
}
