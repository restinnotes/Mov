package moe.ouom.neriplayer.core.classical.catalog

/**
 * Evidence, not popularity, determines the identity. The text passed to this component contains no
 * UP name. We mask whole spans before assigning roles; artist/composer are not mutually exclusive
 * IDs.
 */
internal class RecognitionEngine(private val records: Dictionary) {
    private data class Match(
        val start: Int,
        val end: Int,
        val key: String,
        val refs: List<AliasRef>,
        val field: Int,
    )

    private data class UnitSpan(val start: Int, val end: Int, val key: String)

    private data class Field(val text: String, val index: Int)

    private fun matches(field: Field): List<Match> {
        val raw = field.text
        val units =
            pieces
                .findAll(raw)
                .map {
                    UnitSpan(it.range.first, it.range.last + 1, CatalogKeys.normalize(it.value))
                }
                .filter { it.key.isNotEmpty() }
                .take(320)
                .toList()
        val hits = ArrayList<Match>()
        for (i in units.indices) {
            val joined = StringBuilder()
            for (j in i until minOf(i + 48, units.size)) {
                if (j > i && !nameGap.matches(raw.substring(units[j - 1].end, units[j].start)))
                    break
                joined.append(units[j].key)
                if (joined.length > 128) break
                if (joined.length < 2) continue
                val key = joined.toString()
                if (records.possible(key)) {
                    val candidates = records.alias(key)
                    if (candidates.isNotEmpty())
                        hits += Match(units[i].start, units[j].end, key, candidates, field.index)
                }
            }
        }
        val accepted = mutableListOf<Match>()
        val masked = BooleanArray(raw.length)
        for (hit in
            hits.sortedWith(compareByDescending<Match> { it.end - it.start }.thenBy { it.start })) {
            if ((hit.start until hit.end).any { masked[it] }) continue
            for (p in hit.start until hit.end) masked[p] = true
            accepted += hit
        }
        return accepted.sortedBy { it.start }
    }

