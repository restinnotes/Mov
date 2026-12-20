package moe.ouom.neriplayer.core.classical.playlists

import moe.ouom.neriplayer.data.model.SongItem

/** Includes the readable local copies of explicitly heard sources, so offline playback never
 * attempts to resolve an old remote source. Merely opening the entity starts no playback. */
internal data class HistoryBrowseResults(val other: List<SongItem>, val localHeard: Map<String, SongItem> = emptyMap())
