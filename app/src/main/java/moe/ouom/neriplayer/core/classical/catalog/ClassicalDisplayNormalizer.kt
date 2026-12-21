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
    val composer: String? = null,
    val note: String? = null,
) {
    val isNormalized: Boolean get() = level != ClassicalDisplayLevel.ORIGINAL

    val listTitle: String
        get() = if (composer != null && !sameDisplayText(headline, composer)) "$composer · $headline" else headline

    fun secondaryLine(uploader: String? = null, includeCatalogue: Boolean = true): String {
        val parts = mutableListOf<String>()
        fun add(value: String?) {
            val candidate = value?.trim()?.takeIf(String::isNotBlank) ?: return
            val key = CatalogKeys.normalize(candidate)
            if (parts.none { CatalogKeys.normalize(it) == key }) parts += candidate
        }
        add(performer)
        if (includeCatalogue && catalogue != null && !sameDisplayText(listTitle, catalogue)) add(catalogue)
        add(recordingDate)
        note?.split(" · ")?.forEach(::add)
        if (performer == null || uploader == null || !sameDisplayText(performer, uploader.trim())) add(uploader)
        return parts.joinToString(" · ")
    }
}

private fun sameDisplayText(text: String, candidate: String): Boolean {
    val token = CatalogKeys.normalize(candidate)
    if (token.isBlank()) return false
    if (candidate.any { it in '\u3400'..'\u9fff' }) return CatalogKeys.normalize(text).contains(token)
    // Compare whole runs of printed words. An embedded "Bach" in "Bacharach" or an
    // "Op. 11" prefix of "Op. 111" does not count as the same field.
    val words = displayWords.findAll(text).map { CatalogKeys.normalize(it.value) }.toList()
    for (start in words.indices) {
        var joined = ""
        for (i in start until words.size) {
            joined += words[i]
            if (!token.startsWith(joined)) break
            if (joined == token) return true
        }
    }
    return false
}

private val displayWords = Regex("""[\p{L}\p{M}]+|\d+""")

