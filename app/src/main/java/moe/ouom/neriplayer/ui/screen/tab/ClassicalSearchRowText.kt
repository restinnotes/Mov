package moe.ouom.neriplayer.ui.screen.tab

import java.text.Normalizer
import java.util.Locale

private val audioExtension = Regex(
    """(?i)\.(?:wav|m4a|flac|mp3|aac|ogg|opus|aiff?|ape|alac|wma)$""",
)
private val leadingCatalogueIndex = Regex(
    """(?i)^\s*(?:P\s*\d{1,4}|(?:no|nr)\.?\s*\d{1,3}|[IVX]{1,6}|\d{1,3})\s*[.,、．:：)–—-]\s*""",
)

internal fun classicalSearchDisplayText(raw: String): String =
    raw.trim().replace(audioExtension, "").trimEnd().ifEmpty { raw.trim() }

private fun subtitleKey(raw: String): String =
    Normalizer.normalize(classicalSearchDisplayText(raw), Normalizer.Form.NFKC)
        .replace(leadingCatalogueIndex, "")
        .lowercase(Locale.ROOT)
        .filter { it.isLetterOrDigit() || it in "#♯♭" }

/** Use containment only for near-length matches; don't confuse e.g. No. 1 with No. 10. */
internal fun isRedundantSubtitle(title: String, subtitle: String): Boolean {
    val a = subtitleKey(title)
    val b = subtitleKey(subtitle)
    val (shorter, longer) = if (a.length <= b.length) a to b else b to a
    if (shorter.isEmpty() || shorter.length.toLong() * 100 < longer.length.toLong() * 65) return false
    var start = longer.indexOf(shorter)
    while (start >= 0) {
        val end = start + shorter.length
        val splitsLeadingNumber = shorter.first().isDigit() && start > 0 && longer[start - 1].isDigit()
        val splitsTrailingNumber = shorter.last().isDigit() && end < longer.length && longer[end].isDigit()
        if (!splitsLeadingNumber && !splitsTrailingNumber) return true
        start = longer.indexOf(shorter, start + 1)
    }
    return false
}
