package moe.ouom.neriplayer.core.classical.catalog

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.core.api.bili.pageTitle
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.toPlaybackSongItem
import moe.ouom.neriplayer.data.library.LibraryAudioReferences
import moe.ouom.neriplayer.data.library.LibraryOfflineCopies
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind
import moe.ouom.neriplayer.ui.viewmodel.tab.toBiliPlaylist

/** Folder membership is a concrete source reference, not a licence or proof of a playable stream. */
internal data class ClassicalLibrarySource(val song: SongItem, val isReadableLocal: Boolean)

private const val PREFS = "mov_classical_bili_folder_membership"
private const val MEMBERSHIP_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

/** Called only after an ordinary library refresh succeeds. No extra requests, other accounts' folders
 * or new synced columns. If membership has never been observed, do not scan arbitrary cached folders. */
internal fun rememberClassicalBiliFolders(context: Context, mid: Long, folders: Set<String>) {
    if (!ClassicalCatalog.enabled || mid <= 0) return
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putLong("account", mid).putLong("observed", System.currentTimeMillis())
        .putStringSet("folders", folders).apply()
}

internal suspend fun readClassicalLibrarySources(
    context: Context, includeBili: Boolean = true
): List<ClassicalLibrarySource> = withContext(Dispatchers.IO) {
    if (!ClassicalCatalog.enabled) return@withContext emptyList()
    val app = context.applicationContext
    val repo = LocalPlaylistRepository.getInstance(app)
    repo.awaitInitialized()
    val playlistSongs = repo.playlists.value.flatMap { it.songs }
    val downloads = GlobalDownloadManager.downloadedSongs.value
    val references = LibraryAudioReferences(app)
    val sizes = mutableMapOf<String, Long?>()
    val copies = LibraryOfflineCopies(playlistSongs.filter { it.localReferences().isNotEmpty() }, downloads)
    val entries = linkedMapOf<String, ClassicalLibrarySource>()
    fun add(song: SongItem) {
        val key = song.stableKey()
        if (entries[key]?.isReadableLocal == true) return
        val copy = copies.playableCopy(song, false) { ref ->
            if (ref !in sizes) sizes[ref] = references.readableSize(ref)
            sizes[ref]
        }
        if (copy != null) entries[key] = ClassicalLibrarySource(copy, true)
        else if (includeBili && song.biliBvidOrNull()?.matches(BV_ID) == true && song.id > 0) {
            entries.putIfAbsent(key, ClassicalLibrarySource(song, false))
        }
    }
    for (entry in downloads) { currentCoroutineContext().ensureActive(); add(entry.toPlaybackSongItem()) }
    for (song in playlistSongs) { currentCoroutineContext().ensureActive(); add(song) }
    if (includeBili) {
        val folders = FavoritePlaylistRepository.getInstance(app).favorites.value
            .filter { !it.isDeleted && it.source == "bili" }
            .map { it to it.toBiliPlaylist() }
            .filterNot { (fav, bp) ->
                val cachedTitles = when (bp.kind) {
                    BiliPlaylistKind.CREATED_FAVORITE, BiliPlaylistKind.COLLECTED_FAVORITE ->
                        AppContainer.biliFavoriteFolderCacheRepo.read(bp.mediaId)?.videos.orEmpty().map { it.title }
                    BiliPlaylistKind.COLLECTION, BiliPlaylistKind.SERIES ->
                        AppContainer.biliArchiveCacheRepo.read(bp.mediaId, bp.kind.name)?.videos.orEmpty().map { it.title }
                }
                ClassicalBiliFolderFilter.isObviouslyNonClassical(fav.name.ifBlank { bp.title }, cachedTitles)
            }
            .map { (_, bp) -> "${bp.kind.name}:${bp.mediaId}" }.toMutableSet()
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cookies = AppContainer.biliCookieRepo.getCookiesOnce()
        val mid = cookies["DedeUserID"]?.toLongOrNull()
        if (mid != null && mid > 0 && !cookies["SESSDATA"].isNullOrEmpty() &&
            prefs.getLong("account", 0) == mid &&
            (System.currentTimeMillis() - prefs.getLong("observed", 0)) in 0..MEMBERSHIP_MAX_AGE_MS
        ) folders += prefs.getStringSet("folders", emptySet()).orEmpty()
        fun video(id: Long, bv: String, title: String, owner: String, cover: String, seconds: Int) {
            if (id <= 0 || !BV_ID.matches(bv) || title.isBlank() || seconds <= 0) return
            add(SongItem(id, title, owner, buildBiliSongAlbum(bvid = bv, videoTitle = title),
                0, seconds * 1000L, cover, channelId = "bilibili", audioId = id.toString()))
        }
        for (entry in folders) {
            currentCoroutineContext().ensureActive()
            val id = entry.substringAfter(':').toLongOrNull()?.takeIf { it > 0 } ?: continue
            when (val kind = entry.substringBefore(':')) {
                BiliPlaylistKind.CREATED_FAVORITE.name, BiliPlaylistKind.COLLECTED_FAVORITE.name ->
                    AppContainer.biliFavoriteFolderCacheRepo.read(id)?.videos.orEmpty().forEach {
                        video(it.id, it.bvid, it.title, it.uploader, it.coverUrl, it.durationSec)
                    }
                BiliPlaylistKind.COLLECTION.name, BiliPlaylistKind.SERIES.name ->
                    AppContainer.biliArchiveCacheRepo.read(id, kind)?.videos.orEmpty().forEach {
                        video(it.id, it.bvid, it.title, it.uploader, it.coverUrl, it.durationSec)
                    }
            }
        }
    }
    entries.values.toList()
}

