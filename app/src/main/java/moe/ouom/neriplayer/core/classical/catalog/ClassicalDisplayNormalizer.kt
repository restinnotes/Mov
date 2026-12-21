package moe.ouom.neriplayer.core.classical.catalog

enum class ClassicalDisplayLevel { ORIGINAL, TITLE, CATALOGUED, CREDITED }

data class ClassicalDisplayFields(
    val headline: String,
    val catalogue: String? = null,
    val performer: String? = null,
    val recordingDate: String? = null,
    val movementNote: String? = null,
    val rawTitle: String,
    val level: ClassicalDisplayLevel = ClassicalDisplayLevel.ORIGINAL,
) {
    val isNormalized: Boolean get() = level != ClassicalDisplayLevel.ORIGINAL
}

/** Display-only projection. No lookups, identity changes, recording merges or synthesized credits. */
object ClassicalDisplayNormalizer {
    fun normalize(rawTitle: String, recognition: RecordingRecognition? = null): ClassicalDisplayFields {
        val title = rawTitle.trim().replace(audioExtension, "").ifBlank { rawTitle }
        val supplied = recognition?.takeIf {
            rawTitle == it.source.partTitle ||
                (it.source.partTitle.isBlank() && rawTitle == it.source.parentTitle)
        }
        val kind = supplied?.kind
        val unsafe = placeholder.matches(title) || ClassicalTitleText.isLecture(title, title) ||
            kind == ContentKind.LECTURE || kind == ContentKind.NON_CLASSICAL ||
            anthology.containsMatchIn(title) || (supplied?.works?.size ?: 0) > 1
        val original = ClassicalDisplayFields(
            headline = title,
            rawTitle = rawTitle,
            level = if (title != rawTitle) ClassicalDisplayLevel.TITLE else ClassicalDisplayLevel.ORIGINAL,
        )
        if (unsafe) return original

        val printedCatalogue = ClassicalTitleText.singleCatalogue(title)
        val work = supplied?.takeIf { it.kind == ContentKind.PERFORMANCE }?.works?.singleOrNull()
        val catalogue = printedCatalogue?.let { mark ->
            val suffix = ClassicalTitleText.catalogueSuffix(title, mark)
            mark.value + suffix
        } ?: work?.catalogue?.takeIf {
            // A pure movement may use its audited, contiguous P context. Never use a parent
            // programme's inferred work as the label of an individually titled recording.
            ClassicalTitleText.movementOrdinal(title) != null &&
                supplied?.source?.partCatalogue?.isNotBlank() == true
        }
        val date = ClassicalTitleText.printedRecordingDate(title)
        val performer = supplied?.takeIf { it.kind == ContentKind.PERFORMANCE }?.performers
            ?.filterNot { it.creditOnly }
            ?.map { it.name }
            ?.filter { name ->
                // Only credit somebody actually printed in this part, or verified by the source
                // as its own artist credit. A parent's/another part's inferred names never leak.
                val printedName = CatalogKeys.normalize(name)
                printedName.isNotBlank() && (
                    CatalogKeys.normalize(title).contains(printedName) ||
                        CatalogKeys.normalize(supplied?.source?.artistCredit.orEmpty()).contains(printedName)
                    )
            }?.distinct()?.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        val movement = title.takeIf { ClassicalTitleText.movementOrdinal(it) != null }
        return original.copy(
            catalogue = catalogue,
            performer = performer,
            recordingDate = date,
            movementNote = movement,
            level = when {
                performer != null || date != null -> ClassicalDisplayLevel.CREDITED
                catalogue != null -> ClassicalDisplayLevel.CATALOGUED
                movement != null || original.isNormalized -> ClassicalDisplayLevel.TITLE
                else -> ClassicalDisplayLevel.ORIGINAL
            },
        )
    }

    private val audioExtension = Regex("""(?i)\.(?:wav|m4a|flac|mp3|opus|ogg|aac|aiff|alac|wma)$""")
    private val placeholder = Regex("""(?i)(?:(?:cd|disc|track|part|分?p)\s*\d+|\d+|(?:rec|audio)\d[\d_-]*|视频|視頻|音频|音頻)""")
    private val anthology = Regex("""(?i)全集|合集|合[辑輯]|[选選]集|演奏集|\b(?:anthology|collection|complete recordings)\b""")
}

