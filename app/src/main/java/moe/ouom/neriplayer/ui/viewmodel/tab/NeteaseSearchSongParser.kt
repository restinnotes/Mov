package moe.ouom.neriplayer.ui.viewmodel.tab

import moe.ouom.neriplayer.core.api.netease.neteaseApiFailureOrNull
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.platform.netease.parseNeteasePrivilegeFeeMap
import moe.ouom.neriplayer.data.platform.netease.parseNeteaseSongFee
import moe.ouom.neriplayer.ui.viewmodel.artist.parseNeteaseArtistSummaries
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset

data class NeteasePodcastSummary(
    val id: Long,
    val name: String,
    val djName: String,
    val picUrl: String?,
    val programCount: Int,
    val subCount: Long,
    val desc: String
)

/** Catalogue identity; includes [playableSong] when the upstream payload provides a playable track ID. */
data class NeteaseEpisodeSummary(
    val id: Long,
    val name: String,
    val creator: String,
    val showName: String,
    val coverUrl: String?,
    val playableSong: SongItem? = null
) {
    val officialUrl: String get() = "https://music.163.com/#/program?id=$id"
}

internal class NeteaseUnexpectedSearchResponse : IOException()

internal data class ParsedNeteaseSearchResult(
    val items: List<ExploreSearchResult>,
    val totalCount: Int?,
    val receivedCount: Int
)

internal fun parseNeteaseSearchSongs(raw: String): List<SongItem> {
    val root = JSONObject(raw)
    if (root.optInt("code", -1) != 200) return emptyList()

    val result = root.optJSONObject("result") ?: return emptyList()
    val songs = result.optJSONArray("songs") ?: return emptyList()
    val privilegeFees = parseNeteasePrivilegeFeeMap(result) + parseNeteasePrivilegeFeeMap(root)
    return parseNeteaseSongArray(songs, privilegeFees)
}

internal fun parseNeteaseSongDetail(raw: String): SongItem? {
    val root = JSONObject(raw)
    if (root.optInt("code", -1) != 200) return null
    val songs = root.optJSONArray("songs") ?: return null
    return parseNeteaseSongArray(songs, parseNeteasePrivilegeFeeMap(root)).firstOrNull()
}

private fun parseNeteaseSongArray(
    songs: org.json.JSONArray,
    privilegeFees: Map<Long, Int> = emptyMap()
): List<SongItem> {
    return buildList(songs.length()) {
        for (index in 0 until songs.length()) {
            val song = songs.optJSONObject(index) ?: continue
            val songId = song.optLong("id", 0L)
            val name = song.optString("name", "")
            if (songId <= 0L || name.isBlank()) continue

            val artistItems = parseNeteaseArtistSummaries(song.optJSONArray("ar"))
                .ifEmpty { parseNeteaseArtistSummaries(song.optJSONArray("artists")) }
            val album = song.optJSONObject("al") ?: song.optJSONObject("album")
            val albumName = album?.optString("name", "").orEmpty()
            add(
                SongItem(
                    id = songId,
                    name = name,
                    artist = artistItems.joinToString(" / ") { it.name },
                    album = albumName,
                    albumId = album?.optLong("id", 0L) ?: 0L,
                    durationMs = song.optLong("dt", 0L),
                    coverUrl = album?.optString("picUrl", "")
                        ?.replaceFirst("http://", "https://")
                        ?.takeIf { it.isNotBlank() },
                    channelId = "netease",
                    audioId = songId.toString(),
                    neteaseArtists = artistItems,
                    neteaseFee = parseNeteaseSongFee(song, privilegeFees[songId])
                )
            )
        }
    }
}

