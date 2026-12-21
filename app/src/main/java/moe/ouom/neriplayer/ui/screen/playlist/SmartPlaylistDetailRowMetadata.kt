package moe.ouom.neriplayer.ui.screen.playlist

import java.util.Locale

private val detailTextSpaces = Regex("""[\s\u00A0\u3000]+""")
private val detailFieldSeparators = Regex("""\s*[·|｜]\s*|\s+[-–—]\s+""")

private fun String.detailTextKey(): String =
    trim().replace(detailTextSpaces, " ").lowercase(Locale.ROOT)

internal fun smartPlaylistTrackTitle(title: String, parent: String?, customName: String?): String =
    if (customName.isNullOrBlank() && !parent.isNullOrBlank() && title.detailTextKey() in setOf("", "视频", "視頻", "video")) {
        parent
    } else title

/** Keep the exact display title and all playback data; only remove duplicate visible metadata. */
internal fun smartPlaylistDetailRowMetadata(
    title: String,
    credits: List<String?>,
    parent: String?,
    playlistTitles: List<String?>,
): List<String> {
    val titleKey = title.detailTextKey()
    val explicitTitleFields = title.split(detailFieldSeparators).map { it.detailTextKey() }.toSet()
    val headerKeys = playlistTitles.mapNotNull { it?.detailTextKey() }.toSet()
    val parentLabel = parent?.trim()?.takeIf {
        val key = it.detailTextKey()
        key.isNotEmpty() && key != titleKey && key !in headerKeys &&
            key !in explicitTitleFields && !titleKey.startsWith("$key: ") && !titleKey.startsWith("$key：")
    }
    return (credits + parentLabel)
        .mapNotNull { it?.trim()?.takeIf { text -> text.isNotEmpty() } }
        .filterNot { it.detailTextKey() == titleKey }
        .distinctBy { it.detailTextKey() }
}

private val detailAudioExtension = Regex("""(?i)\.(?:wav|m4a|flac|mp3|aac|alac|ogg|opus|aiff?|ape|wma)$""")
private const val recordingYear = """(?:18[789]\d|(?:19|20)\d{2})"""
private const val dateDash = """[-–—]"""
private const val monthNumber = """(?:0?[1-9]|1[0-2])"""
private const val dayNumber = """(?:0?[1-9]|[12]\d|3[01])"""
private val dateStamp = """$recordingYear(?:(?:\.$monthNumber\.$dayNumber|-$monthNumber-$dayNumber)(?:\s*$dateDash\s*$dayNumber)?|\s*$dateDash\s*$recordingYear)?(?:\s*(?:\(\s*(?:$recordingYear)?\s*[?？]\s*\)|（\s*(?:$recordingYear)?\s*[?？]\s*）|[?？]))?"""
private val trailingRecordingDate =
    Regex("""(?<![\p{L}\d.])(?:\(($dateStamp)\)|（($dateStamp)）|\[($dateStamp)\]|【($dateStamp)】|($dateStamp))$""")
private val trailingRecordingPrefix = Regex("""(?i)\s+rec(?:ording)?\.?\s*(?::|：)?\s*$""")
private val trailingNonRecordingPrefix = Regex(
    """(?i)(?:\b(?:op|opus|bwv|kv|k|d|hob|woo|no|nr)\.?\s*(?::|：)?\s*$|\b(?:remaster(?:ed)?|reissue(?:d)?|released?|composed)\s*$|(?:再版|重制|发行|创作)\s*$)""",
)
private val explicitPartPrefix = Regex("""(?i)^\s*[\[【(]?\s*P\s*(\d{1,4})\s*[\]】)]?(?:\s*[·.：:–—-]\s*|\s+)""")
private val detailWorkCatalogue = Regex(
    """(?i)(?<![\p{L}\d])(?:op(?:us)?|bwv|woo|k[v]?|d|hob)\.?\s*(?:[ivx]+\s*:\s*)?\d|作品\s*\d""",
)
private val catalogueSpacing = Regex("""\b(op(?:us)?|bwv|woo|kv?|d|hob|no|nr)\.?\s*(?=\d)""")

internal data class SmartTrackDisplay(
    val title: String,
    val recordingDate: String? = null,
    val explicitPart: Int? = null,
)

