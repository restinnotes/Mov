package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields

/** Display-only; neither the source title nor recording identity is changed. */
internal data class ClassicalRecordingRowText(
    val title: String,
    val performer: String?,
    val recordingInfo: String?,
    val uploader: String?,
)

internal fun classicalRecordingRowText(
    display: ClassicalDisplayFields,
    fallbackPerformer: String? = null,
    uploader: String? = null,
    customTitle: String? = null,
    customPerformer: String? = null,
): ClassicalRecordingRowText = ClassicalRecordingRowText(
    title = customTitle.nonBlank() ?: display.titleWithWorkNumber(),
    performer = customPerformer.nonBlank() ?: display.performer.nonBlank() ?: fallbackPerformer.nonBlank(),
    recordingInfo = display.copy(performer = null).secondaryLine(includeCatalogue = false).nonBlank(),
    uploader = uploader.nonBlank(),
)

/**
 * Reuse the normalizer's exact catalogue token comparison (e.g. Op. 11 is not
 * Op. 111). In grouped rows only the work is repeated, not the group composer.
 */
internal fun ClassicalDisplayFields.titleWithWorkNumber(includeComposer: Boolean = true): String {
    val titleFields = if (includeComposer) this else copy(composer = null)
    val missingCatalogue = titleFields.copy(performer = null, recordingDate = null, note = null).secondaryLine()
    return listOf(titleFields.listTitle, missingCatalogue).filter(String::isNotBlank).joinToString(", ")
}

private fun String?.nonBlank(): String? = this?.trim()?.takeIf(String::isNotEmpty)