/** Display-only projection. No lookups, identity changes, recording merges or synthesized credits. */
object ClassicalDisplayNormalizer {
    private val nonPerformanceKinds = setOf(ContentKind.LECTURE, ContentKind.NON_CLASSICAL)
    private val audioExtension = Regex("""(?i)\.(?:wav|m4a|flac|mp3|opus|ogg|aac|aiff|alac|wma)$""")
    private val placeholder = Regex("""(?i)(?:(?:cd|disc|track|part|分?p)\s*\d+|\d+|(?:rec|audio)\d[\d_-]*|视频|視頻|音频|音頻)""")
    private val anthology = Regex("""(?i)全集|合集|合[辑輯]|[选選]集|演奏集|\b(?:anthology|collection|complete recordings)\b""")
    private val wrappers = Regex("""【([^【】]+)】|\[([^\[\]]+)\]""")
    private val promotional = Regex("""(?:中[字文]|双语字幕|版本推[荐薦]|版本(?:挑[选選]|挑拣|[选選])|最佳版本|唱片推[荐薦]|高音质|高音質|无损|無損|高清|重[制製]|修复|修復)""")
    private val informative = Regex("""(?i)企鹅三星带花|企鵝三星帶花|历史录音|歷史錄音|纸带|紙帶|CD\s*自抓|神演|母带|母帶|转录|轉錄|首版""")
    private val leadNote = Regex("""(?i)^(纸带|紙帶|CD\s*自抓)(?=[\s:：·-])\s*[:：·-]?\s*""")
    private val hashSpace = Regex("""\s*#\s*(?=\d)""")
    private val historySpace = Regex("""(?<=[\dsyS])(?=历史录音|歷史錄音)""")
    private val spaces = Regex("""\s{2,}""")
    private val trailingLabel = Regex("""(?i)^\s*((?:tahra|pristine|arbiter|melodiya|testament|naxos|doremi|EMI|RCA|DG|DECca|HMV|Columbia|Urania|APR)(?:\s+CD\s*\d+)?)[.)）]?\s*$""")
    private val separator = Regex("""\s*(?:--+|——+|\s[–—-]\s|[|｜])\s*""")
    private val wrapPerf = Regex("""^(?:【([^】]+)】|\[([^\]]+)\])\s*(.+)$""")
    private val performerRole = Regex("""^(.+?)\s*(指[挥揮]|[弹彈]奏|演[奏唱])\s*(.+)$""")
    private val composerWords = "(?:Johann Sebastian Bach|J\\.?\\s*S\\.?\\s*Bach|Johannes Brahms|Ludwig van Beethoven|Wolfgang Amadeus Mozart|Franz Schubert|Robert Schumann|Frédéric Chopin|Frederic Chopin|Bach|Beethoven|Brahms|Mozart|Schubert|Schumann|Chopin|Haydn|Handel|Liszt|Wagner|Mahler|Debussy|Ravel|Tchaikovsky|Rachmaninov|Rachmaninoff|Sibelius|Vivaldi|巴赫|贝多芬|貝多芬|勃拉姆斯|布拉姆斯|莫扎特|莫札特|舒伯特|舒曼|肖邦|蕭邦|海顿|海頓|亨德尔|韓德爾|李斯特|瓦格纳|華格納|马勒|馬勒|德彪西|拉威尔|拉威爾|柴可夫斯基|拉赫玛尼诺夫|西贝柳斯|维瓦尔第)"
    private val separatedComposer = Regex("""(?i)^($composerWords)\s*[:：·]\s*(.+)$""")
    private val quotedWork = Regex("""(?i)^($composerWords)\s*[《〈]([^》〉]+)[》〉](?:\s*)$""")
    private val asciiComposer = Regex("""(?i)^($composerWords)\s+(?=\S)(.+)$""")
    private val chineseComposerPrefix = Regex("""^($composerWords)(?=\p{IsHan})(.+)$""")
    private val titleCue = Regex("""(?i)奏[鸣鳴]曲|交[响響]曲|弥撒|彌撒|安魂曲|[协協]奏曲|[四三五]重奏|小品|变奏曲|變奏曲|幻想曲|作品|[组組]曲|前奏曲|夜曲|赋格|賦格|室[内內][乐樂]|\b(?:sonata|sonate|symphony|concerto|quartet|trio|quintet|chamber works|requiem|mass|variations|fantasia|suite|prelude|nocturne|fugue|works)\b""")
    private val ensemble = Regex("""(?i)\b(?:quartet|orchestra|orchester|philharmonic|symphony orchestra|choir|ensemble)\b|[四三五]重奏|[乐樂][团團]|\b(?:NDR|NWDR|VSO|LSO)\b""")
    private val latinPerson = Regex("""(?:[\p{Lu}][\p{L}\p{M}’'\-]+|[\p{Lu}]\.)(?:\s+(?:(?:von|van|de|del|la|der)\s+)?[\p{Lu}][\p{L}\p{M}’'\-]*)+""")
    private val cjkCredit = Regex("""[\p{IsHan}]{2,}(?:[·・﹒.\-－][\p{IsHan}]{2,})+(?:/[A-Z]{2,8})?""")
    private val trailingParenthesis = Regex("""\s*[（(]([^()（）]+)[）)]\s*$""")
    private val embeddedBilingualCredit = Regex("""\s+([\p{IsHan}]{1,10}(?:[四三五]重奏|[乐樂][团團]))\s+((?:[\p{Lu}][\p{L}\p{M}’'\-]+\s+){1,6}(?:Quartet|Trio|Orchestra|Orchester|Ensemble))\s*(?:演[奏唱]|[录錄]音)""")
    private val catalogueListTail = Regex("""^(?:\s*[,，、]\s*\d{1,4}(?:-\d{1,2})?)(?=\s*(?:[,，、)）.]|$))""")
    private val opusSubnumber = Regex("""(?i)^\s*[,，]?\s*(?:(?:no|nr|number)\.?\s*|/\s*)(\d{1,3})(?!\d)""")
    private val endingMarks = Regex("""(?:\.{3,}|…+)\s*$""")

    fun normalize(
        rawTitle: String,
        recognition: RecordingRecognition? = null,
        parentTitle: String? = null,
    ): ClassicalDisplayFields = project(
        rawTitle,
        recognition?.takeIf {
            rawTitle == it.source.partTitle ||
                (it.source.partTitle.isBlank() && rawTitle == it.source.parentTitle)
        },
        parentTitle,
    )

