package moe.ouom.neriplayer.core.classical.playlists

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.readClassicalLibrarySources
import moe.ouom.neriplayer.core.classical.listening.ListeningDimension
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.system.SystemLocalPlaylists
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.platform.youtube.YouTubeFeatureGate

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
            val rec = ClassicalCatalog.recognize(context, song, allowNetwork = false)
            val matches = rec.kind == ContentKind.PERFORMANCE && when (topic.dimension) {
                ListeningDimension.COMPOSER -> rec.composers.any { it.id == topic.entityId } || rec.works.any { it.composerId == topic.entityId }
                ListeningDimension.PERFORMER -> rec.performers.any { it.id == topic.entityId }
                ListeningDimension.WORK -> rec.works.any { it.id == topic.entityId }
                ListeningDimension.RECORDING -> false
            }
            if (matches) song to rec else null
        }
        val other = matched
            .groupBy { (song, rec) -> rec.source.groupId.ifBlank { song.stableKey() } }
            .values
            .flatMap { items ->
                orderSubmissionItems(
                    items = items,
                    partIndexOf = { (_, rec) -> rec.source.partIndex?.takeIf { it > 0 } },
                    titleOf = { (song, rec) -> rec.source.partTitle.ifBlank { song.name } },
                ).map { it.first }
            }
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

internal suspend fun persistSmartPlaylist(
    repository: LocalPlaylistRepository, name: String, preview: PlaylistPreview<SongItem>
): String? = saveSmartPlaylist(name, preview) { title, songs ->
    repository.requireInitialized()
    repository.createPlaylistWithSongs(title, songs).name
}
