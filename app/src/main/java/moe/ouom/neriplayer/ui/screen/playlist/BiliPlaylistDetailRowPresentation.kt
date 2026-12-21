package moe.ouom.neriplayer.ui.screen.playlist

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields

internal data class BiliPlaylistDisplayTitle(
    val title: String,
    val credit: String? = null,
    val recordingNote: String? = null
)

internal fun showBiliPlaylistCompactTitle(redesignedFavorites: Boolean, firstVisibleItemIndex: Int): Boolean =
    !redesignedFavorites || firstVisibleItemIndex > 0

private val explicitlyConductedTitle =
    Regex("""^([\p{L}][\p{L} .·-]{1,79}?)\s*指挥\s*([^《》]{1,24})《([^《》]{1,80})》(?:\s*[(（]((?:18|19|20)\d{2})[)）])?\s*$""")
private val creditedWork =
    Regex("""^【([^【】]{2,80})】\s*([^【】|｜]{2,120}?)(?:\s*[|｜]\s*([^【】|｜]{2,60}))?\s*$""")
private val workPrefix = Regex("""^[\p{IsHan}·–-]{1,18}(?::|：)\s*\S""")
private val namedCollection = Regex("""^[\p{IsHan}][\p{IsHan}\s·–-]{0,45}\s+(?:\d+\s*首|[一二三四五六七八九十]+\s*首).{1,80}$""")
private val historicalNote = Regex("""^\d{4}s(?:[–-]\d{2,4}s)?\s*历史录音$""")

/**
 * Presentation only: require clear punctuation or explicit credits; never infer a date,
 * performer or recording identity from a token. The exact provider title remains unchanged
 * for queue, filter, persistence and the original-title dialog.
 */
internal fun splitBiliPlaylistDisplayTitle(original: String): BiliPlaylistDisplayTitle {
    val normalized = original.trim()
    explicitlyConductedTitle.matchEntire(normalized)?.let { m ->
        val (conductor, composer, work, year) = m.destructured
        return BiliPlaylistDisplayTitle(
            title = "${composer.trim()} · $work",
            credit = "${conductor.trim()} 指挥",
            recordingNote = year.ifEmpty { null }
        )
    }
    creditedWork.matchEntire(normalized)?.let { m ->
        val (credit, work, annotation) = m.destructured
        // Don't reinterpret generic clickbait/source brackets as performer metadata.
        // For explicitly separated work fields or clear programme titles, preserve
        // the bracketed text verbatim as an untyped byline.
        val isHistoricalNote = historicalNote.matches(credit)
        if (workPrefix.containsMatchIn(work) || namedCollection.matches(work) || isHistoricalNote) {
            return BiliPlaylistDisplayTitle(
                title = work.replace(Regex("""[	 ]{2,}"""), " ").trim(),
                credit = credit.trim().takeUnless { isHistoricalNote },
                recordingNote = listOf(
                    credit.trim().takeIf { isHistoricalNote },
                    annotation.trim().ifBlank { null }
                ).filterNotNull().joinToString(" · ").ifEmpty { null }
            )
        }
    }
    return BiliPlaylistDisplayTitle(original)
}

internal data class BiliNormalizedPlaylistRow(val title: String, val secondary: String, val uploader: String?)

internal fun biliNormalizedPlaylistRow(
    display: ClassicalDisplayFields,
    uploader: String,
): BiliNormalizedPlaylistRow {
    // Keep the older lightweight presentation for forms the normalizer leaves unchanged.
    val fallback = if (display.isNormalized) null else splitBiliPlaylistDisplayTitle(display.rawTitle)
    return BiliNormalizedPlaylistRow(
        title = fallback?.title ?: display.listTitle,
        secondary = fallback?.let { listOfNotNull(it.credit, it.recordingNote).joinToString(" · ") }
            ?: display.secondaryLine(includeCatalogue = true),
        uploader = uploader.trim().takeIf(String::isNotEmpty)?.let { "UP · $it" },
    )
}
