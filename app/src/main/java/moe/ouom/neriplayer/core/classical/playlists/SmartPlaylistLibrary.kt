package moe.ouom.neriplayer.core.classical.playlists

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.neriplayer.core.api.bili.BiliClient
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.api.bili.buildBiliPartSong
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.catalog.readClassicalLibrarySources
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import java.util.Locale
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.sameIdentityAs
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.youtube.YouTubeFeatureGate

internal data class SmartPlaylistTrackEntry(
    val song: SongItem,
    val groupLabel: String? = null,
    val partCatalogue: String? = null,
    val submissionId: String? = null,
)

/**
 * Decide whether a multi-part Bilibili submission should be added as a whole (all parts in order)
 * instead of scattered individual heard parts.
 * Only expands when no part exclusively belongs to a competing performer/composer/work and at least
 * 70% of parts match the topic entity.
 */
internal fun shouldExpandWholeSubmission(
    dimension: ListeningDimension,
    entityId: String,
    pageRecognitions: List<RecordingRecognition>,
): Boolean {
    if (pageRecognitions.size < 2 || entityId.isBlank()) return false
    val nonPerformance = pageRecognitions.count {
        it.kind == ContentKind.LECTURE || it.kind == ContentKind.NON_CLASSICAL
    }
    if (nonPerformance > 0) return false
    var matched = 0
    var conflicting = 0
    for (rec in pageRecognitions) {
        if (rec.kind != ContentKind.PERFORMANCE) continue
        when (dimension) {
            ListeningDimension.PERFORMER -> {
                val hasTarget = rec.performers.any { it.id == entityId }
                if (hasTarget) matched++
                else if (rec.performers.isNotEmpty()) conflicting++
            }
            ListeningDimension.COMPOSER -> {
                val hasTarget = rec.composers.any { it.id == entityId } ||
                    rec.works.any { it.composerId == entityId }
                if (hasTarget) matched++
                else if (rec.composers.isNotEmpty()) conflicting++
            }
            ListeningDimension.WORK -> {
                val hasTarget = rec.works.any { it.id == entityId }
                if (hasTarget) matched++
                else if (rec.works.isNotEmpty()) conflicting++
            }
            ListeningDimension.RECORDING -> return false
        }
    }
    if (matched == 0 || conflicting > 0) return false
    return matched == pageRecognitions.size || matched * 100 >= pageRecognitions.size * 70
}

/** Old listening rows can contain a BV and CID but no page number. Only request missing
 * metadata for multi-part submissions in the opened/saved topic. Never scan other topics. */
internal fun missingSubmissionOrder(
    heardTracks: List<Pair<String, SongItem>>,
    evidence: Map<String, RecordingRecognition>,
): List<SongItem> = heardTracks.groupBy { evidence[it.first]?.source?.groupId }
    .filterKeys { it?.startsWith("bilibili:") == true }
    .values.filter { items ->
        items.any { (key, _) -> (evidence[key]?.source?.partIndex ?: 0) <= 0 } &&
            items.mapNotNull { it.second.biliPlaybackCidOrNull() }.distinct().size > 1
    }
    .sortedByDescending { it.size }
    .map { it.first().second }

/**
 * Enrich heard tracks with cached Bilibili titles/metadata, expand whole Bilibili submissions that
 * predominantly belong to the topic's performer/composer/work, and compute composer/work group labels.
 */
