package moe.ouom.neriplayer.core.classical.local

import java.io.File
import java.text.Normalizer
import java.util.Locale
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliVideoTitleOrNull
import moe.ouom.neriplayer.core.classical.catalog.ContentKind
import moe.ouom.neriplayer.core.classical.catalog.RecordingRecognition
import moe.ouom.neriplayer.core.classical.playlists.inferNaturalPartOrder
import moe.ouom.neriplayer.core.download.storage.ROOT_DIR_NAME
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

enum class LocalTrackSortMode {
    ALBUM_AND_TRACK,
    CLASSICAL
}

data class LocalTrackSortHint(
    val discNumber: Int? = null,
    val trackNumber: Int? = null
)

data class LocalTrackGroup(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val songs: List<SongItem>
)

object LocalTrackOrganizer {
    private val placeholderAlbums = setOf(
        LocalSongSupport.LOCAL_ALBUM_IDENTITY.lowercase(Locale.ROOT),
        ROOT_DIR_NAME.lowercase(Locale.ROOT),
        "neriplayer",
        "本地文件",
        "local files",
        "unknown album",
        "未知专辑",
        "<unknown>"
    )
    private val placeholderFolders = setOf(
        ROOT_DIR_NAME.lowercase(Locale.ROOT),
        "neriplayer"
    )
    private val discPattern = Regex(
        """(?i)(?:^|[\s\[\(【（\-_/])(?:cd|disc|disk)\s*#?\s*(\d{1,2})(?!\d)"""
    )
    private val discTrackPrefixPattern = Regex(
        """^\s*(\d{1,2})\s*[-–—.]\s*(\d{1,3})(?:\s*[.\-–—_\s]|$)"""
    )
    private val leadingTrackPattern = Regex(
        """^\s*(\d{1,3})\s*(?:[.\-–—_、\)）]|(?=\s+[^\d]))"""
    )

    fun decodeMediaStoreTrackNumber(rawTrack: Int): LocalTrackSortHint {
        if (rawTrack <= 0) return LocalTrackSortHint()
        val disc = (rawTrack / 1000).takeIf { it > 0 }
        val track = (rawTrack % 1000).takeIf { it > 0 }
        return LocalTrackSortHint(discNumber = disc, trackNumber = track)
    }

