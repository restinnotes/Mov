package moe.ouom.neriplayer.ui.viewmodel.tab

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.core.api.bili.BiliClient.UploaderVideo
import moe.ouom.neriplayer.core.api.bili.BiliFeedVideo
import moe.ouom.neriplayer.core.api.bili.BiliFollow
import moe.ouom.neriplayer.core.api.bili.BiliLoginRequired
import moe.ouom.neriplayer.core.api.bili.BiliPost
import moe.ouom.neriplayer.core.api.bili.BiliRadarSession
import moe.ouom.neriplayer.core.api.bili.RadarHistorySignal
import moe.ouom.neriplayer.core.api.bili.extractRadarSeedBvids
import moe.ouom.neriplayer.core.api.bili.radarPattern
import moe.ouom.neriplayer.core.api.bili.rankRadarVideos
import moe.ouom.neriplayer.core.api.bili.BiliVideoPartition
import moe.ouom.neriplayer.data.history.PlayHistoryRepository
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.core.logging.NPLogger
import org.json.JSONArray
import org.json.JSONObject

internal data class ClassicalRadar(
    val videos: List<UploaderVideo> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val expired: Boolean = false,
    val emptyBatch: Boolean = false,
)

internal data class MusicUpdates(
    val account: Long = 0L,
    val focusedUps: List<BiliFollow> = emptyList(),
    val videos: List<BiliFeedVideo> = emptyList(),
    val hasMoreVideos: Boolean = false,
    val loadingMoreVideos: Boolean = false,
    val posts: List<BiliPost>? = null,
    val hasMorePosts: Boolean = false,
    val loadingMorePosts: Boolean = false,
    val follows: List<BiliFollow> = emptyList(),
    val loadingFollows: Boolean = false,
    val musicUploaderMids: Set<Long> = emptySet(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loginRequired: Boolean = false,
    val postsFailed: Boolean = false,
) {
    val focusedUp: BiliFollow?
        get() = focusedUps.singleOrNull()
}

internal data class FilteredMusicVideos(
    val items: List<BiliFeedVideo>,
    val musicMids: Set<Long>,
    val failedCount: Int,
)

private const val TAG = "NERI-MusicUpdates"
private const val BILI_MUSIC_ROOT_TID = 3
private const val INITIAL_VIDEO_SCAN_PAGES = 6
private const val LOAD_MORE_VIDEO_PAGES = 3
private const val TARGET_INITIAL_MUSIC_VIDEOS = 18
private const val TARGET_LOAD_MORE_MUSIC_VIDEOS = 10
private const val FOCUSED_UP_PAGE_SIZE = 20
private const val INITIAL_POST_SCAN_PAGES = 3
private const val LOAD_MORE_POST_PAGES = 2
private const val TARGET_INITIAL_MUSIC_POSTS = 12
private const val PARTITION_CONCURRENCY = 4
private const val MAX_CACHED_PARTITIONS = 600
private const val MAX_CACHED_HOME_VIDEOS = 12

internal fun mergeFeedVideos(
    existing: List<BiliFeedVideo>,
    incoming: List<BiliFeedVideo>,
): List<BiliFeedVideo> {
    val byBvid = linkedMapOf<String, BiliFeedVideo>()
    for (entry in existing + incoming) {
        val prev = byBvid[entry.video.bvid]
        if (prev == null || (entry.video.pubdate ?: 0L) > (prev.video.pubdate ?: 0L)) {
            byBvid[entry.video.bvid] = entry
        }
    }
    return byBvid.values.sortedByDescending { it.video.pubdate ?: 0L }
}

internal suspend fun filterMusicPartitionVideos(
    candidates: List<UploaderVideo>,
    resolvePartition: suspend (String) -> BiliVideoPartition?,
): FilteredMusicVideos = coroutineScope {
    val visible = candidates.distinctBy { it.bvid }
    val accepted = mutableListOf<BiliFeedVideo>()
    val musicMids = linkedSetOf<Long>()
    var failedCount = 0
    for (batch in visible.chunked(PARTITION_CONCURRENCY)) {
        val partitions = batch.map { video ->
            async {
                try {
                    resolvePartition(video.bvid)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()
        partitions.forEachIndexed { index, partition ->
            val video = batch[index]
            if (partition == null) {
                failedCount += 1
            } else if (partition.isMusic) {
                val resolvedVideo = if ((video.pubdate ?: 0L) <= 0L && partition.pubdateSec > 0L) {
                    video.copy(pubdate = partition.pubdateSec)
                } else {
                    video
                }
                accepted += BiliFeedVideo(video = resolvedVideo, partitionName = partition.displayName)
                if (resolvedVideo.uploaderMid > 0L) musicMids += resolvedVideo.uploaderMid
            }
        }
    }
    FilteredMusicVideos(items = accepted, musicMids = musicMids, failedCount = failedCount)
}

internal suspend fun classifyDynamicPosts(
    candidates: List<BiliPost>,
    musicUploaderMids: Set<Long>,
    resolvePartition: suspend (String) -> BiliVideoPartition?,
): List<BiliPost> = coroutineScope {
    val visible = candidates.distinctBy { it.id }
    val forwardedBvids = visible.mapNotNull { it.forwarded?.video?.bvid }.distinct()
    val partitionByBvid = mutableMapOf<String, BiliVideoPartition>()
    for (batch in forwardedBvids.chunked(PARTITION_CONCURRENCY)) {
        val results = batch.map { bvid ->
            async {
                bvid to try {
                    resolvePartition(bvid)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()
        results.forEach { (bvid, partition) ->
            if (partition != null) partitionByBvid[bvid] = partition
        }
    }
    visible.map { post ->
        val forwardedVideoBvid = post.forwarded?.video?.bvid
        val forwardedIsMusic = forwardedVideoBvid != null && partitionByBvid[forwardedVideoBvid]?.isMusic == true
        val authorIsMusic = post.up.mid in musicUploaderMids ||
            (post.forwarded != null && post.forwarded.authorMid in musicUploaderMids)
        post.copy(isMusicRelated = authorIsMusic || forwardedIsMusic)
    }
}

internal class MusicUpdatesViewModel(application: Application) : AndroidViewModel(application) {
    private val client = AppContainer.biliClient
    private val prefs = application.getSharedPreferences("mov_bili_music_feed", Context.MODE_PRIVATE)
    private val partitionCache = ConcurrentHashMap<String, BiliVideoPartition>()
    private val mutable = MutableStateFlow(MusicUpdates())
    val state = mutable.asStateFlow()

    private val pattern by lazy {
        application.assets.open("bili_classical_patterns.txt").bufferedReader().use { radarPattern(it.readText()) }
    }
    private val exclusionPattern by lazy {
        runCatching {
            application.assets.open("bili_radar_exclusions.txt").bufferedReader().use { radarPattern(it.readText()) }
        }.getOrNull()
    }
    private val historyRepo by lazy { PlayHistoryRepository.getInstance(application) }
    private var radarSession = BiliRadarSession()
    private var radarVerifiedAccount = false
    private var radarSeedCursor = 0
    private var radarJob: Job? = null
    private val radarState = MutableStateFlow(ClassicalRadar())
    val radar = radarState.asStateFlow()

    private var offline = false
    private var demoRadarBatch = 0

    fun refreshRadar() {
        if (MovDemoStub.enabled) {
            demoRadarBatch += 1
            radarState.value = ClassicalRadar(
                videos = MovDemoStub.radarBatch(getApplication(), demoRadarBatch),
                loading = false,
            )
            return
        }
        if (offline || radarJob?.isActive == true) return
        val accountMid = mutable.value.account
        if (accountMid <= 0L) {
            radarState.value = ClassicalRadar(expired = true)
            return
        }
        val session = radarSession
        val previous = radarState.value.videos
        radarState.value = ClassicalRadar(previous, loading = true)
        radarJob = viewModelScope.launch {
            try {
                val historySignals = historyRepo.historyFlow.value.map { entry ->
                    RadarHistorySignal(
                        bvid = entry.audioId?.takeIf { it.startsWith("BV") },
                        title = entry.customName ?: entry.name,
                        artist = entry.customArtist ?: entry.artist,
                        album = entry.album,
                    )
                }
                val allSeeds = extractRadarSeedBvids(historySignals, limit = 16)
                val pageSeeds = if (allSeeds.isNotEmpty()) {
                    val picked = List(minOf(2, allSeeds.size)) { i ->
                        allSeeds[(radarSeedCursor + i) % allSeeds.size]
                    }
                    radarSeedCursor = (radarSeedCursor + picked.size) % allSeeds.size
                    picked
                } else {
                    emptyList()
                }
                var pageCalls = 0
                val videos = withContext(Dispatchers.IO) {
                    if (!radarVerifiedAccount) {
                        val valid = client.validateLoginSession(expectedMid = accountMid)
                        if (valid == false) throw BiliLoginRequired()
                        if (valid == true) radarVerifiedAccount = true
                    }
                    session.scan { page ->
                        val isFirstCall = pageCalls == 0
                        pageCalls += 1
                        val merged = LinkedHashMap<String, UploaderVideo>()
                        var homeError: Exception? = null
                        try {
                            client.getClassicalRadarPage(page, pattern, exclusionPattern).forEach {
                                merged.putIfAbsent(it.bvid, it)
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (login: BiliLoginRequired) {
                            throw login
                        } catch (err: Exception) {
                            homeError = err
                        }
                        if (isFirstCall && pageSeeds.isNotEmpty()) {
                            for (seed in pageSeeds) {
                                try {
                                    client.getClassicalRadarRelated(seed, pattern, exclusionPattern).forEach {
                                        merged.putIfAbsent(it.bvid, it)
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (login: BiliLoginRequired) {
                                    throw login
                                } catch (_: Exception) {
                                    // Keep home feed results if a related seed fails.
                                }
                            }
                        }
                        if (merged.isEmpty() && homeError != null) throw homeError
                        merged.values.toList()
                    }
                }
                ensureActive()
                val ranked = rankRadarVideos(videos, historySignals)
                radarState.value = ClassicalRadar(ranked.ifEmpty { previous }, emptyBatch = ranked.isEmpty())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                ensureActive()
                radarVerifiedAccount = false
                radarState.value = ClassicalRadar(expired = true)
            } catch (_: Exception) {
                ensureActive()
                radarState.value = ClassicalRadar(previous, failed = true)
            }
        }
    }

    private var refreshJob: Job? = null
    private var loadMoreVideosJob: Job? = null
    private var postsJob: Job? = null
    private var followsJob: Job? = null
    private var lastLoad: Long? = null

    // Snapshot of the global following feed so clearing a focused UP restores instantly.
    private var allVideos: List<BiliFeedVideo> = emptyList()
    private var allVideoOffset: String = ""
    private var allHasMoreVideos: Boolean = false
    private var allPosts: List<BiliPost>? = null
    private var allPostOffset: String = ""
    private var allHasMorePosts: Boolean = false

    // Pagination cursors when focused on a single UP.
    private var focusedVideoPage: Int = 0
    private var focusedPostOffset: String = ""

    init {
        loadPartitionCache()
    }

    fun bind(mid: Long, offline: Boolean) {
        if (MovDemoStub.enabled) {
            this.offline = false
            val ctx = getApplication<Application>()
            val demoFollows = MovDemoStub.follows(ctx)
            val demoVideos = MovDemoStub.feedVideos(ctx)
            allVideos = demoVideos
            mutable.value = MusicUpdates(
                account = MovDemoStub.demoAccountMid(ctx),
                videos = demoVideos,
                follows = demoFollows,
                musicUploaderMids = demoFollows.map { it.mid }.toSet(),
                loading = false,
            )
            if (radarState.value.videos.isEmpty()) {
                radarState.value = ClassicalRadar(
                    videos = MovDemoStub.radarBatch(ctx, demoRadarBatch),
                    loading = false,
                )
            }
            return
        }
        if (mutable.value.account != mid || this.offline != offline) {
            this.offline = offline
            radarJob?.cancel()
            radarJob = null
            radarSession = BiliRadarSession()
            radarVerifiedAccount = false
            radarSeedCursor = 0
            radarState.value = ClassicalRadar()
            refreshJob?.cancel()
            loadMoreVideosJob?.cancel()
            postsJob?.cancel()
            followsJob?.cancel()
            lastLoad = null
            allVideoOffset = ""
            allHasMoreVideos = false
            allPosts = null
            allPostOffset = ""
            allHasMorePosts = false
            focusedVideoPage = 0
            focusedPostOffset = ""
            val knownMusicMids = loadKnownMusicMids(mid)
            allVideos = if (mid > 0L) loadCachedVideos(mid) else emptyList()
            mutable.value = MusicUpdates(
                account = mid,
                videos = allVideos,
                musicUploaderMids = knownMusicMids,
            )
        }
        if (mid > 0L && refreshJob?.isActive != true &&
            lastLoad?.let { SystemClock.elapsedRealtime() - it < 10 * 60_000L } != true
        ) {
            refresh()
        }
    }

    fun focusUploader(up: BiliFollow?) {
        focusUploaders(listOfNotNull(up))
    }

    fun focusUploaders(ups: List<BiliFollow>) {
        val distinctUps = ups.distinctBy { it.mid }
        val mids = distinctUps.map { it.mid }.toSet()
        if (MovDemoStub.enabled) {
            val ctx = getApplication<Application>()
            val filtered = MovDemoStub.feedVideos(ctx, focusedMids = mids)
            mutable.update {
                it.copy(
                    focusedUps = distinctUps,
                    videos = filtered,
                    loading = false,
                    failed = false,
                )
            }
            return
        }
        val current = mutable.value
        if (current.account <= 0L) return
        if (mids == current.focusedUps.map { it.mid }.toSet()) return

        refreshJob?.cancel()
        loadMoreVideosJob?.cancel()
        postsJob?.cancel()
        focusedVideoPage = 0
        focusedPostOffset = ""

        if (distinctUps.isEmpty()) {
            mutable.update {
                it.copy(
                    focusedUps = emptyList(),
                    videos = allVideos,
                    hasMoreVideos = allHasMoreVideos,
                    loadingMoreVideos = false,
                    posts = allPosts,
                    hasMorePosts = allHasMorePosts,
                    loadingMorePosts = false,
                    loading = false,
                    failed = false,
                    postsFailed = false,
                )
            }
            if (allVideos.isEmpty()) refresh()
            return
        }

        val immediate = allVideos.filter { it.video.uploaderMid in mids }
        mutable.update {
            it.copy(
                focusedUps = distinctUps,
                videos = immediate,
                hasMoreVideos = false,
                loadingMoreVideos = false,
                posts = null,
                hasMorePosts = false,
                loadingMorePosts = false,
                loading = true,
                failed = false,
                postsFailed = false,
            )
        }
        refreshFocusedUploaders(distinctUps)
    }

    fun ensureFollowsLoaded() {
        if (MovDemoStub.enabled) return
        val current = mutable.value
        val mid = current.account
        if (mid <= 0L || current.loadingFollows || current.follows.isNotEmpty()) return
        followsJob?.cancel()
        mutable.update { it.copy(loadingFollows = true) }
        followsJob = viewModelScope.launch {
            try {
                val follows = client.getMyFollowings(mid)
                mutable.update { it.copy(follows = follows, loadingFollows = false) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.update { it.copy(loadingFollows = false, loginRequired = true) }
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to load followings for filter", error)
                mutable.update { it.copy(loadingFollows = false) }
            }
        }
    }

    fun refresh() {
        if (MovDemoStub.enabled) {
            val ctx = getApplication<Application>()
            val focusedMids = mutable.value.focusedUps.map { it.mid }.toSet()
            mutable.update {
                it.copy(videos = MovDemoStub.feedVideos(ctx, focusedMids), loading = false, failed = false)
            }
            return
        }
        val current = mutable.value
        val mid = current.account
        if (mid <= 0L) return
        val focusedList = current.focusedUps
        if (focusedList.isNotEmpty()) {
            refreshFocusedUploaders(focusedList)
            return
        }

        refreshJob?.cancel()
        loadMoreVideosJob?.cancel()
        postsJob?.cancel()
        allVideoOffset = ""
        allPostOffset = ""
        allPosts = null
        allHasMorePosts = false
        mutable.value = current.copy(
            loading = true,
            loadingMoreVideos = false,
            failed = false,
            loginRequired = false,
            posts = null,
            hasMorePosts = false,
            loadingMorePosts = false,
            postsFailed = false,
        )
        refreshJob = viewModelScope.launch {
            try {
                var offset = ""
                var hasMore = true
                val accumulated = mutableListOf<BiliFeedVideo>()
                val discoveredMusicMids = mutable.value.musicUploaderMids.toMutableSet()
                var pagesScanned = 0
                var totalCandidates = 0
                var totalPartitionFailures = 0

                while (hasMore && pagesScanned < INITIAL_VIDEO_SCAN_PAGES && accumulated.size < TARGET_INITIAL_MUSIC_VIDEOS) {
                    val page = client.getFollowingVideoFeed(mid = mid, offset = offset)
                    pagesScanned += 1
                    totalCandidates += page.items.size
                    val filtered = filterMusicPartitionVideos(
                        candidates = page.items,
                        resolvePartition = ::resolvePartition,
                    )
                    totalPartitionFailures += filtered.failedCount
                    discoveredMusicMids.addAll(filtered.musicMids)
                    val merged = mergeFeedVideos(accumulated, filtered.items)
                    accumulated.clear()
                    accumulated.addAll(merged)

                    val nextOffset = page.offset
                    hasMore = page.hasMore && nextOffset.isNotBlank() && nextOffset != offset
                    offset = nextOffset
                    allVideoOffset = offset
                    allHasMoreVideos = hasMore
                    allVideos = accumulated.toList()

                    mutable.update {
                        it.copy(
                            videos = allVideos,
                            hasMoreVideos = hasMore,
                            musicUploaderMids = discoveredMusicMids.toSet(),
                        )
                    }
                }

                savePartitionCache()
                saveKnownMusicMids(mid, discoveredMusicMids)
                saveCachedVideos(mid, accumulated)

                val significantFailure = totalCandidates > 0 &&
                    accumulated.isEmpty() &&
                    totalPartitionFailures >= totalCandidates
                mutable.update {
                    it.copy(
                        videos = allVideos,
                        hasMoreVideos = allHasMoreVideos,
                        musicUploaderMids = discoveredMusicMids.toSet(),
                        loading = false,
                        failed = significantFailure,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to refresh music feed", error)
                mutable.update { it.copy(loading = false, failed = true) }
            }
            lastLoad = SystemClock.elapsedRealtime()
        }
    }

    private fun refreshFocusedUploaders(ups: List<BiliFollow>) {
        val mid = mutable.value.account
        if (mid <= 0L || ups.isEmpty()) return
        refreshJob?.cancel()
        loadMoreVideosJob?.cancel()
        postsJob?.cancel()
        focusedVideoPage = 0
        focusedPostOffset = ""
        mutable.update {
            it.copy(
                loading = true,
                loadingMoreVideos = false,
                failed = false,
                posts = null,
                hasMorePosts = false,
                loadingMorePosts = false,
                postsFailed = false,
            )
        }
        val mids = ups.map { it.mid }.toSet()
        refreshJob = viewModelScope.launch {
            try {
                if (ups.size == 1) {
                    val up = ups.first()
                    val page = client.getUploaderVideos(
                        mid = up.mid,
                        page = 1,
                        pageSize = FOCUSED_UP_PAGE_SIZE,
                        tid = BILI_MUSIC_ROOT_TID,
                    )
                    focusedVideoPage = page.page
                    val items = page.items.map { video ->
                        BiliFeedVideo(
                            video = video.copy(
                                uploaderMid = up.mid,
                                uploaderName = video.uploaderName.ifBlank { up.name },
                            ),
                            partitionName = "",
                        )
                    }
                    val fromFeed = allVideos.filter { it.video.uploaderMid == up.mid }
                    val merged = mergeFeedVideos(fromFeed, items)
                    val updatedMusicMids = if (merged.isNotEmpty()) {
                        (mutable.value.musicUploaderMids + up.mid).also { saveKnownMusicMids(mid, it) }
                    } else {
                        mutable.value.musicUploaderMids
                    }
                    mutable.update {
                        it.copy(
                            videos = merged,
                            hasMoreVideos = page.hasMore,
                            musicUploaderMids = updatedMusicMids,
                            loading = false,
                            failed = false,
                        )
                    }
                } else {
                    val fetchedItems = coroutineScope {
                        ups.map { up ->
                            async {
                                try {
                                    val page = client.getUploaderVideos(
                                        mid = up.mid,
                                        page = 1,
                                        pageSize = FOCUSED_UP_PAGE_SIZE,
                                        tid = BILI_MUSIC_ROOT_TID,
                                    )
                                    page.items.map { video ->
                                        BiliFeedVideo(
                                            video = video.copy(
                                                uploaderMid = up.mid,
                                                uploaderName = video.uploaderName.ifBlank { up.name },
                                            ),
                                            partitionName = "",
                                        )
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (login: BiliLoginRequired) {
                                    throw login
                                } catch (_: Exception) {
                                    emptyList()
                                }
                            }
                        }.awaitAll().flatten()
                    }
                    val fromFeed = allVideos.filter { it.video.uploaderMid in mids }
                    val merged = mergeFeedVideos(fromFeed, fetchedItems)
                    val discovered = merged.mapNotNull { it.video.uploaderMid.takeIf { id -> id > 0L } }.toSet()
                    val updatedMusicMids = if (discovered.isNotEmpty()) {
                        (mutable.value.musicUploaderMids + discovered).also { saveKnownMusicMids(mid, it) }
                    } else {
                        mutable.value.musicUploaderMids
                    }
                    mutable.update {
                        it.copy(
                            videos = merged,
                            hasMoreVideos = false,
                            musicUploaderMids = updatedMusicMids,
                            loading = false,
                            failed = false,
                        )
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to refresh music videos for uploaders $mids", error)
                mutable.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    fun loadMoreVideos() {
        val current = mutable.value
        val mid = current.account
        if (mid <= 0L || current.loading || current.loadingMoreVideos || !current.hasMoreVideos) {
            return
        }
        val focused = current.focusedUp
        if (focused != null) {
            loadMoreFocusedVideos(focused)
            return
        }
        if (allVideoOffset.isBlank()) return
        loadMoreVideosJob?.cancel()
        mutable.update { it.copy(loadingMoreVideos = true, failed = false) }
        loadMoreVideosJob = viewModelScope.launch {
            try {
                var offset = allVideoOffset
                var hasMore = current.hasMoreVideos
                var pagesScanned = 0
                var addedCount = 0
                val discoveredMusicMids = mutable.value.musicUploaderMids.toMutableSet()
                var accumulated = allVideos

                while (hasMore && pagesScanned < LOAD_MORE_VIDEO_PAGES && addedCount < TARGET_LOAD_MORE_MUSIC_VIDEOS) {
                    val page = client.getFollowingVideoFeed(mid = mid, offset = offset)
                    pagesScanned += 1
                    val filtered = filterMusicPartitionVideos(
                        candidates = page.items,
                        resolvePartition = ::resolvePartition,
                    )
                    discoveredMusicMids.addAll(filtered.musicMids)
                    val beforeSize = accumulated.size
                    accumulated = mergeFeedVideos(accumulated, filtered.items)
                    addedCount += (accumulated.size - beforeSize).coerceAtLeast(0)

                    val nextOffset = page.offset
                    hasMore = page.hasMore && nextOffset.isNotBlank() && nextOffset != offset
                    offset = nextOffset
                    allVideoOffset = offset
                    allHasMoreVideos = hasMore
                    allVideos = accumulated
                }

                savePartitionCache()
                saveKnownMusicMids(mid, discoveredMusicMids)
                mutable.update {
                    it.copy(
                        videos = allVideos,
                        hasMoreVideos = allHasMoreVideos,
                        loadingMoreVideos = false,
                        musicUploaderMids = discoveredMusicMids.toSet(),
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to load more music videos", error)
                mutable.update { it.copy(loadingMoreVideos = false, failed = true) }
            }
        }
    }

    private fun loadMoreFocusedVideos(up: BiliFollow) {
        val mid = mutable.value.account
        val nextPage = focusedVideoPage + 1
        loadMoreVideosJob?.cancel()
        mutable.update { it.copy(loadingMoreVideos = true, failed = false) }
        loadMoreVideosJob = viewModelScope.launch {
            try {
                val page = client.getUploaderVideos(
                    mid = up.mid,
                    page = nextPage,
                    pageSize = FOCUSED_UP_PAGE_SIZE,
                    tid = BILI_MUSIC_ROOT_TID,
                )
                focusedVideoPage = page.page
                val incoming = page.items.map { video ->
                    BiliFeedVideo(
                        video = video.copy(
                            uploaderMid = up.mid,
                            uploaderName = video.uploaderName.ifBlank { up.name },
                        ),
                        partitionName = "",
                    )
                }
                val merged = mergeFeedVideos(mutable.value.videos, incoming)
                mutable.update {
                    it.copy(
                        videos = merged,
                        hasMoreVideos = page.hasMore,
                        loadingMoreVideos = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to load more videos for uploader ${up.mid}", error)
                mutable.update { it.copy(loadingMoreVideos = false, failed = true) }
            }
        }
    }

    fun loadPosts(reset: Boolean = true) {
        val current = mutable.value
        val mid = current.account
        if (mid <= 0L || postsJob?.isActive == true) return
        val focusedList = current.focusedUps
        if (focusedList.size == 1) {
            loadFocusedPosts(focusedList.first(), reset)
            return
        }
        if (focusedList.size > 1) {
            loadMultiFocusedPosts(focusedList)
            return
        }
        if (!reset && (!current.hasMorePosts || allPostOffset.isBlank())) return

        if (reset) {
            allPostOffset = ""
            mutable.update { it.copy(posts = null, hasMorePosts = false, loadingMorePosts = false, postsFailed = false) }
        } else {
            mutable.update { it.copy(loadingMorePosts = true, postsFailed = false) }
        }

        postsJob = viewModelScope.launch {
            try {
                var offset = if (reset) "" else allPostOffset
                var hasMore = true
                val maxPages = if (reset) INITIAL_POST_SCAN_PAGES else LOAD_MORE_POST_PAGES
                var pagesScanned = 0
                val collected = if (reset) mutableListOf() else current.posts.orEmpty().toMutableList()
                val seenIds = collected.mapTo(hashSetOf()) { it.id }

                while (hasMore && pagesScanned < maxPages) {
                    val page = client.getFollowingPostFeed(mid = mid, offset = offset)
                    pagesScanned += 1
                    val classified = classifyDynamicPosts(
                        candidates = page.items,
                        musicUploaderMids = mutable.value.musicUploaderMids,
                        resolvePartition = ::resolvePartition,
                    )
                    for (post in classified) {
                        if (seenIds.add(post.id)) collected += post
                    }
                    val nextOffset = page.offset
                    hasMore = page.hasMore && nextOffset.isNotBlank() && nextOffset != offset
                    offset = nextOffset
                    allPostOffset = offset

                    val musicPostCount = collected.count { it.isMusicRelated }
                    if (reset && musicPostCount >= TARGET_INITIAL_MUSIC_POSTS) break
                    if (!reset && classified.isNotEmpty()) break
                }

                savePartitionCache()
                allPosts = collected.toList()
                allHasMorePosts = hasMore
                mutable.update {
                    it.copy(
                        posts = allPosts,
                        hasMorePosts = hasMore,
                        loadingMorePosts = false,
                        postsFailed = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Failed to load dynamic posts", error)
                mutable.update {
                    it.copy(
                        posts = it.posts ?: emptyList(),
                        loadingMorePosts = false,
                        postsFailed = true,
                    )
                }
            }
        }
    }

    private fun loadMultiFocusedPosts(ups: List<BiliFollow>) {
        val mid = mutable.value.account
        val mids = ups.map { it.mid }.toSet()
        mutable.update { it.copy(posts = null, hasMorePosts = false, loadingMorePosts = false, postsFailed = false) }
        postsJob = viewModelScope.launch {
            try {
                val collected = coroutineScope {
                    ups.map { up ->
                        async {
                            try {
                                client.getSpacePostFeed(upMid = up.mid, offset = "").items
                                    .map { it.copy(isMusicRelated = true) }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (login: BiliLoginRequired) {
                                throw login
                            } catch (_: Exception) {
                                allPosts?.filter { it.up.mid == up.mid }?.map { it.copy(isMusicRelated = true) }.orEmpty()
                            }
                        }
                    }.awaitAll().flatten()
                }
                val merged = collected.distinctBy { it.id }.sortedByDescending { it.published ?: 0L }
                mutable.update {
                    it.copy(
                        posts = merged,
                        hasMorePosts = false,
                        loadingMorePosts = false,
                        postsFailed = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Multi-uploader posts failed for $mids", error)
                mutable.update { it.copy(posts = emptyList(), loadingMorePosts = false, postsFailed = true) }
            }
        }
    }

    private fun loadFocusedPosts(up: BiliFollow, reset: Boolean) {
        val current = mutable.value
        val mid = current.account
        if (!reset && (!current.hasMorePosts || focusedPostOffset.isBlank())) return

        if (reset) {
            focusedPostOffset = ""
            mutable.update { it.copy(posts = null, hasMorePosts = false, loadingMorePosts = false, postsFailed = false) }
        } else {
            mutable.update { it.copy(loadingMorePosts = true, postsFailed = false) }
        }

        postsJob = viewModelScope.launch {
            try {
                val page = client.getSpacePostFeed(
                    upMid = up.mid,
                    offset = if (reset) "" else focusedPostOffset,
                )
                val existing = if (reset) emptyList() else current.posts.orEmpty()
                val seen = existing.mapTo(hashSetOf()) { it.id }
                val merged = existing + page.items.filter { seen.add(it.id) }.map { it.copy(isMusicRelated = true) }
                val nextOffset = page.offset
                val hasMore = page.hasMore && nextOffset.isNotBlank() && nextOffset != focusedPostOffset
                focusedPostOffset = nextOffset
                mutable.update {
                    it.copy(
                        posts = merged,
                        hasMorePosts = hasMore,
                        loadingMorePosts = false,
                        postsFailed = false,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: BiliLoginRequired) {
                mutable.value = MusicUpdates(account = mid, loginRequired = true)
            } catch (error: Exception) {
                NPLogger.w(TAG, "Space feed failed for ${up.mid}, falling back to following feed", error)
                val fallback = allPosts?.filter { it.up.mid == up.mid }?.map { it.copy(isMusicRelated = true) }
                if (fallback != null && reset) {
                    mutable.update {
                        it.copy(
                            posts = fallback,
                            hasMorePosts = false,
                            loadingMorePosts = false,
                            postsFailed = fallback.isEmpty(),
                        )
                    }
                } else {
                    mutable.update {
                        it.copy(
                            posts = it.posts ?: emptyList(),
                            loadingMorePosts = false,
                            postsFailed = true,
                        )
                    }
                }
            }
        }
    }

    private suspend fun resolvePartition(bvid: String): BiliVideoPartition? {
        partitionCache[bvid]?.let {
            moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onPartitionCacheLookup(hit = true)
            return it
        }
        moe.ouom.neriplayer.core.classical.MovPerfDiagnostics.onPartitionCacheLookup(hit = false)
        val fetched = client.getVideoPartition(bvid)
        partitionCache[bvid] = fetched
        return fetched
    }

    private fun loadKnownMusicMids(mid: Long): Set<Long> {
        if (mid <= 0L) return emptySet()
        return prefs.getStringSet("music_ups_$mid", emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()
    }

    private fun saveKnownMusicMids(mid: Long, mids: Set<Long>) {
        if (mid <= 0L) return
        prefs.edit().putStringSet("music_ups_$mid", mids.map { it.toString() }.toSet()).apply()
    }

    private fun loadPartitionCache() {
        val raw = prefs.getString("partition_cache", null) ?: return
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val bvid = keys.next()
                val entry = obj.optJSONObject(bvid) ?: continue
                partitionCache[bvid] = BiliVideoPartition(
                    tid = entry.optInt("tid", 0),
                    tname = entry.optString("tname", ""),
                    tidV2 = entry.optInt("tid_v2", 0),
                    tnameV2 = entry.optString("tname_v2", ""),
                    pubdateSec = entry.optLong("pub", 0L),
                )
            }
        }
    }

    private fun savePartitionCache() {
        runCatching {
            val entries = partitionCache.entries.toList().takeLast(MAX_CACHED_PARTITIONS)
            val obj = JSONObject()
            for ((bvid, partition) in entries) {
                obj.put(
                    bvid,
                    JSONObject().apply {
                        put("tid", partition.tid)
                        put("tname", partition.tname)
                        put("tid_v2", partition.tidV2)
                        put("tname_v2", partition.tnameV2)
                        put("pub", partition.pubdateSec)
                    }
                )
            }
            prefs.edit().putString("partition_cache", obj.toString()).apply()
        }
    }

    private fun loadCachedVideos(mid: Long): List<BiliFeedVideo> {
        val raw = prefs.getString("cached_videos_$mid", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val bvid = obj.optString("bvid")
                    val title = obj.optString("title")
                    val uploaderMid = obj.optLong("mid")
                    if (bvid.isBlank() || title.isBlank()) continue
                    add(
                        BiliFeedVideo(
                            video = UploaderVideo(
                                aid = obj.optLong("aid"),
                                bvid = bvid,
                                title = title,
                                coverUrl = obj.optString("cover"),
                                durationSec = obj.optInt("dur"),
                                uploaderMid = uploaderMid,
                                uploaderName = obj.optString("author"),
                                play = obj.optLong("play").takeIf { it > 0L },
                                pubdate = obj.optLong("pub").takeIf { it > 0L },
                            ),
                            partitionName = obj.optString("tname"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCachedVideos(mid: Long, videos: List<BiliFeedVideo>) {
        if (mid <= 0L) return
        runCatching {
            val arr = JSONArray()
            videos.take(MAX_CACHED_HOME_VIDEOS).forEach { item ->
                val v = item.video
                arr.put(
                    JSONObject().apply {
                        put("aid", v.aid)
                        put("bvid", v.bvid)
                        put("title", v.title)
                        put("cover", v.coverUrl)
                        put("dur", v.durationSec)
                        put("mid", v.uploaderMid)
                        put("author", v.uploaderName)
                        put("play", v.play ?: 0L)
                        put("pub", v.pubdate ?: 0L)
                        put("tname", item.partitionName)
                    }
                )
            }
            prefs.edit().putString("cached_videos_$mid", arr.toString()).apply()
        }
    }
}