private val BV_ID = Regex("BV[0-9a-zA-Z]{10}")

/** An on-demand check, not a scan of the whole library. A cached title, positive duration, album or
 * even BV alone is insufficient. Fail closed for preview, removed/changed/mismatching source and
 * ambiguous multi-part roots. No audio bytes, signed stream URLs or cookies are retained. */
internal suspend fun verifyClassicalLibrarySource(
    context: Context, source: ClassicalLibrarySource, online: Boolean
): SongItem? = withContext(Dispatchers.IO) {
    if (!ClassicalCatalog.enabled) return@withContext null
    val song = source.song
    if (source.isReadableLocal) {
        val refs = LibraryAudioReferences(context.applicationContext)
        val copies = LibraryOfflineCopies(listOf(song), GlobalDownloadManager.downloadedSongs.value)
        return@withContext copies.playableCopy(song, true, refs::readableSize)
    }
    if (!online) return@withContext null
    val bv = song.biliBvidOrNull()?.takeIf(BV_ID::matches) ?: return@withContext null
    try {
        val client = AppContainer.biliClient
        val info = client.getOriginalVideoBasicInfoByBvid(bv)
        if (info.bvid != bv || info.aid != song.id || info.title.isBlank()) return@withContext null
        val cid = song.biliPlaybackCidOrNull()
        val page = if (cid != null) info.pages.singleOrNull { it.cid == cid } else info.pages.singleOrNull()
        if (page == null || page.durationSec <= 0) return@withContext null
        val response = client.getPlayInfoByBvid(bv, page.cid)
        val data = response.raw.optJSONObject("data") ?: return@withContext null
        val urls = with(client) { response.toAudioStreamInfos() }.flatMap { it.candidateUrls } +
            response.durl.map { it.url }
        if (!classicalFullStream(response.code, data.optBoolean("is_preview") ||
                data.optInt("is_preview") != 0, response.timeLengthMs, page.durationSec,
                urls.any { it.startsWith("https://", ignoreCase = true) })) return@withContext null
        // Keep root identity stable and pin what was actually verified. Retain raw uploader, not a performer.
        song.copy(name = info.pageTitle(page),
            artist = info.ownerName, originalName = null, originalArtist = null,
            durationMs = page.durationSec * 1000L, coverUrl = info.coverUrl,
            album = buildBiliSongAlbum(cid = cid, bvid = bv, videoTitle = info.title,
                resolvedRootCid = if (cid == null) page.cid else null))
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { null }
}