internal fun smartTrackDisplay(rawTitle: String): SmartTrackDisplay {
    val clean = rawTitle.trim().replace(detailAudioExtension, "").trimEnd().ifBlank { rawTitle }
    val partMatch = explicitPartPrefix.find(clean)
    val part = partMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
    val body = if (part != null) clean.removeRange(partMatch.range).trim().ifBlank { clean } else clean
    val match = trailingRecordingDate.find(body) ?: return SmartTrackDisplay(body, explicitPart = part)
    val prefix = body.substring(0, match.range.first).trimEnd()
    if (trailingNonRecordingPrefix.containsMatchIn(prefix)) return SmartTrackDisplay(body, explicitPart = part)
    val title = prefix.replace(trailingRecordingPrefix, "").trimEnd(' ', '\t', '·', '|', '｜', '–', '—', '-')
    if (title.isBlank()) return SmartTrackDisplay(body, explicitPart = part)
    val date = match.groupValues.drop(1).first { it.isNotBlank() }.trim()
    return SmartTrackDisplay(title, date, part)
}

/** A display candidate is not a recording identity. This is never used for playback or deduplication. */
internal data class SmartVersionCandidate(
    val display: SmartTrackDisplay,
    val submission: String? = null,
    val workScope: String? = null,
    val section: Int = 0,
)

internal enum class SmartVersionRow { NORMAL, FIRST, CONTINUATION }

private fun SmartVersionCandidate.explicitWorkKey(): String? =
    display.title.takeIf { detailWorkCatalogue.findAll(it).count() == 1 }?.detailTextKey()
        ?.replace(catalogueSpacing) { "${it.groupValues[1]} " }

private fun canCompareSmartVersions(left: SmartVersionCandidate, right: SmartVersionCandidate): Boolean {
    if (left.section != right.section || left.workScope != right.workScope) return false
    if (left.submission == null || left.submission != right.submission) {
        if (left.workScope == null || left.workScope != right.workScope) return false
    }
    val leftKey = left.explicitWorkKey() ?: return false
    if (leftKey != right.explicitWorkKey()) return false
    val leftDate = left.display.recordingDate?.replace(detailTextSpaces, "")?.replace('–', '-')?.replace('—', '-')
    val rightDate = right.display.recordingDate?.replace(detailTextSpaces, "")?.replace('–', '-')?.replace('—', '-')
    val leftPart = left.display.explicitPart
    val rightPart = right.display.explicitPart
    return (leftDate != null && rightDate != null && leftDate != rightDate) ||
        // P numbers only refer to version evidence within the same submission.
        (left.submission != null && left.submission == right.submission &&
            leftPart != null && rightPart != null && leftPart != rightPart)
}

/** One output for every input, including ambiguous titles. Never rearrange or suppress any item. */
internal fun smartVersionRows(candidates: List<SmartVersionCandidate?>): List<SmartVersionRow> {
    val flags = MutableList(candidates.size) { SmartVersionRow.NORMAL }
    for (index in 1 until candidates.size) {
        val left = candidates[index - 1] ?: continue
        val right = candidates[index] ?: continue
        if (!canCompareSmartVersions(left, right)) continue
        if (flags[index - 1] == SmartVersionRow.NORMAL) flags[index - 1] = SmartVersionRow.FIRST
        flags[index] = SmartVersionRow.CONTINUATION
    }
    return flags
}

/** Only adjacent rows with a known common submission may share its visual treatment. */
internal fun smartSameSubmissionGroup(
    group: String?, submission: String?, previousGroup: String?, previousSubmission: String?,
): Boolean = submission != null && submission == previousSubmission && group == previousGroup

/** Generic PR5 fallbacks may retain raw dates and P prefixes. Keep PR2's tighter parsing then. */
internal fun smartDetailDisplayTitle(normalized: String, raw: String, parsed: String): String =
    if (normalized.isBlank() || (normalized.detailTextKey() == raw.detailTextKey() &&
            parsed.detailTextKey() != raw.detailTextKey())
    ) parsed else normalized

internal fun smartVersionDetail(date: String?, note: String?, fallbackTitle: String): String =
    listOfNotNull(note, date).filter(String::isNotBlank).distinctBy { it.detailTextKey() }
        .joinToString(" · ").ifBlank { fallbackTitle }
