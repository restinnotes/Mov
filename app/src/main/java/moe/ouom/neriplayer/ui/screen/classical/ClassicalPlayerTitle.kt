package moe.ouom.neriplayer.ui.screen.classical

internal data class ClassicalPlayerTitle(val headline: String, val details: String? = null)

private val audioSuffix = Regex("""(?i)\.(?:wav|m4a|flac|mp3|opus|ogg|aac)$""")
private val year = """(?:18|19|20)\d{2}"""
private val uncertainYear = """(?:\s*[(（]$year\?+[)）]|\?+)"""
private val date = """$year(?:[./-]\d{1,2}[./-]\d{1,2}(?:\s*[-–—]\s*(?:$year[./-]\d{1,2}[./-])?\d{1,2})?|\s*[-–—]\s*$year)?(?:$uncertainYear)?"""
private val trailingDate = Regex(
    """(?<![\p{L}\d./-])(?:[(（]\s*$date\s*[)）]|$date)$"""
)
private val trailingCatalogue = Regex(
    """(?i)(?<![\p{L}\d])(?:Op(?:us)?|BWV|KV?|WoO|Hob|HWV|RV|D)\.?\s*\d{1,4}[a-z]?(?:\s*,?\s+(?:No|Nr)\.?\s*\d{1,3})?$"""
)

private fun String.withoutDetailsSeparator(): String =
    trimEnd { it.isWhitespace() || it == ',' || it == '，' || it == '·' || it == '|' }

private fun String.hasReadableTitle() = any(Char::isLetter)

/**
 * Split only a readable title followed by recognizable, trailing printed metadata.
 * A qualifier inside a title stays inline; an unstructured title stays readable as one block.
 * Never rewrite playback identity or invent catalogue/recording information.
 */
internal fun classicalPlayerTitle(rawTitle: String): ClassicalPlayerTitle {
    val clean = rawTitle.trim().replace(audioSuffix, "").trimEnd()
    val fallback = clean.ifEmpty { rawTitle }
    var headline = fallback
    val suffixes = ArrayDeque<String>()
    for (suffix in listOf(trailingDate, trailingCatalogue)) {
        val match = suffix.find(headline) ?: continue
        val prefix = headline.substring(0, match.range.first).withoutDetailsSeparator()
        if (prefix.hasReadableTitle()) {
            headline = prefix
            suffixes.addFirst(match.value)
        }
    }
    return ClassicalPlayerTitle(headline, suffixes.takeIf { it.isNotEmpty() }?.joinToString(" · "))
}
