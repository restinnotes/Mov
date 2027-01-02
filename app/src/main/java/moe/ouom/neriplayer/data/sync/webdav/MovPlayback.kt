@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package moe.ouom.neriplayer.data.sync.webdav

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.history.toSongItem
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.youtube.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.data.platform.youtube.youtubeMusicThumbnailUrl
import moe.ouom.neriplayer.data.sync.model.SyncSong
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.Base64
import java.util.concurrent.TimeUnit

internal const val HANDOFF_COVER_URL_MAX_LENGTH = 1024

internal fun sanitizeHandoffCoverUrl(url: String?): String? {
    val trimmed = url?.trim()?.takeIf { it.isNotEmpty() && it.length <= HANDOFF_COVER_URL_MAX_LENGTH }
        ?: return null
    return trimmed.takeIf {
        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
    }
}

internal data class RemotePlayback(
    val song: SongItem, val sessionId: String, val desktop: Boolean,
    val positionMs: Long, val playing: Boolean, val speed: Double, val sampledAt: Long
) {
    fun estimate() = estimatePlayback(
        playing, positionMs, song.durationMs, speed, SystemClock.elapsedRealtime() - sampledAt
    )
}

// Control state stays on Main. Only credential access, serialization and HTTP run on IO.
internal object MovPlayback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val current = MutableStateFlow<RemotePlayback?>(null)
    val remote = current.asStateFlow()
    private lateinit var app: Context
    private val storage by lazy { WebDavStorage(app) }
    private val deviceId by lazy {
        val prefs = app.getSharedPreferences("mov_playback", Context.MODE_PRIVATE)
        prefs.getString("device", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device", it).apply()
        }
    }
    private data class Session(
        val key: String, val startedAt: Long, val id: String = UUID.randomUUID().toString(),
        var sequence: Long = 0, var claimed: Boolean = false, var lost: Boolean = false,
        var failed: Boolean = false
    )
    private var session: Session? = null
    private var timer: Job? = null
    private var retry: Job? = null
    private var terminalRetry: Job? = null
    private var account: String? = null
    private var revision = 0L
    private var lastRead = -15_000L
    private var offset = 0L
    private var foreground = false
    private var observing = false
    private var configRevision = 0L
    private val player get() = PlayerManager

    fun initialize(context: Context) {
        scope.launch {
            if (observing) return@launch
            observing = true
            app = context.applicationContext
            configurationChanged()
            runCatching {
                app.getSystemService(ConnectivityManager::class.java)
                    .registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            scope.launch {
                                if (session?.failed == true) schedule(0) else if (foreground) refresh()
                            }
                        }
                    })
            }
            combine(player.currentSongFlow, player.isPlayingFlow) { song, playing ->
                song?.stableKey() to playing
            }.collect { (key, playing) ->
                val resumedFromPause = playing && !lastPlaying
                if (session?.key != key || (session?.lost == true && resumedFromPause)) reset()
                if (key != null && playing && session == null) start(key)
                else if (session != null && playing != lastPlaying) {
                    // A seek may briefly enter buffering. Keep its two-second debounce.
                    if (!player.playWhenReadyFlow.value || SystemClock.elapsedRealtime() >= seekUntil) {
                        schedule(0)
                    }
                }
                lastPlaying = playing
            }
        }
    }

    private var lastPlaying = false
    private var seekUntil = 0L

    private fun WebDavStorage.activeAccount(): String? =
        if (getServerUrl() == MOV_CLOUD_SERVER_URL && isHandoffEnabled() && !isLocked() && isConfigured()) getUsername() else null

    fun configurationChanged() {
        scope.launch {
            if (!observing) return@launch
            val generation = ++configRevision
            val enabled = withContext(Dispatchers.IO) { runCatching { storage.activeAccount() }.getOrNull() }
            if (generation != configRevision || account == enabled) return@launch
            terminalRetry?.cancel()
            reset()
            revision++
            current.value = null
            account = enabled
            offset = 0
            refresh(true)
            if (player.isPlayingFlow.value) player.currentSongFlow.value?.let { start(it.stableKey()) }
        }
    }

    fun foreground(context: Context) {
        initialize(context)
        foreground = true
        refresh()
    }

    fun background() { foreground = false }

    private fun start(key: String) {
        if (account == null) return
        terminalRetry?.cancel()
        session = Session(key, System.currentTimeMillis() + offset)
        schedule(3000)
    }

    private fun reset() {
        timer?.cancel()
        retry?.cancel()
        retry = null
        session = null
        seekUntil = 0L
    }

    fun seek() {
        seekUntil = SystemClock.elapsedRealtime() + 2000
        schedule(2000)
    }
    fun speedChanged() = schedule(0)

    private fun schedule(waitMs: Long) {
        val active = session ?: return
        if (active.lost) return
        timer?.cancel()
        retry?.cancel()
        retry = null
        timer = scope.launch {
            delay(waitMs)
            while (active === session && !active.lost) {
                val playing = player.isPlayingFlow.value
                send(if (playing) "playing" else "paused")
                if (!playing) break
                delay(60_000)
            }
        }
    }

    fun finish(ended: Boolean) {
        send(if (ended) "ended" else "paused", terminal = true)
        reset()
    }

    private fun send(status: String, isRetry: Boolean = false, terminal: Boolean = false) {
        val user = account ?: return
        val s = session ?: return
        val song = player.currentSongFlow.value ?: return
        if (s.lost || s.key != song.stableKey()) return
        val seq = ++s.sequence
        val position = when {
            status == "ended" -> 0L
            player.isPlayerInitialized() -> runCatching {
                player.resolveDisplayedPlaybackPosition(player.player.currentPosition.coerceAtLeast(0))
            }.getOrDefault(player.playbackPositionFlow.value).coerceAtLeast(0)
            else -> player.playbackPositionFlow.value.coerceAtLeast(0)
        }
        val duration = player.playbackDurationFlow.value.takeIf { it > 0 } ?: song.durationMs
        val speed = player.playbackSoundConfig.speed
        val claim = !s.claimed
        val job = scope.launch {
            val response = withContext(Dispatchers.IO) {
                runCatching {
                    val track = SyncSong.fromSongItemOrNull(song, app) ?: return@withContext JSONObject().put("accepted", false)
                    val coverUrl = sanitizeHandoffCoverUrl(track.customCoverUrl)
                        ?: sanitizeHandoffCoverUrl(track.coverUrl)
                    val metadata = JSONObject().put("id", track.id.toString()).put("albumId", track.albumId.toString())
                        .put("name", track.name).put("album", track.album).put("artist", track.artist)
                        .put("durationMs", duration.coerceAtLeast(0)).put("channelId", track.channelId)
                        .put("audioId", track.audioId).put("subAudioId", track.subAudioId)
                        .put("mediaUri", track.mediaUri?.substringBefore('?')?.takeIf { it.startsWith("ytmusic://video/") })
                    if (coverUrl != null) metadata.put("coverUrl", coverUrl)
                    val body = JSONObject().put("device", "android").put("deviceId", deviceId)
                        .put("sessionId", s.id).put("sequence", seq).put("startedAt", s.startedAt)
                        .put("claim", claim).put("status", status).put("speed", speed.toDouble())
                        .put("positionMs", position).put("song", metadata)
                    val result = runCatching { request(user, body) }.getOrNull()
                    // finish detaches the session. Retry only its original snapshot.
                    if (terminal && result == null) {
                        delay(30_000)
                        request(user, body)
                    } else result
                }.getOrNull()
            }
            if (terminal || s !== session || s.sequence != seq) return@launch
            if (response == null) {
                // Retry once, then wait for the next heartbeat, interaction or network change.
                if (!isRetry) {
                    retry?.cancel()
                    retry = scope.launch {
                        delay(30_000)
                        if (session === s && s.sequence == seq) send(status, isRetry = true)
                    }
                }
                s.failed = true
            } else if (response.optBoolean("accepted")) {
                s.failed = false
                s.claimed = true
                revision++
                current.value = null
                offset = response.getLong("serverTime") - System.currentTimeMillis()
            } else {
                s.lost = true
                refresh(true)
            }
        }
        if (terminal) terminalRetry = job
    }

    private fun request(user: String, body: JSONObject? = null): JSONObject? {
        if (storage.activeAccount() != user) return null
        val builder = Request.Builder().url("$MOV_CLOUD_SERVER_URL/v1/playback")
            .header("User-Agent", MOV_CLOUD_USER_AGENT)
            .header("Authorization", Credentials.basic(user, storage.getPassword() ?: return null))
        val key = storage.recoveryCode()
        if (body != null) {
            val payload = if (key == null) body else {
                val sealed = MovEnvelope.seal(body.toString().toByteArray(), user, key, playback = true)
                JSONObject().apply {
                    for (field in listOf("sessionId", "startedAt", "sequence", "claim")) put(field, body.get(field))
                    put("sealed", Base64.getEncoder().encodeToString(sealed))
                }
            }
            builder.put(payload.toString().toRequestBody("application/json".toMediaType()))
        }
        if (storage.activeAccount() != user || storage.recoveryCode() != key) return null
        val call = MovCloudAuthClient.client.newCall(builder.build())
        call.timeout().timeout(8, TimeUnit.SECONDS)
        return call.execute().use {
            if (!it.isSuccessful && it.code != 409) return null
            val result = JSONObject(it.body.string())
            val item = result.optJSONObject("playback") ?: return result
            if (key == null) return result.takeUnless { item.has("sealed") }
            val sealed = Base64.getDecoder().decode(item.getString("sealed"))
            val plaintext = MovEnvelope.open(sealed, user, key, playback = true)
            val decoded = JSONObject(plaintext.decodeToString())
            require(decoded.getString("sessionId") == item.getString("sessionId") &&
                decoded.getLong("sequence") == item.getLong("sequence"))
            result.put("playback", decoded.put("updatedAt", item.getLong("updatedAt")))
        }
    }

    fun refresh(force: Boolean = false) {
        scope.launch { read(force) }
    }

    private suspend fun read(force: Boolean) {
        val user = account ?: return
        if (!force && SystemClock.elapsedRealtime() - lastRead < 15_000) return
        lastRead = SystemClock.elapsedRealtime()
        val version = ++revision
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val body = request(user) ?: return@withContext null
                val now = body.getLong("serverTime")
                val item = body.optJSONObject("playback")?.takeUnless {
                    it.getString("deviceId") == deviceId || it.getString("status") == "ended"
                }
                now to item?.let { parse(it, now) }
            }.getOrNull()
        }
        if (version != revision) return
        if (result == null) {
            current.value = null
            return
        }
        offset = result.first - System.currentTimeMillis()
        current.value = result.second
    }

    private fun parse(item: JSONObject, now: Long): RemotePlayback {
        val song = item.getJSONObject("song")
        fun optional(key: String) = song.optString(key).takeIf { it.isNotBlank() }
        val remoteCover = sanitizeHandoffCoverUrl(optional("coverUrl"))
        val parsed = SyncSong(
            id = song.getString("id").toLong(), name = song.getString("name"),
            albumId = song.optString("albumId").toLongOrNull() ?: 0,
            artist = song.optString("artist"), album = song.optString("album"),
            durationMs = song.getLong("durationMs"), coverUrl = remoteCover,
            channelId = optional("channelId"),
            audioId = optional("audioId"), subAudioId = optional("subAudioId"), mediaUri = optional("mediaUri")
        ).toSongItem()
        val track = if (!parsed.coverUrl.isNullOrBlank()) {
            parsed
        } else {
            val fallbackCover = resolveFallbackCoverUrl(parsed)
            if (fallbackCover != null) parsed.copy(coverUrl = fallbackCover) else parsed
        }
        return RemotePlayback(
            track, item.getString("sessionId"), item.getString("device") == "desktop",
            item.getLong("positionMs"), item.getString("status") == "playing", item.getDouble("speed"),
            SystemClock.elapsedRealtime() - (now - item.getLong("updatedAt"))
        )
    }

    private fun resolveFallbackCoverUrl(song: SongItem): String? {
        val targetBvid = song.biliBvidOrNull()
        fun matches(candidate: SongItem): Boolean {
            if (candidate.sameIdentityAs(song)) return true
            if (targetBvid != null && candidate.biliBvidOrNull().equals(targetBvid, ignoreCase = true)) return true
            return false
        }
        runCatching {
            AppContainer.playHistoryRepo.historyFlow.value
                .firstNotNullOfOrNull { entry ->
                    val candidate = entry.toSongItem()
                    if (matches(candidate)) {
                        sanitizeHandoffCoverUrl(entry.customCoverUrl) ?: sanitizeHandoffCoverUrl(entry.coverUrl)
                    } else null
                }
        }.getOrNull()?.let { return it }
        runCatching {
            LocalPlaylistRepository.getInstance(app).playlists.value
                .asSequence()
                .flatMap { it.songs.asSequence() }
                .firstNotNullOfOrNull { candidate ->
                    if (matches(candidate)) {
                        sanitizeHandoffCoverUrl(candidate.customCoverUrl)
                            ?: sanitizeHandoffCoverUrl(candidate.coverUrl)
                    } else null
                }
        }.getOrNull()?.let { return it }
        val ytVideoId = extractYouTubeMusicVideoId(song.mediaUri)
            ?: song.audioId?.takeIf {
                song.channelId.equals("youtube_music", ignoreCase = true) ||
                    song.channelId.equals("youtube", ignoreCase = true)
            }
        if (!ytVideoId.isNullOrBlank()) {
            return sanitizeHandoffCoverUrl(youtubeMusicThumbnailUrl(ytVideoId))
        }
        return null
    }

    fun takeOver(selected: RemotePlayback) {
        scope.launch {
            read(true)
            val latest = current.value?.takeIf { it.sessionId == selected.sessionId } ?: return@launch
            reset()
            player.playSongAppendingToQueue(latest.song, resumeMs = latest.estimate().resumeMs)
        }
    }
}