    fun naturalCompare(left: String, right: String): Int {
        val a = normalizeCompareText(left)
        val b = normalizeCompareText(right)
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < a.length && a[i].isDigit()) i++
                val startB = j
                while (j < b.length && b[j].isDigit()) j++
                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
                val numCmp = numA.compareTo(numB)
                if (numCmp != 0) return numCmp
                val rawLenCmp = (i - startA).compareTo(j - startB)
                if (rawLenCmp != 0) return rawLenCmp
            } else {
                if (ca != cb) return ca.compareTo(cb)
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    fun meaningfulAlbumTitle(song: SongItem): String? {
        val biliVideoTitle = song.biliVideoTitleOrNull()?.trim()
        if (!biliVideoTitle.isNullOrEmpty()) return biliVideoTitle
        val bvid = song.biliBvidOrNull()?.trim()
        if (!bvid.isNullOrEmpty()) return bvid
        val rawAlbum = song.album.trim()
        if (rawAlbum.isEmpty()) return null
        if (rawAlbum.startsWith("Bilibili", ignoreCase = true)) return null
        if (rawAlbum.lowercase(Locale.ROOT) in placeholderAlbums) return null
        return rawAlbum
    }

    fun folderDisplayName(song: SongItem): String? {
        val channel = song.channelId?.trim()
        if (!channel.isNullOrEmpty() && !channel.equals("local", ignoreCase = true)) {
            return null
        }
        val path = song.localFilePath?.trim().orEmpty()
        if (path.isNotEmpty()) {
            val parent = runCatching { File(path).parentFile?.name }.getOrNull()?.trim()
            if (!parent.isNullOrEmpty() && parent.lowercase(Locale.ROOT) !in placeholderFolders) {
                return parent
            }
        }
        return null
    }

    fun folderSortPath(song: SongItem): String? {
        val path = song.localFilePath?.trim().orEmpty()
        if (path.isNotEmpty()) {
            val parent = runCatching { File(path).parent }.getOrNull()?.trim()
            if (!parent.isNullOrEmpty()) return parent
        }
        return null
    }

    fun albumOrFolderGroupLabel(song: SongItem): String? {
        return meaningfulAlbumTitle(song) ?: folderDisplayName(song)
    }

    fun extractDiscAndTrack(
        song: SongItem,
        hint: LocalTrackSortHint? = null
    ): LocalTrackSortHint {
        val fileBase = song.localFileName
            ?.substringBeforeLast('.', song.localFileName)
            ?.trim()
            .orEmpty()
        val rawTitle = (song.originalName?.takeIf { it.isNotBlank() } ?: song.name).trim()
        val folderPath = folderSortPath(song).orEmpty()

        var disc = hint?.discNumber?.takeIf { it > 0 }
        var track = hint?.trackNumber?.takeIf { it > 0 }

        if (disc == null || track == null) {
            val pairMatch = discTrackPrefixPattern.find(fileBase)
                ?: discTrackPrefixPattern.find(rawTitle)
            if (pairMatch != null) {
                val parsedDisc = pairMatch.groupValues[1].toIntOrNull()?.takeIf { it in 1..99 }
                val parsedTrack = pairMatch.groupValues[2].toIntOrNull()?.takeIf { it in 1..999 }
                if (disc == null && parsedDisc != null) disc = parsedDisc
                if (track == null && parsedTrack != null) track = parsedTrack
            }
        }

        if (disc == null) {
            disc = listOf(folderPath, fileBase, rawTitle, song.album)
                .firstNotNullOfOrNull { text ->
                    discPattern.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..99 }
                }
        }

        if (track == null) {
            track = leadingTrackPattern.find(fileBase)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..999 }
                ?: leadingTrackPattern.find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..999 }
                ?: inferNaturalPartOrder(fileBase)
                ?: inferNaturalPartOrder(rawTitle)
        }

        return LocalTrackSortHint(discNumber = disc, trackNumber = track)
    }

    fun sortByAlbumAndTrack(
        songs: List<SongItem>,
        hints: Map<String, LocalTrackSortHint> = emptyMap()
    ): List<SongItem> {
        if (songs.size <= 1) return songs
        data class Entry(
            val song: SongItem,
            val hasGroup: Boolean,
            val groupSortKey: String,
            val folderPath: String,
            val disc: Int,
            val track: Int,
            val fileName: String,
            val title: String,
            val stableKey: String
        )

        val entries = songs.map { song ->
            val key = song.stableKey()
            val album = meaningfulAlbumTitle(song)
            val folderLabel = folderDisplayName(song)
            val folder = if (folderLabel != null) folderSortPath(song) else null
            val groupKey = album ?: folderLabel.orEmpty()
            val discTrack = extractDiscAndTrack(song, hints[key])
            Entry(
                song = song,
                hasGroup = groupKey.isNotEmpty(),
                groupSortKey = groupKey,
                folderPath = folder.orEmpty(),
                disc = discTrack.discNumber ?: Int.MAX_VALUE,
                track = discTrack.trackNumber ?: Int.MAX_VALUE,
                fileName = song.localFileName?.takeIf { it.isNotBlank() }
                    ?: song.localFilePath?.substringAfterLast(File.separatorChar).orEmpty(),
                title = song.originalName?.takeIf { it.isNotBlank() } ?: song.name,
                stableKey = key
            )
        }

        return entries.sortedWith { a, b ->
            compareValues(b.hasGroup, a.hasGroup)
                .takeIf { it != 0 }
                ?: naturalCompare(a.groupSortKey, b.groupSortKey).takeIf { it != 0 }
                ?: naturalCompare(a.folderPath, b.folderPath).takeIf { it != 0 }
                ?: compareValues(a.disc, b.disc).takeIf { it != 0 }
                ?: compareValues(a.track, b.track).takeIf { it != 0 }
                ?: naturalCompare(a.fileName, b.fileName).takeIf { it != 0 }
                ?: naturalCompare(a.title, b.title).takeIf { it != 0 }
                ?: a.stableKey.compareTo(b.stableKey)
        }.map(Entry::song)
    }

    fun sortByClassical(
        songs: List<SongItem>,
        recognitions: Map<String, RecordingRecognition>,
        hints: Map<String, LocalTrackSortHint> = emptyMap()
    ): List<SongItem> {
        if (songs.size <= 1) return songs

        data class Entry(
            val song: SongItem,
            val isClassical: Boolean,
            val composerName: String,
            val workOrAlbumName: String,
            val performerName: String,
            val groupKey: String,
            val partIndex: Int,
            val disc: Int,
            val track: Int,
            val fileName: String,
            val title: String,
            val stableKey: String
        )

        val entries = songs.map { song ->
            val key = song.stableKey()
            val rec = recognitions[key]
            val recognizedPerformance = rec != null &&
                rec.kind == ContentKind.PERFORMANCE &&
                (rec.composer != null || rec.works.isNotEmpty() || rec.performers.isNotEmpty())
            val composer = if (recognizedPerformance) {
                rec.composer?.name?.trim().orEmpty()
            } else {
                ""
            }
            val work = if (recognizedPerformance) {
                rec.works.singleOrNull()?.name?.trim()
                    ?: rec.works.firstOrNull()?.name?.trim().orEmpty()
            } else {
                ""
            }
            val performer = if (recognizedPerformance) {
                rec.performers.firstOrNull()?.name?.trim().orEmpty()
            } else {
                ""
            }
            val albumOrFolder = albumOrFolderGroupLabel(song).orEmpty()
            val workOrAlbum = work.ifBlank { albumOrFolder }
            val sourceGroup = rec?.source?.groupId
                ?.takeIf { it.startsWith("bilibili:") }
                ?: albumOrFolder
            val officialPart = rec?.source?.partIndex?.takeIf { it > 0 } ?: Int.MAX_VALUE
            val discTrack = extractDiscAndTrack(song, hints[key])
            Entry(
                song = song,
                isClassical = recognizedPerformance,
                composerName = composer,
                workOrAlbumName = workOrAlbum,
                performerName = performer,
                groupKey = sourceGroup,
                partIndex = officialPart,
                disc = discTrack.discNumber ?: Int.MAX_VALUE,
                track = discTrack.trackNumber ?: Int.MAX_VALUE,
                fileName = song.localFileName?.takeIf { it.isNotBlank() }
                    ?: song.localFilePath?.substringAfterLast(File.separatorChar).orEmpty(),
                title = song.originalName?.takeIf { it.isNotBlank() } ?: song.name,
                stableKey = key
            )
        }

        return entries.sortedWith { a, b ->
            compareValues(b.isClassical, a.isClassical).takeIf { it != 0 }
                ?: compareValues(b.composerName.isNotEmpty(), a.composerName.isNotEmpty()).takeIf { it != 0 }
                ?: naturalCompare(a.composerName, b.composerName).takeIf { it != 0 }
                ?: naturalCompare(a.workOrAlbumName, b.workOrAlbumName).takeIf { it != 0 }
                ?: naturalCompare(a.performerName, b.performerName).takeIf { it != 0 }
                ?: naturalCompare(a.groupKey, b.groupKey).takeIf { it != 0 }
                ?: compareValues(a.partIndex, b.partIndex).takeIf { it != 0 }
                ?: compareValues(a.disc, b.disc).takeIf { it != 0 }
                ?: compareValues(a.track, b.track).takeIf { it != 0 }
                ?: naturalCompare(a.fileName, b.fileName).takeIf { it != 0 }
                ?: naturalCompare(a.title, b.title).takeIf { it != 0 }
                ?: a.stableKey.compareTo(b.stableKey)
        }.map(Entry::song)
    }

    fun groupByAlbumOrFolder(
        songs: List<SongItem>,
        ungroupedTitle: String,
        hints: Map<String, LocalTrackSortHint> = emptyMap()
    ): List<LocalTrackGroup> {
        if (songs.isEmpty()) return emptyList()
        val sorted = sortByAlbumAndTrack(songs, hints)
        val grouped = LinkedHashMap<String, MutableList<SongItem>>()
        val labels = HashMap<String, String>()
        for (song in sorted) {
            val label = albumOrFolderGroupLabel(song) ?: ungroupedTitle
            val key = "album:${normalizeCompareText(label)}"
            grouped.getOrPut(key) { mutableListOf() }.add(song)
            labels.putIfAbsent(key, label)
        }
        return grouped.entries.map { (key, list) ->
            LocalTrackGroup(
                id = key,
                title = labels[key] ?: ungroupedTitle,
                subtitle = null,
                songs = list
            )
        }
    }

    fun groupByClassical(
        songs: List<SongItem>,
        recognitions: Map<String, RecordingRecognition>,
        ungroupedTitle: String,
        hints: Map<String, LocalTrackSortHint> = emptyMap()
    ): List<LocalTrackGroup> {
        if (songs.isEmpty()) return emptyList()
        val sorted = sortByClassical(songs, recognitions, hints)
        val grouped = LinkedHashMap<String, MutableList<SongItem>>()
        val titles = HashMap<String, String>()
        val subtitles = HashMap<String, String?>()

        for (song in sorted) {
            val rec = recognitions[song.stableKey()]
            val recognizedPerformance = rec != null &&
                rec.kind == ContentKind.PERFORMANCE &&
                (rec.composer != null || rec.works.isNotEmpty() || rec.performers.isNotEmpty())
            val composer = if (recognizedPerformance) rec.composer?.name?.trim().orEmpty() else ""
            val work = if (recognizedPerformance) {
                rec.works.singleOrNull()?.name?.trim()
                    ?: rec.works.firstOrNull()?.name?.trim().orEmpty()
            } else {
                ""
            }
            val performer = if (recognizedPerformance) {
                rec.performers.firstOrNull()?.name?.trim().orEmpty()
            } else {
                ""
            }

            val groupTitle: String
            val groupSubtitle: String?
            val key: String
            when {
                composer.isNotEmpty() && work.isNotEmpty() -> {
                    groupTitle = "$composer · $work"
                    groupSubtitle = performer.takeIf { it.isNotEmpty() }
                    key = "classical:${normalizeCompareText(composer)}|${normalizeCompareText(work)}"
                }
                composer.isNotEmpty() -> {
                    groupTitle = composer
                    groupSubtitle = performer.takeIf { it.isNotEmpty() } ?: albumOrFolderGroupLabel(song)
                    key = "classical-composer:${normalizeCompareText(composer)}"
                }
                performer.isNotEmpty() -> {
                    groupTitle = performer
                    groupSubtitle = albumOrFolderGroupLabel(song)
                    key = "classical-performer:${normalizeCompareText(performer)}"
                }
                else -> {
                    val fallback = albumOrFolderGroupLabel(song) ?: ungroupedTitle
                    groupTitle = fallback
                    groupSubtitle = null
                    key = "fallback:${normalizeCompareText(fallback)}"
                }
            }
            grouped.getOrPut(key) { mutableListOf() }.add(song)
            titles.putIfAbsent(key, groupTitle)
            subtitles.putIfAbsent(key, groupSubtitle)
        }

        return grouped.entries.map { (key, list) ->
            LocalTrackGroup(
                id = key,
                title = titles[key] ?: ungroupedTitle,
                subtitle = subtitles[key],
                songs = list
            )
        }
    }

    private fun normalizeCompareText(value: String): String {
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
    }
}
