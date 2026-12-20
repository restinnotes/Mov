package moe.ouom.neriplayer.ui.screen.playlist

import java.util.Locale

private val detailTextSpaces = Regex("""[\s\u00A0\u3000]+""")
private val detailFieldSeparators = Regex("""\s*[·|｜]\s*|\s+[-–—]\s+""")

private fun String.detailTextKey(): String =
    trim().replace(detailTextSpaces, " ").lowercase(Locale.ROOT)

internal fun smartPlaylistTrackTitle(title: String, parent: String?, customName: String?): String =
    if (customName.isNullOrBlank() && !parent.isNullOrBlank() && title.detailTextKey() in setOf("", "视频", "視頻", "video")) {
        parent
    } else title

/** Keep the exact display title and all playback data; only remove duplicate visible metadata. */
internal fun smartPlaylistDetailRowMetadata(
    title: String,
    credits: List<String?>,
    parent: String?,
    playlistTitles: List<String?>,
): List<String> {
    val titleKey = title.detailTextKey()
    val explicitTitleFields = title.split(detailFieldSeparators).map { it.detailTextKey() }.toSet()
    val headerKeys = playlistTitles.mapNotNull { it?.detailTextKey() }.toSet()
    val parentLabel = parent?.trim()?.takeIf {
        val key = it.detailTextKey()
        key.isNotEmpty() && key != titleKey && key !in headerKeys &&
            key !in explicitTitleFields && !titleKey.startsWith("$key: ") && !titleKey.startsWith("$key：")
    }
    return (credits + parentLabel)
        .mapNotNull { it?.trim()?.takeIf { text -> text.isNotEmpty() } }
        .filterNot { it.detailTextKey() == titleKey }
        .distinctBy { it.detailTextKey() }
}
