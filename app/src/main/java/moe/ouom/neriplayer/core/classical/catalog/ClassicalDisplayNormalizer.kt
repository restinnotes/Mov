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
    /** Applies the optional display language without changing recognition or the source record. */
    fun localized(fields: ClassicalDisplayFields, language: ClassicalMetadataLanguage): ClassicalDisplayFields =
        ClassicalMetadataTranslation.apply(fields, language)

    private val nonPerformanceKinds = setOf(ContentKind.LECTURE, ContentKind.NON_CLASSICAL)
    private val audioExtension = Regex("""(?i)\.(?:wav|m4a|flac|mp3|opus|ogg|aac|aiff|alac|wma)$""")
    private val placeholder = Regex("""(?i)(?:(?:cd|disc|track|part|分?p)\s*\d+|\d+|(?:rec|audio)\d[\d_-]*|视频|視頻|音频|音頻)""")
    private val anthology = Regex("""(?i)全集|合集|合[辑輯]|[选選]集|演奏集|\b(?:anthology|collection|complete recordings)\b""")
    private val wrappers = Regex("""【([^【】]+)】|\[([^\[\]]+)\]""")
    // Only known junk is discarded; unfamiliar labels are published source evidence.
    private val promotional = Regex(
        """(?i)搬运|搬運|搬[运運]自.*|转载|轉載|自制|自製|音[频頻]|高音[质質]|[无無][损損]|高[清]|中[字文]|[双雙][语語]字幕|待重[制製]|整[轨軌]|爆演|神演|珍[贵貴]录音|珍[贵貴]錄音|珍[稀惜][录錄]音|mqms|版本推[荐薦]|版本(?:挑[选選]|挑拣|[选選])|最佳版本|唱片推[荐薦]|曲[谱譜]同步|乐[谱譜]同步|樂譜同步|[带帶][谱譜]"""
    )
    private val informativeLabel = Regex("""(?i)企鹅三星带花|企鵝三星帶花|历史录音|歷史錄音|纸带|紙帶|CD\s*自抓|母带|母帶|转录|轉錄|首版""")
    private val essentialTitleNote = Regex(
        """(?i)[\p{IsHan}]{0,12}(?:重奏版|管弦[乐樂]版|[改編编]版|改[编編]版|布改)|\b(?:arr\.|arranged by|transcr(?:ibed by|\.)|version for)\s*[^,，;；|（）()]*|\b\d{1,2}(?:st|nd|rd|th)\s+(?:mvt\.?|movement)(?!\p{L})|[（(][上下中][）)]|第[一二三四五六七八九十\d]+[乐樂]章"""
    )
    private val performanceNote = Regex(
        """(?i)纸带|紙帶|黑[胶膠]|[现現][场場](?:[录錄]音)?|[实實][况況]|[广廣]播[录錄]音|\blive\b|\bbroadcast\b"""
    )
    private val reissueDetail = Regex(
        """(?i)[(（][^()（）]*(?:remaster|reissue|重[制製]|再版)[^()（）]*[)）]|\b(?:remastered|reissued)\s+(?:in\s+)?(?:19|20)\d{2}"""
    )
    private val leadNote = Regex("""(?i)^(纸带|紙帶|CD\s*自抓)(?=[\s:：·-])\s*[:：·-]?\s*""")
    private val hashSpace = Regex("""\s*#\s*(?=\d)""")
    private val historySpace = Regex("""(?<=[\dsyS])(?=历史录音|歷史錄音)""")
    private val spaces = Regex("""\s{2,}""")
    private val recordingIntroducer = Regex("""(?i)(?:\s|[(（·])(?:rec(?:orded)?\.?|录音|錄音)\s*(?:[：:·]\s*)?$""")
    private val trailingLabel = Regex("""(?i)^\s*((?:tahra|pristine|arbiter|melodiya|testament|naxos|doremi|EMI|RCA|DG|DECca|HMV|Columbia|Urania|APR)(?:\s+CD\s*\d+)?)[.)）]?\s*$""")
    private val separator = Regex("""\s*(?:--+|——+|\s[–—-]\s|[|｜])\s*""")
    private val bareTrackOrdinal = Regex("""(?i)^(?:\d{1,3}\.?|[IVX]{1,5}\.?|(?:CD|Disc|Track|Part|P)\s*\d{1,3})$""")
    private val wrapPerf = Regex("""^(?:【([^】]+)】|\[([^\]]+)\])\s*(.+)$""")
    private val performerRole = Regex("""^(.+?)\s*(指[挥揮]|[弹彈]奏|演[奏唱])\s*(.+)$""")
    private val composerWords = "(?:Johann Sebastian Bach|J\\.?\\s*S\\.?\\s*Bach|Johannes Brahms|Ludwig van Beethoven|Wolfgang Amadeus Mozart|Franz Schubert|Robert Schumann|Frédéric Chopin|Frederic Chopin|Percy Grainger|Anton Bruckner|Antonín Dvořák|Antonin Dvorak|Edvard Grieg|Sergei Prokofiev|Dmitri Shostakovich|Felix Mendelssohn|Alexander Scriabin|Igor Stravinsky|Béla Bartók|Bela Bartok|Camille Saint-Saëns|Gabriel Fauré|Edward Elgar|Giuseppe Verdi|Giacomo Puccini|Gioachino Rossini|Bach|Beethoven|Brahms|Mozart|Schubert|Schumann|Chopin|Haydn|Handel|Liszt|Wagner|Mahler|Debussy|Ravel|Tchaikovsky|Rachmaninov|Rachmaninoff|Sibelius|Vivaldi|Bruckner|Dvořák|Dvorak|Grieg|Prokofiev|Shostakovich|Mendelssohn|Scriabin|Stravinsky|Bartók|Bartok|Grainger|巴赫|贝多芬|貝多芬|勃拉姆斯|布拉姆斯|莫扎特|莫札特|舒伯特|舒曼|肖邦|蕭邦|海顿|海頓|亨德尔|韓德爾|李斯特|瓦格纳|華格納|马勒|馬勒|德彪西|拉威尔|拉威爾|柴可夫斯基|拉赫玛尼诺夫|西贝柳斯|维瓦尔第|布鲁克纳|德沃夏克|格里格|普罗科菲耶夫|肖斯塔科维奇|门德尔松|斯克里亚宾|斯特拉文斯基|巴托克|帕西·格兰杰|珀西·格兰杰|格兰杰)"
    private val separatedComposer = Regex("""(?i)^($composerWords)\s*[:：·｜|]\s*(.+)$""")
    private val colonMovementTail = Regex("""(?i)(?:,\s*(?:Pt|Part)\.?\s*\d+\s*)?:\s*((?:(?:No|Nr)\.?\s*\d+|(?:VIII|VII|III|VI|IV|IX|II|V|X|I)\.\s*|\d{1,3}\.\s*|Variation\s+\d+|Var\.?\s*\d+|Part\s+\d+|Act\s+\d+|Scene\s+\d+|(?:Aria|Recit(?:ative|ativo)?|Chorus|Chorale|Finale|Allegro|Adagio|Andante|Largo|Presto|Vivace|Scherzo|Menuetto|Minuet|Lento|Moderato|Poco|Maestoso)\b).+)$""")
    private val quotedWork = Regex("""(?i)^($composerWords)\s*[《〈]([^》〉]+)[》〉](?:\s*)$""")
    private val asciiComposer = Regex("""(?i)^($composerWords)\s+(?=\S)(.+)$""")
    private val chineseComposerPrefix = Regex("""^($composerWords)(?=\p{IsHan})(.+)$""")
    private val titleCue = Regex("""(?i)奏[鸣鳴]曲|交[响響]曲|弥撒|彌撒|安魂曲|[协協]奏曲|[四三五]重奏|小品|变奏曲|變奏曲|幻想曲|作品|[组組]曲|前奏曲|夜曲|赋格|賦格|室[内內][乐樂]|\b(?:sonata|sonate|symphony|concerto|quartet|trio|quintet|chamber works|requiem|mass|variations|fantasia|suite|prelude|nocturne|fugue|works)\b""")
    private val ensemble = Regex("""(?i)\b(?:quartet|orchestra|orchester|philharmonic|symphony orchestra|choir|ensemble)\b|[四三五]重奏|[乐樂][团團]|\b(?:NDR|NWDR|VSO|LSO)\b""")
    private val latinPerson = Regex("""(?:[\p{Lu}][\p{L}\p{M}’'\-]+|[\p{Lu}]\.)(?:\s+(?:(?:von|van|de|del|la|der)\s+)?[\p{Lu}][\p{L}\p{M}’'\-]*)+""")
    private val cjkCredit = Regex("""[\p{IsHan}]{2,}(?:[·・﹒.\-－][\p{IsHan}]{2,})+(?:/[A-Z]{2,8})?""")
    private val trailingParenthesis = Regex("""\s*[（(]([^()（）]+)[）)]\s*$""")
    private val surname = Regex("""[\p{Lu}][\p{L}\p{M}’'\-]{2,}""")
    private val nonNameParenthesis = Regex(
        """(?i)live|mono|stereo|remaster(?:ed)?|reissue|recording|broadcast|original|complete|excerpt|(?:[A-Z]-)?dur|moll|major|minor|piano|violin|organ|originalfassung|finale|allegro|adagio|andante|presto|vivace|lento|largo|moderato|sostenuto|sonata|sonate|aria|transcription|pathétique|pathetique|appassionata|waldstein|hammerklavier|tempest|moonlight|aurora|pastoral|elegy"""
    )
    private val embeddedBilingualCredit = Regex("""\s+([\p{IsHan}]{1,10}(?:[四三五]重奏|[乐樂][团團]))\s+((?:[\p{Lu}][\p{L}\p{M}’'\-]+\s+){1,6}(?:Quartet|Trio|Orchestra|Orchester|Ensemble))\s*(?:演[奏唱]|[录錄]音)""")
    private val catalogueListTail = Regex("""^(?:\s*[,，、]\s*\d{1,4}(?:-\d{1,2})?)(?=\s*(?:[,，、)）.]|$))""")
    private val endingMarks = Regex("""(?:\.{3,}|…+)\s*$""")

    internal fun isPlaceholderTitle(title: String): Boolean = placeholder.matches(title)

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

    private fun cleanWrapper(mark: MatchResult): String {
        val label = mark.groups[1]?.value ?: mark.groupValues[2]
        val segments = label.split('/')
        val retained = segments.filterNot { promotional.matches(it.trim()) }
        return when {
            retained.isEmpty() -> " "
            retained.size == segments.size -> mark.value
            else -> mark.value.take(1) + retained.joinToString("/") + mark.value.takeLast(1)
        }
    }

    private fun project(
        rawTitle: String,
        supplied: RecordingRecognition?,
        parentTitle: String?,
    ): ClassicalDisplayFields {
        val title = rawTitle.trim().replace(audioExtension, "").trimEnd().ifBlank { rawTitle }
        val cleanedTitle = if (title.length <= 4096) wrappers.replace(title, ::cleanWrapper).trim().ifBlank { title } else title
        val original = ClassicalDisplayFields(
            headline = cleanedTitle,
            rawTitle = rawTitle,
            level = if (cleanedTitle != rawTitle) ClassicalDisplayLevel.TITLE else ClassicalDisplayLevel.ORIGINAL,
        )
        if (title.length > 4096 || placeholder.matches(title) || supplied?.kind in nonPerformanceKinds ||
            (supplied?.kind != ContentKind.PERFORMANCE &&
                ClassicalTitleText.isLecture(listOfNotNull(parentTitle, title).joinToString("\n"), title))
        ) return original

        val trusted = supplied?.takeIf { it.kind == ContentKind.PERFORMANCE }
        val recognizedPerformer = trusted?.performers?.asSequence()?.filterNot { it.creditOnly }
            ?.map { it.name.trim() }?.filter(String::isNotBlank)?.distinctBy(CatalogKeys::normalize)
            ?.toList()?.takeIf { it.isNotEmpty() }?.joinToString(", ")
        val notes = mutableListOf<String>()
        fun addNote(text: String) {
            val value = text.trim().replace(hashSpace, " #").replace(historySpace, " ").trim()
            if (value.isNotBlank() && notes.none { sameDisplayText(it, value) }) notes += value
        }
        var display = cleanedTitle
        // A date may describe an anthology without claiming a particular track or take.
        // Leave the source title intact rather than replacing it with one dictionary work.
        if (anthology.containsMatchIn(title) || (trusted?.works?.size ?: 0) > 1) {
            val anthologyPerformer = if (anthology.containsMatchIn(title)) {
                latinPerson.findAll(title).lastOrNull { m ->
                    Regex("""^\s*(?:演奏)?\s*[选選]集""").containsMatchIn(title.substring(m.range.last + 1))
                }?.value
            } else null
            val performer = recognizedPerformer ?: anthologyPerformer
            val date = ClassicalTitleText.printedRecordingDate(display)
            return original.copy(
                headline = display.ifBlank { title },
                performer = performer?.takeUnless { CatalogKeys.normalize(it) == CatalogKeys.normalize(display) },
                recordingDate = date,
                level = if (performer != null || date != null) ClassicalDisplayLevel.CREDITED else original.level,
            )
        }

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
                display = cleanEdge(recordingIntroducer.replace(prefix.trimEnd('(', '（', '[', '【').trimEnd(), ""))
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
        display = wrappers.replace(display) { mark ->
            addNote(mark.value.takeUnless { informativeLabel.containsMatchIn(it) } ?:
                (mark.groups[1]?.value ?: mark.groupValues[2]))
            " "
        }.trim().ifBlank { display }
        val hasParent = !parentTitle.isNullOrBlank() || !trusted?.source?.parentTitle.isNullOrBlank()
        val split = separator.split(display, limit = 2)
        if (split.size == 2) {
            val (left, right) = split.map(String::trim)
            val leftIsKnownComposer =
                trusted?.composer?.name?.let { sameDisplayText(left, it) } == true ||
                    Regex("""(?i)^$composerWords$""").matches(left)
            if (leftIsKnownComposer && right.isNotBlank()) {
                composer = left
                display = right
            } else if (looksLikePerformer(left) &&
                (parseComposer(right) != null || hasParent && numberedSongCycleTrack.matches(right))
            ) {
                performer = left
                display = right
            } else if (left.isNotBlank() && !bareTrackOrdinal.matches(left) && looksLikePerformer(right)) {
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
        var specificPartCredit: String? = null
        trailingParenthesis.find(display)?.let { mark ->
            val credit = mark.groupValues[1].trim()
            val before = display.substring(0, mark.range.first)
            val inWorkTitle = ClassicalTitleText.singleCatalogue(before) != null || titleCue.containsMatchIn(before)
            // A title such as BWV980 (...Katsaris) prints a credit, not a stable person ID.
            // Keep the exact surname without guessing a forename or using the uploader.
            if (inWorkTitle && (looksLikePerformer(credit) ||
                    surname.matches(credit) && !nonNameParenthesis.matches(credit) &&
                    (ClassicalTitleText.singleCatalogue(before) != null || before.contains(Regex("""(?i)\bno\.?\s*\d"""))))) {
                specificPartCredit = credit
                display = before
            }
        }
        parseComposer(display)?.let { (name, work) ->
            composer = name
            display = work
        }

        val printedMovementTail = colonMovementTail.find(display)?.groupValues?.get(1)?.trim()?.takeIf(String::isNotBlank)
        val printedCatalogue = detachCatalogue(display)
        val leadingPiece = leadingPieceOrdinal.matchEntire(display.trim())
        val work = trusted?.works?.singleOrNull()
        val canonical = work?.takeUnless {
            it.id.startsWith("title:") || it.name.isBlank() ||
                TitleWorkResolver.isGenericSongSet(it.name) && printedCatalogue.code?.contains(" No. ") == true
        }
        val canonicalCatalogue = canonical?.let { detachCatalogue(it.name) }
        val canonicalCode = canonicalCatalogue?.code ?: canonical?.catalogue?.takeIf(String::isNotBlank)
        val canonicalHasChild = canonicalCode?.contains(Regex("""(?i)\b(?:no|nr)\.?\s*\d""")) == true ||
            canonical?.name?.contains(Regex("""(?i)\b(?:no|nr)\.?\s*\d""")) == true
        var headline = cleanEdge(printedCatalogue.title)
        var resolvedCatalogue = printedCatalogue.code ?: canonicalCode
            ?: work?.catalogue?.takeIf {
                ClassicalTitleText.movementOrdinal(display) != null && trusted.source.partCatalogue.isNotBlank()
            }
        if (canonical != null) {
            val standard = canonicalCatalogue?.title.orEmpty().ifBlank { canonical.name }
            var standardTitle = parseComposer(standard)?.second ?: standard
            val recognizedComposer = trusted.composer?.name?.trim()?.takeIf(String::isNotBlank)
            if (recognizedComposer != null) {
                composer = recognizedComposer
                // The dictionary may spell the composer more fully than title-only detection.
                if (standardTitle.startsWith(recognizedComposer, ignoreCase = true)) {
                    standardTitle = cleanEdge(standardTitle.drop(recognizedComposer.length)).ifBlank { standardTitle }
                }
            }
            // Preserve individual piece titles inside a multi-piece opus set (e.g. Brahms Op. 116-119:
            // "No. 2, Intermezzo in E Minor", "Four Piano Pieces, Op. 119 No. 1, Intermezzo in B Minor",
            // or song-cycle tracks like "Schwanengesang, D. 957 - 1. Liebesbotschaft").
            val trailingChildTitle = printedCatalogue.trailingSubtitle?.takeIf { sub ->
                !canonicalHasChild &&
                    !sameDisplayText(standardTitle, sub) &&
                    (printedCatalogue.code?.contains(" No. ") == true || numberedSongCycleTrack.matches(sub))
            }
            val leadingChildNumber = leadingPiece?.groupValues?.get(1)
            val leadingChildTitle = leadingPiece?.groupValues?.get(2)?.let(::cleanEdge)?.takeIf(String::isNotBlank)
            val numberedTrack = if (trailingChildTitle == null && leadingChildNumber == null &&
                !canonicalHasChild && hasParent
            ) {
                numberedSongCycleTrack.matchEntire(display.trim())?.value?.let(::cleanEdge)?.takeIf { track ->
                    val stripped = track.replaceFirst(Regex("""^\d{1,3}\.\s+"""), "").trim()
                    stripped.any(Char::isLetter) &&
                        !sameDisplayText(standardTitle, stripped) &&
                        !sameDisplayText(stripped, standardTitle)
                }
            } else null
            if (trailingChildTitle != null) {
                headline = trailingChildTitle
            } else if (leadingChildNumber != null && !canonicalHasChild) {
                if (resolvedCatalogue != null && !resolvedCatalogue.contains(Regex("""(?i)\b(?:no|nr)\.?\s*\d"""))) {
                    resolvedCatalogue = "$resolvedCatalogue No. $leadingChildNumber"
                }
                headline = leadingChildTitle?.takeUnless { sameDisplayText(standardTitle, it) } ?: standardTitle
            } else if (numberedTrack != null) {
                headline = numberedTrack
            } else if (printedMovementTail != null && !sameDisplayText(standardTitle, printedMovementTail)) {
                headline = "$standardTitle · $printedMovementTail"
            } else {
                headline = standardTitle
            }
        } else {
            composer = trusted?.composer?.name?.trim()?.takeIf(String::isNotBlank) ?: composer
            if (leadingPiece != null && resolvedCatalogue == null) {
                val basePartCat = trusted?.source?.partCatalogue?.trim()?.takeIf(String::isNotBlank)
                val childNum = leadingPiece.groupValues[1]
                val childTitle = cleanEdge(leadingPiece.groupValues[2])
                if (basePartCat != null && childTitle.isNotBlank()) {
                    resolvedCatalogue = if (basePartCat.contains(Regex("""(?i)\b(?:no|nr)\.?\s*\d"""))) basePartCat
                    else "$basePartCat No. $childNum"
                    headline = childTitle
                }
            }
        }

        val movement = display.takeIf { ClassicalTitleText.movementOrdinal(it) != null }
        val catalogue = resolvedCatalogue
        if (canonical != null) {
            for (mark in essentialTitleNote.findAll(display)) {
                val qualifier = mark.value.trim()
                if (!sameDisplayText(headline, qualifier)) headline = "$headline $qualifier"
            }
            // Musical qualifiers and recording media survive canonical-name replacement.
            performanceNote.findAll(title).map { it.value }.filterNot { sameDisplayText(headline, it) }.forEach(::addNote)
            reissueDetail.findAll(title).map { it.value }.forEach(::addNote)
            ClassicalTitleText.compositionDates(title).forEach(::addNote)
        }
        val contextualCredit = recognizedPerformer ?: performer
        val role = performer?.substringAfterLast(' ')?.takeIf { it in setOf("指挥", "指揮", "弹奏", "彈奏", "演奏", "演唱") }
        if (role != null && recognizedPerformer != null && !recognizedPerformer.endsWith(role)) addNote(role)
        val finalPerformer = when {
            specificPartCredit == null -> contextualCredit
            contextualCredit.isNullOrBlank() -> specificPartCredit
            sameDisplayText(contextualCredit, specificPartCredit.orEmpty()) ||
                sameInitialSurname(contextualCredit, specificPartCredit.orEmpty()) -> contextualCredit
            else -> "$contextualCredit, $specificPartCredit"
        }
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

    private fun sameInitialSurname(fullCredit: String, printed: String): Boolean {
        val initial = Regex("""^(\p{Lu})\.\s+(\p{Lu}[\p{L}\p{M}'’\-]+)$""").matchEntire(printed) ?: return false
        return fullCredit.split(", ").any { name ->
            name.startsWith(initial.groupValues[1], ignoreCase = true) && sameDisplayText(name, initial.groupValues[2])
        }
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

    private val leadingPieceOrdinal = Regex("""(?i)^(?:no|nr)\.?\s*(\d{1,3})\s*[,，.:：·–—-]\s*(.+)$""")
    private val numberedSongCycleTrack = Regex("""^\d{1,3}\.\s+\S.*$""")

    private data class CatalogueProjection(
        val title: String,
        val code: String?,
        val trailingSubtitle: String? = null,
    )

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
        val sub = TitleWorkResolver.catalogueChild(title, match)
        var end = sub?.length ?: 0
        if (sub == null) {
            while (end < after.length) {
                val item = catalogueListTail.find(after.substring(end)) ?: break
                numbers += item.value.trim().trimStart(',', '，', '、').trim()
                end += item.value.length
            }
        }
        val code = "$label ${numbers.joinToString(", ")}" + (sub?.let { " No. ${it.number}" } ?: "")
        val remainder = after.substring(end)
        val wholeWrapper = prefix.trimEnd().lastOrNull() in listOf('(', '（') &&
            remainder.trimStart().firstOrNull() in listOf(')', '）')
        val barePrefix = if (wholeWrapper) prefix.trimEnd().dropLast(1) else prefix
        val bareRest = if (wholeWrapper) remainder.trimStart().drop(1) else remainder
        // "D. 957 - 1. Liebesbotschaft" has a numbered track after the catalogue, not a range.
        val rest = bareRest.trimStart()
        val afterSeparator = rest.drop(1).trimStart()
        if (rest.firstOrNull() in listOf('-', '–', '/', '~') &&
            afterSeparator.firstOrNull()?.isDigit() == true &&
            !(rest.first() in "-–" && numberedSongCycleTrack.matches(afterSeparator) && afterSeparator.any(Char::isLetter))
        ) return CatalogueProjection(title, null)
        val cleanedPrefix = cleanEdge(barePrefix)
        val cleanedRest = cleanEdge(bareRest)
        val insideText = "$cleanedPrefix $cleanedRest"
        val trailingSub = cleanedRest.takeIf {
            cleanedPrefix.isNotBlank() && it.isNotBlank() &&
                it.first() !in listOf('"', '\'', '“', '‘', '(', '（', '[', '【') &&
                !essentialTitleNote.matches(it) &&
                it.any(Char::isLetter)
        }
        return CatalogueProjection(cleanEdge(insideText), code, trailingSub)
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
    private const val monthNumber = "(?:0?[1-9]|1[0-2])"
    private const val dayNumber = "(?:0?[1-9]|[12][0-9]|3[01])"
    private val date = Regex(
        """(?i)(?<![\p{L}\d])(?:$month\.?\s+$dayNumber,?\s+$year|$dayNumber\s+$month\.?\s+$year)(?!\d)|(?<![\d.])$year(?:\s*[(（]\s*$year\s*\?\s*[)）]|\s*[,，]\s*$year|\s*$sep\s*(?:$year|\d{2})(?![\d.])|[./-]$monthNumber(?:[./-]$dayNumber(?:\s*$sep\s*$dayNumber)?(?:\s*/\s*$monthNumber[./]$dayNumber)?)?|年(?:${monthNumber}月(?:${dayNumber}日)?)?|\?)?(?![\da-z]|[./]\d)""",
    )
    private val yearToken = Regex(year)
    private val plainYearOrRange = Regex("""$year(?:\s*$sep\s*(?:$year|\d{2}))?""")
    private val plainRange = Regex("""($year)\s*$sep\s*($year|\d{2})""")
    private val catalogueContextEnd = Regex("""(?i)^\s*(?:\(?\s*(?:no|nr|number)\.?\s*\d{1,3}\s*\)?|[-/,，]\s*\d{1,3})?\s*[(（]\s*$""")
    // Only used to decide whether an unqualified year attached to a catalogue number
    // could even be a composition date. A Cortot Chopin Op.28 (1955) is a counterexample
    // to treating all parenthesized years as composition dates.
    private val compositionEraEnd = listOf(
        Regex("""(?i)\bchopin\b|肖邦|蕭邦""") to 1849,
        Regex("""(?i)\bbeethoven\b|贝多芬|貝多芬""") to 1827,
        Regex("""(?i)\bmozart\b|莫扎特|莫札特""") to 1791,
        Regex("""(?i)\bschubert\b|舒伯特""") to 1828,
        Regex("""(?i)\bschumann\b|舒曼""") to 1856,
        Regex("""(?i)\bbrahms\b|勃拉姆斯""") to 1897,
        Regex("""(?i)\bbach\b|巴赫""") to 1750,
        Regex("""(?i)\bhandel\b|亨德[尔爾]""") to 1759,
        Regex("""(?i)\bhaydn\b|海[顿頓]""") to 1809,
        Regex("""(?i)\bscriabin\b|斯克里[亚亞雅]宾|斯克里[亚亞雅]賓""") to 1915,
        Regex("""(?i)\bdebussy\b|德彪西""") to 1918,
        Regex("""(?i)\bravel\b|拉威[尔爾]""") to 1937,
        Regex("""(?i)\bprokofiev\b|普罗科菲耶夫|普羅科菲耶夫""") to 1953,
        Regex("""(?i)\bshostakovich\b|肖斯塔科维奇|蕭斯塔科維奇""") to 1975,
    )
    private val notRecordingDate = Regex("""(?i)(?:出版|发行|發行|上传|上傳|再版|重[制製]|[创創]作|作曲|remaster(?:ed)?|released?|reissue(?:d)?|published|written|composed|uploaded)(?:\s+(?:in|on))?\s*[:：(（\[]?\s*$""")
    private val notRecordingAfter = Regex("""(?i)^\s*(?:[)）\]]\s*)?(?:版(?:本)?|发行|發行|出版|再版|重[制製]|remaster|reissue|release)""")
    private val tempo = Regex("""(?i)(?<![\p{L}\d])(?:un\s+poco(?:\s+(?:sostenuto|allegro|adagio|andante|lento|presto|mosso|pi[uù]))?|poco\s+(?:a\s+poco|allegro|adagio|andante|mosso|pi[uù])|(?:molto|assai|quasi)\s+(?:allegro|adagio|andante|largo|presto|vivace|lento)|(?:allegro|adagio|andante|largo|presto|vivace|lento)\s+(?:non\s+troppo|con\s+brio|ma\s+non\s+troppo|assai|molto))(?!\p{L})""")
    private const val lecturePattern = """分析|讲解|講解|讲座|講座|大师课|大師課|聆[听聽]指南|导赏|導賞|赏析|賞析|乐评|樂評|主[导導][动動][机機]|[访訪][谈談]|采[访訪]|教[学學]|[败敗][笔筆]|\b(?:lecture|interview|tutorial|analysis|masterclass|open\s+lesson)\b"""
    private val review = Regex("""教[程學学]|(?:中字|熟肉).{0,80}[乐樂]章\s*[|｜]\s*Richard Atkinson\b|[谈談][论論]|[详詳]解|作品[里裡].{0,8}和弦|解[读讀]|[讲講]授|解析|解密|[讲講]堂|[课課]程|教你|解[释釋][：: ]*为什[么麼]|[数數一二三四五六七八九十\d]+[讲講](?![话話])|版本.{0,5}[盘盤][点點]|[录錄]音[盘盤][点點]|[纪紀][录錄]片|[说說]明[会會]|\b(?:speech by|introduces|documentary)\b""", RegexOption.IGNORE_CASE)
    private val independentRecording = Regex("""演奏全部[录錄]像|母版唱片|[独獨]立[录錄]音""", RegexOption.IGNORE_CASE)
    private val mixedProgram = Regex("""[录錄]音集|[录錄]音合集|附[带帶]?[讲講]解|[并並]演奏|[现現][场場][录錄]影|[录錄]音[与與和][访訪][谈談]""", RegexOption.IGNORE_CASE)
    private val performancePart = Regex("""全曲演示|全曲演奏|^[^：:\n]{1,32}[：:].+|(?:18|19|20)\d{2}\s*/\s*\p{L}|交[响響]|[协協]奏|奏[鸣鳴]曲""", RegexOption.IGNORE_CASE)
    private val spokenPart = Regex("""^\s*(?:on\s+|speech\b|[讲講][话話]|[访訪][谈談])|^.{1,8}[谈談].{2,}""", RegexOption.IGNORE_CASE)
    private val versionPart = Regex("""\b(?:18|19|20)\d{2}\s*版""", RegexOption.IGNORE_CASE)
    private val catalogueVolume = Regex("""(?:全集|全[录錄]音).{0,50}\b(?:BWV|KV?|D|Hob)\.?\s*\d+\s*[-–~]\s*\d+""", RegexOption.IGNORE_CASE)
    private val hardLecture = Regex(lecturePattern, RegexOption.IGNORE_CASE)
    private val recommendation = Regex("""版本推[荐薦]|版本[挑拣選选]|最佳版本|唱片推[荐薦]""")
    private val recordingEvidence = Regex("""演奏实录|演奏實錄|现场[录錄]音|現場[录錄]音|完整[录錄]音|完整演奏|全[录錄]音|(?i:\b(?:live recording|recorded live|complete performance|concert recording)\b)""")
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
        val suffix = catalogueSuffix(text, mark)
        if (suffix.isBlank() && (markRange.containsMatchIn(tail) || slashList.containsMatchIn(tail) ||
                markList.containsMatchIn(tail))) return null
        return mark
    }

    fun catalogueSuffix(text: String, mark: MatchResult): String =
        TitleWorkResolver.catalogueChild(text, mark)?.let {
            text.substring(mark.range.last + 1, mark.range.last + 1 + it.length)
        }.orEmpty()

    fun isLecture(headings: String, scopedPart: String): Boolean {
        // In a mixed box set, the part needs independent evidence of a performance.
        if (hardLecture.containsMatchIn(scopedPart) || review.containsMatchIn(scopedPart)) return true
        if (independentRecording.containsMatchIn(scopedPart)) return false
        if (hardLecture.containsMatchIn(headings) || review.containsMatchIn(headings)) {
            return !mixedProgram.containsMatchIn(headings) || spokenPart.containsMatchIn(scopedPart) ||
                !(performancePart.containsMatchIn(scopedPart) || singleCatalogue(scopedPart) != null)
        }
        if (!recommendation.containsMatchIn(headings)) return false
        if (versionPart.containsMatchIn(scopedPart) || catalogueVolume.containsMatchIn(scopedPart)) return false
        return singleCatalogue(scopedPart) == null &&
            headings.lineSequence().none { singleCatalogue(it) != null } &&
            !recordingEvidence.containsMatchIn(headings) && !recordingEvidence.containsMatchIn(scopedPart)
    }

    fun printedRecordingDate(title: String): String? = printedRecordingDateMatch(title)?.value

    fun printedRecordingDateMatch(title: String): MatchResult? {
        val catalogue = TitleWorkResolver.catalogNumber.findAll(title).map { it.range }.toList()
        return date.findAll(title).filter { m ->
            catalogue.none { m.range.first <= it.last && m.range.last >= it.first } &&
                !isCompositionDate(title, m, catalogue) &&
                !isLifetime(m) &&
                yearToken.findAll(m.value).all { it.value.toInt() >= 1890 } &&
                !notRecordingDate.containsMatchIn(title.substring(0, m.range.first)) &&
                !notRecordingAfter.containsMatchIn(title.substring(m.range.last + 1))
        }.distinctBy { it.value }.singleOrNull()
    }

    // Shared with recognition so composition dates cannot become evidence for a recording identity.
    fun compositionDates(title: String): List<String> =
        compositionDateMatches(title).map { it.value }.distinct()

    fun compositionYearSpans(title: String): List<IntRange> =
        compositionDateMatches(title).map { it.range }

    private fun compositionDateMatches(title: String): List<MatchResult> {
        val catalogue = TitleWorkResolver.catalogNumber.findAll(title).map { it.range }.toList()
        return date.findAll(title).filter { m ->
            catalogue.none { m.range.first <= it.last && m.range.last >= it.first } &&
                isCompositionDate(title, m, catalogue)
        }.toList()
    }

    private fun isCompositionDate(title: String, m: MatchResult, catalogue: List<IntRange>): Boolean {
        if (!plainYearOrRange.matches(m.value)) return false
        val first = yearToken.find(m.value)?.value?.toInt() ?: return false
        if (first < 1890) return true
        if (title.getOrNull(m.range.last + 1).let { it !in listOf(')', '）') } &&
            title.drop(m.range.last + 1).trimStart().firstOrNull() !in listOf(')', '）')) return false
        val previous = catalogue.lastOrNull { it.last < m.range.first } ?: return false
        val scope = title.take(previous.first)
        val era = compositionEraEnd.filter { (name, _) -> name.containsMatchIn(scope) }
            .map { it.second }.distinct().singleOrNull()
        val latestPossibleComposition = era ?: 1925
        val lastPrintedYear = yearToken.findAll(m.value).lastOrNull()?.value?.toInt() ?: first
        return lastPrintedYear <= latestPossibleComposition &&
            catalogueContextEnd.matches(title.substring(previous.last + 1, m.range.first))
    }

    private fun isLifetime(m: MatchResult): Boolean {
        val range = plainRange.matchEntire(m.value) ?: return false
        val begin = range.groupValues[1].toInt()
        val label = range.groupValues[2]
        val end = label.toInt() + if (label.length == 2) (begin / 100) * 100 else 0
        return end - begin > 35 || end < begin
    }

    fun workExclusions(text: String): List<IntRange> =
        (date.findAll(text) + tempo.findAll(text)).map { it.range }.toList()
}
