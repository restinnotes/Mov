package moe.ouom.neriplayer.core.demo

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import moe.ouom.neriplayer.BuildConfig
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.BiliFeedVideo
import moe.ouom.neriplayer.core.api.bili.BiliFollow
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.classical.catalog.Composer
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.Performer
import moe.ouom.neriplayer.core.classical.catalog.PlayableSource
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.Work
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.data.stats.PlaybackStatBucket
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.sync.webdav.MovAuthorizedDevice
import moe.ouom.neriplayer.data.sync.webdav.MovBoundProvider
import moe.ouom.neriplayer.data.sync.webdav.MovCloudProviderMeta
import moe.ouom.neriplayer.data.sync.webdav.MovPendingDeviceApproval
import moe.ouom.neriplayer.ui.viewmodel.MovAccountBindingUiState
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure local zero-login classical demo stub.
 * Completely dormant when [BuildConfig.MOV_DEMO_STUB] is false (default production builds).
 */
internal object MovDemoStub {
    val enabled: Boolean get() = BuildConfig.MOV_DEMO_STUB

    /** Optional screenshot/demo screen target injected via Intent extra in demo builds only. */
    val pendingScreen = MutableStateFlow<String?>(null)
    val pendingScreenSeq = MutableStateFlow(0)

    /**
     * When true (via `--ez mov_demo_hints true`), contextual coach hints & player gesture guides
     * remain enabled in demo stub builds so real new-user onboarding audits can be recorded.
     * Defaults to false so promo recordings stay completely clean.
     */
    @Volatile
    var showCoachHints: Boolean = false
        private set

    fun setCoachHintsEnabled(enabled: Boolean, context: Context? = null) {
        if (!this.enabled) return
        showCoachHints = enabled
        if (enabled && context != null) {
            moe.ouom.neriplayer.ui.component.classical.resetAllMovCoachHints(context)
        }
    }

    fun requestScreen(screen: String?) {
        if (!enabled || screen.isNullOrBlank()) return
        pendingScreen.value = screen.trim().lowercase()
        pendingScreenSeq.value += 1
    }

    fun clearOnboardingRequest() {
        if (!enabled) return
        if (pendingScreen.value == "onboarding") {
            pendingScreen.value = "feed"
            pendingScreenSeq.value += 1
        }
    }

    private val playlistsSeeded = AtomicBoolean(false)
    private val defaultsApplied = AtomicBoolean(false)

    suspend fun applyDemoDefaultsOnce(settingsRepository: SettingsRepository) {
        if (!enabled || !defaultsApplied.compareAndSet(false, true)) return
        runCatching {
            settingsRepository.setThemeMode(followSystemDark = false, forceDark = true)
            settingsRepository.setClassicalMetadataLanguage(ClassicalMetadataLanguage.CHINESE)
        }
    }

    @Volatile
    private var cachedRoot: JSONObject? = null

    @Volatile
    private var cachedDemoReview: Map<String, JSONObject>? = null

    fun applyDemoReview(
        context: Context,
        r: RecordingRecognition,
        dict: moe.ouom.neriplayer.core.classical.catalog.Dictionary,
    ): RecordingRecognition {
        if (!enabled) return r
        val map = cachedDemoReview ?: synchronized(this) {
            cachedDemoReview ?: runCatching {
                val obj = context.applicationContext.assets.open("demo_stub_review.json")
                    .bufferedReader(Charsets.UTF_8)
                    .use { JSONObject(it.readText()) }
                buildMap {
                    obj.keys().forEach { k ->
                        obj.optJSONObject(k)?.let { put(k, it) }
                    }
                }
            }.getOrDefault(emptyMap()).also { cachedDemoReview = it }
        }
        val fields = map[r.source.id] ?: return r
        return moe.ouom.neriplayer.core.classical.catalog.applyReview(r, fields, dict)
    }

    private fun root(context: Context): JSONObject? {
        if (!enabled) return null
        cachedRoot?.let { return it }
        return synchronized(this) {
            cachedRoot ?: runCatching {
                context.applicationContext.assets.open("demo_stub_data.json")
                    .bufferedReader(Charsets.UTF_8)
                    .use { JSONObject(it.readText()) }
            }.getOrNull()?.also { cachedRoot = it }
        }
    }