    /** For a result just read for this exact SongItem; a cached CID title can differ in spelling. */
    internal fun normalizeMatchingSource(rawTitle: String, recognition: RecordingRecognition): ClassicalDisplayFields =
        project(rawTitle, recognition, recognition.source.parentTitle)

    private fun project(
        rawTitle: String,
        supplied: RecordingRecognition?,
        parentTitle: String?,
    ): ClassicalDisplayFields {
        val title = rawTitle.trim().replace(audioExtension, "").trimEnd().ifBlank { rawTitle }
        val original = ClassicalDisplayFields(
            headline = title,
            rawTitle = rawTitle,
            level = if (title != rawTitle) ClassicalDisplayLevel.TITLE else ClassicalDisplayLevel.ORIGINAL,
        )
        if (title.length > 4096 || placeholder.matches(title) || supplied?.kind in nonPerformanceKinds ||
            (supplied?.kind != ContentKind.PERFORMANCE &&
                ClassicalTitleText.isLecture(listOfNotNull(parentTitle, title).joinToString("\n"), title))
        ) return original

        val trusted = supplied?.takeIf { it.kind == ContentKind.PERFORMANCE }
        val recognizedPerformer = trusted?.performers?.asSequence()?.filterNot { it.creditOnly }
            ?.map { it.name.trim() }?.filter(String::isNotBlank)?.distinctBy(CatalogKeys::normalize)
            ?.toList()?.takeIf { it.isNotEmpty() }?.joinToString(", ")
        // An anthology is still one source title, even when the recognizer found individual works.
        if (anthology.containsMatchIn(title) || (trusted?.works?.size ?: 0) > 1) {
            val anthologyPerformer = if (anthology.containsMatchIn(title)) {
                latinPerson.findAll(title).lastOrNull { m ->
                    Regex("""^\s*(?:演奏)?\s*[选選]集""").containsMatchIn(title.substring(m.range.last + 1))
                }?.value
            } else null
            val performer = recognizedPerformer ?: anthologyPerformer
            return if (performer == null) original else original.copy(
                performer = performer,
                level = ClassicalDisplayLevel.CREDITED,
            )
        }

        val notes = mutableListOf<String>()
        fun addNote(text: String) {
            val value = text.trim().replace(hashSpace, " #").replace(historySpace, " ").trim()
            if (value.isNotBlank() && notes.none { sameDisplayText(it, value) }) notes += value
        }
        var display = wrappers.replace(title) { mark ->
            val label = mark.groups[1]?.value ?: mark.groupValues[2]
            when {
                promotional.matches(label.trim()) -> " "
                informative.containsMatchIn(label) -> { addNote(label); " " }
                else -> mark.value
            }
        }.trim()
        leadNote.find(display)?.let { mark ->
            addNote(mark.groupValues[1])
            display = display.substring(mark.range.last + 1)
        }

        val date = ClassicalTitleText.printedRecordingDateMatch(display)
        if (date != null) {
            val suffix = display.substring(date.range.last + 1)
            val label = trailingLabel.matchEntire(suffix)?.groupValues?.get(1)
            val prefix = display.substring(0, date.range.first).trimEnd()
            // Free-standing years inside a work name are not reason to cut the name in two.
            if (label != null || suffix.all { it.isWhitespace() || it in ")]）】" }) {
                if (label != null) addNote(label)
                display = cleanEdge(prefix.trimEnd('(', '（', '[', '【'))
            }
        }

        var performer: String? = null
        var composer: String? = null
        performerRole.matchEntire(display)?.let { match ->
            val rhs = match.groupValues[3]
            val lhs = match.groupValues[1].trim()
            if (parseComposer(rhs) != null && lhs.length <= 100 &&
                (looksLikePerformer(lhs) || lhs.matches(Regex("""[\p{IsHan}]{2,8}""")))
            ) {
                performer = "$lhs ${match.groupValues[2]}"
                display = rhs
            }
        }
        wrapPerf.matchEntire(display)?.let { mark ->
            val credit = mark.groups[1]?.value ?: mark.groupValues[2]
            val next = mark.groupValues[3]
            if ((parseComposer(next) != null || titleCue.containsMatchIn(next)) && looksLikePerformer(credit)) {
                performer = credit.trim()
                display = next
            }
        }
        val split = separator.split(display, limit = 2)
        if (split.size == 2) {
            val (left, right) = split.map(String::trim)
            if (looksLikePerformer(left) && parseComposer(right) != null) {
                performer = left
                display = right
            } else if (left.isNotBlank() && looksLikePerformer(right)) {
                performer = right.replace(endingMarks, "").trim()
                display = left
            }
        }
        embeddedBilingualCredit.find(display)?.let { mark ->
            if (parseComposer(display.substring(0, mark.range.first)) != null) {
                performer = "${mark.groupValues[1]} / ${mark.groupValues[2]}"
                display = display.substring(0, mark.range.first)
            }
        }
        trailingParenthesis.find(display)?.let { mark ->
            val credit = mark.groupValues[1].trim()
            val before = display.substring(0, mark.range.first)
            if (looksLikePerformer(credit) &&
                (ClassicalTitleText.singleCatalogue(before) != null || titleCue.containsMatchIn(before))
            ) {
                performer = performer ?: credit
                display = before
            }
        }
        parseComposer(display)?.let { (name, work) ->
            composer = name
            display = work
        }

        val printedCatalogue = detachCatalogue(display)
        val work = trusted?.works?.singleOrNull()
        val canonical = work?.takeUnless { it.id.startsWith("title:") || it.name.isBlank() }
        val canonicalCatalogue = canonical?.let { detachCatalogue(it.name) }
        var headline = cleanEdge(printedCatalogue.title)
        if (canonical != null) {
            val standard = canonicalCatalogue?.title.orEmpty().ifBlank { canonical.name }
            headline = parseComposer(standard)?.second ?: standard
            val recognizedComposer = trusted.composer?.name?.trim()?.takeIf(String::isNotBlank)
            if (recognizedComposer != null) {
                composer = recognizedComposer
                // The dictionary may spell the composer more fully than title-only detection.
                if (headline.startsWith(recognizedComposer, ignoreCase = true)) {
                    headline = cleanEdge(headline.drop(recognizedComposer.length)).ifBlank { headline }
                }
            }
        } else {
            composer = trusted?.composer?.name?.trim()?.takeIf(String::isNotBlank) ?: composer
        }

        val movement = display.takeIf { ClassicalTitleText.movementOrdinal(it) != null }
        val catalogue = printedCatalogue.code ?: canonicalCatalogue?.code
            ?: canonical?.catalogue?.takeIf(String::isNotBlank)
            ?: work?.catalogue?.takeIf {
                movement != null && trusted.source.partCatalogue.isNotBlank()
            }
        val finalPerformer = recognizedPerformer ?: performer
        val finalHeadline = headline.ifBlank { display.ifBlank { title } }
        return original.copy(
            composer = composer,
            headline = finalHeadline,
            catalogue = catalogue,
            performer = finalPerformer,
            recordingDate = date?.value,
            movementNote = movement,
            note = notes.takeIf { it.isNotEmpty() }?.joinToString(" · "),
            level = when {
                finalPerformer != null || date != null -> ClassicalDisplayLevel.CREDITED
                catalogue != null -> ClassicalDisplayLevel.CATALOGUED
                finalHeadline != rawTitle || composer != null || movement != null || notes.isNotEmpty() -> ClassicalDisplayLevel.TITLE
                else -> ClassicalDisplayLevel.ORIGINAL
            },
        )
    }