internal fun parseNeteaseSearchResults(
    raw: String,
    type: NeteaseExploreSearchType
): ParsedNeteaseSearchResult {
    val envelope = requireNeteaseSearchEnvelope(raw)
    val result = if (type == NeteaseExploreSearchType.VOICE) {
        envelope.optJSONObject("data") ?: envelope.optJSONObject("result")
    } else {
        envelope.optJSONObject("result")
    } ?: throw NeteaseUnexpectedSearchResponse()
    val keys = when (type) {
        NeteaseExploreSearchType.SONG -> listOf("songs")
        NeteaseExploreSearchType.ALBUM -> listOf("albums")
        NeteaseExploreSearchType.PLAYLIST -> listOf("playlists")
        NeteaseExploreSearchType.ARTIST -> listOf("artists")
        NeteaseExploreSearchType.PODCAST -> listOf("djRadios")
        NeteaseExploreSearchType.VOICE -> listOf("resources", "voices", "programs")
    }
    val countKeys = when (type) {
        NeteaseExploreSearchType.SONG -> listOf("songCount")
        NeteaseExploreSearchType.ALBUM -> listOf("albumCount")
        NeteaseExploreSearchType.PLAYLIST -> listOf("playlistCount")
        NeteaseExploreSearchType.ARTIST -> listOf("artistCount")
        NeteaseExploreSearchType.PODCAST -> listOf("djRadiosCount", "djRadioCount")
        NeteaseExploreSearchType.VOICE -> listOf("totalCount", "resourceCount")
    }
    val total = countKeys.firstNotNullOfOrNull { result.optInt(it, -1).takeIf { count -> count >= 0 } }
    val rows = keys.firstNotNullOfOrNull(result::optJSONArray) ?: run {
        if (total == 0 && keys.all(result::isNull)) return ParsedNeteaseSearchResult(emptyList(), 0, 0)
        throw NeteaseUnexpectedSearchResponse()
    }
    val privilegeFees = parseNeteasePrivilegeFeeMap(result) + parseNeteasePrivilegeFeeMap(envelope)
    val items = when (type) {
        NeteaseExploreSearchType.SONG -> parseNeteaseSongArray(rows, privilegeFees).map { ExploreSearchResult.Song(it) }
        NeteaseExploreSearchType.ALBUM -> parseNeteaseSearchAlbums(rows)
        NeteaseExploreSearchType.PLAYLIST -> parseNeteaseSearchPlaylists(rows).map { ExploreSearchResult.Playlist(it) }
        NeteaseExploreSearchType.ARTIST -> parseNeteaseSearchArtists(rows).map { ExploreSearchResult.Artist(it) }
        NeteaseExploreSearchType.PODCAST -> parseNeteaseSearchPodcasts(rows).map { ExploreSearchResult.NeteasePodcast(it) }
        NeteaseExploreSearchType.VOICE -> parseNeteaseEpisodeRows(rows, unwrap = true).map { ExploreSearchResult.NeteaseEpisode(it) }
    }
    if (rows.length() > 0 && items.isEmpty()) throw NeteaseUnexpectedSearchResponse()
    return ParsedNeteaseSearchResult(items.distinctBy { it.stableKey }, total, rows.length())
}

internal fun hasMoreNeteaseSearchResults(
    page: ParsedNeteaseSearchResult,
    offset: Int,
    pageSize: Int
): Boolean = page.receivedCount > 0 &&
    (page.totalCount?.let { offset.toLong() + page.receivedCount < it } ?: (page.receivedCount >= pageSize))

private fun requireNeteaseSearchEnvelope(raw: String): JSONObject {
    val root = JSONObject(raw)
    if (root.optInt("code", Int.MIN_VALUE) == Int.MIN_VALUE) throw NeteaseUnexpectedSearchResponse()
    neteaseApiFailureOrNull(root)?.let { throw it }
    return root
}

internal fun parseNeteaseDjRadioPrograms(raw: String): List<NeteaseEpisodeSummary> {
    val rows = requireNeteaseSearchEnvelope(raw).optJSONArray("programs")
        ?: throw NeteaseUnexpectedSearchResponse()
    val episodes = parseNeteaseEpisodeRows(rows, unwrap = false)
    if (rows.length() > 0 && episodes.isEmpty()) throw NeteaseUnexpectedSearchResponse()
    return episodes.distinctBy { it.id }
}

private fun parseNeteaseSearchAlbums(rows: JSONArray): List<ExploreSearchResult.Album> = buildList {
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val id = row.optLong("id")
        val name = (row.opt("name") as? String)?.trim().orEmpty()
        if (id <= 0 || name.isBlank()) continue
        val artists = row.optJSONArray("artists")
        val credits = (0 until (artists?.length() ?: 0)).mapNotNull {
            (artists?.optJSONObject(it)?.opt("name") as? String)?.trim()?.takeIf(String::isNotEmpty)
        }.distinct().joinToString(" / ").ifBlank {
            (row.optJSONObject("artist")?.opt("name") as? String)?.trim().orEmpty()
        }
        val year = row.optLong("publishTime").takeIf { it != 0L }?.let {
            Instant.ofEpochMilli(it).atOffset(ZoneOffset.ofHours(8)).year
        }
        val album = AlbumSummary(
            id = id,
            name = name,
            picUrl = toHttps(row.opt("picUrl") as? String),
            size = row.optInt("size", row.optInt("trackCount")).coerceAtLeast(0)
        )
        add(ExploreSearchResult.Album(album, credits, year))
    }
}

