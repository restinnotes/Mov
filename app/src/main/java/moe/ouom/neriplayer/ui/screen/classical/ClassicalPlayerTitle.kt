package moe.ouom.neriplayer.ui.screen.classical

import java.util.Locale
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields

private val catalogueWords = Regex("""[\p{L}\p{M}]+|\d+""")

/** Keep the work number in the same line and font as the work name. */
internal fun ClassicalDisplayFields.headlineWithCatalogue(): String {
    val title = headline.trim().ifBlank { rawTitle }
    val number = catalogue?.trim()?.takeIf { it.isNotBlank() } ?: return title
    // Compare full tokens: Op. 11 is not already present in Op. 111.
    fun tokens(value: String) = catalogueWords.findAll(value.lowercase(Locale.ROOT)).map { it.value }.toList()
    val numberTokens = tokens(number)
    if (numberTokens.isEmpty()) return title
    val titleTokens = tokens(title)
    if (titleTokens.windowed(numberTokens.size).any { it == numberTokens }) return title
    return if (title.isBlank()) number else "${title.trimEnd(',', '，')}, $number"
}

internal data class ClassicalPlayerTitle(
    val headline: String,
    val composer: String?,
    val performer: String?,
    val details: String?,
)

/** Player layout only. Identity, title cleanup and evidence all stay in the catalogue. */
internal fun classicalPlayerTitle(display: ClassicalDisplayFields): ClassicalPlayerTitle {
    val composer = display.composer?.trim()?.takeIf { it.isNotBlank() }
    return ClassicalPlayerTitle(
        headline = display.headlineWithCatalogue(),
        composer = composer?.uppercase(Locale.ROOT),
        performer = display.performer?.trim()?.takeIf { it.isNotBlank() },
        details = listOfNotNull(display.recordingDate, display.note)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .takeIf { it.isNotEmpty() },
    )
}