    fun recognize(source: PlayableSource): RecordingRecognition {
        val part = source.partTitle.take(512)
        val parent = source.parentTitle.take(512).takeUnless { it == part }.orEmpty()
        val headings =
            listOfNotNull(part.ifBlank { null }, parent.ifBlank { null }).joinToString("\n")
        // A global collection description may describe all 200 movements; do not import its whole
        // cast.
        val lines = source.description.take(8192).lineSequence().take(60).toList()
        val scoped =
            if (lines.any { partHeader.containsMatchIn(it) }) {
                var section: Int? = null
                lines.mapNotNull { line ->
                    val marker = partHeader.find(line)
                    if (marker != null) section = marker.groupValues[1].toIntOrNull()
                    if (source.partIndex != null && section == source.partIndex)
                        line.substring(marker?.range?.last?.plus(1) ?: 0).trim()
                    else null
                }
            } else lines
        val desc =
            scoped.filter { creditLine.containsMatchIn(it) }.take(6).joinToString("\n").take(1000)
        if (lecture.containsMatchIn(headings))
            return RecordingRecognition(ContentKind.LECTURE, source)
        if (nonClassical.containsMatchIn(headings))
            return RecordingRecognition(ContentKind.NON_CLASSICAL, source)
        val fields =
            listOf(part, parent, desc, source.artistCredit.take(384)).mapIndexed { i, s ->
                Field(s, i)
            }
        val byField = fields.map(::matches)
        val partMention = byField[0].isNotEmpty()
        val sharedParent =
            !partMention ||
                collection.containsMatchIn(parent) ||
                part.trim().matches(movement) ||
                (!hasWorkMarker(parent) &&
                    byField[1].none { m -> m.refs.any { it.kind == "work" } })
        val parentPeople = byField[1].filter { m -> m.refs.any { it.kind == "performer" } }
        val anthology =
            collection.containsMatchIn(parent) && parentPeople.size > 1 && part.isNotBlank()
        val all =
            byField[0] +
                byField[1].filter { sharedParent && !(anthology && it in parentPeople) } +
                byField[2] +
                byField[3]
        val evidenceText = fields.joinToString("\n") { it.text }
        val titleEvidence = if (sharedParent || part.isBlank()) headings else part
        val basicCue =
            performanceCue.containsMatchIn(evidenceText) ||
                catalogNumber.containsMatchIn(evidenceText)
        val candidates = linkedSetOf<String>()
        val arrange = linkedSetOf<String>()
        val arrangeHits = mutableSetOf<Match>()
        for (hit in all) {
            val field = fields[hit.field].text
            val before = field.substring(0, hit.start)
            val prev = all.lastOrNull { it.field == hit.field && it.end <= hit.start }
            val paired =
                prev != null &&
                    prev.refs.any { it.kind == "composer" } &&
                    betweenArranger.matches(field.substring(prev.end, hit.start)) &&
                    (hit.key in wellKnownArrangers || arrangement.containsMatchIn(field))
            if (
                paired ||
                    arrangerPrefix.containsMatchIn(before.takeLast(28)) ||
                    arrangerSuffix.containsMatchIn(field.substring(hit.end).take(12))
            ) {
                arrangeHits += hit
                arrange +=
                    hit.refs
                        .filter { it.kind == "performer" || it.kind == "composer" }
                        .map { it.id }
            }
        }

        val eligible =
            basicCue ||
                (arrangeHits.isNotEmpty() &&
                    all.any { hit ->
                        hit !in arrangeHits &&
                            hit.refs.any { it.kind == "performer" } &&
                            hit.refs.none { it.kind == "composer" }
                    })
        fun validComposer(m: Match): Boolean {
            if (m in arrangeHits || m.field == 3) return false
            if (
                m.field == 1 &&
                    byField[0].any { h ->
                        h.refs.any { it.kind == "composer" } &&
                            h.refs.none { it.kind == "performer" }
                    }
            )
                return false
            if (m.key == "祈马罗萨" && !hasWorkMarker(fields[m.field].text)) {
                candidates += fields[m.field].text.substring(m.start, m.end)
                return false
            }
            return true
        }
        val composerHits =
            all.filter(::validComposer).filter { m -> m.refs.any { it.kind == "composer" } }
        val onlyComposer = composerHits.filter { m -> m.refs.none { it.kind == "performer" } }
        // A dual-role name is a composer only with nearby work evidence, never by default in a
        // recital title.
        val explicitDual =
            composerHits.filter { m ->
                val text = fields[m.field].text
                val tail = text.substring(m.end).trimStart(' ', ':', '：', '·')
                val catalog = catalogNumber.find(tail)?.takeIf { it.range.first == 0 }
                tail.startsWith("作曲") ||
                    explicitComposer.containsMatchIn(text.substring(0, m.start).takeLast(24)) ||
                    (catalog != null &&
                        m.refs
                            .filter { it.kind == "composer" }
                            .any { ref ->
                                val key =
                                    CatalogKeys.normalize(
                                        ref.id +
                                            "|" +
                                            catalog.groupValues[1].replace("作品", "Op") +
                                            catalog.groupValues[2]
                                    )
                                records.possible(key) &&
                                    records.alias(key).any { it.kind == "work" }
                            })
            }
        fun chosen(hit: Match): List<String> =
            hit.refs.filter { it.kind == "composer" }.map { it.id }
        val selected = (onlyComposer + explicitDual.filter { onlyComposer.isEmpty() }).distinct()
        var compIds = selected.flatMap(::chosen).distinct()
        val works = linkedMapOf<String, Work>()
        fun addCatalog(tag: String, number: String, field: Field, pos: Int) {
            val preceding =
                selected.filter { it.field == field.index && it.end <= pos }.lastOrNull()
            val targets =
                preceding?.let(::chosen) ?: compIds.singleOrNull()?.let(::listOf) ?: return
            val prefix =
                when (tag.lowercase()) {
                    "作品",
                    "opus",
                    "op" -> "op"
                    "kv",
                    "k" -> "k"
                    else -> tag.lowercase()
                }
            for (id in targets) {
                val key = CatalogKeys.normalize(id + "|" + prefix + number)
                if (!records.possible(key)) continue
                val ids = records.alias(key).filter { it.kind == "work" }.map { it.id }.distinct()
                val hits = ids.mapNotNull(records::work).filter { it.composerId == id }
                val match =
                    when {
                        ids.size == 1 -> hits.singleOrNull()
                        // Several quartets share Op.18. An unavailable shard must not turn the only
                        // cached quartet into a false "unique" hit.
                        ids.size > 1 && hits.size == ids.size -> {
                            val mark = catalogNumber.find(field.text, pos)
                            val suffix =
                                mark?.let {
                                    subNumber
                                        .find(field.text.substring(it.range.last + 1))
                                        ?.groupValues
                                        ?.get(1)
                                }
                            suffix?.let { n ->
                                val specific =
                                    Regex(
                                        Regex.escape(prefix + number) +
                                            "(?:no|nr|number|之)" +
                                            Regex.escape(n) +
                                            "(?![0-9])"
                                    )
                                hits.singleOrNull {
                                    specific.containsMatchIn(CatalogKeys.normalize(it.name))
                                }
                            }
                        }
                        else -> null
                    }
                if (match != null) works[match.id] = match
                else if (ids.size > 1) candidates += tag + "." + number
            }
        }
        for (field in fields.take(2)) {
            if (
                field.index == 1 &&
                    part.isNotBlank() &&
                    (hasWorkMarker(part) ||
                        byField[0].any { hit -> hit.refs.any { it.kind == "work" } })
            )
                continue
            for (m in catalogNumber.findAll(field.text)) {
                addCatalog(m.groupValues[1], m.groupValues[2], field, m.range.first)
                val tail = field.text.drop(m.range.last + 1)
                for (n in continuedCatalog.find(tail)?.value.orEmpty().let { digits.findAll(it) }) {
                    val value = n.value
                    if (value.length == 4 && value.toInt() in 1500..2100) break
                    addCatalog(m.groupValues[1], value, field, m.range.first)
                }
            }
        }
        // Named works need local composer evidence too. "Symphony No.5" alone identifies no work.
        for (m in all.filter { it.field < 2 && (it.field == 0 || works.isEmpty()) }) {
            if (m.field == 1 && hasWorkMarker(part)) continue
            if (m.key in genericGenres) continue
            val matched =
                m.refs
                    .filter { it.kind == "work" }
                    .mapNotNull { records.work(it.id) }
                    .filter { it.composerId in compIds }
            if (matched.size == 1) works[matched[0].id] = matched[0]
        }
        if (works.isNotEmpty()) compIds = works.values.map { it.composerId }.distinct()
        val composer = compIds.singleOrNull()?.let(records::composer)
        val performers = linkedMapOf<String, Performer>()
        val preliminaryYears = years(evidenceText, null)
        val recYear =
            preliminaryYears
                .filter { it.kind == YearKind.RECORDING }
                .map { it.year }
                .distinct()
                .singleOrNull()
        for (m in all.filterNot { it in arrangeHits }) {
            val spoken = fields[m.field].text.substring(m.start, m.end)
            val possibles =
                m.refs
                    .filter { it.kind == "performer" && it.id !in compIds && it.id !in arrange }
                    .mapNotNull { records.performer(it.id) }
            if (possibles.any { it.creditOnly }) {
                candidates += spoken
                continue
            }
            if (possibles.isEmpty()) continue
            val castCue = eligible || m.field == 3 || collection.containsMatchIn(titleEvidence)
            if (!castCue) {
                candidates += spoken
                continue
            }
            if (
                m.key == "奥特" &&
                    !(concerto.containsMatchIn(evidenceText) &&
                        (all.any { other ->
                            other.key in setOf("萨洛宁", "salonen", "esapekkasalonen")
                        } ||
                            Regex("钢琴家|pianist", RegexOption.IGNORE_CASE)
                                .containsMatchIn(evidenceText)))
            ) {
                candidates += spoken
                continue
            }
            val surviving =
                when {
                    possibles.size == 1 -> possibles
                    recYear != null ->
                        possibles.filter {
                            (it.birth == null || it.birth <= recYear) &&
                                (it.death == null || (it.death >= 1898 && it.death >= recYear))
                        }
                    else -> emptyList()
                }
            if (surviving.size == 1) performers[surviving.single().id] = surviving.single()
            else candidates += spoken
        }
        val evidenceYears =
            years(evidenceText, performers.values.mapNotNull { it.death }.maxOrNull())
        val kind =
            if ((composer != null || works.isNotEmpty() || performers.isNotEmpty()) && eligible)
                ContentKind.PERFORMANCE
            else ContentKind.UNKNOWN
        if (kind != ContentKind.PERFORMANCE)
            return RecordingRecognition(
                kind,
                source,
                candidates = candidates.toList(),
                years = evidenceYears,
            )
        val recorded =
            evidenceYears
                .filter { it.kind == YearKind.RECORDING }
                .map { it.year }
                .distinct()
                .singleOrNull()
        val cluster =
            works.values.singleOrNull()?.let {
                identifyPerformance(source, it, performers.keys, recorded, evidenceText)
            }
        val unknownOrch =
            (orchestral.containsMatchIn(titleEvidence) ||
                works.values.any { it.genre in setOf("concerto", "symphony") }) &&
                performers.values.none { "orchestra" in it.roles || "ensemble" in it.roles } &&
                !orchestraCredit.containsMatchIn(evidenceText)
        val arrangers =
            arrange.mapNotNull {
                records.performer(it)
                    ?: records.composer(it)?.let { c -> Performer(c.id, c.name, setOf("arranger")) }
            }
        val labeledWorks =
            works.values.map { w ->
                if (w.period == null) w.copy(period = records.composer(w.composerId)?.period) else w
            }
        return RecordingRecognition(
            kind,
            source,
            composer,
            labeledWorks,
            performers.values.toList(),
            cluster,
            unknownOrch,
            candidates.toList(),
            arrangers,
            evidenceYears,
        )
    }

