package moe.ouom.neriplayer.ui.screen.classical

import java.util.Locale
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields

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
        headline = display.headline.ifBlank { display.rawTitle },
        composer = composer?.uppercase(Locale.ROOT),
        performer = display.performer?.trim()?.takeIf { it.isNotBlank() },
        details = listOfNotNull(display.catalogue, display.recordingDate, display.note)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .takeIf { it.isNotEmpty() },
    )
}
