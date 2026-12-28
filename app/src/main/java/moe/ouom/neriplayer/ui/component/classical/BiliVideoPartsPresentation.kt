package moe.ouom.neriplayer.ui.component.classical

import java.text.Normalizer
import java.util.Locale
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.screen.classical.headlineWithCatalogue

private val queryWhitespace = Regex("""\s+""")
private val pageNumberQuery = Regex("""(?i)^p?\s*(\d+)$""")

private fun searchKey(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal fun togglePartSelection(selectedIndices: Set<Int>, index: Int): Set<Int> {
    return if (index in selectedIndices) selectedIndices - index else selectedIndices + index
}

internal fun toggleVisiblePartSelection(
    selectedIndices: Set<Int>,
    visibleIndices: List<Int>
): Set<Int> {
    if (visibleIndices.isEmpty()) return selectedIndices
    val visibleSet = visibleIndices.toSet()
    return if (visibleIndices.all { it in selectedIndices }) {
        selectedIndices - visibleSet
    } else {
        selectedIndices + visibleSet
    }
}

internal fun selectedPartsInOrder(
    parts: List<SongItem>,
    selectedIndices: Set<Int>
): List<SongItem> {
    if (selectedIndices.isEmpty() || parts.isEmpty()) return emptyList()
    return parts.indices
        .filter { it in selectedIndices }
        .map { parts[it] }
}

internal data class BiliVideoPartPresentation(
    val pageNumber: Int,
    val rawTitle: String,
    val display: ClassicalDisplayFields,
) {
    val title: String = display.headlineWithCatalogue()
    val hasDistinctRawTitle: Boolean =
        rawTitle.isNotBlank() && searchKey(rawTitle) != searchKey(title)
    val details: String = listOfNotNull(display.recordingDate, display.note)
        .filter(String::isNotBlank).joinToString(" · ")
    private val searchFields: List<String> =
        listOfNotNull(title, display.composer, display.performer, rawTitle).map(::searchKey)

    fun matches(query: String): Boolean {
        val normalizedQuery = searchKey(query.trim())
        if (normalizedQuery.isBlank()) return true
        val page = pageNumberQuery.matchEntire(normalizedQuery)?.groupValues?.get(1)?.toIntOrNull()
        if (page == pageNumber) return true
        return normalizedQuery.split(queryWhitespace).all { token ->
            searchFields.any { it.contains(token) }
        }
    }
}