    private fun identifyPerformance(
        source: PlayableSource,
        work: Work,
        cast: Set<String>,
        year: Int?,
        text: String,
    ): PerformanceCluster? {
        val refs = records.recordings(work.id)
        val verified =
            refs.filter { ref ->
                if (ref.workId != work.id || (ref.year != null && year != null && ref.year != year))
                    return@filter false
                if (
                    source.id in ref.sourceIds ||
                        source.groupId in ref.sourceIds ||
                        (ref.id.startsWith("mb:") &&
                            text.contains(
                                "musicbrainz.org/recording/" + ref.id.removePrefix("mb:"),
                                ignoreCase = true,
                            ))
                )
                    return@filter true
                // A discography catalogue number identifies a take only within its own catalogue
                // and work.
                if (cast.isEmpty() || !ref.performerIds.containsAll(cast)) return@filter false
                val catalogue =
                    ref.referenceCodes.any { code ->
                        Regex(
                                "(?<![A-Za-z0-9])" + Regex.escape(code) + "(?![A-Za-z0-9])",
                                RegexOption.IGNORE_CASE,
                            )
                            .containsMatchIn(text)
                    }
                val date = ref.begin
                val datedCast =
                    date != null &&
                        date == ref.end &&
                        date.length == 10 &&
                        date in text &&
                        year == ref.year &&
                        cast.intersect(ref.performerIds).size >= 2
                catalogue || datedCast
            }
        if (verified.size == 1) return PerformanceCluster("ref:" + verified.single().id)
        // Source IDs/take matrices and explicit recording references can cross providers; a concert
        // title/year cannot.
        val labels =
            creditId.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()
        if (cast.isEmpty() || labels.size != 1) return null
        val tag = labels.single()
        return PerformanceCluster(
            "take:" +
                CatalogKeys.sha256(
                    (work.id +
                            "|" +
                            cast.sorted().joinToString("|") +
                            "|" +
                            tag +
                            "|" +
                            (year ?: ""))
                        .toByteArray()
                )
        )
    }