internal object ClassicalTitleText {
    private const val year = "(?:1[5-9]\\d{2}|20\\d{2})"
    private const val month = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"
    private const val sep = "[-–—~至]"
    private val date = Regex(
        """(?i)(?<![\p{L}\d])(?:$month\.?\s+\d{1,2},?\s+$year|\d{1,2}\s+$month\.?\s+$year)(?!\d)|(?<!\d)$year(?:\s*[(（]\s*$year\s*\?\s*[)）]|\s*$sep\s*$year|[./-]\d{1,2}[./-]\d{1,2}(?:\s*$sep\s*\d{1,2})?|年(?:\d{1,2}月(?:\d{1,2}日)?)?|\?)?(?!\d)""",
    )
    private val notRecordingDate = Regex("""(?i)(?:出版|发行|發行|上传|上傳|再版|重[制製]|[创創]作|作曲|remaster(?:ed)?|released?|reissue(?:d)?|published|written|composed|uploaded)(?:\s+(?:in|on))?\s*[:：(（\[]?\s*$""")
    private val notRecordingAfter = Regex("""(?i)^\s*(?:[)）\]]\s*)?(?:版(?:本)?|发行|發行|出版|再版|重[制製]|remaster|reissue|release)""")
    private val tempo = Regex("""(?i)(?<![\p{L}\d])(?:un\s+poco(?:\s+(?:sostenuto|allegro|adagio|andante|lento|presto|mosso|pi[uù]))?|poco\s+(?:a\s+poco|allegro|adagio|andante|mosso|pi[uù])|(?:molto|assai|quasi)\s+(?:allegro|adagio|andante|largo|presto|vivace|lento)|(?:allegro|adagio|andante|largo|presto|vivace|lento)\s+(?:non\s+troppo|con\s+brio|ma\s+non\s+troppo|assai|molto))(?!\p{L})""")
    private const val lecturePattern = """分析|讲解|講解|讲座|講座|大师课|大師課|聆[听聽]指南|导赏|導賞|赏析|賞析|乐评|樂評|主[导導][动動][机機]|[访訪][谈談]|采[访訪]|教[学學]|[败敗][笔筆]|\b(?:lecture|interview|tutorial|analysis|masterclass|open\s+lesson)\b"""
    private val hardLecture = Regex(lecturePattern, RegexOption.IGNORE_CASE)
    private val recommendation = Regex("""版本推[荐薦]|版本[挑拣選选]|最佳版本|唱片推[荐薦]""")
    private val recordingEvidence = Regex("""演奏实录|演奏實錄|现场[录錄]音|現場[录錄]音|完整[录錄]音|完整演奏|全[录錄]音|(?i:\b(?:live recording|recorded live|complete performance|concert recording)\b)""")
    private val subNumber = Regex("""(?i)^\s*[,，]?\s*(?:(?:no|nr|number)\.?\s*|/\s*)\d{1,3}(?!\d)""")
    private val markRange = Regex("""^\s*$sep\s*\d{1,4}(?![\p{L}\d])""")
    private val slashList = Regex("""^(?:\s*/\s*\d{1,4}){2,}(?!\d)""")
    private val markList = Regex("""^\s*(?:[,，、&/]|\band\b)\s*\d{1,4}(?![\p{L}\d])""")
    private val englishMovement = Regex("""(?i)(?<![\p{L}\d])(\d{1,2})(?:st|nd|rd|th)?\s*(?:mvt\.?|mov(?:ement)?\.?)(?!\p{L})""")
    private val englishMovementReversed = Regex("""(?i)(?<![\p{L}\d])(?:mvt\.?|mov(?:ement)?\.?)\s*(\d{1,2})(?![\p{L}\d])""")
    private val chineseMovement = Regex("""第\s*([1-9]\d?|[一二三四五六七八九十])\s*[乐樂]章""")
    private val romanMovement = Regex("""(?i)^\s*(VIII|VII|III|VI|IV|IX|II|V|X|I)(?:\s*[.、:：)–—-]|\s*$|\s+(?=(?:allegro|adagio|andante|largo|presto|vivace|lento)\b))""")
    private val trailingRomanMovement = Regex("""(?i)(?:[,，:：;；–—-]\s*|\s+)(VIII|VII|III|VI|IV|IX|II|V|X|I)\.(?:\s|$)""")
    private val romans = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")

    fun movementOrdinal(text: String): Int? =
        movementMarkers(text).firstOrNull()?.takeIf { it.first.first <= text.indexOfFirst { ch -> !ch.isWhitespace() } + 1 }?.second

    fun hasNonInitialMovement(text: String): Boolean =
        movementMarkers(text).any { it.second != 1 } ||
            trailingRomanMovement.findAll(text).any { !it.groupValues[1].equals("I", ignoreCase = true) }

    private fun movementMarkers(text: String): List<Pair<IntRange, Int>> = buildList {
        for (regex in listOf(englishMovement, englishMovementReversed, chineseMovement, romanMovement)) {
            for (m in regex.findAll(text)) {
                val marker = m.groupValues[1]
                val n = marker.toIntOrNull() ?: if (regex == romanMovement) {
                    romans.indexOf(marker.uppercase(java.util.Locale.ROOT)) + 1
                } else "一二三四五六七八九十".indexOf(marker) + 1
                if (n > 0) add(m.range to n)
            }
        }
    }.sortedBy { it.first.first }

    fun singleCatalogue(text: String): MatchResult? {
        val mark = TitleWorkResolver.catalogNumber.findAll(text).singleOrNull() ?: return null
        val tail = text.substring(mark.range.last + 1)
        // Avoid mistaking a list, range, or movement preceded by just a key letter for a work.
        if (markRange.containsMatchIn(tail) || slashList.containsMatchIn(tail) ||
            (markList.containsMatchIn(tail) && catalogueSuffix(text, mark).isBlank())
        ) return null
        return mark
    }

    fun catalogueSuffix(text: String, mark: MatchResult): String =
        subNumber.find(text.substring(mark.range.last + 1))?.value.orEmpty()

    fun isLecture(headings: String, scopedPart: String): Boolean {
        if (hardLecture.containsMatchIn(headings) || hardLecture.containsMatchIn(scopedPart)) return true
        if (!recommendation.containsMatchIn(headings)) return false
        return singleCatalogue(scopedPart) == null &&
            headings.lineSequence().none { singleCatalogue(it) != null } &&
            !recordingEvidence.containsMatchIn(headings) && !recordingEvidence.containsMatchIn(scopedPart)
    }

    fun printedRecordingDate(title: String): String? {
        val catalogue = TitleWorkResolver.catalogNumber.findAll(title).map { it.range }.toList()
        return date.findAll(title).filter { m ->
            catalogue.none { m.range.first <= it.last && m.range.last >= it.first } &&
                !notRecordingDate.containsMatchIn(title.substring(0, m.range.first)) &&
                !notRecordingAfter.containsMatchIn(title.substring(m.range.last + 1))
        }.map { it.value }.distinct().singleOrNull()
    }

    fun workExclusions(text: String): List<IntRange> =
        (date.findAll(text) + tempo.findAll(text)).map { it.range }.toList()
}
