package moe.ouom.neriplayer.core.classical.catalog

private val numberedPiece = Regex("""(?i)^\s*(?:no|nr)\.?\s*(\d{1,2})\b""")
private val firstPiece = Regex("""(?i)\b(op\.?\s*\d{1,3})\s*[,，]?\s*(?:no|nr)\.?\s*1\b""")

/** Inherit only a catalogue marker, never an earlier P's performer, date or recording identity. */
internal fun biliPartCatalogue(title: String, index: Int, titlesByPage: () -> Map<Int, String>): String {
    if (index < 2 || TitleWorkResolver.catalogNumber.containsMatchIn(title)) return ""
    val number = numberedPiece.find(title)?.groupValues?.get(1)?.toIntOrNull()
    if (number != null) {
        if (number !in 2..index) return ""
        val pages = titlesByPage()
        val first = index - number + 1
        for (offset in 1 until number - 1) {
            val previous = pages[first + offset] ?: return ""
            if (numberedPiece.find(previous)?.groupValues?.get(1)?.toIntOrNull() != offset + 1 ||
                TitleWorkResolver.catalogNumber.containsMatchIn(previous)) return ""
        }
        val anchor = pages[first] ?: return ""
        if (ClassicalTitleText.singleCatalogue(anchor) == null) return ""
        return firstPiece.find(anchor)?.groupValues?.get(1).orEmpty()
    }

    val movement = ClassicalTitleText.movementOrdinal(title) ?: return ""
    if (movement !in 2..index) return ""
    val pages = titlesByPage()
    val first = index - movement + 1
    // The nearest explicit marker wins only if it is the start of this very sequence. A new
    // work mid-sequence (even if explicitly marked II) invalidates the old inheritance path.
    for (page in first + 1 until index) {
        val previous = pages[page] ?: return ""
        if (ClassicalTitleText.movementOrdinal(previous) != page - first + 1 ||
            TitleWorkResolver.catalogNumber.containsMatchIn(previous)) return ""
    }
    val anchor = pages[first] ?: return ""
    if (ClassicalTitleText.hasNonInitialMovement(anchor)) return ""
    val mark = ClassicalTitleText.singleCatalogue(anchor) ?: return ""
    return mark.value + ClassicalTitleText.catalogueSuffix(anchor, mark)
}