    companion object {
        private val explicitComposer = Regex("(?i)(?:作曲(?:者)?|composed by|composer)\\s*(?::|：)?\\s*$")
        private val genericGenres =
            setOf(
                "钢琴协奏曲",
                "钢琴奏鸣曲",
                "交响曲",
                "奏鸣曲",
                "协奏曲",
                "symphony",
                "concerto",
                "sonata",
                "pianoconcerto",
                "pianosonata",
            )
        private val pieces = Regex("[\\p{IsHan}]|[\\p{L}\\p{M}\\p{N}&&[^\\p{IsHan}]]+")
        private val nameGap = Regex("[\\s.·•’‘'‐–—-]*")
        private val lecture =
            Regex(
                "分析|讲解|講解|讲座|講座|主[导導][动動][机機]|[访訪][谈談]|采[访訪]|[教教][学學]|[败敗][笔筆]|\\b(?:lecture|interview|tutorial|analysis|masterclass)\\b",
                RegexOption.IGNORE_CASE,
            )
        private val nonClassical =
            Regex("装机|裝機|读书会|讀書會|政剧|政劇|v圈|虚拟主播|虛擬主播|游戏实况|遊戲實況|开箱|開箱", RegexOption.IGNORE_CASE)
        private val catalogNumber =
            Regex(
                "(?<![a-z])(?:\\b|(?<=[^a-z]))(op(?:us)?|k[v]?|d|bwv|hob|woo|作品)\\s*(?:\\.|:|：)?\\s*(\\d+[a-z]?)(?![a-z])",
                RegexOption.IGNORE_CASE,
            )
        private val subNumber = Regex("(?i)^\\s*[,，]?\\s*(?:no\\.?|nr\\.?|number|/)\\s*(\\d+)")
        private val continuedCatalog = Regex("^(?:(?:\\s*[,&、;或和]\\s*|\\s+)\\d{1,4}(?![a-zA-Z]))+")
        private val digits = Regex("\\d+")
        private val performanceCue =
            Regex(
                "演奏|演出|指挥|指揮|[录錄]音|作品|[选選]集|全集|現場|现场|独[奏唱]|[钢鋼]琴|[协協]奏|交[响響]|[乐樂]章|奏[鸣鳴]|主[题題][变變]奏|\\b(?:symphon\\w*|concert\\w*|sonat\\w*|quartet|piano|recital|conduct\\w*|plays?|live|record\\w*|variations|arr\\.)\\b",
                RegexOption.IGNORE_CASE,
            )
        private val collection =
            Regex(
                "全集|合集|合[辑輯]|[选選]集|全[录錄]音|演奏集|\\b(?:collection|edition|complete|recordings|plays?)\\b",
                RegexOption.IGNORE_CASE,
            )
        private val movement =
            Regex(
                "(?i)\\s*(?:P\\d+\\s*)?(?:(?:[IVX]+|\\d+)[ .:：-]*)?(?:第.{1,4}[乐樂]章|allegro|largo|adagio|andante|scherzo|presto|finale).*"
            )
        private val workCue =
            Regex(
                "奏[鸣鳴]|交[响響]|[协協]奏|四重奏|序曲|[变變]奏|\\b(?:symphony|concerto|sonata|quartet|overture|variations)\\b",
                RegexOption.IGNORE_CASE,
            )

        private fun hasWorkMarker(s: String) =
            workCue.containsMatchIn(s) || catalogNumber.containsMatchIn(s)

        private val partHeader = Regex("(?i)^\\s*(?:P|分[Pp]|第)\\s*(\\d{1,4})(?:[Pp段集\\s.-]|:|：)+")
        private val creditLine =
            Regex(
                "^\\s*(?:(?:演奏(?:者)?|指[挥揮]|[录錄]音|作曲|改[编編]|[钢鋼]琴|来源|來源|原始[录錄]音|原始演出[档檔]案[号號])\\s*(?::|：)|matrix|take|recording|rec(?:\\.|:)|performer|pianist|conductor|orchestra|violin|cello|source\\s*:)",
                RegexOption.IGNORE_CASE,
            )
        private val concerto = Regex("协奏|協奏|concerto", RegexOption.IGNORE_CASE)
        private val orchestral =
            Regex("协奏|協奏|交响|交響|\\b(?:concerto|symphony)\\b", RegexOption.IGNORE_CASE)
        private val orchestraCredit =
            Regex(
                "(?:[\\p{IsHan}]{2,}(?:爱乐|愛樂|交响|交響)[乐樂][团團])|(?:(?:Berlin|Vienna|London|New York|Philharmonia|Concertgebouw)[\\w ]* (?:Philharmonic|Symphony|Orchestra))",
                RegexOption.IGNORE_CASE,
            )
        private val wellKnownArrangers =
            setOf("李斯特", "liszt", "franzliszt", "霍洛维茨", "horowitz", "vladimirhorowitz")
        private val betweenArranger = Regex("\\s*[-–—/]\\s*")
        private val arrangement =
            Regex("改[编編]|編曲|编曲|\\b(?:arr\\.|arrang\\w*|transcri\\w*)", RegexOption.IGNORE_CASE)
        private val arrangerPrefix =
            Regex(
                "(?:改[编編]|[编編]曲|arr(?:\\.|anged by)|transcribed by)\\s*(?::|：)?\\s*$",
                RegexOption.IGNORE_CASE,
            )
        private val arrangerSuffix = Regex("^\\s*(?:改[编編]|[编編]曲)")
        private val creditId =
            Regex(
                "(?i)(?:matrix|take\\s*id|recording\\s*id|录音编号|錄音編號|矩阵号|矩陣號)\\s*(?::|：|#)?\\s*([A-Z0-9]+[-.:/][A-Z0-9.-]+)"
            )
        private val fourDigit = Regex("(?<!\\d)(1[5-9]\\d{2}|20\\d{2})(?!\\d)")
        private val datedRecording =
            Regex(
                "(?i)(?:\\brec(?:orded|ording)?(?:\\s|\\.|:)*|\\bR\\.|录音[于]?(?::|：)?|錄音[於]?(?::|：)?)(?:\\d{1,2}[-./]){0,2}\\s*$"
            )
        private val datedComposition = Regex("(?i)(?:创作|創作|作曲于|composed|written)\\s*(?::|：)?\\s*$")
        private val datedIssue =
            Regex("(?i)(?:再版|重制|重製|remaster(?:ed)?|reissue(?:d)?|published)\\s*(?::|：)?\\s*$")
        private val yearRange =
            Regex("[(（]\\s*(1[5-9]\\d{2}|20\\d{2})\\s*[-–—]\\s*(1[5-9]\\d{2}|20\\d{2})\\s*[）)]")

        internal fun years(raw: String, latestDeath: Int?): List<YearEvidence> {
            val ranges =
                yearRange
                    .findAll(raw)
                    .filter {
                        catalogNumber.containsMatchIn(raw.substring(0, it.range.first).takeLast(20))
                    }
                    .map { it.range }
                    .toList()
            return fourDigit
                .findAll(raw)
                .map { m ->
                    val y = m.value.toInt()
                    val before = raw.substring(0, m.range.first).takeLast(38)
                    val k =
                        when {
                            datedRecording.containsMatchIn(before) ->
                                if (latestDeath != null && y > latestDeath) YearKind.REISSUE
                                else YearKind.RECORDING
                            datedIssue.containsMatchIn(before) ||
                                latestDeath != null && y > latestDeath -> YearKind.REISSUE
                            datedComposition.containsMatchIn(before) ||
                                ranges.any { m.range.first in it } -> YearKind.COMPOSITION
                            else -> YearKind.UNRESOLVED
                        }
                    YearEvidence(y, k)
                }
                .distinct()
                .toList()
        }
    }
}