    private fun parseComposer(text: String): Pair<String, String>? {
        separatedComposer.matchEntire(text.trim())?.let { return it.groupValues[1] to unquote(it.groupValues[2]) }
        quotedWork.matchEntire(text.trim())?.let { return it.groupValues[1] to it.groupValues[2].trim() }
        for (rule in listOf(asciiComposer, chineseComposerPrefix)) {
            val match = rule.matchEntire(text.trim()) ?: continue
            val work = match.groupValues[2]
            if (titleCue.containsMatchIn(work) || ClassicalTitleText.singleCatalogue(work) != null) {
                return match.groupValues[1] to unquote(work)
            }
        }
        return null
    }

    private fun looksLikePerformer(text: String): Boolean {
        val trimmed = text.replace(endingMarks, "").trim()
        if (parseComposer(trimmed) != null || (titleCue.containsMatchIn(trimmed) &&
                !ensemble.containsMatchIn(trimmed))) return false
        return trimmed.length in 3..150 && (cjkCredit.matches(trimmed) ||
            latinPerson.matches(trimmed) ||
            (trimmed.any(Char::isUpperCase) && ensemble.containsMatchIn(trimmed)) ||
            trimmed.split(',', '/', '、').takeIf { it.size > 1 }?.all { credit ->
                val item = credit.trim()
                latinPerson.matches(item) || Regex("""[\p{Lu}][\p{L}\p{M}’'\-]{2,}""").matches(item) ||
                    cjkCredit.matches(item) || ensemble.containsMatchIn(item)
            } == true)
    }

