package moe.ouom.neriplayer.ui.screen

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.listening.listeningMeasure
import moe.ouom.neriplayer.core.classical.listening.withListeningOrigin
import moe.ouom.neriplayer.core.classical.playlists.*
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.stats.TrackStat
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.component.classical.rememberRecommendationSwitch

@Composable
internal fun ClassicalHistoryTools(
    tracks: List<TrackStat>, evidence: Map<String, RecordingRecognition>, loading: Boolean,
    byCount: Boolean, offline: Boolean, onSongClick: (List<SongItem>, Int) -> Unit,
    onSearchQuery: ((String) -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext
    val sourceIds = remember(tracks) { tracks.mapTo(hashSetOf()) { it.identityKey } }
    // Updating a counter must not dismiss or rescan an open entity. Drops/clears/period changes
    // invalidate the old source snapshot immediately; sort changes never change entity IDs.
    val topics by key(sourceIds, evidence, loading) {
        produceState<List<HistoryTopic>?>(null, tracks, byCount) {
            if (!loading) value = withContext(Dispatchers.Default) {
                historyTopics(tracks.map { it.listeningMeasure() }, evidence, byCount)
            }
        }
    }
    val songs = remember(tracks) { tracks.associate { s ->
        s.identityKey to s.toPlaybackStatsSongItem().withListeningOrigin(s.identityKey)
    } }
    HistoryToolsContent(topics, rememberRecommendationSwitch().enabled, offline, songs,
        browse = { topic -> browseHistoryLibrary(app, offline, topic) },
        save = { req -> saveHistoryPlaylists(app, req) },
        onSongClick = onSongClick,
        onSearchQuery = onSearchQuery)
}
