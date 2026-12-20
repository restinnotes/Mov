package moe.ouom.neriplayer.core.classical.playlists

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.readClassicalLibrarySources
import moe.ouom.neriplayer.core.classical.listening.loadClassicalListeningProfile
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.data.library.localReferences
import moe.ouom.neriplayer.data.platform.youtube.YouTubeFeatureGate

/** An on-demand snapshot. Opening the picker does not download metadata, start timers, or touch sync. */
internal suspend fun loadSmartPlaylistRules(
    context: Context, offline: Boolean, fillMissingCatalog: Boolean
): SmartPlaylistRules<SongItem> = withContext(Dispatchers.IO) {
    check(ClassicalCatalog.enabled)
    val songs = linkedMapOf<String, SongItem>()
    readClassicalLibrarySources(context, includeBili = !offline).forEach { s ->
        if (!offline || s.isReadableLocal) songs.putIfAbsent(s.song.stableKey(), s.song)
    }
    // Smart playlists, unlike the home recommendations shelf, may keep ordinary provider
    // references already saved by the user. Don't read platform searches, cached stream URLs,
    // inferred filenames, or another user's cloud library. Final online availability is decided
    // by the normal player when opened, not by a network probe of every track in the library.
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
    val rows = songs.entries.mapIndexedNotNull { index, (key, song) ->
        currentCoroutineContext().ensureActive()
        val r = ClassicalCatalog.recognize(context, song, allowNetwork = fillMissingCatalog && !offline)
        toPlaylistTrack(song, key, index, r)
    }
    val stats = AppContainer.playbackStatsRepo
    val profile = loadClassicalListeningProfile(context, stats.statsFlow.value, stats.dailyStatsFlow.value)
    SmartPlaylistRules(rows, ListeningEvidence(
        sources = profile.listenedMsBySource, recordings = profile.listenedMsByRecording,
        composers = profile.composerScores, performers = profile.performerScores, works = profile.workScores,
        genres = profile.genreScores, periods = profile.periodScores
    ))
}

internal suspend fun saveToMov(context: Context, name: String, preview: PlaylistPreview<SongItem>): String? {
    check(ClassicalCatalog.enabled)
    return persistSmartPlaylist(LocalPlaylistRepository.getInstance(context.applicationContext), name, preview)
}

internal suspend fun persistSmartPlaylist(
    repository: LocalPlaylistRepository, name: String, preview: PlaylistPreview<SongItem>
): String? = saveSmartPlaylist(name, preview) { title, songs ->
    repository.requireInitialized()
    repository.createPlaylistWithSongs(title, songs).name
}
