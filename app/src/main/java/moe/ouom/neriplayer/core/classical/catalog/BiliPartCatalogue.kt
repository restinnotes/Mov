package moe.ouom.neriplayer.core.classical.catalog

private val numberedPiece = Regex("""(?i)^\s*(?:no|nr)\.?\s*(\d{1,2})\b""")
private val firstPiece = Regex("""(?i)\b(op\.?\s*\d{1,3})\s*[,，]?\s*(?:no|nr)\.?\s*1\b""")

/** Only inherit an explicit Op. N No. 1 through a gapless No. 2, No. 3, ... sequence.
 * A restart, missing page or new catalogue number breaks that evidence. */
internal fun biliPartCatalogue(title: String, index: Int, titlesByPage: () -> Map<Int, String>): String {
    val number = numberedPiece.find(title)?.groupValues?.get(1)?.toIntOrNull() ?: return ""
    if (number !in 2..index || TitleWorkResolver.catalogNumber.containsMatchIn(title)) return ""
    val pages = titlesByPage()
    val first = index - number + 1
    for (offset in 1 until number - 1) {
        val previous = pages[first + offset] ?: return ""
        if (numberedPiece.find(previous)?.groupValues?.get(1)?.toIntOrNull() != offset + 1 ||
            TitleWorkResolver.catalogNumber.containsMatchIn(previous)) return ""
    }
    val anchor = pages[first] ?: return ""
    if (TitleWorkResolver.catalogNumber.findAll(anchor).count() != 1) return ""
    return firstPiece.find(anchor)?.groupValues?.get(1).orEmpty()
}