    private data class CatalogueProjection(val title: String, val code: String?)

    private fun detachCatalogue(title: String): CatalogueProjection {
        val match = TitleWorkResolver.catalogNumber.findAll(title).singleOrNull()
            ?: return CatalogueProjection(title, null)
        val prefix = title.substring(0, match.range.first)
        val after = title.substring(match.range.last + 1)
        val tag = TitleWorkResolver.canonicalTag(match.groupValues[1])
        val label = when (tag) {
            "op" -> "Op."
            "bwv" -> "BWV"
            "k" -> "K."
            "d" -> "D."
            "woo" -> "WoO"
            "hob" -> "Hob."
            else -> match.groupValues[1].uppercase(java.util.Locale.ROOT)
        }
        val numbers = mutableListOf(match.groupValues[2])
        val sub = opusSubnumber.find(after)
        var end = sub?.value?.length ?: 0
        if (sub == null) {
            while (end < after.length) {
                val item = catalogueListTail.find(after.substring(end)) ?: break
                numbers += item.value.trim().trimStart(',', '，', '、').trim()
                end += item.value.length
            }
        }
        val code = "$label ${numbers.joinToString(", ")}" + (sub?.let { " No. ${it.groupValues[1]}" } ?: "")
        val remainder = after.substring(end)
        val wholeWrapper = prefix.trimEnd().lastOrNull() in listOf('(', '（') &&
            remainder.trimStart().firstOrNull() in listOf(')', '）')
        val barePrefix = if (wholeWrapper) prefix.trimEnd().dropLast(1) else prefix
        val bareRest = if (wholeWrapper) remainder.trimStart().drop(1) else remainder
        if (bareRest.trimStart().firstOrNull() in listOf('-', '–', '/', '~') &&
            bareRest.trimStart().drop(1).trimStart().firstOrNull()?.isDigit() == true
        ) return CatalogueProjection(title, null)
        val insideText = cleanEdge(barePrefix) + " " + cleanEdge(bareRest)
        return CatalogueProjection(cleanEdge(insideText), code)
    }

    private fun cleanEdge(text: String): String =
        text.trim { it.isWhitespace() || it in "，,|｜:：·–—-" }.replace(spaces, " ")

    private fun unquote(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.startsWith('《') && trimmed.endsWith('》')) trimmed.substring(1, trimmed.length - 1) else trimmed
    }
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

    fun printedRecordingDate(title: String): String? = printedRecordingDateMatch(title)?.value

    fun printedRecordingDateMatch(title: String): MatchResult? {
        val catalogue = TitleWorkResolver.catalogNumber.findAll(title).map { it.range }.toList()
        return date.findAll(title).filter { m ->
            catalogue.none { m.range.first <= it.last && m.range.last >= it.first } &&
                !notRecordingDate.containsMatchIn(title.substring(0, m.range.first)) &&
                !notRecordingAfter.containsMatchIn(title.substring(m.range.last + 1))
        }.distinctBy { it.value }.singleOrNull()
    }

    fun workExclusions(text: String): List<IntRange> =
        (date.findAll(text) + tempo.findAll(text)).map { it.range }.toList()
}
