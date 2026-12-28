package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import moe.ouom.neriplayer.core.classical.ClassicalRecentPlayback
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.core.classical.catalog.ClassicalMetadataLanguage
import moe.ouom.neriplayer.ui.screen.ClassicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.classicalRecordingRowText
import moe.ouom.neriplayer.ui.screen.tab.classicalRecordingCredit
import moe.ouom.neriplayer.ui.screen.titleWithWorkNumber

internal data class RecentRecordingText(val title: String, val subtitle: String)

private val numberedPart = Regex("""(?i)no\.?\s*\d+(?:\s*[,，、]\s*\d+)*""")
private val encodedPart = Regex("""(?i)([a-z]?\d+)[_ -][xh]26[45]""")

// Legacy history can contain escaped Bilibili text. Treat it as plain text, never as markup.
internal fun String.unescapeRecordingText(): String = if ('&' !in this) this else
    replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

@Composable
internal fun rememberRecentRecordingText(
    recording: ClassicalRecentPlayback,
    language: ClassicalMetadataLanguage,
): RecentRecordingText {
    val fields = rememberClassicalDisplay(recording.song)
    return remember(recording, fields, language) {
        recentRecordingText(recording, ClassicalDisplayNormalizer.localized(fields, language), language)
    }
}

@Composable
internal fun rememberRecentRecordingRowText(
    recording: ClassicalRecentPlayback,
    @Suppress("UNUSED_PARAMETER") language: ClassicalMetadataLanguage,
): ClassicalRecordingRowText {
    val singleTitle = rememberSingleBiliTitle(recording.song)
    return remember(recording, singleTitle) {
        val song = recording.song
        val credit = classicalRecordingCredit(song)
        val rawTitle = (singleTitle ?: song.customName?.takeIf(String::isNotBlank) ?: song.name).trim()
        val placeholder = rawTitle.isBlank() ||
            ClassicalDisplayNormalizer.isPlaceholderTitle(rawTitle) ||
            rawTitle.equals("video", ignoreCase = true)
        val filePart = encodedPart.matchEntire(rawTitle)?.groupValues?.get(1)
        val useParent = singleTitle == null && song.customName.isNullOrBlank() && recording.lastPartTitle != null &&
            (placeholder || filePart != null || numberedPart.matches(rawTitle))
        val resolvedTitle = if (useParent && recording.title.isNotBlank()) recording.title.trim() else rawTitle
        val cleanTitle = if (song.customName.isNullOrBlank()) resolvedTitle.unescapeRecordingText() else resolvedTitle
        val part = (filePart ?: rawTitle).takeIf { useParent && it.any(Char::isDigit) }
        val uploader = (credit.uploader ?: credit.platform)?.unescapeRecordingText()
        val artist = if (uploader != null) {
            song.customArtist?.trim()?.takeIf { it.isNotEmpty() && !it.equals(uploader, ignoreCase = true) }
                ?.unescapeRecordingText()
        } else {
            credit.performer?.unescapeRecordingText()
        }
        val remaining = listOfNotNull(
            if (uploader == null) artist else null,
            part?.unescapeRecordingText(),
        ).filter { it.isNotBlank() && !it.equals(cleanTitle, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
            .takeIf(String::isNotBlank)
        ClassicalRecordingRowText(
            title = cleanTitle,
            composer = null,
            performer = if (uploader != null) artist else null,
            recordingInfo = remaining,
            uploader = uploader,
        )
    }
}

// Home and full history resume the same part. A manuscript title is only a fallback.
internal fun recentRecordingText(
    recording: ClassicalRecentPlayback,
    display: ClassicalDisplayFields,
    language: ClassicalMetadataLanguage,
): RecentRecordingText {
    val song = recording.song
    val row = classicalRecordingRowText(
        display = display,
        fallbackPerformer = classicalRecordingCredit(song).performer,
        customTitle = song.customName,
        customPerformer = song.customArtist,
    )
    val placeholder = row.title.isBlank() || ClassicalDisplayNormalizer.isPlaceholderTitle(row.title) ||
        row.title.equals("video", ignoreCase = true)
    val filePart = encodedPart.matchEntire(row.title)?.groupValues?.get(1)
    val useParent = song.customName.isNullOrBlank() && recording.lastPartTitle != null &&
        (placeholder || filePart != null || numberedPart.matches(row.title))
    val title = if (useParent) {
        val parent = ClassicalDisplayNormalizer.normalize(rawTitle = recording.title)
        ClassicalDisplayNormalizer.localized(parent, language)
            .titleWithWorkNumber().ifBlank { recording.title }
    } else row.title
    val part = (filePart ?: row.title).takeIf { useParent && it.any(Char::isDigit) }
    // Keep the recording date ahead of long ensemble credits, including on narrow screens.
    val subtitle = listOfNotNull(display.recordingDate, part, row.composer, row.performer, display.note)
        .filter { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .joinToString(" · ")
    return RecentRecordingText(
        if (song.customName.isNullOrBlank()) title.unescapeRecordingText() else title,
        subtitle.unescapeRecordingText(),
    )
}