internal suspend fun expandSmartPlaylistTracks(
    context: Context,
    topic: HistoryTopic,
    heardTracks: List<Pair<String, SongItem>>,
    evidence: Map<String, RecordingRecognition>,
    offline: Boolean,
): List<SmartPlaylistTrackEntry> = withContext(Dispatchers.IO) {
    if (heardTracks.isEmpty()) return@withContext emptyList()
    val missing = if (offline) emptyList() else missingSubmissionOrder(heardTracks, evidence)
    if (missing.isNotEmpty()) {
        withTimeoutOrNull(5_000L) {
            ClassicalCatalog.backfillBiliEvidence(context, missing, AppContainer.biliClient, limit = 5)
        }
    }
    val enriched = heardTracks.map { (key, song) ->
        currentCoroutineContext().ensureActive()
        val previous = evidence[key]
        val rec = if (missing.isNotEmpty() && previous?.source?.partIndex == null &&
            previous?.source?.groupId?.startsWith("bilibili:") == true
        ) ClassicalCatalog.recognizeListening(context, song) else previous
        Triple(key, ClassicalCatalog.enrichSongWithBiliEvidence(context, song), rec)
    }
    val expanded = mutableListOf<Pair<SongItem, RecordingRecognition?>>()
    val seenKeys = hashSetOf<String>()
    for (run in enriched.groupBy { (key, _, rec) -> rec?.source?.groupId?.ifBlank { key } ?: key }.values) {
        currentCoroutineContext().ensureActive()
        val groupId = run.first().third?.source?.groupId
        if (!offline && groupId != null && groupId.startsWith("bilibili:")) {
            val cached = ClassicalCatalog.readCachedBiliSubmission(context, groupId)
            val pageIds = cached?.pages?.mapTo(hashSetOf()) { it.cid }.orEmpty()
            val addedWhole = if (cached != null && pageIds.size >= 2 &&
                run.all { (_, song, _) -> song.biliPlaybackCidOrNull() in pageIds }
            ) {
                val heardByCid = run.mapNotNull { (_, s, r) ->
                    s.biliPlaybackCidOrNull()?.let { cid -> cid to (s to r) }
                }.toMap()
                val fallbackCover = cached.coverUrl.ifBlank {
                    run.firstNotNullOfOrNull { it.second.coverUrl?.takeIf(String::isNotBlank) }.orEmpty()
                }
                val candidateSongs = cached.pages.map { page ->
                    heardByCid[page.cid]?.first ?: buildBiliPartSong(
                        page = BiliClient.VideoPage(
                            cid = page.cid,
                            page = page.page,
                            part = page.part.ifBlank { cached.title },
                            durationSec = page.durationSec,
                            width = 0,
                            height = 0,
                        ),
                        aid = cached.aid,
                        bvid = cached.bvid,
                        videoTitle = cached.title,
                        ownerName = cached.uploader,
                        coverUrl = fallbackCover,
                        pageCount = cached.pages.size,
                        preserveFullTitle = true,
                    )
                }
                val pageRecs = candidateSongs.map { pageSong ->
                    currentCoroutineContext().ensureActive()
                    val cid = pageSong.biliPlaybackCidOrNull()
                    heardByCid[cid]?.second ?: ClassicalCatalog.recognizeListening(context, pageSong)
                }
                if (shouldExpandWholeSubmission(topic.dimension, topic.entityId, pageRecs)) {
                    candidateSongs.zip(pageRecs).forEach { (pageSong, pageRec) ->
                        if (seenKeys.add(pageSong.stableKey())) {
                            expanded += pageSong to pageRec
                        }
                    }
                    true
                } else {
                    false
                }
            } else {
                false
            }
            if (addedWhole) continue
        }
        for ((_, song, rec) in run) {
            if (seenKeys.add(song.stableKey())) expanded += song to rec
        }
    }

    val reordered = organizeExpandedTracks(topic.dimension, expanded)
    val distinctWorks = if (topic.dimension == ListeningDimension.COMPOSER) {
        reordered.mapNotNull { (_, r) -> r?.works?.singleOrNull()?.id }.distinct().size
    } else 0

    reordered.map { (song, rec) ->
        val label = when (topic.dimension) {
            ListeningDimension.PERFORMER -> rec?.composer?.name?.takeIf { it.isNotBlank() }
            ListeningDimension.COMPOSER -> if (distinctWorks >= 2) {
                rec?.works?.singleOrNull()?.name?.takeIf { it.isNotBlank() }
            } else null
            ListeningDimension.WORK, ListeningDimension.RECORDING -> null
        }
        SmartPlaylistTrackEntry(
            song = song,
            groupLabel = label,
            partCatalogue = rec?.source?.partCatalogue?.takeIf { it.isNotBlank() },
            submissionId = rec?.source?.groupId?.takeIf { it.startsWith("bilibili:") },
        )
    }
}