private fun parseNeteaseSearchPlaylists(playlists: JSONArray): List<PlaylistSummary> {
    return buildList(playlists.length()) {
        for (index in 0 until playlists.length()) {
            val playlist = playlists.optJSONObject(index) ?: continue
            val id = playlist.optLong("id", 0L)
            val name = playlist.optString("name", "")
            if (id <= 0L || name.isBlank()) continue
            add(
                PlaylistSummary(
                    id = id,
                    name = name,
                    picUrl = toHttps(
                        playlist.optString("coverImgUrl", "")
                            .ifBlank { playlist.optString("picUrl", "") }
                    ),
                    playCount = playlist.optLong("playCount", 0L),
                    trackCount = playlist.optInt("trackCount", 0)
                )
            )
        }
    }
}

private fun parseNeteaseSearchArtists(artists: JSONArray): List<NeteaseSearchArtistResult> {
    return buildList(artists.length()) {
        for (index in 0 until artists.length()) {
            val artist = artists.optJSONObject(index) ?: continue
            val id = artist.optLong("id", 0L)
            val name = artist.optString("name", "")
            if (id <= 0L || name.isBlank()) continue
            add(
                NeteaseSearchArtistResult(
                    artist = NeteaseArtistSummary(id = id, name = name),
                    picUrl = toHttps(
                        artist.optString("picUrl", "")
                            .ifBlank { artist.optString("img1v1Url", "") }
                    ).takeIf { it.isNotBlank() },
                    musicSize = artist.optInt("musicSize", 0),
                    albumSize = artist.optInt("albumSize", 0)
                )
            )
        }
    }
}

private fun parseNeteaseSearchPodcasts(radios: JSONArray): List<NeteasePodcastSummary> {
    return buildList(radios.length()) {
        for (index in 0 until radios.length()) {
            val radio = radios.optJSONObject(index) ?: continue
            val id = radio.optLong("id", 0L)
            val name = radio.optString("name", "")
            if (id <= 0L || name.isBlank()) continue
            val dj = radio.optJSONObject("dj")
            add(
                NeteasePodcastSummary(
                    id = id,
                    name = name,
                    djName = dj?.optString("nickname", "").orEmpty(),
                    picUrl = toHttps(radio.optString("picUrl", "")).takeIf { it.isNotBlank() },
                    programCount = radio.optInt("programCount", 0),
                    subCount = radio.optLong("subCount", 0L),
                    desc = radio.optString("desc", "")
                )
            )
        }
    }
}

private fun parseNeteaseEpisodeRows(rows: JSONArray, unwrap: Boolean): List<NeteaseEpisodeSummary> =
    buildList(rows.length()) {
        for (index in 0 until rows.length()) {
            val entry = rows.optJSONObject(index) ?: continue
            val episode = if (unwrap) entry.optJSONObject("baseInfo") ?: entry else entry
            val id = episode.optLong("id", 0L)
            val name = if (episode.isNull("name")) "" else episode.optString("name", "").trim()
            if (id <= 0L || name.isBlank()) continue
            val show = episode.optJSONObject("radio")
            val creator = episode.optJSONObject("dj")?.optString("nickname", "").orEmpty()
            val showName = show?.optString("name", "").orEmpty()
            val cover = episode.optString("coverUrl", "")
                .ifBlank { show?.optString("picUrl", "").orEmpty() }
            val coverHttps = toHttps(cover).takeIf { it.startsWith("https://") }
            val mainSong = episode.optJSONObject("mainSong")
            val trackId = (mainSong?.optLong("id", 0L) ?: 0L).takeIf { it > 0L }
                ?: episode.optLong("mainTrackId", 0L).takeIf { it > 0L }
            val durationMs = episode.optLong("duration", 0L).takeIf { it > 0L }
                ?: mainSong?.optLong("duration", 0L)
                ?: 0L
            val playableSong = trackId?.let { songId ->
                SongItem(
                    id = songId,
                    name = name,
                    artist = creator,
                    album = showName,
                    albumId = show?.optLong("id", 0L) ?: 0L,
                    durationMs = durationMs,
                    coverUrl = coverHttps,
                    channelId = "netease",
                    audioId = songId.toString(),
                    subAudioId = "program:$id"
                )
            }
            add(
                NeteaseEpisodeSummary(
                    id = id,
                    name = name,
                    creator = creator,
                    showName = showName,
                    coverUrl = coverHttps,
                    playableSong = playableSong
                )
            )
        }
    }

private fun toHttps(url: String?): String {
    return url.orEmpty().replaceFirst("http://", "https://")
}