    fun demoAccountMid(context: Context): Long {
        if (!enabled) return 0L
        return root(context)?.optLong("demoAccountMid", 100000001L) ?: 100000001L
    }

    fun follows(context: Context): List<BiliFollow> {
        val arr = root(context)?.optJSONArray("follows") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    BiliFollow(
                        mid = o.optLong("mid"),
                        name = o.optString("name"),
                        avatar = "",
                        sign = o.optString("sign"),
                    )
                )
            }
        }
    }

    private fun parseVideo(o: JSONObject): BiliClient.UploaderVideo = BiliClient.UploaderVideo(
        aid = o.optLong("aid"),
        bvid = o.optString("bvid"),
        title = o.optString("title"),
        coverUrl = o.optString("coverUrl"),
        durationSec = o.optInt("durationSec"),
        uploaderMid = o.optLong("uploaderMid"),
        uploaderName = o.optString("uploaderName"),
        play = o.optLong("play").takeIf { it > 0L },
        pubdate = o.optLong("pubdate").takeIf { it > 0L },
    )

    fun feedVideos(context: Context, focusedMids: Set<Long> = emptySet()): List<BiliFeedVideo> {
        val arr = root(context)?.optJSONArray("feedVideos") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val video = parseVideo(o)
                if (focusedMids.isNotEmpty() && video.uploaderMid !in focusedMids) continue
                add(BiliFeedVideo(video = video, partitionName = "古典音乐"))
            }
        }
    }

    fun radarBatch(context: Context, batchIndex: Int): List<BiliClient.UploaderVideo> {
        val batches = root(context)?.optJSONArray("radarBatches") ?: return emptyList()
        if (batches.length() == 0) return emptyList()
        val arr = batches.optJSONArray(batchIndex.floorMod(batches.length())) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(parseVideo(it)) }
            }
        }
    }

    fun featuredQueue(context: Context): List<SongItem> {
        val r = root(context) ?: return emptyList()
        val o = r.optJSONObject("featuredTrack") ?: return emptyList()
        val bvid = o.optString("bvid")
        val aid = o.optLong("aid")
        val rawTitle = o.optString("title")
        val uploader = o.optString("uploaderName")
        val coverUrl = o.optString("coverUrl")
        val pages = o.optJSONArray("pages")
        return buildList {
            if (pages == null || pages.length() == 0) {
                featuredSong(context)?.let { add(it) }
            } else {
                for (i in 0 until pages.length()) {
                    val p = pages.optJSONObject(i) ?: continue
                    val cid = p.optLong("cid")
                    val durationMs = p.optLong("durationSec") * 1000L
                    val partTitle = p.optString("part").ifBlank { rawTitle }
                    add(
                        SongItem(
                            id = aid + cid,
                            name = partTitle,
                            artist = uploader,
                            album = buildBiliSongAlbum(cid = cid, bvid = bvid, videoTitle = rawTitle),
                            albumId = 0L,
                            durationMs = durationMs,
                            coverUrl = coverUrl,
                            mediaUri = "bilibili:$bvid:$cid",
                            originalName = partTitle,
                            channelId = "bilibili",
                            audioId = bvid,
                            subAudioId = cid.toString(),
                        )
                    )
                }
            }
            // Append rich multi-source queue items (Local FLAC, Bilibili 3P folded group, NetEase, QQ Music, YouTube)
            val mixed = r.optJSONArray("mixedQueue")
            if (mixed != null) {
                for (j in 0 until mixed.length()) {
                    val it = mixed.optJSONObject(j) ?: continue
                    val title = it.optString("title").trim()
                    if (title.isEmpty()) continue
                    val src = it.optString("source", "bilibili").lowercase()
                    val channelId = when (src) {
                        "local" -> "local"
                        "netease" -> "netease"
                        "qq" -> "qq"
                        "youtube", "youtube_music", "ytmusic" -> "youtubeMusic"
                        else -> "bilibili"
                    }
                    val itemBvid = it.optString("bvid")
                    val itemCid = it.optLong("cid")
                    val itemId = it.optString("id").ifBlank { "$src:q:$j" }
                    val album = it.optString("album").ifBlank {
                        if (channelId == "bilibili" && itemBvid.isNotBlank()) {
                            buildBiliSongAlbum(cid = itemCid.takeIf { it > 0L }, bvid = itemBvid, videoTitle = title)
                        } else {
                            title
                        }
                    }
                    add(
                        SongItem(
                            id = it.optLong("aid", 960_000L + j) + itemCid,
                            name = title,
                            artist = it.optString("artist"),
                            album = album,
                            albumId = 0L,
                            durationMs = it.optLong("durationMs"),
                            coverUrl = it.optString("coverUrl"),
                            mediaUri = when (channelId) {
                                "bilibili" -> if (itemBvid.isNotBlank()) "bilibili:$itemBvid:$itemCid" else itemId
                                "local" -> "file:///demo/$itemId.flac"
                                else -> itemId
                            },
                            originalName = title,
                            channelId = channelId,
                            audioId = itemBvid.ifBlank { itemId },
                            subAudioId = itemCid.takeIf { it > 0L }?.toString(),
                        )
                    )
                }
            }
        }
    }

    fun featuredSong(context: Context): SongItem? {
        val o = root(context)?.optJSONObject("featuredTrack") ?: return null
        val bvid = o.optString("bvid")
        val rawTitle = o.optString("title")
        val firstCid = o.optJSONArray("pages")?.optJSONObject(0)?.optLong("cid") ?: o.optLong("cid")
        val firstDurSec = o.optJSONArray("pages")?.optJSONObject(0)?.optLong("durationSec")
            ?: o.optLong("durationSec")
        return SongItem(
            id = o.optLong("aid"),
            name = rawTitle,
            artist = o.optString("uploaderName"),
            album = buildBiliSongAlbum(cid = firstCid, bvid = bvid, videoTitle = rawTitle),
            albumId = 0L,
            durationMs = firstDurSec * 1000L,
            coverUrl = o.optString("coverUrl"),
            mediaUri = "bilibili:$bvid:$firstCid",
            originalName = rawTitle,
            channelId = "bilibili",
            audioId = bvid,
            subAudioId = firstCid.takeIf { it > 0L }?.toString(),
        )
    }

    data class DemoMultiPartTarget(
        val bvid: String,
        val title: String,
        val coverUrl: String,
    )

    fun multiPartDemoTarget(context: Context): DemoMultiPartTarget? {
        val o = root(context)?.optJSONObject("multiPartTrack") ?: return null
        val bvid = o.optString("bvid").takeIf { it.isNotBlank() } ?: return null
        return DemoMultiPartTarget(
            bvid = bvid,
            title = o.optString("title"),
            coverUrl = o.optString("coverUrl"),
        )
    }

    suspend fun ensureDemoPlaylistsSeeded(context: Context) {
        if (!enabled || !playlistsSeeded.compareAndSet(false, true)) return
        val r = root(context) ?: return
        val playlistsArr = r.optJSONArray("playlists") ?: return
        val byBvid = linkedMapOf<String, JSONObject>()
        val feedArr = r.optJSONArray("feedVideos") ?: JSONArray()
        for (i in 0 until feedArr.length()) {
            feedArr.optJSONObject(i)?.let { byBvid[it.optString("bvid")] = it }
        }
        val batches = r.optJSONArray("radarBatches") ?: JSONArray()
        for (b in 0 until batches.length()) {
            val batch = batches.optJSONArray(b) ?: continue
            for (i in 0 until batch.length()) {
                batch.optJSONObject(i)?.let { byBvid.putIfAbsent(it.optString("bvid"), it) }
            }
        }
        val statsArr = r.optJSONArray("statsTracks") ?: JSONArray()
        for (i in 0 until statsArr.length()) {
            val s = statsArr.optJSONObject(i) ?: continue
            val key = s.optString("key")
            if (key.isNotBlank() && !byBvid.containsKey(key)) {
                byBvid[key] = JSONObject().apply {
                    put("bvid", key)
                    put("aid", 940_000L + i)
                    put("cid", 0L)
                    put("title", s.optString("name"))
                    put("uploaderName", s.optString("artist"))
                    put("durationSec", (s.optLong("durationMs") / 1000L).toInt())
                    put("coverUrl", s.optString("coverUrl"))
                }
            }
        }

        val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
        runCatching { repo.requireInitialized() }
        val existingNames = repo.playlists.value.mapTo(hashSetOf()) { it.name.trim() }
        for (i in 0 until playlistsArr.length()) {
            val pl = playlistsArr.optJSONObject(i) ?: continue
            val name = pl.optString("name").trim()
            if (name.isEmpty() || name in existingNames) continue
            val itemsArr = pl.optJSONArray("items")
            val songs = if (itemsArr != null && itemsArr.length() > 0) {
                buildList {
                    for (j in 0 until itemsArr.length()) {
                        val it = itemsArr.optJSONObject(j) ?: continue
                        val title = it.optString("title").trim()
                        if (title.isEmpty()) continue
                        val src = it.optString("source", "bilibili").lowercase()
                        val channelId = when (src) {
                            "local" -> "local"
                            "netease" -> "netease"
                            "qq" -> "qq"
                            "youtube", "youtube_music", "ytmusic" -> "youtubeMusic"
                            else -> "bilibili"
                        }
                        val bvid = it.optString("bvid")
                        val cid = it.optLong("cid")
                        val itemId = it.optString("id").ifBlank { "$src:$i:$j" }
                        val album = it.optString("album").ifBlank {
                            if (channelId == "bilibili" && bvid.isNotBlank()) {
                                buildBiliSongAlbum(cid = cid.takeIf { it > 0L }, bvid = bvid, videoTitle = title)
                            } else {
                                title
                            }
                        }
                        add(
                            SongItem(
                                id = it.optLong("aid", 950_000L + i * 1000L + j),
                                name = title,
                                artist = it.optString("artist"),
                                album = album,
                                albumId = 0L,
                                durationMs = it.optLong("durationMs"),
                                coverUrl = it.optString("coverUrl"),
                                mediaUri = when (channelId) {
                                    "bilibili" -> if (bvid.isNotBlank()) "bilibili:$bvid:$cid" else itemId
                                    "local" -> "file:///demo/$itemId.flac"
                                    else -> itemId
                                },
                                originalName = title,
                                channelId = channelId,
                                audioId = bvid.ifBlank { itemId },
                                subAudioId = cid.takeIf { it > 0L }?.toString(),
                            )
                        )
                    }
                }
            } else {
                val bvids = pl.optJSONArray("bvids") ?: continue
                buildList {
                    for (j in 0 until bvids.length()) {
                        val bv = bvids.optString(j)
                        val meta = byBvid[bv] ?: continue
                        val title = meta.optString("title").ifBlank { bv }
                        val cid = meta.optLong("cid")
                        add(
                            SongItem(
                                id = meta.optLong("aid", 950_000L + i * 100L + j),
                                name = title,
                                artist = meta.optString("uploaderName"),
                                album = buildBiliSongAlbum(cid = cid.takeIf { it > 0L }, bvid = bv, videoTitle = title),
                                albumId = 0L,
                                durationMs = meta.optLong("durationSec") * 1000L,
                                coverUrl = meta.optString("coverUrl"),
                                mediaUri = "bilibili:$bv:$cid",
                                originalName = title,
                                channelId = "bilibili",
                                audioId = bv,
                                subAudioId = cid.takeIf { it > 0L }?.toString(),
                            )
                        )
                    }
                }
            }
            if (songs.isNotEmpty()) {
                runCatching { repo.createPlaylistWithSongs(name, songs) }
            }
        }
    }

    fun movAccountState(context: Context): MovAccountBindingUiState? {
        val o = root(context)?.optJSONObject("movAccount") ?: return null
        val now = System.currentTimeMillis()
        val providersMap = linkedMapOf<MovBoundProvider, MovCloudProviderMeta>()
        val providersArr = o.optJSONArray("providers") ?: JSONArray()
        for (i in 0 until providersArr.length()) {
            val p = MovBoundProvider.fromApiKey(providersArr.optString(i)) ?: continue
            providersMap[p] = MovCloudProviderMeta(
                provider = p,
                revision = 3,
                etag = "demo-$i",
                updatedAt = now - (i + 1) * 3600_000L,
                updatedBy = "Android 手机",
            )
        }
        val devicesArr = o.optJSONArray("devices") ?: JSONArray()
        val devices = buildList {
            for (i in 0 until devicesArr.length()) {
                val d = devicesArr.optJSONObject(i) ?: continue
                val code = d.optString("pendingVerifyCode").takeIf { it.isNotBlank() }
                val pending = code?.let {
                    MovPendingDeviceApproval(
                        verifyCode = it,
                        publicKey = "demo-pubkey",
                        createdAt = now - 120_000L,
                        expiresAt = now + 600_000L,
                    )
                }
                add(
                    MovAuthorizedDevice(
                        id = d.optString("id"),
                        deviceName = d.optString("deviceName"),
                        platform = d.optString("platform"),
                        createdAt = now - 7L * 86_400_000L,
                        lastUsedAt = now - d.optLong("minutesAgo", 1L) * 60_000L,
                        isCurrent = d.optBoolean("isCurrent", false),
                        credTrusted = true,
                        pendingApproval = null,
                    )
                )
            }
        }
        return MovAccountBindingUiState(
            isMovLoggedIn = true,
            account = o.optString("account", "mov_demo"),
            isLoading = false,
            isSyncing = false,
            cloudKeyId = o.optString("cloudKeyId", "demo-vault-v1"),
            hasLocalRecoveryCode = true,
            hasMasterRecoveryCode = true,
            currentDeviceTrusted = true,
            requireDeviceApproval = false,
            syncEnabled = o.optBoolean("syncEnabled", true),
            autoRestoreEnabled = o.optBoolean("autoRestoreEnabled", true),
            autoRefreshEnabled = o.optBoolean("autoRefreshEnabled", true),
            providerSyncEnabled = MovBoundProvider.entries.associateWith { true },
            cloudProviders = providersMap,
            devices = devices,
            deviceCount = devices.size,
            trustedDeviceCount = devices.count { it.credTrusted },
        )
    }

    data class StubStatsBundle(
        val tracks: List<TrackStat>,
        val daily: List<PlaybackStatBucket>,
        val evidence: Map<String, RecordingRecognition>?,
    )

    @Volatile
    private var cachedRichBundle: StubStatsBundle? = null

    fun statsBundle(context: Context, nowMillis: Long = System.currentTimeMillis()): StubStatsBundle? {
        val r = root(context) ?: return null
        val rich = r.optJSONObject("richStats")
        if (rich != null) {
            cachedRichBundle?.let { return it }
            val tArr = rich.optJSONArray("tracks") ?: JSONArray()
            val bArr = rich.optJSONArray("buckets") ?: JSONArray()
            val tracks = ArrayList<TrackStat>(tArr.length())
            for (i in 0 until tArr.length()) {
                val o = tArr.optJSONObject(i) ?: continue
                val ik = o.optString("identityKey")
                if (ik.isBlank()) continue
                val name = o.optString("name")
                val artist = o.optString("artist")
                val album = o.optString("album")
                val coverUrl = o.optString("coverUrl")
                tracks += TrackStat(
                    id = o.optLong("id", 910_000L + i),
                    name = name,
                    artist = artist,
                    album = album,
                    coverUrl = coverUrl,
                    durationMs = o.optLong("durationMs"),
                    totalListenMs = o.optLong("totalListenMs"),
                    playCount = o.optInt("playCount", 1),
                    lastPlayedAt = o.optLong("lastPlayedAt", nowMillis),
                    firstPlayedAt = o.optLong("firstPlayedAt", nowMillis),
                    mediaUri = null,
                    localFilePath = null,
                    localFileName = null,
                    customName = name,
                    customArtist = artist,
                    customCoverUrl = coverUrl,
                    identityKey = ik,
                )
            }
            val daily = ArrayList<PlaybackStatBucket>(bArr.length())
            for (i in 0 until bArr.length()) {
                val o = bArr.optJSONObject(i) ?: continue
                val ik = o.optString("identityKey")
                if (ik.isBlank()) continue
                val name = o.optString("name")
                val artist = o.optString("artist")
                val album = o.optString("album")
                val coverUrl = o.optString("coverUrl")
                daily += PlaybackStatBucket(
                    dayStartAt = o.optLong("dayStartAt"),
                    id = o.optLong("id", 910_000L + i),
                    name = name,
                    artist = artist,
                    album = album,
                    coverUrl = coverUrl,
                    durationMs = o.optLong("durationMs"),
                    totalListenMs = o.optLong("totalListenMs"),
                    playCount = o.optInt("playCount", 1),
                    lastPlayedAt = o.optLong("lastPlayedAt", nowMillis),
                    firstPlayedAt = o.optLong("firstPlayedAt", nowMillis),
                    mediaUri = null,
                    localFilePath = null,
                    localFileName = null,
                    customName = name,
                    customArtist = artist,
                    customCoverUrl = coverUrl,
                    identityKey = ik,
                )
            }
            if (tracks.isNotEmpty()) {
                return StubStatsBundle(tracks = tracks, daily = daily, evidence = null).also {
                    cachedRichBundle = it
                }
            }
        }
        val arr = r.optJSONArray("statsTracks") ?: return null
        val zone = ZoneId.systemDefault()
        val todayStart = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val tracks = mutableListOf<TrackStat>()
        val daily = mutableListOf<PlaybackStatBucket>()
        val evidence = linkedMapOf<String, RecordingRecognition>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val bvid = o.optString("key")
            val name = o.optString("name")
            val artist = o.optString("artist")
            val composerName = o.optString("composer")
            val performerName = o.optString("performer")
            val workName = o.optString("work")
            val coverUrl = o.optString("coverUrl")
            val durationMs = o.optLong("durationMs")
            val listenMs = o.optLong("listenTimeMs")
            val playCount = o.optInt("playCount", 1)
            val daysAgo = o.optLong("recentDaysAgo", i.toLong()).coerceIn(0L, 6L)
            val dayStart = todayStart.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
            val identityKey = "bilibili:$bvid"
            val id = 910_000L + i
            tracks += TrackStat(
                id = id,
                name = name,
                artist = artist,
                album = "Bilibili|0|$bvid|$name",
                coverUrl = coverUrl,
                durationMs = durationMs,
                totalListenMs = listenMs,
                playCount = playCount,
                lastPlayedAt = dayStart + 3600_000L,
                firstPlayedAt = dayStart,
                mediaUri = "bilibili:$bvid:0",
                localFilePath = null,
                localFileName = null,
                customName = name,
                customArtist = artist,
                customCoverUrl = coverUrl,
                identityKey = identityKey,
            )
            daily += PlaybackStatBucket(
                dayStartAt = dayStart,
                id = id,
                name = name,
                artist = artist,
                album = "Bilibili|0|$bvid|$name",
                coverUrl = coverUrl,
                durationMs = durationMs,
                totalListenMs = listenMs,
                playCount = playCount,
                lastPlayedAt = dayStart + 3600_000L,
                firstPlayedAt = dayStart,
                mediaUri = "bilibili:$bvid:0",
                localFilePath = null,
                localFileName = null,
                customName = name,
                customArtist = artist,
                customCoverUrl = coverUrl,
                identityKey = identityKey,
            )
            val composerId = "demo-composer-${composerName.lowercase().replace(' ', '-')}"
            val workId = "demo-work-$i"
            evidence[identityKey] = RecordingRecognition(
                kind = ContentKind.PERFORMANCE,
                source = PlayableSource(
                    id = identityKey,
                    groupId = bvid,
                    parentTitle = name,
                    partTitle = name,
                    artistCredit = performerName,
                ),
                composer = Composer(id = composerId, name = composerName),
                works = listOf(Work(id = workId, name = workName, composerId = composerId)),
                performers = performerName.split("/").mapIndexed { pIdx, p ->
                    val trimmed = p.trim()
                    Performer(
                        id = "demo-perf-${trimmed.lowercase().replace(' ', '-')}-$pIdx",
                        name = trimmed,
                        roles = setOf(if (pIdx == 0) "soloist" else "orchestra"),
                    )
                },
            )
        }
        return StubStatsBundle(tracks = tracks, daily = daily, evidence = evidence)
    }

    private fun Int.floorMod(mod: Int): Int = ((this % mod) + mod) % mod
}