internal fun organizeExpandedTracks(
    dimension: ListeningDimension,
    tracks: List<Pair<SongItem, RecordingRecognition?>>,
): List<Pair<SongItem, RecordingRecognition?>> = orderPlaylistTracks(
    dimension, tracks, { it.second }, { it.first.stableKey() }, { it.first.name },
)

/** Only an explicit entity tap scans the locally saved library, never the home/statistics render.
 * No source probes, audio requests, timers, catalogue fetches or generated queues. */
internal suspend fun browseHistoryLibrary(context: Context, offline: Boolean, topic: HistoryTopic): HistoryBrowseResults =
    withContext(Dispatchers.IO) {
        check(ClassicalCatalog.enabled)
        val songs = linkedMapOf<String, SongItem>()
        val localHeard = mutableMapOf<String, SongItem>()
        readClassicalLibrarySources(context, includeBili = !offline).forEach { s ->
            val key = s.song.stableKey()
            if (s.isReadableLocal && key in topic.allHeardKeys) localHeard[key] = s.song
            if (!offline || s.isReadableLocal) songs.putIfAbsent(key, s.song)
        }
        if (!offline) {
            val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
            repo.requireInitialized()
            for (folder in repo.playlists.value) for (s in folder.songs) {
                currentCoroutineContext().ensureActive()
                if (s.localReferences().isEmpty() && savedProviderTrack(s.channelId, s.audioId, YouTubeFeatureGate.isEnabled())) {
                    songs.putIfAbsent(s.stableKey(), s)
                }
            }
        }
        val matched = songs.entries.mapNotNull { (key, song) ->
            currentCoroutineContext().ensureActive()
            if (key in topic.allHeardKeys) return@mapNotNull null
            val rec = ClassicalCatalog.recognizeListening(context, song)
            val matches = rec.kind == ContentKind.PERFORMANCE && when (topic.dimension) {
                ListeningDimension.COMPOSER -> rec.composers.any { it.id == topic.entityId } || rec.works.any { it.composerId == topic.entityId }
                ListeningDimension.PERFORMER -> rec.performers.any { it.id == topic.entityId }
                ListeningDimension.WORK -> rec.works.any { it.id == topic.entityId }
                ListeningDimension.RECORDING -> false
            }
            if (matches) ClassicalCatalog.enrichSongWithBiliEvidence(context, song) to rec else null
        }
        val other = organizeExpandedTracks(topic.dimension, matched).map { it.first }
        HistoryBrowseResults(other, localHeard)
    }

private val historySaver = HistoryPlaylistSaver()

internal suspend fun saveHistoryPlaylists(context: Context, requests: List<HistorySaveRequest<SongItem>>) =
    withContext(Dispatchers.IO) {
        check(ClassicalCatalog.enabled)
        val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
        repo.requireInitialized()
        historySaver.save(requests, LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH, occupied = { name ->
            SystemLocalPlaylists.matchesReservedName(name, context) || repo.playlists.value.any { it.name.trim().equals(name, ignoreCase = true) }
        }) { name, songs -> repo.createPlaylistWithSongs(name, songs).name }
    }

internal suspend fun removeSavedSmartPlaylist(context: Context, topic: HistoryTopic): String? =
    withContext(Dispatchers.IO) {
        check(ClassicalCatalog.enabled)
        val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
        repo.requireInitialized()
        val names = historyPlaylistNames(topic.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
            .mapTo(hashSetOf()) { it.trim().lowercase(Locale.ROOT) }
        val target = repo.playlists.value.firstOrNull {
            it.name.trim().lowercase(Locale.ROOT) in names
        } ?: return@withContext null
        val deleted = repo.deletePlaylistsWithResult(listOf(target.id)).isNotEmpty()
        if (deleted) target.name else null
    }

internal suspend fun syncSavedSmartPlaylist(
    context: Context,
    topic: HistoryTopic,
    candidateTracks: List<SongItem>,
): Int = withContext(Dispatchers.IO) {
    if (!ClassicalCatalog.enabled || candidateTracks.isEmpty()) return@withContext 0
    val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
    repo.requireInitialized()
    val names = historyPlaylistNames(topic.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
        .mapTo(hashSetOf()) { it.trim().lowercase(Locale.ROOT) }
    val target = repo.playlists.value.firstOrNull {
        it.name.trim().lowercase(Locale.ROOT) in names
    } ?: return@withContext 0
    val existingKeys = target.songs.mapTo(hashSetOf()) { it.stableKey() }
    val missing = candidateTracks.distinctBy { it.stableKey() }.filter { song ->
        song.stableKey() !in existingKeys && target.songs.none { it.sameIdentityAs(song) }
    }
    if (missing.isEmpty()) return@withContext 0
    repo.addSongsToPlaylistAndCount(target.id, missing)
}

internal suspend fun syncAllSavedSmartPlaylists(
    context: Context,
    topics: List<HistoryTopic>,
    songs: Map<String, SongItem>,
    evidence: Map<String, RecordingRecognition>,
    offline: Boolean,
): Int = withContext(Dispatchers.IO) {
    if (!ClassicalCatalog.enabled || topics.isEmpty()) return@withContext 0
    val repo = LocalPlaylistRepository.getInstance(context.applicationContext)
    repo.requireInitialized()
    val existingByName = repo.playlists.value.associateByTo(mutableMapOf()) { it.name.trim().lowercase(Locale.ROOT) }
    var totalAdded = 0
    for (topic in topics) {
        currentCoroutineContext().ensureActive()
        val preferredName = historyPlaylistName(topic.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
        val legacyName = legacyHistoryPlaylistName(topic.playlistTitle())
        val names = historyPlaylistNames(topic.playlistTitle(), LocalPlaylistRepository.MAX_PLAYLIST_NAME_LENGTH)
            .map { it.trim().lowercase(Locale.ROOT) }
        val saved = names.firstNotNullOfOrNull(existingByName::get) ?: continue
        val preferredKey = preferredName.trim().lowercase(Locale.ROOT)
        if (saved.name.trim().equals(legacyName.trim(), ignoreCase = true) &&
            !legacyName.trim().equals(preferredName.trim(), ignoreCase = true) &&
            preferredKey !in existingByName &&
            !SystemLocalPlaylists.matchesReservedName(preferredName, context)
        ) {
            repo.renamePlaylist(saved.id, preferredName)
            existingByName.remove(saved.name.trim().lowercase(Locale.ROOT))
            existingByName[preferredKey] = saved.copy(name = preferredName)
        }
        val pairs = topic.sourceKeys.mapNotNull { k -> songs[k]?.let { k to it } }
        if (pairs.isEmpty()) continue
        val existingKeys = saved.songs.mapTo(hashSetOf()) { it.stableKey() }
        val hasNewHeard = pairs.any { (_, song) ->
            song.stableKey() !in existingKeys && saved.songs.none { it.sameIdentityAs(song) }
        }
        if (!hasNewHeard) continue
        val expanded = expandSmartPlaylistTracks(context, topic, pairs, evidence, offline)
            .map { it.song }
            .ifEmpty { pairs.map { it.second } }
        val missing = expanded.distinctBy { it.stableKey() }.filter { song ->
            song.stableKey() !in existingKeys && saved.songs.none { it.sameIdentityAs(song) }
        }
        if (missing.isNotEmpty()) {
            totalAdded += repo.addSongsToPlaylistAndCount(saved.id, missing)
        }
    }
    totalAdded
}

internal suspend fun persistSmartPlaylist(
    repository: LocalPlaylistRepository, name: String, preview: PlaylistPreview<SongItem>
): String? = saveSmartPlaylist(name, preview) { title, songs ->
    repository.requireInitialized()
    repository.createPlaylistWithSongs(title, songs).name
}
